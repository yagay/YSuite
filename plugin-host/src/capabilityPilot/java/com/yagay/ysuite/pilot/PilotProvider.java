package com.yagay.ysuite.pilot;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicLong;

/** Signed fixture observation only. No Root, mutation, path arguments or external app targets. */
public final class PilotProvider extends ContentProvider {
    public static final Uri URI=Uri.parse("content://com.yagay.YSuite.capabilitypilot.extension.pilot");
    static final String ALPHA="com.yagay.ysuite.capabilityfixture.alpha";
    static final String BETA="com.yagay.ysuite.capabilityfixture.beta";
    static final AtomicLong hits=new AtomicLong();
    static final AtomicLong lastObservation=new AtomicLong();

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method,String arg,Bundle extras) {
        String pkg=getCallingPackage();
        if ((!ALPHA.equals(pkg)&&!BETA.equals(pkg))||arg!=null||extras!=null||getContext()==null||
                getContext().getPackageManager().checkSignatures(android.os.Process.myUid(),Binder.getCallingUid())!=PackageManager.SIGNATURE_MATCH)
            throw new SecurityException("Fixture caller required");
        if (!"active".equals(method)&&!"observed".equals(method)) throw new IllegalArgumentException("Unsupported operation");
        long caller=Binder.clearCallingIdentity();
        try {
            var observers=new PilotCatalog(getContext()).observers();
            if ("observed".equals(method)&&!observers.isEmpty()) {
                hits.incrementAndGet(); lastObservation.set(SystemClock.elapsedRealtime());
            }
            Bundle b=new Bundle();
            b.putInt("subscribers",observers.size());
            return b;
        } finally { Binder.restoreCallingIdentity(caller); }
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String sort) { throw new UnsupportedOperationException(); }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u,ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u,String s,String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u,ContentValues v,String s,String[] a) { throw new UnsupportedOperationException(); }
}
