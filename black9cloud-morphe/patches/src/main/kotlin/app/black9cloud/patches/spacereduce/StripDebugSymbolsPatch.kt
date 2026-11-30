/*
 * Removes the debug symbol files that some apps ship next to their native libraries, such as
 * symbol maps for crash reporting and gdbserver. The native libraries themselves are kept.
 *
 * This is a conservative patch on purpose: rewriting the section table of an ELF file can
 * corrupt it, and a corrupt native library crashes the app on launch.
 */

package app.black9cloud.patches.spacereduce

import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.deleteResource
import app.morphe.patcher.patch.listApkEntries
import app.morphe.patcher.patch.patch

@Suppress("unused")
val stripDebugSymbolsPatch = patch(
    name = "Strip Debug Symbols (Beta)",
    description =
        "Removes the debug symbol files that ship with the native libraries of the app, " +
            "such as symbol maps and gdbserver. Opt-in, because a crash reporter of the app " +
            "may expect them.",
    default = false,
) {
    val stripDebugSymbols by booleanOption(
        key = "stripDebugSymbols",
        default = false,
        title = "Strip Debug Symbols",
        description = "Remove the debug symbol files of the app.",
    )

    execute {
        if (stripDebugSymbols != true) {
            b9cLogger.info("[B9C] Debug symbol stripping is off, nothing removed")
            return@execute
        }

        val removed = listApkEntries().filter { entry ->
            entry.endsWith(".sym", ignoreCase = true) ||
                entry.endsWith(".debug", ignoreCase = true) ||
                entry.endsWith(".map", ignoreCase = true) ||
                entry.contains(".dsym/", ignoreCase = true) ||
                entry.endsWith("gdbserver", ignoreCase = true)
        }

        removed.forEach { deleteResource(it) }

        b9cLogger.info("[B9C] Removed ${removed.size} debug symbol files")
    }
}
