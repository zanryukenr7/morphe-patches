package app.black9cloud.extension;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;

/**
 * A PrintStream the patch constructs in place of {@code new PrintStream(file)}, so the files the
 * app writes below its private directory are stored encrypted.
 */
public final class B9CPrintStream extends PrintStream {

    public B9CPrintStream(File file) throws IOException {
        super(output(file));
    }

    public B9CPrintStream(File file, String charsetName) throws IOException {
        super(output(file), false, charsetName);
    }

    public B9CPrintStream(String name) throws IOException {
        this(new File(name));
    }

    public B9CPrintStream(String name, String charsetName) throws IOException {
        this(new File(name), charsetName);
    }

    private static OutputStream output(File file) throws IOException {
        OutputStream encrypted = B9CFileStreams.outputFor(file, false);
        return encrypted != null ? encrypted : new FileOutputStream(B9CFileStreams.targetFor(file, false));
    }
}
