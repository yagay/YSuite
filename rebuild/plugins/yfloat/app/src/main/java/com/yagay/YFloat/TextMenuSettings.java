package com.yagay.YFloat;

import android.content.Context;

/** User-facing behavior settings for the floating text action menu. */
final class TextMenuSettings {
    static final int MIN_MAIN_ITEMS = 2;
    static final int MAX_MAIN_ITEMS = 32;
    static final int DEFAULT_MAIN_ITEMS = 6;

    static int mainItemCount(Context c) {
        if (c == null) return DEFAULT_MAIN_ITEMS;
        return Math.max(MIN_MAIN_ITEMS, Math.min(MAX_MAIN_ITEMS, c.getSharedPreferences("text_menu",Context.MODE_PRIVATE).getInt("main_count",DEFAULT_MAIN_ITEMS)));
    }

    static void setMainItemCount(Context c, int count) {
        if (c == null) return;
        c.getSharedPreferences("text_menu",Context.MODE_PRIVATE).edit().putInt("main_count",Math.max(MIN_MAIN_ITEMS,Math.min(MAX_MAIN_ITEMS,count))).apply();
    }

    /**
     * Convert the requested visible ACTION count into available custom-action slots.
     * The overflow "more" button is always appended separately and never consumes the configured count.
     * Counted built-ins are copy + share, plus select-all when that action is available.
     */
    static int customSlots(Context c, boolean hasSelectAll, int customSize) {
        int countedBuiltIns = hasSelectAll && mainItemCount(c) >= 3 ? 3 : 2;
        int available = Math.max(0, mainItemCount(c) - countedBuiltIns);
        return Math.min(available, Math.max(0, customSize));
    }

    private TextMenuSettings() { }
}
