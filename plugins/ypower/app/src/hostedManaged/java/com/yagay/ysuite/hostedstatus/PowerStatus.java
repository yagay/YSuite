package com.yagay.ysuite.hostedstatus;

import android.content.Context;
import com.yagay.common.sdk.plugin.YManagedPage;
import java.util.List;

public final class PowerStatus extends SavedStatusPage {
    @Override protected String pageTitle(boolean zh) {
        return zh ? "YPower 配置概况" : "YPower profiles overview";
    }

    @Override protected List<YManagedPage.Field> readSaved(Context c, boolean zh) {
        String raw = prefs(c, "ypower_local").getString("enabledPackages", "[]");
        String label = zh ? "已启用的配置数" : "Enabled profiles";
        if (raw == null || raw.length() > 131072)
            return List.of(new YManagedPage.Field("enabled", label, zh ? "不可用" : "Unavailable", List.of()));
        try {
            var items = new org.json.JSONArray(raw);
            var unique = new java.util.HashSet<String>();
            for (int i = 0; i < items.length(); i++) {
                String item = items.optString(i, "");
                if (!item.isEmpty()) unique.add(item);
            }
            return List.of(number("enabled", label, unique.size()));
        } catch (org.json.JSONException e) {
            return List.of(new YManagedPage.Field("enabled", label, zh ? "不可用" : "Unavailable", List.of()));
        }
    }
}
