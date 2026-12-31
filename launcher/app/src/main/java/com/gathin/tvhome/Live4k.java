package com.gathin.tvhome;

/**
 * 内置「4K超高清」直播清单：2026-12-31 用 ffmpeg 实测拉流，分辨率确认 3840x2160 的频道。
 *
 * <p>由常驻服务 {@link ConfigServer} 在 {@link #PATH} 提供给影视 App，直播源列表里置顶。
 * 同一频道的多个可用地址写成多条同名 {@code #EXTINF}，影视端解析时按频道名合并成多地址，
 * 第一条失效会自动试下一条，所以清单里可以直接放备用线路。
 */
final class Live4k {

    /** ConfigServer 上的路径（完整地址见 {@link #url()}）。 */
    static final String PATH = "/live/4k.m3u";

    /** 直播源列表里的显示名，也是 m3u 的分组名。 */
    static final String NAME = "4K超高清";

    /** {频道名, 播放地址}；同名多条按顺序作为备用线路。 */
    private static final String[][] CHANNELS = {
            {"CCTV-4K", "http://vip1.xinketongxun.fun:8082/tsfile/live/1026_1.m3u8"},
            {"浙江卫视4K", "https://bd-xwl.cztv.com/live/channel4k2160p.m3u8"},
            {"浙江卫视4K", "http://ali-xwl.cztv.com/live/channel4k2160p.m3u8"},
            {"浙江卫视4K", "http://8.134.101.151/zjws4k"},
            {"江苏卫视4K", "http://8.134.101.151/jsws4k"},
            {"江苏卫视4K", "http://8.138.7.223/tv/jsws4k.php"},
            {"深圳卫视4K", "http://livepull-tcyzb.sztv.com.cn/4KBack.m3u8"},
            {"河北卫视4K", "https://event.pull.hebtv.com:443/live/live101.m3u8"},
            {"河北纪录片4K", "http://8.134.101.151/hebei4k"},
            {"苏州4K", "https://tylive.kan0512.com/norecord/csztv4k_4k.m3u8"},
            {"苏州4K", "http://8.134.101.151/jssz"},
    };

    private Live4k() {
    }

    /** 输出 m3u 文本：每个地址一条 #EXTINF，同名频道由影视端合并为多地址。 */
    static String m3u() {
        StringBuilder sb = new StringBuilder("#EXTM3U\n");
        for (String[] channel : CHANNELS) {
            sb.append("#EXTINF:-1 tvg-name=\"").append(channel[0])
                    .append("\" group-title=\"").append(NAME).append("\",")
                    .append(channel[0]).append('\n')
                    .append(channel[1]).append('\n');
        }
        return sb.toString();
    }

    /** 源列表里的地址（http://电视IP:端口/live/4k.m3u）；服务没起来或没局域网地址时返回 null。 */
    static String url() {
        return ConfigServer.sourceUrl(PATH);
    }
}
