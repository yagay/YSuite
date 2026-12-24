package com.yagay.YFloat;

import android.content.Context;

import com.yagay.common.sdk.plugin.YManagedPage;
import com.yagay.common.sdk.plugin.YManagedPageProvider;

import java.util.List;

public final class FloatManagedPageProvider extends YManagedPageProvider {
    @Override protected boolean acceptsManager(String caller) {
        return "com.yagay.YSuite.plugins".equals(caller);
    }

    @Override protected YManagedPage readPage(String id) {
        var c = getContext();
        if (c == null || !"settings".equals(id)) return null;
        boolean zh = "zh".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage());
        var prefs = c.getSharedPreferences(FloatSettings.PREF, Context.MODE_PRIVATE);
        var choices = List.of(new YManagedPage.Choice("off", zh ? "关闭" : "Off"),
            new YManagedPage.Choice("on", zh ? "开启" : "On"));
        return new YManagedPage(id, zh ? "YFloat · 悬浮图标与反馈" : "YFloat · Floating icon and feedback", List.of(
            row("edge_snap", zh ? "悬浮图标自动贴边" : "Snap floating icon to edge", prefs.getBoolean(FloatSettings.K_SNAP, true), choices),
            row("vibration", zh ? "振动反馈" : "Vibration feedback", prefs.getBoolean(FloatSettings.K_VIBRATE, true), choices)));
    }

    @Override protected boolean writeChoice(String page, String field, String expected, String value) {
        var c = getContext();
        if (c == null || !"settings".equals(page) || !valid(expected) || !valid(value)) return false;
        String key = switch (field) {
            case "edge_snap" -> FloatSettings.K_SNAP;
            case "vibration" -> FloatSettings.K_VIBRATE;
            default -> null;
        };
        return key != null && FloatSettings.compareAndSetDisplayPreference(c, key,
            "on".equals(expected), "on".equals(value));
    }

    private static boolean valid(String value) {
        return "on".equals(value) || "off".equals(value);
    }

    private static YManagedPage.Field row(String id, String title, boolean value, List<YManagedPage.Choice> choices) {
        return new YManagedPage.Field(id, title, value ? "on" : "off", choices);
    }
}
