package com.blueskk.narro.app.data.repository;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;

/** This provider runs in the test APK process, without the target APK's Kotlin runtime. */
public final class DeniedDocumentProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        throw new SecurityException("Denied for regression test");
    }
    @Override public String getType(Uri uri) { return "text/plain"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new SecurityException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new SecurityException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new SecurityException();
    }
}
