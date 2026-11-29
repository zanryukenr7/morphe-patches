package app.black9cloud.extension;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Lets other apps read the files this app shares, which live in the share directory of the cache,
 * see {@link B9CShare}. Nothing else of the app is reachable through it.
 */
public class B9CShareProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (getContext() == null) {
            throw new FileNotFoundException("No app");
        }
        File directory;
        try {
            directory = B9CShare.shareDirectory(getContext());
        } catch (Exception e) {
            throw new FileNotFoundException("No share directory");
        }
        String name = uri.getLastPathSegment();
        File file = name == null ? null : new File(directory, name);
        if (file == null || !file.isFile()
                || !file.getAbsolutePath().startsWith(directory.getAbsolutePath() + "/")) {
            throw new FileNotFoundException("No such shared file");
        }
        boolean write = "w".equals(mode) || "wt".equals(mode);
        return ParcelFileDescriptor.open(file,
                write ? ParcelFileDescriptor.MODE_WRITE_ONLY : ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/octet-stream";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
