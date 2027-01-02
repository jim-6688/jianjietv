package com.gathin.tvhome.mobile;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;

import com.gathin.tvhome.mobile.adb.Adb;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 参照 HaloTV 手机助手补齐的电视维护页：连接管理网页、上传照片当壁纸、守护状态与恢复原厂桌面、
 * 后台清理与诊断报告。网络管理走电视常驻 ConfigServer(8899)，ADB 操作遵守 Safety 的保护名单。
 */
public class MaintenanceActivity extends ToolActivity {

    private static final String PKG = "com.gathin.tvhome";
    private static final int PORT = 5555;
    private static final int PICK_WALLPAPER = 4101;
    private static final int PICK_VIDEO = 4102;
    private static final Pattern COMPONENT = Pattern.compile("([a-zA-Z0-9_.$]+)/([a-zA-Z0-9_.$]+)");

    private String manageUrl;
    private String lastDiagnostics = "";

    @Override
    protected String title() {
        return "电视维护";
    }

    @Override
    protected String initialStatus() {
        String host = Prefs.host(this);
        manageUrl = host.isEmpty() ? "" : "http://" + host + ":8899/";
        return host.isEmpty() ? "尚未连接电视 · 请先扫描发现电视"
                : "当前电视：" + host + " · 管理页 " + manageUrl;
    }

    @Override
    protected void build() {
        heading("手机远程管理");
        line("电视桌面常驻 8899 管理页：同一 Wi-Fi 下可直接换源、上传 py 与照片，不需要插 U 盘。");
        action(R.drawable.ic_scan, "扫码绑定管理（应用排序 / 隐藏 / 后台任务）",
                v -> startActivity(new Intent(this, PhoneBindActivity.class)));
        line("扫电视二维码得到管理页地址后绑定手机，可直接整理首页应用与查看后台任务，无需 ADB。");
        action(R.drawable.ic_wifi, "打开电视管理网页", v -> {
            if (TextUtils.isEmpty(manageUrl)) {
                status("请先扫描并选择电视");
                return;
            }
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(manageUrl)));
            } catch (Exception e) {
                status("打不开浏览器：" + e.getMessage());
            }
        });
        action(R.drawable.ic_download, "上传照片当电视壁纸", v -> {
            if (TextUtils.isEmpty(manageUrl)) {
                status("请先扫描并选择电视");
                return;
            }
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            try {
                startActivityForResult(Intent.createChooser(pick, "选择电视壁纸照片"), PICK_WALLPAPER);
            } catch (Exception e) {
                status("没有可用的文件选择器：" + e.getMessage());
            }
        });
        line("壁纸要求：横屏 JPEG/PNG/WebP，1280×720 以上、10MB 以内；上传后自动加入收藏并生效。");
        action(R.drawable.ic_sync, "上传本地视频当电视动态壁纸", v -> {
            if (TextUtils.isEmpty(manageUrl)) {
                status("请先扫描并选择电视");
                return;
            }
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("video/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            try {
                startActivityForResult(Intent.createChooser(pick, "选择电视动态壁纸视频"), PICK_VIDEO);
            } catch (Exception e) {
                status("没有可用的文件选择器：" + e.getMessage());
            }
        });
        action(R.drawable.ic_apps, "管理电视本地视频（选择删除）", v -> {
            if (TextUtils.isEmpty(manageUrl)) {
                status("请先扫描并选择电视");
                return;
            }
            background(this::manageVideos);
        });
        line("本地视频支持 mp4 / webm / mkv / m4v，80MB 以内；上传即设为动态壁纸，删除需确认并等待电视返回结果。");

        heading("守护状态与恢复");
        action(R.drawable.ic_shield, "检查桌面守护状态", v -> background(this::checkGuard));
        action(R.drawable.ic_home, "查看并恢复原厂桌面", v -> background(this::listHomeCandidates));
        line("恢复原厂桌面只改默认 Home 组件，不禁用任何应用；随时可用「安装 TV 版并守护」改回来。");

        heading("后台与诊断");
        action(R.drawable.ic_apps, "一键清理第三方后台", v -> background(this::clearBackgroundApps));
        action(R.drawable.ic_smartphone, "生成诊断报告", v -> background(this::buildDiagnostics));
        action(R.drawable.ic_sync, "复制诊断报告", v -> {
            if (lastDiagnostics.isEmpty()) {
                status("请先点「生成诊断报告」");
                return;
            }
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("tvhome_diagnostics", lastDiagnostics));
            status("诊断报告已复制；分享时请遮盖 IP 与设备标识");
        });
        line("诊断报告只在本机生成，不上传；包含型号、固件、桌面版本与守护状态，不含密钥。");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode != PICK_WALLPAPER && requestCode != PICK_VIDEO) return;
        Uri uri = data.getData();
        final boolean video = requestCode == PICK_VIDEO;
        status(video ? "正在上传视频到电视…" : "正在上传照片到电视…");
        background(() -> {
            try {
                String result = video ? uploadVideo(uri) : uploadWallpaper(uri);
                status(result);
                line(result);
            } catch (Exception e) {
                Log.w("TvHome.Maintenance", "upload failed", e);
                status("上传失败：" + e.getMessage());
            }
        });
    }

    /** 通过电视 ConfigServer 的 multipart /upload 推送本地视频，电视收下后加入收藏并设为动态壁纸。 */
    private String uploadVideo(Uri uri) throws IOException {
        String fileName = displayName(uri);
        String lower = fileName.toLowerCase(java.util.Locale.ROOT);
        if (!lower.endsWith(".mp4") && !lower.endsWith(".webm")
                && !lower.endsWith(".mkv") && !lower.endsWith(".m4v")) {
            return "仅支持 mp4 / webm / mkv / m4v 视频";
        }
        StringBuilder safe = new StringBuilder();
        for (char c : fileName.toCharArray()) {
            if (Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_') safe.append(c);
        }
        fileName = safe.length() >= 5 ? safe.toString() : "phone_video.mp4";
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return "读不到这个视频";
            byte[] bytes = readAll(in);
            if (bytes.length < 1024) return "视频文件为空";
            if (bytes.length > 80 * 1024 * 1024) return "视频超过 80MB，电视已拒绝";
            String boundary = "----TvHomeVideo" + System.currentTimeMillis();
            HttpURLConnection conn = (HttpURLConnection) new URL(manageUrl + "upload").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(60000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            try (OutputStream out = conn.getOutputStream()) {
                writeAscii(out, "--" + boundary + "\r\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n"
                        + "Content-Type: video/mp4\r\n\r\n");
                out.write(bytes);
                writeAscii(out, "\r\n--" + boundary + "--\r\n");
            }
            int code = conn.getResponseCode();
            String body = new String(readAll(conn.getInputStream()), StandardCharsets.UTF_8);
            conn.disconnect();
            if (code != 200) return "电视管理页返回 HTTP " + code;
            if (body.contains("已上传并设为动态壁纸")) return "视频已上传并设为电视动态壁纸：" + fileName;
            if (body.contains("不符合要求")) return "视频不符合电视要求（80MB 以内 mp4/webm/mkv/m4v）";
            if (body.contains("保存失败")) return "电视保存失败，请检查剩余空间";
            return "电视已收到视频上传请求";
        }
    }

    private String displayName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (!TextUtils.isEmpty(name)) return name;
            }
        } catch (Exception ignored) {
        }
        return "phone_video.mp4";
    }

    /** 读取电视已上传视频，确认后删除并回读电视返回结果。 */
    private void manageVideos() {
        status("正在读取电视本地视频…");
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(manageUrl + "api/videos").openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(10000);
            String body = new String(readAll(conn.getInputStream()), StandardCharsets.UTF_8);
            int code = conn.getResponseCode();
            conn.disconnect();
            if (code != 200) {
                status("读取视频列表失败：HTTP " + code);
                return;
            }
            org.json.JSONObject json = new org.json.JSONObject(body);
            org.json.JSONArray array = json.optJSONArray("videos");
            final java.util.List<String> names = new java.util.ArrayList<>();
            java.util.List<String> labels = new java.util.ArrayList<>();
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    org.json.JSONObject item = array.optJSONObject(i);
                    if (item == null) continue;
                    String name = item.optString("name", "");
                    if (name.isEmpty()) continue;
                    names.add(name);
                    labels.add(name + (item.optBoolean("pinned") ? "（当前）" : ""));
                }
            }
            final String[] choices = labels.toArray(new String[0]);
            runOnUiThread(() -> {
                if (names.isEmpty()) {
                    status("电视上还没有上传过本地视频");
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("电视本地视频 · 点选删除")
                        .setItems(choices, (d, which) -> new AlertDialog.Builder(this)
                                .setTitle("确认删除")
                                .setMessage("从电视删除「" + names.get(which) + "」？")
                                .setPositiveButton("删除", (dd, w) ->
                                        background(() -> deleteVideo(names.get(which))))
                                .setNegativeButton(android.R.string.cancel, null)
                                .show())
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        } catch (Exception e) {
            status("读取视频列表失败：" + e.getMessage());
        }
    }

    private void deleteVideo(String name) {
        status("正在删除「" + name + "」…");
        try {
            byte[] payload = ("name=" + java.net.URLEncoder.encode(name, "UTF-8"))
                    .getBytes(StandardCharsets.UTF_8);
            HttpURLConnection conn = (HttpURLConnection) new URL(manageUrl + "api/videos/delete").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(10000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload);
            }
            String body = new String(readAll(conn.getInputStream()), StandardCharsets.UTF_8);
            int code = conn.getResponseCode();
            conn.disconnect();
            boolean ok = new org.json.JSONObject(body).optBoolean("ok");
            String result = ok ? "已从电视删除：" + name
                    : "电视拒绝删除（HTTP " + code + "），可能文件已被移除";
            status(result);
            line(result);
        } catch (Exception e) {
            status("删除失败：" + e.getMessage());
        }
    }

    /** 通过电视 ConfigServer 的 multipart /upload 推送照片，无需 ADB。 */
    private String uploadWallpaper(Uri uri) throws IOException {
        String fileName = "phone_wallpaper.jpg";
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return "读不到这张照片";
            byte[] bytes = readAll(in);
            if (bytes.length > 10 * 1024 * 1024) return "照片超过 10MB，电视已拒绝";
            String boundary = "----TvHomeWallpaper" + System.currentTimeMillis();
            HttpURLConnection conn = (HttpURLConnection) new URL(manageUrl + "upload").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            try (OutputStream out = conn.getOutputStream()) {
                writeAscii(out, "--" + boundary + "\r\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n"
                        + "Content-Type: image/jpeg\r\n\r\n");
                out.write(bytes);
                writeAscii(out, "\r\n--" + boundary + "--\r\n");
            }
            int code = conn.getResponseCode();
            String body = new String(readAll(conn.getInputStream()), StandardCharsets.UTF_8);
            conn.disconnect();
            if (code != 200) return "电视管理页返回 HTTP " + code;
            if (body.contains("已设为电视壁纸")) return "照片已上传并设为电视壁纸";
            if (body.contains("不符合电视壁纸要求")) return "照片不符合电视壁纸要求（需横屏 1280×720 以上、JPEG/PNG/WebP、10MB 内）";
            if (body.contains("保存失败")) return "电视保存失败，请检查剩余空间";
            return "电视已收到上传请求";
        }
    }

    private void checkGuard() {
        String host = Prefs.host(this);
        if (host.isEmpty()) {
            status("请先扫描并选择电视");
            return;
        }
        status("正在读取电视守护状态…");
        Adb adb = null;
        try {
            adb = Adb.connect(this, host, PORT, 5000);
            String services = adb.shell("settings get secure enabled_accessibility_services");
            String home = adb.shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME");
            long ver = ApkVerifier.parseVersionCode(adb.shell("dumpsys package " + PKG));
            boolean guarded = services != null && services.contains(PKG + "/.HomeKeyService");
            boolean isHome = home != null && home.contains(PKG);
            Prefs.setGuarded(this, guarded);
            String info = "领先桌面：" + (ver > 0 ? "已装（内部号 " + ver + "）" : "未安装")
                    + "\n默认桌面：" + firstLine(home)
                    + "\n按键助手：" + (guarded ? "已启用" : "未启用")
                    + "\nHome 归属：" + (isHome ? "领先桌面" : "非领先桌面");
            status(guarded && isHome ? "桌面守护正常" : "桌面守护未完全就绪");
            line(info);
        } catch (Exception e) {
            status("读取失败：" + e.getMessage());
        } finally {
            closeQuietly(adb);
        }
    }

    /** 从系统的 HOME 候选里挑一个原厂桌面，确认后只做 set-home-activity，不禁用任何包。 */
    private void listHomeCandidates() {
        String host = Prefs.host(this);
        if (host.isEmpty()) {
            status("请先扫描并选择电视");
            return;
        }
        status("正在读取电视主屏幕候选…");
        Adb adb = null;
        try {
            adb = Adb.connect(this, host, PORT, 5000);
            String raw = adb.shell("cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.HOME");
            Set<String> candidates = new LinkedHashSet<>();
            Matcher m = COMPONENT.matcher(raw == null ? "" : raw);
            while (m.find()) {
                String component = m.group(1) + "/" + m.group(2);
                if (!component.startsWith(PKG + "/") && !isProtected(component)) candidates.add(component);
            }
            if (candidates.isEmpty()) {
                status("没有解析出其他主屏幕候选，请到电视系统设置里选默认桌面");
                line(raw == null ? "" : raw.trim());
                return;
            }
            String[] items = candidates.toArray(new String[0]);
            runOnUiThread(() -> new AlertDialog.Builder(this)
                    .setTitle("选择要恢复的原厂桌面")
                    .setMessage("只切默认 Home，不禁用任何应用")
                    .setItems(items, (d, which) -> confirmSetHome(items[which]))
                    .setNegativeButton("取消", null)
                    .show());
        } catch (Exception e) {
            status("读取失败：" + e.getMessage());
        } finally {
            closeQuietly(adb);
        }
    }

    private void confirmSetHome(String component) {
        new AlertDialog.Builder(this)
                .setTitle("恢复原厂桌面？")
                .setMessage("将默认桌面切到 " + component + "\n随时可用「安装 TV 版并守护」切回领先桌面。")
                .setPositiveButton("确认恢复", (d, which) -> background(() -> setHome(component)))
                .setNegativeButton("取消", null)
                .show();
    }

    private void setHome(String component) {
        Adb adb = null;
        try {
            adb = Adb.connect(this, Prefs.host(this), PORT, 5000);
            String out = adb.shell("cmd package set-home-activity " + component);
            line("set-home-activity " + component + " → " + firstLine(out));
            status("已切到 " + component + "（未禁用任何应用）");
            Prefs.setGuarded(this, false);
        } catch (Exception e) {
            status("切换失败：" + e.getMessage());
        } finally {
            closeQuietly(adb);
        }
    }

    /** 清理第三方后台进程：核心包、领先桌面、韵栖测试包与系统组件一律跳过。 */
    private void clearBackgroundApps() {
        String host = Prefs.host(this);
        if (host.isEmpty()) {
            status("请先扫描并选择电视");
            return;
        }
        status("正在读取电视后台进程…");
        Adb adb = null;
        try {
            adb = Adb.connect(this, host, PORT, 5000);
            String ps = adb.shell("ps -A");
            Set<String> targets = new LinkedHashSet<>();
            for (String line : (ps == null ? "" : ps).split("\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("USER") || trimmed.startsWith("PID")) continue;
                String[] parts = trimmed.split("\\s+");
                String name = parts[parts.length - 1];
                if (name.startsWith("[") || name.endsWith("]")) continue;
                if (!name.contains(".") || Safety.isCore(name) || isProtected(name)) continue;
                targets.add(name);
            }
            if (targets.isEmpty()) {
                status("没有可清理的第三方后台进程");
                return;
            }
            int killed = 0;
            for (String pkg : targets) {
                if (killed >= 20) break;
                adb.shell("am force-stop " + pkg);
                killed++;
            }
            status("已清理 " + killed + " 个第三方后台进程");
            line("已清理：" + TextUtils.join("、", targets));
        } catch (Exception e) {
            status("清理失败：" + e.getMessage());
        } finally {
            closeQuietly(adb);
        }
    }

    /** 诊断报告：本地收集手机与电视侧信息，不含密钥、Wi-Fi 名称或公网 IP。 */
    private void buildDiagnostics() {
        String host = Prefs.host(this);
        StringBuilder sb = new StringBuilder();
        sb.append("=== 吾爱TV助手 诊断报告 ===\n");
        sb.append("手机：").append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE)
                .append("（API ").append(Build.VERSION.SDK_INT).append("）\n");
        sb.append("电视地址：").append(host.isEmpty() ? "未连接" : host).append("（分享时请遮盖）\n");
        if (!host.isEmpty()) {
            Adb adb = null;
            try {
                adb = Adb.connect(this, host, PORT, 5000);
                sb.append("电视型号：").append(firstLine(adb.shell("getprop ro.product.model"))).append("\n");
                sb.append("电视固件：").append(firstLine(adb.shell("getprop ro.build.display.id"))).append("\n");
                sb.append("电视系统：Android ").append(firstLine(adb.shell("getprop ro.build.version.release")))
                        .append("（API ").append(firstLine(adb.shell("getprop ro.build.version.sdk"))).append("）\n");
                sb.append("领先桌面内部号：").append(ApkVerifier.parseVersionCode(adb.shell("dumpsys package " + PKG))).append("\n");
                sb.append("默认桌面：").append(firstLine(adb.shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"))).append("\n");
                sb.append("无障碍服务：").append(firstLine(adb.shell("settings get secure enabled_accessibility_services"))).append("\n");
                sb.append("网络 ADB：").append(Adb.portOpen(host, PORT, 2000) ? "5555 开放" : "5555 关闭").append("\n");
            } catch (Exception e) {
                sb.append("ADB 读取失败：").append(e.getMessage()).append("\n");
            } finally {
                closeQuietly(adb);
            }
        }
        lastDiagnostics = sb.toString();
        status("诊断报告已生成，可点「复制诊断报告」");
        line(lastDiagnostics.trim());
    }

    /** 领先桌面本身和韵栖测试包不参与清理/恢复。 */
    private static boolean isProtected(String pkg) {
        return pkg.startsWith(PKG) || pkg.contains("lyhifi") || pkg.contains("yunqi");
    }

    private static String firstLine(String text) {
        if (text == null) return "";
        String t = text.trim();
        int nl = t.indexOf('\n');
        return nl < 0 ? t : t.substring(0, nl).trim();
    }

    private static void writeAscii(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static void closeQuietly(Adb adb) {
        if (adb != null) {
            try {
                adb.close();
            } catch (Exception ignored) {
            }
        }
    }
}
