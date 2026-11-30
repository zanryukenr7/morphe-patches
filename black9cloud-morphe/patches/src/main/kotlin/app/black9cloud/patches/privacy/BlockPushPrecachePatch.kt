/*
 * Stops apps from pre-downloading the images and videos of rich notifications before the user
 * opens the notification.
 */

package app.black9cloud.patches.privacy

import app.black9cloud.patches.util.B9C
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.neutralize
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch

@Suppress("unused")
val blockPushPrecachePatch = patch(
    name = "Block Notification Pre-Cache",
    description =
        "Neutralizes the methods that pre-download the images and videos of rich notifications.",
    default = false,
) {
    execute {
        var blocked = 0

        classDefForEach { classDef ->
            if (classDef.type.startsWith("Lapp/black9cloud/")) return@classDefForEach

            val matches = classDef.methods.any { it.name.isPrecacheMethod() }
            if (!matches) return@classDefForEach

            val mutableClass = mutableClassDefByOrNull(classDef.type) ?: return@classDefForEach

            mutableClass.methods.toList().forEach { method ->
                if (!method.name.isPrecacheMethod()) return@forEach

                method.neutralize()
                blocked++
            }
        }

        b9cLogger.info("[B9C] Neutralized $blocked notification pre-cache methods")
    }
}

private fun String.isPrecacheMethod(): Boolean =
    B9C.PUSH_PRECACHE_METHODS.any { pattern -> contains(pattern, ignoreCase = true) }
