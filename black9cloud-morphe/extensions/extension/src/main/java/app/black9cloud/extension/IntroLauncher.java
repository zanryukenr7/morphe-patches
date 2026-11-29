package app.black9cloud.extension;

import android.content.Context;
import android.content.Intent;

import java.util.Properties;

/**
 * Shows the BLACK 9 CLOUD intro screen once per app launch.
 *
 * A patch calls this at the start of {@code Application.onCreate()}, so the intro activity
 * starts on top of the launcher activity of the app and reveals it when it finishes.
 */
final class IntroLauncher {

    /**
     * The intro shows on a cold launch only, not when the app returns from the background.
     */
    private static boolean shown;

    private IntroLauncher() {
    }

    static void show(Context context) {
        if (shown) {
            return;
        }
        shown = true;

        Properties properties = B9CProps.read(context, "b9c_intro.properties");
        if (properties == null || !B9CProps.bool(properties, "enabled", true)) {
            return;
        }

        Intent intent = new Intent(context, B9CIntroActivity.class);
        intent.putExtra(
                B9CIntroActivity.EXTRA_DURATION_MS,
                B9CProps.longer(properties, "durationMs", 1500L));
        intent.putExtra(
                B9CIntroActivity.EXTRA_SHOW_TAGLINE,
                B9CProps.bool(properties, "showTagline", true));
        intent.putExtra(
                B9CIntroActivity.EXTRA_BACKGROUND_COLOR,
                properties.getProperty("bgColor", "#FFFFFF").trim());
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);

        try {
            context.startActivity(intent);
        } catch (Exception e) {
            // The app may not allow an activity to start yet. Never crash the app for the intro.
        }
    }
}
