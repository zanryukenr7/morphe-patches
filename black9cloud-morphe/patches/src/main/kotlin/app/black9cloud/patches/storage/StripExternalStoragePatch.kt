/*
 * Removes the external storage and media permissions from the manifest, which forces the app
 * to use its private storage or the system file picker.
 */

package app.black9cloud.patches.storage

import app.black9cloud.patches.util.B9C
import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Element

@Suppress("unused")
val stripExternalStoragePatch = patch(
    name = "Strip External Storage Permissions",
    description =
        "Removes the external storage and media permissions, so the app only uses its private " +
            "storage or the system file picker. Apps that browse the device storage break " +
            "without them.",
    default = false,
) {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val permissionNodes = manifest.getElementsByTagName("uses-permission")
            val permissionsToRemove = mutableListOf<Element>()

            for (i in 0 until permissionNodes.length) {
                val element = permissionNodes.item(i) as Element

                if (element.getAttribute("android:name") in B9C.STORAGE_PERMISSIONS) {
                    permissionsToRemove += element
                }
            }

            permissionsToRemove.forEach { it.parentNode.removeChild(it) }

            val applicationNodes = manifest.getElementsByTagName("application")
            for (i in 0 until applicationNodes.length) {
                val application = applicationNodes.item(i) as Element

                if (application.hasAttribute("android:requestLegacyExternalStorage")) {
                    application.removeAttribute("android:requestLegacyExternalStorage")
                }
            }

            b9cLogger.info("[B9C] Removed ${permissionsToRemove.size} external storage permissions")
        }
    }
}
