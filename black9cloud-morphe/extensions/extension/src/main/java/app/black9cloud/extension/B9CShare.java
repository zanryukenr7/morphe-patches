package app.black9cloud.extension;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Where the exports of {@link B9CBackup} go: the public Downloads folder, and sharing files
 * with other apps through {@link B9CShareProvider}.
 *
 * A file shared in plain text lives in the cache directory of the app only, and is deleted
 * after a few minutes, whether the app still runs or not.
 */
final class B9CShare {

    static final String DIRECTORY_NAME = "b9c-share";
    static final long TEMPORARY_MILLIS = 5 * 60_000L;
    static final long BACKUP_MILLIS = 60 * 60_000L;

    /** The folder of the public Downloads directory the exports go to. */
    static final String DOWNLOADS_FOLDER = Environment.DIRECTORY_DOWNLOADS + "/BLACK 9 CLOUD";

    private B9CShare() {
    }

    /** Something to write to a stream. */
    interface Writer {
        void writeTo(OutputStream out) throws IOException;
    }

    /**
     * Writes a file to the Downloads folder of the device with exactly the given name, without
     * asking the user where, so no file picker can rename it.
     *
     * @return False on devices before Android 10, or when the Downloads folder cannot be written,
     *         so the caller falls back to the file picker.
     */
    static boolean writeToDownloads(Context context, String fileName, String mime, Writer writer)
            throws IOException {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false;
        }
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
        values.put(MediaStore.Downloads.MIME_TYPE, mime);
        values.put(MediaStore.Downloads.RELATIVE_PATH, DOWNLOADS_FOLDER);
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            return false;
        }

        boolean written = false;
        try (OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) {
                throw new IOException("The Downloads folder cannot be written");
            }
            writer.writeTo(out);
            out.flush();
            written = true;
        } finally {
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            resolver.update(uri, done, null, null);
            if (!written) {
                resolver.delete(uri, null, null);
            }
        }
        return true;
    }

    /** @return The directory the files shared with other apps live in, created if needed. */
    static File shareDirectory(Context context) throws IOException {
        File cache = context.getCacheDir();
        if (cache == null) {
            throw new IOException("The cache directory of the app cannot be found");
        }
        File directory = new File(cache, DIRECTORY_NAME);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("The share directory cannot be created");
        }
        return directory;
    }

    /**
     * @return A new, empty file in the share directory with the given name. It is marked to be
     *         deleted within the hour right away, so a cleanup that runs before the caller sets
     *         the real lifetime cannot take it away.
     */
    static File newShareFile(Context context, String name) throws IOException {
        String unique = System.currentTimeMillis() + "-" + name.replaceAll("[^A-Za-z0-9._-]", "_");
        File file = new File(shareDirectory(context), unique);
        try (OutputStream out = new FileOutputStream(file)) {
            // Created empty.
        }
        writeLifetime(file, System.currentTimeMillis() + BACKUP_MILLIS);
        return file;
    }

    /** Marks the file for deletion after [millis], also when the app is killed before. */
    static void expire(File file, long millis) {
        writeLifetime(file, System.currentTimeMillis() + millis);
        new Handler(Looper.getMainLooper()).postDelayed(() -> delete(file), millis);
    }

    private static void writeLifetime(File file, long until) {
        try (FileOutputStream out = new FileOutputStream(file.getAbsolutePath() + ".expires")) {
            out.write(String.valueOf(until).getBytes("UTF-8"));
        } catch (IOException ignored) {
            // The cleanup on the next launch will not know when to delete it. Delete it now then.
            delete(file);
        }
    }

    /** Deletes the shared files whose time is over. Called before every share. */
    static void cleanup(Context context) {
        try {
            File[] entries = shareDirectory(context).listFiles();
            if (entries == null) {
                return;
            }
            long now = System.currentTimeMillis();
            for (File file : entries) {
                if (file.getName().endsWith(".expires")) {
                    continue;
                }
                long expiry = readExpiry(file);
                if (expiry <= now) {
                    delete(file);
                }
            }
        } catch (IOException ignored) {
            // No share directory, nothing to clean.
        }
    }

    private static long readExpiry(File file) {
        File marker = new File(file.getAbsolutePath() + ".expires");
        if (!marker.isFile()) {
            return 0;
        }
        try (FileInputStream in = new FileInputStream(marker)) {
            byte[] bytes = new byte[(int) Math.min(marker.length(), 64)];
            int read = in.read(bytes);
            return Long.parseLong(new String(bytes, 0, Math.max(read, 0), "UTF-8").trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static void delete(File file) {
        file.delete();
        new File(file.getAbsolutePath() + ".expires").delete();
    }

    /** @return The URI other apps read the file through. */
    static Uri uri(Context context, File file) {
        return Uri.parse("content://" + context.getPackageName() + ".b9c.share/" + file.getName());
    }

    /** Opens the share sheet of the device with the file. */
    static void share(Context context, File file, String mime, String title) {
        cleanup(context);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(mime);
        intent.putExtra(Intent.EXTRA_STREAM, uri(context, file));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {
            // No app to share with.
        }
    }
}
