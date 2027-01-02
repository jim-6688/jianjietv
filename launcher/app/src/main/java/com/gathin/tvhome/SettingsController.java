package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 桌面设置的全部交互逻辑，和「放在哪个窗口里」无关：首页右侧抽屉（HomeDrawer）和兼容用的
 * LauncherSettingsActivity 都用它接同一个布局，避免两套代码走偏。
 *
 * 参照 HaloTV 的双栏设置形态：左侧 7 个分类（桌面外观 / 应用与底栏 / 影视与直播 / 时间与天气 /
 * 遥控与交互 / 手机连接 / 关于与支持），右侧只显示当前分类的内容；按右键从分类栏进入内容，
 * 在最左列按左键回到分类栏。原有控件 id 与偏好键全部保留，老配置与主题覆盖继续生效。
 */
final class SettingsController {

    /** 谁承载这个面板：抽屉负责滑出/收起，Activity 负责 finish/setResult。 */
    interface Host {
        Activity activity();

        void close();

        void changed();

        /** No longer wired to any settings row (桌面设置里不再有「调整应用顺序」)，保留以满足宿主的 @Override。 */
        void reorder();

        void openSources();

        /** 打开系统的信号源切换菜单（HDMI / AV / 电视直播）。 */
        void openInputs();

        /** 打开电视原生系统设置。 */
        void openSystemSettings();

        /** 打开应用库（排序 / 隐藏 / 加入底栏）。 */
        void openAppLibrary();

        /** 打开播放历史页。 */
        void openHistory();

        /** 打开控制中心双栏面板。 */
        void openControlCenter();

        /** 天气城市变更后立即刷新首页天气。 */
        void reloadHomeWeather();
    }

    private static final int[] NAV_LABELS = {
            R.string.settings_nav_appearance, R.string.settings_nav_dock,
            R.string.settings_nav_film, R.string.settings_nav_clock,
            R.string.settings_nav_remote, R.string.settings_nav_phone,
            R.string.settings_nav_about
    };
    private static final int[] PAGES = {
            R.id.pageAppearance, R.id.pageDock, R.id.pageFilm, R.id.pageClock,
            R.id.pageRemote, R.id.pagePhone, R.id.pageAbout
    };
    private static final int[] TOGGLE_IDS = {
            R.id.wallpaperFilterChoice, R.id.dockNamesChoice, R.id.weatherThemeChoice,
            R.id.weatherEffectsChoice, R.id.weatherWallpaperChoice,
            R.id.magicWallpaperChoice, R.id.familyAlbumChoice,
            R.id.flipClockChoice, R.id.clockSpectrumChoice,
            R.id.magicSelectionChoice, R.id.rowWrapChoice,
            R.id.keySoundsChoice, R.id.usbReminderChoice,
            R.id.musicIslandChoice, R.id.controlContrastChoice,
            R.id.wallpaperAvoidCardsChoice, R.id.wallpaperQualityChoice
    };
    private static final int[] TOGGLE_LABELS = {
            R.string.wallpaper_filter_label, R.string.dock_show_names_label,
            R.string.weather_theme_link_label, R.string.weather_effects_label,
            R.string.weather_wallpaper_link_label,
            R.string.magic_wallpaper_label, R.string.family_album_label,
            R.string.flip_clock_label, R.string.clock_spectrum_label,
            R.string.magic_selection_label, R.string.row_wrap_label,
            R.string.key_sounds_label, R.string.usb_reminder_label,
            R.string.music_island_label, R.string.control_contrast_label,
            R.string.wallpaper_avoid_cards_label, R.string.wallpaper_quality_first_label
    };
    private static final String[] TOGGLE_KEYS = {
            Config.WALLPAPER_FILTER_KEY, Config.DOCK_SHOW_NAMES_KEY,
            Config.WEATHER_THEME_LINK_KEY, Config.WEATHER_EFFECTS_KEY,
            Config.WEATHER_WALLPAPER_LINK_KEY,
            Config.MAGIC_WALLPAPER_KEY, Config.FAMILY_ALBUM_KEY,
            Config.FLIP_CLOCK_KEY, Config.CLOCK_SPECTRUM_KEY,
            Config.MAGIC_SELECTION_KEY, Config.ROW_WRAP_KEY,
            Config.KEY_SOUNDS_KEY, Config.USB_REMINDER_KEY,
            Config.MUSIC_ISLAND_KEY, ControlLayout.CONTRAST_KEY,
            Config.WALLPAPER_AVOID_CARDS_KEY, Config.WALLPAPER_QUALITY_KEY
    };
    private static final int[] MAGIC_IDS = {R.id.magicLight, R.id.magicStandard, R.id.magicVivid};
    private static final int[] MAGIC_VALUES = {0, 1, 2};
    private static final int[] FETCH_LIMIT_IDS = {R.id.fetchLimit3, R.id.fetchLimit6, R.id.fetchLimit10};
    private static final int[] FETCH_LIMITS = {3, 6, 10};
    private static final int[] CLOCK_IDS = {R.id.clock12, R.id.clock24, R.id.clockSystem};
    private static final String[] CLOCK_VALUES = {"12", "24", "system"};

    private final Host host;
    private final Activity a;
    private final View view;
    private SharedPreferences choices;
    private final TextView[] appCountChoices = new TextView[6];
    /** 背景透明度的四档，写入 dock_opacity（30-100）：同时作用于程序坞、顶栏、天气卡与设置抽屉。 */
    private static final int[] DOCK_OPACITIES = {100, 70, 50, 30};
    private final TextView[] opacityChoices = new TextView[DOCK_OPACITIES.length];
    private final TextView[] navItems = new TextView[NAV_LABELS.length];
    private final TextView[] toggleRows = new TextView[TOGGLE_IDS.length];
    private final TextView[] fetchLimitChoices = new TextView[FETCH_LIMIT_IDS.length];
    private final TextView[] magicChoices = new TextView[MAGIC_IDS.length];
    private final TextView[] clockChoices = new TextView[CLOCK_IDS.length];
    private View settingsScroll;
    private TextView filmCurrentText;
    private TextView weatherCityChoice;
    private TextView clockTextureChoice;
    private TextView lowSpecChoice;
    private TextView appearanceModeChoice;
    private TextView remoteKeysSummary;
    private int selectedPage;
    /** 当前生效的透明度（可能来自主题），点击同一档时不重复写预置。 */
    private int dockOpacity;
    private LinearLayout wallpaperInline;
    private TextView showIpChoice;
    private TextView wallpaperFavoritesText;
    private LinearLayout wallpaperFavoritesGrid;
    /** 缩略图按显示顺序排好；重建后把焦点还给原来聚焦的那一格。 */
    private final List<View> favouriteCells = new ArrayList<>();
    /** 收藏缩略图每排两张（面板可用宽约 376dp，一张 16:9 的预览才看得清画面）。 */
    private static final int COLUMNS = 2;
    /** 桌面设置里选的轮换间隔（分钟），0 表示立即生效（固定不动）。 */
    private int wallpaperInterval;

    private final int initialPage;

    SettingsController(Host host, View view) {
        this(host, view, 0);
    }

    SettingsController(Host host, View view, int initialPage) {
        this.host = host;
        this.a = host.activity();
        this.view = view;
        this.initialPage = Math.max(0, Math.min(PAGES.length - 1, initialPage));
        bind();
    }

    private void bind() {
        // 点卡片外的暗色区域收起面板；遮罩本身不参与焦点，否则抢走第一个选项的焦点。
        View backdrop = view.findViewById(R.id.backdrop);
        backdrop.setFocusable(false);
        backdrop.setOnClickListener(v -> host.close());
        choices = a.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
        Config config = Config.load(a);
        // 兼容用的独立 Activity 也用这份布局，抽屉和它都套同一个顶栏透明度档位。
        UiAlpha.applyPanel(view, config.dockOpacity);
        settingsScroll = view.findViewById(R.id.settingsScroll);
        buildNav();

        // 应用数量：3..8 六档，写入 dock_count（应用与底栏里唯一决定程序坞槽位数的开关）。
        int[] ids = {R.id.appCount3, R.id.appCount4, R.id.appCount5, R.id.appCount6, R.id.appCount7, R.id.appCount8};
        final int[] dockCount = {config.dockCount};
        for (int i = 0; i < ids.length; i++) {
            final int value = i + 3;
            appCountChoices[i] = view.findViewById(ids[i]);
            appCountChoices[i].setOnClickListener(v -> {
                if (dockCount[0] == value) return;
                dockCount[0] = value;
                choices.edit().putInt(Config.DOCK_COUNT_KEY, value).apply();
                changed();
                refresh();
            });
        }

        // 背景透明度：四档写 dock_opacity。面板自身立刻跟着变，首页在抽屉关闭时统一刷新。
        dockOpacity = config.dockOpacity;
        int[] opacityIds = {R.id.dock100, R.id.dock70, R.id.dock50, R.id.dock30};
        for (int i = 0; i < opacityIds.length; i++) {
            final int value = DOCK_OPACITIES[i];
            opacityChoices[i] = view.findViewById(opacityIds[i]);
            opacityChoices[i].setOnClickListener(v -> {
                if (dockOpacity == value) return;
                dockOpacity = value;
                choices.edit().putInt(Config.DOCK_OPACITY_KEY, value).apply();
                UiAlpha.applyPanel(view, value);
                changed();
                refresh();
            });
        }

        wallpaperInterval = choices.getInt(Config.WALLPAPER_INTERVAL_KEY, 0);
        wallpaperInline = view.findViewById(R.id.wallpaperInline);
        wallpaperFavoritesText = view.findViewById(R.id.wallpaperFavoritesText);
        wallpaperFavoritesGrid = view.findViewById(R.id.wallpaperFavoritesGrid);
        filmCurrentText = view.findViewById(R.id.filmCurrentText);
        weatherCityChoice = view.findViewById(R.id.weatherCityChoice);
        clockTextureChoice = view.findViewById(R.id.clockTextureChoice);
        lowSpecChoice = view.findViewById(R.id.lowSpecChoice);
        appearanceModeChoice = view.findViewById(R.id.appearanceModeChoice);
        remoteKeysSummary = view.findViewById(R.id.remoteKeysSummary);

        // 信号源：收起抽屉后打开首页的输入源切换菜单；影视源则在同一个抽屉里换页，不另开窗口。
        view.findViewById(R.id.signalSourceChoice).setOnClickListener(v -> host.openInputs());
        showIpChoice = view.findViewById(R.id.showIpChoice);
        showIpChoice.setOnClickListener(v -> {
            boolean on = !choices.getBoolean(NetInfo.SHOW_IP_KEY, false);
            choices.edit().putBoolean(NetInfo.SHOW_IP_KEY, on).apply();
            NetInfo.bind(a, a.findViewById(R.id.networkInfo));
            changed();
            refresh();
        });
        view.findViewById(R.id.filmSourcesChoice).setOnClickListener(v -> host.openSources());
        view.findViewById(R.id.controlCenterChoice).setOnClickListener(v -> host.openControlCenter());
        view.findViewById(R.id.controlEditChoice).setOnClickListener(v ->
                ControlEditDialog.show(a, this::refresh));
        view.findViewById(R.id.remoteShortcutsChoice).setOnClickListener(v ->
                RemoteShortcutsDialog.show(a));
        appearanceModeChoice.setOnClickListener(v -> {
            AppearanceMode.setMode(a, AppearanceMode.nextMode(a));
            changed();
            refresh();
        });
        view.findViewById(R.id.systemSettingsChoice).setOnClickListener(v -> host.openSystemSettings());
        view.findViewById(R.id.appLibraryChoice).setOnClickListener(v -> {
            host.close();
            host.openAppLibrary();
        });
        view.findViewById(R.id.filmHistoryChoice).setOnClickListener(v -> {
            host.close();
            host.openHistory();
        });
        view.findViewById(R.id.phoneManageChoice).setOnClickListener(v -> host.openSources());
        view.findViewById(R.id.phoneTasksChoice).setOnClickListener(v -> {
            host.close();
            a.startActivity(new android.content.Intent(a, TaskPanelActivity.class));
        });
        view.findViewById(R.id.resetPageChoice).setOnClickListener(v -> resetOnTvChoices());

        // 开关行：主题默认值来自 Config.load，电视端点过之后用 SharedPreferences 覆盖。
        for (int i = 0; i < TOGGLE_IDS.length; i++) {
            final int index = i;
            toggleRows[i] = view.findViewById(TOGGLE_IDS[i]);
            toggleRows[i].setOnClickListener(v -> {
                boolean on = !currentToggle(index, config);
                choices.edit().putBoolean(TOGGLE_KEYS[index], on).apply();
                if (Config.MUSIC_ISLAND_KEY.equals(TOGGLE_KEYS[index]) && on
                        && !MusicSessionHub.listenerEnabled(a)) {
                    Toast.makeText(a, a.getString(R.string.music_island_permission_fmt,
                            MusicSessionHub.enableCommand()), Toast.LENGTH_LONG).show();
                }
                changed();
                refresh();
            });
        }
        for (int i = 0; i < FETCH_LIMIT_IDS.length; i++) {
            final int value = FETCH_LIMITS[i];
            fetchLimitChoices[i] = view.findViewById(FETCH_LIMIT_IDS[i]);
            fetchLimitChoices[i].setOnClickListener(v -> {
                choices.edit().putInt(Config.WALLPAPER_FETCH_LIMIT_KEY, value).apply();
                changed();
                refresh();
            });
        }
        for (int i = 0; i < MAGIC_IDS.length; i++) {
            final int level = MAGIC_VALUES[i];
            magicChoices[i] = view.findViewById(MAGIC_IDS[i]);
            magicChoices[i].setOnClickListener(v -> {
                choices.edit().putInt(Config.MAGIC_INTENSITY_KEY, level).apply();
                changed();
                refresh();
            });
        }
        for (int i = 0; i < CLOCK_IDS.length; i++) {
            final String value = CLOCK_VALUES[i];
            clockChoices[i] = view.findViewById(CLOCK_IDS[i]);
            clockChoices[i].setOnClickListener(v -> {
                choices.edit().putString(Config.CLOCK_FORMAT_KEY, value).apply();
                changed();
                refresh();
            });
        }
        clockTextureChoice.setOnClickListener(v -> {
            String current = choices.getString(Config.CLOCK_TEXTURE_KEY, config.clockTexture);
            choices.edit().putString(Config.CLOCK_TEXTURE_KEY,
                    "frosted".equals(current) ? "glass" : "frosted").apply();
            changed();
            refresh();
        });
        lowSpecChoice.setOnClickListener(v -> {
            String current = choices.getString(Config.LOW_SPEC_MODE_KEY, config.lowSpecMode);
            String next = "auto".equals(current) ? "on" : "on".equals(current) ? "off" : "auto";
            choices.edit().putString(Config.LOW_SPEC_MODE_KEY, next).apply();
            changed();
            refresh();
        });
        view.findViewById(R.id.diagnosticsChoice).setOnClickListener(v ->
                a.startActivity(new android.content.Intent(a, DiagnosticsActivity.class)));
        view.findViewById(R.id.restoreAppsChoice).setOnClickListener(v -> {
            if (ConfigServer.restoreApps()) {
                Toast.makeText(a, R.string.restore_hidden_apps_done, Toast.LENGTH_SHORT).show();
                changed();
            } else {
                Toast.makeText(a, "请稍后再试", Toast.LENGTH_SHORT).show();
            }
        });
        weatherCityChoice.setOnClickListener(v -> askWeatherCity());
        // 手机扫码管理：复用影视源页的二维码组件，页面离开时只注销监听、不关常驻服务。
        new SourceScanView(a, view, this::refresh);

        TextView version = view.findViewById(R.id.aboutVersionText);
        try {
            android.content.pm.PackageInfo info = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            version.setText(a.getString(R.string.about_version_fmt,
                    info.versionName == null ? "" : info.versionName, info.versionCode));
        } catch (PackageManager.NameNotFoundException ignored) {
            version.setText("");
        }
        selectPage(initialPage);
        refresh();
    }

    /** 左侧分类栏：选中态与右侧选项共用 settings_choice_bg，右键进入右侧内容。 */
    private void buildNav() {
        LinearLayout nav = view.findViewById(R.id.settingsNav);
        for (int i = 0; i < NAV_LABELS.length; i++) {
            final int index = i;
            TextView item = new TextView(a);
            item.setText(NAV_LABELS[i]);
            item.setTextColor(0xFFFFFFFF);
            item.setTextSize(16);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(14), dp(14), dp(10), dp(14));
            item.setBackgroundResource(R.drawable.settings_choice_bg);
            item.setFocusable(true);
            item.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            item.setLayoutParams(lp);
            item.setOnClickListener(v -> selectPage(index));
            item.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                        || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_ENTER) {
                    selectPage(index);
                    focusFirstInPage();
                    return true;
                }
                return false;
            });
            navItems[i] = item;
            nav.addView(item);
        }
    }

    private void selectPage(int index) {
        selectedPage = index;
        for (int i = 0; i < navItems.length; i++) navItems[i].setSelected(i == index);
        for (int i = 0; i < PAGES.length; i++) view.findViewById(PAGES[i]).setVisibility(i == index ? View.VISIBLE : View.GONE);
        if (settingsScroll != null) settingsScroll.scrollTo(0, 0);
        wireBackToNav(view.findViewById(PAGES[index]));
    }

    private void focusFirstInPage() {
        View page = view.findViewById(PAGES[selectedPage]);
        View first = firstClickable(page);
        if (first != null) first.requestFocus();
        else navItems[selectedPage].requestFocus();
    }

    private static View firstClickable(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return null;
        if (v.isFocusable() && v.isClickable()) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = firstClickable(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** 内容区最左列按左键回到当前分类按钮，其余位置交回系统焦点搜索（横向选项可正常左右切换）。 */
    private void wireBackToNav(View v) {
        if (v == null || !(v instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) v;
        boolean horizontal = group instanceof LinearLayout
                && ((LinearLayout) group).getOrientation() == LinearLayout.HORIZONTAL;
        boolean wiredFirst = false;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.isFocusable() && child.isClickable()) {
                if (!horizontal || !wiredFirst) {
                    final View target = child;
                    target.setOnKeyListener((view1, keyCode, event) -> {
                        if (event.getAction() == KeyEvent.ACTION_DOWN
                                && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                            navItems[selectedPage].requestFocus();
                            return true;
                        }
                        return false;
                    });
                    wiredFirst = true;
                }
            } else {
                wireBackToNav(child);
            }
        }
    }

    private boolean currentToggle(int index, Config config) {
        String key = TOGGLE_KEYS[index];
        if (!choices.contains(key)) {
            switch (key) {
                case Config.WALLPAPER_FILTER_KEY: return config.wallpaperFilter.enabled;
                case Config.WALLPAPER_AVOID_CARDS_KEY: return config.wallpaperFilter.avoidCardZone;
                case Config.WALLPAPER_QUALITY_KEY: return config.wallpaperFilter.highQualityFirst;
                case Config.DOCK_SHOW_NAMES_KEY: return config.dockShowNames;
                case Config.WEATHER_THEME_LINK_KEY: return config.weatherThemeLink;
                case Config.WEATHER_EFFECTS_KEY: return config.weatherEffects;
                case Config.WEATHER_WALLPAPER_LINK_KEY: return config.weatherWallpaperLink;
                case Config.MAGIC_WALLPAPER_KEY: return config.magicWallpaper;
                case Config.FAMILY_ALBUM_KEY: return config.familyAlbum;
                case Config.FLIP_CLOCK_KEY: return config.flipClock;
                case Config.CLOCK_SPECTRUM_KEY: return config.clockSpectrum;
                case Config.MAGIC_SELECTION_KEY: return config.magicSelection;
                case Config.ROW_WRAP_KEY: return config.rowWrap;
                case Config.KEY_SOUNDS_KEY: return config.keySounds;
                case Config.USB_REMINDER_KEY: return config.usbReminder;
                case Config.MUSIC_ISLAND_KEY: return config.musicIsland;
                case ControlLayout.CONTRAST_KEY: return ControlLayout.highContrast(a);
                default: return true;
            }
        }
        return choices.getBoolean(key, true);
    }

    private void askWeatherCity() {
        EditText field = new EditText(a);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        field.setSingleLine(true);
        field.setText(HomeWeather.readCity(a));
        field.setHint("101010100");
        new android.app.AlertDialog.Builder(a)
                .setTitle(R.string.weather_city_label)
                .setMessage("输入 itboy 天气 9 位城市编码（如北京 101010100）")
                .setView(field)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String code = field.getText().toString().trim();
                    if (!code.matches("\\d{9}")) {
                        Toast.makeText(a, R.string.weather_city_invalid, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    File dir = Config.dir(a);
                    if (dir == null) return;
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(new File(dir, "weather.txt"))) {
                        out.write(code.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    } catch (Exception ignored) {
                        Toast.makeText(a, "城市保存失败", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Toast.makeText(a, a.getString(R.string.weather_city_updated, code), Toast.LENGTH_SHORT).show();
                    host.reloadHomeWeather();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** 恢复电视端设置：只清本机偏好，不动主题文件与影视源。 */
    private void resetOnTvChoices() {
        SharedPreferences.Editor editor = choices.edit();
        for (String key : TOGGLE_KEYS) editor.remove(key);
        editor.remove(Config.DOCK_COUNT_KEY).remove(Config.DOCK_OPACITY_KEY)
                .remove(Config.CLOCK_FORMAT_KEY).remove(Config.WALLPAPER_INTERVAL_KEY)
                .remove(Config.WALLPAPER_CHOICE_KEY).remove(Config.WALLPAPER_VIDEO_KEY)
                .remove(Config.WALLPAPER_FETCH_LIMIT_KEY).remove(Config.MAGIC_INTENSITY_KEY)
                .remove(Config.CLOCK_TEXTURE_KEY).remove(Config.LOW_SPEC_MODE_KEY)
                .remove(Config.MUSIC_ISLAND_KEY).remove(ControlLayout.CONTRAST_KEY)
                .remove(ControlLayout.PREFS_KEY).remove(RemoteShortcuts.PREFS_KEY)
                .remove(AppearanceMode.KEY).remove(NetInfo.SHOW_IP_KEY);
        editor.apply();
        Toast.makeText(a, R.string.settings_reset_done, Toast.LENGTH_SHORT).show();
        changed();
        refresh();
    }

    /** 抽屉滑入后再把焦点交给左侧第一个分类，和 HaloTV 一致。 */
    void focusFirst(Config config) {
        if (navItems[0] != null) navItems[0].requestFocus();
    }

    /**
     * 壁纸设置直接铺在面板里（不再弹二级页面）：顶部「静态壁纸 / 动态壁纸」两张大卡片左右二选一
     * （选中态金色描边），下方只展开当前类型的内容，再下面三档「立即生效 / 1 小时 / 24 小时」控制轮播。
     * 每次调用都整块重建；重建前后按文字保留焦点，避免遥控器焦点丢失。
     */
    private void renderWallpaperInline() {
        CharSequence focusedText = focusedTextIn(wallpaperInline);
        wallpaperInline.removeAllViews();
        Context c = a;
        boolean videoOn = choices.getBoolean(Config.WALLPAPER_VIDEO_KEY, false);

        // 顶部：静态 / 动态 二选一（左右两张卡片，选中态明显）
        LinearLayout typeRow = new LinearLayout(c);
        typeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams typeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        typeLp.bottomMargin = dp(8);
        typeRow.setLayoutParams(typeLp);
        TextView staticCard = typeCard(c, R.string.wallpaper_static, !videoOn);
        TextView dynamicCard = typeCard(c, R.string.wallpaper_dynamic, videoOn);
        staticCard.setOnClickListener(v -> {
            if (videoOn) {
                // 切回静态：清掉收藏里固定播放的那条视频，之后再切动态会重新随机选片。
                choices.edit().remove(Config.WALLPAPER_VIDEO_KEY)
                        .remove(WallpaperFavorites.VIDEO_SELECTED_KEY).apply();
                changed();
                refresh();
                refocus(wallpaperInline, staticCard.getText());
            } else {
                staticCard.requestFocus();
            }
        });
        dynamicCard.setOnClickListener(v -> {
            if (!videoOn) {
                choices.edit().putBoolean(Config.WALLPAPER_VIDEO_KEY, true)
                        .remove(Config.WALLPAPER_CHOICE_KEY)
                        .remove(WallpaperFavorites.VIDEO_SELECTED_KEY).apply();
                changed();
                refresh();
                refocus(wallpaperInline, dynamicCard.getText());
            } else {
                dynamicCard.requestFocus();
            }
        });
        typeRow.addView(staticCard);
        typeRow.addView(dynamicCard);
        wallpaperInline.addView(typeRow);

        // 子内容：只展示当前选中的类型（动态没有可选项，顶部的选中态已经说明一切，不再加说明文字）
        if (!videoOn) addStaticItems(c, wallpaperInline);

        // 三档：立即生效 / 1 小时轮换 / 24 小时轮换，按墙上时钟的到期时刻精确换图
        LinearLayout modes = new LinearLayout(c);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams modesLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        modesLp.topMargin = dp(8);
        modes.setLayoutParams(modesLp);
        modes.addView(modeItem(c, R.string.wallpaper_immediate, 0));
        modes.addView(modeItem(c, R.string.wallpaper_interval_1h, 60));
        modes.addView(modeItem(c, R.string.wallpaper_24h, 1440));
        wallpaperInline.addView(modes);

        if (focusedText != null) refocus(wallpaperInline, focusedText);
    }

    /** 记录容器内当前获得焦点的可点击项的文字，供整块重建后按文字找回同一项。 */
    private static CharSequence focusedTextIn(ViewGroup group) {
        View focused = group.findFocus();
        if (focused instanceof TextView && focused.isClickable()) return ((TextView) focused).getText();
        return null;
    }

    /** 重建后按文字把焦点还给原来的项；找不到（例如切类型后该项已消失）就不强行抢焦点。 */
    private static void refocus(ViewGroup group, CharSequence text) {
        if (text == null) return;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof TextView && text.equals(((TextView) child).getText())) {
                child.requestFocus();
                return;
            }
            if (child instanceof ViewGroup) {
                ViewGroup row = (ViewGroup) child;
                for (int j = 0; j < row.getChildCount(); j++) {
                    View item = row.getChildAt(j);
                    if (item instanceof TextView && text.equals(((TextView) item).getText())) {
                        item.requestFocus();
                        return;
                    }
                }
            }
        }
    }

    /** 二选一的大卡片：左右等分，选中态有金色描边，一眼能看出当前选的是静态还是动态。 */
    private TextView typeCard(Context c, int labelRes, boolean selected) {
        TextView t = pickerItem(c, a.getString(labelRes));
        t.setTextSize(18);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(dp(4), 0, dp(4), 0);
        t.setLayoutParams(lp);
        t.setSelected(selected);
        return t;
    }

    /** 静态壁纸：本地壁纸目录的图片、当前壁纸（「主题默认」「无」选框均已去掉）。 */
    private void addStaticItems(Context c, LinearLayout col) {
        File dir = Config.dir(c);
        List<File> images = new ArrayList<>();
        if (dir != null) images.addAll(WallpaperRotation.images(new File(dir, "wallpapers")));
        File single = dir == null ? null : new File(dir, Config.WALLPAPER_NAME);
        boolean singleIsActive = false;
        if (single != null && single.isFile()) {
            images.add(0, single);
            singleIsActive = true;
        }
        List<String> names = new ArrayList<>();
        for (File f : images) names.add(f.getName());
        String current = choices.getString(Config.WALLPAPER_CHOICE_KEY, null);
        boolean videoOn = choices.getBoolean(Config.WALLPAPER_VIDEO_KEY, false);
        // 旧版本可能残留 "none"（该选项已去掉），按「未指定」处理，避免所有图片都不高亮。
        boolean usingDefault = !videoOn && (current == null || "none".equals(current));
        for (int i = 0; i < names.size(); i++) {
            final String name = names.get(i);
            final boolean isSingle = singleIsActive && i == 0;
            TextView item = pickerItem(c, name);
            boolean selected = usingDefault ? isSingle : name.equals(current);
            item.setSelected(selected);
            item.setOnClickListener(v -> {
                choices.edit().remove(Config.WALLPAPER_VIDEO_KEY)
                        .remove(WallpaperFavorites.VIDEO_SELECTED_KEY)
                        .putString(Config.WALLPAPER_CHOICE_KEY, name).apply();
                Toast.makeText(a, R.string.wallpaper_applied, Toast.LENGTH_SHORT).show();
                changed();
                refresh();
            });
            col.addView(item);
        }
    }

    private TextView modeItem(Context c, int labelRes, int minutes) {
        TextView t = pickerItem(c, a.getString(labelRes));
        // 三档平分一行宽度（pickerItem 默认是 MATCH_PARENT，横排里会把后面的档位挤出屏幕）。
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        t.setLayoutParams(lp);
        t.setSelected(wallpaperInterval == minutes);
        t.setOnClickListener(v -> {
            if (wallpaperInterval == minutes) return;
            wallpaperInterval = minutes;
            if (minutes == 0) choices.edit().remove(Config.WALLPAPER_INTERVAL_KEY).apply();
            else choices.edit().putInt(Config.WALLPAPER_INTERVAL_KEY, minutes).apply();
            changed();
            refresh();
        });
        return t;
    }

    private TextView pickerItem(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(16);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        t.setFocusable(true);
        t.setClickable(true);
        t.setBackgroundResource(R.drawable.picker_item_bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        t.setLayoutParams(lp);
        return t;
    }

    /** 设置改动计数 +1：首页靠它实时感知，不需要重建。 */
    private void changed() {
        host.changed();
        choices.edit().putLong(Config.SETTINGS_REVISION_KEY,
                choices.getLong(Config.SETTINGS_REVISION_KEY, 0) + 1).apply();
    }

    private void refresh() {
        Config current = Config.load(a);
        dockOpacity = current.dockOpacity;
        boolean showIp = choices.getBoolean(NetInfo.SHOW_IP_KEY, false);
        showIpChoice.setSelected(showIp);
        showIpChoice.setText(a.getString(R.string.show_ip) + "  ·  "
                + a.getString(showIp ? R.string.settings_on : R.string.settings_off));
        for (int i = 0; i < opacityChoices.length; i++)
            opacityChoices[i].setSelected(dockOpacity == DOCK_OPACITIES[i]);
        int dockCount = current.dockCount;
        for (int i = 0; i < appCountChoices.length; i++)
            appCountChoices[i].setSelected(dockCount == i + 3);
        int fetchLimit = choices.getInt(Config.WALLPAPER_FETCH_LIMIT_KEY, current.wallpaperFilter.limit);
        for (int i = 0; i < fetchLimitChoices.length; i++)
            fetchLimitChoices[i].setSelected(fetchLimit == FETCH_LIMITS[i]);
        String clock = choices.getString(Config.CLOCK_FORMAT_KEY, current.clockFormat);
        for (int i = 0; i < clockChoices.length; i++)
            clockChoices[i].setSelected(CLOCK_VALUES[i].equals(clock));
        int magicLevel = choices.getInt(Config.MAGIC_INTENSITY_KEY, current.magicIntensity);
        for (int i = 0; i < magicChoices.length; i++)
            magicChoices[i].setSelected(magicLevel == MAGIC_VALUES[i]);
        for (int i = 0; i < toggleRows.length; i++) {
            boolean on = currentToggle(i, current);
            toggleRows[i].setSelected(on);
            toggleRows[i].setText(a.getString(TOGGLE_LABELS[i]) + "  ·  "
                    + a.getString(on ? R.string.settings_on : R.string.settings_off));
        }
        String texture = choices.getString(Config.CLOCK_TEXTURE_KEY, current.clockTexture);
        clockTextureChoice.setSelected("frosted".equals(texture));
        clockTextureChoice.setText(a.getString(R.string.clock_texture_label) + "  ·  "
                + a.getString("frosted".equals(texture)
                ? R.string.clock_texture_frosted : R.string.clock_texture_glass));
        String lowSpec = choices.getString(Config.LOW_SPEC_MODE_KEY, current.lowSpecMode);
        lowSpecChoice.setSelected("on".equals(lowSpec));
        lowSpecChoice.setText(a.getString(R.string.low_spec_mode_label) + "  ·  "
                + a.getString("on".equals(lowSpec) ? R.string.low_spec_on
                : "off".equals(lowSpec) ? R.string.low_spec_off : R.string.low_spec_auto));
        remoteKeysSummary.setText(a.getString(R.string.remote_keys_summary_fmt,
                current.appKeys == null ? 0 : current.appKeys.size()));
        if (weatherCityChoice != null) {
            HomeWeather.Report report = HomeWeather.cached(a);
            String city = report != null && !report.city.isEmpty() ? report.city + " · " : "";
            weatherCityChoice.setText(a.getString(R.string.weather_city_label) + "  ·  "
                    + city + HomeWeather.readCity(a));
        }
        if (filmCurrentText != null) {
            String vod = FilmSourceSwitcher.currentName(a);
            String live = FilmSourceSwitcher.currentLiveName(a);
            filmCurrentText.setText(a.getString(R.string.film_current_fmt,
                    vod == null ? "—" : vod, live == null ? "—" : live));
        }
        wallpaperInterval = choices.getInt(Config.WALLPAPER_INTERVAL_KEY, 0);
        renderWallpaperInline();
        List<File> favourites = WallpaperFavorites.files(a);
        List<String> clips = WallpaperFavorites.videos(a);
        // 数量把静态图片和动态视频一起算，动态壁纸也能收藏后这里要立刻看得出来。
        wallpaperFavoritesText.setText(
                a.getString(R.string.wallpaper_favorites_state, favourites.size() + clips.size()));
        renderFavourites(favourites, clips);
        String appearance = AppearanceMode.mode(a);
        appearanceModeChoice.setText(a.getString(R.string.appearance_mode_label) + "  ·  "
                + AppearanceMode.label(appearance));
        AppearanceMode.apply(view.findViewById(R.id.panel), AppearanceMode.isLight(a),
                R.drawable.settings_drawer_light, R.drawable.settings_drawer);
        wireBackToNav(view.findViewById(PAGES[selectedPage]));
    }

    /** 收藏直接平铺成缩略图：静态图用画面本身，动态片用抽取的首帧；没有收藏时这一块就是空的。 */
    private void renderFavourites(List<File> stills, List<String> clips) {
        int focused = favouriteCells.indexOf(wallpaperFavoritesGrid.findFocus());
        favouriteCells.clear();
        wallpaperFavoritesGrid.removeAllViews();

        // 空列表不再放提示文字：上面的「壁纸喜好：0 个」已经说清楚了。
        if (stills.isEmpty() && clips.isEmpty()) return;

        String chosenStill = WallpaperFavorites.selected(a);
        String chosenClip = WallpaperFavorites.selectedVideo(a);
        LinearLayout row = null;
        int inRow = 0;
        for (File file : stills) {
            if (inRow == 0) {
                row = gridRow();
                wallpaperFavoritesGrid.addView(row);
            }
            row.addView(stillCell(file, file.getName().equals(chosenStill)));
            inRow = (inRow + 1) % COLUMNS;
        }
        for (String url : clips) {
            if (inRow == 0) {
                row = gridRow();
                wallpaperFavoritesGrid.addView(row);
            }
            row.addView(clipCell(url, url.equals(chosenClip)));
            inRow = (inRow + 1) % COLUMNS;
        }
        // 最后一排没排满时补空位，否则剩下几张会被平分拉宽。
        if (row != null && inRow != 0) {
            for (int i = inRow; i < COLUMNS; i++) row.addView(new View(a), cellParams());
        }

        if (focused >= 0 && focused < favouriteCells.size())
            favouriteCells.get(focused).requestFocus();
    }

    private LinearLayout gridRow() {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = wallpaperFavoritesGrid.getChildCount() == 0 ? 0 : dp(8);
        row.setLayoutParams(lp);
        return row;
    }

    /** 16:9 的格子，两张平分一排。 */
    private LinearLayout.LayoutParams cellParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(100), 1);
        lp.setMargins(dp(4), 0, dp(4), 0);
        return lp;
    }

    /** 一格缩略图：圆角卡片，正在用的那张换成金色描边。 */
    private FrameLayout cell(boolean chosen) {
        FrameLayout cell = new FrameLayout(a);
        cell.setLayoutParams(cellParams());
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(9));
        bg.setColor(0xFF14161B);
        bg.setStroke(dp(chosen ? 2 : 1), chosen ? 0xFFC9A96E : 0x33FFFFFF);
        cell.setBackground(bg);
        cell.setClipToOutline(true);
        cell.setFocusable(true);
        cell.setClickable(true);
        favouriteCells.add(cell);
        return cell;
    }

    private FrameLayout stillCell(File file, boolean chosen) {
        FrameLayout cell = cell(chosen);
        ImageView picture = new ImageView(a);
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap bmp = decodeSampled(file, dp(200), dp(112));
        if (bmp != null) picture.setImageBitmap(bmp);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        cell.addView(picture, lp);
        cell.setOnClickListener(v -> {
            WallpaperFavorites.select(a, file.getName());
            Toast.makeText(a, R.string.wallpaper_favorite_applied, Toast.LENGTH_SHORT).show();
            changed();
            refresh();
        });
        cell.setOnLongClickListener(v -> {
            WallpaperFavorites.remove(a, file);
            Toast.makeText(a, R.string.wallpaper_favorite_deleted, Toast.LENGTH_SHORT).show();
            changed();
            refresh();
            return true;
        });
        return cell;
    }

    /** 动态片的预览：从流里抽一帧当画面（缓存），抽不到时退回星标占位。 */
    private FrameLayout clipCell(String url, boolean chosen) {
        FrameLayout cell = cell(chosen);

        ImageView picture = new ImageView(a);
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picture.setTag(url);
        FrameLayout.LayoutParams fill = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        fill.setMargins(dp(2), dp(2), dp(2), dp(2));
        cell.addView(picture, fill);

        // 帧还没到（或者抽帧失败）时中间留一颗星，至少能看出这是一段动态壁纸。
        ImageView placeholder = new ImageView(a);
        placeholder.setImageResource(R.drawable.ic_star_filled);
        cell.addView(placeholder, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));

        Bitmap ready = ClipThumbnails.cached(a, url);
        if (ready != null) {
            picture.setImageBitmap(ready);
            placeholder.setVisibility(View.GONE);
        } else {
            ClipThumbnails.fetch(a, url, frame -> {
                // 面板可能已经重建：只在格子还挂着同一个 URL、且仍在界面上时才贴图。
                if (frame == null || !url.equals(picture.getTag())
                        || !picture.isAttachedToWindow()) return;
                picture.setImageBitmap(frame);
                placeholder.setVisibility(View.GONE);
            });
        }

        // 底部压一条半透明片名，几个动态收藏之间才分得清是哪一段。
        TextView name = new TextView(a);
        name.setText(WallpaperFavorites.videoLabel(url));
        name.setTextColor(0xFFFFFFFF);
        name.setTextSize(10);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable scrim = new GradientDrawable();
        scrim.setColor(0xB3000000);
        name.setBackground(scrim);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        cell.addView(name, lp);

        cell.setOnClickListener(v -> {
            WallpaperFavorites.selectVideo(a, url);
            Toast.makeText(a, R.string.wallpaper_favorite_applied, Toast.LENGTH_SHORT).show();
            changed();
            refresh();
        });
        cell.setOnLongClickListener(v -> {
            WallpaperFavorites.removeVideo(a, url);
            Toast.makeText(a, R.string.wallpaper_favorite_deleted, Toast.LENGTH_SHORT).show();
            changed();
            refresh();
            return true;
        });
        return cell;
    }

    private int dp(int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }

    /** 把壁纸文件按目标尺寸采样解码，避免大图直接进内存。 */
    private static Bitmap decodeSampled(File f, int w, int h) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int sw = o.outWidth, sh = o.outHeight;
            int scale = 1;
            while (sw / scale / 2 >= w && sh / scale / 2 >= h) scale *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = scale;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(f.getPath(), o);
        } catch (Exception e) {
            return null;
        }
    }
}
