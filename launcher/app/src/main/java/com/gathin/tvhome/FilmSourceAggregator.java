package com.gathin.tvhome;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 聚合源：把多份 TVBox 点播配置合并成一份，由常驻的 {@link ConfigServer} 托管给影视 App 加载。
 *
 * <p>TVBox 机制上任何时刻只加载一份配置（切源就是整份换掉），做不到多份配置同时激活；
 * 但配置里的站点支持自带 jar/spider，把嗷呜、肥猫等源的站点合并进一份聚合配置后，
 * 全部站点同时可用，综合搜索也一次覆盖所有成员源。单源切换保留不动，聚合源只是源列表里的一个条目。
 *
 * <p>合并规则：
 * <ul>
 *   <li>全局 {@code spider} jar、{@code wallpaper}、{@code parses}、{@code flags}、{@code lives}
 *       取第一个带全局 jar 的成员（下称"主成员"），都没有时取第一个；</li>
 *   <li>其余成员的站点若未自带 {@code jar}，挂上该成员自己的 spider jar（TVBox 支持 per-site jar），
 *       站点解析互不串 jar；主成员的站点靠全局 spider 覆盖，不加 jar 字段；</li>
 *   <li>站点按 key（缺 key 用 名字+接口）去重，先出现的成员优先；</li>
 *   <li>「网盘源」关着（默认）时剔除网盘站点，开着才保留——识别规则见 {@link #isPanSite}。</li>
 * </ul>
 *
 * <p>成员与网盘开关存在 {@link FilmSources} 里；结果写 {@code files/agg_vod.json}，
 * ConfigServer 以 {@link #AGG_PATH} 提供。切换到聚合源时 {@link FilmSourceSwitcher} 会先重新生成，
 * 保证站点列表是最新的。
 */
final class FilmSourceAggregator {

    /** ConfigServer 上聚合配置的路径，聚合源地址 = http://电视IP:端口/agg/vod。 */
    static final String AGG_PATH = "/agg/vod";

    /** logcat 标签：排查成员拉取失败用。 */
    private static final String TAG = "FilmAgg";

    /** 一次聚合的结果：合并好的配置 + 数量统计 + 失败名单 + 一句话摘要。 */
    static final class Report {
        final int members;
        final int loaded;
        final int sitesRaw;
        final int sitesKept;
        final int panBlocked;
        final int dupDropped;
        final List<String> failedNames = new ArrayList<>();
        /** 整体失败的原因（成员为空、一个配置都拉不到、写盘失败等）；null 表示聚合文件已写出。 */
        final String error;
        /** 合并好的配置；error 非 null 时为 null。 */
        final JSONObject merged;

        private Report(int members, int loaded, int sitesRaw, int sitesKept, int panBlocked,
                       int dupDropped, String error, JSONObject merged) {
            this.members = members;
            this.loaded = loaded;
            this.sitesRaw = sitesRaw;
            this.sitesKept = sitesKept;
            this.panBlocked = panBlocked;
            this.dupDropped = dupDropped;
            this.error = error;
            this.merged = merged;
        }

        static Report fail(int members, String error) {
            return new Report(members, 0, 0, 0, 0, 0, error, null);
        }

        /** 给 Toast / 状态行的一句话：几成几败、多少站点、屏蔽了多少网盘站点。 */
        String summary() {
            if (error != null) return "聚合失败：" + error;
            StringBuilder sb = new StringBuilder("聚合 ").append(loaded).append("/").append(members).append(" 个源");
            if (!failedNames.isEmpty()) {
                sb.append("（").append(android.text.TextUtils.join("、", failedNames)).append(" 失败）");
            }
            sb.append("：").append(sitesKept).append(" 个站点");
            if (dupDropped > 0) sb.append("，去重 ").append(dupDropped);
            if (panBlocked > 0) sb.append("，屏蔽网盘 ").append(panBlocked);
            return sb.toString();
        }
    }

    private FilmSourceAggregator() {
    }

    /** 是否是聚合源地址：切换到它之前要先重新生成聚合文件。 */
    static boolean isAggUrl(String url) {
        return url != null && url.contains(AGG_PATH);
    }

    /**
     * 重新生成聚合配置：成员与网盘开关从 {@link FilmSources} 读，结果写 {@link FilmSources#aggFile}。
     * 网络与文件操作，必须在后台线程调用。整体失败时返回带 error 的报告，旧文件保持不动。
     */
    static Report regenerate(Context ctx) {
        List<String[]> members = FilmSources.aggMembers(ctx);
        if (members.isEmpty()) {
            return Report.fail(0, "还没有选择成员源");
        }
        List<String> names = new ArrayList<>();
        List<JSONObject> configs = new ArrayList<>();
        for (String[] member : members) {
            JSONObject config = fetch(member[1]);
            if (config == null) {
                Log.w(TAG, "成员拉取失败: " + member[0] + " " + member[1]);
                continue;   // 单个成员拉不到不拖垮整体，名字进失败名单
            }
            names.add(member[0]);
            configs.add(config);
        }
        if (configs.isEmpty()) {
            Report failed = Report.fail(members.size(), "所有成员源都拉取失败，请检查网络");
            Log.w(TAG, "聚合失败: " + failed.summary());
            return failed;
        }
        boolean blockPan = !FilmSources.allowPan(ctx);
        Report report = merge(members.size(), names, configs, blockPan);
        if (report.error != null) return report;
        if (!write(FilmSources.aggFile(ctx), report.merged)) {
            Log.w(TAG, "写聚合文件失败: " + FilmSources.aggFile(ctx));
            return Report.fail(members.size(), "聚合文件写入失败");
        }
        Log.i(TAG, "聚合完成: " + report.summary() + " -> " + FilmSources.aggFile(ctx).length() + " 字节");
        return report;
    }

    /**
     * 单次请求：HTTP 200 返回响应体（gzip 自动解压）；3xx 时把 Location 写入 {@code redirect[0]}
     * 并返回 null；其它一律返回 null。重定向手动处理，因为 Android 的 HttpURLConnection
     * 不跟 http→https 跨协议跳转，而 TVBox 源的域名轮换几乎都在用。
     */
    private static byte[] fetchOnce(String url, String[] redirect) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(false);
            // 必须用 TVBox 同款 UA：部分源按 UA 分发，非 okhttp UA 会被 302 丢到官网 HTML 页
            // （实机验证：肥猫 okhttp/3.15 给 JSON，其它 UA 落到网页）
            conn.setRequestProperty("User-Agent", "okhttp/3.15");
            // 明确要 gzip：TVBox 源普遍压缩传输，HttpURLConnection 只有在自带头时才自动解压
            conn.setRequestProperty("Accept-Encoding", "gzip");
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == 307 || code == 308) {
                redirect[0] = conn.getHeaderField("Location");
                drain(conn);
                return null;
            }
            if (code != HttpURLConnection.HTTP_OK) {
                Log.i(TAG, "fetchOnce " + url + " -> HTTP " + code);
                drain(conn);
                return null;
            }
            InputStream raw = conn.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = raw.read(buf)) > 0) buffer.write(buf, 0, n);
            drain(conn);
            byte[] bytes = buffer.toByteArray();
            // 有的源不发 Content-Encoding 只压字节，按魔数兜底解
            if (bytes.length > 2 && (bytes[0] & 0xFF) == 0x1F && (bytes[1] & 0xFF) == 0x8B) {
                ByteArrayOutputStream plain = new ByteArrayOutputStream();
                try (java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(
                        new java.io.ByteArrayInputStream(bytes))) {
                    while ((n = gz.read(buf)) > 0) plain.write(buf, 0, n);
                }
                return plain.toByteArray();
            }
            return bytes;
        } catch (Exception e) {
            Log.w(TAG, "fetchOnce 异常 " + url + " -> " + e, e);
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 拉一份 TVBox 配置：手动跟最多 4 次重定向（含跨协议），gzip 自动解压；非 JSON 判成员失败。 */
    private static JSONObject fetch(String url) {
        String current = url;
        for (int hop = 0; hop < 4 && current != null; hop++) {
            String[] redirect = {null};
            byte[] body = fetchOnce(current, redirect);
            if (body != null) {
                try {
                    return new JSONObject(new String(body, StandardCharsets.UTF_8));
                } catch (Exception bad) {
                    // 加密配置或非 JSON：这个成员判失败，记下响应开头方便排查
                    String head = new String(body, 0, Math.min(body.length, 60), StandardCharsets.UTF_8)
                            .replace('\n', ' ');
                    Log.w(TAG, "fetch 非 JSON: " + current + " len=" + body.length + " head=" + head);
                    return null;
                }
            }
            if (redirect[0] == null) return null;
            Log.i(TAG, "fetch 重定向 " + current + " -> " + redirect[0]);
            current = redirect[0].startsWith("http") ? redirect[0] : resolve(current, redirect[0]);
        }
        return null;
    }

    /** 相对 Location 补全：http://a/b/c 上的 d → http://a/b/d，绝对路径 /d → http://a/d。 */
    private static String resolve(String base, String location) {
        int schemeEnd = base.indexOf("://");
        int pathStart = base.indexOf('/', schemeEnd + 3);
        if (location.startsWith("/")) {
            return pathStart < 0 ? base + location : base.substring(0, pathStart) + location;
        }
        return pathStart < 0 ? base + "/" + location : base.substring(0, pathStart + 1) + location;
    }

    /** 网盘站点识别：名称 / 接口 / 扩展 / key 里出现网盘特征词。启发式，漏网的往关键词表里加。 */
    static boolean isPanSite(JSONObject site) {
        Object rawExt = site.opt("ext");
        String ext = rawExt == null ? "" : rawExt.toString();
        String hay = (site.optString("name") + " " + site.optString("api") + " " + ext
                + " " + site.optString("key")).toLowerCase(Locale.ROOT);
        for (String keyword : PAN_KEYWORDS) {
            if (hay.contains(keyword)) return true;
        }
        return false;
    }

    /**
     * 网盘特征词：中文直接匹配；拉丁词只收不易误伤的完整词根——"pan" 单独出现会误中 japan、expansion，
     * "uc" 会误中 buckle 之类，所以只收 "uc网盘" 这类完整组合。匹配时整串已转小写。
     */
    private static final String[] PAN_KEYWORDS = {
            "网盘", "云盘", "夸克", "阿里云", "阿里", "秒传",
            "quark", "aliyun", "alicdn", "pikpak", "123pan", "115.com", "115cdn", "uc网盘", "uc盘",
    };

    /** 纯合并：按成员顺序并站点，返回报告；合并本身出问题时 error 非 null。 */
    private static Report merge(int memberCount, List<String> names, List<JSONObject> configs, boolean blockPan) {
        // 主成员：第一个带全局 jar 的；都没有全局 jar 时取第一个（站点全靠各自 api 解析）。
        int donor = 0;
        for (int i = 0; i < configs.size(); i++) {
            if (!configs.get(i).optString("spider", "").isEmpty()
                    || !configs.get(i).optString("jar", "").isEmpty()) {
                donor = i;
                break;
            }
        }

        JSONObject merged = new JSONObject();
        JSONObject donorConfig = configs.get(donor);
        for (String field : new String[]{"spider", "jar", "wallpaper", "parses", "flags", "lives", "danmu"}) {
            try {
                if (donorConfig.has(field)) merged.put(field, donorConfig.get(field));
            } catch (Exception ignored) {
                // JSONObject.put 只在 key 为 null 时抛，这里的字面量不会
            }
        }

        JSONArray sites = new JSONArray();
        Set<String> seen = new HashSet<>();
        int raw = 0, kept = 0, pan = 0, dup = 0;
        for (int m = 0; m < configs.size(); m++) {
            JSONObject config = configs.get(m);
            JSONArray memberSites = config.optJSONArray("sites");
            if (memberSites == null) continue;
            String memberSpider = config.optString("spider", "");
            for (int i = 0; i < memberSites.length(); i++) {
                JSONObject site = memberSites.optJSONObject(i);
                if (site == null) continue;
                raw++;
                if (blockPan && isPanSite(site)) {
                    pan++;
                    continue;
                }
                String key = site.optString("key", "").trim();
                if (key.isEmpty()) {
                    key = site.optString("name", "").trim() + "|" + site.optString("api", "").trim();
                }
                if (key.isEmpty() || !seen.add(key)) {
                    dup++;
                    continue;
                }
                JSONObject copy;
                try {
                    copy = new JSONObject(site.toString());
                } catch (Exception broken) {
                    dup++;
                    continue;
                }
                // 非主成员的站点挂上自己成员的 jar（TVBox 支持 per-site jar），不蹭主成员的全局 jar。
                if (m != donor && !memberSpider.isEmpty() && !copy.has("jar")) {
                    try {
                        copy.put("jar", memberSpider);
                    } catch (Exception ignored) {
                    }
                }
                sites.put(copy);
                kept++;
            }
        }
        try {
            merged.put("sites", sites);
        } catch (Exception e) {
            return Report.fail(memberCount, "站点列表合并失败");
        }
        return new Report(memberCount, names.size(), raw, kept, pan, dup, null, merged);
    }

    /** 写聚合文件：先写临时文件再改名，断电或并发请求都不会拿到半个 JSON。 */
    private static boolean write(File file, JSONObject merged) {
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(merged.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        // POSIX 的 rename 直接原子替换目标文件；不要先 delete，否则中间会有一个「文件不存在」的窗口，
        // 影视若恰好这时来拉 /agg/vod 就会拿到 404。
        return tmp.renameTo(file);
    }

    private static void drain(HttpURLConnection conn) {
        try (InputStream es = conn.getErrorStream()) {
            if (es != null) while (es.read() != -1) { /* 丢弃 */ }
        } catch (Exception ignored) {
        }
    }
}
