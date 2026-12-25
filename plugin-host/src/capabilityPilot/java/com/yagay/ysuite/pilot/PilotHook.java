package com.yagay.ysuite.pilot;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.content.res.Resources;
import android.content.res.Configuration;
import android.net.Uri;
import android.util.Log;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import java.lang.ref.WeakReference;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** One entry for fixtures and explicitly scoped, expiring user-app trials. */
public final class PilotHook extends XposedModule {
    private static final String ALPHA="com.yagay.ysuite.capabilityfixture.alpha";
    private static final String BETA="com.yagay.ysuite.capabilityfixture.beta";
    private static final Uri HOST=Uri.parse("content://com.yagay.YSuite.capabilitypilot.extension.pilot");
    private XposedInterface.HookHandle observation;
    private boolean bootstrapped;
    private boolean leaseListenersReady;
    private boolean liveBootstrap;
    private boolean liveConfigurationHook;
    private boolean liveMetricsHook;
    private final ThreadLocal<Boolean> readingPlatformMetrics=new ThreadLocal<>();
    private record FontProfile(WeakReference<Resources> resources,ScopedDisplayLease rule,
                               YParamFontMetricsGuard.Geometry geometry,DisplayMetrics adjusted) {}
    private volatile FontProfile liveFontProfile;
    private String processName="";
    private volatile ScopedDisplayLease liveLease;
    private volatile int boot=-1;
    private SharedPreferences.OnSharedPreferenceChangeListener liveListener;
    private SharedPreferences.OnSharedPreferenceChangeListener diagListener;
    private volatile YDiagResumeLease resumeLease;
    private final YDiagResumeLease.Evidence resumeEvidence=new YDiagResumeLease.Evidence();
    private final java.util.concurrent.atomic.AtomicBoolean liveEvidence=new java.util.concurrent.atomic.AtomicBoolean();

    @Override public void onModuleLoaded(ModuleLoadedParam param){processName=param.getProcessName();}

    @Override public synchronized void onPackageReady(PackageReadyParam param) {
        var pkg=param.getPackageName();
        if(!ALPHA.equals(pkg)&&!BETA.equals(pkg)){
            if(param.isFirstPackage()&&ScopedDisplayLease.validTarget(pkg)&&pkg.equals(processName))listenForLeases(pkg);
            return;
        }
        if(bootstrapped)return;
        try {
            var target=Class.forName("com.yagay.ysuite.capabilityfixture.ProbeActivity",false,param.getClassLoader());
            var read=target.getDeclaredMethod("sample");
            hook(target.getDeclaredMethod("onResume")).intercept(chain->{
                Object result=chain.proceed();
                refresh((Activity)chain.getThisObject(),read);
                return result;
            });
            if(ALPHA.equals(pkg)) {
                hook(target.getDeclaredMethod("sampleConfiguration")).intercept(chain->{
                    var original=(Configuration)chain.proceed();
                    float scale=readFontScale((Activity)chain.getThisObject());
                    if(original==null||scale==0f)return original;
                    // YParam's fontScale behavior, on a copy so shared Resources remain unchanged.
                    var out=new Configuration(original);
                    out.fontScale=scale;
                    return out;
                });
            }
            bootstrapped=true;
        } catch(ReflectiveOperationException | RuntimeException unavailable){
            log(Log.WARN,"YSuite.CapabilityPilot","Fixture entry unavailable",unavailable);
        }
    }

    private synchronized void listenForLeases(String pkg){
        if(leaseListenersReady)return;
        leaseListenersReady=true;
        var handler=new Handler(Looper.getMainLooper());
        // Listen even with no initial rule. The framework, not the plugin, chooses which apps load this module.
        try {
            SharedPreferences prefs=getRemotePreferences(ScopedDisplayLease.PREFS);
            liveListener=(updated,key)->{
                if(key==null||ScopedDisplayLease.KEY.equals(key)){
                    try{liveLease=ScopedDisplayLease.decode(updated.getString(ScopedDisplayLease.KEY,null));}
                    catch(RuntimeException e){liveLease=null;}
                    if(ScopedResumeGate.wanted(pkg,SystemClock.elapsedRealtime(),liveLease,resumeLease))
                        handler.post(()->ensureLiveResumeHook(pkg));
                }
            };
            prefs.registerOnSharedPreferenceChangeListener(liveListener);
            liveListener.onSharedPreferenceChanged(prefs,ScopedDisplayLease.KEY);
        } catch(RuntimeException unavailable){liveLease=null;}
        try {
            SharedPreferences prefs=getRemotePreferences(YDiagResumeLease.PREFS);
            diagListener=(updated,key)->{
                if(key==null||YDiagResumeLease.KEY.equals(key)){
                    try{resumeLease=YDiagResumeLease.decode(updated.getString(YDiagResumeLease.KEY,null));}
                    catch(RuntimeException e){resumeLease=null;}
                    if(ScopedResumeGate.wanted(pkg,SystemClock.elapsedRealtime(),liveLease,resumeLease))
                        handler.post(()->ensureLiveResumeHook(pkg));
                }
            };
            prefs.registerOnSharedPreferenceChangeListener(diagListener);
            diagListener.onSharedPreferenceChanged(prefs,YDiagResumeLease.KEY);
        } catch(RuntimeException unavailable){resumeLease=null;}
        ensureLiveResumeHook(pkg);
    }

    private synchronized void ensureLiveResumeHook(String pkg){
        if(liveBootstrap||!ScopedResumeGate.wanted(pkg,SystemClock.elapsedRealtime(),liveLease,resumeLease))return;
        try{
            hook(Instrumentation.class.getDeclaredMethod("callActivityOnResume",Activity.class)).intercept(chain->{
                var a=(Activity)chain.getArg(0);
                boolean intended=a!=null&&pkg.equals(a.getPackageName())&&(a.getApplicationInfo().flags&
                        (ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0;
                var observationRule=resumeLease;
                if(intended&&ScopedResumeGate.wanted(pkg,SystemClock.elapsedRealtime(),liveLease,resumeLease)){
                    try {
                        boot=Settings.Global.getInt(a.getContentResolver(),"boot_count",-1);
                        var rule=liveLease;
                        if(rule!=null&&rule.percentFor(pkg,boot,SystemClock.elapsedRealtime())>0) {
                            prepareLiveFont(a,rule);
                            installLiveFont(pkg);
                        } else liveFontProfile=null;
                    }catch(ReflectiveOperationException|RuntimeException refused){
                        log(Log.WARN,"YSuite.CapabilityPilot","Live display unavailable",refused);
                    }
                } else {boot=-1;liveFontProfile=null;}
                Object result=chain.proceed();
                long now=SystemClock.elapsedRealtime();
                if(intended&&observationRule!=null&&observationRule.equals(resumeLease)&&observationRule.active(pkg,boot,now)){
                    int sample=resumeEvidence.mark(observationRule,now);
                    if(sample>0) {
                        try { log(Log.INFO,"YSuite.YDiag","Activity resume observed; sample "+sample); }
                        catch(RuntimeException unavailable){ /* Observation must not affect the app. */ }
                    }
                }
                return result;
            });
            liveBootstrap=true;
        }catch(ReflectiveOperationException|RuntimeException unavailable){
            liveLease=null;
            resumeLease=null;
            log(Log.WARN,"YSuite.CapabilityPilot","No live activity bootstrap",unavailable);
        }
    }

    private void prepareLiveFont(Activity a,ScopedDisplayLease rule){
        liveFontProfile=null;
        readingPlatformMetrics.set(true);
        try {
            var resources=a.getResources();
            var original=resources.getDisplayMetrics();
            var override=new Configuration();
            override.fontScale=YParamTextScale.scale(rule.percent());
            // Ask Android for its own metric conversion, including nonlinear SP on Android 14+.
            var scaled=a.createConfigurationContext(override).getResources().getDisplayMetrics();
            var bounds=geometry(original);
            if(!bounds.compatible(geometry(scaled)))return;
            float sample=TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,16f,scaled);
            if(!Float.isFinite(sample)||sample<=0f)return;
            var detached=new DisplayMetrics();
            detached.setTo(scaled);
            liveFontProfile=new FontProfile(new WeakReference<>(resources),rule,bounds,detached);
        }finally { readingPlatformMetrics.remove(); }
    }

    private static YParamFontMetricsGuard.Geometry geometry(DisplayMetrics dm){
        return new YParamFontMetricsGuard.Geometry(dm.widthPixels,dm.heightPixels,dm.densityDpi,dm.density,dm.xdpi,dm.ydpi);
    }

    private FontProfile activeFont(String pkg,Object resources){
        if(Boolean.TRUE.equals(readingPlatformMetrics.get()))return null;
        var profile=liveFontProfile;
        var rule=liveLease;
        return profile!=null&&profile.resources().get()==resources&&profile.rule().equals(rule)&&
                rule.percentFor(pkg,boot,SystemClock.elapsedRealtime())>0?profile:null;
    }

    private synchronized void installLiveFont(String pkg) throws ReflectiveOperationException {
        if(!liveMetricsHook){
            hook(Resources.class.getDeclaredMethod("getDisplayMetrics")).intercept(chain->{
                var original=(DisplayMetrics)chain.proceed();
                var profile=activeFont(pkg,chain.getThisObject());
                if(profile==null||original==null||!profile.geometry().compatible(geometry(original)))return original;
                var copy=new DisplayMetrics();
                copy.setTo(profile.adjusted());
                if(liveEvidence.compareAndSet(false,true)) {
                    try{log(Log.INFO,"YSuite.CapabilityPilot","Observed target app font metrics");}
                    catch(RuntimeException ignored){ /* Evidence never changes app control flow. */ }
                }
                return copy;
            });
            liveMetricsHook=true;
        }
        if(!liveConfigurationHook){
            hook(Resources.class.getDeclaredMethod("getConfiguration")).intercept(chain->{
                var original=(Configuration)chain.proceed();
                var profile=activeFont(pkg,chain.getThisObject());
                if(original==null||profile==null)return original;
                var copy=new Configuration(original);
                copy.fontScale=YParamTextScale.scale(profile.rule().percent());
                return copy;
            });
            liveConfigurationHook=true;
        }
    }

    private synchronized void refresh(Activity context,java.lang.reflect.Method read){
        if(active(context,"active") == 0) { removeObservation(); return; }
        if(observation!=null)return;
        observation=hook(read).intercept(chain->{
            Object result=chain.proceed();
            // Re-check the host for every observed invocation. Uninstall invalidates the subscription.
            if(active((Activity)chain.getThisObject(),"observed")==0)removeObservation();
            return result;
        });
    }

    private synchronized void removeObservation(){
        if(observation!=null) { observation.unhook(); observation=null; }
    }

    private static float readFontScale(Activity a){
        try {
            var b=a.getContentResolver().call(HOST,"font.scale.read",null,null);
            return b==null?0f:YParamTextScale.scale(b.getInt("percent",0));
        }catch(RuntimeException unavailable){ return 0f; }
    }

    private static int active(Activity activity,String action) {
        try {
            var b=activity.getContentResolver().call(HOST,action,null,null);
            return b==null?0:b.getInt("subscribers",0);
        } catch(RuntimeException unavailable) { return 0; }
    }
}
