package com.yagay.YNotify;

import android.content.Context;
import com.yagay.YNotify.util.ServiceGrantStatus;

/** The manager owns the pack check; the original standalone modes remain unchanged. */
public final class YNotifyHostControl {
    public interface Owner {
        boolean notificationPackAvailable();
    }

    private YNotifyHostControl() {}

    public static boolean isManager(Context context) {
        return "com.yagay.YSuite.plugins".equals(context.getPackageName())
                || "com.yagay.YSuite.capabilitypilot".equals(context.getPackageName())
                || "com.yagay.YSuite.plugins.embeddingtest".equals(context.getPackageName());
    }

    public static boolean available(Context context) {
        if (!isManager(context)) return true;
        return context.getApplicationContext() instanceof Owner owner
                && owner.notificationPackAvailable();
    }

    public static boolean captureAllowed(Context context) {
        return context != null && available(context)
                && (!isManager(context) || ServiceGrantStatus.notificationListenerEnabled(context));
    }
}
