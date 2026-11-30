/*
 * Removes the drawable and mipmap directories of every screen density but the kept one.
 * The base directories and anydpi/nodpi are always kept, because apps fall back to them.
 */

package app.black9cloud.patches.spacereduce

import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.patch.deleteResource
import app.morphe.patcher.patch.listDecodableFiles
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption

@Suppress("unused")
val stripDensitiesPatch = patch(
    name = "Strip Unused Screen Densities",
    description =
        "Removes the drawable and mipmap files of every screen density but the kept one. " +
            "The default keeps xxhdpi.",
    default = false,
) {
    val keepDensity by stringOption(
        key = "keepDensity",
        default = "xxhdpi",
        title = "Keep Density",
        description = "Screen density to keep: mdpi, hdpi, xhdpi, xxhdpi or xxxhdpi.",
    )

    execute {
        val keep = (keepDensity ?: "xxhdpi").lowercase()
        val densities = setOf("ldpi", "mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi", "tvdpi")

        val removed = mutableListOf<String>()

        listOf("res/drawable*", "res/mipmap*").forEach { pattern ->
            listDecodableFiles(pattern).forEach { path ->
                val directory = path.substringAfterLast('/')
                if (!directory.contains('-')) return@forEach

                // The first qualifier selects the density, such as xxhdpi in drawable-xxhdpi-v4.
                val qualifier = directory.substringAfter('-').substringBefore('-')
                if (qualifier !in densities || qualifier == keep) return@forEach

                removed += path
                deleteResource(path)
            }
        }

        b9cLogger.info("[B9C] Removed ${removed.size} density resource files (kept: $keep)")
    }
}
