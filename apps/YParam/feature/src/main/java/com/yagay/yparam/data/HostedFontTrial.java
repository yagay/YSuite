package com.yagay.yparam.data;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

/** Only the candidate build may reach this typed, non-Root route. */
public final class HostedFontTrial {
    public static final String PACKAGE="com.yagay.yparam.hostedtest";
    private static final Uri BROKER=Uri.parse("content://com.yagay.YSuite.capabilitypilot.extension.pilot");
    private HostedFontTrial(){}

    public static boolean enabled(Context c) { return PACKAGE.equals(c.getPackageName()); }

    public static boolean save(Context c,int percent) {
        if(!enabled(c)||(percent!=0&&(percent<85||percent>160)))return false;
        Bundle args=new Bundle();
        args.putInt("percent",percent);
        try {
            Bundle result=c.getContentResolver().call(BROKER,"font.scale.write",null,args);
            return result!=null&&result.getBoolean("accepted",false);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
