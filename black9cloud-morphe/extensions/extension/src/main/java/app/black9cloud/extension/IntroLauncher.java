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
    private static boolean deferred;
    private static Context deferredContext;

    private IntroLauncher() {
    }

    /**
     * Shows the intro, now, or once the storage of the app is unlocked when the encrypted
     * storage patch is applied and the app is locked, so the password screen comes first.
     */
    static void show(Context context) {
        if (shown) {
            return;
        }
        try {
            // The configuration of the encrypted storage patch is written into the app when it is
            // patched, so it tells whether that patch is applied even before the app start hook of
            // that patch has run, whichever of the two hooks the patcher put first.
            if (B9CProps.read(context, "b9c_crypto.properties") != null && !B9CCrypto.isUnlocked()) {
                deferred = true;
                deferredContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
                return;
            }
        } catch (Throwable ignored) {
            // The encryption is not there: show the intro now.
        }
        shown = true;
        start(context);
    }

    /** Shows the intro that was held back while the app was locked. */
    static void showDeferred(Context context) {
        if (!deferred || shown) {
            return;
        }
        deferred = false;
        shown = true;
        start(deferredContext != null ? deferredContext : context);
    }

    private static void start(Context context) {
        try {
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
            context.startActivity(intent);
        } catch (Throwable ignored) {
            // The app may not allow an activity to start yet. Never crash the app for the intro.
        }
    }
}
