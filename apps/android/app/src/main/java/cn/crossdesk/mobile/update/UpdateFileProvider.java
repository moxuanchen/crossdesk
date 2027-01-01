package cn.crossdesk.mobile.update;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal zero-dependency read-only ContentProvider that exposes only the
 * verified staged APK at cache/updates/update.apk to the system package installer.
 */
public final class UpdateFileProvider extends ContentProvider {
    public static final String UPDATE_PATH = "/update.apk";
    public static final String MIME_APK = "application/vnd.android.package-archive";

    public static Uri contentUri(Context context) {
        return Uri.parse("content://" + context.getPackageName() + ".updateprovider" + UPDATE_PATH);
    }

    public static File stagedApk(Context context) {
        return new File(new File(context.getCacheDir(), "updates"), "update.apk");
    }

    private File resolveAllowedFile(Uri uri) throws FileNotFoundException {
        Context context = getContext();
        if (context == null || uri == null || !UPDATE_PATH.equals(uri.getPath())) {
            throw new FileNotFoundException("Unsupported update URI");
        }
        File file = stagedApk(context);
        if (!file.isFile()) {
            throw new FileNotFoundException("Staged update APK not found");
        }
        return file;
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        return uri != null && UPDATE_PATH.equals(uri.getPath()) ? MIME_APK : null;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        File file;
        try {
            file = resolveAllowedFile(uri);
        } catch (FileNotFoundException error) {
            return null;
        }
        String[] cols = projection != null ? projection
                : new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE };
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = file.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = file.length();
            }
        }
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        cursor.addRow(row);
        return cursor;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("UpdateFileProvider is strictly read-only");
        }
        return ParcelFileDescriptor.open(resolveAllowedFile(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
