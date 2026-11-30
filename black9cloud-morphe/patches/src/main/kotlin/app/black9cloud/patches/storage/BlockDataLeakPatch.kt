/*
 * The _data column of MediaStore holds the raw filesystem path of a media file. Apps that
 * project it can build file:// URIs that bypass scoped storage. This patch rewrites the
 * column name, so such a query fails instead of returning a path.
 */

package app.black9cloud.patches.storage

import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.replaceStrings
import app.morphe.patcher.string

@Suppress("unused")
val blockDataLeakPatch = patch(
    name = "Block MediaStore _data Leakage",
    description =
        "Rewrites the MediaStore _data column name, so apps cannot read the raw filesystem " +
            "path of a media file. Apps that show the file path of a photo or video break " +
            "with this patch.",
    default = false,
) {
    execute {
        val replaced = replaceStrings(
            string("_data", StringComparisonType.EQUALS) to "date_added",
        )

        b9cLogger.info("[B9C] Rewrote $replaced MediaStore _data column references")
    }
}
