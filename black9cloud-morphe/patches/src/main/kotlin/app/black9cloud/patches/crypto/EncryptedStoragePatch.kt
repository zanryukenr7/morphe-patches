/*
 * Per-app encryption at rest (opt-in, beta).
 *
 * When enabled, the app asks for a password when it starts, and every call the app makes to
 * store preferences or to write its own files is routed through the extension, which stores the
 * content AES-256-GCM encrypted. Values and files that were written before the patch, or while
 * the app was locked, are marked and stay readable, so an app does not break because of it.
 *
 * The icon of the app opens a gate that asks for the password before any activity of the app
 * runs. The data of the app can also be exported as an encrypted .b9c archive and restored from
 * one, with the password of the app or a separate backup password (long-press the app icon and
 * choose "BLACK 9 CLOUD").
 *
 * The key is derived from the password with PBKDF2-HMAC-SHA256 (600000 iterations) and is held
 * in memory only while the app runs. There is no backdoor: a lost password means lost data.
 *
 * Note: a Morphe extension is a DEX file, so a native database library such as SQLCipher cannot
 * be merged into the app. SQLite databases the app opens itself are therefore not encrypted,
 * only the preferences and the files the app stores with the Context file APIs.
 */

package app.black9cloud.patches.crypto

import app.black9cloud.patches.util.B9CResources
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.injectAtApplicationOnCreate
import app.black9cloud.patches.util.replaceCalls
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.patch.patch
import org.w3c.dom.Document
import org.w3c.dom.Element

private const val EXTENSION_PACKAGE = "Lapp/black9cloud/extension"
private const val EXTENSION_CLASSES = "app.black9cloud.extension"
private const val CONTEXT = "Landroid/content/Context;"
private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"

@Suppress("unused")
val encryptedStoragePatch = patch(
    name = "Embedded Encrypted Storage (Beta)",
    description =
        "Asks for a password when the app starts, and stores the preferences and the files of " +
            "the app AES-256-GCM encrypted, without a change in the app. The data can be exported " +
            "as an encrypted .b9c archive with the app password or a separate backup password " +
            "(long-press the app icon, BLACK 9 CLOUD). Opt-in and per-app. If the password is " +
            "lost, the data is lost. SQLite databases and files the app shares with other apps " +
            "are not encrypted.",
    default = false,
) {
    extendWith("extensions/b9c.mpe")

    val cryptoEnabled by booleanOption(
        key = "cryptoEnabled",
        default = false,
        title = "Enable Embedded Encryption",
        description = "Show the password screen when the app starts, and encrypt the data of the app.",
    )

    val encryptPreferences by booleanOption(
        key = "encryptPreferences",
        default = true,
        title = "Encrypt Preferences",
        description = "Store the SharedPreferences of the app encrypted. Turn this off if an app " +
            "misbehaves, and its preferences are stored as they are.",
    )

    val encryptAppFiles by booleanOption(
        key = "encryptAppFiles",
        default = true,
        title = "Encrypt App Files",
        description = "Store the files the app writes with openFileOutput encrypted, and decrypt " +
            "them when the app reads them with openFileInput. Turn this off if an app loses its " +
            "saved files or shares them with other apps.",
    )

    val launcherGate by booleanOption(
        key = "launcherGate",
        default = true,
        title = "Password Before The App Starts",
        description = "Open the password screen when the icon of the app is tapped, before any " +
            "activity of the app runs. Turn this off to ask for the password on top of the app " +
            "instead.",
    )

    val addSettingsShortcut by booleanOption(
        key = "addSettingsShortcut",
        default = true,
        title = "Add Settings Shortcut",
        description = "Add a BLACK 9 CLOUD shortcut to the long-press menu of the app icon, for " +
            "the encrypted backup export and restore. Needs a launcher with shortcut support.",
    )

    val addLauncherIcon by booleanOption(
        key = "addLauncherIcon",
        default = false,
        title = "Add Settings Icon",
        description = "Also add a BLACK 9 CLOUD icon to the home screen of the device for the " +
            "backup settings, for launchers without shortcut support. Other apps can open that " +
            "screen, which refuses to work while the app is locked.",
    )

    val cryptoAutoLock by booleanOption(
        key = "cryptoAutoLock",
        default = false,
        title = "Auto-Lock On Background",
        description = "Close the app and ask for the password again when it returns from the " +
            "background after the configured time.",
    )

    val cryptoAutoLockMinutes by intOption(
        key = "cryptoAutoLockMinutes",
        default = 5,
        title = "Auto-Lock Minutes",
        description = "Minutes in the background before the app locks again.",
        validator = { it == null || it in 1..1440 },
    )

    val cryptoMaxWrongAttempts by intOption(
        key = "cryptoMaxWrongAttempts",
        default = 10,
        title = "Max Wrong Attempts",
        description = "Wrong password attempts before the app exits.",
        validator = { it == null || it in 1..100 },
    )

    execute {
        if (cryptoEnabled != true) {
            b9cLogger.info("[B9C] Embedded encryption is disabled, nothing patched")
            return@execute
        }

        val packageName = packageMetadata.packageName
        val withShortcut = addSettingsShortcut == true
        val withLauncherIcon = addLauncherIcon == true

        var launcher: String? = null

        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element

            if (launcherGate == true) {
                launcher = installLauncherGate(manifest, application, packageName)
            }

            application.appendChild(
                manifest.activity("$EXTENSION_CLASSES.B9CCryptoActivity", exported = false,
                    theme = "@android:style/Theme.NoTitleBar.Fullscreen"),
            )

            val settings = manifest.activity(
                "$EXTENSION_CLASSES.B9CSettingsActivity",
                exported = withLauncherIcon,
                theme = "@android:style/Theme.DeviceDefault.Light.NoActionBar",
            )
            if (withLauncherIcon) {
                settings.setAttribute("android:label", "BLACK 9 CLOUD")
                settings.appendChild(manifest.launcherIntentFilter())
            }
            application.appendChild(settings)
        }

        B9CResources.writeAsset(
            "b9c_crypto.properties",
            buildString {
                appendLine("enabled=true")
                appendLine("autoLock=${cryptoAutoLock == true}")
                appendLine("autoLockMinutes=${cryptoAutoLockMinutes ?: 5}")
                appendLine("maxWrongAttempts=${cryptoMaxWrongAttempts ?: 10}")
                appendLine("shortcut=${withLauncherIcon || withShortcut}")
                appendLine("launcher=${launcher ?: ""}")
            },
        )

        injectAtApplicationOnCreate(
            """
            invoke-static {p0}, $EXTENSION_PACKAGE/B9CCrypto;->gate(Landroid/content/Context;)V
            """.trimIndent(),
        )

        if (encryptPreferences == true) {
            val preferences = replaceCalls(
                methodName = "getSharedPreferences",
                parameterTypes = listOf("Ljava/lang/String;", "I"),
                receiverType = CONTEXT,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->wrap(" +
                    "Landroid/content/Context;Ljava/lang/String;I)" +
                    "Landroid/content/SharedPreferences;",
            )

            val localPreferences = replaceCalls(
                methodName = "getPreferences",
                parameterTypes = listOf("I"),
                receiverType = "Landroid/app/Activity;",
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->wrapLocal(" +
                    "Landroid/content/Context;I)" +
                    "Landroid/content/SharedPreferences;",
            )

            b9cLogger.info(
                "[B9C] Routed $preferences getSharedPreferences and " +
                    "$localPreferences getPreferences calls through the encrypted store",
            )
        }

        if (encryptAppFiles == true) {
            val written = replaceCalls(
                methodName = "openFileOutput",
                parameterTypes = listOf("Ljava/lang/String;", "I"),
                receiverType = CONTEXT,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->openFileOutput(" +
                    "Landroid/content/Context;Ljava/lang/String;I)" +
                    "Ljava/io/FileOutputStream;",
            )

            val read = replaceCalls(
                methodName = "openFileInput",
                parameterTypes = listOf("Ljava/lang/String;"),
                receiverType = CONTEXT,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->openFileInput(" +
                    "Landroid/content/Context;Ljava/lang/String;)" +
                    "Ljava/io/FileInputStream;",
            )

            b9cLogger.info("[B9C] Routed $written openFileOutput and $read openFileInput calls")
        }

        b9cLogger.info(
            "[B9C] Password protection installed " +
                "(autoLock=$cryptoAutoLock, lockMinutes=$cryptoAutoLockMinutes, " +
                "maxAttempts=$cryptoMaxWrongAttempts, launcherGate=${launcher != null}, " +
                "shortcut=${withLauncherIcon || withShortcut})",
        )
    }
}

/**
 * Moves the launcher intent filter of the app to the gate activity of the extension, which asks
 * for the password before it starts the real launcher activity.
 *
 * @return The launcher activity of the app, fully qualified, or null if the app has no single
 *         launcher activity to gate.
 */
private fun installLauncherGate(manifest: Document, application: Element, packageName: String): String? {
    val launcher = findLauncherComponent(application)
    if (launcher == null) {
        b9cLogger.info("[B9C] The app has no single launcher activity, the password is asked on top of it")
        return null
    }

    val gate = manifest.activity(
        "$EXTENSION_CLASSES.B9CLauncherActivity",
        exported = true,
        theme = "@android:style/Theme.Translucent.NoTitleBar",
    )
    gate.setAttribute("android:noHistory", "true")

    // The gate takes the place of the launcher activity in the launcher of the device, so it
    // shows the same name and icon.
    for (attribute in listOf("label", "icon", "roundIcon", "banner", "logo")) {
        val value = launcher.element.getAttributeNS(ANDROID_NAMESPACE, attribute)
            .ifEmpty { launcher.element.getAttribute("android:$attribute") }
        if (value.isNotEmpty()) {
            gate.setAttribute("android:$attribute", value)
        }
    }

    gate.appendChild(manifest.launcherIntentFilter())

    for (filter in launcher.filters) {
        launcher.element.removeChild(filter)
    }

    application.appendChild(gate)

    val target = qualifiedName(packageName, launcher.element.getAttribute("android:name"))
    b9cLogger.info("[B9C] The icon of the app opens the password gate for $target")
    return target
}

/** The launcher activity or activity alias of the app, if it has exactly one. */
private class LauncherComponent(val element: Element, val filters: List<Element>)

private fun findLauncherComponent(application: Element): LauncherComponent? {
    val components = LinkedHashMap<Element, MutableList<Element>>()
    val children = application.childNodes

    for (i in 0 until children.length) {
        val node = children.item(i) as? Element ?: continue
        if (node.tagName != "activity" && node.tagName != "activity-alias") continue
        if (node.getAttribute("android:enabled") == "false") continue

        val filters = mutableListOf<Element>()
        val childNodes = node.childNodes
        for (j in 0 until childNodes.length) {
            val child = childNodes.item(j) as? Element ?: continue
            if (child.tagName == "intent-filter" && isLauncherFilter(child)) {
                filters += child
            }
        }

        if (filters.isNotEmpty()) {
            components.getOrPut(node) { mutableListOf() }.addAll(filters)
        }
    }

    val (element, filters) = components.entries.singleOrNull() ?: return null
    return LauncherComponent(element, filters)
}

/** @return True if the filter makes its activity an entry point of the app on the home screen. */
private fun isLauncherFilter(filter: Element): Boolean {
    var main = false
    var launcher = false

    val children = filter.childNodes
    for (i in 0 until children.length) {
        val child = children.item(i) as? Element ?: continue
        val name = child.getAttribute("android:name")
        when (child.tagName) {
            "action" -> if (name == "android.intent.action.MAIN") main = true
            "category" -> if (name == "android.intent.category.LAUNCHER") launcher = true
        }
    }

    return main && launcher
}

/** @return The activity element of the extension class [name] in the manifest. */
private fun Document.activity(name: String, exported: Boolean, theme: String): Element {
    val activity = createElement("activity")
    activity.setAttribute("android:name", name)
    activity.setAttribute("android:exported", exported.toString())
    activity.setAttribute("android:theme", theme)
    return activity
}

/** @return An intent filter that makes an activity the icon of the app on the home screen. */
private fun Document.launcherIntentFilter(): Element {
    val filter = createElement("intent-filter")

    val action = createElement("action")
    action.setAttribute("android:name", "android.intent.action.MAIN")
    filter.appendChild(action)

    val category = createElement("category")
    category.setAttribute("android:name", "android.intent.category.LAUNCHER")
    filter.appendChild(category)

    return filter
}

/** @return The class name as the manifest names it, with the package in front of it. */
private fun qualifiedName(packageName: String, name: String): String = when {
    name.startsWith(".") -> packageName + name
    name.contains('.') -> name
    else -> "$packageName.$name"
}
