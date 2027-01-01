package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 首页每个分类的筛选维度与候选项：只保留该分类真实数据里有区分度的维度。
 *
 * <p>例如「影视」含影视分类、上映年份、地区、片单、评分档；「剧集」含剧集分类、地区、片单、评分档；
 * 「综艺」只有地区与评分档；「音乐」「综合搜索」无筛选。候选项按真实数据统计，
 * 自动剔除占比 ≥90% 的恒定题材（如儿童全是「动画」、纪录片全是「纪录片」），
 * 多个维度取交集。
 */
final class FilmFilterData {

    /** 海报数据共用的元信息视图，供候选项统计与过滤使用。 */
    interface Meta {
        String year();
        String[] genres();
        String[] regions();
        String collection();
        double rating();
    }

    static final int DIM_GENRE = 0;
    static final int DIM_YEAR = 1;
    static final int DIM_REGION = 2;
    static final int DIM_COLLECTION = 3;
    static final int DIM_RATING = 4;

    static final String ALL = "全部";

    /** 与 HomeTabs.LABELS 对齐；每个分类的候选合集池。 */
    static final String[][] POOLS = {
            {},                                                                       // 当前桌面
            {},                                                                       // 直播（频道来自领先影视直播源）
            {"movie_showing", "movie_hot", "movie_top250"},                           // 影视
            {"tv_hot", "tv_american", "tv_korean", "tv_japanese"},                    // 剧集
            {"tv_variety_show"},                                                      // 综艺
            {"movie_top250", "movie_showing", "tv_variety_show"},                     // 音乐
            {"tv_animation"},                                                         // 儿童
            {"tv_documentary"},                                                       // 纪录片
            {},                                                                       // 播放历史（来自领先影视观看记录）
            {}                                                                        // 综合搜索
    };

    /** 与 HomeTabs.LABELS 对齐；只列有真实区分度的筛选维度。 */
    static final String[][] DIM_LABELS = {
            {},
            {},                                                                       // 直播
            {"影视分类", "上映年份", "地区", "片单", "评分档"},
            {"剧集分类", "地区", "片单", "评分档"},
            {"地区", "评分档"},
            {},
            {"动画题材", "地区", "评分档"},
            {"纪录题材", "地区", "评分档"},
            {},                                                                       // 播放历史
            {}
    };

    /** 与 DIM_LABELS 对齐的维度类型。 */
    static final int[][] DIM_TYPES = {
            {},
            {},                                                                       // 直播
            {DIM_GENRE, DIM_YEAR, DIM_REGION, DIM_COLLECTION, DIM_RATING},
            {DIM_GENRE, DIM_REGION, DIM_COLLECTION, DIM_RATING},
            {DIM_REGION, DIM_RATING},
            {},
            {DIM_GENRE, DIM_REGION, DIM_RATING},
            {DIM_GENRE, DIM_REGION, DIM_RATING},
            {},                                                                       // 播放历史
            {}
    };

    private static final String[] RATING_BUCKETS = {"8.5+", "7.5-8.4", "7.0-7.4", "7.0以下"};

    private FilmFilterData() {
    }

    static boolean hasFilters(int tab) {
        return tab > 0 && tab < DIM_LABELS.length && DIM_LABELS[tab].length > 0;
    }

    /** 合并各合集数据并按片名去重，保持合集优先顺序。 */
    static <T> List<T> merge(List<List<T>> parts, java.util.function.Function<T, String> key) {
        List<T> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (List<T> part : parts) {
            if (part == null) continue;
            for (T it : part) {
                if (seen.add(key.apply(it))) out.add(it);
            }
        }
        return out;
    }

    /** 按维度从真实数据里统计候选项，返回第一个元素恒为「全部」。 */
    static List<String> options(List<? extends Meta> pool, int dimType, int limit) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (dimType == DIM_RATING) {
            for (Meta it : pool) {
                String bucket = ratingBucket(it.rating());
                if (!bucket.isEmpty()) bump(counts, bucket);
            }
            List<String> out = new ArrayList<>();
            out.add(ALL);
            for (String bucket : RATING_BUCKETS) {
                if (counts.containsKey(bucket)) out.add(bucket);
            }
            return out;
        }
        for (Meta it : pool) {
            if (dimType == DIM_GENRE) {
                count(counts, it.genres());
            } else if (dimType == DIM_REGION) {
                count(counts, it.regions());
            } else if (dimType == DIM_YEAR) {
                String bucket = yearBucket(it.year());
                if (!bucket.isEmpty()) bump(counts, bucket);
            } else if (dimType == DIM_COLLECTION) {
                String name = DoubanWall.COLLECTION_NAMES.get(it.collection());
                if (name != null) bump(counts, name);
            }
        }
        // 占比 ≥90% 的题材等于没筛选（儿童全「动画」、纪录片全「纪录片」），自动剔除。
        if (dimType == DIM_GENRE && pool.size() >= 5) {
            Set<String> constant = new HashSet<>();
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                if (e.getValue() >= pool.size() * 0.9) constant.add(e.getKey());
            }
            for (String key : constant) counts.remove(key);
        }
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        final boolean byYear = dimType == DIM_YEAR;
        Collections.sort(sorted, new Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                if (byYear) {
                    int cmp = Integer.compare(yearRank(b.getKey()), yearRank(a.getKey()));
                    return cmp != 0 ? cmp : Integer.compare(b.getValue(), a.getValue());
                }
                int cmp = Integer.compare(b.getValue(), a.getValue());
                return cmp != 0 ? cmp : b.getKey().compareTo(a.getKey());
            }
        });
        List<String> out = new ArrayList<>();
        out.add(ALL);
        for (int i = 0; i < sorted.size() && out.size() <= limit; i++) {
            out.add(sorted.get(i).getKey());
        }
        return out;
    }

    private static void count(Map<String, Integer> counts, String[] tokens) {
        Set<String> once = new HashSet<>();
        for (String t : tokens) {
            if (t != null && !t.isEmpty() && once.add(t)) bump(counts, t);
        }
    }

    private static void bump(Map<String, Integer> counts, String key) {
        Integer n = counts.get(key);
        counts.put(key, n == null ? 1 : n + 1);
    }

    private static int yearRank(String key) {
        if ("更早".equals(key)) return 0;
        if ("90年代".equals(key)) return 1990;
        if ("2000年代".equals(key)) return 2000;
        if ("2010年代".equals(key)) return 2010;
        try {
            return Integer.parseInt(key);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 近年按单年展示，更早按年代归并，避免年份下拉过长。 */
    static String yearBucket(String year) {
        if (year == null || year.length() < 4) return "";
        try {
            int y = Integer.parseInt(year.substring(0, 4));
            if (y >= 2015 && y <= 2100) return String.valueOf(y);
            if (y >= 2010) return "2010年代";
            if (y >= 2000) return "2000年代";
            if (y >= 1990) return "90年代";
            return "更早";
        } catch (NumberFormatException e) {
            return "";
        }
    }

    /** 评分档按真实 rating.value 划分，无评分不归档。 */
    static String ratingBucket(double score) {
        if (score >= 8.5) return "8.5+";
        if (score >= 7.5) return "7.5-8.4";
        if (score >= 7.0) return "7.0-7.4";
        if (score > 0) return "7.0以下";
        return "";
    }

    static boolean matches(Meta it, int tab, Map<Integer, String> active) {
        if (active == null || active.isEmpty()) return true;
        int[] dims = DIM_TYPES[tab];
        for (int i = 0; i < dims.length; i++) {
            String want = active.get(i);
            if (want == null || ALL.equals(want)) continue;
            int type = dims[i];
            if (type == DIM_GENRE && !contains(it.genres(), want)) return false;
            if (type == DIM_REGION && !contains(it.regions(), want)) return false;
            if (type == DIM_YEAR && !want.equals(yearBucket(it.year()))) return false;
            if (type == DIM_COLLECTION && !want.equals(DoubanWall.COLLECTION_NAMES.get(it.collection()))) return false;
            if (type == DIM_RATING && !want.equals(ratingBucket(it.rating()))) return false;
        }
        return true;
    }

    private static boolean contains(String[] arr, String value) {
        for (String s : arr) {
            if (value.equals(s)) return true;
        }
        return false;
    }
}
