package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * 全局字体规划（TV 十英尺界面）：所有界面文字只从这里取层级与颜色，不再各自写散的字号。
 *
 * <p>四级字阶（1080p 基准 dp，自动乘屏幕密度与分辨率缩放，见 {@link #px}）：
 * <ul>
 *   <li>{@link #TITLE} 32 粗 —— 一级·页面/弹窗大标题（影视操作页、替换页、应用库标题）</li>
 *   <li>{@link #L1} 28 粗 —— 一级·主内容（菜单 Tab、海报/频道/应用名、搜索输入、列表行、筛选下拉项）</li>
 *   <li>{@link #L2} 20 —— 二级·辅助信息（筛选芯片、分区标题、提示、空态、卡片副文本）</li>
 *   <li>{@link #L3} 15 —— 三级·弱化信息（计数、状态、操作说明等）</li>
 * </ul>
 *
 * <p>颜色四档：{@link #PRIMARY} 白 / {@link #SECONDARY} 85% 白 / {@link #TERTIARY} 60% 白，
 * 选中与高亮文字一律 {@link #ACCENT} 金；金底上的字用 {@link #ON_ACCENT} 深棕反色。
 *
 * <p>针对电视的专门取舍：
 * <ul>
 *   <li>下限 14dp：客厅三米外更小的字不可读，任何层级不许低于它；</li>
 *   <li>一级一律粗体：细笔画在电视上远看发虚；</li>
 *   <li>相邻层级差 ≥5dp 且隔一档透明度：主次一眼可辨，不靠猜；</li>
 *   <li>界面多为中文短词：主内容单行 + 末尾省略，不折行不换页。</li>
 * </ul>
 */
final class TvType {

    /** 一级·页面/弹窗大标题。 */
    static final int TITLE = 32;
    /** 一级·主内容。 */
    static final int L1 = 28;
    /** 二级·辅助信息。 */
    static final int L2 = 20;
    /** 三级·弱化信息。 */
    static final int L3 = 15;
    /** 字号下限：再小在三米外就不可读了。 */
    static final int MIN = 14;

    /** 一级常态：纯白。 */
    static final int PRIMARY = 0xFFFFFFFF;
    /** 二级常态：85% 白。 */
    static final int SECONDARY = 0xD9FFFFFF;
    /** 三级常态：60% 白（暗底上仍有约 3:1 对比度）。 */
    static final int TERTIARY = 0x99FFFFFF;
    /** 选中/高亮文字：金色（与菜单、筛选条的金色系一致）。 */
    static final int ACCENT = 0xFFFFD166;
    /** 金底反色字：深棕。 */
    static final int ON_ACCENT = 0xFF3A2400;
    /** 金色轻染底：20% 金，用于选中芯片/聚焦描边等大面积弱底色。 */
    static final int ACCENT_WASH = 0x33FFD166;

    private TvType() {
    }

    /** 1080p 基准字号换算成这台电视的像素：字号 dp × 屏幕密度 × 分辨率缩放（1~2 封顶）。 */
    static int px(Context ctx, float sizeDp) {
        if (ctx == null) return Math.round(sizeDp);
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        float scale = Math.min(2f, Math.max(1f,
                Math.min(dm.widthPixels, dm.heightPixels) / 1080f));
        return Math.round(sizeDp * dm.density * scale);
    }

    /** 套用一级字（TITLE/L1）：粗体 + 指定颜色；保留 TextView 已有的自定义字体。 */
    static void primary(TextView tv, int sizeDp, int color) {
        apply(tv, sizeDp, color, true);
    }

    /** 套用二/三级字（L2/L3）：常规字重 + 指定颜色。 */
    static void secondary(TextView tv, int sizeDp, int color) {
        apply(tv, sizeDp, color, false);
    }

    /** 只改字号不改字重与颜色（自动缩窄等特殊场景用）。 */
    static void size(TextView tv, int sizeDp) {
        if (tv == null) return;
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(tv.getContext(), Math.max(MIN, sizeDp)));
    }

    static void apply(TextView tv, int sizeDp, int color, boolean bold) {
        if (tv == null) return;
        size(tv, sizeDp);
        tv.setTextColor(color);
        tv.setTypeface(tv.getTypeface(), bold ? Typeface.BOLD : Typeface.NORMAL);
    }

    /** 主内容单行 + 末尾省略：电视上的中文短词不折行。 */
    static void oneLine(TextView tv) {
        if (tv == null) return;
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
    }
}
