package com.yagay.ysuite.hostednfc;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.nfc.NfcAdapter;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

public final class NfcStatusActivity extends Activity {
    private TextView status;
    private Button settings;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        body.setOnApplyWindowInsetsListener((view, insets) -> {
            var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(pad + safe.left, pad + safe.top, pad + safe.right, pad + safe.bottom);
            return insets;
        });
        status = new TextView(this);
        status.setTextSize(20);
        body.addView(status);
        settings = new Button(this);
        settings.setText(t("打开系统 NFC 设置", "Open Android NFC settings"));
        settings.setFilterTouchesWhenObscured(true);
        settings.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)); }
            catch (ActivityNotFoundException | SecurityException unavailable) {
                status.setText(t("无法打开 NFC 设置，请在系统设置中查找。", "NFC settings are unavailable here. Check Android Settings."));
            }
        });
        body.addView(settings);
        var back = new Button(this);
        back.setText(t("返回 YSuite", "Back to YSuite"));
        back.setOnClickListener(v -> finish());
        body.addView(back);
        setContentView(body);
    }

    @Override protected void onResume() {
        super.onResume();
        try {
            NfcAdapter adapter = NfcAdapter.getDefaultAdapter(this);
            settings.setVisibility(adapter == null ? View.GONE : View.VISIBLE);
            status.setText(adapter == null ? t("此设备不支持 NFC", "This device does not support NFC")
                    : adapter.isEnabled() ? t("NFC 已开启", "NFC is on") : t("NFC 已关闭", "NFC is off"));
        } catch (RuntimeException unavailable) {
            settings.setVisibility(View.GONE);
            status.setText(t("暂时无法读取 NFC 状态", "NFC status unavailable"));
        }
    }

    private String t(String zh, String en) {
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        return "zh".equals(locale.getLanguage()) ? zh : en;
    }
}
