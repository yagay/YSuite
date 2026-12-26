package com.yagay.yparam.data;

import android.content.SharedPreferences;
import android.content.Context;
import android.content.res.Configuration;
import android.util.DisplayMetrics;
import org.json.JSONObject;
import java.util.Locale;
import java.util.TimeZone;

import com.yagay.yparam.YParamApp;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import io.github.libxposed.service.XposedService;

public final class ConfigRepository {
    private static final String PREFIX = "app.";
    private ConfigRepository() {}

    public static String key(String packageName) { return PREFIX + packageName; }

    public static AppConfig get(String packageName) {
        SharedPreferences p = YParamApp.remotePrefs();
        return p == null ? new AppConfig() : AppConfig.fromJson(p.getString(key(packageName), null));
    }

    public static boolean save(String packageName, AppConfig config) {
        SharedPreferences p = YParamApp.remotePrefs();
        if (p == null) return false;
        SharedPreferences.Editor e = p.edit();
        if (config == null || config.isEmpty()) e.remove(key(packageName));
        else e.putString(key(packageName), config.toJson());
        return e.commit();
    }

    /** Shared baseline capture: host and legacy settings use the same preference and data. */
    public static synchronized boolean ensureBaseline(Context context, String packageName) {
        SharedPreferences p = YParamApp.remotePrefs();
        if (p == null) return false;
        String key = "baseline." + packageName;
        if (p.contains(key)) return true;
        try {
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            Configuration cf = context.getResources().getConfiguration();
            JSONObject j = new JSONObject();
            j.put("capturedAt", System.currentTimeMillis());
            j.put("densityDpi", dm.densityDpi);
            j.put("widthPixels", dm.widthPixels);
            j.put("heightPixels", dm.heightPixels);
            j.put("fontScale", cf.fontScale);
            j.put("smallestWidthDp", cf.smallestScreenWidthDp);
            j.put("screenWidthDp", cf.screenWidthDp);
            j.put("screenHeightDp", cf.screenHeightDp);
            j.put("locale", Locale.getDefault().toLanguageTag());
            j.put("timezone", TimeZone.getDefault().getID());
            return p.edit().putString(key, j.toString()).commit();
        } catch (Exception failure) { return false; }
    }

    public static String baseline(String packageName) {
        SharedPreferences p = YParamApp.remotePrefs();
        return p == null ? "" : p.getString("baseline." + packageName, "");
    }

    public static boolean reset(String packageName) {
        SharedPreferences p = YParamApp.remotePrefs();
        return p != null && p.edit().remove(key(packageName)).commit();
    }

    public static boolean isConfigured(String packageName) {
        SharedPreferences p = YParamApp.remotePrefs();
        return p != null && p.contains(key(packageName));
    }

    public static Set<String> configuredPackages() {
        SharedPreferences p = YParamApp.remotePrefs();
        if (p == null) return Collections.emptySet();
        Set<String> out = new HashSet<>();
        for (String k : p.getAll().keySet()) if (k.startsWith(PREFIX)) out.add(k.substring(PREFIX.length()));
        return out;
    }

    public static boolean isInScope(String packageName) {
        XposedService s = YParamApp.getService();
        if (s == null) return false;
        try { return s.getScope().contains(packageName); }
        catch (Throwable ignored) { return false; }
    }

    public static void requestScope(String packageName, XposedService.OnScopeEventListener listener) {
        XposedService s = YParamApp.getService();
        if (s != null) s.requestScope(Collections.singletonList(packageName), listener);
    }
}
