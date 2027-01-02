package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 首页常驻横向菜单：当前桌面 | 直播 | 影视 | 剧集 | 综艺 | 音乐 | 儿童 | 纪录片 | 播放历史 | 综合搜索。
 *
 * <p>进入影视等分类 Tab 时隐藏整个顶栏、全屏显示，菜单黑底撑满全宽、清晰大字体（目标 28px，
 * 超出格宽自动降字号）；分类内容区顶部自带一行筛选条（维度与候选项均由该分类真实数据生成，
 * 按有用性筛选），下键先到筛选条、再下键进海报墙；海报墙铺满内容区、片名同样自适应大字号；
 * 背景使用当前海报的极小模糊图叠加黑底遮住杂乱壁纸。版式以 1080p 短边等比缩放，
 * 适配 720p / 1080p / 4K。
 */
final class HomeTabs {

    interface Host {
        /** 从菜单条按「下」进入当前桌面时，把焦点交给应用网格。 */
        void enterDesktop();

        /** 切到影视 Tab 时收起桌面应用卡片的悬浮高亮。 */
        void hideGlass();

        /** 影视全屏时暂停动态壁纸，回到桌面再恢复，降低 CPU/GPU 占用。 */
        void setWallpaperActive(boolean active);
    }

    private static final String[] LABELS = {"当前桌面", "直播", "影视", "剧集", "综艺", "音乐", "儿童", "纪录片", "综合搜索"};
    private static final String[] EMOJI = {"🏠", "📡", "🎬", "📺", "🎤", "🎵", "🧒", "🎥", "🔍"};
    private static final int LIVE_TAB = 1;
    /** 播放历史不在横向菜单里，由顶栏「播放历史」按钮进入；编号排在菜单之后，与筛选数组的 9 项对齐。 */
    private static final int HISTORY_VIEW = LABELS.length;
    // 颜色与字阶统一走 TvType（全局字体规划）：金色选中、白/85%/60% 三档层级。
    private static final int COLOR_SELECTED_TEXT = TvType.ACCENT;
    private static final int COLOR_PLAIN_TEXT = TvType.PRIMARY;
    private static final int COLOR_FOCUS_TEXT = TvType.ON_ACCENT;
    /** 金色高亮底上的深色字：菜单、筛选条与下拉聚焦项统一用这套金色系，避免灰底压白字。 */
    private static final int COLOR_FOCUS_BG = 0xE6FFD166;
    private static final int COLUMNS = 5;
    private static final int ROWS = 3;
    private static final int MENU_FONT_PX = TvType.L1;
    private static final int POSTER_FONT_PX = TvType.L1;
    private static final int MAX_DIMS = 5;

    private final Activity activity;
    private final Host host;
    private final float density;
    /** 分辨率比例：1080p 为 1.0，720p 约 0.67，4K 约 2.0（封顶 2.0）。 */
    private final float scale;
    private final LinearLayout menu;
    private final View headerRow;
    private final View topBar;
    private final LinearLayout homeContent;
    private final int contentPadStart;
    private final int contentPadTop;
    private final int contentPadEnd;
    private final int contentPadBottom;
    private final View grid;
    private final View glass;
    private final View weather;
    private final View tabPanel;
    private final View tabBody;
    private final TextView tabEmpty;
    private final ImageView tabBg;
    private final RecyclerView wall;
    private final RecyclerView liveGrid;
    private final RecyclerView historyGrid;
    private final View searchBox;
    private final EditText searchInput;
    private final View filterBarScroll;
    private final LinearLayout filterBar;
    private final ScrollView filterPanel;
    private final LinearLayout filterList;
    private final TextView[] tabs = new TextView[LABELS.length];
    private final TextView[] dimTabs = new TextView[MAX_DIMS];
    private final List<TextView> optionViews = new ArrayList<>();
    private final List<String> optionLabels = new ArrayList<>();
    private final WallAdapter wallAdapter;
    private final LiveAdapter liveAdapter;
    private final HistoryAdapter historyAdapter;
    private final Map<Integer, List<WallAdapter.Item>> poolCache = new HashMap<>();
    private final Map<String, List<WallAdapter.Item>> collectionCache = new HashMap<>();
    private final Map<Integer, String> activeFilters = new HashMap<>();

    private int selected = 0;
    private int filterDim = 0;
    private boolean filterOpen;
    private boolean initialized;
    private int loadToken = 0;
    private int liveToken = 0;
    private int historyToken = 0;
    private int cardHeight;
    private int liveCardHeight;
    private String lastBgUrl;
    private List<WallAdapter.Item> pool = new ArrayList<>();
    private List<String[]> liveChannels = new ArrayList<>();
    private boolean liveLoaded;

    HomeTabs(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        this.density = dm.density;
        float byShort = Math.min(dm.widthPixels, dm.heightPixels) / 1080f;
        this.scale = Math.max(0.7f, Math.min(2f, byShort));

        this.menu = activity.findViewById(R.id.homeMenu);
        this.headerRow = activity.findViewById(R.id.headerRow);
        this.topBar = activity.findViewById(R.id.topBar);
        this.homeContent = activity.findViewById(R.id.homeContent);
        this.contentPadStart = homeContent.getPaddingStart();
        this.contentPadTop = homeContent.getPaddingTop();
        this.contentPadEnd = homeContent.getPaddingEnd();
        this.contentPadBottom = homeContent.getPaddingBottom();
        this.grid = activity.findViewById(R.id.grid);
        this.glass = activity.findViewById(R.id.glass);
        this.weather = activity.findViewById(R.id.homeWeather);
        this.tabPanel = activity.findViewById(R.id.tabPanel);
        this.tabBody = activity.findViewById(R.id.tabBody);
        this.tabEmpty = activity.findViewById(R.id.tabEmpty);
        // 空态提示（加载中/无结果）：二级辅助字，85% 白。
        TvType.secondary(this.tabEmpty, TvType.L2, TvType.SECONDARY);
        this.tabBg = activity.findViewById(R.id.tabBg);
        this.wall = activity.findViewById(R.id.tabWall);
        this.liveGrid = activity.findViewById(R.id.liveGrid);
        this.historyGrid = activity.findViewById(R.id.historyGrid);
        this.searchBox = activity.findViewById(R.id.tabSearch);
        this.searchInput = activity.findViewById(R.id.tabSearchInput);
        this.filterBarScroll = activity.findViewById(R.id.filterBarScroll);
        this.filterBar = activity.findViewById(R.id.filterBar);
        this.filterPanel = activity.findViewById(R.id.filterPanel);
        this.filterList = activity.findViewById(R.id.filterList);
        TextView searchGo = activity.findViewById(R.id.tabSearchGo);

        wallAdapter = new WallAdapter();
        wall.setLayoutManager(new GridLayoutManager(activity, COLUMNS));
        wall.setAdapter(wallAdapter);
        wall.setHasFixedSize(true);
        wall.setItemViewCacheSize(4);
        wall.addItemDecoration(new SpaceDecoration());
        wall.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot || r - l != or - ol) {
                int next = computeCardHeight();
                if (Math.abs(next - cardHeight) > 2) {
                    cardHeight = next;
                    wallAdapter.notifyDataSetChanged();
                }
            }
        });

        liveAdapter = new LiveAdapter();
        liveGrid.setLayoutManager(new GridLayoutManager(activity, COLUMNS));
        liveGrid.setAdapter(liveAdapter);
        liveGrid.setHasFixedSize(true);
        liveGrid.setItemViewCacheSize(6);
        liveGrid.addItemDecoration(new SpaceDecoration());
        liveGrid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot || r - l != or - ol) {
                int next = computeLiveCardHeight();
                if (Math.abs(next - liveCardHeight) > 2) {
                    liveCardHeight = next;
                    liveAdapter.notifyDataSetChanged();
                }
            }
        });

        historyAdapter = new HistoryAdapter();
        historyGrid.setLayoutManager(new GridLayoutManager(activity, COLUMNS));
        historyGrid.setAdapter(historyAdapter);
        historyGrid.setHasFixedSize(true);
        historyGrid.setItemViewCacheSize(4);
        historyGrid.addItemDecoration(new SpaceDecoration());
        historyGrid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot || r - l != or - ol) {
                int next = computeCardHeight();
                if (Math.abs(next - cardHeight) > 2) {
                    cardHeight = next;
                    historyAdapter.notifyDataSetChanged();
                }
            }
        });

        buildMenu();
        buildFilterBar();
        applyResponsivePadding();
        menu.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitMenuFonts());
        searchGo.setOnClickListener(v -> submitSearch());
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            submitSearch();
            return true;
        });
        select(0, false);
        initialized = true;
    }

    /** dp 尺寸按屏幕分辨率等比换算成 px，保证 720p / 1080p / 4K 的视觉比例一致。 */
    private int px(float dp) {
        return Math.round(dp * density * scale);
    }

    /** 目标字号尽量放大，但绝不撑破给定宽度：逐 px 回退到能放下为止。 */
    private int autoFitText(TextView tv, String text, int maxWidth, int targetPx) {
        if (tv == null || text == null || maxWidth <= 0) return targetPx;
        int size = targetPx;
        int min = px(14);
        android.text.TextPaint paint = tv.getPaint();
        float old = paint.getTextSize();
        while (size > min) {
            paint.setTextSize(size);
            if (paint.measureText(text) <= maxWidth) break;
            size -= 1;
        }
        paint.setTextSize(old);
        if (Math.abs(tv.getTextSize() - size) > 0.5f) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        }
        return size;
    }

    private void applyResponsivePadding() {
        int menuH = px(64);
        menu.setMinimumHeight(menuH);
        if (tabBody != null) tabBody.setPadding(px(10), px(10), px(10), px(10));
        int gap = px(10);
        wall.setPadding(gap / 2, gap / 2, gap / 2, gap / 2);
        liveGrid.setPadding(gap / 2, gap / 2, gap / 2, gap / 2);
        historyGrid.setPadding(gap / 2, gap / 2, gap / 2, gap / 2);
        if (filterPanel != null) {
            ViewGroup.LayoutParams lp = filterPanel.getLayoutParams();
            if (lp != null) {
                lp.width = px(360);
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                filterPanel.setLayoutParams(lp);
            }
        }
        if (searchBox != null) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) searchBox.getLayoutParams();
            if (lp != null) {
                lp.topMargin = px(28);
                searchBox.setLayoutParams(lp);
            }
            View go = activity.findViewById(R.id.tabSearchGo);
            int h = px(64);
            ViewGroup.LayoutParams ip = searchInput.getLayoutParams();
            if (ip != null) { ip.height = h; searchInput.setLayoutParams(ip); }
            // 搜索输入与按钮：一级主内容字，纯白。
            TvType.primary(searchInput, TvType.L1, TvType.PRIMARY);
            if (go != null) {
                ViewGroup.LayoutParams gp = go.getLayoutParams();
                if (gp != null) { gp.height = h; go.setLayoutParams(gp); }
                TvType.primary((TextView) go, TvType.L1, TvType.PRIMARY);
            }
        }
        cardHeight = computeCardHeight();
        liveCardHeight = computeLiveCardHeight();
        wall.post(() -> {
            int next = computeCardHeight();
            if (Math.abs(next - cardHeight) > 2) {
                cardHeight = next;
                wallAdapter.notifyDataSetChanged();
            }
        });
    }

    private int computeCardHeight() {
        int usable = wall.getHeight() > 0 ? wall.getHeight()
                : activity.getResources().getDisplayMetrics().heightPixels
                - px(64) - px(74) - px(20);
        int gap = px(10);
        return Math.max(px(90), Math.min(px(420), Math.round((usable - gap * (ROWS - 1)) / (float) ROWS)));
    }

    private int computeLiveCardHeight() {
        int usable = liveGrid.getHeight() > 0 ? liveGrid.getHeight()
                : activity.getResources().getDisplayMetrics().heightPixels
                - px(64) - px(74) - px(20);
        int gap = px(10);
        int rows = 4;
        return Math.max(px(90), Math.min(px(210), Math.round((usable - gap * (rows - 1)) / (float) rows)));
    }

    private TextView makeMenuItem(String text) {
        TextView tab = new TextView(activity);
        tab.setText(text);
        tab.setTypeface(Typeface.DEFAULT_BOLD, Typeface.BOLD);
        tab.setSingleLine(true);
        tab.setEllipsize(TextUtils.TruncateAt.END);
        tab.setGravity(Gravity.CENTER);
        tab.setFocusable(true);
        tab.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(64), 1f);
        lp.leftMargin = px(6);
        lp.rightMargin = px(6);
        tab.setLayoutParams(lp);
        return tab;
    }

    private void buildMenu() {
        menu.removeAllViews();
        for (int i = 0; i < LABELS.length; i++) {
            final int idx = i;
            TextView tab = makeMenuItem(LABELS[i]);
            tab.setOnClickListener(v -> select(idx, true));
            tab.setOnFocusChangeListener((v, focused) -> paintMenu());
            tabs[i] = tab;
            menu.addView(tab);
            if (i < LABELS.length - 1) {
                // 菜单项之间的竖向分割线：独立 View，不占 TextView 索引，左右键仍按 tabs[] 走。
                View divider = new View(activity);
                divider.setBackgroundColor(0x40FFFFFF);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(1), px(28));
                lp.gravity = Gravity.CENTER_VERTICAL;
                divider.setLayoutParams(lp);
                menu.addView(divider);
            }
        }
    }

    private void fitMenuFonts() {
        // 整行统一字号：按最宽标签的适配结果定一行的大小，避免「纪录片/综合搜索」比两字 Tab 小一圈。
        int screenW = activity.getResources().getDisplayMetrics().widthPixels;
        int pad = menu.getPaddingStart() + menu.getPaddingEnd() + LABELS.length * px(12)
                + (LABELS.length - 1) * px(1);
        int slot = (screenW - pad) / Math.max(1, LABELS.length);
        int target = px(MENU_FONT_PX);
        android.text.TextPaint paint = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        int uniform = target;
        for (String label : LABELS) {
            int size = target;
            paint.setTextSize(size);
            while (size > px(14) && paint.measureText(label) > slot - px(8)) {
                size -= 1;
                paint.setTextSize(size);
            }
            uniform = Math.min(uniform, size);
        }
        for (TextView t : tabs) {
            if (Math.abs(t.getTextSize() - uniform) > 0.5f) {
                t.setTextSize(TypedValue.COMPLEX_UNIT_PX, uniform);
            }
        }
    }

    private void paintMenu() {
        for (int i = 0; i < tabs.length; i++) {
            TextView tab = tabs[i];
            boolean active = i == selected;
            boolean focused = tab.isFocused();
            tab.setTextColor(focused ? COLOR_FOCUS_TEXT : active ? COLOR_SELECTED_TEXT : COLOR_PLAIN_TEXT);
            tab.setBackground(menuBg(active, focused));
            tab.setScaleX(focused ? 1.03f : 1f);
            tab.setScaleY(focused ? 1.03f : 1f);
        }
        fitMenuFonts();
    }

    /** 菜单项形状：圆角描边块，常态淡底、选中金框、聚焦金底。 */
    private GradientDrawable menuBg(boolean active, boolean focused) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(12));
        bg.setStroke(px(1), focused ? COLOR_FOCUS_BG : active ? 0x66FFD166 : 0x33FFFFFF);
        int base = active ? TvType.ACCENT_WASH : 0x14FFFFFF;
        bg.setColor(focused ? COLOR_FOCUS_BG : base);
        return bg;
    }

    private void buildFilterBar() {
        filterBar.removeAllViews();
        for (int i = 0; i < dimTabs.length; i++) {
            TextView chip = new TextView(activity);
            chip.setTypeface(Typeface.DEFAULT_BOLD, Typeface.BOLD);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER);
            chip.setFocusable(true);
            chip.setClickable(true);
            final int idx = i;
            chip.setOnClickListener(v -> openDimension(idx));
            chip.setOnFocusChangeListener((v, focused) -> paintFilterBar());
            dimTabs[i] = chip;
            filterBar.addView(chip);
        }
    }

    private boolean hasFilterBar(int tab) {
        return FilmFilterData.hasFilters(tab);
    }

    /** 按当前分类的有效维度数与屏幕宽度布局筛选条芯片。 */
    private void updateFilterBar() {
        String[] labels = FilmFilterData.DIM_LABELS[selected];
        boolean show = hasFilterBar(selected);
        filterBarScroll.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        int n = labels.length;
        int screenW = activity.getResources().getDisplayMetrics().widthPixels;
        int gap = px(8);
        int chipW = Math.max(px(170), Math.min(px(320),
                (screenW - px(20) - gap * (n - 1)) / n));
        for (int i = 0; i < dimTabs.length; i++) {
            TextView chip = dimTabs[i];
            chip.setVisibility(i < n ? View.VISIBLE : View.GONE);
            if (i < n) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(chipW, px(56));
                lp.setMarginEnd(gap);
                chip.setLayoutParams(lp);
                paintDimChip(i);
            }
        }
    }

    private void paintDimChip(int i) {
        TextView chip = dimTabs[i];
        String label = FilmFilterData.DIM_LABELS[selected][i];
        String val = activeFilters.get(i);
        String text = label + "：" + (val == null ? FilmFilterData.ALL : val);
        chip.setText(text);
        chip.setPadding(px(10), px(4), px(10), px(4));
        boolean focused = chip.isFocused();
        boolean hasValue = hasDimValue(i);
        chip.setTextColor(focused ? COLOR_FOCUS_TEXT : hasValue ? COLOR_SELECTED_TEXT : COLOR_PLAIN_TEXT);
        chip.setBackground(filterChipBg(focused, hasValue));
        // 筛选芯片是二级辅助控件：L2 字号，粗体，太长自动缩窄。
        autoFitText(chip, text, chip.getWidth() > 0 ? chip.getWidth() - px(20) : px(300), TvType.px(activity, TvType.L2));
    }

    private boolean hasDimValue(int i) {
        String val = activeFilters.get(i);
        return val != null && !FilmFilterData.ALL.equals(val);
    }

    private GradientDrawable filterChipBg(boolean focused, boolean hasValue) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(8));
        bg.setColor(focused ? COLOR_FOCUS_BG : (hasValue ? TvType.ACCENT_WASH : 0x22000000));
        return bg;
    }

    private void paintFilterBar() {
        String[] labels = FilmFilterData.DIM_LABELS[selected];
        for (int i = 0; i < dimTabs.length; i++) {
            if (i < labels.length) paintDimChip(i);
        }
        for (int i = 0; i < optionViews.size(); i++) {
            TextView opt = optionViews.get(i);
            boolean focused = opt.isFocused();
            boolean chosen = FilmFilterData.ALL.equals(optionLabels.get(i))
                    ? !activeFilters.containsKey(filterDim)
                    : optionLabels.get(i).equals(activeFilters.get(filterDim));
            opt.setTextColor(focused ? COLOR_FOCUS_TEXT : chosen ? COLOR_SELECTED_TEXT : COLOR_PLAIN_TEXT);
            opt.setBackgroundColor(focused ? TvType.ACCENT : Color.TRANSPARENT);
        }
    }

    private void renderFilterOptions() {
        filterList.removeAllViews();
        optionViews.clear();
        optionLabels.clear();
        if (!hasFilterBar(selected) || pool.isEmpty()) return;
        int dimType = FilmFilterData.DIM_TYPES[selected][filterDim];
        List<String> opts = FilmFilterData.options(pool, dimType, 10);
        String active = activeFilters.get(filterDim);
        if (active != null && !opts.contains(active)) opts.add(active);
        optionLabels.addAll(opts);
        int width = px(360) - px(16);
        for (int i = 0; i < opts.size(); i++) {
            final int idx = i;
            TextView opt = new TextView(activity);
            opt.setTypeface(Typeface.DEFAULT_BOLD, Typeface.BOLD);
            opt.setSingleLine(true);
            opt.setGravity(Gravity.CENTER_VERTICAL);
            opt.setPadding(px(18), px(10), px(18), px(10));
            opt.setFocusable(true);
            opt.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = px(2);
            opt.setLayoutParams(lp);
            opt.setText(opts.get(i));
            // 下拉选项是一级主内容（用户逐项选择的列表）：L1 字号。
            autoFitText(opt, opts.get(i), width - px(36), TvType.px(activity, TvType.L1));
            opt.setOnClickListener(v -> chooseFilterOption(idx));
            opt.setOnFocusChangeListener((v, focused) -> paintFilterBar());
            optionViews.add(opt);
            filterList.addView(opt);
        }
    }

    private void focusOption(int index) {
        if (optionViews.isEmpty()) return;
        final int idx = Math.max(0, Math.min(index, optionViews.size() - 1));
        filterList.post(() -> {
            if (idx < optionViews.size()) optionViews.get(idx).requestFocus();
        });
    }

    private int focusedOptionIndex() {
        View f = activity.getCurrentFocus();
        for (int i = 0; i < optionViews.size(); i++) {
            if (optionViews.get(i) == f) return i;
        }
        return -1;
    }

    private int activeOptionIndex() {
        String active = activeFilters.get(filterDim);
        if (active != null) {
            for (int i = 0; i < optionLabels.size(); i++) {
                if (active.equals(optionLabels.get(i))) return i;
            }
        }
        return 0;
    }

    private void openDimension(int dim) {
        if (!hasFilterBar(selected) || pool.isEmpty()) return;
        int n = FilmFilterData.DIM_LABELS[selected].length;
        filterDim = Math.max(0, Math.min(dim, n - 1));
        filterOpen = true;
        renderFilterOptions();
        filterPanel.setTranslationY(menu.getBottom() + px(10) + filterBar.getHeight() + px(4));
        filterPanel.setVisibility(View.VISIBLE);
        paintFilterBar();
        focusOption(activeOptionIndex());
    }

    private void closeFilter(boolean focusChip) {
        filterOpen = false;
        filterPanel.setVisibility(View.GONE);
        if (focusChip && filterDim < dimTabs.length) dimTabs[filterDim].requestFocus();
    }

    private void chooseFilterOption(int index) {
        if (index < 0 || index >= optionLabels.size()) return;
        String val = optionLabels.get(index);
        if (FilmFilterData.ALL.equals(val)) activeFilters.remove(filterDim);
        else activeFilters.put(filterDim, val);
        closeFilter(true);
        applyFilters(false);
    }

    private int filterDimIndex() {
        View f = activity.getCurrentFocus();
        int dims = selected < FilmFilterData.DIM_LABELS.length ? FilmFilterData.DIM_LABELS[selected].length : 0;
        for (int i = 0; i < dims; i++) {
            if (dimTabs[i] == f) return i;
        }
        return filterDim;
    }

    int selected() {
        return selected;
    }

    /** 顶栏「播放历史」入口：历史视图没有对应菜单项，由顶栏按钮直接打开。 */
    void openHistory() {
        select(HISTORY_VIEW, true);
    }

    /** 聚焦当前选中菜单项；历史视图不在菜单内，改为聚焦历史网格。 */
    private void focusSelectedTab() {
        if (selected >= 0 && selected < tabs.length) tabs[selected].requestFocus();
        else focusHistoryGrid();
    }

    /** 影视操作页「综合搜索」返回：切到综合搜索 Tab 并聚焦输入框。 */
    void openSearch() {
        select(LABELS.length - 1, false);
        searchInput.requestFocus();
    }

    /** 影视等分类 Tab 隐藏顶栏全屏显示；回到「当前桌面」恢复原顶栏与壁纸留白。 */
    private void applyFullscreen(boolean full) {
        if (topBar != null) topBar.setVisibility(full ? View.GONE : View.VISIBLE);
        if (headerRow != null) headerRow.setVisibility(full ? View.GONE : View.VISIBLE);
        homeContent.setPaddingRelative(full ? 0 : contentPadStart, full ? 0 : contentPadTop,
                full ? 0 : contentPadEnd, full ? 0 : contentPadBottom);
        menu.setBackgroundResource(full ? R.drawable.home_menu_bg : 0);
        menu.setPadding(full ? 0 : px(16), full ? 0 : px(6), full ? 0 : px(16), full ? 0 : px(6));
        if (initialized) host.setWallpaperActive(!full);
    }

    void select(int index, boolean focusMenu) {
        if (filterOpen) closeFilter(false);
        boolean wasDesktop = selected == 0;
        selected = Math.max(0, Math.min(index, HISTORY_VIEW));
        activeFilters.clear();
        filterDim = 0;
        boolean desktop = selected == 0;
        applyFullscreen(!desktop);
        paintMenu();
        if (!desktop) host.hideGlass();
        if (glass != null) glass.setVisibility(desktop ? View.VISIBLE : View.GONE);
        grid.setVisibility(desktop ? View.VISIBLE : View.GONE);
        if (!desktop) grid.clearFocus();
        if (weather != null) {
            if (!desktop) {
                if (weather.getVisibility() == View.VISIBLE) {
                    weather.setTag(R.id.homeWeather, Boolean.TRUE);
                    weather.setVisibility(View.GONE);
                }
            } else if (Boolean.TRUE.equals(weather.getTag(R.id.homeWeather))) {
                weather.setTag(R.id.homeWeather, null);
                weather.setVisibility(View.VISIBLE);
            }
        }
        tabPanel.setVisibility(desktop ? View.GONE : View.VISIBLE);
        if (desktop) {
            loadToken++;
            setBackground(null);
            updateFilterBar();
            wallAdapter.setItems(new ArrayList<>());
            liveGrid.setVisibility(View.GONE);
            historyGrid.setVisibility(View.GONE);
            tabEmpty.setText("没有符合条件的影片，请调整筛选");
            tabPanel.setAlpha(1f);
            if (focusMenu) focusSelectedTab();
            return;
        }
        // 从桌面进入内容区时给一个轻微淡入，左右切 Tab 不重播，节奏更从容。
        if (wasDesktop) {
            tabPanel.setAlpha(0.88f);
            tabPanel.animate().cancel();
            tabPanel.animate().alpha(1f).setDuration(150).start();
        } else {
            tabPanel.animate().cancel();
            tabPanel.setAlpha(1f);
        }
        if (selected == LABELS.length - 1) {
            loadToken++;
            filterBarScroll.setVisibility(View.GONE);
            wall.setVisibility(View.GONE);
            liveGrid.setVisibility(View.GONE);
            historyGrid.setVisibility(View.GONE);
            tabEmpty.setVisibility(View.GONE);
            searchBox.setVisibility(View.VISIBLE);
            setBackground(null);
            if (focusMenu) focusSelectedTab();
            return;
        }
        if (selected == HISTORY_VIEW) {
            loadToken++;
            filterBarScroll.setVisibility(View.GONE);
            wall.setVisibility(View.GONE);
            liveGrid.setVisibility(View.GONE);
            searchBox.setVisibility(View.GONE);
            historyGrid.setVisibility(View.VISIBLE);
            setBackground(null);
            loadHistory(focusMenu);
            return;
        }
        if (selected == LIVE_TAB) {
            loadToken++;
            filterBarScroll.setVisibility(View.GONE);
            wall.setVisibility(View.GONE);
            historyGrid.setVisibility(View.GONE);
            searchBox.setVisibility(View.GONE);
            liveGrid.setVisibility(View.VISIBLE);
            setBackground(null);
            loadLiveChannels(false, focusMenu);
            if (focusMenu) focusSelectedTab();
            return;
        }
        wall.setVisibility(View.VISIBLE);
        liveGrid.setVisibility(View.GONE);
        historyGrid.setVisibility(View.GONE);
        searchBox.setVisibility(View.GONE);
        tabEmpty.setText("没有符合条件的影片，请调整筛选");
        updateFilterBar();
        loadPool(focusMenu);
    }

    /** 从领先影视本地服务拉取当前直播源的真实频道；结果按直播源缓存，切源后可强制刷新。 */
    private void loadLiveChannels(boolean force, boolean focusMenu) {
        final int token = ++liveToken;
        if (liveLoaded && !force && !liveChannels.isEmpty()) {
            liveAdapter.setItems(liveChannels);
            tabEmpty.setVisibility(View.GONE);
            return;
        }
        liveAdapter.setItems(new ArrayList<>());
        tabEmpty.setVisibility(View.VISIBLE);
        tabEmpty.setText("正在加载直播频道…");
        new Thread(() -> {
            String json = FilmSourceSwitcher.fetchLiveChannels(activity);
            List<String[]> parsed = new ArrayList<>();
            if (json != null) {
                try {
                    JSONArray arr = new JSONObject(json).optJSONArray("channels");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            String name = o.optString("n", "").trim();
                            if (name.isEmpty()) continue;
                            parsed.add(new String[]{o.optString("g", "").trim(), name});
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            final List<String[]> result = parsed;
            activity.runOnUiThread(() -> {
                if (token != liveToken || selected != LIVE_TAB) return;
                liveChannels = result;
                liveLoaded = !result.isEmpty();
                liveAdapter.setItems(result);
                tabEmpty.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
                if (result.isEmpty()) {
                    tabEmpty.setText("未获取到直播频道，请先在「添加源」里选择直播源");
                }
                if (focusMenu) menu.post(() -> focusSelectedTab());
            });
        }, "home-live-channels").start();
    }

    /** 加载当前分类的完整候选池（多合集），再按已选筛选条件过滤显示。 */
    private void loadPool(boolean focusMenu) {
        final int token = ++loadToken;
        List<WallAdapter.Item> cached = poolCache.get(selected);
        if (cached != null) {
            pool = cached;
            applyFilters(focusMenu);
            return;
        }
        tabEmpty.setVisibility(View.GONE);
        wall.setVisibility(View.VISIBLE);
        wallAdapter.setItems(placeholders());
        setBackground(null);
        final String[] collections = FilmFilterData.POOLS[selected];
        final List<List<WallAdapter.Item>> parts = new ArrayList<>();
        for (int i = 0; i < collections.length; i++) parts.add(null);
        final int[] remaining = {collections.length};
        for (int i = 0; i < collections.length; i++) {
            final int slot = i;
            final String col = collections[i];
            List<WallAdapter.Item> colCached = collectionCache.get(col);
            if (colCached != null) {
                parts.set(slot, colCached);
                if (--remaining[0] == 0 && token == loadToken) finishPool(parts, focusMenu);
                continue;
            }
            DoubanWall.fetchCollection(col, items -> {
                if (token != loadToken) return;
                List<WallAdapter.Item> mapped = new ArrayList<>();
                for (DoubanWall.Item it : items) {
                    mapped.add(new WallAdapter.Item(it.title, it.poster, it.meta,
                            it.year, it.genres, it.regions, it.collection, it.rating, EMOJI[selected]));
                }
                collectionCache.put(col, mapped);
                parts.set(slot, mapped);
                if (--remaining[0] == 0) finishPool(parts, focusMenu);
            });
        }
        if (focusMenu) {
            focusSelectedTab();
            menu.post(() -> focusSelectedTab());
        }
    }

    private void finishPool(List<List<WallAdapter.Item>> parts, boolean focusMenu) {
        pool = FilmFilterData.merge(parts, it -> it.name);
        poolCache.put(selected, pool);
        applyFilters(focusMenu);
    }

    private void applyFilters(boolean focusMenu) {
        List<WallAdapter.Item> show = new ArrayList<>();
        for (WallAdapter.Item it : pool) {
            if (FilmFilterData.matches(it, selected, activeFilters)) show.add(it);
        }
        tabEmpty.setVisibility(show.isEmpty() ? View.VISIBLE : View.GONE);
        wall.setVisibility(show.isEmpty() ? View.GONE : View.VISIBLE);
        wallAdapter.setItems(show);
        wall.scrollToPosition(0);
        // 筛选结果很少时不用单张海报铺满背景，避免整屏放大糊图；保持干净黑底。
        setBackground(show.size() >= 3 ? show.get(0).poster : null);
        paintFilterBar();
        if (focusMenu) menu.post(() -> focusSelectedTab());
    }

    private void setBackground(String poster) {
        if (poster == null || poster.isEmpty()) {
            lastBgUrl = null;
            tabBg.setVisibility(View.GONE);
            tabBg.setImageDrawable(null);
            return;
        }
        if (poster.equals(lastBgUrl)) return;
        lastBgUrl = poster;
        tabBg.setVisibility(View.VISIBLE);
        PosterLoader.loadBlurred(tabBg, poster);
    }

    private List<WallAdapter.Item> placeholders() {
        List<WallAdapter.Item> out = new ArrayList<>();
        for (int i = 0; i < COLUMNS * ROWS; i++) {
            out.add(new WallAdapter.Item("打开" + LABELS[selected], "", EMOJI[selected], ""));
        }
        return out;
    }

    /** 海报四周均匀留缝：相邻卡片间距为一个 gap，最外圈也有 gap/2 呼吸空间。 */
    private final class SpaceDecoration extends RecyclerView.ItemDecoration {
        @Override
        public void getItemOffsets(Rect out, View v, RecyclerView parent, RecyclerView.State state) {
            int half = px(5);
            out.set(half, half, half, half);
        }
    }

    private static boolean isConfirm(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    /** 在 dispatchKeyEvent 的最前面调用；只消费菜单条、筛选条、下拉与非桌面 Tab 的按键。 */
    boolean onKey(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (filterOpen) {
            int dimCount = selected < FilmFilterData.DIM_LABELS.length ? FilmFilterData.DIM_LABELS[selected].length : 0;
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (down) closeFilter(true);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) {
                    int next = filterDim + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                    if (next >= 0 && next < dimCount) {
                        filterDim = next;
                        renderFilterOptions();
                        paintFilterBar();
                        focusOption(activeOptionIndex());
                    }
                }
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP && down) {
                focusOption(Math.max(0, focusedOptionIndex() - 1));
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && down) {
                focusOption(Math.min(focusedOptionIndex() + 1, optionViews.size() - 1));
                return true;
            }
            if (isConfirm(code) && down) {
                chooseFilterOption(focusedOptionIndex());
                return true;
            }
            return false;
        }

        boolean inMenu = focusInMenu();
        boolean inBar = focusInFilterBar();
        if (!inMenu && !inBar && !focusInContent()) {
            // 从影视等 App 回到桌面后焦点可能为空或残留在已隐藏的网格卡片上：补回菜单，
            // 让第一次方向键就能切 Tab。但焦点在顶栏按钮等可见控件上时不能补——每个按键
            // 的抬起事件也会走到这里，若补回，按「上」刚落到顶栏的焦点会被立刻抢回菜单。
            View cur = activity.getCurrentFocus();
            if (cur == null || !cur.isShown() || !cur.isFocusable()) {
                focusSelectedTab();
                inMenu = focusInMenu();
            }
        }
        if (!inMenu && !inBar && selected == 0) return false;

        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (selected != 0) {
                if (down) select(0, true);
                return true;
            }
            return false;
        }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            boolean forward = code == KeyEvent.KEYCODE_DPAD_RIGHT;
            if (inBar) {
                if (down) {
                    int next = filterDimIndex() + (forward ? 1 : -1);
                    int n = FilmFilterData.DIM_LABELS[selected].length;
                    if (next >= 0 && next < n) {
                        filterDim = next;
                        dimTabs[next].requestFocus();
                    }
                }
                return true;
            }
            if (!inMenu) return false;
            int cur = menuChildIndex(activity.getCurrentFocus());
            if (cur < 0) cur = Math.min(selected, LABELS.length - 1);
            int next = cur + (forward ? 1 : -1);
            if (next < 0 || next >= LABELS.length) return true;
            if (down) {
                tabs[next].requestFocus();
                select(next, false);
            }
            return true;
        }
        if (isConfirm(code)) {
            if (inBar) {
                if (down) openDimension(filterDimIndex());
                return true;
            }
            if (!inMenu) return false;
            int cur = menuChildIndex(activity.getCurrentFocus());
            if (down && cur >= 0) select(cur, true);
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN && down) {
            if (inMenu) {
                if (selected == 0) host.enterDesktop();
                else if (selected == LABELS.length - 1) searchInput.requestFocus();
                else if (selected == LIVE_TAB) focusLiveGrid();
                else if (selected == HISTORY_VIEW) focusHistoryGrid();
                else if (hasFilterBar(selected)) focusFilterBar();
                else focusWall();
                return true;
            }
            if (inBar) {
                focusWall();
                return true;
            }
            return false;
        }
        if (code == KeyEvent.KEYCODE_DPAD_UP && down) {
            if (inBar) {
                focusSelectedTab();
                return true;
            }
            if (inMenu) return false;
            // 历史视图没有对应菜单项，向上先回到菜单首项；按返回键才退出到当前桌面。
            if (selected == HISTORY_VIEW) {
                tabs[0].requestFocus();
                return true;
            }
            if (hasFilterBar(selected)) focusFilterBar();
            else focusSelectedTab();
            return true;
        }
        return false;
    }

    /** 菜单行列现在穿插了竖分割线 View，只把 TextView 计入菜单项序号。 */
    private int menuChildIndex(View v) {
        int idx = 0;
        for (int i = 0; i < menu.getChildCount(); i++) {
            View child = menu.getChildAt(i);
            if (child == v) return idx;
            if (child instanceof TextView) idx++;
        }
        return -1;
    }

    void focusMenu() {
        focusSelectedTab();
    }

    /** 窗口重新获得焦点时调用：仅在焦点为空或残留在已隐藏控件上时补回菜单（顶栏等可见焦点不动）。 */
    void restoreFocusIfNeeded() {
        if (filterOpen) {
            focusOption(activeOptionIndex());
        } else if (!focusInMenu() && !focusInContent()) {
            View cur = activity.getCurrentFocus();
            if (cur == null || !cur.isShown() || !cur.isFocusable()) focusMenu();
        }
    }

    private boolean focusInMenu() {
        return focusInside(menu);
    }

    private boolean focusInFilterBar() {
        return filterBarScroll.getVisibility() == View.VISIBLE && focusInside(filterBar);
    }

    /** 焦点是否落在当前可见的筛选条、应用网格、海报墙或搜索框内（这些区域的方向键交回原逻辑）。 */
    private boolean focusInContent() {
        return focusInFilterBar()
                || (grid.getVisibility() == View.VISIBLE && focusInside(grid))
                || (wall.getVisibility() == View.VISIBLE && focusInside(wall))
                || (liveGrid.getVisibility() == View.VISIBLE && focusInside(liveGrid))
                || (historyGrid.getVisibility() == View.VISIBLE && focusInside(historyGrid))
                || (searchBox.getVisibility() == View.VISIBLE && focusInside(searchBox));
    }

    private boolean focusInside(View root) {
        if (root == null) return false;
        View f = activity.getCurrentFocus();
        while (f != null) {
            if (f == root) return true;
            ViewParent p = f.getParent();
            f = (p instanceof View) ? (View) p : null;
        }
        return false;
    }

    private void focusFilterBar() {
        filterBar.post(() -> {
            int n = FilmFilterData.DIM_LABELS[selected].length;
            int idx = Math.max(0, Math.min(filterDim, n - 1));
            if (idx < dimTabs.length) dimTabs[idx].requestFocus();
        });
    }

    private void focusWall() {
        wall.post(() -> {
            RecyclerView.ViewHolder vh = wall.findViewHolderForAdapterPosition(0);
            if (vh != null) vh.itemView.requestFocus();
        });
    }

    private void focusLiveGrid() {
        liveGrid.post(() -> {
            RecyclerView.ViewHolder vh = liveGrid.findViewHolderForAdapterPosition(0);
            if (vh != null) vh.itemView.requestFocus();
        });
    }

    private void focusHistoryGrid() {
        historyGrid.post(() -> {
            RecyclerView.ViewHolder vh = historyGrid.findViewHolderForAdapterPosition(0);
            if (vh != null) vh.itemView.requestFocus();
        });
    }

    /** 读取领先影视的真实播放历史（影视端本地服务 do=history）；每次进入该 Tab 都刷新。 */
    private void loadHistory(boolean focusMenu) {
        final int token = ++historyToken;
        historyAdapter.setItems(new ArrayList<>());
        tabEmpty.setVisibility(View.VISIBLE);
        tabEmpty.setText("正在加载播放历史…");
        new Thread(() -> {
            String json = FilmSourceSwitcher.fetchHistory(activity);
            final List<FilmHistory.Entry> result = json == null
                    ? new ArrayList<>() : FilmHistory.parse(json);
            activity.runOnUiThread(() -> {
                if (token != historyToken || selected != HISTORY_VIEW) return;
                historyAdapter.setItems(result);
                tabEmpty.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
                if (result.isEmpty()) {
                    tabEmpty.setText(json == null
                            ? "未读取到播放历史，请确认已安装领先影视"
                            : "还没有播放记录，在影视里看过之后会出现在这里");
                }
                if (focusMenu) {
                    if (!result.isEmpty()) focusHistoryGrid();
                    else menu.post(() -> tabs[0].requestFocus());
                }
            });
        }, "home-film-history").start();
    }

    /** 直播源切换后清掉频道缓存，下次进入或当前在直播 Tab 时重新拉取。 */
    void invalidateLiveChannels() {
        liveLoaded = false;
        liveChannels = new ArrayList<>();
        if (selected == LIVE_TAB) loadLiveChannels(true, false);
    }

    private void submitSearch() {
        String q = searchInput.getText().toString().trim();
        if (TextUtils.isEmpty(q)) {
            searchInput.requestFocus();
            return;
        }
        FilmCategoriesActivity.openFilm(activity, q);
    }

    /** 直播频道卡：黑底白色大字，点选直接让领先影视播放该频道。 */
    private final class LiveAdapter extends RecyclerView.Adapter<LiveAdapter.VH> {
        final List<String[]> items = new ArrayList<>();

        void setItems(List<String[]> next) {
            if (items == next || (items.isEmpty() && next.isEmpty())) return;
            items.clear();
            items.addAll(next);
            notifyDataSetChanged();
        }

        @Override
        public VH onCreateViewHolder(ViewGroup parent, int type) {
            return new VH(LayoutInflater.from(activity).inflate(R.layout.item_live_channel, parent, false));
        }

        @Override
        public void onBindViewHolder(VH h, int pos) {
            final String[] ch = items.get(pos);
            String group = ch[0];
            String name = ch[1];
            ViewGroup.LayoutParams lp = h.card.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = liveCardHeight > 0 ? liveCardHeight : computeLiveCardHeight();
            h.card.setLayoutParams(lp);
            int maxW = Math.max(px(80), liveGrid.getWidth() / COLUMNS - px(24));
            h.name.setTypeface(Typeface.DEFAULT_BOLD, Typeface.BOLD);
            autoFitText(h.name, name, maxW, px(POSTER_FONT_PX));
            h.name.setText(name);
            h.group.setText(group);
            h.group.setVisibility(group.isEmpty() ? View.GONE : View.VISIBLE);
            h.card.setOnFocusChangeListener((v, focused) -> {
                h.card.setScaleX(focused ? 1.04f : 1f);
                h.card.setScaleY(focused ? 1.04f : 1f);
                h.card.setBackgroundColor(focused ? 0x30FFD166 : 0x00000000);
                h.name.setTextColor(focused ? COLOR_SELECTED_TEXT : COLOR_PLAIN_TEXT);
            });
            h.card.setOnClickListener(v -> new Thread(() -> {
                boolean ok = FilmSourceSwitcher.playLiveChannel(activity, name);
                activity.runOnUiThread(() -> {
                    if (!ok) android.widget.Toast.makeText(activity.getApplicationContext(),
                            "播放失败：" + name, android.widget.Toast.LENGTH_SHORT).show();
                });
            }, "home-live-play").start());
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class VH extends RecyclerView.ViewHolder {
            final View card;
            final TextView name;
            final TextView group;

            VH(View v) {
                super(v);
                card = v.findViewById(R.id.liveCard);
                name = v.findViewById(R.id.liveName);
                group = v.findViewById(R.id.liveGroup);
            }
        }
    }

    /** 播放历史卡：海报 + 片名 + 「看到第几集 · 时间」，点选让领先影视打开详情页续播。 */
    private final class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.VH> {
        final List<FilmHistory.Entry> items = new ArrayList<>();

        void setItems(List<FilmHistory.Entry> next) {
            if (items == next || (items.isEmpty() && next.isEmpty())) return;
            items.clear();
            items.addAll(next);
            notifyDataSetChanged();
        }

        @Override
        public VH onCreateViewHolder(ViewGroup parent, int type) {
            return new VH(LayoutInflater.from(activity).inflate(R.layout.item_film_poster, parent, false));
        }

        @Override
        public void onBindViewHolder(VH h, int pos) {
            FilmHistory.Entry e = items.get(pos);
            ViewGroup.LayoutParams lp = h.card.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = cardHeight;
            h.card.setLayoutParams(lp);
            int nameMax = Math.max(px(60), historyGrid.getWidth() / COLUMNS - px(48));
            h.name.setTypeface(Typeface.DEFAULT_BOLD, Typeface.BOLD);
            autoFitText(h.name, e.name, nameMax, px(POSTER_FONT_PX));
            h.name.setText(e.name);
            String sub = e.subtitle();
            if (sub.isEmpty()) {
                h.meta.setVisibility(View.GONE);
            } else {
                h.meta.setVisibility(View.VISIBLE);
                h.meta.setText(sub);
            }
            h.emoji.setText("🕘");
            if (e.pic == null || e.pic.isEmpty()) {
                h.poster.setTag(null);
                h.poster.setImageDrawable(null);
                h.poster.setAlpha(0f);
            } else {
                h.poster.setAlpha(1f);
                PosterLoader.load(h.poster, e.pic);
            }
            h.card.setOnFocusChangeListener((v, focused) -> {
                v.setScaleX(focused ? 1.04f : 1f);
                v.setScaleY(focused ? 1.04f : 1f);
                v.setElevation(focused ? px(8) : 0);
            });
            h.card.setOnClickListener(v -> new Thread(() -> {
                boolean ok = FilmSourceSwitcher.playHistory(activity, e);
                if (!ok) {
                    activity.runOnUiThread(() -> android.widget.Toast.makeText(activity.getApplicationContext(),
                            "打开失败：" + e.name, android.widget.Toast.LENGTH_SHORT).show());
                }
            }, "home-history-play").start());
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class VH extends RecyclerView.ViewHolder {
            final View card;
            final TextView emoji;
            final TextView name;
            final TextView meta;
            final ImageView poster;

            VH(View v) {
                super(v);
                card = v.findViewById(R.id.poster);
                emoji = v.findViewById(R.id.emoji);
                name = v.findViewById(R.id.name);
                meta = v.findViewById(R.id.meta);
                poster = v.findViewById(R.id.posterImage);
            }
        }
    }

    private final class WallAdapter extends RecyclerView.Adapter<WallAdapter.VH> {
        final List<Item> items = new ArrayList<>();

        static final class Item implements FilmFilterData.Meta {
            final String name;
            final String poster;
            final String emoji;
            final String meta;
            final String year;
            final String[] genres;
            final String[] regions;
            final String collection;
            final double rating;

            Item(String name, String poster, String emoji, String meta) {
                this(name, poster, meta, "", new String[0], new String[0], "", 0, emoji);
            }

            Item(String name, String poster, String meta, String year,
                 String[] genres, String[] regions, String collection, double rating, String emoji) {
                this.name = name;
                this.poster = poster;
                this.emoji = emoji;
                this.meta = meta;
                this.year = year;
                this.genres = genres;
                this.regions = regions;
                this.collection = collection;
                this.rating = rating;
            }

            @Override public String year() { return year; }
            @Override public String[] genres() { return genres; }
            @Override public String[] regions() { return regions; }
            @Override public String collection() { return collection; }
            @Override public double rating() { return rating; }
        }

        void setItems(List<Item> next) {
            if (items == next || (items.isEmpty() && next.isEmpty())) return;
            items.clear();
            items.addAll(next);
            notifyDataSetChanged();
        }

        @Override
        public VH onCreateViewHolder(ViewGroup parent, int type) {
            return new VH(LayoutInflater.from(activity).inflate(R.layout.item_film_poster, parent, false));
        }

        @Override
        public void onBindViewHolder(VH h, int pos) {
            Item it = items.get(pos);
            ViewGroup.LayoutParams lp = h.card.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = cardHeight;
            h.card.setLayoutParams(lp);
            int nameMax = Math.max(px(60), wall.getWidth() / COLUMNS - px(48));
            h.name.setTypeface(Typeface.DEFAULT_BOLD, Typeface.BOLD);
            autoFitText(h.name, it.name, nameMax, px(POSTER_FONT_PX));
            autoFitText(h.meta, it.meta == null ? "" : it.meta, nameMax, px(16));
            h.emoji.setText(it.emoji);
            h.name.setText(it.name);
            if (it.meta == null || it.meta.isEmpty()) h.meta.setVisibility(View.GONE);
            else {
                h.meta.setVisibility(View.VISIBLE);
                h.meta.setText(it.meta);
            }
            if (it.poster == null || it.poster.isEmpty()) {
                h.poster.setTag(null);
                h.poster.setImageDrawable(null);
                h.poster.setAlpha(0f);
            } else {
                h.poster.setAlpha(1f);
                PosterLoader.load(h.poster, it.poster);
            }
            h.card.setOnFocusChangeListener((v, focused) -> {
                h.card.setScaleX(focused ? 1.04f : 1f);
                h.card.setScaleY(focused ? 1.04f : 1f);
                h.card.setElevation(focused ? px(8) : 0);
                if (focused && it.poster != null && !it.poster.isEmpty()) setBackground(it.poster);
            });
            h.card.setOnClickListener(v -> {
                String query = it.name.startsWith("打开") ? null : it.name;
                FilmCategoriesActivity.openFilm(activity, query);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class VH extends RecyclerView.ViewHolder {
            final View card;
            final TextView emoji;
            final TextView name;
            final TextView meta;
            final ImageView poster;

            VH(View v) {
                super(v);
                card = v.findViewById(R.id.poster);
                emoji = v.findViewById(R.id.emoji);
                name = v.findViewById(R.id.name);
                meta = v.findViewById(R.id.meta);
                poster = v.findViewById(R.id.posterImage);
            }
        }
    }
}
