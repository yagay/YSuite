package com.yagay.ysuite.reference;
import android.app.Application;
import com.yagay.common.sdk.YCommon;
import com.yagay.common.sdk.AndroidCrashCapture;
import com.yagay.common.sdk.YCommonAndroid;
public final class PluginApplication extends Application {
    @Override public void onCreate(){
        super.onCreate();
        YCommonAndroid.init(this,new YCommon.Options("native-reference").module(new AndroidCrashCapture()));
    }
}
