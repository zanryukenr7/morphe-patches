/*
 * Blocks in-app self updaters that download and install a new APK outside of the app store.
 */

package app.black9cloud.patches.privacy

import app.black9cloud.patches.util.B9C
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.neutralize
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch

@Suppress("unused")
val blockSelfUpdatersPatch = patch(
    name = "Block In-App Self-Updaters",
    description =
        "Neutralizes the methods that check for, download and install app updates, " +
            "so updates only come from the app store.",
    default = false,
) {
    execute {
        var blocked = 0

        classDefForEach { classDef ->
            if (classDef.type.startsWith("Lapp/black9cloud/")) return@classDefForEach

            val matches = classDef.methods.any { it.name.isSelfUpdaterMethod() }
            if (!matches) return@classDefForEach

            val mutableClass = mutableClassDefByOrNull(classDef.type) ?: return@classDefForEach

            mutableClass.methods.toList().forEach { method ->
                if (!method.name.isSelfUpdaterMethod()) return@forEach

                method.neutralize()
                blocked++
            }
        }

        b9cLogger.info("[B9C] Neutralized $blocked self-updater methods")
    }
}

private fun String.isSelfUpdaterMethod(): Boolean {
    val lower = lowercase()
    return B9C.SELF_UPDATE_METHODS.any { pattern -> contains(pattern, ignoreCase = true) } &&
        // Do not touch the update methods of the Android framework or of the app store.
        !lower.contains("playcore") && !lower.contains("installreferrer")
}
