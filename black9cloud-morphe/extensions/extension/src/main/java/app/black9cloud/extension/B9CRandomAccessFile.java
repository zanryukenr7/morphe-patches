package app.black9cloud.extension;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;

/**
 * A RandomAccessFile the patch constructs in place of {@code new RandomAccessFile(file, mode)},
 * so a file the app stored encrypted reads decrypted and is written encrypted again.
 *
 * An encrypted file cannot be read at an offset: the content is one AES-GCM stream, and every byte
 * of it depends on the ones before. So a file that carries the marker is decrypted into memory
 * when it is opened, and written back, encrypted, when the stream is closed. A file that does not
 * carry the marker is handled by the superclass as it is, and so is one that is larger than
 * {@link #MAX_BUFFERED_BYTES}.
 *
 * While the app is locked the content cannot be decrypted, so the stream reads as empty and writes
 * go nowhere, like every other file stream of the extension, and nothing that is stored encrypted
 * is destroyed.
 *
 * Only the content is encrypted. The descriptor and the channel of the superclass belong to the
 * file as it is on disk, so code that goes through them sees the encrypted form.
 */
public final class B9CRandomAccessFile extends RandomAccessFile {

    /** Files above this size are not held in memory, and are read as they are on disk. */
    static final long MAX_BUFFERED_BYTES = 64L * 1024 * 1024;

    private final File file;
    private final boolean writable;

    /** The decrypted content, or null when the superclass handles the file as it is. */
    private byte[] content;

    /** True when the file is stored encrypted but its content could not be decrypted. */
    private boolean sealed;

    private int position;

    public B9CRandomAccessFile(File file, String mode) throws IOException {
        super(file, mode);
        this.file = file;
        this.writable = "rw".equals(mode) || "rws".equals(mode) || "rwd".equals(mode);

        if (B9CCrypto.isEncryptedFile(file)) {
            if (!B9CCrypto.isUnlocked() || file.length() > MAX_BUFFERED_BYTES) {
                sealed = true;
            } else {
                try (InputStream in = B9CCrypto.openFileStream(file)) {
                    content = readAll(in);
                } catch (IOException e) {
                    // A damaged file: it reads as empty and nothing is written back over it.
                    sealed = true;
                }
            }
        }
    }

    public B9CRandomAccessFile(String name, String mode) throws IOException {
        this(new File(name), mode);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int size = 0;
        int read;
        while ((read = in.read(buffer, size, buffer.length - size)) > 0) {
            size += read;
            if (size == buffer.length) {
                byte[] larger = new byte[buffer.length * 2];
                System.arraycopy(buffer, 0, larger, 0, size);
                buffer = larger;
            }
        }
        byte[] exact = new byte[size];
        System.arraycopy(buffer, 0, exact, 0, size);
        return exact;
    }

    @Override
    public int read() throws IOException {
        if (sealed) {
            return -1;
        }
        if (content == null) {
            return super.read();
        }
        if (position >= content.length) {
            return -1;
        }
        return content[position++] & 0xFF;
    }

    @Override
    public int read(byte[] bytes) throws IOException {
        return read(bytes, 0, bytes.length);
    }

    @Override
    public int read(byte[] bytes, int offset, int length) throws IOException {
        if (sealed) {
            return -1;
        }
        if (content == null) {
            return super.read(bytes, offset, length);
        }
        if (position >= content.length) {
            return -1;
        }
        int count = Math.min(length, content.length - position);
        System.arraycopy(content, position, bytes, offset, count);
        position += count;
        return count;
    }

    @Override
    public void seek(long offset) throws IOException {
        if (sealed) {
            return;
        }
        if (content == null) {
            super.seek(offset);
            return;
        }
        if (offset < 0) {
            throw new IOException("Negative seek offset");
        }
        position = (int) Math.min(offset, Integer.MAX_VALUE);
    }

    @Override
    public long getFilePointer() throws IOException {
        if (sealed) {
            return 0;
        }
        return content == null ? super.getFilePointer() : position;
    }

    @Override
    public long length() throws IOException {
        if (sealed) {
            return 0;
        }
        return content == null ? super.length() : content.length;
    }

    @Override
    public void setLength(long newLength) throws IOException {
        requireWritable();
        if (sealed || content == null) {
            if (!sealed) {
                super.setLength(newLength);
            }
            return;
        }
        if (newLength < 0) {
            throw new IOException("Negative length");
        }
        int size = (int) Math.min(newLength, Integer.MAX_VALUE);
        byte[] resized = new byte[size];
        System.arraycopy(content, 0, resized, 0, Math.min(size, content.length));
        content = resized;
        if (position > size) {
            position = size;
        }
    }

    @Override
    public int skipBytes(int count) throws IOException {
        if (sealed) {
            return 0;
        }
        if (content == null) {
            return super.skipBytes(count);
        }
        int skipped = Math.max(0, Math.min(count, content.length - position));
        position += skipped;
        return skipped;
    }

    @Override
    public void write(int value) throws IOException {
        requireWritable();
        if (sealed) {
            return;
        }
        if (content == null) {
            super.write(value);
            return;
        }
        ensure(1)[position++] = (byte) value;
    }

    @Override
    public void write(byte[] bytes) throws IOException {
        write(bytes, 0, bytes.length);
    }

    @Override
    public void write(byte[] bytes, int offset, int length) throws IOException {
        requireWritable();
        if (sealed) {
            return;
        }
        if (content == null) {
            super.write(bytes, offset, length);
            return;
        }
        System.arraycopy(bytes, offset, ensure(length), position, length);
        position += length;
    }

    /** @return The content, grown so that [length] more bytes fit at the position. */
    private byte[] ensure(int length) {
        int needed = position + length;
        if (needed <= content.length) {
            return content;
        }
        int size = Math.max(needed, content.length + (content.length >> 1) + 64);
        byte[] larger = new byte[size];
        System.arraycopy(content, 0, larger, 0, content.length);
        content = larger;
        return content;
    }

    private void requireWritable() throws IOException {
        if (!writable) {
            throw new IOException("Write mode is r");
        }
    }

    @Override
    public void close() throws IOException {
        byte[] written = content;
        content = null;
        try {
            if (written != null && writable) {
                try (OutputStream out = B9CCrypto.encryptedFileOutputStream(file, false)) {
                    out.write(written);
                }
            }
        } finally {
            super.close();
        }
    }
}
