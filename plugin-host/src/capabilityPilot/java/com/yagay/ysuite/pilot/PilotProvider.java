package com.yagay.ysuite.pilot;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.SystemClock;
import com.yagay.common.sdk.plugin.YCapabilityGrantPolicy.Revision;
import java.util.concurrent.atomic.AtomicLong;

/** Signed fixture and trial messages. All Root work remains unreachable from IPC. */
public final class PilotProvider extends ContentProvider {
    public static final Uri URI=Uri.parse("content://com.yagay.YSuite.capabilitypilot.extension.pilot");
    static final String ALPHA="com.yagay.ysuite.capabilityfixture.alpha";
    static final String YPARAM="com.yagay.yparam.hostedtest";
    static final String BETA="com.yagay.ysuite.capabilityfixture.beta";
    static final AtomicLong hits=new AtomicLong();
    static final AtomicLong lastObservation=new AtomicLong();
    static final HostedResult<Revision,YTaskSystemSummary.Result> memoryResult=new HostedResult<>();
    private static final String MEMORY_READ="system.summary.read.v1";

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method,String arg,Bundle extras) {
        String pkg=getCallingPackage();
        boolean task=YTaskMemory.PACKAGE.equals(pkg);
        if ((!ALPHA.equals(pkg)&&!BETA.equals(pkg)&&!YPARAM.equals(pkg)&&!task)||arg!=null||getContext()==null||
                getContext().getPackageManager().checkSignatures(android.os.Process.myUid(),Binder.getCallingUid())!=PackageManager.SIGNATURE_MATCH)
            throw new SecurityException("Fixture caller required");
        boolean edit="font.scale.write".equals(method);
        if(task!=MEMORY_READ.equals(method))throw new SecurityException("Memory summary is restricted to YTaskManager");
        if(YPARAM.equals(pkg)&&!edit)throw new SecurityException("YParam only submits its typed display rule");
        if(edit ? extras==null||extras.size()!=1||!extras.containsKey("percent") : extras!=null)
            throw new IllegalArgumentException("Invalid argument");
        long caller=Binder.clearCallingIdentity();
        try {
            var catalog=new PilotCatalog(getContext());
            Bundle b=new Bundle();
            if(task) {
                var revision=catalog.taskMemoryRevision();
                var snapshot=memoryResult.read(revision,SystemClock.elapsedRealtime());
                if(snapshot!=null&&catalog.taskMemoryAllowed(revision)){
                    var value=snapshot.value().memory();
                    b.putInt("cpuPercent",snapshot.value().cpuPercent());
                    b.putLong("expiresElapsed",snapshot.expires());
                    b.putLong("ramTotalKiB",value.ramTotalKiB());
                    b.putLong("ramUsedKiB",value.ramUsedKiB());
                    b.putLong("swapTotalKiB",value.swapTotalKiB());
                    b.putLong("swapUsedKiB",value.swapUsedKiB());
                }
                return b;
            }
            if(edit) {
                boolean accepted=catalog.changeFontScale(pkg,YParamTextScale.parse(extras.get("percent")));
                if(accepted)PilotScopeService.get().invalidate();
                b.putBoolean("accepted",accepted);
                return b;
            }
            if("font.scale.read".equals(method)) {
                if(!ALPHA.equals(pkg)) throw new SecurityException("Font scale read restricted to the Alpha target");
                b.putInt("percent",catalog.currentFontScale());
                return b;
            }
            if (!"active".equals(method)&&!"observed".equals(method)) throw new IllegalArgumentException("Unsupported operation");
            var observers=catalog.observers();
            if ("observed".equals(method)&&!observers.isEmpty()) {
                hits.incrementAndGet(); lastObservation.set(SystemClock.elapsedRealtime());
            }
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
