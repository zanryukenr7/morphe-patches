package app.black9cloud.extension;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * A FileOutputStream the patch constructs in place of {@code new FileOutputStream(file)}, so
 * the files the app writes below its private directory are stored encrypted. The app gets a
 * FileOutputStream, so code that expects that type keeps working.
 *
 * Only the content written through this class is encrypted. The descriptor and the channel of the
 * superclass belong to the file as it is on disk, with the header of an encrypted file.
 */
public final class B9CFileOutputStream extends FileOutputStream {

    private final OutputStream target;

    /** The throwaway file the superclass opened instead of the file, or null. */
    private final File discard;

    public B9CFileOutputStream(File file) throws IOException {
        this(file, false);
    }

    public B9CFileOutputStream(File file, boolean append) throws IOException {
        this(file, append, B9CFileStreams.discardTargetFor(file));
    }

    private B9CFileOutputStream(File file, boolean append, File discard) throws IOException {
        super(B9CFileStreams.targetFor(file, discard), append);
        this.discard = discard;
        target = B9CFileStreams.outputFor(file, append);
    }

    public B9CFileOutputStream(String name) throws IOException {
        this(new File(name));
    }

    public B9CFileOutputStream(String name, boolean append) throws IOException {
        this(new File(name), append);
    }

    @Override
    public void write(int b) throws IOException {
        if (target != null) {
            target.write(b);
        } else {
            super.write(b);
        }
    }

    @Override
    public void write(byte[] bytes) throws IOException {
        if (target != null) {
            target.write(bytes);
        } else {
            super.write(bytes);
        }
    }

    @Override
    public void write(byte[] bytes, int offset, int length) throws IOException {
        if (target != null) {
            target.write(bytes, offset, length);
        } else {
            super.write(bytes, offset, length);
        }
    }

    @Override
    public void flush() throws IOException {
        if (target != null) {
            target.flush();
        } else {
            super.flush();
        }
    }

    @Override
    public void close() throws IOException {
        try {
            if (target != null) {
                try {
                    target.close();
                } finally {
                    super.close();
                }
            } else {
                super.close();
            }
        } finally {
            B9CFileStreams.deleteDiscard(discard);
        }
    }
}
