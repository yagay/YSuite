package com.yagay.yparam.hook;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Point;
import android.graphics.Rect;
import android.location.Location;
import android.os.Bundle;
import android.os.LocaleList;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.webkit.WebSettings;

import com.yagay.yparam.data.AppConfig;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.TimeZone;

import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.hook.SharedHookDispatch;

/** Installs broad framework-level hooks once per scoped target process. Values are read live. */
final class EnvironmentHooks implements AutoCloseable {
    private static final String TAG = "YParam";
    private final HookPlugin.Context module;
    private final java.util.List<SharedHookDispatch.Handle> handles=new java.util.ArrayList<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener listener;
    private final String packageName;
    private final SharedPreferences prefs;
    private volatile AppConfig config;
    private volatile long lastPoll;
    private volatile boolean closed;

    EnvironmentHooks(HookPlugin.Context module, String packageName) {
        this.module = module;
        this.packageName = packageName;
        this.prefs = module.configuration();
        reload();
        listener=(p, key) -> {
            if (("app." + packageName).equals(key)) reload();
        };
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }

    private void reload() {
        if(closed)return;
        config = AppConfig.fromJson(prefs.getString("app." + packageName, null));
        lastPoll=android.os.SystemClock.elapsedRealtime();
    }

    private AppConfig current(){
        long now=android.os.SystemClock.elapsedRealtime();
        if(!closed&&now-lastPoll>=1000) synchronized(this){if(now-lastPoll>=1000){try{reload();}catch(RuntimeException e){lastPoll=now;}}}
        return config;
    }
    void install() {
        installDisplayHooks();
        installConfigurationHooks();
        installLocaleHooks();
        installTimeZoneHooks();
        installLocationHooks();
        installActivityHooks();
        installWindowHooks();
        installUserAgentHook();
    }

    private void safeHook(String name, Method method, io.github.libxposed.api.XposedInterface.Hooker hooker) {
        try { handles.add(module.hooks().subscribe(method,0,hooker,()->module.reporter().accept("Hook isolated: "+name,null))); }
        catch (Throwable t) { module.reporter().accept("Skip hook " + name, t); }
    }

    private void installDisplayHooks() {
        try {
            safeHook("Resources.getDisplayMetrics", Resources.class.getDeclaredMethod("getDisplayMetrics"), chain -> {
                DisplayMetrics dm = (DisplayMetrics) chain.proceed();
                if(dm==null||current().overrideCount()==0)return dm;
                DisplayMetrics copy=new DisplayMetrics();copy.setTo(dm);applyDisplayMetrics(copy);return copy;
            });
            safeHook("Display.getMetrics", Display.class.getDeclaredMethod("getMetrics", DisplayMetrics.class), chain -> {
                Object r = chain.proceed();
                applyDisplayMetrics((DisplayMetrics) chain.getArg(0));
                return r;
            });
            safeHook("Display.getRealMetrics", Display.class.getDeclaredMethod("getRealMetrics", DisplayMetrics.class), chain -> {
                Object r = chain.proceed();
                applyDisplayMetrics((DisplayMetrics) chain.getArg(0));
                return r;
            });
            safeHook("Display.getSize", Display.class.getDeclaredMethod("getSize", Point.class), chain -> {
                Object r = chain.proceed();
                Point p = (Point) chain.getArg(0);
                AppConfig c = current();
                if (c.widthPixels != null) p.x = c.widthPixels;
                if (c.heightPixels != null) p.y = c.heightPixels;
                return r;
            });
            safeHook("Display.getRealSize", Display.class.getDeclaredMethod("getRealSize", Point.class), chain -> {
                Object r = chain.proceed();
                Point p = (Point) chain.getArg(0);
                AppConfig c = current();
                if (c.widthPixels != null) p.x = c.widthPixels;
                if (c.heightPixels != null) p.y = c.heightPixels;
                return r;
            });
            safeHook("Display.getWidth", Display.class.getDeclaredMethod("getWidth"), chain -> {
                Object r = chain.proceed();
                AppConfig c=current();return c.widthPixels != null ? c.widthPixels : r;
            });
            safeHook("Display.getHeight", Display.class.getDeclaredMethod("getHeight"), chain -> {
                Object r = chain.proceed();
                AppConfig c=current();return c.heightPixels != null ? c.heightPixels : r;
            });
            safeHook("Display.getRefreshRate", Display.class.getDeclaredMethod("getRefreshRate"), chain -> {
                Object r = chain.proceed();
                AppConfig c=current();return c.refreshRate != null ? c.refreshRate : r;
            });
        } catch (Throwable t) { module.reporter().accept("Display hooks partial", t); }
        try {
            safeHook("WindowMetrics.getBounds", WindowMetrics.class.getDeclaredMethod("getBounds"), chain -> {
                Rect real = (Rect) chain.proceed();
                AppConfig c = current();
                if (c.widthPixels == null && c.heightPixels == null) return real;
                int w = c.widthPixels != null ? c.widthPixels : real.width();
                int h = c.heightPixels != null ? c.heightPixels : real.height();
                return new Rect(real.left, real.top, real.left + w, real.top + h);
            });
        } catch (Throwable t) { module.reporter().accept("WindowMetrics hook unavailable", t); }
    }

    private void installConfigurationHooks() {
        try {
            safeHook("Resources.getConfiguration", Resources.class.getDeclaredMethod("getConfiguration"), chain -> {
                Configuration cfg = (Configuration) chain.proceed();
                if(cfg==null||current().overrideCount()==0)return cfg;
                Configuration copy=new Configuration(cfg);applyConfiguration(copy);return copy;
            });
        } catch (Throwable t) { module.reporter().accept("Configuration hook unavailable", t); }
    }

    private void installLocaleHooks() {
        try {
            safeHook("Locale.getDefault", Locale.class.getDeclaredMethod("getDefault"), chain -> {
                Locale l = configuredLocale();
                return l != null ? l : chain.proceed();
            });
            safeHook("Locale.getDefault(Category)", Locale.class.getDeclaredMethod("getDefault", Locale.Category.class), chain -> {
                Locale l = configuredLocale();
                return l != null ? l : chain.proceed();
            });
            safeHook("LocaleList.getDefault", LocaleList.class.getDeclaredMethod("getDefault"), chain -> {
                Locale l = configuredLocale();
                return l != null ? new LocaleList(l) : chain.proceed();
            });
        } catch (Throwable t) { module.reporter().accept("Locale hooks partial", t); }
    }

    private void installTimeZoneHooks() {
        try {
            safeHook("TimeZone.getDefault", TimeZone.class.getDeclaredMethod("getDefault"), chain -> {
                String id = current().timeZoneId;
                return id != null && !id.isBlank() ? TimeZone.getTimeZone(id) : chain.proceed();
            });
        } catch (Throwable t) { module.reporter().accept("TimeZone hook unavailable", t); }
    }

    private void installLocationHooks() {
        hookLocationGetter("getLatitude", Double.class, "lat");
        hookLocationGetter("getLongitude", Double.class, "lon");
        hookLocationGetter("getAltitude", Double.class, "alt");
        hookLocationGetter("getAccuracy", Float.class, "accuracy");
        hookLocationGetter("getSpeed", Float.class, "speed");
        hookLocationGetter("getBearing", Float.class, "bearing");
        hookLocationHas("hasAltitude", "alt");
        hookLocationHas("hasAccuracy", "accuracy");
        hookLocationHas("hasSpeed", "speed");
        hookLocationHas("hasBearing", "bearing");
    }

    private void hookLocationGetter(String methodName, Class<?> boxed, String field) {
        try {
            safeHook("Location." + methodName, Location.class.getDeclaredMethod(methodName), chain -> {
                AppConfig c = current();
                if (!locationActive(c)) return chain.proceed();
                double[] ll = simulatedLatLon(c);
                return switch (field) {
                    case "lat" -> ll[0];
                    case "lon" -> ll[1];
                    case "alt" -> c.altitude != null ? c.altitude : chain.proceed();
                    case "accuracy" -> c.accuracy != null ? c.accuracy : chain.proceed();
                    case "speed" -> c.speed != null ? c.speed : chain.proceed();
                    case "bearing" -> c.bearing != null ? c.bearing : chain.proceed();
                    default -> chain.proceed();
                };
            });
        } catch (Throwable t) { module.reporter().accept("Location hook " + methodName + " unavailable", t); }
    }

    private void hookLocationHas(String methodName, String field) {
        try {
            safeHook("Location." + methodName, Location.class.getDeclaredMethod(methodName), chain -> {
                AppConfig c = current();
                if (!locationActive(c)) return chain.proceed();
                return switch (field) {
                    case "alt" -> c.altitude != null || (Boolean) chain.proceed();
                    case "accuracy" -> c.accuracy != null || (Boolean) chain.proceed();
                    case "speed" -> c.speed != null || (Boolean) chain.proceed();
                    case "bearing" -> c.bearing != null || (Boolean) chain.proceed();
                    default -> chain.proceed();
                };
            });
        } catch (Throwable t) { module.reporter().accept("Location has-hook unavailable", t); }
    }

    private void installActivityHooks() {
        try {
            safeHook("Activity.onCreate", Activity.class.getDeclaredMethod("onCreate", Bundle.class), chain -> {
                Object r = chain.proceed();
                applyActivity((Activity) chain.getThisObject());
                return r;
            });
            safeHook("Activity.setRequestedOrientation", Activity.class.getDeclaredMethod("setRequestedOrientation", int.class), chain -> {
                Integer forced = orientationConstant(current().orientation);
                if (forced == null) return chain.proceed();
                return chain.proceed(new Object[]{forced});
            });
        } catch (Throwable t) { module.reporter().accept("Activity hooks partial", t); }
    }

    private void installWindowHooks() {
        try {
            safeHook("Window.addFlags", Window.class.getDeclaredMethod("addFlags", int.class), chain -> {
                int flags = (Integer) chain.getArg(0);
                flags = sanitizeFlags(flags, true);
                return chain.proceed(new Object[]{flags});
            });
            safeHook("Window.setFlags", Window.class.getDeclaredMethod("setFlags", int.class, int.class), chain -> {
                int flags = (Integer) chain.getArg(0);
                int mask = (Integer) chain.getArg(1);
                AppConfig c = current();
                if (Boolean.TRUE.equals(c.allowScreenshots)) flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
                else if (Boolean.FALSE.equals(c.allowScreenshots) && (mask & WindowManager.LayoutParams.FLAG_SECURE) != 0) flags |= WindowManager.LayoutParams.FLAG_SECURE;
                if (Boolean.TRUE.equals(c.keepScreenOn)) flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
                else if (Boolean.FALSE.equals(c.keepScreenOn)) flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
                return chain.proceed(new Object[]{flags, mask});
            });
        } catch (Throwable t) { module.reporter().accept("Window hooks partial", t); }
    }

    private void installUserAgentHook() {
        try {
            safeHook("WebSettings.getDefaultUserAgent", WebSettings.class.getDeclaredMethod("getDefaultUserAgent", android.content.Context.class), chain -> {
                String ua = current().userAgent;
                return ua != null && !ua.isBlank() ? ua : chain.proceed();
            });
        } catch (Throwable t) { module.reporter().accept("UA hook unavailable", t); }
    }

    private void applyDisplayMetrics(DisplayMetrics dm) {
        if (dm == null) return;
        AppConfig c = current();
        float oldDensity = dm.density == 0f ? 1f : dm.density;
        float oldFontRatio = dm.scaledDensity / oldDensity;
        if (c.densityDpi != null && c.densityDpi > 0) {
            dm.densityDpi = c.densityDpi;
            dm.density = c.densityDpi / 160f;
            dm.scaledDensity = dm.density * (c.fontScale != null ? c.fontScale : oldFontRatio);
        } else if (c.fontScale != null) {
            dm.scaledDensity = dm.density * c.fontScale;
        }
        if (c.widthPixels != null && c.widthPixels > 0) dm.widthPixels = c.widthPixels;
        if (c.heightPixels != null && c.heightPixels > 0) dm.heightPixels = c.heightPixels;
        if (c.xdpi != null && c.xdpi > 0) dm.xdpi = c.xdpi;
        if (c.ydpi != null && c.ydpi > 0) dm.ydpi = c.ydpi;
    }

    private void applyConfiguration(Configuration cfg) {
        if (cfg == null) return;
        AppConfig c = current();
        if (c.densityDpi != null && c.densityDpi > 0) cfg.densityDpi = c.densityDpi;
        if (c.fontScale != null && c.fontScale > 0) cfg.fontScale = c.fontScale;
        if (c.smallestWidthDp != null && c.smallestWidthDp > 0) cfg.smallestScreenWidthDp = c.smallestWidthDp;
        if (c.screenWidthDp != null && c.screenWidthDp > 0) cfg.screenWidthDp = c.screenWidthDp;
        if (c.screenHeightDp != null && c.screenHeightDp > 0) cfg.screenHeightDp = c.screenHeightDp;
        Locale locale = configuredLocale();
        if (locale != null) cfg.setLocales(new LocaleList(locale));
        if ("dark".equals(c.nightMode)) cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
        else if ("light".equals(c.nightMode)) cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_NO;
    }

    private Locale configuredLocale() {
        String tag = current().localeTag;
        if (tag == null || tag.isBlank()) return null;
        Locale l = Locale.forLanguageTag(tag);
        return l.getLanguage().isBlank() ? null : l;
    }

    private void applyActivity(Activity a) {
        if (a == null) return;
        Integer o = orientationConstant(current().orientation);
        if (o != null) a.setRequestedOrientation(o);
        Window w = a.getWindow();
        if (w == null) return;
        if (Boolean.TRUE.equals(current().allowScreenshots)) w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else if (Boolean.FALSE.equals(current().allowScreenshots)) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (Boolean.TRUE.equals(current().keepScreenOn)) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else if (Boolean.FALSE.equals(current().keepScreenOn)) w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private int sanitizeFlags(int flags, boolean adding) {
        AppConfig c = current();
        if (Boolean.TRUE.equals(c.allowScreenshots)) flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
        else if (Boolean.FALSE.equals(c.allowScreenshots) && adding) flags |= WindowManager.LayoutParams.FLAG_SECURE;
        if (Boolean.TRUE.equals(c.keepScreenOn) && adding) flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        else if (Boolean.FALSE.equals(c.keepScreenOn)) flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        return flags;
    }

    private static Integer orientationConstant(String mode) {
        if (mode == null || mode.isBlank() || "default".equals(mode)) return null;
        return switch (mode) {
            case "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
            case "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
            case "sensor" -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR;
            case "locked" -> ActivityInfo.SCREEN_ORIENTATION_LOCKED;
            default -> null;
        };
    }

    private static boolean locationActive(AppConfig c) {
        return c != null && c.latitude != null && c.longitude != null && ("fixed".equals(c.locationMode) || "random".equals(c.locationMode));
    }

    private static double[] simulatedLatLon(AppConfig c) {
        double lat = c.latitude;
        double lon = c.longitude;
        if (!"random".equals(c.locationMode) || c.randomRadiusMeters == null || c.randomRadiusMeters <= 0) return new double[]{lat, lon};
        long interval = c.locationUpdateIntervalMs != null && c.locationUpdateIntervalMs >= 1000 ? c.locationUpdateIntervalMs : 5000L;
        long bucket = System.currentTimeMillis() / interval;
        long seed = bucket * 1103515245L + 12345L;
        double a = ((seed >>> 16) & 0xffff) / 65535.0 * Math.PI * 2.0;
        double r = Math.sqrt(((seed >>> 32) & 0xffff) / 65535.0) * c.randomRadiusMeters;
        double dLat = (r * Math.cos(a)) / 111_320.0;
        double dLon = (r * Math.sin(a)) / (111_320.0 * Math.max(0.1, Math.cos(Math.toRadians(lat))));
        double outLat=Math.max(-90,Math.min(90,lat+dLat));double outLon=((lon+dLon+180)%360+360)%360-180;
        return new double[]{outLat,outLon};
    }
    @Override public void close() {
        closed=true;
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        config=new AppConfig();
        RuntimeException failure=null;
        for(int i=handles.size()-1;i>=0;i--){
            try{handles.get(i).unhook();handles.remove(i);}
            catch(RuntimeException e){failure=e;}
        }
        if(failure!=null)throw failure;
    }
}
