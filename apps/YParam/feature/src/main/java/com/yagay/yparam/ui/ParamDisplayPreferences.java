package com.yagay.yparam.ui;

import android.content.Context;
import android.content.SharedPreferences;

/** Local list filters; independent of per-app configuration and privileged runtime. */
public final class ParamDisplayPreferences {
    public static final String SYSTEM = "include_system";
    public static final String CONFIGURED = "configured_only";
    private static final Object LOCK = new Object();
    private final SharedPreferences preferences;

    public ParamDisplayPreferences(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences("yparam_ui", Context.MODE_PRIVATE);
    }

    public boolean read(String field) {
        synchronized (LOCK) {
            return allowed(field) && preferences.getBoolean(field, false);
        }
    }

    public void set(String field, boolean value) {
        synchronized (LOCK) {
            if (allowed(field) && preferences.getBoolean(field, false) != value) {
                preferences.edit().putBoolean(field, value).apply();
            }
        }
    }

    public boolean compareAndSet(String field, boolean expected, boolean value) {
        synchronized (LOCK) {
            return allowed(field) && preferences.getBoolean(field, false) == expected
                && preferences.edit().putBoolean(field, value).commit();
        }
    }

    private static boolean allowed(String field) {
        return SYSTEM.equals(field) || CONFIGURED.equals(field);
    }
}
