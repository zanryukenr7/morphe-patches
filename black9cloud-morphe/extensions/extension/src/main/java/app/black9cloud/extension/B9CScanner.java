package app.black9cloud.extension;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Scanner;

/**
 * A Scanner the patch constructs in place of {@code new Scanner(file)}, which reads the files the
 * app stored encrypted decrypted.
 */
public final class B9CScanner extends Scanner {

    public B9CScanner(File file) throws FileNotFoundException {
        super(input(file));
    }

    public B9CScanner(File file, String charsetName) throws FileNotFoundException {
        super(input(file), charsetName);
    }

    private static InputStream input(File file) throws FileNotFoundException {
        try {
            InputStream decrypted = B9CFileStreams.inputFor(file);
            return decrypted != null ? decrypted : new FileInputStream(file);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (IOException e) {
            FileNotFoundException failure = new FileNotFoundException(e.getMessage());
            failure.initCause(e);
            throw failure;
        }
    }
}
