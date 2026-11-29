/*
 * Per-app encryption at rest (opt-in, beta).
 *
 * When applied, the app asks for a password when it starts, and every call the app makes to
 * store preferences or to write its own files is routed through the extension, which stores the
 * content AES-256-GCM encrypted. Values and files that were written before the patch, or while
 * the app was locked, are kept and are encrypted once the app is unlocked, so an app does not
 * break because of it.
 *
 * Nothing is thrown while the app is locked: an app that reads its files at start-up gets empty
 * content instead of an exception, so it cannot crash before the password screen covers it.
 *
 * The password screen shows on top of the app, so the icon, the name and the launcher entry of
 * the app stay exactly what they were. The data of the app can be exported as an encrypted .b9c
 * archive, shared, exported in plain text after the password is entered again, and restored,
 * through the long-press shortcut "B9C menu" or the dragon button.
 *
 * The key is derived from the password with PBKDF2-HMAC-SHA256 (600000 iterations) and is held
 * in memory only while the app runs. There is no backdoor: a lost password means lost data.
 *
 * Note: a Morphe extension is a DEX file, so a native database library such as SQLCipher cannot
 * be merged into the app. SQLite databases the app opens itself are therefore not encrypted,
 * only the preferences and the files the app stores with the Java file APIs.
 */

package app.black9cloud.patches.crypto

import app.black9cloud.patches.util.B9CResources
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.callWithContext
import app.black9cloud.patches.util.injectAtApplicationOnCreate
import app.black9cloud.patches.util.replaceCalls
import app.black9cloud.patches.util.replaceConstructorCalls
import app.black9cloud.patches.util.replaceStaticCalls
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
private const val FILE = "Ljava/io/File;"
private const val BITMAP_FACTORY = "Landroid/graphics/BitmapFactory;"
private const val BITMAP_OPTIONS = "Landroid/graphics/BitmapFactory\$Options;"
private const val ENVIRONMENT = "Landroid/os/Environment;"
private const val FILES = "Ljava/nio/file/Files;"
private const val PATH = "Ljava/nio/file/Path;"
private const val OPEN_OPTIONS = "[Ljava/nio/file/OpenOption;"
private const val STRING = "Ljava/lang/String;"

@Suppress("unused")
val encryptedStoragePatch = patch(
    name = "Embedded Encrypted Storage (Beta)",
    description =
        "Asks for a password when the app starts, and stores the preferences and the files of " +
            "the app AES-256-GCM encrypted, without a change in the app and without touching its " +
            "icon or its name. The data can be exported as an encrypted .b9c archive, shared, or " +
            "exported in plain text after the password is entered again (long-press the app icon, " +
            "\"B9C menu\", or tap the dragon button). Opt-in and per-app. If the password is " +
            "lost, the data is lost. SQLite databases are not encrypted.",
    default = false,
) {
    extendWith("extensions/b9c.mpe")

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
            "them when the app reads them with openFileInput.",
    )

    val encryptJavaStreams by booleanOption(
        key = "encryptJavaStreams",
        default = true,
        title = "Encrypt Java File Streams",
        description = "Also encrypt the files the app writes with FileOutputStream, FileWriter, " +
            "PrintWriter and PrintStream, and decrypt the ones it reads with FileInputStream, " +
            "FileReader and Scanner. Turn this off if an app loses its saved files.",
    )

    val rerouteExternalStorage by booleanOption(
        key = "rerouteExternalStorage",
        default = true,
        title = "Keep External Files Inside The App",
        description = "Store the files the app writes to the shared storage (getExternalFilesDir, " +
            "the SD card) inside the private directory of the app instead, where they are " +
            "encrypted and no other app can read them.",
    )

    val encryptMedia by booleanOption(
        key = "encryptMedia",
        default = false,
        title = "Encrypt Media Files Too",
        description = "Encrypt images, audio and video the app stores. Players and viewers open " +
            "such files by path, which this patch cannot decrypt, so leave this off unless the " +
            "app reads its media itself.",
    )

    val overlayButton by booleanOption(
        key = "overlayButton",
        default = true,
        title = "Dragon Button",
        description = "Draw a small dragon button on top of the app that opens the BLACK 9 CLOUD " +
            "menu. Drag it to move it, double tap it to lock the app now. It can be hidden from " +
            "the menu.",
    )

    val addSettingsShortcut by booleanOption(
        key = "addSettingsShortcut",
        default = true,
        title = "Add Settings Shortcut",
        description = "Add a \"B9C menu\" shortcut to the long-press menu of the app icon, for the " +
            "encrypted backup, the exports and the lock. Needs a launcher with shortcut support.",
    )

    val cryptoAutoLock by booleanOption(
        key = "cryptoAutoLock",
        default = false,
        title = "Auto-Lock On Background",
        description = "Lock the app and ask for the password again when it returns from the " +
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
        val packageName = packageMetadata.packageName

        // The emblem of the lock screen and the menu, and the dragon of the button, ship inside
        // the patches file and are copied into the app.
        B9CResources.copyToApp("b9c/drawable", "b9c_emblem.png", "res/drawable/b9c_emblem.png")
        if (overlayButton == true) {
            B9CResources.copyToApp("b9c/drawable", "b9c_dragon.png", "res/drawable/b9c_dragon.png")
            B9CResources.copyToApp(
                "b9c/drawable",
                "b9c_dragon_outline.png",
                "res/drawable/b9c_dragon_outline.png",
            )
        }

        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element

            manifest.addActivityOnce(
                application,
                "$EXTENSION_CLASSES.B9CCryptoActivity",
                theme = "@android:style/Theme.NoTitleBar.Fullscreen",
            )

            // The long-press shortcut of the launcher starts this one, so it has to be exported.
            // It has no intent filter, so the launcher of the device shows no extra entry for it.
            manifest.addActivityOnce(
                application,
                "$EXTENSION_CLASSES.B9CSettingsActivity",
                theme = "@android:style/Theme.DeviceDefault.NoActionBar",
                exported = true,
            )

            manifest.addActivityOnce(
                application,
                "$EXTENSION_CLASSES.B9CFilePickerActivity",
                theme = "@android:style/Theme.DeviceDefault.NoActionBar",
            )

            // The intro of the intro patch is held back while the app is locked, so it needs its
            // activity whether or not that patch was applied.
            manifest.addActivityOnce(
                application,
                "$EXTENSION_CLASSES.B9CIntroActivity",
                theme = "@android:style/Theme.NoTitleBar.Fullscreen",
            )

            application.appendChild(manifest.shareProvider("$packageName.b9c.share"))
        }

        B9CResources.writeAsset(
            "b9c_crypto.properties",
            buildString {
                appendLine("enabled=true")
                appendLine("autoLock=${cryptoAutoLock == true}")
                appendLine("autoLockMinutes=${cryptoAutoLockMinutes ?: 5}")
                appendLine("maxWrongAttempts=${cryptoMaxWrongAttempts ?: 10}")
                appendLine("shortcut=${addSettingsShortcut == true}")
                appendLine("overlay=${overlayButton == true}")
                appendLine("encryptMedia=${encryptMedia == true}")
            },
        )

        // The password screen and the encrypted store are installed for every app this patch is
        // applied to: applying the patch is what turns the encryption on.
        injectAtApplicationOnCreate(callWithContext("$EXTENSION_PACKAGE/B9CCrypto;->gate(Landroid/content/Context;)V"))

        if (encryptPreferences == true) {
            val preferences = replaceCalls(
                methodName = "getSharedPreferences",
                parameterTypes = listOf(STRING, "I"),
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
                parameterTypes = listOf(STRING, "I"),
                receiverType = CONTEXT,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->openFileOutput(" +
                    "Landroid/content/Context;Ljava/lang/String;I)" +
                    "Ljava/io/FileOutputStream;",
            )

            val read = replaceCalls(
                methodName = "openFileInput",
                parameterTypes = listOf(STRING),
                receiverType = CONTEXT,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->openFileInput(" +
                    "Landroid/content/Context;Ljava/lang/String;)" +
                    "Ljava/io/FileInputStream;",
            )

            // The length of an encrypted file counts its header and its tag, which the app must
            // not see, and an image the app stored encrypted does not decode by path.
            val lengths = replaceCalls(
                methodName = "length",
                parameterTypes = emptyList(),
                receiverType = FILE,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->fileLength(Ljava/io/File;)J",
            )

            val decoded = replaceStaticCalls(
                ownerType = BITMAP_FACTORY,
                methodName = "decodeFile",
                parameterTypes = listOf(STRING),
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->decodeFile(" +
                    "Ljava/lang/String;)Landroid/graphics/Bitmap;",
            ) + replaceStaticCalls(
                ownerType = BITMAP_FACTORY,
                methodName = "decodeFile",
                parameterTypes = listOf(STRING, BITMAP_OPTIONS),
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->decodeFile(" +
                    "Ljava/lang/String;Landroid/graphics/BitmapFactory\$Options;)" +
                    "Landroid/graphics/Bitmap;",
            )

            b9cLogger.info(
                "[B9C] Routed $written openFileOutput, $read openFileInput, " +
                    "$lengths File.length and $decoded BitmapFactory.decodeFile calls",
            )
        }

        if (encryptJavaStreams == true) {
            val output = replaceConstructorCalls(
                type = "Ljava/io/FileOutputStream;",
                replacement = "$EXTENSION_PACKAGE/B9CFileOutputStream;",
                parameterTypes = setOf(listOf(FILE), listOf(FILE, "Z"), listOf(STRING), listOf(STRING, "Z")),
            )

            val input = replaceConstructorCalls(
                type = "Ljava/io/FileInputStream;",
                replacement = "$EXTENSION_PACKAGE/B9CFileInputStream;",
                parameterTypes = setOf(listOf(FILE), listOf(STRING)),
            )

            val readers = replaceConstructorCalls(
                type = "Ljava/io/FileReader;",
                replacement = "$EXTENSION_PACKAGE/B9CFileReader;",
                parameterTypes = setOf(listOf(FILE), listOf(STRING)),
            )

            val writers = replaceConstructorCalls(
                type = "Ljava/io/FileWriter;",
                replacement = "$EXTENSION_PACKAGE/B9CFileWriter;",
                parameterTypes = setOf(
                    listOf(FILE),
                    listOf(FILE, "Z"),
                    listOf(STRING),
                    listOf(STRING, "Z"),
                ),
            )

            val printWriters = replaceConstructorCalls(
                type = "Ljava/io/PrintWriter;",
                replacement = "$EXTENSION_PACKAGE/B9CPrintWriter;",
                parameterTypes = setOf(listOf(FILE), listOf(FILE, STRING), listOf(STRING), listOf(STRING, STRING)),
            )

            val printStreams = replaceConstructorCalls(
                type = "Ljava/io/PrintStream;",
                replacement = "$EXTENSION_PACKAGE/B9CPrintStream;",
                parameterTypes = setOf(listOf(FILE), listOf(FILE, STRING), listOf(STRING), listOf(STRING, STRING)),
            )

            val scanners = replaceConstructorCalls(
                type = "Ljava/util/Scanner;",
                replacement = "$EXTENSION_PACKAGE/B9CScanner;",
                parameterTypes = setOf(listOf(FILE), listOf(FILE, STRING)),
            )

            val newOutput = replaceStaticCalls(
                ownerType = FILES,
                methodName = "newOutputStream",
                parameterTypes = listOf(PATH, OPEN_OPTIONS),
                replacement = "$EXTENSION_PACKAGE/B9CFileStreams;->newOutputStream(" +
                    "Ljava/nio/file/Path;[Ljava/nio/file/OpenOption;)" +
                    "Ljava/io/OutputStream;",
            )

            val newInput = replaceStaticCalls(
                ownerType = FILES,
                methodName = "newInputStream",
                parameterTypes = listOf(PATH, OPEN_OPTIONS),
                replacement = "$EXTENSION_PACKAGE/B9CFileStreams;->newInputStream(" +
                    "Ljava/nio/file/Path;[Ljava/nio/file/OpenOption;)" +
                    "Ljava/io/InputStream;",
            )

            b9cLogger.info(
                "[B9C] Routed $output FileOutputStream, $input FileInputStream, $readers FileReader, " +
                    "$writers FileWriter, $printWriters PrintWriter, $printStreams PrintStream, " +
                    "$scanners Scanner, $newOutput Files.newOutputStream and " +
                    "$newInput Files.newInputStream constructions through the encrypted store",
            )
        }

        if (rerouteExternalStorage == true) {
            val externalFiles = replaceCalls(
                methodName = "getExternalFilesDir",
                parameterTypes = listOf(STRING),
                receiverType = CONTEXT,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->externalFilesDir(" +
                    "Landroid/content/Context;Ljava/lang/String;)" +
                    "Ljava/io/File;",
            )

            val externalFilesDirs = replaceCalls(
                methodName = "getExternalFilesDirs",
                parameterTypes = listOf(STRING),
                receiverType = CONTEXT,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->externalFilesDirs(" +
                    "Landroid/content/Context;Ljava/lang/String;)" +
                    "[Ljava/io/File;",
            )

            val externalCache = replaceCalls(
                methodName = "getExternalCacheDir",
                parameterTypes = emptyList(),
                receiverType = CONTEXT,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->externalCacheDir(" +
                    "Landroid/content/Context;)" +
                    "Ljava/io/File;",
            )

            val externalCacheDirs = replaceCalls(
                methodName = "getExternalCacheDirs",
                parameterTypes = emptyList(),
                receiverType = CONTEXT,
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->externalCacheDirs(" +
                    "Landroid/content/Context;)" +
                    "[Ljava/io/File;",
            )

            val storageDirectory = replaceStaticCalls(
                ownerType = ENVIRONMENT,
                methodName = "getExternalStorageDirectory",
                parameterTypes = emptyList(),
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->externalStorageDirectory()" +
                    "Ljava/io/File;",
            )

            val publicDirectory = replaceStaticCalls(
                ownerType = ENVIRONMENT,
                methodName = "getExternalStoragePublicDirectory",
                parameterTypes = listOf(STRING),
                replacement = "$EXTENSION_PACKAGE/B9CCrypto;->externalStoragePublicDirectory(" +
                    "Ljava/lang/String;)" +
                    "Ljava/io/File;",
            )

            b9cLogger.info(
                "[B9C] Routed $externalFiles getExternalFilesDir, $externalFilesDirs " +
                    "getExternalFilesDirs, $externalCache getExternalCacheDir, " +
                    "$externalCacheDirs getExternalCacheDirs, $storageDirectory " +
                    "getExternalStorageDirectory and $publicDirectory " +
                    "getExternalStoragePublicDirectory calls into the private directory",
            )
        }

        b9cLogger.info(
            "[B9C] Password protection installed " +
                "(autoLock=$cryptoAutoLock, lockMinutes=$cryptoAutoLockMinutes, " +
                "maxAttempts=$cryptoMaxWrongAttempts, shortcut=${addSettingsShortcut == true}, " +
                "overlay=${overlayButton == true})",
        )
    }
}

/**
 * @return An element that declares the activity of the extension class [name], which is not
 *         exported: it is only started from inside the app.
 */
private fun Document.activity(name: String, theme: String, exported: Boolean = false): Element {
    val activity = createElement("activity")
    activity.setAttribute("android:name", name)
    activity.setAttribute("android:exported", exported.toString())
    activity.setAttribute("android:theme", theme)
    return activity
}

/**
 * Adds the activity unless the app has it already, which is the case when another patch of this
 * bundle declared the same one.
 */
private fun Document.addActivityOnce(
    application: Element,
    name: String,
    theme: String,
    exported: Boolean = false,
) {
    val children = application.childNodes
    for (i in 0 until children.length) {
        val node = children.item(i) as? Element ?: continue
        if (node.tagName == "activity" && node.getAttribute("android:name") == name) {
            return
        }
    }
    application.appendChild(activity(name, theme, exported))
}

/**
 * @return The provider other apps read the files of this app through that it shares, see
 *         B9CShare. It is not exported: only a URI the app granted gives access to one file.
 */
private fun Document.shareProvider(authority: String): Element {
    val provider = createElement("provider")
    provider.setAttribute("android:name", "$EXTENSION_CLASSES.B9CShareProvider")
    provider.setAttribute("android:authorities", authority)
    provider.setAttribute("android:exported", "false")
    provider.setAttribute("android:grantUriPermissions", "true")
    return provider
}
