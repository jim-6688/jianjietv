package com.gathin.tvhome;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 领先影视的真实播放历史（来自影视 App 的历史表，桌面只读展示）。
 *
 * <p>影视端本地服务 {@code POST /action do=history} 返回 {@code {"history":[{...}]}}，
 * 字段：n=片名、pic=海报、note=上次看到的集数、remark=总集数说明、idx=集索引、ts=观看时间、
 * id/key=影视端定位该记录用的影片 id 与源 key。点条目用 {@code do=playhistory} 打开详情页续播。
 */
final class FilmHistory {

    static final class Entry {
        final String name;
        final String pic;
        final String note;
        final String remark;
        final String id;
        final String key;
        final int idx;
        final long ts;

        Entry(String name, String pic, String note, String remark, String id, String key, int idx, long ts) {
            this.name = name;
            this.pic = pic;
            this.note = note;
            this.remark = remark;
            this.id = id;
            this.key = key;
            this.idx = idx;
            this.ts = ts;
        }

        /** 卡片副标题：看到第几集 + 相对时间。 */
        String subtitle() {
            String progress = "";
            if (note != null && !note.isEmpty()) progress = "看到 " + note;
            else if (remark != null && !remark.isEmpty()) progress = remark;
            String when = FilmRecents.relTime(ts);
            if (progress.isEmpty()) return when;
            if (when.isEmpty()) return progress;
            return progress + " · " + when;
        }
    }

    private FilmHistory() {
    }

    /** 解析影视端返回的 JSON；格式不对时返回空列表。 */
    static List<Entry> parse(String json) {
        List<Entry> list = new ArrayList<>();
        if (json == null || json.isEmpty()) return list;
        try {
            JSONArray arr = new JSONObject(json).optJSONArray("history");
            if (arr == null) return list;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("n", "").trim();
                if (name.isEmpty()) continue;
                list.add(new Entry(name,
                        o.optString("pic", ""),
                        o.optString("note", ""),
                        o.optString("remark", ""),
                        o.optString("id", ""),
                        o.optString("key", ""),
                        o.optInt("idx", 0),
                        o.optLong("ts", 0)));
            }
        } catch (Exception ignored) {
            // 影视端没回应或格式变了：当空列表
        }
        return list;
    }
}
