package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Acquisition policy for online wallpapers: prefer high-quality sources and keep the app-card area
 * visually quiet. Two layers:
 *
 * <ul>
 *   <li><b>Quality first</b> — ranks manifest entries and decoded images by resolution, codec/bitrate
 *       cues and byte size, so 4K/2K/HEVC clips and 4K/2K stills are fetched ahead of low-resolution
 *       ones.</li>
 *   <li><b>Card-zone avoidance</b> — scores the lower/middle bands where the app grid and the bottom
 *       dock sit. Pictures whose card zone is bright, high-contrast or has a busy hotspot are skipped
 *       in favour of calm, darker compositions; a soft gradient scrim backs up streamed video clips,
 *       which cannot be scored frame by frame before playback.</li>
 * </ul>
 *
 * <p>Both layers are opt-out switches in {@link WallpaperFilter.Rules}; theme wallpapers and user
 * favourites are never touched.</p>
 */
final class WallpaperAcquirePolicy {
    private static final String TAG = "TvHome.AcquirePolicy";
    /** Cost above this is rejected outright: bright/busy detail sits right behind the app cards. */
    static final double REJECT_COST = 0.68;
    /** Cost below this is clean; only use costlier pictures when clean ones are not available. */
    static final double CLEAN_COST = 0.50;
    /** Never probe more than this multiple of the per-fetch limit (bounded network on TV). */
    private static final int PROBE_FACTOR = 3;

    /** One screened picture, ready to be written to disk. */
    static final class Pick {
        final String url;
        final byte[] bytes;
        final double cardCost;
        final double quality;

        Pick(String url, byte[] bytes, double cardCost, double quality) {
            this.url = url;
            this.bytes = bytes;
            this.cardCost = cardCost;
            this.quality = quality;
        }
    }

    private WallpaperAcquirePolicy() { }

    /** Quality rank of a manifest entry from its URL and metadata, in 0..1. */
    static double qualityScore(String url, String meta, boolean still) {
        String text = (url == null ? "" : url) + " " + (meta == null ? "" : meta);
        String lower = text.toLowerCase(Locale.ROOT);
        double score = still ? 0.35 : 0.30;
        if (containsAny(lower, "4k", "2160", "uhd", "3840")) score += 0.45;
        else if (containsAny(lower, "2k", "1440", "2560")) score += 0.30;
        else if (containsAny(lower, "1080", "1920", "fullhd", "fhd")) score += 0.20;
        else if (containsAny(lower, "720", "1280")) score += 0.05;
        if (containsAny(lower, "hevc", "h265", "hdr", "high_bitrate", "high quality", "hd_4k"))
            score += 0.10;
        if (containsAny(lower, "480", "360", "thumb", "preview", "small", "low_res", "sd_"))
            score -= 0.25;
        return Math.max(0, Math.min(1, score));
    }

    /** Stable descending quality sort, leaving the original order intact when the preference is off. */
    static List<WallpaperFilter.Entry> sortEntries(List<WallpaperFilter.Entry> in,
                                                   WallpaperFilter.Rules rules, boolean still) {
        if (!rules.highQualityFirst || in.size() < 2) return in;
        List<WallpaperFilter.Entry> out = new ArrayList<>(in);
        out.sort(Comparator.comparingDouble((WallpaperFilter.Entry e) ->
                -qualityScore(e.url, e.meta, still)));
        return out;
    }

    /**
     * Decoded-image quality in 0..1: favour large, well-encoded pictures over tiny crops.
     * Combined with the byte check in {@link WallpaperFilter#imageAccepted(byte[], WallpaperFilter.Rules)}
     * so a huge low-detail file cannot outrank a sharp 4K source.
     */
    static double imageQuality(byte[] bytes) {
        int[] size = WallpaperFilter.dimensions(bytes);
        if (size == null) return 0;
        int longEdge = Math.max(size[0], size[1]);
        double res = longEdge >= 3840 ? 1.0
                : longEdge >= 2560 ? 0.80
                : longEdge >= 1920 ? 0.60
                : 0.35;
        double bytesScore = Math.min(1.0, bytes.length / (1.5 * 1024 * 1024));
        return 0.78 * res + 0.22 * bytesScore;
    }

    /**
     * Card-zone interference cost in 0..1 (lower is calmer). The launcher's app grid covers roughly
     * y=28%..78% and the pinned bottom dock y=78%..100%, so those two bands are measured on a small
     * decoded thumbnail: brightness, texture energy, contrast, bright-pixel ratio and the busiest
     * local hotspot. A dark, smooth horizon or sky behind the cards gets a low cost; a bright subject
     * or text-heavy frame landing on the dock gets a high cost.
     */
    static double cardZoneCost(byte[] bytes) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        } catch (RuntimeException e) {
            return 1.0;
        }
        int w = bounds.outWidth, h = bounds.outHeight;
        if (w <= 0 || h <= 0) return 1.0;
        BitmapFactory.Options small = new BitmapFactory.Options();
        small.inSampleSize = Math.max(1, (w + 63) / 64);
        small.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bmp;
        try {
            bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, small);
        } catch (RuntimeException e) {
            return 1.0;
        }
        if (bmp == null) return 1.0;
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        int[] px = new int[bw * bh];
        try {
            bmp.getPixels(px, 0, bw, 0, 0, bw, bh);
        } finally {
            bmp.recycle();
        }
        // Same relative bands as activity_main.xml: grid below the weather card, then the dock row.
        double grid = bandCost(px, bw, bh, 0.28f, 0.78f, 8, 4);
        double dock = bandCost(px, bw, bh, 0.78f, 1.00f, 8, 2);
        return Math.max(0, Math.min(1, 0.45 * grid + 0.55 * dock));
    }

    private static double bandCost(int[] px, int w, int h, float y0, float y1, int bx, int by) {
        int top = Math.max(0, (int) (h * y0));
        int bottom = Math.min(h, Math.max(top + 1, (int) Math.ceil(h * y1)));
        if (bottom <= top || w < 2) return 1.0;
        double sum = 0, sumSq = 0, edge = 0, bright = 0;
        int count = 0, edges = 0;
        int[] blocks = new int[bx * by];
        double[] blockSum = new double[blocks.length];
        double[] blockEdge = new double[blocks.length];
        int[] blockCount = new int[blocks.length];
        for (int y = top; y < bottom; y++) {
            int byIndex = Math.min(by - 1, ((y - top) * by) / (bottom - top));
            for (int x = 0; x < w; x++) {
                int c = px[y * w + x];
                int lum = ((229 * ((c >> 16) & 0xFF)) + (587 * ((c >> 8) & 0xFF))
                        + (114 * (c & 0xFF))) / 1000;
                sum += lum;
                sumSq += lum * (double) lum;
                if (lum > 175) bright++;
                int bi = byIndex * bx + Math.min(bx - 1, (x * bx) / w);
                blockSum[bi] += lum;
                blockCount[bi]++;
                count++;
                if (x + 1 < w) {
                    int r = px[y * w + x + 1];
                    int nl = ((229 * ((r >> 16) & 0xFF)) + (587 * ((r >> 8) & 0xFF))
                            + (114 * (r & 0xFF))) / 1000;
                    int d = Math.abs(nl - lum);
                    edge += d;
                    blockEdge[bi] += d;
                    edges++;
                }
                if (y + 1 < h) {
                    int r = px[(y + 1) * w + x];
                    int nl = ((229 * ((r >> 16) & 0xFF)) + (587 * ((r >> 8) & 0xFF))
                            + (114 * (r & 0xFF))) / 1000;
                    int d = Math.abs(nl - lum);
                    edge += d;
                    blockEdge[bi] += d;
                    edges++;
                }
            }
        }
        if (count == 0) return 1.0;
        double mean = sum / count;
        double sd = Math.sqrt(Math.max(0, sumSq / count - mean * mean));
        double edgeMean = edges == 0 ? 0 : edge / edges;
        double brightRatio = bright / count;
        double hotspot = 0;
        for (int i = 0; i < blocks.length; i++) {
            if (blockCount[i] == 0) continue;
            double bm = blockSum[i] / blockCount[i];
            double be = blockEdge[i] / Math.max(1, blockCount[i] * 2);
            hotspot = Math.max(hotspot, bm * 0.55 + be * 2.5);
        }
        return 0.28 * (mean / 255)
                + 0.30 * Math.min(1, edgeMean / 38)
                + 0.14 * Math.min(1, sd / 60)
                + 0.14 * brightRatio
                + 0.14 * Math.min(1, hotspot / 125);
    }

    /**
     * Screen a manifest's candidate entries, prefer high quality, and return up to {@code rules.limit}
     * pictures that sit most calmly behind the app cards. Already-seen URLs are skipped; failed
     * downloads never enter the URL ledger so a later fetch can retry them.
     */
    static List<Pick> pick(List<WallpaperFilter.Entry> candidates, WallpaperFilter.Rules rules,
                           Set<String> known, String referer, boolean httpsUpgrade) {
        List<Pick> out = new ArrayList<>();
        if (candidates == null || candidates.isEmpty()) return out;
        List<WallpaperFilter.Entry> ordered = sortEntries(candidates, rules, true);
        int probeCap = Math.min(ordered.size(), Math.max(8, rules.limit * PROBE_FACTOR));
        int probed = 0;
        for (WallpaperFilter.Entry e : ordered) {
            if (probed >= probeCap) break;
            if (out.size() >= rules.limit && countClean(out) >= rules.limit) break;
            String key = WallpaperFilter.key(e.url);
            if (known.contains(key)) continue;
            byte[] bytes = fetchImage(e.url, referer, httpsUpgrade);
            probed++;
            if (bytes == null || !WallpaperFilter.imageAccepted(bytes, rules)) continue;
            double cost = rules.avoidCardZone ? cardZoneCost(bytes) : 0;
            if (cost > REJECT_COST) continue;
            out.add(new Pick(e.url, bytes, cost, imageQuality(bytes)));
        }
        if (out.size() > 1) {
            out.sort((a, b) -> {
                int c = rules.avoidCardZone ? Double.compare(a.cardCost, b.cardCost) : 0;
                if (c != 0) return c;
                return rules.highQualityFirst ? Double.compare(b.quality, a.quality) : 0;
            });
        }
        boolean haveClean = countClean(out) > 0;
        List<Pick> result = new ArrayList<>();
        for (Pick p : out) {
            if (result.size() >= rules.limit) break;
            if (haveClean && p.cardCost > CLEAN_COST) continue;
            result.add(p);
        }
        // If the clean filter left nothing (very rare), still return the calmest available picks.
        if (result.isEmpty() && !out.isEmpty()) result.add(out.get(0));
        return result;
    }

    private static int countClean(List<Pick> picks) {
        int n = 0;
        for (Pick p : picks) if (p.cardCost <= CLEAN_COST) n++;
        return n;
    }

    /** Downloads one screened image into memory; returns null on any network or HTTP error. */
    static byte[] fetchImage(String url, String referer, boolean httpsUpgrade) {
        HttpURLConnection conn = null;
        try {
            String target = httpsUpgrade ? url.replaceFirst("^http://", "https://") : url;
            conn = (HttpURLConnection) new URL(target).openConnection();
            if (referer != null && !referer.isEmpty()) conn.setRequestProperty("Referer", referer);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(30_000);
            conn.setInstanceFollowRedirects(true);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            return readAll(conn.getInputStream());
        } catch (Exception e) {
            Log.w(TAG, "image download failed " + url + ": " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Atomically writes screened bytes to dest via a .part sibling. */
    static boolean writeImage(byte[] bytes, File dest) {
        File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes);
        } catch (Exception e) {
            tmp.delete();
            Log.w(TAG, "cannot write " + dest.getName() + ": " + e.getMessage());
            return false;
        }
        if (!tmp.renameTo(dest)) {
            tmp.delete();
            return false;
        }
        return true;
    }

    static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static boolean containsAny(String text, String... needles) {
        for (String needle : needles) {
            if (!needle.isEmpty() && text.contains(needle)) return true;
        }
        return false;
    }
}
