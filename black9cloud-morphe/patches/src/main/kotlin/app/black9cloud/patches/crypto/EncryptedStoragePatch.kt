/*
 * Per-app password protection and encryption at rest (opt-in, beta).
 *
 * When enabled, the app asks for a password when it starts, and the extension offers AES-256-GCM
 * encrypted SharedPreferences, encrypted file streams and encrypted .b9c backups of the app data
 * to the app. The key is derived from the password with PBKDF2-HMAC-SHA256 (600000 iterations)
 * and is held in memory only while the app runs. The app can be locked again automatically
 * after a configurable time in the background.
 *
 * Note: a Morphe extension is a DEX file, so a native database library such as SQLCipher cannot
 * be merged into the app. The SQLite databases of the app are therefore not encrypted; only the
 * preferences and files that use the helpers of this extension are.
 */

package app.black9cloud.patches.crypto

import app.black9cloud.patches.util.EXTENSION_PACKAGE
import app.black9cloud.patches.util.B9CResources
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.injectAtApplicationOnCreate
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.patch
import org.w3c.dom.Element

@Suppress("unused")
val encryptedStoragePatch = patch(
    name = "Embedded Encrypted Storage (Beta)",
    description =
        "Asks for a password when the app starts, and offers AES-256-GCM encrypted preferences, " +
            "encrypted file streams and encrypted .b9c backups of the app data. Opt-in and " +
            "per-app. If the password is lost, the data is lost.",
    default = false,
) {
    extendWith("extensions/b9c.mpe")

    val cryptoEnabled by booleanOption(
        key = "cryptoEnabled",
        default = false,
        title = "Enable Embedded Encryption",
        description = "Show the password screen when the app starts.",
    )

    val cryptoAutoLock by booleanOption(
        key = "cryptoAutoLock",
        default = false,
        title = "Auto-Lock On Background",
        description = "Ask for the password again when the app returns from the background.",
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

        B9CResources.writeAsset(
            "b9c_crypto.properties",
            buildString {
                appendLine("enabled=true")
                appendLine("autoLock=$cryptoAutoLock")
                appendLine("autoLockMinutes=${cryptoAutoLockMinutes ?: 5}")
                appendLine("maxWrongAttempts=${cryptoMaxWrongAttempts ?: 10}")
            },
        )

        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element

            val activity = manifest.createElement("activity")
            activity.setAttribute("android:name", "$EXTENSION_PACKAGE.B9CCryptoActivity".replace('/', '.'))
            activity.setAttribute("android:exported", "false")
            activity.setAttribute(
                "android:theme",
                "@android:style/Theme.NoTitleBar.Fullscreen",
            )
            application.appendChild(activity)
        }

        injectAtApplicationOnCreate(
            """
            invoke-static {p0}, L$EXTENSION_PACKAGE/B9CCrypto;->gate(Landroid/content/Context;)V
            """.trimIndent(),
        )

        b9cLogger.info(
            "[B9C] Password protection installed " +
                "(autoLock=$cryptoAutoLock, lockMinutes=$cryptoAutoLockMinutes, " +
                "maxAttempts=$cryptoMaxWrongAttempts)",
        )
    }
}
