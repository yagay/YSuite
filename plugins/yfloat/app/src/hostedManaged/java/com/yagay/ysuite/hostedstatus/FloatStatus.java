package com.yagay.ysuite.hostedstatus;

import android.content.Context;
import com.yagay.common.sdk.plugin.YManagedPage;
import java.util.List;

public final class FloatStatus extends SavedStatusPage {
    @Override protected String pageTitle(boolean zh) {
        return zh ? "YFloat 外观设置" : "YFloat appearance settings";
    }

    @Override protected List<YManagedPage.Field> readSaved(Context c, boolean zh) {
        var p = prefs(c, "yfloat_float");
        return List.of(flag("snap", zh ? "边缘吸附" : "Snap to edge", p.getBoolean("edge_snap_enabled", true), zh),
            flag("vibration", zh ? "振动反馈" : "Vibration feedback", p.getBoolean("vibration_fb", true), zh));
    }
}
