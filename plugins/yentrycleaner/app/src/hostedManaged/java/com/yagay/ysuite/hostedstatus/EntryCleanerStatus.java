package com.yagay.ysuite.hostedstatus;

import android.content.Context;
import com.yagay.common.sdk.plugin.YManagedPage;
import java.util.List;
import java.util.Set;

public final class EntryCleanerStatus extends SavedStatusPage {
    @Override protected String pageTitle(boolean zh) {
        return zh ? "YEntryCleaner 规则概况" : "YEntryCleaner saved rules";
    }

    @Override protected List<YManagedPage.Field> readSaved(Context c, boolean zh) {
        var p = prefs(c, "rules_local");
        return List.of(number("rules", zh ? "已保存规则" : "Saved rules", p.getStringSet("components", Set.of()).size()),
            flag("diagnostics", zh ? "诊断设置" : "Diagnostics setting", p.getBoolean("diagnostic_mode", false), zh));
    }
}
