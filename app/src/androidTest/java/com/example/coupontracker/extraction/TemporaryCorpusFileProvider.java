package com.example.coupontracker.extraction;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

public final class TemporaryCorpusFileProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException("Provider is read-only");
        try {
            String name = uri.getLastPathSegment();
            File file = TemporaryCorpusFixtureContract.validate(
                    getContext(), name, TemporaryCorpusFixtureContract.expectedHash(getContext(), name));
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (Exception error) {
            FileNotFoundException wrapped = new FileNotFoundException(error.getMessage());
            wrapped.initCause(error);
            throw wrapped;
        }
    }

    @Override public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        return name != null && (name.endsWith(".jpg") || name.endsWith(".jpeg"))
                ? "image/jpeg" : "image/png";
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) {
        try {
            String name = uri.getLastPathSegment();
            File file = TemporaryCorpusFixtureContract.validate(
                    getContext(), name, TemporaryCorpusFixtureContract.expectedHash(getContext(), name));
            String[] columns = projection == null
                    ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}
                    : projection;
            MatrixCursor cursor = new MatrixCursor(columns);
            Object[] row = new Object[columns.length];
            for (int i = 0; i < columns.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) row[i] = name;
                if (OpenableColumns.SIZE.equals(columns[i])) row[i] = file.length();
            }
            cursor.addRow(row);
            return cursor;
        } catch (Exception error) {
            throw new IllegalArgumentException("Invalid temporary fixture URI", error);
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw readOnly(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw readOnly(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw readOnly();
    }
    private UnsupportedOperationException readOnly() {
        return new UnsupportedOperationException("Provider is read-only");
    }
}
