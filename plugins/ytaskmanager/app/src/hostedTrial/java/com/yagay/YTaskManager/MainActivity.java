package com.yagay.YTaskManager;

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
        label.setText(zh ? "YTaskManager 试验：返回 YSuite，授权并读取系统内存摘要。本插件不会单独请求 Root 或结束进程。"
                : "YTaskManager trial: go back to YSuite, grant access and read system memory. This extension does not request Root or terminate processes.");
        column.addView(label);
        YWindowInsets.install(getWindow(),column);
        setContentView(column);
    }
}
