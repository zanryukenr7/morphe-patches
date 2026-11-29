/*
 * Disables Android cloud backup by turning off allowBackup in the manifest and removing the
 * backup agent, so the app data of the user is not uploaded to the cloud of the device vendor.
 */

package app.black9cloud.patches.privacy

import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Element

@Suppress("unused")
val disableCloudBackupPatch = patch(
    name = "Disable Cloud Backup",
    description =
        "Sets allowBackup to false and removes the backup agent, so the app data is not " +
            "uploaded to the cloud backup of the device.",
    default = false,
) {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val applicationNodes = manifest.getElementsByTagName("application")

            for (i in 0 until applicationNodes.length) {
                val application = applicationNodes.item(i) as Element

                application.setAttribute("android:allowBackup", "false")

                if (application.hasAttribute("android:backupAgent")) {
                    application.removeAttribute("android:backupAgent")
                }

                // A full backup content rules file allows backups even with allowBackup false.
                if (application.hasAttribute("android:fullBackupContent")) {
                    application.removeAttribute("android:fullBackupContent")
                }
            }

            b9cLogger.info("[B9C] Cloud backup disabled in the manifest")
        }
    }
}
