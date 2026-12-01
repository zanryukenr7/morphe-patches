/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.libretorrent.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourceXml
import app.morphe.patches.libretorrent.shared.Constants.COMPATIBILITY_LIBRETORRENT
import app.morphe.util.inputStreamFromBundledResource
import app.morphe.util.setExtensionIsPatchIncluded
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction

private const val EXTENSION_CLASS = "Lapp/morphe/extension/libretorrent/glass/GlassThemePatch;"

/**
 * Every color role of Material 3 that LibreTorrent's `BaseTheme` sets, pinned to explicit hex
 * values so the glass themes do not follow the system day/night mode or the app's dynamic color
 * settings. Fixed colors are mode-independent in Material 3, so both themes share those values.
 *
 * The `colorOk` family uses the app's own day values for the light glass and night values for
 * the dark glass.
 */
private val darkGlassColors = listOf(
    "android:windowBackground" to "#08080B",
    "android:colorBackground" to "#08080B",
    "colorOnBackground" to "#E3E1E9",
    "colorSurface" to "#101014",
    "colorOnSurface" to "#E3E1E9",
    "colorSurfaceVariant" to "#1C1C22",
    "colorOnSurfaceVariant" to "#C7C5D0",
    "colorSurfaceContainerLowest" to "#0A0A0D",
    "colorSurfaceContainerLow" to "#121216",
    "colorSurfaceContainer" to "#16161B",
    "colorSurfaceContainerHigh" to "#1E1E24",
    "colorSurfaceContainerHighest" to "#26262D",
    "colorSurfaceDim" to "#0E0E12",
    "colorSurfaceBright" to "#383840",
    "colorPrimary" to "#B8D4F0",
    "colorOnPrimary" to "#0A1622",
    "colorPrimaryContainer" to "#2E4A66",
    "colorOnPrimaryContainer" to "#D6E4F5",
    "colorSecondary" to "#A3B1C6",
    "colorOnSecondary" to "#18202B",
    "colorSecondaryContainer" to "#35404E",
    "colorOnSecondaryContainer" to "#D6E1EF",
    "colorTertiary" to "#9FD8CD",
    "colorOnTertiary" to "#0C211E",
    "colorTertiaryContainer" to "#2A4A44",
    "colorOnTertiaryContainer" to "#D3F0EA",
    "colorError" to "#FFB4AB",
    "colorOnError" to "#690005",
    "colorErrorContainer" to "#93000A",
    "colorOnErrorContainer" to "#FFDAD6",
    "colorOutline" to "#8E8E98",
    "colorOutlineVariant" to "#44444C",
    "colorSurfaceInverse" to "#E3E1E9",
    "colorOnSurfaceInverse" to "#1A1A20",
    "colorPrimaryInverse" to "#6B8DB8",
    "colorPrimaryFixed" to "#D8E4FB",
    "colorOnPrimaryFixed" to "#0A2456",
    "colorPrimaryFixedDim" to "#B9CDF6",
    "colorOnPrimaryFixedVariant" to "#24467E",
    "colorSecondaryFixed" to "#FFD9E8",
    "colorOnSecondaryFixed" to "#3E0B29",
    "colorSecondaryFixedDim" to "#E4B7CD",
    "colorOnSecondaryFixedVariant" to "#5F2E4C",
    "colorTertiaryFixed" to "#E4DDFA",
    "colorOnTertiaryFixed" to "#2A1A55",
    "colorTertiaryFixedDim" to "#C6BEE9",
    "colorOnTertiaryFixedVariant" to "#453478",
    "colorOk" to "#96D5A6",
    "colorOnOk" to "#00391C",
    "colorOkContainer" to "#12512E",
    "colorOnOkContainer" to "#B1F1C1",
)

private val lightGlassColors = listOf(
    "android:windowBackground" to "#F4F6FB",
    "android:colorBackground" to "#F4F6FB",
    "colorOnBackground" to "#191B21",
    "colorSurface" to "#F9FAFE",
    "colorOnSurface" to "#1A1B21",
    "colorSurfaceVariant" to "#E3E6EF",
    "colorOnSurfaceVariant" to "#454854",
    "colorSurfaceContainerLowest" to "#FFFFFF",
    "colorSurfaceContainerLow" to "#F1F3FA",
    "colorSurfaceContainer" to "#EBEEF7",
    "colorSurfaceContainerHigh" to "#E5E8F2",
    "colorSurfaceContainerHighest" to "#DFE2ED",
    "colorSurfaceDim" to "#D9DCE6",
    "colorSurfaceBright" to "#FFFFFF",
    "colorPrimary" to "#4470CC",
    "colorOnPrimary" to "#FFFFFF",
    "colorPrimaryContainer" to "#D8E4FB",
    "colorOnPrimaryContainer" to "#0E2E63",
    "colorSecondary" to "#AD5587",
    "colorOnSecondary" to "#FFFFFF",
    "colorSecondaryContainer" to "#FFD9E8",
    "colorOnSecondaryContainer" to "#3E0B29",
    "colorTertiary" to "#7A6FC6",
    "colorOnTertiary" to "#FFFFFF",
    "colorTertiaryContainer" to "#E4DDFA",
    "colorOnTertiaryContainer" to "#2A1A55",
    "colorError" to "#BA1A1A",
    "colorOnError" to "#FFFFFF",
    "colorErrorContainer" to "#FFDAD6",
    "colorOnErrorContainer" to "#410002",
    "colorOutline" to "#767983",
    "colorOutlineVariant" to "#C6C9D3",
    "colorSurfaceInverse" to "#2C2E37",
    "colorOnSurfaceInverse" to "#F0F2F8",
    "colorPrimaryInverse" to "#B3C8F5",
    "colorPrimaryFixed" to "#D8E4FB",
    "colorOnPrimaryFixed" to "#0A2456",
    "colorPrimaryFixedDim" to "#B9CDF6",
    "colorOnPrimaryFixedVariant" to "#24467E",
    "colorSecondaryFixed" to "#FFD9E8",
    "colorOnSecondaryFixed" to "#3E0B29",
    "colorSecondaryFixedDim" to "#E4B7CD",
    "colorOnSecondaryFixedVariant" to "#5F2E4C",
    "colorTertiaryFixed" to "#E4DDFA",
    "colorOnTertiaryFixed" to "#2A1A55",
    "colorTertiaryFixedDim" to "#C6BEE9",
    "colorOnTertiaryFixedVariant" to "#453478",
    "colorOk" to "#2E6A44",
    "colorOnOk" to "#FFFFFF",
    "colorOkContainer" to "#B1F1C1",
    "colorOnOkContainer" to "#12512E",
)

@Suppress("unused")
val liquidGlassThemePatch = patch(
    name = "Liquid glass themes",
    description = "Adds two liquid glass themes, a dark black translucent glass and a light " +
        "frosted glass with soft pink and blue accents, selectable from a theme button with " +
        "the BLACK 9 CLOUD emblem on the home screen.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LIBRETORRENT)

    extendWith("extensions/libretorrent.mpe")

    execute {
        // Strings referenced by the theme button and the theme picker dialog.
        // copy = false adds them to the resource table without decoding the file, so no
        // existing string can be lost.
        resourceXml("res/values/strings.xml", copy = false).use { strings ->
            listOf(
                "morphe_glass_theme" to "Theme",
                "morphe_glass_dialog_title" to "Theme",
                "morphe_glass_default" to "App default",
                "morphe_glass_dark" to "Liquid glass (dark)",
                "morphe_glass_light" to "Liquid glass (frosted)",
            ).forEach { (name, value) ->
                strings.root.appendChild("string") {
                    setAttribute("name", name)
                    text = value
                }
            }
        }

        // The theme button, first in the SearchBar menu so it shows as an action icon.
        // The showAsAction namespace prefix depends on the resource decoder.
        resourceXml("res/menu/home.xml").use { menu ->
            val pauseItem = menu.elementByAttribute("android:id", "@id/pause_all_menu")
            val showAsActionAttribute = pauseItem.attributeNames.single { it.endsWith(":showAsAction") }

            menu.root.insertChild(0, "item") {
                setAttribute("android:id", "@+id/morphe_glass_menu")
                setAttribute("android:contentDescription", "@string/morphe_glass_theme")
                setAttribute("android:icon", "@drawable/b9c_emblem")
                setAttribute("android:title", "@string/morphe_glass_theme")
                setAttribute(showAsActionAttribute, "always")
            }
        }

        // The two glass themes. Parented to BaseTheme for the app's nav animations, dialog
        // theme, SearchBar style and preference theme, with every color role pinned above.
        // The decoder names values files after the resource type, so styles must be appended
        // to styles.xml: ARSCLIB derives the type from the file name, so themes.xml would be
        // encoded as type "theme" and the style IDs would never resolve.
        // copy = false merges the new styles in without decoding the existing ones.
        resourceXml("res/values/styles.xml", copy = false).use { styles ->
            listOf(
                "MorpheGlassDark" to darkGlassColors,
                "MorpheGlassLight" to lightGlassColors,
            ).forEach { (styleName, colors) ->
                styles.root.appendChild("style") {
                    setAttribute("name", styleName)
                    setAttribute("parent", "BaseTheme")
                    colors.forEach { (name, value) ->
                        appendChild("item") {
                            setAttribute("name", name)
                            text = value
                        }
                    }
                }
            }
        }

        // The BLACK 9 CLOUD emblem of the theme button.
        val emblem = inputStreamFromBundledResource("libretorrent/drawable", "b9c_emblem.png")
            ?: throw PatchException("Missing bundled LibreTorrent emblem")
        emblem.use { stream ->
            resourceFile("res/drawable/b9c_emblem.png", false).writeBytes(stream.readBytes())
        }

        // Apply the selected glass theme right after the app sets its own theme.
        SetupThemeFingerprint.let { fingerprint ->
            fingerprint.method.apply {
                val setThemeIndex = fingerprint.instructionMatches[0].index
                val setTheme = getInstruction<FiveRegisterInstruction>(setThemeIndex)
                addInstruction(
                    setThemeIndex + 1,
                    "invoke-static { v${setTheme.registerC} }, " +
                        "$EXTENSION_CLASS->applyTheme(Landroid/app/Activity;)V",
                )
            }
        }

        // Let the glass theme decide the system bar icon contrast.
        IsNightModeActiveFingerprint.method.addInstructionsWithLabels(
            0,
            """
                invoke-static { v1 }, $EXTENSION_CLASS->glassNightModeOverride(Landroid/content/Context;)I
                move-result v0
                if-ltz v0, :morphe_glass_night_original
                return v0
                :morphe_glass_night_original
                nop
            """.trimIndent(),
        )

        // Consume the click of the glass theme button before the app's own menu handling.
        HomeMenuItemClickListenerFingerprint.method.addInstructionsWithLabels(
            0,
            """
                invoke-virtual { v1 }, Landroidx/fragment/app/Fragment;->requireContext()Landroid/content/Context;
                move-result-object v0
                invoke-static { v0, v2 }, $EXTENSION_CLASS->onHomeMenuItem(Landroid/content/Context;Landroid/view/MenuItem;)Z
                move-result v0
                if-eqz v0, :morphe_glass_menu_original
                return v0
                :morphe_glass_menu_original
                nop
            """.trimIndent(),
        )

        setExtensionIsPatchIncluded(EXTENSION_CLASS)
    }
}
