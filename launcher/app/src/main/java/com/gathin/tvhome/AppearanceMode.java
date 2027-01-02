package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import java.time.LocalTime;

/**
 * 设置页与控制中心的外观模式：深色 / 浅色 / 自动（按电视本地时间 07:00–19:00 浅色）/ 跟随系统。
 *
 * <p>只改变桌面自身玻璃面板与面板文字的反差，不改系统主题、不动壁纸和影视画面；电视端设置里
 * 立刻生效，跨天自动切换由 MainActivity 的分钟 tick 检查。</p>
 */
final class AppearanceMode {
    static final String KEY = "appearance_mode";
    static final String DARK = "dark";
    static final String LIGHT = "light";
    static final String AUTO = "auto";
    static final String SYSTEM = "system";

    private static final int TAG_ORIGINAL_TEXT = R.id.appearance_original_text;
    private static final int TAG_ORIGINAL_TINT = R.id.appearance_original_tint;
    private static final ColorStateList LIGHT_TEXT = ColorStateList.valueOf(0xFF1B2430);
    private static final ColorStateList LIGHT_DIM = ColorStateList.valueOf(0xFF56647A);

    private AppearanceMode() { }

    static String mode(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
        String value = prefs.getString(KEY, DARK);
        if (LIGHT.equals(value) || AUTO.equals(value) || SYSTEM.equals(value)) return value;
        return DARK;
    }

    static void setMode(Context ctx, String value) {
        ctx.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY, value).apply();
    }

    static String nextMode(Context ctx) {
        String current = mode(ctx);
        if (DARK.equals(current)) return LIGHT;
        if (LIGHT.equals(current)) return AUTO;
        if (AUTO.equals(current)) return SYSTEM;
        return DARK;
    }

    static String label(String value) {
        switch (value) {
            case LIGHT: return "浅色";
            case AUTO: return "自动（早 7 晚 7）";
            case SYSTEM: return "跟随系统";
            default: return "深色";
        }
    }

    /** AUTO 用电视本地时间：早上 7 点到晚上 7 点浅色，其余深色。 */
    static boolean isLight(Context ctx) {
        String value = mode(ctx);
        if (LIGHT.equals(value)) return true;
        if (DARK.equals(value)) return false;
        if (AUTO.equals(value)) {
            int hour = LocalTime.now().getHour();
            return hour >= 7 && hour < 19;
        }
        int night = ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return night != android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** 把一层玻璃容器切到浅/深色；重复调用安全（原色存在 view tag 里，可来回切换）。 */
    static void apply(View root, boolean light, int lightBackground, int darkBackground) {
        if (root == null) return;
        root.setBackgroundResource(light ? lightBackground : darkBackground);
        applyText(root, light);
    }

    private static void applyText(View v, boolean light) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            Object original = t.getTag(TAG_ORIGINAL_TEXT);
            if (original == null) t.setTag(TAG_ORIGINAL_TEXT, t.getTextColors());
            if (light) {
                t.setTextColor(LIGHT_TEXT);
            } else {
                ColorStateList saved = (ColorStateList) original;
                if (saved != null) t.setTextColor(saved);
            }
        } else if (v instanceof ImageView) {
            ImageView i = (ImageView) v;
            Object original = i.getTag(TAG_ORIGINAL_TINT);
            if (original == null) i.setTag(TAG_ORIGINAL_TINT, i.getImageTintList());
            if (light) {
                i.setImageTintList(LIGHT_DIM);
            } else {
                ColorStateList saved = (ColorStateList) original;
                i.setImageTintList(saved);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int k = 0; k < g.getChildCount(); k++) applyText(g.getChildAt(k), light);
        }
    }
}
