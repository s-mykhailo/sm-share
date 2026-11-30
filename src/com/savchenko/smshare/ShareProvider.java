package com.savchenko.smshare;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/** Віддає файли з поточного вибору іншим застосункам (системному Bluetooth-обміну), без інтернету. */
public class ShareProvider extends ContentProvider {

    static final String AUTHORITY = "com.savchenko.smshare.files";

    /** Посилання на файл за номером у виборі. */
    static Uri uriFor(int index) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath(String.valueOf(index)).build();
    }

    /** Старий API для одного файлу: перший (і єдиний) файл вибору. */
    static Uri uriFor(String name) {
        return uriFor(0);
    }

    @Override public boolean onCreate() { return true; }

    private static Share.Item itemAt(Uri u) {
        List<Share.Item> items = Share.items();
        if (items.isEmpty()) return null;
        String seg = u.getLastPathSegment();
        int idx = 0;
        try { idx = Integer.parseInt(seg); } catch (Exception ignored) {}
        if (idx < 0 || idx >= items.size()) return null;
        return items.get(idx);
    }

    @Override
    public Cursor query(Uri u, String[] projection, String sel, String[] args, String order) {
        String[] cols = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols);
        Share.Item it = itemAt(u);
        if (it == null) return c;
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = it.name;
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = it.size >= 0 ? it.size : null;
        }
        c.addRow(row);
        return c;
    }

    @Override public String getType(Uri u) {
        Share.Item it = itemAt(u);
        return it != null && it.mime != null ? it.mime : "application/octet-stream";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        Share.Item it = itemAt(u);
        if (it == null) throw new FileNotFoundException("Файл не вибрано");
        File f = it.file;
        if (f != null) return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        if (it.uri != null) {
            ParcelFileDescriptor pfd = getContext().getContentResolver().openFileDescriptor(it.uri, "r");
            if (pfd != null) return pfd;
        }
        throw new FileNotFoundException("Файл не вибрано");
    }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
