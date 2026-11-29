package app.black9cloud.extension;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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
 * Per-app password protection and encryption at rest.
 *
 * A patch routes the {@code Context.getSharedPreferences}, {@code Activity.getPreferences},
 * {@code Context.openFileOutput} and {@code Context.openFileInput} calls of the app through
 * this class, so the preferences and the files the app writes are stored AES-256-GCM encrypted
 * without the app knowing. Encrypted values and files carry a marker, so data written before
 * the patch, or while the app was locked, is still read correctly.
 *
 * The key is derived from the password with PBKDF2 and is held in memory only while the app
 * runs. There is no backdoor: without the password the encrypted data cannot be read.
 * Encrypted backups of the data of the app are made with {@link B9CBackup}.
 *
 * While the app is locked, encrypted data is never overwritten by the app: values that are
 * stored encrypted are not changed, files that are stored encrypted cannot be written, and
 * the app is asked for the password as soon as one of its activities starts.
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

    /** Marks an encrypted file, so files written in plain text stay readable. */
    private static final byte[] FILE_MARKER = {'B', '9', 'C', 'F'};

    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int KEY_BITS = 256;
    private static final int ITERATIONS = 600000;

    private static volatile byte[] masterKey;
    private static int startedActivities;
    private static long lastBackgroundTime;
    private static boolean callbacksRegistered;
    private static boolean shortcutPublished;
    private static int lockScreensStarted;

    /** Activities of the app that were created while it was locked, to recreate on unlock. */
    private static final List<WeakReference<Activity>> createdWhileLocked = new ArrayList<>();

    /** The wrapped preferences by name, so the app gets the same object for the same file. */
    private static final Map<String, SharedPreferences> wrappedPreferences = new HashMap<>();

    private B9CCrypto() {
    }

    // region App start

    /**
     * Called by the patched app at the start of {@code Application.onCreate()}.
     *
     * Installs the auto-lock that locks the app again when it stays in the background for the
     * configured time, and the long-press shortcut to the backup settings. The password screen
     * itself is shown by {@link B9CLauncherActivity} when the app is started from its icon, and
     * by {@link AutoLockCallbacks} when an activity of the app starts any other way.
     */
    public static void gate(Context context) {
        Properties properties = B9CProps.read(context, "b9c_crypto.properties");
        if (properties == null || !B9CProps.bool(properties, "enabled", true)) {
            return;
        }

        if (!callbacksRegistered && context instanceof Application) {
            callbacksRegistered = true;
            ((Application) context).registerActivityLifecycleCallbacks(new AutoLockCallbacks(
                    B9CProps.bool(properties, "autoLock", false),
                    B9CProps.integer(properties, "autoLockMinutes", 5)));
        }

        if (B9CProps.bool(properties, "shortcut", false)) {
            publishSettingsShortcut(context);
        }
    }

    /**
     * @return The launcher activity of the app the patch recorded, or null if the app has none.
     */
    static String launcherClass(Context context) {
        Properties properties = B9CProps.read(context, "b9c_crypto.properties");
        if (properties == null) {
            return null;
        }

        String value = properties.getProperty("launcher");
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    /**
     * Adds a long-press shortcut to the icon of the app that opens {@link B9CSettingsActivity}.
     * Nothing happens on launchers that do not support shortcuts.
     */
    private static void publishSettingsShortcut(Context context) {
        if (shortcutPublished || Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
            return;
        }

        Context app = applicationContext(context);
        try {
            ShortcutManager manager = app.getSystemService(ShortcutManager.class);
            if (manager == null) {
                return;
            }

            Intent intent = new Intent(app, B9CSettingsActivity.class);
            intent.setAction(Intent.ACTION_MAIN);

            ShortcutInfo shortcut = new ShortcutInfo.Builder(app, "b9c_settings")
                    .setShortLabel("BLACK 9 CLOUD")
                    .setLongLabel("BLACK 9 CLOUD: encrypted backup")
                    .setIcon(Icon.createWithResource(app, android.R.drawable.ic_secure))
                    .setIntent(intent)
                    .build();

            // Fails without harm while the app is in the background; it is tried again when an
            // activity of the app resumes.
            if (manager.addDynamicShortcuts(Collections.singletonList(shortcut))) {
                shortcutPublished = true;
            }
        } catch (Exception ignored) {
            // A launcher without shortcut support. The settings stay reachable through the app.
        }
    }

    /**
     * Shows the password screen on top of the app.
     *
     * @param relaunch Whether the launcher activity of the app is to be started after the
     *                 password was entered, which is the case when the lock closed the app.
     */
    static void showLockScreen(Context context, boolean relaunch) {
        if (lockScreensStarted > 0) {
            // One password screen at a time.
            return;
        }

        Intent intent = new Intent(context, B9CCryptoActivity.class);
        intent.putExtra(B9CCryptoActivity.EXTRA_RELAUNCH, relaunch);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);

        try {
            context.startActivity(intent);
        } catch (Exception e) {
            // Starting the activity failed. The app keeps running locked.
        }
    }

    /**
     * The password screen counts its started instances, so the app does not stack them up.
     */
    static void lockScreenStarted() {
        lockScreensStarted++;
    }

    static void lockScreenStopped() {
        lockScreensStarted = Math.max(0, lockScreensStarted - 1);
    }

    static void lockScreenDestroyed() {
        lockScreensStarted = 0;
    }

    /**
     * @return True while the password of this app was entered in this process.
     */
    public static boolean isUnlocked() {
        return masterKey != null;
    }

    static void unlock(byte[] key) {
        masterKey = key;
    }

    static void lock() {
        byte[] key = masterKey;
        if (key != null) {
            Arrays.fill(key, (byte) 0);
        }
        masterKey = null;
    }

    /**
     * Called by the password screen after the password was accepted. Activities of the app that
     * were created while it was locked are recreated, so they load the decrypted data.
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

        if (relaunch && stale.isEmpty()) {
            startLauncher(context);
        }
    }

    /**
     * Starts the launcher activity of the app, as the launcher of the device would.
     */
    static void startLauncher(Context context) {
        String target = launcherClass(context);
        Intent intent;
        if (target != null) {
            intent = new Intent();
            intent.setClassName(context, target);
            intent.setAction(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
        } else {
            // Without the gate, the launcher activity still carries the launcher intent filter.
            intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
            if (intent == null) {
                return;
            }
        }

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            context.startActivity(intent);
        } catch (Exception ignored) {
            // The app has no such activity anymore.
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
     * the ciphertext. Appending to an encrypted file keeps it encrypted.
     *
     * @throws FileNotFoundException If the app is locked and the file is stored encrypted,
     *                              because writing it now would destroy its content.
     */
    public static FileOutputStream openFileOutput(Context context, String name, int mode) throws IOException {
        File file = new File(filesDirectory(context), name);

        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("The directory of " + name + " cannot be created");
        }

        byte[] key = masterKey;
        boolean append = (mode & Context.MODE_APPEND) != 0;
        boolean existing = file.isFile() && file.length() > 0;

        if (key == null) {
            if (existing && isEncryptedFile(file)) {
                throw new FileNotFoundException(name + " is locked until the password is entered");
            }

            // Locked: write as it is, so the app keeps working.
            return new FileOutputStream(file, append);
        }

        if (append && existing && !isEncryptedFile(file)) {
            // Appending to a file written in plain text cannot make it encrypted.
            return new FileOutputStream(file, true);
        }

        byte[] previous = null;
        if (append && existing) {
            previous = readAll(openFileStream(file));
        }

        try {
            FileOutputStream out = new FileOutputStream(file, false);
            out.write(FILE_MARKER);
            byte[] iv = randomBytes(GCM_IV_LENGTH);
            out.write(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));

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
     * files written before the patch still work.
     *
     * @throws FileNotFoundException If the file does not exist, or is stored encrypted while
     *                              the app is locked.
     */
    public static FileInputStream openFileInput(Context context, String name) throws IOException {
        File file = new File(filesDirectory(context), name);
        if (!file.exists()) {
            throw new FileNotFoundException(name);
        }

        return openFileStream(file);
    }

    /**
     * Opens a file of the app for reading, decrypting it if it carries the marker.
     *
     * @throws FileNotFoundException If the file is stored encrypted while the app is locked.
     */
    static FileInputStream openFileStream(File file) throws IOException {
        byte[] key = masterKey;
        if (key == null) {
            if (file.isFile() && isEncryptedFile(file)) {
                throw new FileNotFoundException(file.getName() + " is locked until the password is entered");
            }
            return new FileInputStream(file);
        }

        FileInputStream in = new FileInputStream(file);
        byte[] marker = new byte[FILE_MARKER.length];
        int offset = 0;
        while (offset < marker.length) {
            int read = in.read(marker, offset, marker.length - offset);
            if (read < 0) {
                break;
            }
            offset += read;
        }

        if (offset != marker.length || !Arrays.equals(marker, FILE_MARKER)) {
            // Not written by this class: hand the stream over as it is.
            return in;
        }

        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            offset = 0;
            while (offset < iv.length) {
                int read = in.read(iv, offset, iv.length - offset);
                if (read < 0) {
                    in.close();
                    throw new IOException(file.getName() + " is damaged");
                }
                offset += read;
            }

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));

            return new CryptoFileInputStream(in, cipher);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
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
            int offset = 0;
            while (offset < marker.length) {
                int read = in.read(marker, offset, marker.length - offset);
                if (read < 0) {
                    break;
                }
                offset += read;
            }
            return offset == marker.length && Arrays.equals(marker, FILE_MARKER);
        } catch (IOException e) {
            return false;
        } finally {
            closeQuietly(in);
        }
    }

    private static File filesDirectory(Context context) throws IOException {
        File directory = baseContext(applicationContext(context)).getFilesDir();
        if (directory == null) {
            throw new IOException("The files directory of the app cannot be found");
        }
        return directory;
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

    /**
     * Opens a file for writing, so everything written to it is stored encrypted with the key of
     * this app. The stream starts with the 12 byte GCM IV, then the ciphertext.
     *
     * @throws IOException If the app is locked, because without the password the key that
     *                     encrypts the file does not exist.
     */
    public static OutputStream openEncryptedOutputStream(File file) throws IOException {
        byte[] key = requireKey();

        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IOException("The directory of " + file + " cannot be created");
            }

            OutputStream out = new FileOutputStream(file);
            byte[] iv = randomBytes(GCM_IV_LENGTH);
            out.write(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));

            return new CipherOutputStream(out, cipher);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("The file cannot be encrypted on this device", e);
        }
    }

    /**
     * Opens a file that was written with {@link #openEncryptedOutputStream(File)} for reading.
     *
     * @throws IOException If the app is locked, the file was not written by this method, or the
     *                     password it was written with is not the password of this app.
     */
    public static InputStream openEncryptedInputStream(File file) throws IOException {
        byte[] key = requireKey();

        try {
            InputStream in = new FileInputStream(file);
            byte[] iv = new byte[GCM_IV_LENGTH];

            int offset = 0;
            while (offset < iv.length) {
                int read = in.read(iv, offset, iv.length - offset);
                if (read < 0) {
                    closeQuietly(in);
                    throw new IOException(file + " is not an encrypted file");
                }
                offset += read;
            }

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));

            return new CipherInputStream(in, cipher);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("The file cannot be decrypted on this device", e);
        }
    }

    private static byte[] requireKey() throws IOException {
        byte[] key = masterKey;
        if (key == null) {
            throw new IOException("The app is locked, so the data cannot be encrypted or read");
        }
        return key;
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
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(GCM_TAG_BITS, iv));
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
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(GCM_TAG_BITS, iv));
        return cipher.doFinal(encrypted);
    }

    /**
     * The password state of the app: the salt of the key derivation and a hash of the derived
     * key, so the password can be checked without storing the key. It is stored unencrypted on
     * purpose, because the key to decrypt it with does not exist yet when it is read.
     */
    static SharedPreferences state(Context context) {
        return baseContext(applicationContext(context))
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static Context applicationContext(Context context) {
        Context app = context.getApplicationContext();
        return app != null ? app : context;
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

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            byte[] buffer = new byte[64 * 1024];
            int total = 0;
            byte[] data = new byte[0];
            int read;
            while ((read = in.read(buffer)) > 0) {
                if (total + read > data.length) {
                    byte[] larger = new byte[Math.max(data.length * 2, total + read)];
                    System.arraycopy(data, 0, larger, 0, total);
                    data = larger;
                }
                System.arraycopy(buffer, 0, data, total, read);
                total += read;
            }
            return total == data.length ? data : Arrays.copyOf(data, total);
        } finally {
            closeQuietly(in);
        }
    }

    static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
                // Nothing to do about it.
            }
        }
    }

    static void closeQuietly(OutputStream out) {
        if (out != null) {
            try {
                out.close();
            } catch (IOException ignored) {
                // Nothing to do about it.
            }
        }
    }

    /**
     * @return True if the activity is not part of the app but of this extension.
     */
    static boolean isExtensionActivity(Activity activity) {
        Class<?> type = activity.getClass();
        return type == B9CCryptoActivity.class
                || type == B9CSettingsActivity.class
                || type == B9CLauncherActivity.class
                || type == B9CIntroActivity.class;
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

    // region Auto-lock

    /**
     * Shows the password screen when an activity of the app starts while the app is locked,
     * and locks the app again when it stays in the background longer than the configured time.
     */
    private static final class AutoLockCallbacks implements Application.ActivityLifecycleCallbacks {

        private final boolean enabled;
        private final long lockAfterMillis;

        AutoLockCallbacks(boolean enabled, int lockAfterMinutes) {
            this.enabled = enabled;
            this.lockAfterMillis = lockAfterMinutes * 60_000L;
        }

        @Override
        public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            if (isExtensionActivity(activity)) {
                return;
            }

            if (!isUnlocked()) {
                synchronized (createdWhileLocked) {
                    createdWhileLocked.add(new WeakReference<>(activity));
                }
                showLockScreen(activity, false);
            }
        }

        @Override
        public void onActivityStarted(Activity activity) {
            if (isExtensionActivity(activity)) {
                return;
            }

            startedActivities++;

            if (startedActivities == 1) {
                long now = System.currentTimeMillis();
                if (enabled && lastBackgroundTime > 0 && now - lastBackgroundTime > lockAfterMillis) {
                    // The app was away too long: close it and ask for the password again.
                    lock();
                    lastBackgroundTime = 0;
                    showLockScreen(activity, true);
                    activity.finishAffinity();
                } else if (!isUnlocked()) {
                    showLockScreen(activity, false);
                }
            }
        }

        @Override
        public void onActivityResumed(Activity activity) {
            if (!shortcutPublished && !isExtensionActivity(activity)) {
                Properties properties = B9CProps.read(activity, "b9c_crypto.properties");
                if (properties != null && B9CProps.bool(properties, "shortcut", false)) {
                    publishSettingsShortcut(activity);
                }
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
        public void onActivityPaused(Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
            if (isExtensionActivity(activity)) {
                return;
            }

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
