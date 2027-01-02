package com.gathin.tvhome;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 手机扫码管理写回的应用排序与隐藏名单，存在桌面私有 files/phone_apps.json。
 *
 * <p>与主题的 config.json、配置同步推下来的 config.json 分开保存：手机整理应用不会改主题，
 * 桌面重启后仍然生效；清空手机管理里的隐藏勾选即恢复显示。order 里是
 * {@code ComponentName.flattenToShortString()} 形式的磁贴 key，与 {@link Order} 一致。
 */
final class PhoneApps {

    static final String FILE_NAME = "phone_apps.json";

    private PhoneApps() {
    }

    static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    static List<String> hidden(Context ctx) {
        JSONObject json = read(file(ctx));
        if (json == null) return Collections.emptyList();
        return strings(json.optJSONArray("hidden"));
    }

    static List<String> order(Context ctx) {
        JSONObject json = read(file(ctx));
        if (json == null) return Collections.emptyList();
        return strings(json.optJSONArray("order"));
    }

    static boolean save(Context ctx, List<String> order, List<String> hidden) {
        JSONObject json = new JSONObject();
        try {
            json.put("order", new JSONArray(dedupe(order)));
            json.put("hidden", new JSONArray(dedupe(hidden)));
        } catch (Exception e) {
            return false;
        }
        String text;
        try {
            text = json.toString(2);
        } catch (Exception e) {
            return false;
        }
        AtomicFile af = new AtomicFile(file(ctx));
        FileOutputStream out = null;
        try {
            out = af.startWrite();
            out.write(text.getBytes(StandardCharsets.UTF_8));
            af.finishWrite(out);
            return true;
        } catch (IOException e) {
            if (out != null) af.failWrite(out);
            return false;
        }
    }

    private static JSONObject read(File file) {
        if (!file.isFile()) return null;
        try {
            return new JSONObject(new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> strings(JSONArray array) {
        List<String> out = new ArrayList<>();
        if (array == null) return out;
        for (int i = 0; i < array.length(); i++) {
            String s = array.optString(i, "").trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static List<String> dedupe(List<String> values) {
        Set<String> seen = new LinkedHashSet<>();
        if (values != null) {
            for (String v : values) {
                String s = v == null ? "" : v.trim();
                if (!s.isEmpty()) seen.add(s);
            }
        }
        return new ArrayList<>(seen);
    }
}
