package com.yagay.yparam.hook;
import com.yagay.ysuite.pluginsdk.HookPlugin;
public final class ParamHook implements HookPlugin {
    @Override public AutoCloseable install(HookPlugin.Context context) {
        EnvironmentHooks hooks=new EnvironmentHooks(context,context.packageName());
        try { hooks.install(); return hooks; }
        catch(RuntimeException|LinkageError error){hooks.close();throw error;}
    }
}
