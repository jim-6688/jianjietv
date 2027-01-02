package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 控制中心的快捷入口顺序与显隐，以及高对比度焦点开关。
 *
 * <p>固定入口（桌面设置、手机扫码、播放历史、信号源、检查更新、后台任务）都可隐藏或换序；
 * 设置保存在本机偏好，主题推送不覆盖。</p>
 */
final class ControlLayout {
    static final String PREFS_KEY = "control_entries";
    static final String CONTRAST_KEY = "control_high_contrast";

    static final String[] ALL = {
            "settings", "phone", "history", "inputs", "update", "tasks"
    };

    private ControlLayout() { }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
    }

    /** 按用户保存的顺序返回启用的入口；首次使用返回全部。 */
    static List<String> entries(Context ctx) {
        String raw = prefs(ctx).getString(PREFS_KEY, null);
        if (raw == null) return new ArrayList<>(Arrays.asList(ALL));
        List<String> out = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                String id = array.optString(i, "");
                if (Arrays.asList(ALL).contains(id) && !out.contains(id)) out.add(id);
            }
        } catch (Exception ignored) {
            return new ArrayList<>(Arrays.asList(ALL));
        }
        return out;
    }

    static void save(Context ctx, List<String> order) {
        JSONArray array = new JSONArray();
        for (String id : order) array.put(id);
        prefs(ctx).edit().putString(PREFS_KEY, array.toString()).apply();
    }

    static void toggle(Context ctx, String id) {
        List<String> list = entries(ctx);
        if (list.contains(id)) list.remove(id);
        else if (Arrays.asList(ALL).contains(id)) list.add(id);
        save(ctx, list);
    }

    /** delta -1 上移 / +1 下移；保持至少一项可见。 */
    static boolean move(Context ctx, String id, int delta) {
        List<String> list = entries(ctx);
        int index = list.indexOf(id);
        int next = index + delta;
        if (index < 0 || next < 0 || next >= list.size()) return false;
        String other = list.remove(next);
        list.add(index, other);
        save(ctx, list);
        return true;
    }

    static boolean highContrast(Context ctx) {
        return prefs(ctx).getBoolean(CONTRAST_KEY, false);
    }

    static void setHighContrast(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(CONTRAST_KEY, on).apply();
    }

    static String label(String id) {
        switch (id) {
            case "settings": return "桌面设置";
            case "phone": return "手机扫码";
            case "history": return "播放历史";
            case "inputs": return "信号源";
            case "update": return "检查更新";
            case "tasks": return "后台任务";
            default: return id;
        }
    }
}
