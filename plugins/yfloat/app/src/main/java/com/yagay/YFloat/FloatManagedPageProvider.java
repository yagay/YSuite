package com.yagay.YFloat;

import android.content.Context;

import com.yagay.common.sdk.plugin.YManagedPage;
import com.yagay.common.sdk.plugin.YManagedPageProvider;

import java.util.List;

public class FloatManagedPageProvider extends YManagedPageProvider {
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
            row("vibration", zh ? "振动反馈" : "Vibration feedback", prefs.getBoolean(FloatSettings.K_VIBRATE, true), choices),
            number("icon_alpha", zh ? "图标不透明度" : "Icon opacity", "%",
                FloatSettings.readManagedIconNumber(c, FloatSettings.K_ALPHA), 1, 20, 35, 50, 62, 75, 90, 100),
            number("icon_size", zh ? "悬浮图标大小" : "Floating icon size", " dp",
                FloatSettings.readManagedIconNumber(c, FloatSettings.K_SIZE), 16, 24, 32, 40, 48, 64, 80, 96, 128, 160, 192)));
    }

    @Override protected boolean writeChoice(String page, String field, String expected, String value) {
        var c = getContext();
        if (c == null || !"settings".equals(page) || field == null) return false;
        String appearance = switch (field) {
            case "icon_alpha" -> FloatSettings.K_ALPHA;
            case "icon_size" -> FloatSettings.K_SIZE;
            default -> null;
        };
        if (appearance != null) {
            Integer previous = parseNumber(expected), next = parseNumber(value);
            return previous != null && next != null
                && FloatSettings.compareAndSetManagedIconNumber(c, appearance, previous, next);
        }
        if (!valid(expected) || !valid(value)) return false;
        String key = switch (field) {
            case "edge_snap" -> FloatSettings.K_SNAP;
            case "vibration" -> FloatSettings.K_VIBRATE;
            default -> null;
        };
        return key != null && FloatSettings.compareAndSetDisplayPreference(c, key,
            "on".equals(expected), "on".equals(value));
    }

    private static Integer parseNumber(String id) {
        return id != null && id.matches("n(0|[1-9][0-9]{0,2})") ? Integer.valueOf(id.substring(1)) : null;
    }

    private static YManagedPage.Field number(String id, String title, String unit, int current, int... presets) {
        var values = new java.util.TreeSet<Integer>();
        for (int value : presets) values.add(value);
        values.add(current);
        var choices = new java.util.ArrayList<YManagedPage.Choice>();
        for (int value : values) choices.add(new YManagedPage.Choice("n" + value, value + unit));
        return new YManagedPage.Field(id, title, "n" + current, choices);
    }

    private static boolean valid(String value) {
        return "on".equals(value) || "off".equals(value);
    }

    private static YManagedPage.Field row(String id, String title, boolean value, List<YManagedPage.Choice> choices) {
        return new YManagedPage.Field(id, title, value ? "on" : "off", choices);
    }
}
