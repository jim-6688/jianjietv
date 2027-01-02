package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.KeyEvent;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 用户可绑定的遥控器应用快捷键（对齐 HaloTV 的 3 个数字键 + 彩色键）。
 *
 * <p>保存在电视设置的 {@code launcher_settings} 里，键是 {@link KeyEvent} 的 keycode，值是包名。
 * 与主题里的 {@code app_keys} 分开：主题推送不会清掉用户自己绑的按键。仅在桌面前台响应，
 * 且只在目标包确实可启动时消费按键，避免吞掉系统按键。</p>
 */
final class RemoteShortcuts {
    static final String PREFS_KEY = "remote_shortcuts";

    /** 可供绑定的槽位：1/2/3/4 与四色键；数字键与彩色键都按 keycode 存，天然可扩展。 */
    static final int[] SLOTS = {
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4,
            KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_PROG_GREEN,
            KeyEvent.KEYCODE_PROG_YELLOW, KeyEvent.KEYCODE_PROG_BLUE
    };

    private RemoteShortcuts() { }

    static String slotLabel(int keycode) {
        switch (keycode) {
            case KeyEvent.KEYCODE_1: return "数字 1";
            case KeyEvent.KEYCODE_2: return "数字 2";
            case KeyEvent.KEYCODE_3: return "数字 3";
            case KeyEvent.KEYCODE_4: return "数字 4";
            case KeyEvent.KEYCODE_PROG_RED: return "红色键";
            case KeyEvent.KEYCODE_PROG_GREEN: return "绿色键";
            case KeyEvent.KEYCODE_PROG_YELLOW: return "黄色键";
            case KeyEvent.KEYCODE_PROG_BLUE: return "蓝色键";
            default: return "按键 " + keycode;
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
    }

    static Map<Integer, String> load(Context ctx) {
        Map<Integer, String> out = new LinkedHashMap<>();
        String raw = prefs(ctx).getString(PREFS_KEY, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONObject json = new JSONObject(raw);
            for (int keycode : SLOTS) {
                String pkg = json.optString(String.valueOf(keycode), "").trim();
                if (!pkg.isEmpty()) out.put(keycode, pkg);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static void save(Context ctx, Map<Integer, String> map) {
        JSONObject json = new JSONObject();
        for (Map.Entry<Integer, String> e : map.entrySet()) {
            if (e.getValue() != null && !e.getValue().trim().isEmpty()) {
                try {
                    json.put(String.valueOf(e.getKey()), e.getValue().trim());
                } catch (Exception ignored) {
                }
            }
        }
        prefs(ctx).edit().putString(PREFS_KEY, json.toString()).apply();
    }

    static void bind(Context ctx, int keycode, String packageName) {
        Map<Integer, String> map = load(ctx);
        if (packageName == null || packageName.trim().isEmpty()) map.remove(keycode);
        else map.put(keycode, packageName.trim());
        save(ctx, map);
    }

    /** 按键命中时启动目标应用；启动失败返回 false，不吞按键。 */
    static boolean launch(Context ctx, int keycode) {
        String pkg = load(ctx).get(keycode);
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) return false;
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(launch);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }
}
