package app.black9cloud.extension;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Export and restore of the data of an app as an encrypted {@code .b9c} archive.
 *
 * Archive format:
 * <pre>
 *   4 bytes   magic "B9C2"
 *   16 bytes  salt of the backup key derivation
 *   12 bytes  GCM IV
 *   ...       AES-256-GCM ciphertext of a ZIP archive with the data of the app:
 *               shared_prefs/&lt;name&gt;.xml   the preferences, decrypted
 *               files/&lt;path&gt;               the files of the app that are stored as they are
 *               efiles/&lt;path&gt;              the files of the app that are stored encrypted,
 *                                          decrypted for the archive
 *               databases/..., app_webview/... everything else, as it is on disk
 * </pre>
 *
 * The preferences and files are stored decrypted inside the archive, so the archive does not
 * depend on the password that unlocks the app: it can be restored after the app was installed
 * again, or with a different password. On restore the data is written through the encryption
 * of {@link B9CCrypto}, so nothing stays in plain text in the app.
 *
 * The archive is protected by the backup password, which can be the password of the app or a
 * different one. The key is derived with PBKDF2-HMAC-SHA256, 600000 iterations. There is no
 * backdoor: without the backup password the archive cannot be read.
 */
public final class B9CBackup {

    static final byte[] MAGIC = {'B', '9', 'C', '2'};
    static final byte[] MAGIC_V1 = {'B', '9', 'C', '1'};
    static final int SALT_LENGTH = 16;
    static final int GCM_IV_LENGTH = 12;
    static final int GCM_TAG_BITS = 128;
    static final int KEY_BITS = 256;
    static final int ITERATIONS = 600000;

    private static final String DIRECTORY_PREFERENCES = "shared_prefs";
    private static final String DIRECTORY_FILES = "files";
    private static final String DIRECTORY_ENCRYPTED_FILES = "efiles";

    /** Directories that are not worth backing up, because the app recreates them. */
    private static final String[] SKIPPED_DIRECTORIES = {"cache", "code_cache", "no_backup"};

    private B9CBackup() {
    }

    /**
     * Writes an encrypted archive with the data of the app to [out]. The stream is flushed,
     * not closed.
     *
     * @throws IOException If the data of the app cannot be read, or the stream cannot be written.
     */
    public static void exportTo(Context context, OutputStream out, char[] backupPassword)
            throws IOException {
        exportTo(context, out, backupPassword, null);
    }

    /**
     * Writes an encrypted archive with the data of the app to [out], or with only the files whose
     * paths below the files directory are in [only], when it is not null. The stream is flushed,
     * not closed.
     *
     * @throws IOException If the data of the app cannot be read, or the stream cannot be written.
     */
    public static void exportTo(Context context, OutputStream out, char[] backupPassword, Set<String> only)
            throws IOException {
        if (!B9CCrypto.isUnlocked()) {
            throw new IOException("Unlock the app before exporting its data");
        }

        File dataDirectory = dataDirectory(context);
        byte[] salt = B9CCrypto.randomBytes(SALT_LENGTH);
        byte[] iv = B9CCrypto.randomBytes(GCM_IV_LENGTH);
        byte[] key = deriveBackupKey(backupPassword, salt);

        out.write(MAGIC);
        out.write(salt);
        out.write(iv);

        Cipher cipher;
        try {
            cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
        } catch (Exception e) {
            throw new IOException("The backup cannot be encrypted on this device", e);
        }
        java.util.Arrays.fill(key, (byte) 0);

        // Closing the ZIP writes the GCM tag, but must not close the stream of the caller.
        OutputStream cipherStream = new javax.crypto.CipherOutputStream(new NonClosingOutputStream(out), cipher);
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(cipherStream, 256 * 1024))) {
            if (only == null) {
                exportPreferences(context, dataDirectory, zip);
            }

            File filesDirectory = new File(dataDirectory, DIRECTORY_FILES);
            if (filesDirectory.isDirectory()) {
                for (File file : collectFiles(filesDirectory, filesDirectory)) {
                    String relative = relativeName(filesDirectory, file);
                    if (isTransientPlaybackCache(relative)) {
                        continue;
                    }
                    if (only != null && !only.contains(relative)) {
                        continue;
                    }
                    boolean encrypted = B9CCrypto.isEncryptedFile(file);
                    String directory = encrypted ? DIRECTORY_ENCRYPTED_FILES : DIRECTORY_FILES;
                    zip.putNextEntry(new ZipEntry(directory + "/" + relativeName(filesDirectory, file)));
                    try (InputStream in = new BufferedInputStream(B9CCrypto.openFileStream(file))) {
                        copy(in, zip);
                    } catch (IOException e) {
                        throw new IOException("Could not read or authenticate app file: "
                                + DIRECTORY_FILES + "/" + relativeName(filesDirectory, file)
                                + ". Existing app data was not changed; keep it intact and report this file.", e);
                    }
                    zip.closeEntry();
                }
            }

            for (File file : only == null ? collectOthers(dataDirectory) : Collections.<File>emptyList()) {
                zip.putNextEntry(new ZipEntry(relativeName(dataDirectory, file)));
                try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
                    copy(in, zip);
                }
                zip.closeEntry();
            }
        }
    }

    /**
     * Writes everything the app stores, decrypted, as a plain ZIP archive to [out]: the
     * preferences, the files, the databases and the other directories, as a backup that does not
     * need any password to open. The stream is flushed, not closed.
     *
     * @throws IOException If the data of the app cannot be read, or the stream cannot be written.
     */
    public static void exportPlaintextZip(Context context, OutputStream out) throws IOException {
        if (!B9CCrypto.isUnlocked()) {
            throw new IOException("Unlock the app before exporting its data");
        }

        File dataDirectory = dataDirectory(context);
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(out, 256 * 1024))) {
            exportPreferences(context, dataDirectory, zip);

            File filesDirectory = new File(dataDirectory, DIRECTORY_FILES);
            if (filesDirectory.isDirectory()) {
                for (File file : collectFiles(filesDirectory, filesDirectory)) {
                    String relative = relativeName(filesDirectory, file);
                    if (isTransientPlaybackCache(relative)) {
                        continue;
                    }
                    zip.putNextEntry(new ZipEntry(DIRECTORY_FILES + "/" + relative));
                    try (InputStream in = new BufferedInputStream(B9CCrypto.openFileStream(file))) {
                        copy(in, zip);
                    }
                    zip.closeEntry();
                }
            }

            for (File file : collectOthers(dataDirectory)) {
                zip.putNextEntry(new ZipEntry(relativeName(dataDirectory, file)));
                try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
                    copy(in, zip);
                }
                zip.closeEntry();
            }
        }
    }

    /**
     * Passes everything on, except closing the stream it wraps.
     */
    private static final class NonClosingOutputStream extends FilterOutputStream {

        NonClosingOutputStream(OutputStream out) {
            super(out);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            out.write(bytes, offset, length);
        }

        @Override
        public void close() throws IOException {
            out.flush();
        }
    }

    /**
     * Writes every preferences file of the app, with the values decrypted, in the XML format
     * of Android, so the archive holds the data as the app sees it.
     */
    private static void exportPreferences(Context context, File dataDirectory, ZipOutputStream zip)
            throws IOException {
        File directory = new File(dataDirectory, DIRECTORY_PREFERENCES);
        File[] entries = directory.isDirectory() ? directory.listFiles() : null;
        if (entries == null) {
            return;
        }

        for (File file : entries) {
            if (!file.isFile() || !file.getName().endsWith(".xml")) {
                continue;
            }

            String name = file.getName().substring(0, file.getName().length() - 4);
            if (name.equals(B9CCrypto.PREFS_NAME)) {
                // The password state of the app stays with the app.
                continue;
            }

            Map<String, ?> values;
            try {
                values = B9CCrypto.encryptedPreferences(context, name).getAll();
            } catch (Exception e) {
                continue;
            }

            zip.putNextEntry(new ZipEntry(DIRECTORY_PREFERENCES + "/" + name + ".xml"));
            zip.write(preferencesXml(values));
            zip.closeEntry();
        }
    }

    /**
     * Serializes preferences the way Android stores them, with the type of every value.
     */
    private static byte[] preferencesXml(Map<String, ?> values) throws IOException {
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>\n<map>\n");

        for (Map.Entry<String, ?> entry : values.entrySet()) {
            String name = escape(entry.getKey());
            Object value = entry.getValue();

            if (value instanceof String) {
                xml.append("<string name=\"").append(name).append("\">")
                        .append(escape((String) value)).append("</string>\n");
            } else if (value instanceof Boolean) {
                xml.append("<boolean name=\"").append(name).append("\" value=\"").append(value).append("\" />\n");
            } else if (value instanceof Integer) {
                xml.append("<int name=\"").append(name).append("\" value=\"").append(value).append("\" />\n");
            } else if (value instanceof Long) {
                xml.append("<long name=\"").append(name).append("\" value=\"").append(value).append("\" />\n");
            } else if (value instanceof Float) {
                xml.append("<float name=\"").append(name).append("\" value=\"").append(value).append("\" />\n");
            } else if (value instanceof Set) {
                xml.append("<set name=\"").append(name).append("\">\n");
                for (Object item : (Set<?>) value) {
                    xml.append("<string>").append(escape(String.valueOf(item))).append("</string>\n");
                }
                xml.append("</set>\n");
            }
        }

        xml.append("</map>\n");
        return xml.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String escape(String text) {
        if (text == null) {
            return "";
        }

        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&':
                    out.append("&amp;");
                    break;
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&apos;");
                    break;
                default:
                    // Characters that are not allowed in XML, written the way Android writes them.
                    if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') {
                        out.append("&#").append((int) c).append(';');
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.toString();
    }

    /**
     * Restores the data of the app from an encrypted archive read from [in]. The stream is
     * closed. Preferences in the archive replace the preferences of the app with the same
     * name, files replace files with the same name, and other files of the app are left as
     * they are.
     *
     * @throws IOException If the archive is not a B9C backup, the password is wrong, or a file
     *                     cannot be written.
     */
    public static void restoreFrom(Context context, InputStream in, char[] backupPassword)
            throws IOException {
        if (!B9CCrypto.isUnlocked()) {
            throw new IOException("Unlock the app before restoring its data");
        }

        byte[] magic = new byte[MAGIC.length];
        readFully(in, magic);
        boolean legacy = java.util.Arrays.equals(magic, MAGIC_V1);
        if (!legacy && !java.util.Arrays.equals(magic, MAGIC)) {
            throw new IOException("This file is not a BLACK 9 CLOUD backup");
        }

        byte[] salt = new byte[SALT_LENGTH];
        byte[] iv = new byte[GCM_IV_LENGTH];
        readFully(in, salt);
        readFully(in, iv);

        byte[] key = deriveBackupKey(backupPassword, salt);

        Cipher cipher;
        try {
            cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
        } catch (Exception e) {
            throw new IOException("The backup cannot be decrypted on this device", e);
        }
        java.util.Arrays.fill(key, (byte) 0);

        File dataDirectory = dataDirectory(context);

        // The archive is unpacked to a temporary directory first, and only moved into the app
        // once it was read completely: with a wrong password the GCM check fails at the end.
        File staging = new File(context.getCacheDir(), "b9c-restore");
        deleteRecursively(staging);
        if (!staging.mkdirs()) {
            throw new IOException("The backup cannot be unpacked on this device");
        }

        try {
            InputStream cipherStream = new javax.crypto.CipherInputStream(in, cipher);
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(cipherStream, 256 * 1024))) {
                unpack(zip, staging);
            }

            // Read the rest of the ciphertext, so the GCM tag of the archive is verified
            // before anything is written to the app.
            byte[] drain = new byte[64 * 1024];
            while (cipherStream.read(drain) > 0) {
                // Drain.
            }

            if (legacy) {
                restoreLegacy(staging, dataDirectory);
            } else {
                restoreArchive(context, staging, dataDirectory);
            }
        } catch (IOException e) {
            deleteRecursively(staging);
            throw e;
        } catch (Exception e) {
            deleteRecursively(staging);
            throw new IOException("The backup password is wrong or the archive is damaged", e);
        }

        deleteRecursively(staging);
    }

    private static void unpack(ZipInputStream zip, File staging) throws IOException {
        byte[] buffer = new byte[64 * 1024];

        ZipEntry entry;
        while ((entry = zip.getNextEntry()) != null) {
            File target = new File(staging, entry.getName());

            // Refuse an entry that escapes the staging directory.
            if (!target.getCanonicalPath().startsWith(staging.getCanonicalPath() + File.separator)) {
                throw new IOException("The backup contains an invalid entry");
            }

            if (entry.isDirectory()) {
                if (!target.mkdirs() && !target.isDirectory()) {
                    throw new IOException("The backup cannot be unpacked on this device");
                }
                continue;
            }

            File parent = target.getParentFile();
            if (parent != null && !parent.mkdirs() && !parent.isDirectory()) {
                throw new IOException("The backup cannot be unpacked on this device");
            }

            try (OutputStream fileOut = new BufferedOutputStream(new FileOutputStream(target), 64 * 1024)) {
                int read;
                while ((read = zip.read(buffer)) > 0) {
                    fileOut.write(buffer, 0, read);
                }
            }

            zip.closeEntry();
        }
    }

    /**
     * Writes the unpacked archive into the app: preferences through the encrypted preferences,
     * files through the encrypted file output, everything else as it is.
     */
    private static void restoreArchive(Context context, File staging, File dataDirectory) throws IOException {
        File preferences = new File(staging, DIRECTORY_PREFERENCES);
        File[] preferenceFiles = preferences.isDirectory() ? preferences.listFiles() : null;
        if (preferenceFiles != null) {
            for (File file : preferenceFiles) {
                if (file.isFile() && file.getName().endsWith(".xml")) {
                    String name = file.getName().substring(0, file.getName().length() - 4);
                    if (!name.equals(B9CCrypto.PREFS_NAME)) {
                        restorePreferences(context, name, file);
                    }
                }
            }
        }

        File encryptedFiles = new File(staging, DIRECTORY_ENCRYPTED_FILES);
        if (encryptedFiles.isDirectory()) {
            for (File file : collectFiles(encryptedFiles, encryptedFiles)) {
                String name = relativeName(encryptedFiles, file);
                try (InputStream in = new BufferedInputStream(new FileInputStream(file));
                     OutputStream out = B9CCrypto.openFileOutput(context, name, Context.MODE_PRIVATE)) {
                    copy(in, out);
                }
            }
        }

        File files = new File(staging, DIRECTORY_FILES);
        if (files.isDirectory()) {
            for (File file : collectFiles(files, files)) {
                String name = relativeName(files, file);
                File target = new File(context.getFilesDir(), name);
                File parent = target.getParentFile();
                if (parent != null && !parent.mkdirs() && !parent.isDirectory()) {
                    throw new IOException("The backup cannot be restored on this device");
                }
                moveEntry(file, target);
            }
        }

        File[] entries = staging.listFiles();
        if (entries == null) {
            return;
        }

        for (File entry : entries) {
            String name = entry.getName();
            if (name.equals(DIRECTORY_PREFERENCES) || name.equals(DIRECTORY_FILES)
                    || name.equals(DIRECTORY_ENCRYPTED_FILES)) {
                continue;
            }
            moveEntry(entry, new File(dataDirectory, name));
        }
    }

    /**
     * Applies a preferences file of the archive to the preferences of the app with that name,
     * through the editor, so the running app and the file agree.
     */
    private static void restorePreferences(Context context, String name, File file) throws IOException {
        Map<String, Object> values = readPreferencesXml(file);

        SharedPreferences.Editor editor = B9CCrypto.encryptedPreferences(context, name).edit().clear();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            put(editor, entry.getKey(), entry.getValue());
        }
        if (!editor.commit()) {
            throw new IOException("The preferences " + name + " cannot be written");
        }
    }

    private static void put(SharedPreferences.Editor editor, String key, Object value) {
        if (value instanceof String) {
            editor.putString(key, (String) value);
        } else if (value instanceof Boolean) {
            editor.putBoolean(key, (Boolean) value);
        } else if (value instanceof Integer) {
            editor.putInt(key, (Integer) value);
        } else if (value instanceof Long) {
            editor.putLong(key, (Long) value);
        } else if (value instanceof Float) {
            editor.putFloat(key, (Float) value);
        } else if (value instanceof Set) {
            @SuppressWarnings("unchecked")
            Set<String> values = (Set<String>) value;
            editor.putStringSet(key, values);
        }
    }

    /**
     * Reads a preferences file in the XML format of Android.
     */
    private static Map<String, Object> readPreferencesXml(File file) throws IOException {
        Map<String, Object> values = new HashMap<>();

        try (InputStream in = new FileInputStream(file)) {
            XmlPullParser parser = Xml.newPullParser();
            parser.setInput(in, "utf-8");

            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.getEventType() != XmlPullParser.START_TAG) {
                    continue;
                }

                String type = parser.getName();
                if (type.equals("map")) {
                    continue;
                }

                String name = parser.getAttributeValue(null, "name");
                if (name == null) {
                    continue;
                }

                switch (type) {
                    case "string":
                        values.put(name, parser.nextText());
                        break;
                    case "boolean":
                        values.put(name, Boolean.parseBoolean(parser.getAttributeValue(null, "value")));
                        break;
                    case "int":
                        values.put(name, (Object) Integer.parseInt(parser.getAttributeValue(null, "value")));
                        break;
                    case "long":
                        values.put(name, (Object) Long.parseLong(parser.getAttributeValue(null, "value")));
                        break;
                    case "float":
                        values.put(name, (Object) Float.parseFloat(parser.getAttributeValue(null, "value")));
                        break;
                    case "set":
                        values.put(name, readStringSet(parser));
                        break;
                    default:
                        // A type this version does not know.
                        break;
                }
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("The preferences in the backup cannot be read", e);
        }

        return values;
    }

    private static Set<String> readStringSet(XmlPullParser parser) throws Exception {
        Set<String> values = new LinkedHashSet<>();
        int depth = parser.getDepth();

        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.getEventType() == XmlPullParser.END_TAG && parser.getDepth() == depth) {
                break;
            }
            if (parser.getEventType() == XmlPullParser.START_TAG && parser.getName().equals("string")
                    && parser.getDepth() == depth + 1) {
                values.add(parser.nextText());
            }
        }

        return values;
    }

    /**
     * Moves an archive of the first version, with the files of the app as they were on disk,
     * into place.
     */
    private static void restoreLegacy(File staging, File dataDirectory) throws IOException {
        File[] entries = staging.listFiles();
        if (entries == null) {
            return;
        }

        for (File entry : entries) {
            moveEntry(entry, new File(dataDirectory, entry.getName()));
        }
    }

    private static byte[] deriveBackupKey(char[] password, byte[] salt) throws IOException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, KEY_BITS);
        try {
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                        .generateSecret(spec).getEncoded();
            } catch (Exception e) {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                        .generateSecret(spec).getEncoded();
            }
        } catch (Exception e) {
            throw new IOException("The backup key cannot be derived on this device", e);
        } finally {
            spec.clearPassword();
        }
    }

    private static File dataDirectory(Context context) throws IOException {
        File filesDirectory = context.getFilesDir();
        File dataDirectory = filesDirectory != null ? filesDirectory.getParentFile() : null;
        if (dataDirectory == null || !dataDirectory.isDirectory()) {
            throw new IOException("The data directory of the app cannot be found");
        }
        return dataDirectory;
    }

    private static List<File> collectFiles(File root, File directory) {
        List<File> files = new ArrayList<>();
        File[] entries = directory.listFiles();
        if (entries == null) {
            return files;
        }

        for (File entry : entries) {
            if (entry.isDirectory()) {
                files.addAll(collectFiles(root, entry));
            } else if (entry.isFile()) {
                files.add(entry);
            }
        }

        return files;
    }

    /**
     * @return The files of the data directory that are neither preferences nor app files, and
     *         not in a directory the app recreates.
     */
    private static List<File> collectOthers(File dataDirectory) {
        List<File> files = new ArrayList<>();
        File[] entries = dataDirectory.listFiles();
        if (entries == null) {
            return files;
        }

        for (File entry : entries) {
            String name = entry.getName();
            if (name.equals(DIRECTORY_PREFERENCES) || name.equals(DIRECTORY_FILES)) {
                continue;
            }

            if (entry.isDirectory()) {
                boolean skipped = false;
                for (String skippedName : SKIPPED_DIRECTORIES) {
                    if (name.equals(skippedName)) {
                        skipped = true;
                        break;
                    }
                }
                if (!skipped) {
                    files.addAll(collectFiles(entry, entry));
                }
            } else if (entry.isFile()) {
                files.add(entry);
            }
        }

        return files;
    }

    private static String relativeName(File root, File file) throws IOException {
        String rootPath = root.getCanonicalPath();
        String filePath = file.getCanonicalPath();
        if (!filePath.startsWith(rootPath)) {
            throw new IOException("A file is outside the directory of the backup");
        }
        return filePath.substring(rootPath.length() + 1).replace(File.separatorChar, '/');
    }

    /** Pear Music's listening cache is transient and some versions write it through native I/O. */
    private static boolean isTransientPlaybackCache(String relativePath) {
        String normalized = relativePath.replace('\\', '/').toLowerCase(java.util.Locale.US);
        return normalized.startsWith("listening_cache/")
                || normalized.contains("/listening_cache/");
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) > 0) {
            out.write(buffer, 0, read);
        }
    }

    private static void moveEntry(File source, File target) throws IOException {
        if (source.isDirectory()) {
            if (!target.mkdirs() && !target.isDirectory()) {
                throw new IOException("The backup cannot be restored on this device");
            }
            File[] entries = source.listFiles();
            if (entries != null) {
                for (File entry : entries) {
                    moveEntry(entry, new File(target, entry.getName()));
                }
            }
            return;
        }

        File parent = target.getParentFile();
        if (parent != null && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("The backup cannot be restored on this device");
        }

        // Rename inside the same filesystem, and fall back to a copy across filesystems.
        if (!source.renameTo(target)) {
            try (InputStream in = new BufferedInputStream(new FileInputStream(source));
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
                copy(in, out);
            }
        }
    }

    private static void readFully(InputStream in, byte[] buffer) throws IOException {
        int offset = 0;
        while (offset < buffer.length) {
            int read = in.read(buffer, offset, buffer.length - offset);
            if (read < 0) {
                throw new IOException("The backup file is truncated");
            }
            offset += read;
        }
    }

    private static void deleteRecursively(File file) {
        File[] entries = file.isDirectory() ? file.listFiles() : null;
        if (entries != null) {
            for (File entry : entries) {
                deleteRecursively(entry);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
