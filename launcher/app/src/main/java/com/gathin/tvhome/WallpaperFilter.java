package com.gathin.tvhome;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Explicit filter for every wallpaper fetched over the network. The TV must not download a whole
 * remote directory: only direct image/video files from allowed hosts, matching the configured
 * keywords and weather category, at TV-suitable landscape resolution, up to a small per-fetch cap.
 *
 * <p>Local theme wallpapers are untouched — this governs network acquisition only.</p>
 */
final class WallpaperFilter {
    private static final String TAG = "TvHome.WallpaperFilter";
    static final int DEFAULT_LIMIT = 6;
    static final int DEFAULT_MIN_LONG = 1280;
    static final int DEFAULT_MIN_SHORT = 720;
    private static final long MAX_BYTES = 10L * 1024 * 1024;
    private static final String SEEN_FILE = "fetched_urls.txt";

    /** One item from a wallpaper manifest: the URL plus optional tags from the entry. */
    static final class Entry {
        final String url;
        final String meta;

        Entry(String url, String meta) {
            this.url = url;
            this.meta = meta;
        }
    }

    static final class Rules {
        final int limit;
        final List<String> allowHosts;
        final List<String> excludeHosts;
        final List<String> keywords;
        final int minLongEdge;
        final int minShortEdge;
        final String weatherKeyword;
        final boolean enabled;
        /** Prefer 4K/2K/HEVC entries and high-resolution images over low-quality ones. */
        final boolean highQualityFirst;
        /** Skip bright/busy pictures whose subject lands on the app grid or bottom dock. */
        final boolean avoidCardZone;

        Rules(int limit, List<String> allowHosts, List<String> excludeHosts, List<String> keywords,
              int minLongEdge, int minShortEdge, String weatherKeyword) {
            this(limit, allowHosts, excludeHosts, keywords, minLongEdge, minShortEdge, weatherKeyword,
                    true, true, true);
        }

        Rules(int limit, List<String> allowHosts, List<String> excludeHosts, List<String> keywords,
              int minLongEdge, int minShortEdge, String weatherKeyword, boolean enabled) {
            this(limit, allowHosts, excludeHosts, keywords, minLongEdge, minShortEdge, weatherKeyword,
                    enabled, true, true);
        }

        Rules(int limit, List<String> allowHosts, List<String> excludeHosts, List<String> keywords,
              int minLongEdge, int minShortEdge, String weatherKeyword, boolean enabled,
              boolean highQualityFirst, boolean avoidCardZone) {
            this.limit = Math.max(1, Math.min(20, limit));
            this.allowHosts = allowHosts;
            this.excludeHosts = excludeHosts;
            this.keywords = keywords;
            this.minLongEdge = minLongEdge;
            this.minShortEdge = minShortEdge;
            this.weatherKeyword = weatherKeyword;
            this.enabled = enabled;
            this.highQualityFirst = highQualityFirst;
            this.avoidCardZone = avoidCardZone;
        }

        static Rules defaults() {
            return new Rules(DEFAULT_LIMIT, new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                    DEFAULT_MIN_LONG, DEFAULT_MIN_SHORT, null);
        }

        Rules withWeatherKeyword(String keyword) {
            return new Rules(limit, allowHosts, excludeHosts, keywords, minLongEdge, minShortEdge,
                    keyword, enabled, highQualityFirst, avoidCardZone);
        }

        /**
         * Trust one built-in source host when the user has not configured an explicit host allow-list.
         * Some CDNs serve direct image files from query URLs without a file extension in the path;
         * trusting the host lets those through the extension check while keeping excludeHosts and
         * the byte-level image check intact.
         */
        Rules trusting(String host) {
            if (!allowHosts.isEmpty()) return this;
            List<String> allow = new ArrayList<>();
            allow.add(host);
            return new Rules(limit, allow, excludeHosts, keywords, minLongEdge, minShortEdge,
                    weatherKeyword, enabled, highQualityFirst, avoidCardZone);
        }

        boolean hostAllowed(String host) {
            String h = host.toLowerCase(Locale.ROOT);
            for (String bad : excludeHosts) {
                if (h.equals(bad) || h.endsWith("." + bad) || h.contains(bad)) return false;
            }
            if (allowHosts.isEmpty()) return true;
            for (String good : allowHosts) {
                if (h.equals(good) || h.endsWith("." + good)) return true;
            }
            return false;
        }

        boolean matchesAny(String text, List<String> list) {
            if (list.isEmpty()) return true;
            String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
            for (String k : list) {
                if (!k.isEmpty() && lower.contains(k)) return true;
            }
            return false;
        }
    }

    private WallpaperFilter() { }

    /** Parses comma/semicolon separated hosts or keywords, also accepting JSON string arrays. */
    static List<String> terms(Object raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        String joined;
        if (raw instanceof org.json.JSONArray) {
            org.json.JSONArray arr = (org.json.JSONArray) raw;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                if (i > 0) sb.append(',');
                sb.append(arr.optString(i, ""));
            }
            joined = sb.toString();
        } else {
            joined = String.valueOf(raw);
        }
        for (String part : joined.split("[,;\\s]+")) {
            String t = part.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    /** Upper bound on URL candidates per acquisition pass; {@link Rules#limit} caps downloads, not candidates. */
    private static final int MAX_CANDIDATES = 200;

    /**
     * URL-level screening shared by manifest display and background downloads, so a download
     * can no longer bypass host / extension / keyword / weather rules and only pass the byte check.
     */
    static List<Entry> candidates(List<Entry> raw, Rules rules, boolean still) {
        List<Entry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Entry e : raw) {
            if (out.size() >= MAX_CANDIDATES) break;
            if (e == null || e.url == null) continue;
            String url = e.url.trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue;
            if (!seen.add(key(url))) continue;
            String host, path;
            try {
                URI u = URI.create(url);
                host = u.getHost();
                path = u.getPath();
            } catch (Exception ex) {
                continue;
            }
            if (host == null || host.isEmpty()) continue;
            if (!rules.enabled) {
                // 用户关闭筛选时只保留 http(s) 直链，不再做域名/扩展名/关键词限制。
                out.add(new Entry(url, e.meta));
                continue;
            }
            if (!rules.hostAllowed(host)) continue;
            if (path == null || path.isEmpty()) continue;
            String lower = path.toLowerCase(Locale.ROOT);
            boolean extOk = still
                    ? (lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                    || lower.endsWith(".png") || lower.endsWith(".webp"))
                    : (lower.endsWith(".mp4") || lower.endsWith(".mov")
                    || lower.endsWith(".webm") || lower.endsWith(".m3u8") || lower.endsWith(".ts"));
            // Without a known media extension, only accept an explicitly trusted host.
            if (!extOk && rules.allowHosts.isEmpty()) continue;
            String text = url + " " + (e.meta == null ? "" : e.meta);
            if (!rules.matchesAny(text, rules.keywords)) continue;
            if (rules.weatherKeyword != null && !containsAny(text.toLowerCase(Locale.ROOT),
                    rules.weatherKeyword.toLowerCase(Locale.ROOT).split("\\|"))) continue;
            out.add(new Entry(url, e.meta));
        }
        return WallpaperAcquirePolicy.sortEntries(out, rules, still);
    }

    /** With weather category as a preference: fall back to the general filter when nothing is tagged. */
    static List<Entry> candidatesWithWeatherFallback(List<Entry> raw, Rules rules, boolean still) {
        List<Entry> filtered = candidates(raw, rules, still);
        if (filtered.isEmpty() && rules.weatherKeyword != null)
            filtered = candidates(raw, rules.withWeatherKeyword(null), still);
        return filtered;
    }

    /** Filters still-image manifest entries down to at most {@code rules.limit} direct TV-suitable URLs. */
    static List<String> stills(List<Entry> raw, Rules rules) {
        return urlsCapped(candidatesWithWeatherFallback(raw, rules, true), rules.limit);
    }

    /** Filters video manifest entries (direct media files only, no web pages or playlists of playlists). */
    static List<String> videos(List<String> raw, Rules rules) {
        List<Entry> entries = new ArrayList<>();
        for (String url : raw) entries.add(new Entry(url, ""));
        return urlsCapped(candidates(entries, rules, false), rules.limit);
    }

    private static List<String> urlsCapped(List<Entry> entries, int limit) {
        List<String> urls = new ArrayList<>();
        for (Entry e : entries) {
            if (urls.size() >= limit) break;
            urls.add(e.url);
        }
        return urls;
    }

    private static boolean containsAny(String text, String[] parts) {
        for (String p : parts) {
            if (!p.trim().isEmpty() && text.contains(p.trim())) return true;
        }
        return false;
    }

    /**
     * Gate on the actual bytes before writing them: must be a real PNG/JPEG/WebP, landscape, at
     * least minLongEdge x minShortEdge, and within WallpaperSize's decoded-memory limit.
     */
    static boolean imageAccepted(byte[] bytes, Rules rules) {
        if (bytes == null || bytes.length < 4096 || bytes.length > MAX_BYTES) return false;
        int[] size = dimensions(bytes);
        if (size == null) return false;
        int w = size[0], h = size[1];
        int longEdge = Math.max(w, h), shortEdge = Math.min(w, h);
        if (longEdge < rules.minLongEdge || shortEdge < rules.minShortEdge) return false;
        if (w < h) return false; // portrait crops badly on a 16:9 TV
        return WallpaperSize.accepted(w, h);
    }

    /** Reads width/height from the file header; returns null for anything that is not a JPEG/PNG/WebP. */
    static int[] dimensions(byte[] b) {
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) return jpeg(b);
        if (b.length > 24 && b[0] == (byte) 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G')
                return new int[]{be32(b, 16), be32(b, 20)};
        if (b.length > 30 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return webp(b);
        return null;
    }

    private static int[] jpeg(byte[] b) {
        int i = 2;
        while (i + 9 < b.length) {
            if ((b[i] & 0xFF) != 0xFF) { i++; continue; }
            int marker = b[i + 1] & 0xFF;
            if (marker == 0xD9 || marker == 0xDA) break;
            if (marker == 0xFF) { i++; continue; }
            int len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
            if (len < 2) break;
            if ((marker >= 0xC0 && marker <= 0xC3) || (marker >= 0xC5 && marker <= 0xC7)
                    || (marker >= 0xC9 && marker <= 0xCB) || (marker >= 0xCD && marker <= 0xCF)) {
                return new int[]{((b[i + 7] & 0xFF) << 8) | (b[i + 8] & 0xFF),
                        ((b[i + 5] & 0xFF) << 8) | (b[i + 6] & 0xFF)};
            }
            i += 2 + len;
        }
        return null;
    }

    private static int[] webp(byte[] b) {
        String chunk = new String(b, 12, 4, java.nio.charset.StandardCharsets.US_ASCII);
        if ("VP8X".equals(chunk) && b.length >= 30) {
            int w = 1 + (b[24] & 0xFF) + ((b[25] & 0xFF) << 8) + ((b[26] & 0xFF) << 16);
            int h = 1 + (b[27] & 0xFF) + ((b[28] & 0xFF) << 8) + ((b[29] & 0xFF) << 16);
            return new int[]{w, h};
        }
        if ("VP8 ".equals(chunk) && b.length >= 30 && b[23] == (byte) 0x9D && b[24] == 0x01 && b[25] == 0x2A) {
            int w = ((b[26] & 0xFF) | ((b[27] & 0xFF) << 8)) & 0x3FFF;
            int h = ((b[28] & 0xFF) | ((b[29] & 0xFF) << 8)) & 0x3FFF;
            return new int[]{w, h};
        }
        if ("VP8L".equals(chunk) && b.length >= 25 && b[20] == 0x2F) {
            long bits = (b[21] & 0xFFL) | ((b[22] & 0xFFL) << 8) | ((b[23] & 0xFFL) << 16)
                    | ((b[24] & 0xFFL) << 24);
            return new int[]{(int) (bits & 0x3FFF) + 1, (int) ((bits >> 14) & 0x3FFF) + 1};
        }
        return null;
    }

    private static int be32(byte[] b, int at) {
        return ((b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16)
                | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
    }

    /** Stable key for an image URL: scheme/host/path lowercased, tracking query stripped. */
    static String key(String url) {
        try {
            URI u = URI.create(url.trim());
            return (u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT))
                    + (u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT));
        } catch (Exception e) {
            return url.toLowerCase(Locale.ROOT);
        }
    }

    /** URLs already fetched into this directory, remembered even if the picture was later trimmed. */
    static Set<String> seen(File dir) {
        Set<String> out = new HashSet<>();
        File f = new File(dir, SEEN_FILE);
        if (!f.isFile()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            for (String line; (line = r.readLine()) != null; ) {
                String k = line.trim();
                if (!k.isEmpty()) out.add(k);
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void remember(File dir, String url) {
        String k = key(url);
        Set<String> seen = seen(dir);
        if (!seen.add(k)) return;
        persist(dir, seen);
    }

    static void persist(File dir, Set<String> keys) {
        File f = new File(dir, SEEN_FILE);
        try (FileWriter w = new FileWriter(f, false)) {
            for (String k : keys) w.write(k + '\n');
        } catch (Exception e) {
            Log.w(TAG, "cannot remember fetched urls: " + e.getMessage());
        }
    }
}
