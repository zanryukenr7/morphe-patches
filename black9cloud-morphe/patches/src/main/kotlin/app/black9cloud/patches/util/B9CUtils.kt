/*
 * BLACK 9 CLOUD — shared constants and helpers for the patches.
 *
 * The patches of this bundle are universal: they do not declare compatibility with a
 * specific app, so Morphe offers them for any package (see the Morphe patcher docs:
 * "If compatibleWith is not used, the patch is treated as compatible with any package").
 */

package app.black9cloud.patches.util

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import java.util.logging.Logger

/** Logger shared by all B9C patches. */
internal val b9cLogger: Logger = Logger.getLogger("BLACK 9 CLOUD")

/** Dex type of the runtime classes this bundle merges into a patched app. */
internal const val EXTENSION_PACKAGE = "app/black9cloud/extension"

internal object B9C {
    /** Tracking / ad / analytics SDK package prefixes, in dex form without the leading 'L'. */
    val TRACKER_SDK_PREFIXES = listOf(
        "com/adjust/sdk",
        "com/appsflyer",
        "com/google/firebase/analytics",
        "com/google/firebase/perf",
        "com/google/firebase/crashlytics",
        "io/branch/referral",
        "com/segment/analytics",
        "com/mixpanel/android",
        "com/amplitude/api",
        "com/clevertap/android",
        "com/moat/analytics",
        "com/localytics/android",
        "com/flurry/android",
        "com/kochava",
        "com/tenjin/sdk",
        "com/applovin",
        "com/unity3d/ads",
        "com/ironsource",
        "com/chartboost",
        "com/adcolony",
        "com/vungle",
        "com/facebook/appevents",
        "com/facebook/gaming",
        "com/bugshake",
        "com/newrelic/agent/android",
        "com/crashlytics/android",
    )

    /** Tracking server domain fragments that are rewritten to a loopback address. */
    val TRACKER_DOMAINS = listOf(
        "app-measurement.com",
        "adjust.com",
        "adjust.world",
        "appsflyer.com",
        "app.appsflyer.com",
        "cdn.branch.io",
        "api.segment.io",
        "api.mixpanel.com",
        "api.amplitude.com",
        "crashlytics.com",
        "firebase-settings.crashlytics.com",
        "reports.crashlytics.com",
        "facebook.com/tr",
        "graph.facebook.com/activities",
        "flurry.com",
        "kochava.com",
        "tenjin.com",
        "applovin.com",
        "unityads.unity3d.com",
        "ironsrc.com",
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
    )

    /** Crash reporting packages whose methods are neutralized. */
    val CRASH_SDK_PREFIXES = listOf(
        "com/crashlytics/android",
        "com/google/firebase/crashlytics",
        "com/newrelic/agent",
        "com/bugsnag/android",
        "ch/qosky",
        "com/sentry",
        "com/microsoft/appcenter/crashes",
    )

    /** Permissions considered dangerous / privacy-sensitive unless the app needs them. */
    val SENSITIVE_PERMISSIONS = setOf(
        "android.permission.CAMERA",
        "android.permission.RECORD_AUDIO",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
        "android.permission.READ_CONTACTS",
        "android.permission.WRITE_CONTACTS",
        "android.permission.GET_ACCOUNTS",
        "android.permission.READ_CALENDAR",
        "android.permission.WRITE_CALENDAR",
        "android.permission.READ_CALL_LOG",
        "android.permission.WRITE_CALL_LOG",
        "android.permission.PROCESS_OUTGOING_CALLS",
        "android.permission.READ_SMS",
        "android.permission.SEND_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.READ_PHONE_STATE",
        "android.permission.READ_PHONE_NUMBERS",
        "android.permission.CALL_PHONE",
        "android.permission.BODY_SENSORS",
        "android.permission.ACTIVITY_RECOGNITION",
    )

    /** External storage and media permissions that force scoped storage. */
    val STORAGE_PERMISSIONS = setOf(
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.MANAGE_EXTERNAL_STORAGE",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_AUDIO",
        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
        "android.permission.ACCESS_MEDIA_LOCATION",
    )

    /** Method names of device / hardware identifier getters that are neutralized. */
    val DEVICE_ID_GETTERS = setOf(
        "getAndroidId",
        "getDeviceId",
        "getDeviceIdLong",
        "getImei",
        "getMeid",
        "getMacAddress",
        "getSerialNumber",
        "getBuildSerial",
        "getHardwareId",
        "getAdvertisingId",
        "getAndroidAdId",
        "getSubscriberId",
        "getNetworkOperator",
    )

    /** Method names that download or install APK updates outside of the store. */
    val SELF_UPDATE_METHODS = listOf(
        "downloadUpdate",
        "checkUpdate",
        "installUpdate",
        "downloadApk",
        "autoUpdate",
        "silentUpdate",
        "performUpdate",
        "startUpdateDownload",
    )

    /** Method names that pre-download rich notification media. */
    val PUSH_PRECACHE_METHODS = listOf(
        "downloadNotificationImage",
        "preloadNotification",
        "loadImageForNotification",
        "precacheNotification",
        "downloadRichImage",
        "bigPictureLoader",
    )

    /** WebSettings methods that weaken the privacy of in-app browsers. */
    val WEBVIEW_HARDENING_METHODS = setOf(
        "setAppCacheEnabled",
        "setAppCachePath",
        "setAppCacheMaxSize",
        "setDatabaseEnabled",
        "setDomStorageEnabled",
        "setAllowFileAccess",
        "setAllowContentAccess",
        "setAllowFileAccessFromFileURLs",
        "setAllowUniversalAccessFromFileURLs",
        "setJavaScriptCanOpenWindowsAutomatically",
        "setGeolocationEnabled",
        "setSavePassword",
        "setSaveFormData",
    )
}

/**
 * Replaces the body of a method with a constant return of a neutral value for its return type,
 * so the class stays present and callable but does nothing.
 *
 * Constructors and static initializers are left alone, because a constructor body without a
 * super call does not verify, and a static initializer may initialize fields other code reads.
 * Native and abstract methods have no body to replace.
 */
internal fun MutableMethod.neutralize() {
    if (name == "<init>" || name == "<clinit>") return
    if (AccessFlags.NATIVE.isSet(accessFlags) || AccessFlags.ABSTRACT.isSet(accessFlags)) return
    if (implementation == null) return

    when (returnType.toString()) {
        "V" -> returnEarly()
        "Z" -> returnEarly(false)
        "B" -> returnEarly(0.toByte())
        "S" -> returnEarly(0.toShort())
        "C" -> returnEarly('\u0000')
        "I" -> returnEarly(0)
        "J" -> returnEarly(0L)
        "F" -> returnEarly(0f)
        "D" -> returnEarly(0.0)
        "Ljava/lang/String;", "Ljava/lang/CharSequence;" -> returnEarly("")
        // Any other object type returns null.
        else -> returnEarly(null as Void?)
    }
}

/**
 * Runs [action] on every method of every class whose dex type starts with one of [prefixes].
 *
 * @return The number of methods that [action] was called with.
 */
internal inline fun forEachMethodOfClassWithPrefix(
    prefixes: List<String>,
    action: (MutableMethod) -> Unit,
): Int {
    var count = 0

    classDefByPrefixes(prefixes).forEach { classType ->
        val mutableClass = mutableClassDefByOrNull(classType) ?: return@forEach

        // Copy, because neutralizing a method can change the set of methods of the class.
        mutableClass.methods.toList().forEach { method ->
            action(method)
            count++
        }
    }

    return count
}

/**
 * Finds the classes whose dex type starts with one of [prefixes].
 *
 * @param prefixes Package prefixes in dex form, such as `com/adjust/sdk`.
 */
internal fun classDefByPrefixes(prefixes: List<String>): List<String> {
    val types = mutableListOf<String>()

    app.morphe.patcher.patch.classDefForEach { classDef ->
        val type = classDef.type
        if (prefixes.any { prefix -> type.startsWith("L$prefix") }) {
            types += type
        }
    }

    return types
}

/**
 * An smali instruction calling the static extension method [methodReference] with the
 * Application as its only argument.
 *
 * The range form is used on purpose: `onCreate()` of an app may have dozens of registers, and
 * then `p0` is a register above v15, which only the range form can encode.
 */
internal fun callWithContext(methodReference: String) =
    "invoke-static/range {p0 .. p0}, $methodReference"

/**
 * Injects [smaliInstructions] at the start of `Application.onCreate()` of the app.
 *
 * The instructions may only use parameter registers (such as `p0`), because the free registers
 * of the method are not known here, and in the range form, see [callWithContext], because the
 * register count of the method is not known here either.
 *
 * @throws PatchException If the app has no Application class with an `onCreate()` method.
 */
internal fun injectAtApplicationOnCreate(smaliInstructions: String) {
    val applicationClass = classDefByOrNull { it.superclass == "Landroid/app/Application;" }
        ?: throw PatchException("Could not find the Application class of this app.")

    val mutableClass = mutableClassDefByOrNull(applicationClass.type)
        ?: throw PatchException("Could not modify the Application class of this app.")

    val onCreate = mutableClass.methods.firstOrNull {
        it.name == "onCreate" && it.parameterTypes.isEmpty() && it.returnType.toString() == "V"
    } ?: throw PatchException("The Application class of this app has no onCreate() method.")

    onCreate.addInstructions(0, smaliInstructions)
}

/**
 * @return True if the dex type of this class is one of the extension classes of this bundle.
 */
internal fun String.isB9CExtensionClass() = startsWith("L$EXTENSION_PACKAGE/")
