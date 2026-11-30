package app.black9cloud.extension;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;

/**
 * A FileWriter the patch constructs in place of {@code new FileWriter(file)}, so the files the
 * app writes below its private directory are stored encrypted. The characters are encoded with
 * the default charset, as FileWriter does.
 */
public final class B9CFileWriter extends FileWriter {

    /** Null when the writes go to the superclass as they are: a file stored plain. */
    private final Writer out;

    /** The throwaway file the superclass opened instead of the file, or null. */
    private final File discard;

    public B9CFileWriter(File file) throws IOException {
        this(file, false);
    }

    public B9CFileWriter(File file, boolean append) throws IOException {
        this(file, append, B9CFileStreams.discardTargetFor(file));
    }

    private B9CFileWriter(File file, boolean append, File discard) throws IOException {
        super(B9CFileStreams.targetFor(file, discard), append);
        this.discard = discard;
        OutputStream encrypted = B9CFileStreams.outputFor(file, append);
        out = encrypted == null ? null : new OutputStreamWriter(encrypted);
    }

    public B9CFileWriter(String name) throws IOException {
        this(new File(name));
    }

    public B9CFileWriter(String name, boolean append) throws IOException {
        this(new File(name), append);
    }

    @Override
    public void write(int c) throws IOException {
        if (out != null) {
            out.write(c);
        } else {
            super.write(c);
        }
    }

    @Override
    public void write(char[] buffer) throws IOException {
        if (out != null) {
            out.write(buffer);
        } else {
            super.write(buffer);
        }
    }

    @Override
    public void write(char[] buffer, int offset, int length) throws IOException {
        if (out != null) {
            out.write(buffer, offset, length);
        } else {
            super.write(buffer, offset, length);
        }
    }

    @Override
    public void write(String string) throws IOException {
        if (out != null) {
            out.write(string);
        } else {
            super.write(string);
        }
    }

    @Override
    public void write(String string, int offset, int length) throws IOException {
        if (out != null) {
            out.write(string, offset, length);
        } else {
            super.write(string, offset, length);
        }
    }

    @Override
    public Writer append(CharSequence csq) throws IOException {
        if (out != null) {
            out.append(csq);
            return this;
        }
        return super.append(csq);
    }

    @Override
    public Writer append(CharSequence csq, int start, int end) throws IOException {
        if (out != null) {
            out.append(csq, start, end);
            return this;
        }
        return super.append(csq, start, end);
    }

    @Override
    public Writer append(char c) throws IOException {
        if (out != null) {
            out.append(c);
            return this;
        }
        return super.append(c);
    }

    @Override
    public void flush() throws IOException {
        if (out != null) {
            out.flush();
        } else {
            super.flush();
        }
    }

    @Override
    public void close() throws IOException {
        try {
            if (out != null) {
                try {
                    out.close();
                } finally {
                    try {
                        super.close();
                    } catch (IOException ignored) {
                        // The descriptor of the superclass is not used.
                    }
                }
            } else {
                super.close();
            }
        } finally {
            B9CFileStreams.deleteDiscard(discard);
        }
    }
}
