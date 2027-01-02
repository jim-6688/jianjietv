package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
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
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bing daily wallpaper source, from the public Bing wallpaper archive maintained by YanGN:
 * {@code https://github.com/ygnstudio/bing_wallpaper_archive}. The archive is generated from
 * Bing's HPImageArchive (zh-CN) and stores one {@code data/YYYY.json} per year with the original
 * {@code www.bing.com/th?id=..._1920x1080.jpg} links plus title, copyright, category and colour.
 *
 * <p>Unlike an image directory crawl, the launcher reads at most two year manifests, picks a small
 * random window of entries, and runs the same {@link WallpaperFilter} screening as every other
 * online source. Images land in {@code <external-files>/bingwallpapers/} for {@link WallpaperPlayer}
 * to rotate, and the local cache also acts as the fallback when Apple stills are unreachable.</p>
 */
final class WallpaperBing {
    /** On-TV switch stored in the launcher settings SharedPreferences. */
    static final String PREF_KEY = "wallpaper_bing";
    /** Old 360 switch name, honoured once so an existing opt-in is not silently lost. */
    private static final String LEGACY_KEY = "wallpaper_360";
    private static final String TAG = "TvHome.WallpaperBing";
    /** Archive year manifests, in order of preference; all are public and need no key. */
    private static final String[] MANIFEST_PREFIXES = {
            "https://raw.githubusercontent.com/ygnstudio/bing_wallpaper_archive/main/data/",
            "https://ygn-bing-wallpaper.pages.dev/data/",
            "https://yangn-st.github.io/bing_wallpaper_archive/data/"
    };
    private static final String BING_HOST = "www.bing.com";
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36";
    /** Keep at least this many pictures on disk; the rotation looks better with a fuller set. */
    private static final int MIN = 24;
    /** Refresh the collection when the newest picture is older than this (also caps bandwidth). */
    private static final long STALE_MS = 6L * 60 * 60 * 1000;
    /** Upper bound on pictures kept on disk; the oldest are dropped once a manual refresh goes past it. */
    private static final int MAX_KEPT = 60;
    /** Upper bound on candidate entries screened per acquisition pass. */
    private static final int CANDIDATE_WINDOW = 120;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Random random = new Random();

    private WallpaperBing() { }

    /** The local Bing collection folder, or null when external storage is unavailable. */
    static File dir(Context ctx) {
        File base = Config.dir(ctx);
        return base == null ? null : new File(base, "bingwallpapers");
    }

    /** Whether the on-TV Bing wallpaper switch is on (or the old 360 switch was on). */
    static boolean enabled(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
        if (prefs.contains(PREF_KEY)) return prefs.getBoolean(PREF_KEY, false);
        return prefs.getBoolean(LEGACY_KEY, false);
    }

    /** The local Bing images ready to show, using the same filter as the theme's wallpapers folder. */
    static List<File> files(Context ctx) {
        File d = dir(ctx);
        return d == null ? new ArrayList<>() : WallpaperRotation.images(d);
    }

    /**
     * Downloads more Bing wallpapers when the local set is missing, smaller than {@link #MIN}, or stale.
     * Safe to call from the UI thread: the network work runs on a background thread.
     */
    static void fetchIfNeeded(Context ctx) {
        if (!enabled(ctx)) return;
        worker.execute(() -> fetchSync(ctx));
    }

    /** 手动「刷新壁纸」：忽略节流，立刻再抓一批新图，并清掉过老的，保持总量可控。 */
    static void refreshNow(Context ctx) {
        if (!enabled(ctx)) return;
        worker.execute(() -> fetchFresh(ctx));
    }

    /** Warm the local Bing cache so it can act as a fallback wallpaper when Apple stills are unavailable. */
    static void warmCache(Context ctx) {
        worker.execute(() -> fetchSync(ctx));
    }

    private static void fetchFresh(Context ctx) {
        acquire(ctx, true);
    }

    /** Blocking download: top the collection up to {@link #MIN} and refresh anything older than {@link #STALE_MS}. */
    static void fetchSync(Context ctx) {
        acquire(ctx, false);
    }

    private static void acquire(Context ctx, boolean manual) {
        File d = dir(ctx);
        if (d == null) return;
        List<File> have = WallpaperRotation.images(d);
        long now = System.currentTimeMillis();
        long staleAfter = staleAfter(ctx);
        boolean stale = have.isEmpty();
        if (!stale) {
            long newest = 0;
            for (File f : have) newest = Math.max(newest, f.lastModified());
            stale = (now - newest) > staleAfter;
        }
        if (!manual && !stale && have.size() >= MIN) return;
        // 到了间隔就真的换一批：图库已经满了的话先让出最旧的几张，否则「每小时抓一次」一张也进不来。
        if (stale && have.size() >= MIN + 10) {
            trimOldest(have, MIN);
            have = WallpaperRotation.images(d);
        }
        try {
            List<WallpaperFilter.Entry> raw = archiveEntries();
            if (raw.isEmpty()) {
                Log.w(TAG, "Bing archive returned no entries");
                return;
            }
            d.mkdirs();
            WallpaperFilter.Rules rules = Config.load(ctx).wallpaperFilter.trusting(BING_HOST);
            List<WallpaperFilter.Entry> allowed = WallpaperFilter.candidatesWithWeatherFallback(raw, rules, true);
            Set<String> known = WallpaperFilter.seen(d);
            long stamp = now % 100000;
            int added = 0;
            for (WallpaperFilter.Entry e : allowed) {
                if (added >= rules.limit) break;  // 每次新增不超过设置的条数上限
                String key = WallpaperFilter.key(e.url);
                if (known.contains(key)) continue;
                File dest = new File(d, String.format("bing_%d_%d.jpg", stamp, added));
                if (!download(e.url, dest, rules)) continue;
                WallpaperFilter.remember(d, e.url);
                known.add(key);
                added++;
            }
            trim(d);
            Log.i(TAG, "Bing " + (manual ? "manual refresh" : "fetch") + " added " + added
                    + " / " + allowed.size() + " allowed, on disk " + WallpaperRotation.images(d).size());
        } catch (Exception e) {
            Log.w(TAG, "Bing wallpaper fetch failed: " + e.getMessage());
        }
    }

    /** 超过 {@link #MAX_KEPT} 张就删最旧的，避免手动刷新几次就把存储堆满。 */
    private static void trim(File dir) {
        List<File> all = WallpaperRotation.images(dir);
        if (all.size() <= MAX_KEPT) return;
        List<File> byAge = new ArrayList<>(all);
        byAge.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < byAge.size() - MAX_KEPT; i++) byAge.get(i).delete();
    }

    private static void trimOldest(List<File> have, int keep) {
        List<File> byAge = new ArrayList<>(have);
        byAge.sort((x, y) -> Long.compare(x.lastModified(), y.lastModified()));
        for (int i = 0; i < Math.min(10, byAge.size() - keep); i++) byAge.get(i).delete();
    }

    /**
     * How old the newest picture may get before another batch is fetched: the on-TV rotation interval when one is
     * chosen (1 hour → hourly, 1 day → daily), so「自动获取」follows the same rhythm as the rotation itself.
     * Following the theme keeps the 6-hour throttle; a short theme interval is floored at an hour so the archive
     * is never hammered.
     */
    private static long staleAfter(Context ctx) {
        int minutes;
        try {
            minutes = Config.load(ctx).wallpaperRotationMinutes;
        } catch (RuntimeException e) {
            minutes = 0;
        }
        if (minutes < 60) return STALE_MS;
        return Math.min(minutes * 60_000L, 24L * 60 * 60 * 1000);
    }

    /** Reads this year's and last year's archive manifests, then picks a shuffled candidate window. */
    private static List<WallpaperFilter.Entry> archiveEntries() {
        int year = Calendar.getInstance().get(Calendar.YEAR);
        List<WallpaperFilter.Entry> all = new ArrayList<>();
        for (int y = year; y >= year - 1; y--) {
            JSONArray arr = yearManifest(y);
            if (arr == null) continue;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                String url = item.optString("url", "").trim();
                String urlbase = item.optString("urlbase", "").trim();
                if (url.isEmpty() && !urlbase.isEmpty()) url = BING_HOST + urlbase + "_1920x1080.jpg";
                if (url.isEmpty()) continue;
                StringBuilder meta = new StringBuilder();
                String[] keys = {"date", "title", "copyright", "category", "color"};
                for (String k : keys) {
                    Object v = item.opt(k);
                    if (v != null) meta.append(' ').append(v);
                }
                all.add(new WallpaperFilter.Entry(url, meta.toString()));
            }
        }
        if (all.isEmpty()) return all;
        Collections.shuffle(all, random);
        return all.subList(0, Math.min(CANDIDATE_WINDOW, all.size()));
    }

    private static JSONArray yearManifest(int year) {
        String name = year + ".json";
        for (String prefix : MANIFEST_PREFIXES) {
            try {
                String text = getText(prefix + name);
                if (text == null || text.isEmpty()) continue;
                JSONArray arr = new JSONArray(text);
                if (arr.length() > 0) return arr;
            } catch (Exception e) {
                Log.w(TAG, "cannot parse Bing archive " + prefix + name + ": " + e.getMessage());
            }
        }
        return null;
    }

    private static String getText(String urlString) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("User-Agent", UA);
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(20_000);
            conn.setInstanceFollowRedirects(true);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            try (InputStream in = conn.getInputStream()) {
                byte[] bytes = readAll(in);
                return bytes.length == 0 ? null : new String(bytes, StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            Log.w(TAG, "Bing archive request failed " + urlString + ": " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean download(String url, File dest, WallpaperFilter.Rules rules) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", "https://www.bing.com/");
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(30_000);
            conn.setInstanceFollowRedirects(true);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return false;
            byte[] bytes = readAll(conn.getInputStream());
            if (!WallpaperFilter.imageAccepted(bytes, rules)) return false;
            File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(bytes);
            }
            if (!tmp.renameTo(dest)) {
                tmp.delete();
                return false;
            }
            return true;
        } catch (Exception e) {
            File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
            tmp.delete();
            Log.w(TAG, "Bing download failed " + url + ": " + e.getMessage());
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }
}
