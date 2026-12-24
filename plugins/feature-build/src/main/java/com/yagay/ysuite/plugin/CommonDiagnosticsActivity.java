package com.yagay.ysuite.plugin;

import android.app.Activity;
import android.app.AlertDialog;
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
            String settings = activity.getString(R.string.ysp_common_settings);
            String export = activity.getString(R.string.ysp_common_export);
            boolean consent = SuiteManagedConsentActivity.supportsConsent(activity);
            String[] choices = consent
                    ? new String[]{settings,export,activity.getString(R.string.ysp_consent_revoke)}
                    : new String[]{settings,export};
            new AlertDialog.Builder(activity).setTitle("YCommon")
                    .setItems(choices,(dlg,n) -> {
                        if (n != 2) {
                            open(activity,n == 0 ? YUiCommonBridge.LANGUAGE : YUiCommonBridge.DIAGNOSTICS);
                        } else {
                            new AlertDialog.Builder(activity).setMessage(R.string.ysp_consent_revoke_confirm)
                                    .setNegativeButton(android.R.string.cancel,null)
                                    .setPositiveButton(R.string.ysp_consent_revoke,(confirm,which) -> {
                                        SuiteManagedConsentActivity.revoke(activity);
                                        Toast.makeText(activity,R.string.ysp_consent_revoked,Toast.LENGTH_SHORT).show();
                                    }).show();
                        }
                    }).setNegativeButton(android.R.string.cancel,null).show();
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
