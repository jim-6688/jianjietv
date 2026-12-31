package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 数据源清单：内置源 + 手机扫码加进来的自定义源，以及上传到本机的 py 文件。
 *
 * <p>内置源写在 {@link #BUILT_IN} 里；自定义源存在 {@code film_sources} 的 {@code custom} 键里
 * （和「当前是哪个源」共用一个 SharedPreferences），手机上扫码加的源下次开机还在，电视端也会列出来。
 *
 * <p>手机上传的 .py 本身就是一个配置源：它排在内置源之前，最新上传的那条永远第一，
 * 上传完成时由 {@link ConfigServer} 自动切到它。
 */
final class FilmSources {

    /** 最新上传、要置顶的 py 文件名。 */
    private static final String KEY_PRIORITY_PY = "priority_py";

    /**
     * 内置点播源：{显示名, 配置地址}。顺序即面板里的排列顺序。
     * 前三条是 2026-12-31 从 TVBox 接口清单里筛出的单源，随后是两条多仓（配置内自带仓列表），
     * 最后保留一条曾经实测可用的单源。饭太硬官方地址已稳定返回占位 JPEG，不再列入内置。
     */
    static final String[][] BUILT_IN = {
            {"嗷呜", "https://9763.kstore.vip/aowu.json"},
            {"肥猫", "https://www.ls660.com/TV/feimao.json"},
            {"挺好", "https://ztha.top/TVBox/thdjk.json"},
            {"好月多仓", "http://www.haoyue.website:18080/multi.json"},
            {"游魂多仓", "https://www.iyouhun.com/tv/dc"},
            {"唐三/王二小", "https://9280.kstore.vip/aiwex.json"},
    };

    /**
     * 内置直播源：与点播源分开维护，互不影响。2026-12-31 直播清单实测筛出的五条。
     * 另有 {@link Live4k} 的 4K 超高清清单，由常驻服务提供、在 {@link #allLive} 里置顶。
     */
    static final String[][] LIVE_BUILT_IN = {
            {"王子多情直播", "http://wangziduoqing.cn/yuan/zb.txt"},
            {"8.138.7.223 直播", "http://8.138.7.223/live.txt"},
            {"91直播", "https://91zhibo.net/iptv/live.m3u"},
            {"直播电视", "https://live.zbds.top/tv/iptv4.m3u"},
            {"游魂直播", "https://www.iyouhun.com/tv/zb"},
    };

    private static final String PREFS = "film_sources";
    private static final String KEY_CUSTOM = "custom";
    private static final String KEY_CUSTOM_LIVE = "custom_live";
    /** 聚合源的成员（name+url 数组），与自定义源分开存。 */
    private static final String KEY_AGG_MEMBERS = "agg_members";
    /** 聚合时是否保留网盘站点；默认 false = 自动屏蔽。 */
    private static final String KEY_ALLOW_PAN = "allow_pan";
    /** 聚合配置落盘文件名，ConfigServer 以 /agg/vod 提供。 */
    private static final String AGG_FILE = "agg_vod.json";
    /** py 文件放这里，和 SharedPreferences 分开放，文件选择器/网页下载都能直接看到。 */
    private static final String PY_DIR = "py";

    private FilmSources() {
    }

    /**
     * 全部源：聚合源（生成过就置顶）→ 上传的 py（最新在上）→ 内置源 → 扫码加的自定义源。
     * py 的地址由常驻的 {@link ConfigServer} 提供；没连局域网时拿不到地址，就先不列出来。
     */
    static List<String[]> all(Context ctx) {
        String priority = priorityPy(ctx);
        List<String[]> py = new ArrayList<>();
        for (File file : pyFiles(ctx)) {
            String[] source = pySource(ctx, file);
            if (source == null) continue;
            if (file.getName().equals(priority)) py.add(0, source);   // 最新上传的置顶
            else py.add(source);
        }
        List<String[]> list = order(py, new ArrayList<>(Arrays.asList(BUILT_IN)), custom(ctx));
        // 聚合源置顶：生成过（文件在）且常驻服务在跑才有地址，否则列一个 404 的条目没有意义。
        String agg = ConfigServer.aggUrl();
        if (agg != null && aggFile(ctx).isFile()) addUnique(list, new String[]{"聚合源", agg});
        return list;
    }

    /** 纯合并：py → 内置 → 自定义，按地址去重。抽出来方便 JVM 单测锁住优先级。 */
    static List<String[]> order(List<String[]> py, List<String[]> builtIn, List<String[]> customs) {
        List<String[]> list = new ArrayList<>();
        for (String[] source : py) addUnique(list, source);
        for (String[] source : builtIn) addUnique(list, source);
        for (String[] source : customs) addUnique(list, source);
        return list;
    }

    private static void addUnique(List<String[]> list, String[] source) {
        if (source == null) return;
        for (String[] known : list) if (known[1].equals(source[1])) return;
        list.add(source);
    }

    /** 全部直播源：4K 超高清（置顶）→ 内置直播源 → 单独维护的自定义直播源（不含点播 py）。 */
    static List<String[]> allLive(Context ctx) {
        List<String[]> list = order(new ArrayList<>(), new ArrayList<>(Arrays.asList(LIVE_BUILT_IN)),
                customLive(ctx));
        // 4K 清单由常驻服务提供，服务没起来时拿不到地址，就不列出来，避免给出一个 404 的条目。
        String live4k = Live4k.url();
        if (live4k != null) list.add(0, new String[]{Live4k.NAME, live4k});
        return list;
    }

    /** 扫码加进来的自定义点播源，顺序即添加顺序。 */
    static List<String[]> custom(Context ctx) {
        return readCustom(ctx, KEY_CUSTOM);
    }

    /** 单独维护的自定义直播源，顺序即添加顺序。 */
    static List<String[]> customLive(Context ctx) {
        return readCustom(ctx, KEY_CUSTOM_LIVE);
    }

    private static List<String[]> readCustom(Context ctx, String key) {
        List<String[]> list = new ArrayList<>();
        String raw = prefs(ctx).getString(key, null);
        if (raw == null || raw.isEmpty()) return list;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                String url = o.optString("url", "").trim();
                if (url.isEmpty()) continue;
                String name = o.optString("name", "").trim();
                list.add(new String[]{name.isEmpty() ? hostOf(url) : name, url});
            }
        } catch (Exception ignored) {
            // 存坏了就当没有，不影响内置源
        }
        return list;
    }

    /** 加一条自定义点播源；同一个地址只留一条，返回是否新增成功。 */
    static boolean addCustom(Context ctx, String name, String url) {
        return addCustom(ctx, KEY_CUSTOM, name, url);
    }

    /** 加一条自定义直播源；与点播源分开存储，互不覆盖。 */
    static boolean addLiveCustom(Context ctx, String name, String url) {
        return addCustom(ctx, KEY_CUSTOM_LIVE, name, url);
    }

    private static boolean addCustom(Context ctx, String key, String name, String url) {
        String clean = url == null ? "" : url.trim();
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return false;
        List<String[]> list = readCustom(ctx, key);
        for (String[] known : list) {
            if (known[1].equals(clean)) return false;
        }
        String label = name == null ? "" : name.trim();
        list.add(new String[]{label.isEmpty() ? hostOf(clean) : label, clean});
        saveCustom(ctx, key, list);
        return true;
    }

    private static void saveCustom(Context ctx, String key, List<String[]> list) {
        JSONArray array = new JSONArray();
        for (String[] source : list) {
            JSONObject o = new JSONObject();
            try {
                o.put("name", source[0]);
                o.put("url", source[1]);
                array.put(o);
            } catch (Exception ignored) {
                // JSONObject.put 只在 key 为 null 时抛，这里不会走到
            }
        }
        prefs(ctx).edit().putString(key, array.toString()).apply();
    }

    /** 从地址里取主机名当默认名字：http://foo.bar/tv → foo.bar。 */
    static String hostOf(String url) {
        String s = url == null ? "" : url.trim();
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        int colon = s.indexOf(':');
        if (colon >= 0) s = s.substring(0, colon);
        return s.isEmpty() ? "自定义源" : s;
    }

    // ---- 聚合源 ---------------------------------------------------------------------------

    /** 聚合配置落盘位置；存在即代表生成过，ConfigServer 的 /agg/vod 服务它。 */
    static File aggFile(Context ctx) {
        return new File(ctx.getFilesDir(), AGG_FILE);
    }

    /** 聚合成员（内置 + 自定义点播源里选的），顺序即合并顺序。 */
    static List<String[]> aggMembers(Context ctx) {
        return readCustom(ctx, KEY_AGG_MEMBERS);
    }

    /** 保存聚合成员；只收 http/https 地址，返回是否保存成功。 */
    static boolean setAggMembers(Context ctx, List<String[]> members) {
        List<String[]> clean = new ArrayList<>();
        for (String[] member : members) {
            if (member == null || member.length < 2) continue;
            String url = member[1] == null ? "" : member[1].trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue;
            String name = member[0] == null ? "" : member[0].trim();
            clean.add(new String[]{name.isEmpty() ? hostOf(url) : name, url});
        }
        if (clean.isEmpty()) return false;
        saveCustom(ctx, KEY_AGG_MEMBERS, clean);
        return true;
    }

    /** 聚合时是否保留网盘站点；默认 false = 自动屏蔽。 */
    static boolean allowPan(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ALLOW_PAN, false);
    }

    static void setAllowPan(Context ctx, boolean allow) {
        prefs(ctx).edit().putBoolean(KEY_ALLOW_PAN, allow).apply();
    }

    // ---- 上传的 py ---------------------------------------------------------------------------

    /** 最新上传并置顶的 py 文件名；文件已经被删掉就当没有。 */
    static String priorityPy(Context ctx) {
        String name = prefs(ctx).getString(KEY_PRIORITY_PY, null);
        return name == null || !new File(pyDir(ctx), name).isFile() ? null : name;
    }

    /** 记下这次上传的文件，让它成为源列表里的最高优先级。 */
    static void setPriorityPy(Context ctx, String name) {
        prefs(ctx).edit().putString(KEY_PRIORITY_PY, name).apply();
    }

    /** 显示名：去掉 .py 后缀，前面加「本机 py」以便和内置源区分。 */
    static String pyLabel(String fileName) {
        String name = fileName == null ? "" : fileName;
        if (name.toLowerCase(Locale.ROOT).endsWith(".py")) name = name.substring(0, name.length() - 3);
        return "本机 py · " + (name.isEmpty() ? "source" : name);
    }

    /** py 作为配置源：名字 + 常驻服务的局域网地址；没地址时返回 null。 */
    static String[] pySource(Context ctx, File file) {
        String url = ConfigServer.pyUrl(file.getName());
        return url == null ? null : new String[]{pyLabel(file.getName()), url};
    }

    static File pyDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), PY_DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) return dir;
        return dir;
    }

    /** 已上传的 py，按名字排序。 */
    static List<File> pyFiles(Context ctx) {
        File[] files = pyDir(ctx).listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".py"));
        List<File> list = files == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(files));
        list.sort((x, y) -> x.getName().compareToIgnoreCase(y.getName()));
        return list;
    }

    /** 手机网页上看这条 py 的地址：http://电视IP:端口/py/名字.py。 */
    static String pyUrl(String host, int port, String name) {
        return "http://" + host + ":" + port + "/py/" + encode(name);
    }

    /** 存一个上传上来的 py，名字只留安全字符，重名自动加 -2、-3。 */
    static File savePy(Context ctx, String name, byte[] data) {
        String clean = safeName(name);
        File dir = pyDir(ctx);
        File file = new File(dir, clean);
        for (int i = 2; file.exists(); i++) {
            file = new File(dir, clean + "-" + i + ".py");
        }
        try {
            try (java.io.OutputStream out = new java.io.FileOutputStream(file)) {
                out.write(data);
            }
            return file;
        } catch (Exception e) {
            return null;
        }
    }

    /** 只留字母数字、点、横线、下划线和中文，去掉路径分隔符与其它符号。 */
    private static String safeName(String name) {
        String base = name == null ? "" : name.trim();
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0) base = base.substring(slash + 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            boolean ok = Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_'
                    || (c >= 0x4E00 && c <= 0x9FFF);
            sb.append(ok ? c : '_');
        }
        String clean = sb.toString();
        if (clean.isEmpty() || clean.equals("_")) clean = "source";
        if (!clean.toLowerCase(Locale.ROOT).endsWith(".py")) clean = clean + ".py";
        return clean;
    }

    static String encode(String text) {
        try {
            return URLEncoder.encode(text, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return text;
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
