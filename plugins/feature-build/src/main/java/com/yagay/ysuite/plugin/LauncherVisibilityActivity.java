package com.yagay.ysuite.plugin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;
import android.view.MotionEvent;
import com.yagay.common.sdk.plugin.YPluginRuntime;
import com.yagay.common.sdk.window.YSafeActivity;
import com.yagay.ysuite.launcher.LauncherIcon;

/** A user-facing, explicit, result-bound request to toggle only this plugin's desktop alias. */
public final class LauncherVisibilityActivity extends YSafeActivity {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(YPluginRuntime.wrap(base)); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var request = getIntent();
        // getCallingPackage is supplied by Android, not by Intent extras.
        String caller = getCallingPackage();
        if (!LauncherIcon.trustedManagerPackage(caller)
                || request == null || !LauncherIcon.ACTION.equals(request.getAction())
                || !request.hasExtra(LauncherIcon.EXTRA_SHOWN)) {
            finish();
            return;
        }
        boolean shown = request.getBooleanExtra(LauncherIcon.EXTRA_SHOWN,false);
        Boolean current = LauncherIcon.current(this,getPackageName());
        if (current == null) { finish(); return; }
        if (current == shown) { setResult(Activity.RESULT_OK); finish(); return; }

        if (getPackageManager().checkSignatures(caller,getPackageName()) == PackageManager.SIGNATURE_MATCH) {
            applyChange(shown);
            return;
        }

        CharSequence label = getApplicationInfo().loadLabel(getPackageManager());
        var confirm = new AlertDialog.Builder(this)
                .setTitle(shown ? R.string.ysp_common_show_icon : R.string.ysp_common_hide_icon)
                .setMessage(getString(shown ? R.string.ysp_common_confirm_show : R.string.ysp_common_confirm_hide,label))
                .setPositiveButton(android.R.string.ok,(dialog,which) -> applyChange(shown))
                .setNegativeButton(android.R.string.cancel,(dialog,which) -> finish())
                .setOnCancelListener(dialog -> finish()).create();
        confirm.show();
        var approve = confirm.getButton(AlertDialog.BUTTON_POSITIVE);
        approve.setFilterTouchesWhenObscured(true);
        approve.setOnTouchListener((view,event) ->
                (event.getFlags() & MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0);
    }

    private void applyChange(boolean shown) {
        if (LauncherIcon.setLocal(this,shown)) setResult(Activity.RESULT_OK);
        else Toast.makeText(this,R.string.ysp_common_icon_failed,Toast.LENGTH_LONG).show();
        finish();
    }
}
