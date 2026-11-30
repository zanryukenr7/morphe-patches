/*
 * Removes dangerous permissions (camera, microphone, location, contacts, SMS, calendar)
 * from the manifest, unless the user keeps them with a patch option.
 */

package app.black9cloud.patches.privacy

import app.black9cloud.patches.util.B9C
import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Element

@Suppress("unused")
val stripSensitivePermissionsPatch = patch(
    name = "Strip Sensitive Permissions",
    description =
        "Removes dangerous permissions (camera, microphone, location, contacts, SMS, calendar) " +
            "from the manifest. Apps that need a permission to work break without it, " +
            "so keep the permissions the app needs.",
    default = false,
) {
    val keepCamera by booleanOption(
        key = "keepCamera",
        default = false,
        title = "Keep Camera",
        description = "Do not remove the CAMERA permission.",
    )

    val keepMic by booleanOption(
        key = "keepMic",
        default = false,
        title = "Keep Microphone",
        description = "Do not remove the RECORD_AUDIO permission.",
    )

    val keepLocation by booleanOption(
        key = "keepLocation",
        default = false,
        title = "Keep Location",
        description = "Do not remove the location permissions.",
    )

    val keepContacts by booleanOption(
        key = "keepContacts",
        default = false,
        title = "Keep Contacts And Calendar",
        description = "Do not remove the contacts, calendar and call log permissions.",
    )

    execute {
        document("AndroidManifest.xml").use { manifest ->
            val permissionNodes = manifest.getElementsByTagName("uses-permission")
            val permissionsToRemove = mutableListOf<Element>()

            for (i in 0 until permissionNodes.length) {
                val element = permissionNodes.item(i) as Element
                val permission = element.getAttribute("android:name")

                if (permission !in B9C.SENSITIVE_PERMISSIONS) continue

                val keep = when (permission) {
                    "android.permission.CAMERA" -> keepCamera
                    "android.permission.RECORD_AUDIO" -> keepMic
                    "android.permission.ACCESS_FINE_LOCATION",
                    "android.permission.ACCESS_COARSE_LOCATION",
                    "android.permission.ACCESS_BACKGROUND_LOCATION",
                    "android.permission.ACTIVITY_RECOGNITION",
                    -> keepLocation

                    else -> keepContacts
                }

                if (keep != true) permissionsToRemove += element
            }

            permissionsToRemove.forEach { it.parentNode.removeChild(it) }

            b9cLogger.info("[B9C] Removed ${permissionsToRemove.size} sensitive permissions")
        }
    }
}
