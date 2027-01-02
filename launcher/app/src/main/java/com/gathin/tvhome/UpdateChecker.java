package com.gathin.tvhome;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 电视端「检查更新」：只查询版本信息并展示下载链接与 SHA-256 校验值，不自动下载、不自动安装。
 * 优先读仓库内 releases/version.json（轻量、国内可达性较好），失败回退 GitHub Releases API。
 */
final class UpdateChecker {
    private static final String TAG = "TvHome.Update";
    private static final String VERSION_URL =
            "https://raw.githubusercontent.com/jim-6688/jianjietv/main/releases/version.json";
    private static final String API_URL =
            "https://api.github.com/repos/jim-6688/jianjietv/releases/latest";
    private static final int TIMEOUT = 8_000;

    interface Callback {
        void onResult(boolean newer, String message, String downloadUrl);
    }

    private UpdateChecker() { }

    static void check(Context context, Callback cb) {
        String current = versionName(context);
        new Thread(() -> {
            String version = "", url = "", sha = "", notes = "";
            String ua = "TvHome/" + current;
            try {
                JSONObject info = new JSONObject(get(VERSION_URL, ua));
                version = info.optString("version_name", "");
                url = info.optString("apk_url", "");
                sha = info.optString("sha256", "");
                notes = info.optString("notes", "");
            } catch (Exception ignored) {
                try {
                    JSONObject rel = new JSONObject(get(API_URL, ua));
                    version = rel.optString("tag_name", "").replaceFirst("(?i)^v", "");
                    JSONArray assets = rel.optJSONArray("assets");
                    for (int i = 0; assets != null && i < assets.length(); i++) {
                        JSONObject a = assets.optJSONObject(i);
                        if (a == null) continue;
                        String name = a.optString("name", "");
                        if (name.endsWith("-release.apk")) url = a.optString("browser_download_url", "");
                        if (name.equals("SHA256SUMS.txt")) {
                            String sums = get(a.optString("browser_download_url", ""), ua);
                            sha = shaFor(sums, nameOf(url));
                        }
                    }
                    notes = rel.optString("name", "");
                } catch (Exception e) {
                    Log.w(TAG, "update check failed: " + e);
                }
            }
            final String fVersion = version, fUrl = url, fSha = sha, fNotes = notes;
            boolean newer = newer(current, fVersion);
            StringBuilder msg = new StringBuilder();
            if (fVersion.isEmpty()) {
                msg.append("暂时无法连接更新服务，请稍后重试。\n当前版本 ").append(current);
            } else if (!newer) {
                msg.append("已是最新版本 ").append(current);
            } else {
                msg.append("发现新版本 ").append(fVersion).append("（当前 ").append(current).append("）");
                if (!fNotes.isEmpty()) msg.append('\n').append(fNotes);
                if (!fSha.isEmpty()) msg.append("\nSHA-256: ").append(fSha);
                msg.append("\n\n仅提示更新，不会自动下载或安装。");
            }
            new Handler(Looper.getMainLooper()).post(() -> cb.onResult(newer, msg.toString(), fUrl));
        }).start();
    }

    /** "4.10" > "4.2" > "3.9"；非数字段一律视为不可比较。 */
    static boolean newer(String current, String remote) {
        if (current == null || remote == null || remote.isEmpty()) return false;
        String a = current.replaceFirst("(?i)^v", "").trim();
        String b = remote.replaceFirst("(?i)^v", "").trim();
        String[] pa = a.split("\\."), pb = b.split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int x = number(pa, i), y = number(pb, i);
            if (y > x) return true;
            if (y < x) return false;
        }
        return false;
    }

    private static int number(String[] parts, int i) {
        if (i >= parts.length) return 0;
        try {
            return Integer.parseInt(parts[i].trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String nameOf(String url) {
        if (url == null) return "";
        int q = url.indexOf('?');
        String path = q >= 0 ? url.substring(0, q) : url;
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static String shaFor(String sums, String fileName) {
        if (sums == null || fileName == null || fileName.isEmpty()) return "";
        for (String line : sums.split("\\r?\\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 2 && parts[1].endsWith(fileName)) return parts[0];
        }
        return "";
    }

    private static String versionName(Context context) {
        if (context == null) return "0";
        try {
            android.content.pm.PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "0" : info.versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    private static String get(String url, String ua) throws Exception {
        if (url == null || url.isEmpty()) throw new IllegalArgumentException("no url");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setRequestProperty("User-Agent", ua);
        c.setRequestProperty("Accept", "application/json, text/plain, */*");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) != -1; ) {
                out.write(buf, 0, n);
                if (out.size() > 256 * 1024) throw new Exception("reply too large");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }
}
