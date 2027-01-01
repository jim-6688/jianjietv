package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 让影视 App 切换点播配置源，不需要重新编译影视 App。
 *
 * <p>智能影视（com.fongmi.android.tv）自带本地 HTTP 服务（端口从 9978 起顺延），{@code /device} 回设备 JSON，
 * {@code GET /action?do=sync&mode=1&type=history&config=<json>&targets=[]} 会调用 {@code VodConfig.load()}，
 * 效果等同于在影视 App 里换源；targets 为空数组时 History.sync() 是空操作，不会动观看记录。
 * 桌面端探测端口后发出这一个请求即可。
 *
 * <p>领先影视（com.github.tvbox.osc，TVBox fork）新增了 {@code POST /action do=setapi&url=...}，
 * 直接持久化「配置地址」并重新加载站点。桌面优先走这条直连接口；若装的是未改造的上游 TVBox，
 * 则回退到 {@link TvBoxConfigSync} 通过无障碍服务填写设置页。两部分都完成后汇总提示。
 */
final class FilmSourceSwitcher {

    /** 智能影视包名。 */
    private static final String FILM_PACKAGE = "com.fongmi.android.tv";
    /** TVBox 包名。 */
    private static final String TVBOX_PACKAGE = "com.github.tvbox.osc";
    /** 智能影视本地服务端口范围（从 9978 顺延到 9998）。 */
    private static final int PORT_FROM = 9978;
    private static final int PORT_TO = 9998;
    /** TVBox 本地服务端口上限（ControlManager 从 9978 顺延到 9999）。 */
    private static final int TVBOX_PORT_TO = 9999;
    /** 记住上次选择的源，供面板显示"当前"。 */
    private static final String PREFS = "film_sources";
    private static final String KEY_NAME = "current_name";
    private static final String KEY_URL = "current_url";
    /** 直播源单独记住当前选择，与点播源互不覆盖。 */
    private static final String KEY_LIVE_NAME = "current_live_name";
    private static final String KEY_LIVE_URL = "current_live_url";
    /** 等服务就绪的总时长：这台电视冷启动影视 App 要十几秒，留足余量。 */
    private static final long WAIT_TIMEOUT_MS = 30000L;

    private FilmSourceSwitcher() {
    }

    interface Callback {
        void onDone(boolean ok, String message);
    }

    static String currentName(Context ctx) {
        return prefs(ctx).getString(KEY_NAME, null);
    }

    static String currentLiveName(Context ctx) {
        return prefs(ctx).getString(KEY_LIVE_NAME, null);
    }

    static String currentLiveUrl(Context ctx) {
        return prefs(ctx).getString(KEY_LIVE_URL, null);
    }

    /** 切换直播源：只下发 do=setliveapi，领先影视只改 LIVE_API_URL，不碰点播源。 */
    static void switchLiveTo(Context ctx, String name, String url, Callback cb) {
        Context app = ctx.getApplicationContext();
        prefs(app).edit().putString(KEY_LIVE_NAME, name).putString(KEY_LIVE_URL, url).apply();
        Handler main = new Handler(Looper.getMainLooper());
        if (!isInstalled(app, TVBOX_PACKAGE)) {
            main.post(() -> cb.onDone(false, "未安装领先影视"));
            return;
        }
        new Thread(() -> {
            boolean launched = launch(app, TVBOX_PACKAGE);
            String error = switchTvBoxDirect(launched ? WAIT_TIMEOUT_MS : 2500L, "setliveapi", url);
            main.post(() -> cb.onDone(error == null, error == null
                    ? "直播源已切换到「" + name + "」"
                    : "直播源切换失败（" + error + "）"));
        }, "live-source-switch").start();
    }

    /**
     * 切到指定源：同步 TVBox 的设置页，并让智能影视通过本地服务换源。回调在主线程执行。
     * 聚合源地址先在后台重新生成聚合文件（成员源可能有更新），无论成败都继续切——
     * 生成失败时旧文件还在，ConfigServer 仍有内容可给。
     */
    static void switchTo(Context ctx, String name, String url, Callback cb) {
        Context app = ctx.getApplicationContext();
        if (FilmSourceAggregator.isAggUrl(url)) {
            new Thread(() -> {
                // 聚合源：先在后台重新生成聚合文件（成员源可能有更新）。
                final FilmSourceAggregator.Report rep = FilmSourceAggregator.regenerate(app);
                if ((rep == null || rep.error != null) && !FilmSources.aggFile(app).isFile()) {
                    // 从没成功生成过：切过去只会让影视拉到一个 404，直接报失败不切。
                    final String reason = rep == null ? "未知错误" : rep.error;
                    new Handler(Looper.getMainLooper()).post(
                            () -> cb.onDone(false, "聚合源生成失败：" + reason));
                    return;
                }
                // 有旧文件时照常切，提示里说明这次有没有刷新成功。
                doSwitch(ctx, name, url, (ok, message) -> {
                    String text;
                    if (rep == null) text = message;
                    else if (rep.error != null) text = message + "（本次刷新失败：" + rep.error + "）";
                    else text = message + "；" + rep.summary();
                    cb.onDone(ok, text);
                });
            }, "agg-refresh-switch").start();
            return;
        }
        doSwitch(ctx, name, url, cb);
    }

    /** 普通源的切换主体；聚合源先走上面的重新生成。 */
    private static void doSwitch(Context ctx, String name, String url, Callback cb) {
        Context app = ctx.getApplicationContext();
        prefs(app).edit().putString(KEY_NAME, name).putString(KEY_URL, url).apply();
        Handler main = new Handler(Looper.getMainLooper());
        boolean tvbox = isInstalled(app, TVBOX_PACKAGE);
        boolean film = isInstalled(app, FILM_PACKAGE);
        if (!film && !tvbox) {
            main.post(() -> cb.onDone(false, "未安装智能影视或 TVBox"));
            return;
        }
        final String[] filmError = {null};
        final String[] tvboxError = {null};
        final AtomicInteger done = new AtomicInteger(0);
        Runnable finish = () -> {
            if (done.incrementAndGet() < 2) return;
            boolean allOk = (!film || filmError[0] == null) && (!tvbox || tvboxError[0] == null);
            boolean anyOk = (film && filmError[0] == null) || (tvbox && tvboxError[0] == null);
            StringBuilder msg = new StringBuilder();
            if (allOk) {
                msg.append("已切换到「").append(name).append("」");
                if (film && tvbox) msg.append("（智能影视 + TVBox）");
            } else {
                msg.append("切换");
                if (film) msg.append("：智能影视 ").append(filmError[0] == null ? "成功" : "失败（" + filmError[0] + "）");
                if (tvbox) msg.append("：TVBox ").append(tvboxError[0] == null ? "成功" : "失败（" + tvboxError[0] + "）");
            }
            cb.onDone(anyOk, msg.toString());
        };

        // 智能影视：拉起 App 并下发配置。
        if (film) {
            boolean launched = launch(app, FILM_PACKAGE);
            new Thread(() -> {
                int port = waitForFilm(launched ? WAIT_TIMEOUT_MS : 2500L);
                if (port <= 0) {
                    filmError[0] = "本地服务未就绪";
                } else {
                    // 服务刚起来时偶发 5xx（实测见过 502），重试几次更稳。
                    for (int attempt = 0; attempt < 3; attempt++) {
                        filmError[0] = sendFilmSwitch(port, name, url);
                        if (filmError[0] == null) break;
                        sleep(900L);
                    }
                }
                main.post(finish);
            }, "film-source-switch").start();
        } else {
            main.post(finish);
        }

        // 领先影视：优先走 do=setapi 直连；未改造的上游 TVBox 回退到无障碍填表。
        if (tvbox) {
            new Thread(() -> {
                boolean launched = launch(app, TVBOX_PACKAGE);
                long timeout = launched ? WAIT_TIMEOUT_MS : 2500L;
                String directError = switchTvBoxDirect(timeout, "setapi", url);
                if (directError == null) {
                    tvboxError[0] = null;
                    // 领先影视收到 setapi 后会延迟 300ms 回到自己的首页加载新源，错开后再把智能影视带回前台
                    if (film) main.postDelayed(() -> launch(app, FILM_PACKAGE), 1500L);
                    main.post(finish);
                } else {
                    TvBoxConfigSync.request(app, url, (ok, message) -> {
                        tvboxError[0] = ok ? null : message;
                        if (film) launch(app, FILM_PACKAGE);
                        main.post(finish);
                    });
                }
            }, "tvbox-source-switch").start();
        } else {
            main.post(finish);
        }
    }

    /** 等待领先影视本地服务就绪，返回端口；超时返回 -1。 */
    private static int waitForTvBox(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            for (int p = PORT_FROM; p <= TVBOX_PORT_TO; p++) {
                if (isTvBoxServer(p)) return p;
            }
            sleep(400L);
        }
        return -1;
    }

    /** 探测领先影视本地服务并下发指定 action，成功返回 null，否则返回错误原因。 */
    private static String switchTvBoxDirect(long timeoutMs, String action, String url) {
        int port = waitForTvBox(timeoutMs);
        if (port <= 0) return "本地服务未就绪";
        for (int attempt = 0; attempt < 3; attempt++) {
            String err = sendTvBoxAction(port, action, url);
            if (err == null) return null;
            sleep(600L);
        }
        return "不支持直连切源";
    }

    /** TVBox 的 / 返回自带 Web 页面，标题可用于与智能影视的 /device JSON 区分。 */
    private static boolean isTvBoxServer(int port) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/").openConnection();
            conn.setConnectTimeout(150);
            conn.setReadTimeout(250);
            conn.setRequestMethod("GET");
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return false;
            String body = readPrefix(conn, 4096);
            drain(conn);
            return body != null && (body.contains("<title>领先影视</title>") || body.contains("<title>TVBox</title>"));
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** POST /action do=<action>&url=...，让领先影视持久化点播或直播配置地址。 */
    private static String sendTvBoxAction(int port, String action, String url) {
        HttpURLConnection conn = null;
        try {
            String body = "do=" + action + "&url=" + URLEncoder.encode(url, "UTF-8");
            conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/action").openConnection();
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(10000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (java.io.OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes("UTF-8"));
            }
            int code = conn.getResponseCode();
            drain(conn);
            if (code != HttpURLConnection.HTTP_OK) return "HTTP " + code;
            return null;
        } catch (Exception e) {
            String m = e.getMessage();
            return m == null ? e.getClass().getSimpleName() : m;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 向领先影视请求当前直播源的真实频道列表，返回 {"channels":[{"g","n"}]}，失败返回 null。 */
    static String fetchLiveChannels(Context ctx) {
        Context app = ctx.getApplicationContext();
        int port = waitForTvBox(1500L);
        boolean launched = false;
        if (port <= 0 && launch(app, TVBOX_PACKAGE)) {
            launched = true;
            port = waitForTvBox(WAIT_TIMEOUT_MS);
        }
        if (port <= 0) return null;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/action").openConnection();
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(25000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (java.io.OutputStream os = conn.getOutputStream()) {
                os.write("do=livechannels".getBytes("UTF-8"));
            }
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            return read(conn);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
            // 只是后台拉起领先影视取频道，取完立刻把桌面带回前台。
            if (launched) {
                Intent back = new Intent(app, MainActivity.class);
                back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                app.startActivity(back);
            }
        }
    }

    /** 从领先影视本地服务拉取播放历史（按最近观看排序），失败返回 null。 */
    static String fetchHistory(Context ctx) {
        Context app = ctx.getApplicationContext();
        int port = waitForTvBox(1500L);
        boolean launched = false;
        if (port <= 0 && launch(app, TVBOX_PACKAGE)) {
            launched = true;
            port = waitForTvBox(WAIT_TIMEOUT_MS);
        }
        if (port <= 0) return null;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/action").openConnection();
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(10000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (java.io.OutputStream os = conn.getOutputStream()) {
                os.write("do=history".getBytes("UTF-8"));
            }
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            return read(conn);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
            // 只是后台拉起领先影视取历史，取完把桌面带回前台。
            if (launched) {
                Intent back = new Intent(app, MainActivity.class);
                back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                app.startActivity(back);
            }
        }
    }

    /** 让领先影视按历史记录打开详情页（沿用上次看到第几集）；返回是否下发成功。 */
    static boolean playHistory(Context ctx, FilmHistory.Entry entry) {
        if (entry == null || entry.id.isEmpty() || entry.key.isEmpty()) return false;
        Context app = ctx.getApplicationContext();
        int port = waitForTvBox(1500L);
        if (port <= 0) {
            if (!launch(app, TVBOX_PACKAGE)) return false;
            port = waitForTvBox(WAIT_TIMEOUT_MS);
        }
        if (port <= 0) return false;
        for (int i = 0; i < 2; i++) {
            HttpURLConnection conn = null;
            try {
                String body = "do=playhistory"
                        + "&key=" + URLEncoder.encode(entry.key, "UTF-8")
                        + "&id=" + URLEncoder.encode(entry.id, "UTF-8")
                        + "&title=" + URLEncoder.encode(entry.name, "UTF-8")
                        + "&picture=" + URLEncoder.encode(entry.pic == null ? "" : entry.pic, "UTF-8");
                conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/action").openConnection();
                conn.setConnectTimeout(2000);
                conn.setReadTimeout(6000);
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (java.io.OutputStream os = conn.getOutputStream()) {
                    os.write(body.getBytes("UTF-8"));
                }
                drain(conn);
                if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) return true;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            sleep(400L);
        }
        return false;
    }

    /** 让领先影视直接播放指定直播频道；返回是否下发成功。 */
    static boolean playLiveChannel(Context ctx, String channel) {
        Context app = ctx.getApplicationContext();
        // 优先直接拉起直播页（带频道名）：TVBox 在后台时无权自行启动 Activity（Android 10+ 后台启动拦截），
        // 由前台桌面显式启动不受限；旧版未导出该页时回退本地服务接口。
        if (isInstalled(app, TVBOX_PACKAGE)) {
            try {
                android.content.Intent intent = new android.content.Intent();
                intent.setClassName(TVBOX_PACKAGE, "com.github.tvbox.osc.ui.activity.LivePlayActivity");
                intent.putExtra("channel", channel);
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(intent);
                return true;
            } catch (Exception notExported) {
                // 继续走本地服务回退
            }
        }
        int port = waitForTvBox(3000L);
        if (port <= 0) {
            if (!launch(ctx.getApplicationContext(), TVBOX_PACKAGE)) return false;
            port = waitForTvBox(WAIT_TIMEOUT_MS);
        }
        if (port <= 0) return false;
        for (int i = 0; i < 2; i++) {
            HttpURLConnection conn = null;
            try {
                String body = "do=playlive&channel=" + URLEncoder.encode(channel, "UTF-8");
                conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/action").openConnection();
                conn.setConnectTimeout(2000);
                conn.setReadTimeout(4000);
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (java.io.OutputStream os = conn.getOutputStream()) {
                    os.write(body.getBytes("UTF-8"));
                }
                drain(conn);
                if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) return true;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            sleep(400L);
        }
        return false;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static boolean isInstalled(Context ctx, String pkg) {
        PackageManager pm = ctx.getPackageManager();
        return pm.getLeanbackLaunchIntentForPackage(pkg) != null || pm.getLaunchIntentForPackage(pkg) != null;
    }

    /** 拉起影视 App（优先 leanback 入口）。返回是否成功拉起。 */
    private static boolean launch(Context ctx, String pkg) {
        PackageManager pm = ctx.getPackageManager();
        Intent open = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (open == null) open = pm.getLaunchIntentForPackage(pkg);
        if (open == null) return false;
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(open);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 轮询智能影视的本地服务端口，直到 /device 回设备 JSON；超时返回 -1。 */
    private static int waitForFilm(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            for (int port = PORT_FROM; port <= PORT_TO; port++) {
                if (isFilmServer(port)) return port;
            }
            try {
                Thread.sleep(400L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return -1;
            }
        }
        return -1;
    }

    /** 智能影视的 /device 回设备 JSON，TVBox 的 /device 回 HTML，不能只看 HTTP 200。 */
    private static boolean isFilmServer(int port) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/device").openConnection();
            conn.setConnectTimeout(150);
            conn.setReadTimeout(250);
            conn.setRequestMethod("GET");
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return false;
            String body = readPrefix(conn, 2048);
            drain(conn);
            return body != null && body.trim().contains("\"uuid\"") && body.contains("\"ip\"");
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 下发 config JSON 触发智能影视的 VodConfig.load()。 */
    private static String sendFilmSwitch(int port, String name, String url) {
        HttpURLConnection conn = null;
        try {
            JSONObject json = new JSONObject();
            json.put("type", 0);
            json.put("name", name);
            json.put("url", url);
            String query = "do=sync&mode=1&type=history&force=false"
                    + "&config=" + URLEncoder.encode(json.toString(), "UTF-8")
                    + "&targets=" + URLEncoder.encode("[]", "UTF-8");
            conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/action?" + query).openConnection();
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(15000);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            String body = read(conn);
            drain(conn);
            if (code != HttpURLConnection.HTTP_OK) return "HTTP " + code;
            // 智能影视成功时回 OK；失败时回错误文本（如源地址不可达）。
            if (body != null && body.trim().equalsIgnoreCase("OK")) return null;
            String text = body == null ? "" : body.trim();
            return text.isEmpty() ? "影视 App 未确认" : text;
        } catch (Exception e) {
            String m = e.getMessage();
            return m == null ? e.getClass().getSimpleName() : m;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String read(HttpURLConnection conn) {
        return readPrefix(conn, Integer.MAX_VALUE);
    }

    private static String readPrefix(HttpURLConnection conn, int limit) {
        try (InputStream is = conn.getInputStream()) {
            byte[] buf = new byte[512];
            StringBuilder sb = new StringBuilder();
            int n;
            while (sb.length() < limit && (n = is.read(buf)) > 0) {
                int take = (int) Math.min(n, limit - sb.length());
                sb.append(new String(buf, 0, take, "UTF-8"));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static void drain(HttpURLConnection conn) {
        try (InputStream es = conn.getErrorStream()) {
            if (es != null) while (es.read() != -1) { /* 丢弃 */ }
        } catch (Exception ignored) {
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
