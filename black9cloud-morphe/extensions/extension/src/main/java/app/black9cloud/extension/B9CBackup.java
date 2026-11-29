package app.black9cloud.extension;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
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
 *   4 bytes   magic "B9C1"
 *   16 bytes  salt of the backup key derivation
 *   12 bytes  GCM IV
 *   ...       AES-256-GCM ciphertext of a ZIP archive with the files of the app
 * </pre>
 *
 * The backup password is separate from the unlock password, so a backup can be given to
 * another device or kept offline without sharing the password that opens the app. The key is
 * derived with PBKDF2-HMAC-SHA256, 600000 iterations. There is no backdoor: without the
 * backup password the archive cannot be read.
 */
public final class B9CBackup {

    static final byte[] MAGIC = {'B', '9', 'C', '1'};
    static final int SALT_LENGTH = 16;
    static final int GCM_IV_LENGTH = 12;
    static final int GCM_TAG_BITS = 128;
    static final int KEY_BITS = 256;
    static final int ITERATIONS = 600000;

    /** Directories that are not worth backing up, because the app recreates them. */
    private static final String[] SKIPPED_DIRECTORIES = {"cache", "code_cache", "no_backup"};

    private B9CBackup() {
    }

    /**
     * Writes an encrypted archive with the data of the app to [out]. The stream is not closed.
     *
     * @throws IOException If the data of the app cannot be read, or the stream cannot be written.
     */
    public static void exportTo(Context context, OutputStream out, char[] backupPassword)
            throws IOException {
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

        List<File> files = collectFiles(dataDirectory, dataDirectory);

        try (ZipOutputStream zip = new ZipOutputStream(
                new javax.crypto.CipherOutputStream(out, cipher))) {
            for (File file : files) {
                String entryName = relativeName(dataDirectory, file);
                zip.putNextEntry(new ZipEntry(entryName));

                try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        zip.write(buffer, 0, read);
                    }
                }

                zip.closeEntry();
            }
            zip.finish();
            zip.flush();
        }
    }

    /**
     * Restores the data of the app from an encrypted archive read from [in]. The stream is not
     * closed. Existing files with the same name are replaced.
     *
     * @throws IOException If the archive is not a B9C backup, the password is wrong, or a file
     *                     cannot be written.
     */
    public static void restoreFrom(Context context, InputStream in, char[] backupPassword)
            throws IOException {
        byte[] magic = new byte[MAGIC.length];
        readFully(in, magic);
        if (!java.util.Arrays.equals(magic, MAGIC)) {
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

        File dataDirectory = dataDirectory(context);

        // A wrong password or a changed archive fails the GCM check while reading, so the
        // files are unpacked to a temporary directory first and moved into place afterwards.
        File staging = new File(context.getCacheDir(), "b9c-restore");
        deleteRecursively(staging);
        if (!staging.mkdirs()) {
            throw new IOException("The backup cannot be unpacked on this device");
        }

        try (ZipInputStream zip = new ZipInputStream(
                new BufferedInputStream(new javax.crypto.CipherInputStream(in, cipher)))) {
            byte[] buffer = new byte[64 * 1024];

            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                File target = new File(staging, entry.getName());

                // Refuse an entry that escapes the staging directory.
                if (!target.getCanonicalPath().startsWith(staging.getCanonicalPath())) {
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

                try (OutputStream fileOut = new BufferedOutputStream(new FileOutputStream(target))) {
                    int read;
                    while ((read = zip.read(buffer)) > 0) {
                        fileOut.write(buffer, 0, read);
                    }
                }

                zip.closeEntry();
            }
        } catch (Exception e) {
            deleteRecursively(staging);
            throw new IOException("The backup password is wrong or the archive is damaged", e);
        }

        moveIntoPlace(staging, dataDirectory);
        deleteRecursively(staging);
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
                boolean skipped = false;
                for (String name : SKIPPED_DIRECTORIES) {
                    if (entry.getName().equals(name) && entry.getParentFile().equals(root)) {
                        skipped = true;
                        break;
                    }
                }
                if (!skipped) {
                    files.addAll(collectFiles(root, entry));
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
            throw new IOException("A file is outside the data directory of the app");
        }
        return filePath.substring(rootPath.length() + 1).replace(File.separatorChar, '/');
    }

    private static void moveIntoPlace(File staging, File dataDirectory) throws IOException {
        File[] entries = staging.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            moveEntry(entry, new File(dataDirectory, entry.getName()));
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
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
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
