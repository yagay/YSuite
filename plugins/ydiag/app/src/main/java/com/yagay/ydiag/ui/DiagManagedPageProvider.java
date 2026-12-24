package com.yagay.ydiag.ui;

import com.yagay.common.sdk.plugin.YManagedPage;
import com.yagay.common.sdk.plugin.YManagedPageProvider;
import com.yagay.ydiag.data.Preferences;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Settings only. Does not start capture, access history, or read or export log contents. */
public class DiagManagedPageProvider extends YManagedPageProvider {
    @Override protected boolean acceptsManager(String caller) {
        return "com.yagay.YSuite.plugins".equals(caller);
    }

    @Override protected YManagedPage readPage(String page) {
        var context = getContext();
        if (context == null || !"settings".equals(page)) return null;
        boolean zh = "zh".equals(context.getResources().getConfiguration().getLocales().get(0).getLanguage());
        int current = new Preferences(context).getMaxSessionMb();
        if (current < 32 || current > 1024) return null;
        var values = new TreeSet<>(List.of(Math.max(32, current - 32), current, Math.min(1024, current + 32)));
        var choices = new ArrayList<YManagedPage.Choice>();
        for (int value : values) choices.add(new YManagedPage.Choice("mb." + value, value + " MB"));
        return new YManagedPage(page, zh ? "YDiag · 存储设置" : "YDiag · Storage settings",
            List.of(new YManagedPage.Field("max_session", zh ? "新会话大小上限" : "New session size limit",
                "mb." + current, choices)));
    }

    @Override protected boolean writeChoice(String page, String field, String expected, String desired) {
        var context = getContext();
        if (context == null || !"settings".equals(page) || !"max_session".equals(field) ||
            !valid(expected) || !valid(desired)) return false;
        return new Preferences(context).compareAndSetMaxSessionMb(
            Integer.parseInt(expected.substring(3)), Integer.parseInt(desired.substring(3)));
    }

    private static boolean valid(String value) {
        return value != null && value.matches("mb[.][1-9][0-9]{0,3}");
    }
}
