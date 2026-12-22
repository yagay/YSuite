package @PACKAGE@;
import android.app.Application;
import com.yagay.common.sdk.plugin.YPluginRuntime;
public final class YApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        YPluginRuntime.start(this);
    }
}
