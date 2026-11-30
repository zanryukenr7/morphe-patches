package app.black9cloud.extension;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;

/**
 * A PrintWriter the patch constructs in place of {@code new PrintWriter(file)}, so the files the
 * app writes below its private directory are stored encrypted.
 */
public final class B9CPrintWriter extends PrintWriter {

    public B9CPrintWriter(File file) throws FileNotFoundException {
        super(writer(file, false, null));
    }

    public B9CPrintWriter(File file, String charsetName) throws FileNotFoundException {
        super(writer(file, false, charsetName));
    }

    public B9CPrintWriter(String name) throws FileNotFoundException {
        this(new File(name));
    }

    public B9CPrintWriter(String name, String charsetName) throws FileNotFoundException {
        this(new File(name), charsetName);
    }

    private static java.io.Writer writer(File file, boolean append, String charsetName)
            throws FileNotFoundException {
        try {
            return B9CFileStreams.writerFor(file, append, charsetName);
        } catch (IOException e) {
            FileNotFoundException failure = new FileNotFoundException(e.getMessage());
            failure.initCause(e);
            throw failure;
        }
    }
}
