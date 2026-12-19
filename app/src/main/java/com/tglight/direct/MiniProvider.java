package com.tglight.direct;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Read-only bridge for sharing files downloaded by this app with system installers
 * and viewers. The provider is not exported; access is only possible through URI
 * grants attached to intents this app sends.
 */
public class MiniProvider extends ContentProvider {
    public static final String AUTH = "com.tglight.direct.files";

    public static Uri uriFor(File file) {
        return Uri.parse("content://" + AUTH + file.getAbsolutePath());
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase();
        if (path.endsWith(".apk")) {
            return "application/vnd.android.package-archive";
        }
        if (path.endsWith(".jpg") || path.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (path.endsWith(".png")) {
            return "image/png";
        }
        if (path.endsWith(".gif")) {
            return "image/gif";
        }
        if (path.endsWith(".webp")) {
            return "image/webp";
        }
        if (path.endsWith(".mp4")) {
            return "video/mp4";
        }
        if (path.endsWith(".mp3") || path.endsWith(".m4a")) {
            return "audio/mpeg";
        }
        if (path.endsWith(".pdf")) {
            return "application/pdf";
        }
        if (path.endsWith(".zip")) {
            return "application/zip";
        }
        if (path.endsWith(".txt") || path.endsWith(".js")) {
            return "text/plain";
        }
        return "application/octet-stream";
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

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (uri.getPath() == null) {
            throw new FileNotFoundException("empty path");
        }
        File file = new File(uri.getPath());
        if (!isInsideAppStorage(file)) {
            throw new FileNotFoundException("outside app storage");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private boolean isInsideAppStorage(File file) {
        try {
            String path = file.getCanonicalPath();
            String[] roots = {
                    getContext().getFilesDir().getCanonicalPath(),
                    getContext().getCacheDir().getCanonicalPath()
            };
            String external = getContext().getExternalFilesDir(null) == null
                    ? null : getContext().getExternalFilesDir(null).getCanonicalPath();
            for (String root : roots) {
                if (root != null && (path.equals(root) || path.startsWith(root + File.separator))) {
                    return true;
                }
            }
            if (external != null
                    && (path.equals(external) || path.startsWith(external + File.separator))) {
                return true;
            }
            // APKs already sitting in the system Download folder are listed by the
            // download centre as well, so they have to be openable too.
            File pub = android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS);
            if (pub != null) {
                String root = pub.getCanonicalPath();
                if (path.startsWith(root + File.separator)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
