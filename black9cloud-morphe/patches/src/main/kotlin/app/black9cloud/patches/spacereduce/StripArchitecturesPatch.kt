/*
 * Removes the native libraries of every CPU architecture but the kept one. Apps ship four
 * architectures, and a device only ever loads one of them.
 */

package app.black9cloud.patches.spacereduce

import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.patch.deleteResource
import app.morphe.patcher.patch.listApkEntries
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption

@Suppress("unused")
val stripArchitecturesPatch = patch(
    name = "Strip Unused Architectures",
    description =
        "Removes the native libraries (.so) of every CPU architecture but the kept one. " +
            "The default keeps arm64-v8a.",
    default = false,
) {
    val keepArch by stringOption(
        key = "keepArch",
        default = "arm64-v8a",
        title = "Keep Architecture",
        description = "CPU ABI to keep: arm64-v8a, armeabi-v7a, x86 or x86_64.",
    )

    execute {
        val keep = (keepArch ?: "arm64-v8a").lowercase()
        val architectures = setOf("arm64-v8a", "armeabi-v7a", "armeabi", "x86", "x86_64", "mips", "mips64")

        val removed = listApkEntries("lib/")
            .map { it.removePrefix("lib/").substringBefore('/') }
            .filter { it in architectures && it != keep }
            .distinct()
            .onEach { deleteResource("lib/$it/") }

        b9cLogger.info("[B9C] Removed ${removed.size} architecture directories (kept: $keep)")
    }
}
