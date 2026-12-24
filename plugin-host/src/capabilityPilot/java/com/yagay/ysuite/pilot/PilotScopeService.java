package com.yagay.ysuite.pilot;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.os.Build;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.provider.Settings;
import io.github.libxposed.service.XposedService;
import com.yagay.common.sdk.plugin.YCapabilityGrantPolicy.Revision;
import io.github.libxposed.service.XposedServiceHelper;
import java.util.TreeSet;
import java.util.List;

/** One official service listener. Never requests or alters the framework scope. */
final class PilotScopeService implements XposedServiceHelper.OnServiceListener {
    private static final PilotScopeService INSTANCE=new PilotScopeService();
    private volatile XposedService current;
    private boolean started;
    private final BroadcastReceiver changes=new BroadcastReceiver(){
        @Override public void onReceive(Context ctx,Intent intent){
            // Process-level receiver; updates/uninstalls of one extension must not stop the other.
            var data=intent.getData();
            String changed=data==null?null:data.getSchemeSpecificPart();
            if(changed==null||YTaskMemory.PACKAGE.equals(changed)||YTaskMemory.LEGACY.equals(changed))
                PilotProvider.memoryResult.clear();
            invalidateChanged(changed);
        }
    };
    static PilotScopeService get(){return INSTANCE;}

    synchronized void start(Context host) {
        if(started)return;
        var context=host.getApplicationContext();
        var filter=new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        filter.addDataScheme("package");
        if(Build.VERSION.SDK_INT>=33)context.registerReceiver(changes,filter,Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(changes,filter);
        started=true;
        XposedServiceHelper.registerListener(this);
    }
    @Override public synchronized void onServiceBind(XposedService service) { current=service; invalidate(); invalidateDiag(); }
    @Override public synchronized void onServiceDied(XposedService service) { if(current==service)current=null; }
    synchronized void invalidate() {
        var service=current;
        if(service==null)return;
        try{ service.getRemotePreferences(ScopedDisplayLease.PREFS).edit().remove(ScopedDisplayLease.KEY).commit(); }
        catch(RuntimeException unavailable){ /* Existing bounded lease expires on its own. */ }
    }

    synchronized void invalidateDiag() {
        var service=current;
        if(service==null)return;
        try { service.getRemotePreferences(YDiagResumeLease.PREFS).edit().remove(YDiagResumeLease.KEY).commit(); }
        catch(RuntimeException unavailable){ /* Existing bounded lease expires on its own. */ }
    }

    synchronized boolean publishResume(Context host,Revision expected,String chosen) {
        var service=current;
        if(service==null||!eligible(host,YDiagSnapshot.LEGACY).contains(chosen))return false;
        try {
            if(!new PilotCatalog(host).diagAllowed(expected,PilotCatalog.YDIAG_RESUME))return false;
            int boot=Settings.Global.getInt(host.getContentResolver(),"boot_count",-1);
            var lease=YDiagResumeLease.issue(chosen,boot,SystemClock.elapsedRealtime());
            return lease!=null&&current==service&&service.getRemotePreferences(YDiagResumeLease.PREFS)
                    .edit().putString(YDiagResumeLease.KEY,lease.encode()).commit();
        }catch(RuntimeException unavailable){return false;}
    }

    private synchronized void invalidateChanged(String changed) {
        var service=current;
        if(service==null)return;
        try {
            var prefs=service.getRemotePreferences(ScopedDisplayLease.PREFS);
            var lease=ScopedDisplayLease.decode(prefs.getString(ScopedDisplayLease.KEY,null));
            if(lease!=null&&(PilotProvider.ALPHA.equals(changed)||PilotProvider.BETA.equals(changed)
                    ||ScopedResumeGate.cancelOnChange(changed,lease.target(),PilotProvider.YPARAM,"com.yagay.yparam")))
                prefs.edit().remove(ScopedDisplayLease.KEY).commit();
        }catch(RuntimeException unavailable){ /* Existing bounded lease expires on its own. */ }
        try {
            var prefs=service.getRemotePreferences(YDiagResumeLease.PREFS);
            var lease=YDiagResumeLease.decode(prefs.getString(YDiagResumeLease.KEY,null));
            if(lease!=null&&ScopedResumeGate.cancelOnChange(changed,lease.target(),YDiagSnapshot.PKG,YDiagSnapshot.LEGACY))
                prefs.edit().remove(YDiagResumeLease.KEY).commit();
        }catch(RuntimeException unavailable){ /* Existing bounded lease expires on its own. */ }
    }

    List<String> eligible(Context host) {
        return eligible(host, "com.yagay.yparam");
    }

    List<String> eligible(Context host, String legacyPackage) {
        var service=current;
        if(service==null||legacyInstalled(host, legacyPackage))return java.util.Collections.emptyList();
        try {
            var scope=service.getScope();
            if(scope==null)return java.util.Collections.emptyList();
            var allowed=new TreeSet<String>();
            var pm=host.getPackageManager();
            var launchables=pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0);
            for(var ri:launchables){
                var ai=ri.activityInfo==null?null:ri.activityInfo.applicationInfo;
                if(ai==null||!ai.enabled||!ScopedDisplayLease.validTarget(ai.packageName)||!scope.contains(ai.packageName)
                        ||(ai.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0)continue;
                allowed.add(ai.packageName);
            }
            return java.util.Collections.unmodifiableList(new java.util.ArrayList<>(allowed));
        }catch(RuntimeException unavailable){return java.util.Collections.emptyList();}
    }

    private boolean legacyInstalled(Context c,String legacyPackage){
        try{ c.getPackageManager().getApplicationInfo(legacyPackage,0);return true; }
        catch(PackageManager.NameNotFoundException notInstalled){return false;}
        catch(RuntimeException unknown){return true;}
    }

    synchronized boolean publish(Context host,String chosen) {
        var service=current;
        if(service==null||!eligible(host).contains(chosen))return false;
        try {
            int percent=new PilotCatalog(host).currentRealYParamScale();
            if(percent<=0)return false;
            int boot=Settings.Global.getInt(host.getContentResolver(),"boot_count",-1);
            var lease=ScopedDisplayLease.issue(chosen,percent,boot,SystemClock.elapsedRealtime());
            return lease!=null&&current==service
                    &&service.getRemotePreferences(ScopedDisplayLease.PREFS).edit().putString(ScopedDisplayLease.KEY,lease.encode()).commit();
        }catch(RuntimeException unavailable){return false;}
    }
}
