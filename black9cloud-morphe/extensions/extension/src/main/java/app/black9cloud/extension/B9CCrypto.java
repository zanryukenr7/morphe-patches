package app.black9cloud.extension;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Base64;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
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

/**
 * Per-app password protection, AES-256-GCM encrypted preferences and encrypted files.
 *
 * The key is derived from the password with PBKDF2 and is held in memory only while the app
 * runs. There is no backdoor: without the password the data cannot be read. Encrypted backups
 * of the data of the app are made with {@link B9CBackup}.
 */
public final class B9CCrypto {

    static final String PREFS_NAME = "b9c_state";
    static final String KEY_SALT = "b9c_salt";
    static final String KEY_VERIFIER = "b9c_verifier";

    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int KEY_BITS = 256;
    private static final int ITERATIONS = 600000;

    private static byte[] masterKey;
    private static int startedActivities;
    private static long lastBackgroundTime;
    private static boolean callbacksRegistered;

    private B9CCrypto() {
    }

    /**
     * Called by the patched app at the start of {@code Application.onCreate()}.
     *
     * Shows the password screen if the app is locked, and installs the auto-lock that locks
     * the app again when it stays in the background for the configured time.
     */
    public static void gate(Context context) {
        Properties properties = B9CProps.read(context, "b9c_crypto.properties");
        if (properties == null || !B9CProps.bool(properties, "enabled", true)) {
            return;
        }

        if (!callbacksRegistered && context instanceof Application) {
            callbacksRegistered = true;
            ((Application) context).registerActivityLifecycleCallbacks(
                    new AutoLockCallbacks(B9CProps.bool(properties, "autoLock", false),
                            B9CProps.integer(properties, "autoLockMinutes", 5)));
        }

        if (!isUnlocked()) {
            showLockScreen(context);
        }
    }

    static void showLockScreen(Context context) {
        Intent intent = new Intent(context, B9CCryptoActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            // Starting the activity failed. The app keeps running unlocked.
        }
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
        if (masterKey != null) {
            Arrays.fill(masterKey, (byte) 0);
        }
        masterKey = null;
    }

    /**
     * Derives the 256 bit key of a password. PBKDF2WithHmacSHA256 needs Android 8, so older
     * devices fall back to PBKDF2WithHmacSHA1.
     */
    static byte[] deriveKey(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, KEY_BITS);
        try {
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            } catch (Exception e) {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
            }
        } finally {
            spec.clearPassword();
        }
    }

    /**
     * Derives the 256 bit key of a password, or returns null if this device cannot.
     */
    static byte[] deriveOrNull(char[] password, byte[] salt) {
        try {
            return deriveKey(password, salt);
        } catch (Exception e) {
            return null;
        }
    }

    static byte[] sha256OrNull(byte[] data) {
        try {
            return sha256(data);
        } catch (Exception e) {
            return null;
        }
    }

    static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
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
        byte[] iv = Arrays.copyOfRange(data, 0, GCM_IV_LENGTH);
        byte[] encrypted = Arrays.copyOfRange(data, GCM_IV_LENGTH, data.length);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
        return cipher.doFinal(encrypted);
    }

    /**
     * The password state of the app: the salt of the key derivation and a hash of the derived
     * key, so the password can be checked without storing the key.
     */
    static SharedPreferences state(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * Wraps a SharedPreferences file so every value is stored AES-256-GCM encrypted.
     *
     * Only the app that holds the password can read the values. Requires the app to be
     * unlocked, otherwise every read returns the default and every write throws.
     */
    public static SharedPreferences encryptedPreferences(Context context, String name) {
        return new EncryptedPreferences(context.getApplicationContext(), name);
    }

    /**
     * Opens a file of the app for writing, so everything written to it is stored AES-256-GCM
     * encrypted. The file starts with the 12 byte GCM IV, followed by the ciphertext.
     *
     * @throws IOException If the app is locked, because without the password the key that
     *                     encrypts the file does not exist.
     */
    public static java.io.OutputStream openEncryptedOutputStream(File file) throws IOException {
        byte[] key = requireKey();

        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IOException("The directory of " + file + " cannot be created");
            }

            OutputStream out = new java.io.BufferedOutputStream(new FileOutputStream(file));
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
     * Opens a file that was written with {@link #openEncryptedOutputStream(File)} for reading,
     * decrypting it with the key of the password.
     *
     * @throws IOException If the app is locked, the file was not written by this class, or the
     *                     password it was written with is not the password of this app.
     */
    public static InputStream openEncryptedInputStream(File file) throws IOException {
        byte[] key = requireKey();

        try {
            InputStream in = new java.io.BufferedInputStream(new FileInputStream(file));
            byte[] iv = new byte[GCM_IV_LENGTH];

            int offset = 0;
            while (offset < iv.length) {
                int read = in.read(iv, offset, iv.length - offset);
                if (read < 0) {
                    in.close();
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

    private static final class EncryptedPreferences implements SharedPreferences {

        private final SharedPreferences store;
        private final byte[] key;

        EncryptedPreferences(Context context, String name) {
            this.store = context.getApplicationContext()
                    .getSharedPreferences(name + "_b9c", Context.MODE_PRIVATE);
            this.key = masterKey;
        }

        private String encryptValue(String value) {
            try {
                return encode(encrypt(key, value.getBytes(StandardCharsets.UTF_8)));
            } catch (Exception e) {
                throw new IllegalStateException("The data cannot be encrypted", e);
            }
        }

        private String decryptValue(String value) {
            try {
                return new String(decrypt(key, decode(value)), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return null;
            }
        }

        private String read(String key, String defValue) {
            if (this.key == null) {
                return defValue;
            }
            String stored = store.getString(key, null);
            if (stored == null) {
                return defValue;
            }
            String value = decryptValue(stored);
            return value == null ? defValue : value;
        }

        @Override
        public Map<String, ?> getAll() {
            Map<String, Object> out = new HashMap<>();
            for (Map.Entry<String, ?> entry : store.getAll().entrySet()) {
                String value = entry.getValue() instanceof String ? decryptValue((String) entry.getValue()) : null;
                if (value != null) {
                    out.put(entry.getKey(), value);
                }
            }
            return out;
        }

        @Override
        public String getString(String key, String defValue) {
            return read(key, defValue);
        }

        @Override
        public int getInt(String key, int defValue) {
            String value = read(key, null);
            try {
                return value == null ? defValue : Integer.parseInt(value);
            } catch (NumberFormatException e) {
                return defValue;
            }
        }

        @Override
        public long getLong(String key, long defValue) {
            String value = read(key, null);
            try {
                return value == null ? defValue : Long.parseLong(value);
            } catch (NumberFormatException e) {
                return defValue;
            }
        }

        @Override
        public float getFloat(String key, float defValue) {
            String value = read(key, null);
            try {
                return value == null ? defValue : Float.parseFloat(value);
            } catch (NumberFormatException e) {
                return defValue;
            }
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            String value = read(key, null);
            return value == null ? defValue : Boolean.parseBoolean(value);
        }

        @Override
        public Set<String> getStringSet(String key, Set<String> defValues) {
            String value = read(key, null);
            if (value == null) {
                return defValues;
            }

            Set<String> values = new HashSet<>();
            for (String entry : value.split("\\u0001")) {
                if (!entry.isEmpty()) {
                    values.add(entry);
                }
            }
            return values;
        }

        @Override
        public boolean contains(String key) {
            return store.contains(key);
        }

        @Override
        public Editor edit() {
            return new Editor() {
                private final SharedPreferences.Editor editor = store.edit();

                @Override
                public Editor putString(String key, String value) {
                    editor.putString(key, encryptValue(value));
                    return this;
                }

                @Override
                public Editor putInt(String key, int value) {
                    return putString(key, String.valueOf(value));
                }

                @Override
                public Editor putLong(String key, long value) {
                    return putString(key, String.valueOf(value));
                }

                @Override
                public Editor putFloat(String key, float value) {
                    return putString(key, String.valueOf(value));
                }

                @Override
                public Editor putBoolean(String key, boolean value) {
                    return putString(key, String.valueOf(value));
                }

                @Override
                public Editor putStringSet(String key, Set<String> values) {
                    StringBuilder joined = new StringBuilder();
                    for (String value : values) {
                        if (joined.length() > 0) {
                            joined.append('\u0001');
                        }
                        joined.append(value);
                    }
                    return putString(key, joined.toString());
                }

                @Override
                public Editor remove(String key) {
                    editor.remove(key);
                    return this;
                }

                @Override
                public Editor clear() {
                    editor.clear();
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
            };
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
            store.registerOnSharedPreferenceChangeListener(listener);
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
            store.unregisterOnSharedPreferenceChangeListener(listener);
        }
    }

    /**
     * Locks the app again when it stays in the background longer than the configured time.
     */
    private static final class AutoLockCallbacks implements Application.ActivityLifecycleCallbacks {

        private final boolean enabled;
        private final long lockAfterMillis;

        AutoLockCallbacks(boolean enabled, int lockAfterMinutes) {
            this.enabled = enabled;
            this.lockAfterMillis = lockAfterMinutes * 60_000L;
        }

        @Override
        public void onActivityStarted(Activity activity) {
            startedActivities++;

            if (enabled && startedActivities == 1 && lastBackgroundTime > 0
                    && System.currentTimeMillis() - lastBackgroundTime > lockAfterMillis) {
                lock();
                showLockScreen(activity);
            }
        }

        @Override
        public void onActivityStopped(Activity activity) {
            startedActivities = Math.max(0, startedActivities - 1);
            if (startedActivities == 0) {
                lastBackgroundTime = System.currentTimeMillis();
            }
        }

        @Override
        public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        }

        @Override
        public void onActivityResumed(Activity activity) {
        }

        @Override
        public void onActivityPaused(Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
        }
    }
}
