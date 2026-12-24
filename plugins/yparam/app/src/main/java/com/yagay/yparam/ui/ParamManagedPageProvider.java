package com.yagay.yparam.ui;

import com.yagay.common.sdk.plugin.YManagedPage;
import com.yagay.common.sdk.plugin.YManagedPageProvider;

import java.util.List;

public final class ParamManagedPageProvider extends YManagedPageProvider {
    @Override protected boolean acceptsManager(String caller) {
        return "com.yagay.YSuite.plugins".equals(caller);
    }

    @Override protected YManagedPage readPage(String id) {
        var c = getContext();
        if (c == null || !"settings".equals(id)) return null;
        boolean zh = "zh".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage());
        var preferences = new ParamDisplayPreferences(c);
        var choices = List.of(new YManagedPage.Choice("off", zh ? "关闭" : "Off"),
            new YManagedPage.Choice("on", zh ? "开启" : "On"));
        return new YManagedPage(id, zh ? "YParam · 列表显示" : "YParam · List display", List.of(
            row(preferences, ParamDisplayPreferences.SYSTEM, zh ? "显示系统应用" : "Show system apps", choices),
            row(preferences, ParamDisplayPreferences.CONFIGURED, zh ? "只显示已配置应用" : "Show configured apps only", choices)));
    }

    @Override protected boolean writeChoice(String page, String field, String expected, String value) {
        var c = getContext();
        return c != null && "settings".equals(page) && valid(expected) && valid(value)
            && new ParamDisplayPreferences(c).compareAndSet(field, "on".equals(expected), "on".equals(value));
    }

    private static boolean valid(String value) {
        return "on".equals(value) || "off".equals(value);
    }

    private static YManagedPage.Field row(ParamDisplayPreferences preferences, String id, String title,
                                          List<YManagedPage.Choice> choices) {
        return new YManagedPage.Field(id, title, preferences.read(id) ? "on" : "off", choices);
    }
}
