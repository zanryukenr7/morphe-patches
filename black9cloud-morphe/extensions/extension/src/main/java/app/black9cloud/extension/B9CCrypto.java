package app.black9cloud.extension;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Environment;
import android.os.Bundle;
import android.os.Looper;
import android.system.Os;
import android.system.OsConstants;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import android.util.Base64;

/**
 * Per-app encryption at rest: the preferences, and the files the app stores in its private
 * directory, are AES-256-GCM encrypted without the app knowing.
 *
 * The patch routes these calls of the app through this class:
 * <ul>
 *   <li>{@code Context.getSharedPreferences} and {@code Activity.getPreferences},</li>
 *   <li>{@code Context.openFileOutput} and {@code Context.openFileInput},</li>
 *   <li>the constructors of {@code FileOutputStream}, {@code FileInputStream}, {@code FileReader},
 *       {@code FileWriter}, {@code PrintWriter} and {@code PrintStream} that take a file or a
 *       path, replaced by those of the classes of {@link B9CFileStreams},</li>
 *   <li>{@code File.length}, {@code BitmapFactory.decodeFile} and the file methods of
 *       {@code java.nio.file.Files},</li>
 *   <li>the external storage directories of the app, which point into its private, encrypted
 *       directory, so nothing it saves is visible to other apps.</li>
 * </ul>
 * Encrypted files carry a marker, so files written before the patch, or by code that opens files
 * by path inside the framework, are still read correctly.
 *
 * The password screen is {@link B9CLockScreen}, a view on top of the activity of the app that is
 * in front, so no activity of the extension is started while the app starts.
 *
 * The key is derived from the password and is held in memory only while the app is unlocked.
 * While the app is locked, nothing encrypted is ever destroyed and nothing throws: encrypted
 * files read from the main thread are empty, files read from another thread wait for the password,
 * and files written are written in plain text and encrypted once the app is unlocked.
 * Encrypted backups are made with {@link B9CBackup}.
 */
public final class B9CCrypto {

    static final String PREFS_NAME = "b9c_state";
    static final String KEY_SALT = "b9c_salt";
    static final String KEY_VERIFIER = "b9c_verifier";

    /** Prefix of an encrypted preference value, followed by the type letter and a colon. */
    private static final String MARKER = "b9c1";

    private static final char TYPE_STRING = 's';
    private static final char TYPE_STRING_SET = 't';
    private static final char TYPE_BOOLEAN = 'b';
    private static final char TYPE_INT = 'i';
    private static final char TYPE_LONG = 'l';
    private static final char TYPE_FLOAT = 'f';

    private static final String SET_SEPARATOR = "\u0001";

    /** Marks an encrypted file: the marker, the 12 byte IV, then the ciphertext with its tag. */
    private static final byte[] FILE_MARKER = {'B', '9', 'C', 'F'};

    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_TAG_LENGTH = 16;
    private static final int FILE_HEADER_LENGTH = FILE_MARKER.length + GCM_IV_LENGTH;
    private static final int KEY_BITS = 256;
    private static final int ITERATIONS = 600000;

    private static volatile byte[] masterKey;
    private static final Object unlockMonitor = new Object();
    private static int startedActivities;
    private static long lastBackgroundTime;
    private static boolean callbacksRegistered;
    private static boolean shortcutPublished;
    private static boolean sweepStarted;

    /** The application, its data directory and the policy, set when the app starts. */
    private static Context app;
    private static File dataDirectory;
    private static String dataDirectoryPath;
    private static boolean encryptMedia;

    /** Files with these names are stored as they are, because players and viewers open them by path. */
    private static final Set<String> MEDIA_EXTENSIONS = new HashSet<>(Arrays.asList(
            "mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac",
            "mp4", "m4v", "mkv", "webm", "avi", "mov", "3gp", "3g2", "ts", "mpg", "mpeg",
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "pdf"));

    /** The activity of the app that is in front, so it can be locked from the menu. */
    private static WeakReference<Activity> foreground = new WeakReference<>(null);

    /** Activities of the app that were created while it was locked, to recreate on unlock. */
    private static final List<WeakReference<Activity>> createdWhileLocked = new ArrayList<>();

    /** The wrapped preferences by name, so the app gets the same object for the same file. */
    private static final Map<String, SharedPreferences> wrappedPreferences = new HashMap<>();

    private B9CCrypto() {
    }

    // region App start

    /**
     * Called by the patched app at the start of {@code Application.onCreate()}. Never throws,
     * because the app must start even if everything here fails.
     */
    public static void gate(Context context) {
        try {
            Properties properties = B9CProps.read(context, "b9c_crypto.properties");
            if (properties == null) {
                return;
            }

            Context application = context instanceof Application ? context : context.getApplicationContext();
            if (application == null) {
                application = context;
            }

            File files = application.getFilesDir();
            dataDirectory = files == null ? null : files.getParentFile();
            dataDirectoryPath = dataDirectory == null ? null : canonical(dataDirectory);
            encryptMedia = B9CProps.bool(properties, "encryptMedia", false);
            if (app == null) {
                app = application;
            }
            B9COverlay.configure(B9CProps.bool(properties, "overlay", true));

            if (!callbacksRegistered && application instanceof Application) {
                callbacksRegistered = true;
                ((Application) application).registerActivityLifecycleCallbacks(new LifecycleCallbacks(
                        B9CProps.bool(properties, "autoLock", false),
                        B9CProps.integer(properties, "autoLockMinutes", 5),
                        B9CProps.bool(properties, "shortcut", false)));
            }
        } catch (Throwable ignored) {
            // Never crash the app for the encryption.
        }
    }

    /** @return True if the patch installed the encryption in this app. */
    public static boolean isInstalled() {
        return app != null;
    }

    /**
     * Adds a long-press shortcut to the icon of the app that opens the BLACK 9 CLOUD menu.
     * Nothing happens on launchers that do not support shortcuts.
     */
    private static void publishSettingsShortcut(Context context) {
        if (shortcutPublished || Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
            return;
        }

        Context application = app != null ? app : applicationContext(context);
        try {
            ShortcutManager manager = application.getSystemService(ShortcutManager.class);
            if (manager == null) {
                return;
            }

            Intent intent = new Intent(application, B9CSettingsActivity.class);
            intent.setAction(Intent.ACTION_MAIN);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

            int icon = resourceId(application, "b9c_dragon", 0);
            Icon image;
            Bitmap emblem = icon == 0 ? B9CEmblem.white() : null;
            if (icon != 0) {
                image = Icon.createWithResource(application, icon);
            } else if (emblem != null) {
                image = Icon.createWithBitmap(emblem);
            } else {
                image = Icon.createWithResource(application, android.R.drawable.ic_secure);
            }
            ShortcutInfo shortcut = new ShortcutInfo.Builder(application, "b9c_menu")
                    .setShortLabel("B9C menu")
                    .setLongLabel("BLACK 9 CLOUD: backup, export and lock")
                    .setIcon(image)
                    .setIntent(intent)
                    .build();

            // Fails without harm while the app is in the background; it is tried again when an
            // activity of the app resumes.
            if (manager.addDynamicShortcuts(Collections.singletonList(shortcut))) {
                shortcutPublished = true;
            }
        } catch (Exception ignored) {
            // A launcher without shortcut support. The menu stays reachable through the dragon button.
        }
    }

    /** @return The resource of the app with that name, or [fallback] if the app has none. */
    static int resourceId(Context context, String name, int fallback) {
        try {
            int id = context.getResources().getIdentifier(name, "drawable", context.getPackageName());
            return id == 0 ? fallback : id;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    /** @return True while the password of this app was entered in this process. */
    public static boolean isUnlocked() {
        return masterKey != null;
    }

    static void unlock(byte[] key) {
        synchronized (unlockMonitor) {
            masterKey = key;
            unlockMonitor.notifyAll();
        }
    }

    /** Checks the app's master password again before a destructive action. */
    static boolean verifyMasterPassword(Context context, char[] password) {
        byte[] key = null;
        byte[] expected = null;
        byte[] actual = null;
        try {
            SharedPreferences preferences = state(context);
            String saltText = preferences.getString(KEY_SALT, null);
            String verifierText = preferences.getString(KEY_VERIFIER, null);
            if (saltText == null || verifierText == null) {
                return false;
            }
            byte[] salt = decode(saltText);
            expected = decode(verifierText);
            key = deriveOrNull(password, salt);
            actual = key == null ? null : sha256OrNull(key);
            return actual != null && expected != null && MessageDigest.isEqual(actual, expected);
        } catch (Exception e) {
            return false;
        } finally {
            if (key != null) Arrays.fill(key, (byte) 0);
            if (expected != null) Arrays.fill(expected, (byte) 0);
            if (actual != null) Arrays.fill(actual, (byte) 0);
            if (password != null) Arrays.fill(password, '\0');
        }
    }

    /**
     * Best-effort overwrite and deletion of every entry below this app's private data directory.
     * Android flash storage may retain old physical blocks, so this is not a forensic-erasure
     * guarantee. Symlinks are unlinked without following them; other apps are never traversed.
     *
     * @return A human-readable summary, including paths that could not be wiped.
     */
    static String overwriteAndDeleteAppData(Context context) {
        File files = context.getFilesDir();
        File root = files == null ? null : files.getParentFile();
        if (root == null) {
            return "The app data directory could not be located.";
        }
        try {
            root = root.getCanonicalFile();
            String expected = context.getApplicationInfo().dataDir;
            if (expected == null || !root.equals(new File(expected).getCanonicalFile())) {
                return "Safety check failed: the target is not this app's private data directory.";
            }
        } catch (IOException e) {
            return "The app data directory could not be verified.";
        }

        WipeStats stats = new WipeStats();
        List<File> roots = new ArrayList<>();
        roots.add(root);
        // Also wipe this package's own external files/cache/media directories. Resolve them from
        // the unwrapped Android context; never walk a shared storage root or another package.
        Context raw = baseContext(applicationContext(context));
        addOwnedRoots(roots, raw.getExternalFilesDirs(null));
        addOwnedRoots(roots, raw.getExternalCacheDirs());
        addOwnedRoots(roots, raw.getExternalMediaDirs());
        for (File wipeRoot : roots) {
            File[] children = wipeRoot.listFiles();
            if (children == null) {
                stats.failures.add(wipeRoot.getName() + " (directory unavailable)");
                continue;
            }
            for (File child : children) {
                wipeNode(child, wipeRoot, stats);
            }
        }
        if (stats.failures.isEmpty()) {
            return "Best-effort wipe completed: " + stats.overwritten + " files overwritten and deleted. "
                    + "Android flash storage may retain old physical blocks.";
        }
        StringBuilder result = new StringBuilder("Wipe was partial: ")
                .append(stats.overwritten).append(" files overwritten and deleted. Could not wipe: ");
        for (int i = 0; i < stats.failures.size() && i < 8; i++) {
            if (i > 0) result.append(", ");
            result.append(stats.failures.get(i));
        }
        if (stats.failures.size() > 8) result.append(" and ").append(stats.failures.size() - 8).append(" more");
        return result.toString();
    }

    private static void addOwnedRoots(List<File> roots, File[] candidates) {
        if (candidates == null) return;
        for (File candidate : candidates) {
            if (candidate == null) continue;
            try {
                File canonical = candidate.getCanonicalFile();
                if (canonical.isDirectory() && !roots.contains(canonical)) roots.add(canonical);
            } catch (IOException ignored) {
                // A missing or unavailable app-specific external volume is not traversed.
            }
        }
    }

    private static final class WipeStats {
        int overwritten;
        final List<String> failures = new ArrayList<>();
    }

    private static void wipeNode(File entry, File root, WipeStats stats) {
        String path = entry.getAbsolutePath();
        try {
            android.system.StructStat stat = Os.lstat(path);
            if (OsConstants.S_ISLNK(stat.st_mode)) {
                if (!entry.delete()) stats.failures.add(entry.getName());
                return;
            }
            File canonical = entry.getCanonicalFile();
            if (!canonical.getPath().startsWith(root.getPath() + File.separator)) {
                stats.failures.add(entry.getName() + " (outside app directory; not followed)");
                return;
            }
            if (OsConstants.S_ISDIR(stat.st_mode)) {
                File[] children = entry.listFiles();
                if (children != null) {
                    for (File child : children) wipeNode(child, root, stats);
                }
                if (!entry.delete()) stats.failures.add(entry.getName() + " (directory)");
                return;
            }
            if (!OsConstants.S_ISREG(stat.st_mode)) {
                if (!entry.delete()) stats.failures.add(entry.getName() + " (special file)");
                return;
            }

            long length = entry.length();
            try (RandomAccessFile file = new RandomAccessFile(entry, "rw")) {
                SecureRandom random = new SecureRandom();
                byte[] buffer = new byte[64 * 1024];
                long remaining = length;
                file.seek(0);
                while (remaining > 0) {
                    random.nextBytes(buffer);
                    int count = (int) Math.min((long) buffer.length, remaining);
                    file.write(buffer, 0, count);
                    remaining -= count;
                }
                file.getFD().sync();
                Arrays.fill(buffer, (byte) 0);
            }
            if (!entry.delete()) {
                stats.failures.add(entry.getName() + " (overwritten, delete failed)");
            } else {
                stats.overwritten++;
            }
        } catch (Exception e) {
            stats.failures.add(entry.getName());
        }
    }

    /** Drops the key. Everything that is stored encrypted is unreadable until the next unlock. */
    public static void lock() {
        synchronized (unlockMonitor) {
            byte[] key = masterKey;
            if (key != null) {
                Arrays.fill(key, (byte) 0);
            }
            masterKey = null;
        }
        B9COverlay.dismissMenu();
    }

    /**
     * Locks the app and asks for the password again, from the menu of the dragon button. The
     * password screen is drawn on top of the activity of the app that is in front next.
     */
    public static void lockNow(Context context) {
        lock();
        Activity activity = foreground.get();
        if (activity != null) {
            B9CLockScreen.attach(activity);
        }
    }

    /**
     * Called by the password screen after the password was accepted. Activities of the app that
     * were created while it was locked are recreated, so they load the decrypted data, and the
     * files the app stored in plain text while it was locked are encrypted.
     */
    static void onUnlocked(Context context, boolean relaunch) {
        List<Activity> stale = new ArrayList<>();
        synchronized (createdWhileLocked) {
            for (WeakReference<Activity> reference : createdWhileLocked) {
                Activity activity = reference.get();
                if (activity != null && !activity.isFinishing()) {
                    stale.add(activity);
                }
            }
            createdWhileLocked.clear();
        }

        for (Activity activity : stale) {
            try {
                activity.recreate();
            } catch (Exception ignored) {
                // The activity may be finishing already.
            }
        }

        startSweep();
        B9CShare.cleanup(context);
    }

    /**
     * Encrypts, once per process, the files the app stored in plain text below its files
     * directory: those it wrote before the patch, and those it wrote while it was locked.
     */
    private static void startSweep() {
        if (sweepStarted || app == null) {
            return;
        }
        sweepStarted = true;
        Thread thread = new Thread(B9CCrypto::sweepPlainFiles, "b9c-sweep");
        thread.setDaemon(true);
        thread.start();
    }

    private static void sweepPlainFiles() {
        File files = app.getFilesDir();
        if (files == null || masterKey == null) {
            return;
        }
        sweep(files, 0);
    }

    private static void sweep(File directory, int depth) {
        if (depth > 8 || masterKey == null) {
            return;
        }
        File[] entries = directory.listFiles();
        if (entries == null) {
            return;
        }
        for (File file : entries) {
            if (file.isDirectory()) {
                sweep(file, depth + 1);
                continue;
            }
            long length = file.length();
            if (!file.isFile() || length == 0 || length > 64L * 1024 * 1024) {
                continue;
            }
            if (isEncryptedFile(file) || !shouldEncrypt(file)) {
                continue;
            }
            File temporary = new File(file.getParentFile(), file.getName() + ".b9c-tmp");
            try {
                byte[] plain;
                try (InputStream in = new FileInputStream(file)) {
                    plain = readAll(in);
                }
                try (OutputStream out = encryptedFileOutputStream(temporary, false)) {
                    out.write(plain);
                }
                if (!temporary.renameTo(file)) {
                    temporary.delete();
                }
            } catch (Exception ignored) {
                temporary.delete();
            }
        }
    }

    // endregion

    // region Preferences


    /**
     * Replaces {@code Context.getSharedPreferences(String, int)} in the code of the app.
     *
     * @return Preferences whose values are stored encrypted while the app is unlocked. While
     *         the app is locked, encrypted values are left untouched and new values are stored
     *         as they are, so nothing that was encrypted is lost.
     */
    public static SharedPreferences wrap(Context context, String name, int mode) {
        synchronized (wrappedPreferences) {
            SharedPreferences existing = wrappedPreferences.get(name);
            if (existing != null) {
                return existing;
            }

            // The mode only matters for the plain file the values are stored in, which is
            // private to the app either way.
            SharedPreferences preferences = new EncryptedPreferences(
                    baseContext(applicationContext(context)).getSharedPreferences(name, Context.MODE_PRIVATE));
            wrappedPreferences.put(name, preferences);
            return preferences;
        }
    }

    /**
     * Replaces {@code Activity.getPreferences(int)} in the code of the app, which stores the
     * values in a file named after the activity.
     */
    public static SharedPreferences wrapLocal(Context context, int mode) {
        String name = context instanceof Activity
                ? ((Activity) context).getLocalClassName()
                : context.getClass().getName();
        return wrap(context, name, mode);
    }


    // endregion


    // region Files

    /**
     * Replaces {@code Context.openFileOutput(String, int)} in the code of the app.
     *
     * While the app is unlocked the file is stored encrypted: the marker, the 12 byte IV, then
     * the ciphertext. Appending to a file keeps its content and stores all of it encrypted.
     * While the app is locked, a file that is stored encrypted is not touched, so nothing that
     * was encrypted is lost, and other files are written as they are.
     */
    public static FileOutputStream openFileOutput(Context context, String name, int mode) throws IOException {
        File file = new File(filesDirectory(context), name);

        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("The directory of " + name + " cannot be created");
        }

        boolean append = (mode & Context.MODE_APPEND) != 0;
        if (!shouldEncrypt(file)) {
            return new FileOutputStream(file, append);
        }

        boolean existing = file.isFile() && file.length() > 0;
        if (masterKey == null) {
            if (existing && isEncryptedFile(file)) {
                return new DiscardFileOutputStream(discardFile());
            }
            // Locked: write as it is, so the app keeps working. Encrypted once the app is unlocked.
            return new FileOutputStream(file, append);
        }

        return encryptedFileOutputStream(file, append && existing);
    }

    /**
     * Opens a file of the private directory of the app for writing, as a {@code FileOutputStream},
     * so that everything written to it is stored encrypted: the marker, the 12 byte IV, then the
     * ciphertext.
     *
     * @param keepContent Whether the content of the file, decrypted if it is encrypted, is written
     *                    first, which is what appending to a file means for an encrypted file.
     */
    static FileOutputStream encryptedFileOutputStream(File file, boolean keepContent) throws IOException {
        byte[] key = masterKey;
        if (key == null) {
            throw new IOException("The app is locked, so files cannot be encrypted");
        }

        byte[] previous = null;
        if (keepContent && file.isFile() && file.length() > 0) {
            previous = readAll(openFileStream(file));
        }

        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("The directory of " + file + " cannot be created");
        }

        try {
            FileOutputStream out = new FileOutputStream(file, false);
            out.write(FILE_MARKER);
            byte[] iv = randomBytes(GCM_IV_LENGTH);
            out.write(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));

            try {
                CryptoFileOutputStream encrypted = new CryptoFileOutputStream(out, cipher);
                if (previous != null) {
                    encrypted.write(previous);
                }
                return encrypted;
            } catch (IOException e) {
                closeQuietly(out);
                throw e;
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("The file cannot be encrypted on this device", e);
        }
    }

    /**
     * Replaces {@code Context.openFileInput(String)} in the code of the app.
     *
     * A file with the marker of this class is decrypted, any other file is read as it is, so
     * files written before the patch still work. While the app is locked, an encrypted file read
     * by the main thread is empty and one read by another thread waits for the password.
     *
     * @throws FileNotFoundException If the file does not exist.
     */
    public static FileInputStream openFileInput(Context context, String name) throws IOException {
        File file = new File(filesDirectory(context), name);
        if (!file.exists()) {
            throw new FileNotFoundException(name);
        }

        return openFileStream(file);
    }

    /**
     * Opens a file for reading, decrypting it if it carries the marker. A file without the marker
     * is read as it is.
     *
     * @throws IOException If the file is stored encrypted and damaged.
     */
    static FileInputStream openFileStream(File file) throws IOException {
        if (!isEncryptedFile(file)) {
            return new FileInputStream(file);
        }

        byte[] key = awaitUsableKey();
        if (key == null) {
            return new FileInputStream(emptyFile());
        }

        FileInputStream in = new FileInputStream(file);
        byte[] header = new byte[FILE_HEADER_LENGTH];
        if (!readFully(in, header) || !Arrays.equals(FILE_MARKER, Arrays.copyOf(header, FILE_MARKER.length))) {
            closeQuietly(in);
            throw new IOException(file.getName() + " is damaged");
        }
        byte[] iv = Arrays.copyOfRange(header, FILE_MARKER.length, FILE_HEADER_LENGTH);

        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new CryptoFileInputStream(in, cipher);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            closeQuietly(in);
            throw new IOException("The file cannot be decrypted on this device", e);
        }
    }

    /**
     * @return True if the file starts with the marker of an encrypted file.
     */
    static boolean isEncryptedFile(File file) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] marker = new byte[FILE_MARKER.length];
            return readFully(in, marker) && Arrays.equals(marker, FILE_MARKER);
        } catch (IOException e) {
            return false;
        } finally {
            closeQuietly(in);
        }
    }

    /**
     * Replaces {@code File.length()} in the code of the app, so the app sees the length of the
     * content of an encrypted file, not the length of the file with its header and tag.
     */
    public static long fileLength(File file) {
        long length = file.length();
        if (length <= FILE_HEADER_LENGTH || !isEncryptedFile(file)) {
            return length;
        }
        return Math.max(0, length - FILE_HEADER_LENGTH - GCM_TAG_LENGTH);
    }

    /**
     * Replaces {@code BitmapFactory.decodeFile} in the code of the app, so images the app stores
     * encrypted load.
     */
    public static Bitmap decodeFile(String path) {
        return decodeFile(path, null);
    }

    /** See {@link #decodeFile(String)}. */
    public static Bitmap decodeFile(String path, BitmapFactory.Options options) {
        File file = new File(path);
        if (!isEncryptedFile(file)) {
            return BitmapFactory.decodeFile(path, options);
        }
        try (InputStream in = openFileStream(file)) {
            return BitmapFactory.decodeStream(in, null, options);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * @return Whether a file is stored encrypted: it is below the data directory of the app, is
     *         not a file of this class, and is not media, unless media is to be encrypted too.
     */
    static boolean shouldEncrypt(File file) {
        if (dataDirectoryPath == null) {
            return false;
        }
        String path = canonical(file);
        if (!path.startsWith(dataDirectoryPath + "/")) {
            return false;
        }
        // Gecko/Firefox reads its profile with native code (including SQLite). Encrypting profile
        // files via Java stream hooks or the plaintext sweep would make the browser lose/corrupt
        // history and settings, so leave that native-managed subtree untouched.
        if (isGeckoProfilePath(path) || isNativeTermuxPath(path)) {
            return false;
        }
        if (isDatabaseFile(file)) {
            // SQLite owns its database, WAL and journal files through native file descriptors.
            // Wrapping those bytes as an encrypted Java stream would corrupt the database.
            return false;
        }
        if (path.contains("/b9c-share/") || path.contains("/b9c-external-cache/")
                || path.toLowerCase(Locale.US).contains("/listening_cache/")) {
            // Pear Music's playback cache is transient media addressed outside the Java file APIs.
            // Do not encrypt it, even when the optional media setting is enabled.
            return false;
        }
        String name = file.getName();
        if (name.startsWith("b9c-") || name.endsWith(".b9c-tmp")) {
            return false;
        }
        // Media is left as it is, because players and viewers open it by path, which no hook sees.
        return encryptMedia || !isMediaName(name);
    }

    /** True for known Gecko browser packages whose profile is written by native code. */
    static boolean hasNativeGeckoProfile(Context context) {
        if (context == null) return false;
        String packageName = context.getPackageName();
        return "org.mozilla.firefox".equals(packageName)
                || "org.mozilla.fenix".equals(packageName)
                || "org.mozilla.firefox_beta".equals(packageName)
                || "org.mozilla.fennec_fdroid".equals(packageName)
                || "org.ironfoxoss.ironfox".equals(packageName);
    }

    private static boolean isGeckoProfilePath(String path) {
        if (app == null || !hasNativeGeckoProfile(app)) return false;
        String lower = path.toLowerCase(Locale.US);
        return lower.contains("/files/mozilla/")
                || lower.contains("/files/moz_profiles/")
                || lower.contains("/files/geckoview/");
    }

    /** True for the Termux private Linux environment, which is written by native processes. */
    static boolean hasNativeTermuxStorage(Context context) {
        return context != null && "com.termux".equals(context.getPackageName());
    }

    private static boolean isNativeTermuxPath(String path) {
        if (app == null || !hasNativeTermuxStorage(app)) return false;
        String lower = path.toLowerCase(Locale.US);
        return lower.contains("/files/usr/")
                || lower.contains("/files/usr-staging/")
                || lower.contains("/files/home/");
    }

    /** Recognizes SQLite files and journal companions without decrypting or parsing their contents. */
    private static boolean isDatabaseFile(File file) {
        String name = file.getName().toLowerCase(Locale.US);
        if (name.endsWith(".db") || name.endsWith(".sqlite") || name.endsWith(".sqlite3")
                || name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")) {
            return true;
        }
        if (!file.isFile() || file.length() < 16 || isEncryptedFile(file)) {
            return false;
        }
        byte[] header = new byte[16];
        try (FileInputStream in = new FileInputStream(file)) {
            return readFully(in, header)
                    && header[0] == 'S' && header[1] == 'Q' && header[2] == 'L'
                    && header[3] == 'i' && header[4] == 't' && header[5] == 'e'
                    && header[6] == ' ' && header[7] == 'f' && header[8] == 'o'
                    && header[9] == 'r' && header[10] == 'm' && header[11] == 'a'
                    && header[12] == 't' && header[13] == ' ' && header[14] == '3'
                    && header[15] == 0;
        } catch (IOException e) {
            return false;
        }
    }

    static boolean isMediaName(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        return MEDIA_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.US));
    }

    /**
     * Replaces {@code Context.getExternalFilesDir(String)}: the directory is inside the private
     * directory of the app, where the files are encrypted, instead of on the shared storage
     * that other apps and file managers read.
     */
    public static File externalFilesDir(Context context, String type) {
        return externalDirectory(context, false, type);
    }

    /** See {@link #externalFilesDir(Context, String)}. */
    public static File[] externalFilesDirs(Context context, String type) {
        File directory = externalFilesDir(context, type);
        return directory == null ? new File[0] : new File[] {directory};
    }

    /** Replaces {@code Context.getExternalCacheDir()}, see {@link #externalFilesDir(Context, String)}. */
    public static File externalCacheDir(Context context) {
        return externalDirectory(context, true, null);
    }

    /** See {@link #externalCacheDir(Context)}. */
    public static File[] externalCacheDirs(Context context) {
        File directory = externalCacheDir(context);
        return directory == null ? new File[0] : new File[] {directory};
    }

    /** Replaces {@code Environment.getExternalStorageDirectory()}, see {@link #externalFilesDir(Context, String)}. */
    public static File externalStorageDirectory() {
        File directory = externalDirectory(null, false, "shared");
        return directory != null ? directory : Environment.getExternalStorageDirectory();
    }

    /** Replaces {@code Environment.getExternalStoragePublicDirectory(String)}, see {@link #externalFilesDir(Context, String)}. */
    public static File externalStoragePublicDirectory(String type) {
        File directory = externalDirectory(null, false, type);
        return directory != null ? directory : Environment.getExternalStoragePublicDirectory(type);
    }

    private static File externalDirectory(Context context, boolean cache, String type) {
        Context application = context == null ? app : applicationContext(context);
        if (application != null) {
            File root = cache ? application.getCacheDir() : application.getFilesDir();
            if (root != null) {
                File directory = new File(
                        new File(root, cache ? "b9c-external-cache" : "b9c-external"),
                        type == null ? "" : type);
                if (directory.isDirectory() || directory.mkdirs()) {
                    return directory;
                }
            }
        }

        // The app has not started yet, or its directories cannot be made: the real directory is
        // better than nothing, because the app builds a path from what this returns.
        try {
            if (context != null) {
                return cache ? context.getExternalCacheDir() : context.getExternalFilesDir(type);
            }
        } catch (Exception ignored) {
            // Fall through to the deprecated calls.
        }
        return cache ? null : Environment.getExternalStoragePublicDirectory(type == null ? "" : type);
    }

    /**
     * @return The key, after waiting for the password when called from another thread than the
     *         main thread, or null when the app is locked and the password was not entered.
     */
    private static byte[] awaitUsableKey() {
        byte[] key = masterKey;
        if (key != null) {
            return key;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return null;
        }
        synchronized (unlockMonitor) {
            long deadline = System.currentTimeMillis() + 120_000L;
            while (masterKey == null) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    break;
                }
                try {
                    unlockMonitor.wait(remaining);
                } catch (InterruptedException e) {
                    break;
                }
            }
            return masterKey;
        }
    }

    private static File emptyFile() throws IOException {
        File file = new File(cacheDirectory(), "b9c-empty");
        if (!file.exists() && !file.createNewFile()) {
            throw new IOException("The empty placeholder file cannot be created");
        }
        return file;
    }

    private static File discardFile() throws IOException {
        return File.createTempFile("b9c-discard-", ".tmp", cacheDirectory());
    }

    private static File cacheDirectory() throws IOException {
        File directory = app == null ? null : app.getCacheDir();
        if (directory == null) {
            throw new IOException("The cache directory of the app cannot be found");
        }
        return directory;
    }

    private static File filesDirectory(Context context) throws IOException {
        File directory = baseContext(applicationContext(context)).getFilesDir();
        if (directory == null) {
            throw new IOException("The files directory of the app cannot be found");
        }
        return directory;
    }

    /**
     * Writes everything to a temporary file that is deleted when the stream is closed, so the
     * app believes it wrote a file while nothing that is stored encrypted is touched.
     */
    static final class DiscardFileOutputStream extends FileOutputStream {

        private final File file;

        DiscardFileOutputStream(File file) throws IOException {
            super(file);
            this.file = file;
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                file.delete();
            }
        }
    }

    // endregion

    // region Manual API


    /**
     * Preferences whose values are stored AES-256-GCM encrypted. Values written while the app
     * is locked are stored as they are.
     */
    public static SharedPreferences encryptedPreferences(Context context, String name) {
        return wrap(context, name, Context.MODE_PRIVATE);
    }


    // endregion

    // region Encrypted values


    /**
     * @return The value marked and encrypted, or null if the app is locked or the device cannot
     *         encrypt it.
     */
    private static String encryptValue(char type, String value) {
        byte[] key = masterKey;
        if (key == null || value == null) {
            return null;
        }

        try {
            return MARKER + type + ':' + encode(encrypt(key, value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * @return True if the stored value is marked as encrypted, whatever it holds.
     */
    private static boolean isMarked(Object stored) {
        return stored instanceof String && ((String) stored).startsWith(MARKER);
    }

    /**
     * @return The type letter of a marked value, or 0 if the value is not marked.
     */
    private static char markedType(Object stored) {
        if (!isMarked(stored)) {
            return 0;
        }

        String value = (String) stored;
        return value.length() > MARKER.length() ? value.charAt(MARKER.length()) : 0;
    }

    /**
     * @return The decrypted text of a marked value, the value as it is if it is not marked, or
     *         null if it is marked but cannot be decrypted, such as while the app is locked.
     */
    private static String decryptValue(Object stored) {
        if (stored == null) {
            return null;
        }

        if (!(stored instanceof String)) {
            return String.valueOf(stored);
        }

        String value = (String) stored;
        if (!value.startsWith(MARKER)) {
            return value;
        }

        byte[] key = masterKey;
        if (key == null) {
            return null;
        }

        try {
            int colon = value.indexOf(':', MARKER.length());
            if (colon < 0) {
                return null;
            }
            return new String(decrypt(key, decode(value.substring(colon + 1))), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * @return The value with the type the app expects, or null if it cannot be decrypted.
     */
    private static Object typedValue(Object stored) {
        String text = decryptValue(stored);
        if (text == null) {
            return null;
        }

        try {
            switch (markedType(stored)) {
                case TYPE_BOOLEAN:
                    return Boolean.parseBoolean(text);
                case TYPE_INT:
                    return Integer.parseInt(text);
                case TYPE_LONG:
                    return Long.parseLong(text);
                case TYPE_FLOAT:
                    return Float.parseFloat(text);
                case TYPE_STRING_SET:
                    return stringSet(text);
                default:
                    return text;
            }
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Set<String> stringSet(String joined) {
        Set<String> values = new HashSet<>();
        for (String entry : joined.split(SET_SEPARATOR)) {
            if (!entry.isEmpty()) {
                values.add(entry);
            }
        }
        return values;
    }

    private static String join(Set<String> values) {
        StringBuilder joined = new StringBuilder();
        for (String value : values) {
            if (joined.length() > 0) {
                joined.append(SET_SEPARATOR);
            }
            joined.append(value);
        }
        return joined.toString();
    }


    // endregion

    // region Encrypted preferences


    /**
     * Stores every value encrypted, and reads values that are not marked as encrypted as they
     * are. While the app is locked, values that are stored encrypted are left untouched and
     * new values are stored as they are, so nothing that was encrypted is lost and the app does
     * not break before the password is entered.
     */
    private static final class EncryptedPreferences implements SharedPreferences {

        private final SharedPreferences store;

        EncryptedPreferences(SharedPreferences store) {
            this.store = store;
        }

        /**
         * The stored value of a key, of whatever type the plain file holds.
         */
        private Object raw(String key) {
            try {
                return store.getString(key, null);
            } catch (ClassCastException e) {
                return store.getAll().get(key);
            }
        }

        private String text(String key) {
            return decryptValue(raw(key));
        }

        private String textOr(String key, String defValue) {
            String value = text(key);
            return value == null ? defValue : value;
        }

        @Override
        public Map<String, ?> getAll() {
            Map<String, Object> out = new HashMap<>();
            for (Map.Entry<String, ?> entry : store.getAll().entrySet()) {
                Object stored = entry.getValue();
                Object value = isMarked(stored) ? typedValue(stored) : stored;
                if (value != null) {
                    out.put(entry.getKey(), value);
                }
            }
            return out;
        }

        @Override
        public String getString(String key, String defValue) {
            Object stored = raw(key);
            if (stored == null || isMarked(stored) && markedType(stored) != TYPE_STRING) {
                // Absent, or stored with another type than the app asks for.
                return defValue;
            }
            return textOr(key, defValue);
        }

        @Override
        public Set<String> getStringSet(String key, Set<String> defValues) {
            Object stored = raw(key);
            if (stored == null) {
                return defValues;
            }

            if (stored instanceof Set) {
                @SuppressWarnings("unchecked")
                Set<String> values = (Set<String>) stored;
                return new HashSet<>(values);
            }

            String value = decryptValue(stored);
            return value == null ? defValues : stringSet(value);
        }

        @Override
        public int getInt(String key, int defValue) {
            try {
                String value = text(key);
                return value == null ? defValue : Integer.parseInt(value);
            } catch (NumberFormatException e) {
                return defValue;
            }
        }

        @Override
        public long getLong(String key, long defValue) {
            try {
                String value = text(key);
                return value == null ? defValue : Long.parseLong(value);
            } catch (NumberFormatException e) {
                return defValue;
            }
        }

        @Override
        public float getFloat(String key, float defValue) {
            try {
                String value = text(key);
                return value == null ? defValue : Float.parseFloat(value);
            } catch (NumberFormatException e) {
                return defValue;
            }
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            String value = text(key);
            return value == null ? defValue : Boolean.parseBoolean(value);
        }

        @Override
        public boolean contains(String key) {
            return store.contains(key);
        }

        @Override
        public Editor edit() {
            return new EncryptedEditor();
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
            store.registerOnSharedPreferenceChangeListener(listener);
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
            store.unregisterOnSharedPreferenceChangeListener(listener);
        }

        /**
         * Writes through to the plain file, encrypting while the app is unlocked. While it is
         * locked, a value that is stored encrypted is not touched.
         */
        private final class EncryptedEditor implements Editor {

            private final SharedPreferences.Editor editor = store.edit();

            /**
             * @return True if the change must not be made, because the app is locked and the
             *         stored value is encrypted.
             */
            private boolean protectedWhileLocked(String key) {
                return masterKey == null && isMarked(raw(key));
            }

            private Editor put(char type, String key, String value, Runnable plain) {
                if (protectedWhileLocked(key)) {
                    return this;
                }

                String encrypted = encryptValue(type, value);
                if (encrypted != null) {
                    editor.putString(key, encrypted);
                } else {
                    plain.run();
                }
                return this;
            }

            @Override
            public Editor putString(String key, String value) {
                return put(TYPE_STRING, key, value, () -> editor.putString(key, value));
            }

            @Override
            public Editor putStringSet(String key, Set<String> values) {
                if (values == null) {
                    // Like putString(key, null), a null set removes the value.
                    return remove(key);
                }
                return put(TYPE_STRING_SET, key, join(values), () -> editor.putStringSet(key, values));
            }

            @Override
            public Editor putInt(String key, int value) {
                return put(TYPE_INT, key, String.valueOf(value), () -> editor.putInt(key, value));
            }

            @Override
            public Editor putLong(String key, long value) {
                return put(TYPE_LONG, key, String.valueOf(value), () -> editor.putLong(key, value));
            }

            @Override
            public Editor putFloat(String key, float value) {
                return put(TYPE_FLOAT, key, String.valueOf(value), () -> editor.putFloat(key, value));
            }

            @Override
            public Editor putBoolean(String key, boolean value) {
                return put(TYPE_BOOLEAN, key, String.valueOf(value), () -> editor.putBoolean(key, value));
            }

            @Override
            public Editor remove(String key) {
                if (!protectedWhileLocked(key)) {
                    editor.remove(key);
                }
                return this;
            }

            @Override
            public Editor clear() {
                // While locked, clearing would throw away every encrypted value.
                if (masterKey != null) {
                    editor.clear();
                }
                return this;
            }

            @Override
            public boolean commit() {
                return editor.commit();
            }

            @Override
            public void apply() {
                editor.apply();
            }
        }
    }


    // endregion

    // region Encrypted file streams


    /**
     * A FileOutputStream whose content is encrypted, and which is a FileOutputStream so that
     * code that expects that type keeps working.
     */
    private static final class CryptoFileOutputStream extends FileOutputStream {

        private final OutputStream cipherStream;

        /**
         * @param owner The stream the marker and the IV were written to. The ciphertext is
         *              written through it, so it follows the header in the same file.
         */
        CryptoFileOutputStream(FileOutputStream owner, Cipher cipher) throws IOException {
            super(owner.getFD());
            cipherStream = new CipherOutputStream(owner, cipher);
        }

        @Override
        public void write(int b) throws IOException {
            cipherStream.write(b);
        }

        @Override
        public void write(byte[] bytes) throws IOException {
            cipherStream.write(bytes);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            cipherStream.write(bytes, offset, length);
        }

        @Override
        public void flush() throws IOException {
            cipherStream.flush();
        }

        @Override
        public void close() throws IOException {
            // Closing the cipher stream closes the owner, and with it the shared descriptor.
            cipherStream.close();
            try {
                super.close();
            } catch (IOException ignored) {
                // The descriptor is closed already.
            }
        }
    }

    /**
     * A FileInputStream whose content is decrypted, and which is a FileInputStream so that code
     * that expects that type keeps working.
     */
    private static final class CryptoFileInputStream extends FileInputStream {

        private final InputStream cipherStream;

        /**
         * @param owner The stream the marker and the IV were read from. The ciphertext is read
         *              through it, so reading continues where the header ends.
         */
        CryptoFileInputStream(FileInputStream owner, Cipher cipher) throws IOException {
            super(owner.getFD());
            cipherStream = new CipherInputStream(owner, cipher);
        }

        @Override
        public int read() throws IOException {
            return cipherStream.read();
        }

        @Override
        public int read(byte[] bytes) throws IOException {
            return cipherStream.read(bytes);
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            return cipherStream.read(bytes, offset, length);
        }

        @Override
        public int available() throws IOException {
            return cipherStream.available();
        }

        @Override
        public long skip(long byteCount) throws IOException {
            return cipherStream.skip(byteCount);
        }

        @Override
        public void close() throws IOException {
            // Closing the cipher stream closes the owner, and with it the shared descriptor.
            cipherStream.close();
            try {
                super.close();
            } catch (IOException ignored) {
                // The descriptor is closed already.
            }
        }
    }


    // endregion


    // region Primitives

    static byte[] deriveKey(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, KEY_BITS);
        try {
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                        .generateSecret(spec).getEncoded();
            } catch (Exception e) {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                        .generateSecret(spec).getEncoded();
            }
        } finally {
            spec.clearPassword();
        }
    }

    static byte[] deriveOrNull(char[] password, byte[] salt) {
        try {
            return deriveKey(password, salt);
        } catch (Exception e) {
            return null;
        }
    }

    static byte[] sha256OrNull(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            return null;
        }
    }

    static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    static String encode(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.NO_WRAP);
    }

    static byte[] decode(String value) {
        return Base64.decode(value, Base64.NO_WRAP);
    }

    static byte[] encrypt(byte[] key, byte[] plain) throws Exception {
        byte[] iv = randomBytes(GCM_IV_LENGTH);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
        byte[] encrypted = cipher.doFinal(plain);

        byte[] out = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(encrypted, 0, out, iv.length, encrypted.length);
        return out;
    }

    static byte[] decrypt(byte[] key, byte[] data) throws Exception {
        if (data.length <= GCM_IV_LENGTH) {
            throw new IOException("The encrypted value is damaged");
        }

        byte[] iv = Arrays.copyOfRange(data, 0, GCM_IV_LENGTH);
        byte[] encrypted = Arrays.copyOfRange(data, GCM_IV_LENGTH, data.length);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
        return cipher.doFinal(encrypted);
    }

    // endregion

    // region Helpers

    static SharedPreferences state(Context context) {
        return baseContext(applicationContext(context))
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static Context applicationContext(Context context) {
        Context appContext = context.getApplicationContext();
        return appContext != null ? appContext : context;
    }

    /**
     * The context the app is attached to, without the wrappers of the app around it, so that a
     * wrapper of the app that overrides a method does not lead back to this class.
     */
    private static Context baseContext(Context context) {
        if (context instanceof ContextWrapper) {
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base != null) {
                return base;
            }
        }
        return context;
    }

    /** @return The path as the system sees it, with symbolic links resolved, so prefixes match. */
    private static String canonical(File file) {
        try {
            return file.getCanonicalPath();
        } catch (IOException e) {
            return file.getAbsolutePath();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            byte[] buffer = new byte[64 * 1024];
            byte[] data = new byte[0];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read == 0) {
                    continue;
                }
                data = Arrays.copyOf(data, total + read);
                System.arraycopy(buffer, 0, data, total, read);
                total += read;
            }
            return data;
        } finally {
            closeQuietly(in);
        }
    }

    private static boolean readFully(InputStream in, byte[] bytes) throws IOException {
        int offset = 0;
        while (offset < bytes.length) {
            int read = in.read(bytes, offset, bytes.length - offset);
            if (read < 0) {
                return false;
            }
            offset += read;
        }
        return true;
    }

    static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
                // Nothing to do.
            }
        }
    }

    static void closeQuietly(OutputStream out) {
        if (out != null) {
            try {
                out.close();
            } catch (IOException ignored) {
                // Nothing to do.
            }
        }
    }

    /** @return True for the activities of this bundle, which are not activities of the app. */
    static boolean isExtensionActivity(Activity activity) {
        Class<?> type = activity.getClass();
        return type == B9CSettingsActivity.class || type == B9CFilePickerActivity.class;
    }

    // endregion

    // region Lifecycle

    /**
     * Shows the password screen when an activity of the app starts while the app is locked,
     * locks the app again when it stays in the background longer than the configured time,
     * keeps the dragon button of the menu on top of the app and publishes the long-press shortcut.
     */
    private static final class LifecycleCallbacks implements Application.ActivityLifecycleCallbacks {

        private final boolean autoLock;
        private final long lockAfterMillis;
        private final boolean shortcut;

        LifecycleCallbacks(boolean autoLock, int lockAfterMinutes, boolean shortcut) {
            this.autoLock = autoLock;
            this.lockAfterMillis = lockAfterMinutes * 60_000L;
            this.shortcut = shortcut;
        }

        @Override
        public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            if (isExtensionActivity(activity)) {
                return;
            }

            foreground = new WeakReference<>(activity);

            if (!isUnlocked()) {
                synchronized (createdWhileLocked) {
                    createdWhileLocked.add(new WeakReference<>(activity));
                }
            }
        }

        @Override
        public void onActivityStarted(Activity activity) {
            if (isExtensionActivity(activity)) {
                return;
            }

            foreground = new WeakReference<>(activity);
            startedActivities++;

            if (startedActivities == 1) {
                long now = System.currentTimeMillis();
                if (autoLock && lastBackgroundTime > 0 && now - lastBackgroundTime > lockAfterMillis) {
                    // The app was away too long: lock it again.
                    lock();
                }
                lastBackgroundTime = 0;
            }

            // Nothing of the app is reachable without the password, so the screen goes on top of
            // the activity as soon as it starts, before it draws anything else.
            if (!isUnlocked()) {
                B9CLockScreen.attach(activity);
            } else {
                B9COverlay.attach(activity);
            }
        }

        @Override
        public void onActivityResumed(Activity activity) {
            if (isExtensionActivity(activity)) {
                return;
            }
            if (!shortcutPublished && shortcut) {
                publishSettingsShortcut(activity);
            }
            if (isUnlocked()) {
                B9COverlay.attach(activity);
            } else {
                B9CLockScreen.attach(activity);
            }
        }

        @Override
        public void onActivityPaused(Activity activity) {
            if (!isExtensionActivity(activity)) {
                B9COverlay.detach(activity);
            }
        }

        @Override
        public void onActivityStopped(Activity activity) {
            if (isExtensionActivity(activity)) {
                return;
            }

            startedActivities = Math.max(0, startedActivities - 1);
            if (startedActivities == 0) {
                lastBackgroundTime = System.currentTimeMillis();
            }
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
            if (isExtensionActivity(activity)) {
                return;
            }

            B9CLockScreen.detach(activity);

            synchronized (createdWhileLocked) {
                for (int i = createdWhileLocked.size() - 1; i >= 0; i--) {
                    Activity tracked = createdWhileLocked.get(i).get();
                    if (tracked == null || tracked == activity) {
                        createdWhileLocked.remove(i);
                    }
                }
            }
        }
    }

    // endregion
}
