package com.gathin.tvhome;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Apple still-wallpaper source (option 1 from the wallpaper discussion): a manifest of remote Apple desktop
 * picture URLs is downloaded onto local storage at runtime and rotated by {@link WallpaperPlayer}, exactly like
 * {@link WallpaperBing} does for Bing's daily pictures. The manifest either ships with the app (assets/apple_stills.json,
 * a curated set of Apple's macOS landscape wallpapers) or is a remote JSON the TV fetches at runtime, so the
 * same "online picture directory" idea copies over cleanly. Bing stays the fallback (WallpaperBing) when this
 * collection is empty or unreachable.
 *
 * <p>The collection lives in {@code <external-files>/applestills/} and is read with the same filter as the
 * theme's {@code wallpapers/} folder, so the existing rotation, dimming and caption code applies.</p>
 */
final class WallpaperStills {
    /** Built-in manifest name: the bundled Apple macOS still-wallpaper list. */
    static final String MANIFEST_APPLE = "apple";
    private static final String TAG = "TvHome.WallpaperStills";
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    /** Keep at most this many pictures on disk. */
    private static final int MAX_KEEP = 40;

    private WallpaperStills() { }

    /** The local Apple still-wallpaper folder, or null when external storage is unavailable. */
    static File dir(Context ctx) {
        File base = Config.dir(ctx);
        return base == null ? null : new File(base, "applestills");
    }

    /** The local Apple still images ready to show, using the same filter as the theme's wallpapers folder. */
    static List<File> files(Context ctx) {
        File d = dir(ctx);
        return d == null ? new ArrayList<>() : WallpaperRotation.images(d);
    }

    /** Filtered URLs named by the manifest: the built-in Apple list, an assets file, or empty until a remote one is fetched. */
    static List<String> urls(Context ctx, String manifest) {
        List<WallpaperFilter.Entry> entries = entries(ctx, manifest);
        return entries.isEmpty() ? Collections.emptyList()
                : WallpaperFilter.stills(entries, rules(ctx));
    }

    static WallpaperFilter.Rules rules(Context ctx) {
        Config cfg = Config.load(ctx);
        WallpaperFilter.Rules base = cfg.wallpaperFilter;
        String kw = cfg.weatherWallpaperLink
                ? WeatherPalette.of(ctx, WeatherPalette.savedCondition(ctx), cfg.weatherPalette).keyword : null;
        return base.withWeatherKeyword(kw);
    }

    private static List<WallpaperFilter.Entry> entries(Context ctx, String manifest) {
        if (manifest == null || manifest.isEmpty() || MANIFEST_APPLE.equals(manifest)) {
            return fromAssets(ctx, "apple_stills.json");
        }
        if (isRemote(manifest)) return Collections.emptyList();
        return fromAssets(ctx, manifest);
    }

    static boolean isRemote(String manifest) {
        return manifest != null && (manifest.startsWith("http://") || manifest.startsWith("https://"));
    }

    /** Downloads the manifest's pictures onto local storage when the local set is missing or short. Safe from the UI thread. */
    static void fetchIfNeeded(Context ctx, String manifest) {
        fetchIfNeeded(ctx, manifest, null);
    }

    /** As {@link #fetchIfNeeded(Context, String)} plus a UI-thread callback once the (possibly empty) fetch ends. */
    static void fetchIfNeeded(Context ctx, String manifest, Runnable onDone) {
        worker.execute(() -> {
            fetchSync(ctx, manifest);
            if (onDone != null) new Handler(Looper.getMainLooper()).post(onDone);
        });
    }

    /** 本地已有足够图片且未到获取周期时不重复联网；获取节奏跟随轮换间隔。 */
    private static long staleAfter(Context ctx) {
        int minutes;
        try {
            minutes = Config.load(ctx).wallpaperRotationMinutes;
        } catch (RuntimeException e) {
            minutes = 0;
        }
        if (minutes < 60) return 6L * 60 * 60 * 1000;
        return Math.min(minutes * 60_000L, 24L * 60 * 60 * 1000);
    }

    private static void fetchSync(Context ctx, String manifest) {
        File d = dir(ctx);
        if (d == null) return;
        List<File> have = WallpaperRotation.images(d);
        String stampKey = "stills_fetch_" + WallpaperFilter.key(manifest == null ? MANIFEST_APPLE : manifest);
        android.content.SharedPreferences prefs =
                ctx.getSharedPreferences("wallpaper_acquire", Context.MODE_PRIVATE);
        long last = prefs.getLong(stampKey, 0);
        // 少于 6 张（首次或空缓存）立即补；否则按轮换节奏获取，不因每次回到桌面就狂抓。
        if (have.size() >= 6 && last > 0 && System.currentTimeMillis() - last < staleAfter(ctx)) return;
        List<WallpaperFilter.Entry> entries = isRemote(manifest) ? fromUrl(manifest) : entries(ctx, manifest);
        if (entries.isEmpty()) return;
        WallpaperFilter.Rules rules = rules(ctx);
        List<WallpaperFilter.Entry> allowed = WallpaperFilter.candidatesWithWeatherFallback(entries, rules, true);
        d.mkdirs();
        java.util.Set<String> known = WallpaperFilter.seen(d);
        // Upgrade from caches created before acquisition filtering: seed the URL ledger from the
        // pictures already on disk rather than downloading a second copy of the same manifest.
        if (!new File(d, "fetched_urls.txt").exists() && have.size() >= rules.limit) {
            for (WallpaperFilter.Entry e : allowed) {
                known.add(WallpaperFilter.key(e.url));
                if (known.size() >= have.size()) break;
            }
            WallpaperFilter.persist(d, known);
        }
        int added = 0;
        int index = 0;
        for (WallpaperFilter.Entry e : allowed) {
            if (added >= rules.limit) break;
            String url = e.url;
            String key = WallpaperFilter.key(url);
            if (known.contains(key)) continue;
            File dest = new File(d, String.format("apple_%05d.jpg", index++));
            while (dest.exists() && dest.length() > 0) {
                dest = new File(d, String.format("apple_%05d.jpg", index++));
            }
            if (!download(url, dest, rules)) continue;
            // 成功了才记入账本：临时断网时下一轮还能重试同一条。
            WallpaperFilter.remember(d, url);
            known.add(key);
            added++;
        }
        prefs.edit().putLong(stampKey, System.currentTimeMillis()).apply();
        trim(d);
        Log.i(TAG, "stills filter: " + added + " new / " + allowed.size() + " allowed / "
                + entries.size() + " candidates, limit " + rules.limit + ", on disk "
                + WallpaperRotation.images(d).size());
    }

    /** Drop the oldest beyond {@link #MAX_KEEP} so repeated refreshes never fill storage. */
    private static void trim(File dir) {
        List<File> all = WallpaperRotation.images(dir);
        if (all.size() <= MAX_KEEP) return;
        List<File> byAge = new ArrayList<>(all);
        byAge.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < byAge.size() - MAX_KEEP; i++) byAge.get(i).delete();
    }

    private static List<WallpaperFilter.Entry> fromAssets(Context ctx, String name) {
        try (InputStream in = ctx.getAssets().open(name)) {
            return parse(in);
        } catch (Exception e) {
            Log.w(TAG, "cannot read still-wallpaper manifest " + name + ": " + e.getMessage());
            return Collections.emptyList();
        }
    }

    private static List<WallpaperFilter.Entry> fromUrl(String manifest) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(manifest);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(20_000);
            conn.setInstanceFollowRedirects(true);
            try (InputStream in = conn.getInputStream()) {
                return parse(in);
            }
        } catch (Exception e) {
            Log.w(TAG, "cannot fetch still-wallpaper manifest " + manifest + ": " + e.getMessage());
            return Collections.emptyList();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static List<WallpaperFilter.Entry> parse(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        JSONObject root = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
        JSONArray images = root.optJSONArray("images");
        List<WallpaperFilter.Entry> list = new ArrayList<>();
        if (images != null) {
            for (int i = 0; i < images.length(); i++) {
                Object item = images.opt(i);
                if (item instanceof String) {
                    list.add(new WallpaperFilter.Entry(((String) item).trim(), ""));
                    continue;
                }
                JSONObject o = images.optJSONObject(i);
                if (o == null) continue;
                String url = o.optString("url", "").trim();
                if (url.isEmpty()) url = o.optString("src", "").trim();
                if (url.isEmpty()) continue;
                StringBuilder meta = new StringBuilder();
                String[] keys = {"title", "name", "mood", "category", "weather", "tags", "keywords", "description"};
                for (String k : keys) {
                    Object v = o.opt(k);
                    if (v != null) meta.append(' ').append(v instanceof org.json.JSONArray
                            ? ((org.json.JSONArray) v).join(" ") : String.valueOf(v));
                }
                list.add(new WallpaperFilter.Entry(url, meta.toString()));
            }
        }
        return list;
    }

    private static boolean download(String url, File dest, WallpaperFilter.Rules rules) {
        HttpURLConnection conn = null;
        try {
            String https = url.replaceFirst("^http://", "https://");
            URL u = new URL(https);
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(30_000);
            conn.setInstanceFollowRedirects(true);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return false;
            byte[] bytes = readAll(conn.getInputStream());
            // Reject non-images, tiny/portrait pictures and oversized files before touching disk.
            if (!WallpaperFilter.imageAccepted(bytes, rules)) {
                Log.i(TAG, "filtered out " + url + " (" + bytes.length + " bytes)");
                return false;
            }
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
            Log.w(TAG, "Apple still download failed " + url + ": " + e.getMessage());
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
