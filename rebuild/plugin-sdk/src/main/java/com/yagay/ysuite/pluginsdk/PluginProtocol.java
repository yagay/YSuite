package com.yagay.ysuite.pluginsdk;

/** Wire protocol; no implementation classes are loaded into the host. */
public final class PluginProtocol {
    private PluginProtocol() {}
    public static final int VERSION = 1;
    public static final String SDK_VERSION = "1.0.0-alpha.1";
    public static final String COMMON_VERSION = "1.0.0-rc.2";
    public static final String HOST_PACKAGE = "com.yagay.YSuite.plugins.preview";
    public static final String ACTION = "com.yagay.ysuite.plugin.BIND";
    public static final String EVENT_ACTION = "com.yagay.ysuite.plugin.EVENT";
    public static final String EVENTS = "ysuite.plugin.events";
    public static final int SYSTEM_EVENT = 12, EVENT_RESULT = 13, DIAGNOSTIC_REQUEST = 14, DIAGNOSTIC_RESULT = 15, CAPTURE_REQUEST = 16, CAPTURE_RESULT = 17;
    public static final String PERMISSION = "com.yagay.ysuite.plugin.PREVIEW_HOST";
    public static final String ID = "ysuite.plugin.id";
    public static final String API = "ysuite.plugin.api";
    public static final String COMMON = "ysuite.plugin.common";
    public static final String CAPABILITIES = "ysuite.plugin.capabilities";
    public static final int OPEN = 1, READY = 2, CLOSE = 3, ERROR = 4, BACK = 5, BACK_RESULT = 6;
    public static final int CAPABILITY_REQUEST = 7, CAPABILITY_RESULT = 8, RESIZE = 9, OPERATION_REQUEST = 10, OPERATION_RESULT = 11;
    public static final String SESSION = "session", TOKEN = "token", DISPLAY = "display";
    public static final String WIDTH = "width", HEIGHT = "height", SURFACE = "surface";
    public static final String CAPABILITY = "capability", STATUS = "status", REQUEST = "request";
    public static final String HANDLED = "handled", OPERATION = "operation", TARGET = "target", PAYLOAD = "payload";
    public static boolean validId(String id) { return id != null && id.matches("[a-z][a-z0-9-]{0,63}"); }
    public static boolean validSession(String s) { return s != null && s.matches("[0-9a-f]{32}"); }
    public static boolean validSize(int w, int h) { return w > 0 && h > 0 && w <= 8192 && h <= 8192 && (long) w*h <= 33554432; }
    public static boolean validCapability(String c) {
        return c != null && java.util.Set.of("ROOT", "LSPOSED", "SHIZUKU", "ACCESSIBILITY", "NOTIFICATION_LISTENER", "OVERLAY", "NOTIFICATIONS", "ALL_FILES", "NFC", "NETWORK").contains(c);
    }
}
