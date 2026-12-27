package com.yagay.YNotify;
import android.app.Application;
import com.yagay.common.sdk.YCommon;
import com.yagay.common.sdk.AndroidCrashCapture;
import com.yagay.common.sdk.YCommonAndroid;
public final class PluginApplication extends Application {
    private static PluginApplication instance;
    public static String text(int id,Object... args){return new com.yagay.common.sdk.locale.YLocaleManager(instance).wrap(instance).getString(id,args);}
    @Override public void onCreate(){
        super.onCreate();instance=this;
        YCommonAndroid.init(this,new YCommon.Options("ynotify").module(new AndroidCrashCapture()));
    }
}
