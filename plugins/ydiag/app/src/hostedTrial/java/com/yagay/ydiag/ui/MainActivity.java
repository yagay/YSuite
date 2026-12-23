package com.yagay.ydiag.ui;

import android.app.Activity;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.yagay.common.sdk.window.YWindowInsets;

/** No privileged code is bundled into the hosted trial extension. */
public final class MainActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        boolean zh = getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
        var column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int padding = (int)(20 * getResources().getDisplayMetrics().density);
        column.setPadding(padding,padding,padding,padding);
        var label = new TextView(this);
        label.setText(zh ? "YDiag 试验：返回 YSuite，授权并选择读取应用运行状态或观察应用回到前台。本插件不会单独请求 Root、开始持续监控或导出日志。"
                : "YDiag trial: go back to YSuite, grant access and select app process status or resume observation. This extension does not request Root, start monitoring or export logs.");
        column.addView(label);
        YWindowInsets.install(getWindow(),column);
        setContentView(column);
    }
}
