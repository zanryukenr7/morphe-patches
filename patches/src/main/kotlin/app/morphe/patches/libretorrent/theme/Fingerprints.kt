/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.libretorrent.theme

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import com.android.tools.smali.dexlib2.Opcode

/**
 * `ThemeActivity.setupTheme()` — chooses the app theme and calls `setTheme(I)V` right before
 * its `return-void`. The glass hook is inserted after that call.
 */
internal object SetupThemeFingerprint : Fingerprint(
    definingClass = "Lorg/proninyaroslav/libretorrent/ui/base/ThemeActivity;",
    name = "setupTheme",
    returnType = "V",
    parameters = listOf(),
    filters = listOf(
        methodCall(
            opcode = Opcode.INVOKE_VIRTUAL,
            name = "setTheme",
            returnType = "V",
            parameters = listOf("I"),
        ),
    ),
)

/**
 * `HomeFragment.onMenuItemClickListener(MenuItem)Z` — receives every click of the SearchBar menu,
 * including the added glass theme button. The hook is prepended so it can consume the click first.
 */
internal object HomeMenuItemClickListenerFingerprint : Fingerprint(
    definingClass = "Lorg/proninyaroslav/libretorrent/ui/home/HomeFragment;",
    name = "onMenuItemClickListener",
    returnType = "Z",
    parameters = listOf("Landroid/view/MenuItem;"),
)

/**
 * `ThemeActivity.isNightModeActive()Z` — reads the system uiMode night bit. Used by
 * `enableEdgeToEdge` to pick light/dark system bar icons, so a glass theme forces its own
 * value here while the override is active.
 */
internal object IsNightModeActiveFingerprint : Fingerprint(
    definingClass = "Lorg/proninyaroslav/libretorrent/ui/base/ThemeActivity;",
    name = "isNightModeActive",
    returnType = "Z",
    parameters = listOf(),
)
