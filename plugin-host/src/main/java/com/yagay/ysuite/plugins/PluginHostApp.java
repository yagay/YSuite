package com.yagay.ysuite.plugins;

import android.app.Application;
import com.yagay.common.sdk.AndroidCrashCapture;
import com.yagay.common.sdk.YCommon;
import com.yagay.common.sdk.YCommonAndroid;

public final class PluginHostApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        YCommonAndroid.init(this, new YCommon.Options("ysuite-plugin-host").module(new AndroidCrashCapture()));
    }
}
