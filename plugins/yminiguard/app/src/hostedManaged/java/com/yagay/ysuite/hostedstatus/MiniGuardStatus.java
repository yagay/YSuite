package com.yagay.ysuite.hostedstatus;

import android.content.Context;
import com.yagay.common.sdk.plugin.YManagedPage;
import java.util.List;

public final class MiniGuardStatus extends SavedStatusPage {
    @Override protected String pageTitle(boolean zh) {
        return zh ? "YMiniGuard 已保存设置" : "YMiniGuard saved settings";
    }

    @Override protected List<YManagedPage.Field> readSaved(Context c, boolean zh) {
        var p = prefs(c, "guard_local");
        return List.of(flag("master", zh ? "总开关设置" : "Main switch setting", p.getBoolean("master_enabled", true), zh),
            flag("media", zh ? "媒体桥接设置" : "Media bridge setting", p.getBoolean("media_bridge_enabled", true), zh));
    }
}
