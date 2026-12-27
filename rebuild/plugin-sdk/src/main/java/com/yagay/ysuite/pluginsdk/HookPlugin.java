package com.yagay.ysuite.pluginsdk;

import android.content.SharedPreferences;
import com.yagay.common.hook.modern.YModernHooks;

/** Target-process contract. The host owns physical hooks; plugin owns its subscriptions. */
public interface HookPlugin {
    record Context(String packageName, ClassLoader targetLoader, SharedPreferences configuration, YModernHooks hooks,
                   java.util.function.BiConsumer<String,Throwable> reporter) {}
    AutoCloseable install(Context context) throws Exception;
}
