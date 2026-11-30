package app.black9cloud.extension;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.Reader;

/**
 * A FileReader the patch constructs in place of {@code new FileReader(file)}, which reads the
 * files the app stored encrypted decrypted.
 */
public final class B9CFileReader extends FileReader {

    private final Reader in;

    public B9CFileReader(File file) throws IOException {
        super(file);
        in = B9CFileStreams.readerFor(file, null);
    }

    public B9CFileReader(String name) throws IOException {
        this(new File(name));
    }

    @Override
    public int read() throws IOException {
        return in.read();
    }

    @Override
    public int read(char[] buffer) throws IOException {
        return in.read(buffer);
    }

    @Override
    public int read(char[] buffer, int offset, int length) throws IOException {
        return in.read(buffer, offset, length);
    }

    @Override
    public long skip(long count) throws IOException {
        return in.skip(count);
    }

    @Override
    public boolean ready() throws IOException {
        return in.ready();
    }

    @Override
    public boolean markSupported() {
        return in.markSupported();
    }

    @Override
    public void mark(int readAheadLimit) throws IOException {
        in.mark(readAheadLimit);
    }

    @Override
    public void reset() throws IOException {
        in.reset();
    }

    @Override
    public String getEncoding() {
        return ((java.io.InputStreamReader) in).getEncoding();
    }

    @Override
    public void close() throws IOException {
        try {
            in.close();
        } finally {
            try {
                super.close();
            } catch (IOException ignored) {
                // The descriptor of the superclass is not used.
            }
        }
    }
}
