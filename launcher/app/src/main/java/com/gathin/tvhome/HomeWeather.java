package com.gathin.tvhome;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 领先桌面首页天气：免 Key 的 itboy 天气接口，一次请求同时拿到实况、湿度、空气质量、风力与 3 天预报。
 * 同一城市编码写入本应用 files/weather.txt（默认大名 101091005），无需用户选择。
 *
 * <p>解析结果落盘到 files/weather_report.json，冷启动先读缓存立即可见，
 * 断网或接口异常时由调用方继续展示上次数据而不清空卡片。所有联网都在后台线程完成。</p>
 */
final class HomeWeather {
    private static final String TAG = "HomeWeather";
    private static final String DEFAULT_CITY = "101091005";
    private static final String CACHE_FILE = "weather_report.json";
    private static final long TIMEOUT_MS = 8_000;
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    private HomeWeather() { }

    /** 一次请求解析出的完整天气数据，供首页天气卡与天气主题共用。 */
    static final class Report {
        final String city;
        final String parent;
        final String updated;
        final int temp;
        final String condition;
        final String glyph;
        final String humidity;
        final String quality;
        final String wind;
        final String aqi;
        final List<Day> days;

        Report(String city, String parent, String updated, int temp, String condition, String glyph,
               String humidity, String quality, String wind, String aqi, List<Day> days) {
            this.city = city;
            this.parent = parent;
            this.updated = updated;
            this.temp = temp;
            this.condition = condition;
            this.glyph = glyph;
            this.humidity = humidity;
            this.quality = quality;
            this.wind = wind;
            this.aqi = aqi;
            this.days = days;
        }

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                o.put("city", city);
                o.put("parent", parent);
                o.put("updated", updated);
                o.put("temp", temp);
                o.put("condition", condition);
                o.put("humidity", humidity);
                o.put("quality", quality);
                o.put("wind", wind);
                o.put("aqi", aqi);
                JSONArray arr = new JSONArray();
                for (Day d : days) {
                    JSONObject day = new JSONObject();
                    day.put("label", d.label);
                    day.put("condition", d.condition);
                    day.put("glyph", d.glyph);
                    day.put("hi", d.hi);
                    day.put("lo", d.lo);
                    arr.put(day);
                }
                o.put("days", arr);
            } catch (Exception ignored) { }
            return o;
        }

        static Report fromJson(JSONObject o) {
            if (o == null) return null;
            try {
                JSONArray arr = o.optJSONArray("days");
                List<Day> days = new ArrayList<>();
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    JSONObject d = arr.optJSONObject(i);
                    if (d == null) continue;
                    days.add(new Day(d.optString("label", ""), d.optString("condition", ""),
                            d.optString("glyph", ""), d.optString("hi", ""), d.optString("lo", "")));
                }
                if (days.isEmpty()) return null;
                String condition = o.optString("condition", "");
                return new Report(o.optString("city", ""), o.optString("parent", ""),
                        o.optString("updated", ""), o.optInt("temp", 0),
                        condition, glyphCn(condition), o.optString("humidity", ""),
                        o.optString("quality", ""), o.optString("wind", ""),
                        o.optString("aqi", ""), days);
            } catch (Exception e) {
                return null;
            }
        }
    }

    /** 3 天预报里的一天：标签、天气文字、图标、最高温与最低温。 */
    static final class Day {
        final String label;
        final String condition;
        final String glyph;
        final String hi;
        final String lo;

        Day(String label, String condition, String glyph, String hi, String lo) {
            this.label = label;
            this.condition = condition;
            this.glyph = glyph;
            this.hi = hi;
            this.lo = lo;
        }

        /** "今天  ☀ 晴  7°/−4°"，首页 3 天预报每行一个。 */
        String line() {
            StringBuilder sb = new StringBuilder(label).append("  ").append(glyph);
            if (!condition.isEmpty()) sb.append(' ').append(condition);
            return sb.append("  ").append(hi).append('°').append('/').append(lo).append('°').toString();
        }
    }

    /** 读取本应用 files/weather.txt 里的城市编码；缺失或无效时自动写回默认城市码。 */
    static String readCity(Context context) {
        File f = new File(context.getExternalFilesDir(null), "weather.txt");
        try {
            if (!f.exists()) {
                File dir = f.getParentFile();
                if (dir != null) dir.mkdirs();
                try (FileWriter w = new FileWriter(f)) {
                    w.write(DEFAULT_CITY);
                }
                return DEFAULT_CITY;
            }
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line = r.readLine();
                if (line != null) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length > 0 && parts[0].matches("\\d{6,12}")) return parts[0];
                }
            }
            try (FileWriter w = new FileWriter(f)) {
                w.write(DEFAULT_CITY);
            }
            return DEFAULT_CITY;
        } catch (Exception e) {
            return DEFAULT_CITY;
        }
    }

    /** 磁盘缓存：冷启动立即渲染，断网时保留上次实况。 */
    static Report cached(Context context) {
        File f = new File(context.getExternalFilesDir(null), CACHE_FILE);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            for (String line; (line = r.readLine()) != null; ) sb.append(line);
            return Report.fromJson(new JSONObject(sb.toString()));
        } catch (Exception e) {
            return null;
        }
    }

    /** 单次请求抓实况 + 3 天预报，成功后刷新缓存；失败返回 null，由调用方回退到 cached()。 */
    static Report fetch(Context context) {
        String id = readCity(context);
        try {
            JSONObject root = new JSONObject(get("http://t.weather.itboy.net/api/weather/city/" + id));
            JSONObject data = root.getJSONObject("data");
            Object raw = data.opt("wendu");
            if (raw == null) throw new org.json.JSONException("no wendu");
            int temp = (int) Math.round(Double.parseDouble(String.valueOf(raw).trim()));
            JSONObject cityInfo = root.optJSONObject("cityInfo");
            String city = cityInfo != null ? cityInfo.optString("city", "") : "";
            String parent = cityInfo != null ? cityInfo.optString("parent", "") : "";
            String updated = cityInfo != null ? cityInfo.optString("updateTime", "") : "";
            JSONArray arr = data.optJSONArray("forecast");
            String condition = arr != null && arr.length() > 0 ? arr.getJSONObject(0).optString("type", "") : "";
            String[] when = {"今天", "明天", "后天"};
            List<Day> days = new ArrayList<>();
            for (int i = 0; arr != null && i < Math.min(when.length, arr.length()); i++) {
                JSONObject d = arr.getJSONObject(i);
                String type = d.optString("type", "");
                days.add(new Day(when[i], type, glyphCn(type),
                        num(d.optString("high", "")), num(d.optString("low", ""))));
            }
            if (days.isEmpty()) return null;
            JSONObject today = arr.getJSONObject(0);
            String wind = join(today.optString("fx", ""), today.optString("fl", ""));
            Report report = new Report(city, parent, updated, temp, condition, glyphCn(condition),
                    clean(data.optString("shidu", "")), clean(data.optString("quality", "")),
                    wind, num(data.optString("pm25", "")), days);
            saveCache(context, report);
            return report;
        } catch (Exception e) {
            Log.w(TAG, "fetch() failed for city " + id + ": " + e);
            return null;
        }
    }

    private static void saveCache(Context context, Report report) {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) return;
        File tmp = new File(dir, CACHE_FILE + ".tmp");
        File dest = new File(dir, CACHE_FILE);
        try (FileWriter w = new FileWriter(tmp)) {
            w.write(report.json().toString());
        } catch (Exception ignored) {
            return;
        }
        tmp.renameTo(dest);
    }

    private static String join(String a, String b) {
        String aa = clean(a), bb = clean(b);
        if (aa.isEmpty()) return bb;
        return bb.isEmpty() ? aa : aa + " " + bb;
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }

    /** "高温 14℃" → "14"，"低温 -3℃" → "−3"，取不到数字返回 "--"。 */
    private static String num(String s) {
        if (s == null) return "--";
        String digits = s.replaceAll("[^0-9.-]", "");
        int dot = digits.indexOf('.');
        if (dot > 0) digits = digits.substring(0, dot);
        if (digits.isEmpty() || digits.equals("-")) return "--";
        return digits.startsWith("-") ? "−" + digits.substring(1) : digits;
    }

    /**
     * 天气文字 → 图标。统一带上 U+FE0F 变体选择符，让系统用彩色 emoji 字体渲染：
     * 一是真的彩色，二是 emoji 的字宽方正，不会像文本符号那样笔画压到旁边的温度上。
     */
    static String glyphCn(String text) {
        if (text == null || text.isEmpty()) return "☁\uFE0F";
        String t = text.replace("转", " ").trim().split("\\s+")[0];
        if (t.contains("晴")) return "☀\uFE0F";
        if (t.contains("多云") || t.contains("少云")) return "⛅\uFE0F";
        if (t.contains("阴")) return "☁\uFE0F";
        if (t.contains("雷")) return "⚡\uFE0F";
        if (t.contains("雪") || t.contains("冰")) return "❄\uFE0F";
        if (t.contains("雨")) return "🌧\uFE0F";
        if (t.contains("雾") || t.contains("霾") || t.contains("沙") || t.contains("尘")) return "☁\uFE0F";
        return "☁\uFE0F";
    }

    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout((int) TIMEOUT_MS);
        c.setReadTimeout((int) TIMEOUT_MS);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Referer", "http://www.weather.com.cn/");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) != -1; ) {
                out.write(buf, 0, n);
                if (out.size() > 64 * 1024) throw new IOException("reply too large");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }
}
