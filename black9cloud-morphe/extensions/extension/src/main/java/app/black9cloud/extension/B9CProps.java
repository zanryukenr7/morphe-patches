package app.black9cloud.extension;

import android.content.Context;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Reads the configuration files a patch writes into the assets of the app.
 *
 * Patches bake their options into these files, so the extension code has no settings of its
 * own and nothing has to be stored in the app by the patcher.
 */
final class B9CProps {

    private B9CProps() {
    }

    /**
     * @return The properties of the asset, or null if the app has no such asset.
     */
    static Properties read(Context context, String fileName) {
        try (InputStream stream = context.getAssets().open(fileName)) {
            Properties properties = new Properties();
            // Properties.load(InputStream) assumes ISO-8859-1; patch assets are UTF-8.
            properties.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            return properties;
        } catch (IOException e) {
            return null;
        }
    }

    /** @return The value of the key, or [fallback] when the app has no such asset or key. */
    static boolean bool(Properties properties, String key, boolean fallback) {
        String value = properties == null ? null : properties.getProperty(key);
        return value == null ? fallback : Boolean.parseBoolean(value.trim());
    }

    static int integer(Properties properties, String key, int fallback) {
        try {
            String value = properties == null ? null : properties.getProperty(key);
            return value == null ? fallback : Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static long longer(Properties properties, String key, long fallback) {
        try {
            String value = properties == null ? null : properties.getProperty(key);
            return value == null ? fallback : Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** @return The value of the key, or [fallback] when the app has no such asset or key. */
    static String string(Properties properties, String key, String fallback) {
        String value = properties == null ? null : properties.getProperty(key);
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }
}
