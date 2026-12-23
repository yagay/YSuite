package com.yagay.ysuite.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/** Shared, fixed-purpose launcher contract; no commands, grants, or cross-package writes. */
public final class LauncherIcon {
    public static final String ACTION = "com.yagay.ysuite.action.SET_PLUGIN_LAUNCHER_ICON";
    public static final String EXTRA_SHOWN = "shown";
    public static final String CONTROL = "com.yagay.ysuite.plugin.LauncherVisibilityActivity";
    private LauncherIcon() {}

    private static ComponentName alias(String pkg) {
        return new ComponentName(pkg,pkg + ".PluginLauncher");
    }

    public static Boolean current(Context context,String pkg) {
        var pm = context.getPackageManager();
        ComponentName component = alias(pkg);
        try {
            var info = pm.getActivityInfo(component,PackageManager.MATCH_DISABLED_COMPONENTS);
            if (info.targetActivity == null || !pkg.equals(info.packageName)) return null;
            return switch (pm.getComponentEnabledSetting(component)) {
                case PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true;
                case PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> info.enabled;
                default -> false;
            };
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return null;
        }
    }

    public static Boolean manageable(Context manager,String plugin) {
        if (manager.getPackageName().equals(plugin)) return null;
        try {
            var info = manager.getPackageManager().getActivityInfo(new ComponentName(plugin,CONTROL),0);
            if (!info.exported || !info.enabled || !plugin.equals(info.packageName) || !CONTROL.equals(info.name)) return null;
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return null;
        }
        return current(manager,plugin);
    }

    public static Intent request(String plugin,boolean shown) {
        return new Intent(ACTION).setComponent(new ComponentName(plugin,CONTROL)).putExtra(EXTRA_SHOWN,shown);
    }

    public static boolean trustedManagerPackage(String pkg) {
        return "com.yagay.YSuite".equals(pkg) || "com.yagay.YSuite.plugins".equals(pkg);
    }

    /** Android enforces package ownership. This method never takes a writable package argument. */
    public static boolean setLocal(Context context,boolean shown) {
        String pkg = context.getPackageName();
        if (current(context,pkg) == null) return false;
        try {
            context.getPackageManager().setComponentEnabledSetting(alias(pkg),shown
                    ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP);
            return Boolean.valueOf(shown).equals(current(context,pkg));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
