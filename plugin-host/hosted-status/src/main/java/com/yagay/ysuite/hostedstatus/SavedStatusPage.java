package com.yagay.ysuite.hostedstatus;

import android.content.Context;
import android.content.SharedPreferences;
import com.yagay.common.sdk.plugin.YManagedPage;
import com.yagay.common.sdk.plugin.YManagedPageProvider;
import java.util.ArrayList;
import java.util.List;

public abstract class SavedStatusPage extends YManagedPageProvider {
    @Override protected final boolean acceptsManager(String pkg) {
        return "com.yagay.YSuite.capabilitypilot".equals(pkg);
    }

    @Override protected final YManagedPage readPage(String id) {
        var c = getContext();
        if (c == null || !"settings".equals(id)) return null;
        boolean zh = "zh".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage());
        var rows = new ArrayList<YManagedPage.Field>();
        rows.add(new YManagedPage.Field("trial", zh ? "独立测试数据" : "Isolated trial data",
            zh ? "未读取原插件数据，也不代表功能正在运行。" : "Does not read the installed plugin’s data or indicate active runtime.", List.of()));
        rows.addAll(readSaved(c, zh));
        return new YManagedPage(id, pageTitle(zh), rows);
    }

    protected abstract String pageTitle(boolean zh);
    protected abstract List<YManagedPage.Field> readSaved(Context context, boolean zh);

    protected static SharedPreferences prefs(Context c, String name) {
        return c.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    protected static YManagedPage.Field number(String key, String label, int value) {
        return new YManagedPage.Field(key, label, Integer.toString(value), List.of());
    }

    protected static YManagedPage.Field flag(String key, String label, boolean value, boolean zh) {
        return new YManagedPage.Field(key, label, zh ? (value ? "开启" : "关闭") : (value ? "On" : "Off"), List.of());
    }
}
