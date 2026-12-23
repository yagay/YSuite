package com.yagay.ysuite.plugin;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import com.yagay.common.sdk.YCommon;
import com.yagay.common.sdk.YCommonAndroid;
import com.yagay.common.sdk.plugin.YPluginRuntime;
import com.yagay.common.sdk.window.YSafeActivity;
import com.yagay.common.sdk.window.YWindowInsets;
import com.yagay.suite.core.IndependentFeature;
import com.yagay.suite.api.FeatureRuntimeLog;
import com.yagay.yui.YCommonAppCompatActivity;
import com.yagay.yui.YCommonNativeActivity;
import com.yagay.yui.YComposeActivity;
import com.yagay.yui.YUiCommonBridge;
import com.yagay.yui.YUiLocaleBridge;

public final class CommonPluginApplication extends Application {
    private static final String META = "com.yagay.ysuite.plugin.";

    @Override public void onCreate() {
        super.onCreate();
        Bundle descriptor = descriptor();
        String id = required(descriptor,"ID");
        String entry = required(descriptor,"ENTRY");
        var options = new YCommon.Options(id).discoverModules(getClassLoader());
        if (getPackageName().equals(Application.getProcessName())) {
            YPluginRuntime.start(this,options);
            YUiLocaleBridge.install(YPluginRuntime::wrap);
            YUiCommonBridge.install(new YUiCommonBridge.Owner() {
                @Override public boolean isEntry(Context context) {
                    Activity activity = YUiCommonBridge.activity(context);
                    return activity != null && entry.equals(activity.getClass().getName());
                }
                @Override public boolean ownsWindow(Activity activity) { return activity instanceof YSafeActivity; }
                @Override public void prepareWindow(Activity activity,boolean dark) {
                    YWindowInsets.prepare(activity.getWindow());
                    YWindowInsets.appearance(activity.getWindow(),dark);
                }
                @Override public void bindWindow(View root) { YWindowInsets.bind(root); }
                @Override public void unbindWindow(View root) { YWindowInsets.unbind(root); }
                @Override public void open(Context context,int destination) {
                    CommonDiagnosticsActivity.open(context,destination);
                }
            });
            if (Build.VERSION.SDK_INT < 33) installLocaleRefresh();
        } else {
            try { YCommonAndroid.init(this,options); }
            catch (RuntimeException | LinkageError ignored) { /* Not an authority to fail feature startup. */ }
        }

        // General runtime evidence has one sink. Do not collect arbitrary command output or app data.
        try {
            YCommon sdk = YCommonAndroid.get();
            FeatureRuntimeLog.install((feature,level,failureType) -> sdk.log(level,"feature." + feature + ".event"
                    + (failureType == null ? "" : " error=" + failureType),null));
        } catch (RuntimeException | LinkageError unavailable) {
            android.util.Log.w("YCommon","Plugin diagnostics not initialized",unavailable);
        }

        try {
            IndependentFeature.start(this,id,entry,required(descriptor,"RUNTIME"),required(descriptor,"CAPABILITIES"));
            YCommonAndroid.get().log(4,"feature.initialized",null);
        } catch (Exception | LinkageError failure) {
            android.util.Log.e("PluginRuntime","Plugin initialization did not finish",failure);
            try { YCommonAndroid.get().log(6,"feature.initialization_failed " + failure.getClass().getSimpleName(),null); }
            catch (RuntimeException ignored) {}
        }
    }

    private void installLocaleRefresh() {
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity a) {
                if (!(a instanceof YComposeActivity || a instanceof YCommonAppCompatActivity || a instanceof YCommonNativeActivity)
                        || a.isDestroyed() || a.isFinishing() || !YPluginRuntime.managesLanguage(a)) return;
                var desired = YPluginRuntime.wrap(getApplicationContext()).getResources().getConfiguration().getLocales();
                if (!desired.equals(a.getResources().getConfiguration().getLocales())) a.recreate();
            }
            @Override public void onActivityCreated(Activity a,Bundle s) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a,Bundle s) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
    }

    private Bundle descriptor() {
        try {
            Bundle data = getPackageManager().getApplicationInfo(getPackageName(),PackageManager.GET_META_DATA).metaData;
            if (data != null) return data;
        } catch (PackageManager.NameNotFoundException e) { throw new IllegalStateException(e); }
        throw new IllegalStateException("Missing plugin descriptor");
    }
    private static String required(Bundle bundle,String key) {
        String value = bundle.getString(META + key);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing plugin metadata " + key);
        return value;
    }
}
