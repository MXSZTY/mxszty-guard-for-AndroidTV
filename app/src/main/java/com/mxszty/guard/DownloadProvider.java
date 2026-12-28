package com.mxszty.guard;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

public class DownloadProvider extends ContentProvider {
    public static final String AUTHORITY = "com.mxszty.guard.provider";

    private File resolve(Uri uri) {
        if (uri == null) {
            return null;
        }
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 2 || !"download".equals(segs.get(0))) {
            return null;
        }
        String name = segs.get(1);
        if (name == null || name.isEmpty()) {
            return null;
        }
        Context ctx = getContext();
        if (ctx == null) {
            return null;
        }
        File dir = new File(ctx.getFilesDir(), "downloads");
        File file = new File(dir, name);
        try {
            File parent = file.getCanonicalFile().getParentFile();
            if (parent == null || !parent.equals(dir.getCanonicalFile())) {
                return null;
            }
        } catch (IOException e) {
            return null;
        }
        return file;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(@NonNull Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file = resolve(uri);
        MatrixCursor cursor = new MatrixCursor(new String[]{
                OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        if (file != null && file.exists() && file.isFile()) {
            cursor.addRow(new Object[]{file.getName(), file.length()});
        }
        return cursor;
    }

    @Override
    public String getType(@NonNull Uri uri) {
        File file = resolve(uri);
        if (file != null && file.getName().toLowerCase().endsWith(".apk")) {
            return "application/vnd.android.package-archive";
        }
        return "application/octet-stream";
    }

    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode)
            throws FileNotFoundException {
        File file = resolve(uri);
        if (file == null || !file.exists() || !file.isFile()) {
            throw new FileNotFoundException("APK not found");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(@NonNull Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int delete(@NonNull Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int update(@NonNull Uri uri, ContentValues values, String selection,
                      String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }
}
