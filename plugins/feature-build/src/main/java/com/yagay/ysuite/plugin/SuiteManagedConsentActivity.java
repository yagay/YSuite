package com.yagay.ysuite.plugin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.WindowManager;

import com.yagay.common.sdk.plugin.YManagedPageGrant;

/** A local confirmation before Android grants any access; never accepts a URI from its caller. */
public final class SuiteManagedConsentActivity extends Activity {
    private static final String MANAGER = "com.yagay.YSuite.plugins";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        if (!isManagerRequest()) { finish(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        CharSequence label = getApplicationInfo().loadLabel(getPackageManager());
        var dialog = new AlertDialog.Builder(this)
            .setTitle(R.string.ysp_consent_title)
            .setMessage(getString(R.string.ysp_consent_message, label, MANAGER))
            .setNegativeButton(android.R.string.cancel, (d, w) -> finish())
            .setPositiveButton(R.string.ysp_consent_allow, (d, w) -> {
                if (isManagerRequest()) {
                    setResult(RESULT_OK, new Intent().setData(YManagedPageGrant.settingsUri(getPackageName()))
                        .addFlags(YManagedPageGrant.ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION));
                }
                finish();
            }).setOnCancelListener(d -> finish()).show();
        var allow = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        allow.setFilterTouchesWhenObscured(true);
        allow.setOnTouchListener((view, event) ->
            (event.getFlags() & MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0);
    }

    private boolean isManagerRequest() {
        var activity = getCallingActivity();
        return MANAGER.equals(getCallingPackage()) && activity != null
            && MANAGER.equals(activity.getPackageName()) && supportsConsent(this);
    }

    @SuppressWarnings("deprecation")
    static boolean supportsConsent(android.content.Context context) {
        try {
            var info = context.getPackageManager().getApplicationInfo(context.getPackageName(), PackageManager.GET_META_DATA);
            return info.metaData != null && info.metaData.getBoolean("com.yagay.ysuite.plugin.MANAGED_CONSENT");
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
            return false;
        }
    }

    static void revoke(android.content.Context context) {
        // Activity-result grants also require the overload without a target package.
        context.revokeUriPermission(YManagedPageGrant.settingsUri(context.getPackageName()), YManagedPageGrant.ACCESS);
    }
}
