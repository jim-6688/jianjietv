package com.gathin.tvhome;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 电视端后台任务的最近执行记录，落盘 files/tasks.json，供后台任务面板与手机扫码管理页查看。
 * 只记任务名、状态、一句话结果与时间，不记密钥、Wi-Fi 名或设备标识。
 */
final class TaskLog {

    static final String[] IDS = {"weather", "wallpaper", "agg", "update"};
    static final String[] LABELS = {"天气刷新", "壁纸补新", "聚合源生成", "检查更新"};

    private static final String FILE_NAME = "tasks.json";
    private static final int MAX_ENTRIES = 24;

    private TaskLog() {
    }

    static String label(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) return LABELS[i];
        }
        return id == null ? "" : id;
    }

    static boolean known(String id) {
        for (String known : IDS) {
            if (known.equals(id)) return true;
        }
        return false;
    }

    static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    static JSONArray snapshot(Context ctx) {
        File file = file(ctx);
        if (!file.isFile()) return new JSONArray();
        try {
            return new JSONArray(new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static void record(Context ctx, String id, String status, String message) {
        JSONArray list = snapshot(ctx);
        JSONObject entry = new JSONObject();
        try {
            entry.put("id", id == null ? "" : id);
            entry.put("name", label(id));
            entry.put("status", status == null ? "ok" : status);
            entry.put("message", message == null ? "" : message);
            entry.put("time", new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date()));
        } catch (Exception ignored) {
            return;
        }
        JSONArray trimmed = new JSONArray();
        int start = Math.max(0, list.length() - (MAX_ENTRIES - 1));
        for (int i = start; i < list.length(); i++) trimmed.put(list.opt(i));
        trimmed.put(entry);
        AtomicFile af = new AtomicFile(file(ctx));
        FileOutputStream out = null;
        try {
            out = af.startWrite();
            out.write(trimmed.toString().getBytes(StandardCharsets.UTF_8));
            af.finishWrite(out);
        } catch (IOException e) {
            if (out != null) af.failWrite(out);
        }
    }
}
