package app.black9cloud.extension;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * A FileInputStream the patch constructs in place of {@code new FileInputStream(file)}, so the
 * files the app stored encrypted are read decrypted. The app gets a FileInputStream, so code
 * that expects that type keeps working.
 */
public final class B9CFileInputStream extends FileInputStream {

    private final InputStream target;

    public B9CFileInputStream(File file) throws IOException {
        super(file);
        target = B9CFileStreams.inputFor(file);
    }

    public B9CFileInputStream(String name) throws IOException {
        this(new File(name));
    }

    @Override
    public int read() throws IOException {
        return target != null ? target.read() : super.read();
    }

    @Override
    public int read(byte[] bytes) throws IOException {
        return target != null ? target.read(bytes) : super.read(bytes);
    }

    @Override
    public int read(byte[] bytes, int offset, int length) throws IOException {
        return target != null ? target.read(bytes, offset, length) : super.read(bytes, offset, length);
    }

    @Override
    public long skip(long byteCount) throws IOException {
        return target != null ? target.skip(byteCount) : super.skip(byteCount);
    }

    @Override
    public int available() throws IOException {
        return target != null ? target.available() : super.available();
    }

    @Override
    public void close() throws IOException {
        if (target != null) {
            try {
                target.close();
            } finally {
                super.close();
            }
        } else {
            super.close();
        }
    }
}
