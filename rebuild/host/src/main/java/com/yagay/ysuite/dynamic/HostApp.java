package com.yagay.ysuite.dynamic;
import android.app.Application;
import com.yagay.common.sdk.YCommon;
import com.yagay.common.sdk.AndroidCrashCapture;
import com.yagay.common.sdk.YCommonAndroid;
public final class HostApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        YCommonAndroid.init(this,new YCommon.Options("ysuite-dynamic").module(new AndroidCrashCapture()));
        HostCaptureOverlay.clearStale(this);
        HostLogCaptureService.prune(this);
        HostAssetBundle.clearStale(this);
        HostCloudOperations.clearStale(this);
        HostNetworkOperations.clearStale(this);
        HostProviderTransfer.clearStale(this);
        HookBroker.start(this);
        HostEventRecoveryJob.schedule(this);
        HostEventBroker.recover(this,null);
    }
}
