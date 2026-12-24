package com.yagay.ysuite.plugin;

import android.content.Context;
import android.content.SharedPreferences;
import android.nfc.NfcAdapter;

import com.yagay.common.sdk.plugin.YManagedPage;
import com.yagay.common.sdk.plugin.YManagedPageProvider;
import com.yagay.common.sdk.plugin.YPluginProtocol;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.HashSet;
import java.util.List;

/** Reads only allowlisted local settings of the owning plugin in its regular app process. */
public final class SuiteManagedOverviewProvider extends YManagedPageProvider {
    @Override protected boolean acceptsManager(String caller) {
        return "com.yagay.YSuite.plugins".equals(caller);
    }

    @Override protected YManagedPage readPage(String page) {
        Context c = getContext();
        if (c == null || !"settings".equals(page)) return null;
        boolean zh = "zh".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage());
        try {
            return switch (c.getPackageName()) {
                case "com.yagay.ydiag" -> overview(page, "YDiag", zh, List.of(
                    text("max_session", "单会话大小上限", "Session storage limit",
                         prefs(c, "ydiag").getInt("max_session_mb", 128) + " MB", zh)));
                case "com.yagay.YEntryCleaner" -> {
                    var p = prefs(c, "rules_local");
                    yield overview(page, "YEntryCleaner", zh, List.of(
                        count("rule_count", "已保存组件规则", "Saved component rules", size(p, "components"), zh),
                        flag("diagnostics", "诊断模式", "Diagnostic mode", p.getBoolean("diagnostic_mode", false), zh)));
                }
                case "com.yagay.YMiniGuard" -> {
                    var p = prefs(c, "guard_local");
                    yield overview(page, "YMiniGuard", zh, List.of(
                        flag("enabled", "已保存的总开关", "Saved master switch", p.getBoolean("master_enabled", true), zh),
                        flag("media_bridge", "已保存的媒体桥接", "Saved media bridge setting", p.getBoolean("media_bridge_enabled", true), zh)));
                }
                case "com.yagay.YNFC" -> {
                    NfcAdapter nfc = NfcAdapter.getDefaultAdapter(c);
                    yield overview(page, "YNFC", zh, List.of(
                        flag("supported", "设备支持 NFC", "Device supports NFC", nfc != null, zh),
                        flag("enabled", "系统 NFC 开关", "Android NFC", nfc != null && nfc.isEnabled(), zh)));
                }
                case "com.yagay.YNotify" -> {
                    var p = prefs(c, "capture_policy");
                    yield overview(page, "YNotify", zh, List.of(
                        count("ignored_count", "忽略规则数", "Ignored-app rules", size(p, "ignored_packages"), zh),
                        count("redacted_count", "脱敏规则数", "Redaction rules", size(p, "redacted_packages"), zh)));
                }
                case "com.yagay.ypower" -> {
                    var enabled = prefs(c, "ypower_local").getString("enabledPackages", "[]");
                    Integer n = countProfiles(enabled);
                    yield overview(page, "YPower", zh, List.of(text("profile_count", "已启用配置数",
                        "Enabled profiles", n == null ? (zh ? "暂不可读" : "Unavailable") : n.toString(), zh)));
                }
                case "com.yagay.YTaskManager" -> {
                    var p = prefs(c, "taskmanager_settings");
                    long ms = Math.max(1000, Math.min(10000, p.getLong("update_frequency", 2500)));
                    yield overview(page, "YTaskManager", zh, List.of(
                        flag("auto_refresh", "自动刷新列表", "Auto-refresh list", p.getBoolean("proc_auto_refresh", true), zh),
                        text("refresh_interval", "刷新间隔", "Refresh interval", ms + " ms", zh),
                        flag("system_apps", "显示系统应用", "Show system apps", p.getBoolean("show_system_apps", true), zh),
                        flag("user_apps", "显示用户应用", "Show user apps", p.getBoolean("show_user_apps", true), zh)));
                }
                default -> null;
            };
        } catch (IllegalArgumentException | ClassCastException | SecurityException unavailable) {
            return null;
        }
    }

    private static SharedPreferences prefs(Context c, String file) {
        return c.getSharedPreferences(file, Context.MODE_PRIVATE);
    }

    private static int size(SharedPreferences p, String key) {
        var values = p.getStringSet(key, null);
        return values == null ? 0 : values.size();
    }

    private static Integer countProfiles(String data) {
        if (data == null || data.length() > 262144) return null;
        try {
            var array = new JSONArray(data);
            var packages = new HashSet<String>();
            for (int n = 0; n < array.length(); n++) {
                Object item = array.opt(n);
                if (item instanceof String pkg && YPluginProtocol.validPackage(pkg)) packages.add(pkg);
            }
            return packages.size();
        } catch (JSONException badStore) {
            return null;
        }
    }

    private static YManagedPage overview(String id, String app, boolean zh, List<YManagedPage.Field> fields) {
        return new YManagedPage(id, app + (zh ? " · 只读概况" : " · Read-only overview"), fields);
    }

    private static YManagedPage.Field flag(String id, String cn, String en, boolean value, boolean zh) {
        return text(id, cn, en, zh ? (value ? "开启" : "关闭") : (value ? "On" : "Off"), zh);
    }

    private static YManagedPage.Field count(String id, String cn, String en, int value, boolean zh) {
        return text(id, cn, en, Integer.toString(value), zh);
    }

    private static YManagedPage.Field text(String id, String cn, String en, String value, boolean zh) {
        return new YManagedPage.Field(id, zh ? cn : en, value, List.of());
    }
}
