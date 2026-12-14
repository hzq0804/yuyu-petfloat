package com.dsha.petfloat;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.IOException;

/**
 * 给系统安装器临时提供 APK 文件的 content:// 地址。
 * 只允许读取应用私有目录（cacheDir / filesDir）内的文件，不导出，靠一次性 URI 授权访问。
 */
public class ApkProvider extends ContentProvider {
    public static final String AUTHORITY = "com.dsha.petfloat.apkprovider";
    public static final String MIME_APK = "application/vnd.android.package-archive";
    private static final int CODE_FILE = 1;
    private static final UriMatcher MATCHER = new UriMatcher(UriMatcher.NO_MATCH);
    static {
        MATCHER.addURI(AUTHORITY, "file/*", CODE_FILE);
    }

    public static Uri uriFor(File f) {
        return Uri.parse("content://" + AUTHORITY + "/file/" + f.getName());
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private File resolve(Uri uri) throws SecurityException {
        if (MATCHER.match(uri) != CODE_FILE) throw new SecurityException("bad uri");
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("..") || name.contains("/")) throw new SecurityException("bad name");
        File baseCache = getContext().getCacheDir();
        File baseFiles = getContext().getFilesDir();
        File cand = new File(baseCache, "apk_install" + File.separator + name);
        File cand2 = new File(baseFiles, "wb_workspace" + File.separator + name);
        try {
            String cc = baseCache.getCanonicalPath() + File.separator;
            if (cand.getCanonicalPath().startsWith(cc) && cand.exists()) return cand;
            String fc = baseFiles.getCanonicalPath() + File.separator;
            if (cand2.getCanonicalPath().startsWith(fc) && cand2.exists()) return cand2;
        } catch (IOException e) {
            throw new SecurityException("resolve fail");
        }
        throw new SecurityException("file not found");
    }

    @Override
    public String getType(Uri uri) {
        return MIME_APK;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        File f = resolve(uri);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f;
        try {
            f = resolve(uri);
        } catch (SecurityException e) {
            return null;
        }
        if (projection == null) {
            projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        }
        MatrixCursor c = new MatrixCursor(projection);
        Object[] row = new Object[projection.length];
        for (int i = 0; i < projection.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(projection[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(projection[i])) row[i] = f.length();
            else row[i] = null;
        }
        c.addRow(row);
        return c;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
}
