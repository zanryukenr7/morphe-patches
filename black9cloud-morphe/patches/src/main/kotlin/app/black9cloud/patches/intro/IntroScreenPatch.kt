/*
 * The look of the password screen: the emblem, the name and the tagline of BLACK 9 CLOUD.
 *
 * The password screen is the entry screen of an app with the encrypted storage patch: while the
 * app is locked nothing else is reachable, so the emblem, the name and the tagline show on it, and
 * the password is asked underneath. There is no separate intro screen any more, and so no second
 * activity and no second hook at the start of the app: one screen, drawn by
 * `B9CLockScreen` of the extension, which reads what this patch writes.
 *
 * The emblem ships inside the patches file and is copied into the app; a small copy of it is
 * carried inside the extension as well, so the screen is never blank.
 */

package app.black9cloud.patches.intro

import app.black9cloud.patches.util.B9CResources
import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption

@Suppress("unused")
val introScreenPatch = patch(
    name = "BLACK 9 CLOUD Intro Screen",
    description = "Brands the password screen with the emblem, the name and the tagline of " +
        "BLACK 9 CLOUD, in the colors chosen here. That screen is the entry screen of an app with " +
        "the encrypted storage patch applied; without that patch this one changes nothing " +
        "visible.",
    default = false,
) {
    val introEnabled by booleanOption(
        key = "introEnabled",
        default = true,
        title = "Show Emblem And Name",
        description = "Shows the emblem and the name of BLACK 9 CLOUD above the password field. " +
            "Turn this off for a bare password screen, or when the app it is applied to must not " +
            "show any BLACK 9 CLOUD branding.",
    )

    val introDurationMs by intOption(
        key = "introDurationMs",
        default = 250,
        title = "Keyboard Delay (ms)",
        description = "How long after the password screen appears the keyboard opens, from 0 to " +
            "2000 milliseconds. 250 ms is enough to see the emblem before the keyboard covers it; " +
            "0 opens it at once.",
        validator = { it == null || it in 0..2000 },
    )

    val introShowTagline by booleanOption(
        key = "introShowTagline",
        default = true,
        title = "Show Tagline",
        description = "Shows the tagline STEALTHY \u2022 CRUEL under the name, in the accent red of " +
            "BLACK 9 CLOUD.",
    )

    val introBgColor by stringOption(
        key = "introBgColor",
        default = "#000000",
        title = "Background Color",
        description = "Background color of the password screen, as a hex value. #000000 is the " +
            "pure black of an AMOLED display, #FFFFFF is white; the emblem, the text and the " +
            "hairline switch between white and black on their own, so both stay readable.",
    )

    execute {
        val duration = introDurationMs
        if (duration == null || duration !in 0..2000) {
            throw app.morphe.patcher.patch.PatchException(
                "The keyboard delay must be from 0 to 2000 milliseconds.",
            )
        }

        val color = (introBgColor ?: "#000000").trim()

        B9CResources.copyToApp("b9c/drawable", "b9c_emblem.png", "res/drawable/b9c_emblem.png")

        B9CResources.writeAsset(
            "b9c_intro.properties",
            buildString {
                appendLine("emblem=${introEnabled == true}")
                appendLine("name=${introEnabled == true}")
                appendLine("tagline=${introEnabled == true && introShowTagline == true}")
                appendLine("taglineText=STEALTHY \u2022 CRUEL")
                appendLine("bgColor=$color")
                appendLine("durationMs=$duration")
            },
        )

        b9cLogger.info(
            "[B9C] Password screen branded (emblem=${introEnabled == true}, " +
                "tagline=${introShowTagline == true}, background=$color, keyboard=${duration}ms)",
        )
    }
}
