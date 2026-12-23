package com.yagay.ysuite.plugin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import com.yagay.common.sdk.YCommonAndroid;
import com.yagay.common.sdk.diagnostic.YAndroidDiagnostics;
import com.yagay.common.sdk.diagnostic.YDiagnosticContributors;
import com.yagay.suite.api.FeatureHookEvidence;
import com.yagay.common.sdk.plugin.YPluginRuntime;
import com.yagay.common.sdk.plugin.YPluginSettingsActivity;
import com.yagay.common.sdk.window.YSafeActivity;
import com.yagay.yui.YUiCommonBridge;

/** One local entry for all migrated plugins; language and diagnostic storage belong to YCommon. */
public final class CommonDiagnosticsActivity extends YSafeActivity {
    private static final int CREATE_ZIP = 411;
    private static final AtomicBoolean WRITING = new AtomicBoolean();
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(
            r -> new Thread(r,"ysuite-common-export"));

    public static void open(Context context,int destination) {
        if (destination == YUiCommonBridge.LANGUAGE) {
            launch(context,new Intent(context,YPluginSettingsActivity.class));
        } else if (destination == YUiCommonBridge.DIAGNOSTICS) {
            launch(context,new Intent(context,CommonDiagnosticsActivity.class).putExtra("export",true));
        } else {
            var activity = YUiCommonBridge.activity(context);
            if (activity == null || activity.isFinishing()) return;
            ComponentName launcher = new ComponentName(activity.getPackageName(),
                    activity.getPackageName() + ".PluginLauncher");
            Boolean shown = isLauncherShown(activity,launcher);
            String language = activity.getString(R.string.ysp_common_language);
            String export = activity.getString(R.string.ysp_common_export);
            String[] options = shown == null ? new String[]{language,export}
                    : new String[]{language,export,activity.getString(shown
                        ? R.string.ysp_common_hide_icon : R.string.ysp_common_show_icon)};
            new AlertDialog.Builder(activity).setTitle("YCommon")
                    .setItems(options,(dlg,n) -> {
                        if (n == 0) open(activity,YUiCommonBridge.LANGUAGE);
                        else if (n == 1) open(activity,YUiCommonBridge.DIAGNOSTICS);
                        else if (shown != null) setLauncherShown(activity,launcher,!shown);
                    }).setNegativeButton(android.R.string.cancel,null).show();
        }
    }
    // Only this app's desktop alias is toggled. The generated YCommon entry and its target are untouched.
    private static Boolean isLauncherShown(Context context,ComponentName launcher) {
        var pm = context.getPackageManager();
        try {
            var info = pm.getActivityInfo(launcher,PackageManager.MATCH_DISABLED_COMPONENTS);
            if (info.targetActivity == null) return null;
            return switch (pm.getComponentEnabledSetting(launcher)) {
                case PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true;
                case PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> info.enabled;
                default -> false;
            };
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return null;
        }
    }
    private static void setLauncherShown(Context context,ComponentName launcher,boolean shown) {
        try {
            context.getPackageManager().setComponentEnabledSetting(launcher,shown
                    ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP);
        } catch (RuntimeException unavailable) {
            Toast.makeText(context,R.string.ysp_common_icon_failed,Toast.LENGTH_LONG).show();
        }
    }
    private static void launch(Context context,Intent intent) {
        if (YUiCommonBridge.activity(context) == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(YPluginRuntime.wrap(base)); }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return;
        if (!getIntent().getBooleanExtra("export",false)) { finish(); return; }
        boolean busy = WRITING.get();
        if (busy) {
            Toast.makeText(this,R.string.ysp_common_busy,Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        Intent document = YAndroidDiagnostics.createExportIntent().putExtra(Intent.EXTRA_TITLE,
                getPackageName() + "-diagnostic.zip");
        try { startActivityForResult(document,CREATE_ZIP); }
        catch (android.content.ActivityNotFoundException missing) {
            Toast.makeText(this,R.string.ysp_common_failed,Toast.LENGTH_LONG).show();
            finish();
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request != CREATE_ZIP) return;
        Uri uri = data == null ? null : data.getData();
        if (result == Activity.RESULT_OK && uri != null && WRITING.compareAndSet(false,true)) {
            var app = getApplicationContext();
            var main = new android.os.Handler(getMainLooper());
            WORKER.execute(() -> {
                int label = R.string.ysp_common_saved;
                try (var reporters = new YDiagnosticContributors()) {
                    reporters.register("existing_hook_evidence", () -> {
                        var info = app.getPackageManager().getApplicationInfo(app.getPackageName(),android.content.pm.PackageManager.GET_META_DATA);
                        String id = info.metaData.getString("com.yagay.ysuite.plugin.ID","");
                        var evidence = FeatureHookEvidence.read(id);
                        if (evidence == null) return java.util.Map.of("observed",false);
                        return java.util.Map.of("observed",true,
                                "installed", evidence.getState() == FeatureHookEvidence.State.INSTALLED,
                                "stale", evidence.getState() == FeatureHookEvidence.State.STALE,
                                "hook_build",evidence.getBuild());
                    });
                    YAndroidDiagnostics.writeExport(app,uri,YCommonAndroid.get(),null,reporters);
                }
                catch (Exception | LinkageError failure) { label = R.string.ysp_common_failed; }
                finally { WRITING.set(false); }
                int message = label;
                main.post(() -> Toast.makeText(app,message,Toast.LENGTH_LONG).show());
            });
        }
        finish();
    }
}
