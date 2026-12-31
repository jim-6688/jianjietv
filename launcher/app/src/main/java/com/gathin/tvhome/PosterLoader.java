package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 轻量网络图片加载（海报）与模糊背景工具，不引入第三方库。
 *
 * <p>面向 1GB 老电视控资源：缓存 8MB、仅 2 个下载线程、同一 URL 并发去重；
 * 模糊背景只保留 32px 宽的小图交给 ImageView 拉伸，几乎不占内存与显存。
 */
final class PosterLoader {

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    /** 极小模糊背景缓存：一张约 32×48，最多 32 张不到 300KB。 */
    private static final LruCache<String, Bitmap> BLUR_CACHE = new LruCache<String, Bitmap>(32);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Set<String> IN_FLIGHT = new HashSet<>();
    private static final Map<String, List<ImageView>> WAITERS = new HashMap<>();

    /** 异步加载海报到 ImageView；用 tag 防错位（列表复用），不做逐卡动画省 CPU/GPU。 */
    static void load(ImageView iv, String url) {
        if (iv == null || url == null) return;
        iv.setTag(url);
        Bitmap cached = CACHE.get(url);
        if (cached != null) {
            iv.setImageBitmap(cached);
            iv.setAlpha(1f);
            return;
        }
        iv.setImageDrawable(null);
        iv.setAlpha(0f);
        enqueue(iv, url);
    }

    /** 异步加载并模糊成影视背景；保持 ImageView 自身的 alpha。 */
    static void loadBlurred(ImageView iv, String url) {
        if (iv == null || url == null) return;
        iv.setTag(url);
        String key = "blur:" + url;
        Bitmap blurred = BLUR_CACHE.get(key);
        if (blurred != null) {
            iv.setImageBitmap(blurred);
            return;
        }
        iv.setImageDrawable(null);
        POOL.execute(() -> {
            Bitmap bmp = obtain(url, 300);
            Bitmap smallBlur = blur(bmp);
            if (smallBlur != null) BLUR_CACHE.put(key, smallBlur);
            MAIN.post(() -> {
                if (smallBlur != null && url.equals(iv.getTag())) iv.setImageBitmap(smallBlur);
            });
        });
    }

    /** 同一 URL 只下载一次，多个等待它的 ImageView 在主线程一起回填。 */
    private static void enqueue(ImageView iv, String url) {
        synchronized (WAITERS) {
            List<ImageView> list = WAITERS.get(url);
            if (list == null) {
                list = new ArrayList<>(2);
                WAITERS.put(url, list);
            }
            list.add(iv);
            if (!IN_FLIGHT.add(url)) return;
        }
        POOL.execute(() -> {
            Bitmap bmp = download(url, 420);
            if (bmp != null) CACHE.put(url, bmp);
            List<ImageView> pending;
            synchronized (WAITERS) {
                IN_FLIGHT.remove(url);
                pending = WAITERS.remove(url);
            }
            if (bmp == null || pending == null) return;
            MAIN.post(() -> {
                for (ImageView target : pending) {
                    if (url.equals(target.getTag())) {
                        target.setImageBitmap(bmp);
                        target.setAlpha(1f);
                    }
                }
            });
        });
    }

    private static Bitmap obtain(String url, int targetWidth) {
        Bitmap cached = CACHE.get(url);
        return cached != null ? cached : download(url, targetWidth);
    }

    /** 同步下载并按目标宽度采样解码（背景用）。 */
    static Bitmap download(String url, int targetWidth) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Referer", "https://m.douban.com/");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 9)");
            byte[] bytes;
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                bytes = bos.toByteArray();
            }
            if (bytes.length == 0) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            int sample = 1;
            while (o.outWidth / sample > targetWidth * 2) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 模糊：缩到 32px 宽直接返回，由 ImageView 拉伸显示；省掉放大回大图的内存与耗时。 */
    static Bitmap blur(Bitmap src) {
        if (src == null) return null;
        int w = 32;
        int h = Math.max(1, Math.min(64, src.getHeight() * w / Math.max(1, src.getWidth())));
        return Bitmap.createScaledBitmap(src, w, h, true);
    }
}
