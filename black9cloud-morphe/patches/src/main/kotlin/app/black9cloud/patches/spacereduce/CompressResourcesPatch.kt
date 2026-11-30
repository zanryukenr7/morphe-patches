/*
 * Lossless PNG size reduction: removes the metadata chunks of every PNG of the app
 * (software tags, timestamps, camera metadata). The pixel data is not touched.
 */

package app.black9cloud.patches.spacereduce

import app.black9cloud.patches.util.PngChunkStripper
import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.patch.listDecodableFiles
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile

@Suppress("unused")
val compressResourcesPatch = patch(
    name = "Compress Resources",
    description =
        "Losslessly reduces the size of the PNG images of the app by removing their metadata " +
            "chunks. The image data itself is not changed.",
    default = false,
) {
    execute {
        var strippedFiles = 0
        var savedBytes = 0L

        listOf("res/drawable*", "res/mipmap*", "res/raw*").forEach { pattern ->
            listDecodableFiles(pattern).forEach { path ->
                if (!path.endsWith(".png", ignoreCase = true)) return@forEach

                val saved = PngChunkStripper.strip(resourceFile(path))
                if (saved > 0) {
                    strippedFiles++
                    savedBytes += saved
                }
            }
        }

        b9cLogger.info("[B9C] Stripped the metadata of $strippedFiles PNG files ($savedBytes bytes)")
    }
}
