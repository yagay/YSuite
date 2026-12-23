package com.yagay.ysuite.pilot;

import android.app.Activity;
import android.content.res.Configuration;
import android.net.Uri;
import android.util.Log;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** Runs only on the two inert, first-party fixture packages. */
public final class PilotHook extends XposedModule {
    private static final String ALPHA="com.yagay.ysuite.capabilityfixture.alpha";
    private static final String BETA="com.yagay.ysuite.capabilityfixture.beta";
    private static final Uri HOST=Uri.parse("content://com.yagay.YSuite.capabilitypilot.extension.pilot");
    private XposedInterface.HookHandle observation;
    private boolean bootstrapped;

    @Override public synchronized void onPackageReady(PackageReadyParam param) {
        var pkg=param.getPackageName();
        if(bootstrapped||(!ALPHA.equals(pkg)&&!BETA.equals(pkg)))return;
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
