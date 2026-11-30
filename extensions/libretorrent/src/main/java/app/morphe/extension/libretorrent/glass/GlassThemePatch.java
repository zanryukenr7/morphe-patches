/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.libretorrent.glass;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.view.MenuItem;

/**
 * Runtime half of the LibreTorrent liquid glass themes patch.
 *
 * <p>Kept free of app classes: styles, strings and menu ids are looked up by name at runtime,
 * because the patch adds them to the APK without a compiled R class.
 */
public final class GlassThemePatch {
    private static final String PREFS_NAME = "morphe_glass";
    private static final String KEY_MODE = "mode";
    private static final String MODE_DEFAULT = "default";
    private static final String MODE_DARK = "dark";
    private static final String MODE_LIGHT = "light";

    private GlassThemePatch() {
    }

    /** Rewritten by the patcher to {@code true} when the patch is applied. */
    public static boolean isPatchIncluded() {
        return false;
    }

    /** Called right after the app's own {@code setTheme} in {@code ThemeActivity.setupTheme}. */
    public static void applyTheme(Activity activity) {
        String mode = prefs(activity).getString(KEY_MODE, MODE_DEFAULT);
        String styleName;
        if (MODE_DARK.equals(mode)) {
            styleName = "MorpheGlassDark";
        } else if (MODE_LIGHT.equals(mode)) {
            styleName = "MorpheGlassLight";
        } else {
            return;
        }
        int style = activity.getResources()
                .getIdentifier(styleName, "style", activity.getPackageName());
        if (style != 0) {
            activity.setTheme(style);
        }
    }

    /** Consumes the glass theme button of the home SearchBar menu and opens the picker. */
    public static boolean onHomeMenuItem(Context context, MenuItem item) {
        int menuId = context.getResources()
                .getIdentifier("morphe_glass_menu", "id", context.getPackageName());
        if (menuId == 0 || item.getItemId() != menuId) {
            return false;
        }
        showThemeDialog(context);
        return true;
    }

    /**
     * System bar icon contrast override for {@code ThemeActivity.isNightModeActive}:
     * 1 = dark icons off (light icons), 0 = light icons off (dark icons),
     * -1 = no override, keep the system uiMode result.
     */
    public static int glassNightModeOverride(Context context) {
        String mode = prefs(context).getString(KEY_MODE, MODE_DEFAULT);
        if (MODE_DARK.equals(mode)) {
            return 1;
        }
        if (MODE_LIGHT.equals(mode)) {
            return 0;
        }
        return -1;
    }

    private static void showThemeDialog(final Context context) {
        final SharedPreferences sharedPreferences = prefs(context);
        String current = sharedPreferences.getString(KEY_MODE, MODE_DEFAULT);
        int checked;
        if (MODE_DARK.equals(current)) {
            checked = 1;
        } else if (MODE_LIGHT.equals(current)) {
            checked = 2;
        } else {
            checked = 0;
        }
        String[] entries = {
                string(context, "morphe_glass_default", "App default"),
                string(context, "morphe_glass_dark", "Liquid glass (dark)"),
                string(context, "morphe_glass_light", "Liquid glass (frosted)"),
        };
        new AlertDialog.Builder(context)
                .setTitle(string(context, "morphe_glass_dialog_title", "Theme"))
                .setSingleChoiceItems(entries, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String mode;
                        if (which == 1) {
                            mode = MODE_DARK;
                        } else if (which == 2) {
                            mode = MODE_LIGHT;
                        } else {
                            mode = MODE_DEFAULT;
                        }
                        sharedPreferences.edit().putString(KEY_MODE, mode).apply();
                        dialog.dismiss();
                        if (context instanceof Activity) {
                            ((Activity) context).recreate();
                        }
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String string(Context context, String name, String fallback) {
        int id = context.getResources().getIdentifier(name, "string", context.getPackageName());
        return id != 0 ? context.getString(id) : fallback;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
