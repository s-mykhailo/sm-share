package com.savchenko.smshare;

import android.content.Context;
import android.content.SharedPreferences;

/** Persisted UI settings: theme mode, accent color, matrix background toggle. */
final class Prefs {
    static final int MODE_AUTO = 0, MODE_LIGHT = 1, MODE_DARK = 2;
    static final int DEFAULT_ACCENT = 0xFF45E0D4;

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("sm_share_ui", Context.MODE_PRIVATE);
    }

    static int themeMode(Context c) { return sp(c).getInt("theme_mode", MODE_AUTO); }
    static void setThemeMode(Context c, int m) { sp(c).edit().putInt("theme_mode", m).apply(); }

    static int accent(Context c) { return sp(c).getInt("accent", DEFAULT_ACCENT); }
    static void setAccent(Context c, int color) { sp(c).edit().putInt("accent", color).apply(); }

    static boolean matrixOn(Context c) { return sp(c).getBoolean("matrix_on", true); }
    static void setMatrixOn(Context c, boolean on) { sp(c).edit().putBoolean("matrix_on", on).apply(); }

    static boolean autoUpdateCheck(Context c) { return sp(c).getBoolean("auto_update", true); }
    static void setAutoUpdateCheck(Context c, boolean on) { sp(c).edit().putBoolean("auto_update", on).apply(); }
}
