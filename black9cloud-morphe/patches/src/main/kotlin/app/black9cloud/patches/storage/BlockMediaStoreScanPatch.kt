/*
 * Stops apps from enumerating the whole media library of the device by neutralizing the
 * methods that scan MediaStore in bulk.
 */

package app.black9cloud.patches.storage

import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.neutralize
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch

@Suppress("unused")
val blockMediaStoreScanPatch = patch(
    name = "Block Bulk MediaStore Scans",
    description =
        "Neutralizes the methods of the app that scan the whole media library of the device.",
    default = false,
) {
    execute {
        val scanMethods = listOf("query", "bulkScan", "scanAll", "getAllMediaUris", "listAllImages")
        var blocked = 0

        classDefForEach { classDef ->
            if (!classDef.type.contains("MediaStore", ignoreCase = true)) return@classDefForEach

            val matches = classDef.methods.any { it.name in scanMethods }
            if (!matches) return@classDefForEach

            val mutableClass = mutableClassDefByOrNull(classDef.type) ?: return@classDefForEach

            mutableClass.methods.toList().forEach { method ->
                if (method.name !in scanMethods) return@forEach

                method.neutralize()
                blocked++
            }
        }

        b9cLogger.info("[B9C] Neutralized $blocked bulk media scan methods")
    }
}
