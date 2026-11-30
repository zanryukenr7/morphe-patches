/*
 * Shows the BLACK 9 CLOUD emblem for a moment when the app starts.
 *
 * The emblem image ships inside the patches file and is copied into the app, the intro
 * activity of the extension is registered in the manifest, and the app start is hooked to
 * show it once per app launch.
 */

package app.black9cloud.patches.intro

import app.black9cloud.patches.util.EXTENSION_PACKAGE
import app.black9cloud.patches.util.B9CResources
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.callWithContext
import app.black9cloud.patches.util.injectAtApplicationOnCreate
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import org.w3c.dom.Element

@Suppress("unused")
val introScreenPatch = patch(
    name = "BLACK 9 CLOUD Intro Screen",
    description = "Shows the BLACK 9 CLOUD emblem for a moment when the app starts.",
    default = false,
) {
    extendWith("extensions/b9c.mpe")

    val introEnabled by booleanOption(
        key = "introEnabled",
        default = true,
        title = "Enable Intro Screen",
        description = "Show the emblem when the app starts.",
    )

    val introDurationMs by intOption(
        key = "introDurationMs",
        default = 1500,
        title = "Intro Duration (ms)",
        description = "How long the emblem shows, from 500 to 5000 milliseconds.",
        validator = { it == null || it in 500..5000 },
    )

    val introShowTagline by booleanOption(
        key = "introShowTagline",
        default = true,
        title = "Show Tagline",
        description = "Show the tagline under the emblem.",
    )

    val introBgColor by stringOption(
        key = "introBgColor",
        default = "#FFFFFF",
        title = "Background Color",
        description = "Background color of the intro screen, such as #FFFFFF or #000000 for black.",
    )

    execute {
        if (introEnabled != true) {
            b9cLogger.info("[B9C] Intro screen is disabled, nothing patched")
            return@execute
        }

        val duration = introDurationMs
        if (duration == null || duration !in 500..5000) {
            throw PatchException("The intro duration must be from 500 to 5000 milliseconds.")
        }

        B9CResources.copyToApp("b9c/drawable", "b9c_emblem.png", "res/drawable/b9c_emblem.png")

        B9CResources.writeAsset(
            "b9c_intro.properties",
            buildString {
                appendLine("durationMs=$duration")
                appendLine("showTagline=$introShowTagline")
                appendLine("bgColor=${(introBgColor ?: "#FFFFFF").trim()}")
            },
        )

        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element
            val name = "$EXTENSION_PACKAGE.B9CIntroActivity".replace('/', '.')

            // The encrypted storage patch declares the same activity, because the intro waits for
            // the password when that patch is applied. Declaring it twice is not an error, but the
            // manifest of the app reads better with one.
            var declared = false
            val children = application.childNodes
            for (i in 0 until children.length) {
                val node = children.item(i) as? Element ?: continue
                if (node.tagName == "activity" && node.getAttribute("android:name") == name) {
                    declared = true
                }
            }

            if (!declared) {
                val activity = manifest.createElement("activity")
                activity.setAttribute("android:name", name)
                activity.setAttribute("android:exported", "false")
                activity.setAttribute(
                    "android:theme",
                    "@android:style/Theme.NoTitleBar.Fullscreen",
                )
                application.appendChild(activity)
            }
        }

        injectAtApplicationOnCreate(callWithContext("L$EXTENSION_PACKAGE/IntroLauncher;->show(Landroid/content/Context;)V"))

        b9cLogger.info("[B9C] Intro screen installed (${duration}ms, tagline=$introShowTagline)")
    }
}
