package com.gathin.tvhome;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * 内置直播清单：由常驻服务 {@link ConfigServer} 在 {@link #PATH} 提供给影视 App，直播源列表里置顶。
 *
 * <p>清单内容放在 {@code res/raw/live_builtin.m3u}，四组频道：
 * <ul>
 *   <li>4K超高清：ffmpeg 实测 3840x2160 的频道；</li>
 *   <li>央视频道：CCTV-1~17、CCTV-5+；</li>
 *   <li>卫视频道：31 家省级卫视；</li>
 *   <li>特色频道：卡酷少儿、金鹰卡通、金鹰纪实、广东体育。</li>
 * </ul>
 * 同一频道的备用地址写成多条同名 {@code #EXTINF}，影视端解析时按频道名合并成多地址，
 * 第一条失效会自动试下一条。清单 2027-01-01 逐条 ffmpeg 拉流验证。
 */
final class Live4k {

    /** ConfigServer 上的路径（完整地址见 {@link #url()}）。沿用旧路径，已保存的源地址继续可用。 */
    static final String PATH = "/live/4k.m3u";

    /** 直播源列表里的显示名。 */
    static final String NAME = "内置直播";

    private static volatile String cached;

    private Live4k() {
    }

    /** 输出 m3u 文本（首次读资源后缓存）。 */
    static String m3u(Context ctx) {
        String text = cached;
        if (text != null) return text;
        try (InputStream in = ctx.getApplicationContext().getResources()
                .openRawResource(R.raw.live_builtin)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            text = out.toString("UTF-8");
        } catch (Exception e) {
            // 读不到资源就给个空清单，服务本身不能因此报错
            text = "#EXTM3U\n";
        }
        cached = text;
        return text;
    }

    /** 源列表里的地址（http://电视IP:端口/live/4k.m3u）；服务没起来或没局域网地址时返回 null。 */
    static String url() {
        return ConfigServer.sourceUrl(PATH);
    }
}
