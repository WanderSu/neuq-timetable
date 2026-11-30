package com.neuq.tt;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/** 只读地把导出的 .ics 交给系统分享面板，不申请存储权限 */
public class ExportProvider extends ContentProvider {
    public boolean onCreate() { return true; }

    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File dir = getContext().getExternalFilesDir("export");
        File f = new File(dir, uri.getLastPathSegment());
        if (!f.exists()) throw new FileNotFoundException(f.getAbsolutePath());
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    public String getType(Uri uri) {
        String n = uri.getLastPathSegment();
        return n != null && n.toLowerCase().endsWith(".png") ? "image/png" : "text/calendar";
    }
    public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    public Uri insert(Uri u, ContentValues v) { return null; }
    public int delete(Uri u, String s, String[] a) { return 0; }
    public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
