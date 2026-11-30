package app.black9cloud.extension;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.UnsupportedCharsetException;

/**
 * The streams the patch constructs in place of the file streams of the app, see
 * {@link B9CFileOutputStream}, {@link B9CFileInputStream}, {@link B9CFileReader} and
 * {@link B9CFileWriter}.
 *
 * A file that is not stored encrypted, or that is written while the app is locked, is opened as
 * the class it replaces would open it, so the app sees no difference.
 */
public final class B9CFileStreams {

    private B9CFileStreams() {
    }

    /**
     * @return The throwaway file a write goes to while the app is locked, so that the content of
     *         an encrypted file is not destroyed, or null when the file itself is to be opened.
     */
    static File discardTargetFor(File file) {
        try {
            if (B9CCrypto.shouldEncrypt(file) && !B9CCrypto.isUnlocked()
                    && file.isFile() && file.length() > 0 && B9CCrypto.isEncryptedFile(file)) {
                return File.createTempFile("b9c-discard-", ".tmp", file.getParentFile());
            }
        } catch (IOException ignored) {
            // Open the file itself then.
        }
        return null;
    }

    /** @return The file the constructor of the superclass of a replacement stream opens. */
    static File targetFor(File file, File discard) {
        return discard == null ? file : discard;
    }

    /** Deletes the throwaway file of a write that went nowhere, if there is one. */
    static void deleteDiscard(File discard) {
        if (discard != null) {
            discard.delete();
        }
    }

    /**
     * @return A stream on the file as it is on disk, or on a throwaway file that is deleted when
     *         the stream is closed, which is what a write to an encrypted file is while the app is
     *         locked.
     */
    static OutputStream rawOutput(File file, boolean append) throws IOException {
        File discard = discardTargetFor(file);
        if (discard == null) {
            return new FileOutputStream(file, append);
        }
        return new B9CCrypto.DiscardFileOutputStream(discard);
    }

    /**
     * @return The stream everything is written to, encrypted, or null when the writes of the app
     *         go to the stream of the superclass as they are.
     */
    static OutputStream outputFor(File file, boolean append) throws IOException {
        if (!B9CCrypto.shouldEncrypt(file) || !B9CCrypto.isUnlocked()) {
            return null;
        }
        boolean existing = file.isFile() && file.length() > 0;
        return B9CCrypto.encryptedFileOutputStream(file, append && existing);
    }

    /** @return The stream everything is read from, decrypted, or null for a file stored as it is. */
    static InputStream inputFor(File file) throws IOException {
        if (!B9CCrypto.isEncryptedFile(file)) {
            return null;
        }
        return B9CCrypto.openFileStream(file);
    }

    /** @return A writer on the file, through the charset of the platform when none is named. */
    static Writer writerFor(File file, boolean append, String charsetName) throws IOException {
        OutputStream out = outputFor(file, append);
        if (out == null) {
            out = rawOutput(file, append);
        }
        if (charsetName == null) {
            return new OutputStreamWriter(out);
        }
        return new OutputStreamWriter(out, charsetName);
    }

    /** @return The charset named, or the default one for a name the platform does not know. */
    static Charset charset(String charsetName) {
        if (charsetName == null) {
            return Charset.defaultCharset();
        }
        try {
            return Charset.forName(charsetName);
        } catch (IllegalCharsetNameException | UnsupportedCharsetException e) {
            return Charset.defaultCharset();
        }
    }

    /**
     * Replaces {@code Files.newOutputStream(Path, OpenOption...)} in the code of the app.
     *
     * @return The stream everything is written to, encrypted, or the stream the app asked for when
     *         the file is not stored encrypted.
     */
    public static OutputStream newOutputStream(java.nio.file.Path path, java.nio.file.OpenOption[] options)
            throws IOException {
        File file = path.toFile();
        if (!B9CCrypto.shouldEncrypt(file)) {
            return java.nio.file.Files.newOutputStream(path, options);
        }
        OutputStream encrypted = outputFor(file, false);
        if (encrypted != null) {
            return encrypted;
        }
        boolean append = false;
        if (options != null) {
            for (java.nio.file.OpenOption option : options) {
                if (option == java.nio.file.StandardOpenOption.APPEND) {
                    append = true;
                }
            }
        }
        return rawOutput(file, append);
    }

    /**
     * Replaces {@code Files.newInputStream(Path, OpenOption...)} in the code of the app.
     *
     * @return The stream everything is read from, decrypted, or the stream the app asked for when
     *         the file is not stored encrypted.
     */
    public static InputStream newInputStream(java.nio.file.Path path, java.nio.file.OpenOption[] options)
            throws IOException {
        File file = path.toFile();
        if (!B9CCrypto.isEncryptedFile(file)) {
            return java.nio.file.Files.newInputStream(path, options);
        }
        return B9CCrypto.openFileStream(file);
    }

    /** @return The stream the app writes through: encrypted, or the file as it is on disk. */
    public static OutputStream outputStreamFor(File file, boolean append) throws IOException {
        OutputStream encrypted = outputFor(file, append);
        return encrypted != null ? encrypted : rawOutput(file, append);
    }

    /** @return The stream the app reads through: decrypted, or the file as it is on disk. */
    public static InputStream inputStreamFor(File file) throws IOException {
        InputStream decrypted = inputFor(file);
        return decrypted != null ? decrypted : new FileInputStream(file);
    }

    /** @return A reader on the file, decrypted when it is stored encrypted, in the given charset. */
    static Reader readerFor(File file, String charsetName) throws IOException {
        InputStream in = inputFor(file);
        if (in == null) {
            in = new FileInputStream(file);
        }
        return new InputStreamReader(in, charset(charsetName));
    }
}
