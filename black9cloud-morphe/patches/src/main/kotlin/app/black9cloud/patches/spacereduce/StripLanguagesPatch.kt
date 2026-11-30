/*
 * Removes the string resources of every language but the kept one, which is usually the
 * largest single saving for apps that ship dozens of translations.
 */

package app.black9cloud.patches.spacereduce

import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.patch.deleteResource
import app.morphe.patcher.patch.listDecodableFiles
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption

@Suppress("unused")
val stripLanguagesPatch = patch(
    name = "Strip Unused Languages",
    description =
        "Removes the string resources of every language but the kept one. The default keeps " +
            "English (en).",
    default = false,
) {
    val keepLanguage by stringOption(
        key = "keepLanguage",
        default = "en",
        title = "Keep Language",
        description = "ISO 639-1 language code to keep, such as en, es, de, fr, ja, zh, ru or hi.",
    )

    execute {
        val keep = (keepLanguage ?: "en").lowercase()
        val removed = mutableListOf<String>()

        listDecodableFiles("res/values*").forEach { path ->
            val directory = path.substringBeforeLast('/')
            if (!directory.startsWith("res/values-")) return@forEach

            val qualifiers = directory.removePrefix("res/values-").split('-')
            val locale = qualifiers.firstOrNull { it.isLocaleQualifier() } ?: return@forEach

            if (locale.startsWith(keep)) return@forEach

            removed += path
            deleteResource(path)
        }

        b9cLogger.info("[B9C] Removed ${removed.size} language resource files (kept: $keep)")
    }
}

/** Qualifiers that look like a language code but are not one. */
private val notALocale = setOf("car", "desk", "apndef")

/**
 * @return True for a configuration qualifier that selects a language, such as `de`, `en-rUS`
 * or `b+sr+Latn`. Screen size, density, night mode and API level qualifiers are not languages.
 */
private fun String.isLocaleQualifier(): Boolean {
    if (this in notALocale) return false
    if (startsWith("b+")) return true

    return matches(Regex("[a-z]{2,3}(-r[A-Z]{2})?"))
}
