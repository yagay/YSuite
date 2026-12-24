package com.yagay.ysuite.hostedstatus;

import android.content.Context;
import com.yagay.common.sdk.plugin.YManagedPage;
import java.util.List;
import java.util.Set;

public final class NotifyStatus extends SavedStatusPage {
    @Override protected String pageTitle(boolean zh) {
        return zh ? "YNotify 隐私设置概况" : "YNotify privacy overview";
    }

    @Override protected List<YManagedPage.Field> readSaved(Context c, boolean zh) {
        var p = prefs(c, "capture_policy");
        return List.of(number("ignored", zh ? "已忽略应用数" : "Ignored apps", p.getStringSet("ignored_packages", Set.of()).size()),
            number("redacted", zh ? "隐去内容的应用数" : "Apps with redaction", p.getStringSet("redacted_packages", Set.of()).size()));
    }
}
