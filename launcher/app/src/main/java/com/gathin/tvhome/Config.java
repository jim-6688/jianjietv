package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Environment;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The launcher's settings: the values in res/values/config.xml, with an optional overlay read from
 * {@code config.json} in the app's external files directory
 * ({@code /sdcard/Android/data/com.gathin.tvhome/files/}). Every key in the JSON is optional and an
 * unknown or badly typed key is ignored, so a theme can change the dock and the look without a rebuild:
 * {@code tools/theme.sh themes/<name>} pushes a theme folder there and restarts Home.
 *
 * Read once in {@link MainActivity#onCreate}; nothing here touches the network.
 */
final class Config {
    private static final String TAG = "TvHome.Config";
    static final String FILE_NAME = "config.json";
    static final String WALLPAPER_NAME = "wallpaper.jpg";
    static final String SETTINGS_NAME = "launcher_settings";
    static final String ROWS_BELOW_DOCK_KEY = "rows_below_dock";
    static final String WALLPAPER_CHOICE_KEY = "wallpaper_choice";
    /**
     * Launcher settings' rotation interval in minutes (60 or 1440). Unset means the theme decides, exactly
     * as before this choice existed ( {@code wallpaper_rotation_minutes} in a theme's config.json).
     */
    static final String WALLPAPER_INTERVAL_KEY = "wallpaper_interval";
    static final String DOCK_OPACITY_KEY = "dock_opacity";
    static final String CLOCK_FORMAT_KEY = "clock_format";
    /** On-TV choice for the dock's slot count (3..8); the desktop settings' "应用数量" writes it and beats the theme. */
    static final String DOCK_COUNT_KEY = "dock_count";
    /** On-TV choice to force the dynamic (video) wallpaper on; the wallpaper settings' "动态壁纸" writes it. */
    static final String WALLPAPER_VIDEO_KEY = "wallpaper_video";
    /** On-TV toggle for the names under dock tiles (dock_show_names). */
    static final String DOCK_SHOW_NAMES_KEY = "dock_show_names";
    /** On-TV toggles for the weather-linked palette, particles and wallpaper keyword filter. */
    static final String WEATHER_THEME_LINK_KEY = "weather_theme_link";
    static final String WEATHER_EFFECTS_KEY = "weather_effects";
    static final String WEATHER_WALLPAPER_LINK_KEY = "weather_wallpaper_link";
    static final String WALLPAPER_FILTER_KEY = "wallpaper_filter_enabled";
    static final String WALLPAPER_FETCH_LIMIT_KEY = "wallpaper_fetch_limit";
    /** 4.8 acquisition policy: avoid the app-card area and prefer high-quality still/video sources. */
    static final String WALLPAPER_AVOID_CARDS_KEY = "wallpaper_avoid_cards";
    static final String WALLPAPER_QUALITY_KEY = "wallpaper_quality_first";
    /** On-TV choices for the magic wallpaper, family album and flip-clock screensaver. */
    static final String MAGIC_WALLPAPER_KEY = "magic_wallpaper";
    static final String MAGIC_INTENSITY_KEY = "magic_wallpaper_intensity";
    static final String FAMILY_ALBUM_KEY = "family_album";
    static final String FLIP_CLOCK_KEY = "flip_clock";
    static final String CLOCK_SPECTRUM_KEY = "clock_spectrum";
    /** On-TV 4.5 choices: magic selection outline, clock texture, row wrap, key sounds, low-spec mode and USB reminder. */
    static final String MAGIC_SELECTION_KEY = "magic_selection";
    static final String CLOCK_TEXTURE_KEY = "clock_texture";
    static final String ROW_WRAP_KEY = "row_wrap";
    static final String KEY_SOUNDS_KEY = "key_sounds";
    static final String LOW_SPEC_MODE_KEY = "low_spec_mode";
    static final String USB_REMINDER_KEY = "usb_reminder";
    /** On-TV 4.6 choice for the universal MediaSession music island (music_island). */
    static final String MUSIC_ISLAND_KEY = "music_island";
    /**
     * Counts the changes made in Launcher settings. Home remembers the count it was built with and rebuilds on
     * resume when it differs, however the settings were left (see MainActivity#onResume).
     */
    static final String SETTINGS_REVISION_KEY = "settings_revision";

    /** True when Launcher settings changed something since Home was built at revision {@code seen}. */
    static boolean settingsChanged(long seen, long current) {
        return seen != current;
    }
    private static final String THEME_REVISION_NAME = "theme_revision";
    private static final String THEME_SIGNATURE_KEY = "theme_signature";

    final List<String> dockApps;
    /** Grid apps fill the dock slots dock_apps leaves free (config.xml, fill_dock); on by default, false leaves the slots empty. */
    final boolean fillDock;
    final List<String> hiddenApps;
    /** Packages pre-seeded into the App library's "added" set (config.xml, library_apps); empty by default. */
    final List<String> libraryApps;
    /** Packages the App library catalogue never offers, even with app_library on (config.xml, library_excluded_apps). */
    final List<String> libraryExcludedApps;
    final String liveTvPackage;
    final String liveTvAction;
    final String liveTvInputId;
    /** Package to the action its tile sends instead of opening the start screen (config.xml, launch_actions). */
    final Map<String, String> launchActions;
    /** Package to the name its tile shows instead of the app's label (config.xml, app_labels). */
    final Map<String, String> appLabels;
    /** Package to a bundled banner_* drawable its tile shows instead of the app's art (config.xml, app_banners). */
    final Map<String, String> appBanners;
    final String sourcePanelService;
    final String sourcePanelAction;
    /** One int extra for the source panel, "name=value" (config.xml source_panel_extra); empty for none. */
    final String sourcePanelExtra;
    /** List Coocaa OS sources from com.skyworth.tv in the Inputs menu (config.xml coocaa_sources). */
    final boolean coocaaSources;
    final String inputAction;
    /** Vendor source numbers for passthrough inputs (config.xml or theme input_sources). */
    final List<String> inputSources;
    /** Scheme an Inputs row's passthrough URI is sent with instead of content:// (config.xml or theme input_uri_scheme). */
    final String inputUriScheme;
    final int columns;
    final boolean animations;
    final boolean advancedEffects;
    final int rowsBelowDock;
    /**
     * Home holds the dock row and nothing else (config.xml dock_only): the tiles under it are gone, so no app icon
     * ever sits outside the dock. Every other app is reached through the app library, whose hold menu puts one in a
     * dock place. Still off during an edit session, which has to list the apps a place can take.
     */
    final boolean dockOnly;
    /** Number of slots in the dock (config.xml dock_count): Home shows exactly this many apps in the band, the
     * rest live in the app library. Needs dock_row. */
    final int dockCount;
    /** Names under the dock tiles (config.xml dock_show_names); off by default for a clean, artwork-only dock. */
    final boolean dockShowNames;
    final boolean shamsiDate;
    /** Lunisolar date under the date (config.json lunar_date), computed for lunarUtcOffset hours east of UTC (-1: by locale). */
    final boolean lunarDate;
    final int lunarUtcOffset;
    /** The date on its own line under the clock instead of beside it (config.xml, date_below_clock). */
    final boolean dateBelowClock;
    /** The VPN state as its own pill after the network pill, instead of a badge inside it (config.xml, vpn_pill). */
    final boolean vpnPill;
    /** Language tag the launcher shows itself in instead of the TV's, or "" for the TV's (config.xml, locale). */
    final String locale;
    /** Name after the greeting ("Good morning, Mr. Trịnh"); empty for the greeting alone. */
    final String greetingName;
    final boolean moduleCards;
    /** Calmer motion for weak GPUs (config.xml, reduced_motion): stiff spring, short fades, no replay. */
    final boolean reducedMotion;
    /** Open the Live TV app on the first Home after the TV starts (config.xml, boot_to_live_tv). */
    final boolean bootToLiveTv;
    /** Show the Open on start row in Launcher settings (config.xml, open_on_start_choice). */
    final boolean openOnStartChoice;
    /** Seconds the boot's app waits for a validated network; 0 opens it at once (open_on_start_network_wait). */
    final int openOnStartNetworkWait;
    /** The Open on start app also opens when the screen comes back on (config.xml, open_on_start_on_wake). */
    final boolean openOnStartOnWake;
    /** The focused dock app's name in large type above the dock (config.xml, dock_title). */
    final boolean dockTitle;
    /** The dock as its own row: band, no names, parked low (config.xml dock_row). false: one plain grid. */
    final boolean dockRow;
    /** Inputs, Wi-Fi and Settings folded into one gear button with a dropdown, like Google TV (config.xml top_menu). */
    final boolean topMenu;
    /** Direct launcher-settings header action; off by default (launcher_settings_button). */
    final boolean launcherSettingsButton;
    /** Names under every tile, dimmed until focused (config.xml always_show_names); the dock band grows for them. */
    final boolean alwaysShowNames;
    /** Reorder button in the top bar (config.xml reorder_button); the Settings long-press menu offers it either way. */
    final boolean reorderButton;
    /** Show the Wi-Fi/Ethernet pill in the top bar (config.xml, show_network_pill). */
    final boolean showNetworkPill;
    /** Show the Inputs pill when the TV has inputs to list (config.xml, show_inputs_pill). */
    final boolean showInputsPill;
    /** Wi-Fi and Settings pills as round icon buttons, Inputs keeps its label (config.xml icon_only_buttons). */
    final boolean iconOnlyButtons;
    /** The Inputs pill as a round icon button too (config.xml icon_only_inputs). */
    final boolean iconOnlyInputs;
    /** With vpn_pill, the VPN pill as a round lock button (config.xml / theme icon_only_vpn). */
    final boolean iconOnlyVpn;
    /** Back on the Home screen opens the clock screensaver instead of doing nothing (config.xml / theme back_opens_clock). */
    final boolean backOpensClock;
    /** The ambient glow takes a new app's colour in one frame instead of dipping and fading (config.xml / theme glow_snap). */
    final boolean glowSnap;
    /** App library as a round button in the top bar (config.xml library_button); needs app_library. */
    final boolean libraryButton;
    /** The App library pill after the last Home row; false hides it while libraryButton is on (show_library_pill). */
    final boolean showLibraryPill;
    /** With icon_only_buttons, the Wi-Fi pill keeps the network name up to this width in dp (0: icon only). */
    final int wifiLabelWidth;
    /** Decode wallpapers in 32-bit colour instead of RGB_565 (config.xml wallpaper_true_color). */
    final boolean wallpaperTrueColor;
    /** The focused tile and the glass highlight swing past their target before settling (config.xml, focus_overshoot). */
    final boolean focusOvershoot;
    final String vpnApp;
    final boolean showHomeSettingsShortcut;
    /** One line under the clock: CPU, free memory, free storage. Off unless config or a theme turns it on. */
    final boolean showStats;
    /** game_day: the package of an add-on that publishes each team's next game (GameDay); empty = off. */
    final String gameDay;
    /** App library pill after the last Home row (config.xml app_library). */
    final boolean appLibrary;
    /** OK directly toggles Home membership in the library (app_library_selection). */
    final boolean appLibrarySelection;
    /** OK opens every app in the library; Add to Home stays in the hold menu (library_ok_opens). */
    final boolean libraryOkOpens;
    /** Icon on a card tinted from that icon, instead of the app's banner (config.xml uniform_tiles). */
    final boolean uniformTiles;
    /** Background colour behind everything, #RRGGBB; black unless a theme says otherwise. */
    final int backgroundColor;
    /** Time-of-day backdrop, 0 to 100 (config.xml, sky_intensity); 0 keeps the plain background. */
    final int skyIntensity;
    /** Remote keycodes that open Settings through HomeKeyService (config.xml, settings_key_keycodes). */
    final int[] settingsKeycodes;
    /** Extra keycodes that open the input switcher in InputKeyService (config.xml input_key_keycodes). */
    final int[] inputKeycodes;
    /** Remote buttons that open an app, "keycode:package" or "KEYCODE_NAME:package" (config.xml app_keys). */
    final List<String> appKeys;
    /** Whether the key services request key filtering (config.xml or theme key_filter); false keeps key
     *  auto-repeat working on firmware whose AccessibilityInputFilter drops repeats (TCL Android 12). */
    final boolean keyFilter;
    /** With keyFilter on, the key services stop filtering while a game controller is connected (gamepad_passthrough). */
    final boolean gamepadPassthrough;
    /** With keyFilter on, the key services swallow Volume Up/Down and repeat a held one themselves (consume_volume_keys). */
    final boolean consumeVolumeKeys;
    /** Stock launcher whose home screen is sent back here if the firmware revives it (config.xml stock_home_redirect). */
    final String stockHomeRedirect;
    /** A Live TV window the firmware opens by itself at power-on is sent back to Home (power_on_home). */
    final boolean powerOnHome;
    /** Every Home press opens this launcher, a held one too, instead of Android's long-press action (home_long_press_home). */
    final boolean homeLongPressHome;
    /** Home at every power-on, whatever the firmware put in front: an input, Live TV or an app (power_on_home_always). */
    final boolean powerOnHomeAlways;
    /** The Inputs menu lists only inputs reporting connected; the rest fold behind a More inputs row (config.xml / theme inputs_connected_only). */
    final boolean inputsConnectedOnly;
    /** "12", "24" or "system" (theme clock_format, or Launcher settings' Clock row); see ClockFormat. */
    final String clockFormat;
    /** The Settings button opens the quick settings panel instead of the TV's Settings (settings_key_panel). */
    final boolean settingsKeyPanel;
    /** Home puts the remote's accessibility helpers back after a force stop (restore_key_services; ServiceRepair). */
    final boolean restoreKeyServices;
    /** Whether themes may show a wallpaper (config.json, wallpaper). */
    final boolean wallpaperEnabled;
    /** Full-screen picture behind the launcher, or null for the plain colour. */
    final File wallpaper;
    /** Rotating theme images, or the single wallpaper when no collection is configured. */
    final List<File> wallpapers;
    final int wallpaperRotationMinutes;
    final int wallpaperDim;
    /** The dock band's opacity in percent (config.json dock_opacity, 30-100): below 100 the wallpaper shows through. */
    final int dockOpacity;
    /** The dock band's corner radius in dp (dock_radius): bigger is more pill-like. */
    final int dockRadius;
    /** The dock band's padding around its tiles in dp (dock_padding): room above, below and at the sides. */
    final int dockPadding;
    /**
     * Playback order for a wallpaper collection: {@code sequential} or {@code shuffle}. Missing or
     * invalid values keep the historical shuffle so existing themes rotate exactly as before.
     */
    final String wallpaperOrder;
    /** Apple still-wallpaper source (option 1): on by default, the bundled macOS pictures replace the theme's stills. */
    final boolean wallpaperStillsEnabled;
    /** Which still-wallpaper manifest: "apple" (built-in) or a remote {"images":[...]} manifest URL/assets file. */
    final String wallpaperStillsManifest;
    /** Whether the overlay file was present and parsed. */
    final boolean overlayApplied;
    /** Festive skin from a theme (festival, festival_until, greeting, accent_color); {@link Festival#NONE} if none. */
    final Festival festival;
    /** F1 weekends from a theme's race_calendar (see RaceWeekend); empty when the theme has none. */
    final List<RaceWeekend.Race> raceCalendar;
    /** Cinematic top shelf (config.xml, cinematic_home): the focused dock app's artwork behind a larger shelf. */
    final boolean cinematicHome;
    /** The glow in the focused app's colour behind the dock (config.xml, ambient_glow); false keeps the background plain. */
    final boolean ambientGlow;
    /** The focus highlight in the focused app's colour on every tile (config.xml, app_glow), as cinematic_home does for the dock. */
    final boolean appGlow;
    /** The rows fade out under the clock instead of being cut off (config.xml, fade_rows); TopFade. */
    final boolean fadeRows;
    /** Minutes Home may sit untouched before the clock screensaver (config.xml, home_idle_clock_minutes); 0 is off. */
    final int homeIdleClockMinutes;
    /** The dock band as light frosted glass like the pills (config.xml, dock_glass); false keeps the solid band. */
    final boolean dockGlass;
    /** The dock band's padding equals the gap between its tiles (config.xml, dock_even_padding); false keeps the fixed padding. */
    final boolean dockEvenPadding;
    /** The dock band and its edge draw (dock_band); false leaves the tiles floating on the wallpaper. */
    final boolean dockBand;
    /** The dock position dots under the cinematic shelf's name (config.xml, cinematic_dots); false leaves them out. */
    final boolean cinematicDots;
    /** The cinematic shelf keeps the white focus highlight instead of the app's colour (config.xml, cinematic_white_focus). */
    final boolean cinematicWhiteFocus;
    /** The Wi-Fi pill's icon green while the TV is online (config.xml, wifi_status_color); false keeps it white. */
    final boolean wifiStatusColor;
    /** Opacity of the app's artwork behind the cinematic shelf, 0 to 100 (config.xml, cinematic_art); 50 as before. */
    final int cinematicArt;
    /** Strength of the cinematic shelf's dark scrim, 0 to 100 percent (config.xml, cinematic_scrim); 100 as before. */
    final int cinematicScrim;
    /** A rotating collection's groups by time of day, as file names (config.xml, wallpaper_moods); empty rotates through all of it. */
    final Map<String, Set<String>> wallpaperMoods;
    /** Shape of the glow behind the focused app (config.xml, glow_style): {@link #GLOW_RADIAL} or {@link #GLOW_HORIZON}. */
    final String glowStyle;
    /** The focus highlight's look (config.xml, glass_style): {@link #GLASS_DEFAULT}, {@link #GLASS_RIM} or {@link #GLASS_HALO}. */
    final String glassStyle;

    static final String GLOW_RADIAL = "radial", GLOW_HORIZON = "horizon";
    static final String GLASS_DEFAULT = "glass", GLASS_RIM = "rim", GLASS_HALO = "halo";
    /** Show each rotating wallpaper's name from wallpapers/captions.txt (config.xml / theme wallpaper_captions). */
    final boolean wallpaperCaptions;
    /** Video wallpaper on: stream a looping, muted clip behind Home (Aerial-style) instead of a still picture. */
    final boolean wallpaperVideoEnabled;
    /** Video manifest: "aerial" (built-in Apple list) or a remote {"videos":[{"url":...}]} URL. */
    final String wallpaperVideoManifest;
    /** Theme colours and sky opacity follow the live weather and day/night (weather_theme_link). */
    final boolean weatherThemeLink;
    /** Restrained weather particle/veil layer (weather_effects), off under reduced_motion. */
    final boolean weatherEffects;
    /** Prefer wallpapers whose tags match today's weather category (weather_wallpaper_link). */
    final boolean weatherWallpaperLink;
    /** Optional per-condition token overrides from a theme's weather_palette object. */
    final JSONObject weatherPalette;
    /** Network wallpaper acquisition rules: hosts, keywords, resolution and per-fetch cap. */
    final WallpaperFilter.Rules wallpaperFilter;
    /** Magic wallpaper ambient layer and its intensity (0 light, 1 standard, 2 vivid). */
    final boolean magicWallpaper;
    final int magicIntensity;
    /** Include uploaded and favourited photos in the wallpaper rotation. */
    final boolean familyAlbum;
    /** Flip-clock screensaver with now-playing line, spectrum and magic backdrop. */
    final boolean flipClock;
    final boolean clockSpectrum;
    /** Outline glow around the focused tile from the magic layer (magic_selection). */
    final boolean magicSelection;
    /** Top-bar clock texture: "glass" (light rim) or "frosted" (opaque matte) (clock_texture). */
    final String clockTexture;
    /** Wrap Left/Right at both ends of a single row instead of stopping (row_wrap). */
    final boolean rowWrap;
    /** Short remote navigation click (key_sounds); off by default. */
    final boolean keySounds;
    /** Low-spec downgrade: "auto" detects low RAM, "on" always simplifies effects, "off" keeps them (low_spec_mode). */
    final String lowSpecMode;
    /** Show a light toast when removable storage is mounted (usb_reminder). */
    final boolean usbReminder;
    /** Universal MediaSession music island in the top bar, Yunqi prioritised (music_island). */
    final boolean musicIsland;
    /** Answer VIEW_INPUTS with the Inputs menu (handle_view_inputs); see InputsRequestActivity. */
    final boolean handleViewInputs;
    /** Hold OK on a tile opens a menu (Move, Remove from Home, App info) instead of App info (config.xml / theme tile_menu). */
    final boolean tileMenu;
    /** With wifi_status_color, the icon orange while connected without internet (a captive portal) and red while offline (config.xml, wifi_status_warnings). */
    final boolean wifiStatusWarnings;
    /** Apps shown as round logo buttons in the top bar, left of the network pill, and no longer as tiles (config.xml, top_bar_apps). */
    final List<String> topBarApps;
    /** The greeting above the clock (Good evening); false hides it (config.xml, show_greeting). */
    final boolean showGreeting;
    /** The date and the line between it and the clock in the clock's full white instead of dimmed (config.xml, header_white). */
    final boolean headerWhite;
    /** The clock screensaver over Home's wallpaper instead of the black glow (config.xml, clock_wallpaper). */
    final boolean clockWallpaper;
    /** How dark the clock screensaver's wallpaper is, 0 to 90 % (config.xml, clock_wallpaper_dim). */
    final int clockWallpaperDim;
    /** The clock screensaver's coloured glow; false leaves the clock on plain black, e.g. for an OLED (config.xml, clock_glow). */
    final boolean clockGlow;
    /** Every app in the dock's row, which scrolls sideways, and no grid below it (config.xml, single_row); needs dock_row. */
    final boolean singleRow;
    /** With single_row, the band runs behind every app in the row, not only the dock apps (config.xml, dock_band_all). */
    final boolean dockBandAll;

    private Config(List<String> dockApps, boolean fillDock, List<String> hiddenApps, List<String> libraryApps, List<String> libraryExcludedApps, String liveTvPackage,
                   String liveTvAction, String liveTvInputId, Map<String, String> launchActions, Map<String, String> appLabels,
                   Map<String, String> appBanners, String sourcePanelService, String sourcePanelAction,
                   String sourcePanelExtra, boolean coocaaSources, String inputAction, List<String> inputSources,
                   String inputUriScheme, int columns, int rowsBelowDock, boolean animations, boolean advancedEffects,
                   boolean shamsiDate, String greetingName, boolean moduleCards, boolean reducedMotion, boolean bootToLiveTv, boolean openOnStartChoice, boolean dockTitle, boolean dockRow, boolean topMenu, boolean launcherSettingsButton, boolean reorderButton, boolean showNetworkPill, boolean showInputsPill, boolean iconOnlyButtons, boolean iconOnlyInputs, boolean libraryButton, boolean showLibraryPill, int wifiLabelWidth, boolean alwaysShowNames, boolean wallpaperTrueColor, boolean focusOvershoot, String vpnApp,
                   boolean showHomeSettingsShortcut, boolean showStats, String gameDay, boolean appLibrary, boolean appLibrarySelection, boolean libraryOkOpens, boolean uniformTiles, int backgroundColor, int skyIntensity,
                   int[] settingsKeycodes, boolean settingsKeyPanel, boolean restoreKeyServices, boolean wallpaperEnabled, File wallpaper, List<File> wallpapers,
                   int wallpaperRotationMinutes, int wallpaperDim, int dockOpacity, int dockRadius, int dockPadding, String wallpaperOrder, boolean overlayApplied,
                   Festival festival, int[] inputKeycodes, List<String> appKeys, String stockHomeRedirect,
                   List<RaceWeekend.Race> raceCalendar, boolean cinematicHome, boolean ambientGlow, boolean appGlow, boolean fadeRows, int homeIdleClockMinutes,
                   boolean keyFilter, boolean dockGlass, String glowStyle, boolean wallpaperCaptions,
                   boolean handleViewInputs, boolean tileMenu, boolean dockEvenPadding, boolean dockBand, boolean cinematicDots, boolean cinematicWhiteFocus, boolean wifiStatusColor, int cinematicScrim, int cinematicArt,
                   Map<String, Set<String>> wallpaperMoods, boolean gamepadPassthrough, boolean consumeVolumeKeys, boolean powerOnHome, boolean homeLongPressHome, boolean wifiStatusWarnings, List<String> topBarApps, boolean showGreeting, boolean headerWhite, boolean clockWallpaper, int clockWallpaperDim, boolean clockGlow, String glassStyle, boolean singleRow, boolean dockBandAll, boolean lunarDate, int lunarUtcOffset, boolean dateBelowClock, boolean vpnPill, String locale, boolean powerOnHomeAlways, boolean inputsConnectedOnly,
                   int openOnStartNetworkWait, boolean openOnStartOnWake, boolean iconOnlyVpn, String clockFormat, boolean backOpensClock, boolean glowSnap,
                   boolean wallpaperVideoEnabled, String wallpaperVideoManifest,
                   boolean wallpaperStillsEnabled, String wallpaperStillsManifest, boolean dockOnly, int dockCount, boolean dockShowNames,
                   boolean weatherThemeLink, boolean weatherEffects, boolean weatherWallpaperLink,
                   JSONObject weatherPalette, WallpaperFilter.Rules wallpaperFilter,
                   boolean magicWallpaper, int magicIntensity, boolean familyAlbum,
                   boolean flipClock, boolean clockSpectrum, boolean magicSelection,
                   String clockTexture, boolean rowWrap, boolean keySounds,
                   String lowSpecMode, boolean usbReminder, boolean musicIsland) {
        this.handleViewInputs = handleViewInputs;
        this.tileMenu = tileMenu;
        this.inputKeycodes = inputKeycodes;
        this.appKeys = Collections.unmodifiableList(appKeys);
        this.keyFilter = keyFilter;
        this.stockHomeRedirect = stockHomeRedirect;
        this.dockApps = Collections.unmodifiableList(dockApps);
        this.fillDock = fillDock;
        this.hiddenApps = Collections.unmodifiableList(hiddenApps);
        this.libraryApps = Collections.unmodifiableList(libraryApps);
        this.libraryExcludedApps = Collections.unmodifiableList(libraryExcludedApps);
        this.liveTvPackage = liveTvPackage;
        this.liveTvAction = liveTvAction;
        this.liveTvInputId = liveTvInputId;
        this.launchActions = Collections.unmodifiableMap(launchActions);
        this.appLabels = Collections.unmodifiableMap(appLabels);
        this.appBanners = Collections.unmodifiableMap(appBanners);
        this.sourcePanelService = sourcePanelService;
        this.sourcePanelAction = sourcePanelAction;
        this.sourcePanelExtra = sourcePanelExtra;
        this.coocaaSources = coocaaSources;
        this.inputAction = inputAction;
        this.inputSources = Collections.unmodifiableList(inputSources);
        this.inputUriScheme = inputUriScheme;
        this.columns = columns;
        this.rowsBelowDock = rowsBelowDock;
        this.dockOnly = dockOnly;
        this.dockCount = dockCount;
        this.dockShowNames = dockShowNames;
        this.animations = animations;
        this.advancedEffects = advancedEffects;
        this.shamsiDate = shamsiDate;
        this.lunarDate = lunarDate;
        this.lunarUtcOffset = lunarUtcOffset;
        this.dateBelowClock = dateBelowClock;
        this.vpnPill = vpnPill;
        this.locale = locale;
        this.greetingName = greetingName;
        this.moduleCards = moduleCards;
        this.reducedMotion = reducedMotion;
        this.bootToLiveTv = bootToLiveTv;
        this.openOnStartChoice = openOnStartChoice;
        this.dockTitle = dockTitle;
        this.dockRow = dockRow;
        this.topMenu = topMenu;
        this.launcherSettingsButton = launcherSettingsButton;
        this.reorderButton = reorderButton;
        this.showNetworkPill = showNetworkPill;
        this.showInputsPill = showInputsPill;
        this.iconOnlyButtons = iconOnlyButtons;
        this.iconOnlyInputs = iconOnlyInputs;
        this.iconOnlyVpn = iconOnlyVpn;
        this.backOpensClock = backOpensClock;
        this.glowSnap = glowSnap;
        this.wallpaperVideoEnabled = wallpaperVideoEnabled;
        this.wallpaperVideoManifest = wallpaperVideoManifest;
        this.libraryButton = libraryButton;
        this.showLibraryPill = showLibraryPill;
        this.wifiLabelWidth = wifiLabelWidth;
        this.alwaysShowNames = alwaysShowNames;
        this.wallpaperTrueColor = wallpaperTrueColor;
        this.focusOvershoot = focusOvershoot;
        this.vpnApp = vpnApp;
        this.showHomeSettingsShortcut = showHomeSettingsShortcut;
        this.showStats = showStats;
        this.gameDay = gameDay;
        this.appLibrary = appLibrary;
        this.appLibrarySelection = appLibrarySelection;
        this.libraryOkOpens = libraryOkOpens;
        this.uniformTiles = uniformTiles;
        this.backgroundColor = backgroundColor;
        this.skyIntensity = skyIntensity;
        this.settingsKeycodes = settingsKeycodes;
        this.settingsKeyPanel = settingsKeyPanel;
        this.restoreKeyServices = restoreKeyServices;
        this.wallpaperEnabled = wallpaperEnabled;
        this.wallpaper = wallpaper;
        this.wallpapers = Collections.unmodifiableList(wallpapers);
        this.wallpaperRotationMinutes = wallpaperRotationMinutes;
        this.wallpaperDim = wallpaperDim;
        this.dockOpacity = dockOpacity;
        this.dockRadius = dockRadius;
        this.dockPadding = dockPadding;
        this.wallpaperOrder = wallpaperOrder;
        this.wallpaperStillsEnabled = wallpaperStillsEnabled;
        this.wallpaperStillsManifest = wallpaperStillsManifest;
        this.overlayApplied = overlayApplied;
        this.festival = festival;
        this.raceCalendar = Collections.unmodifiableList(raceCalendar);
        this.cinematicHome = cinematicHome;
        this.ambientGlow = ambientGlow;
        this.appGlow = appGlow;
        this.fadeRows = fadeRows;
        this.homeIdleClockMinutes = homeIdleClockMinutes;
        this.dockGlass = dockGlass;
        this.dockEvenPadding = dockEvenPadding;
        this.dockBand = dockBand;
        this.cinematicDots = cinematicDots;
        this.cinematicWhiteFocus = cinematicWhiteFocus;
        this.wifiStatusColor = wifiStatusColor;
        this.cinematicArt = cinematicArt;
        this.cinematicScrim = cinematicScrim;
        this.wallpaperMoods = wallpaperMoods;
        this.gamepadPassthrough = gamepadPassthrough;
        this.consumeVolumeKeys = consumeVolumeKeys;
        this.powerOnHome = powerOnHome;
        this.homeLongPressHome = homeLongPressHome;
        this.powerOnHomeAlways = powerOnHomeAlways;
        this.inputsConnectedOnly = inputsConnectedOnly;
        this.openOnStartNetworkWait = openOnStartNetworkWait;
        this.openOnStartOnWake = openOnStartOnWake;
        this.clockFormat = clockFormat;
        this.wifiStatusWarnings = wifiStatusWarnings;
        this.topBarApps = Collections.unmodifiableList(topBarApps);
        this.showGreeting = showGreeting;
        this.headerWhite = headerWhite;
        this.clockWallpaper = clockWallpaper;
        this.clockWallpaperDim = clockWallpaperDim;
        this.clockGlow = clockGlow;
        this.singleRow = singleRow;
        this.dockBandAll = dockBandAll;
        this.glowStyle = glowStyle(glowStyle);
        this.wallpaperCaptions = wallpaperCaptions;
        this.glassStyle = glassStyle(glassStyle);
        this.weatherThemeLink = weatherThemeLink;
        this.weatherEffects = weatherEffects;
        this.weatherWallpaperLink = weatherWallpaperLink;
        this.magicWallpaper = magicWallpaper;
        this.magicIntensity = magicIntensity;
        this.familyAlbum = familyAlbum;
        this.flipClock = flipClock;
        this.clockSpectrum = clockSpectrum;
        this.magicSelection = magicSelection;
        this.clockTexture = "frosted".equals(clockTexture) ? "frosted" : "glass";
        this.rowWrap = rowWrap;
        this.keySounds = keySounds;
        this.lowSpecMode = "on".equals(lowSpecMode) ? "on" : "off".equals(lowSpecMode) ? "off" : "auto";
        this.usbReminder = usbReminder;
        this.musicIsland = musicIsland;
        this.weatherPalette = weatherPalette;
        this.wallpaperFilter = wallpaperFilter;
    }

    /** A known glow_style, or radial (the default) for anything else. */
    static String glowStyle(String value) {
        return value != null && GLOW_HORIZON.equalsIgnoreCase(value.trim()) ? GLOW_HORIZON : GLOW_RADIAL;
    }

    /** A known glass_style, or glass (the default) for anything else. */
    static String glassStyle(String value) {
        if (value == null) return GLASS_DEFAULT;
        String v = value.trim();
        if (GLASS_RIM.equalsIgnoreCase(v)) return GLASS_RIM;
        return GLASS_HALO.equalsIgnoreCase(v) ? GLASS_HALO : GLASS_DEFAULT;
    }

    /** The folder the theme tools push into; null when external storage is unavailable. */
    static File dir(Context ctx) {
        return ctx.getExternalFilesDir(null);
    }

    static Config load(Context ctx) {
        Resources res = ctx.getResources();
        List<String> dock = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.dock_apps)));
        boolean fillDock = res.getBoolean(R.bool.fill_dock);
        List<String> hidden = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.hidden_apps)));
        List<String> libraryApps = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.library_apps)));
        List<String> libraryExcludedApps = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.library_excluded_apps)));
        String liveTv = res.getString(R.string.live_tv_package).trim();
        String liveTvAction = res.getString(R.string.live_tv_action).trim();
        String liveTvInputId = res.getString(R.string.live_tv_input_id).trim();
        List<String> launchActions = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.launch_actions)));
        List<String> appLabels = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.app_labels)));
        List<String> appBanners = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.app_banners)));
        String panelService = res.getString(R.string.source_panel_service).trim();
        String panelAction = res.getString(R.string.source_panel_action).trim();
        String panelExtra = res.getString(R.string.source_panel_extra).trim();
        boolean coocaaSources = res.getBoolean(R.bool.coocaa_sources);
        String inputAction = res.getString(R.string.input_action).trim();
        List<String> inputSources = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.input_sources)));
        String inputUriScheme = res.getString(R.string.input_uri_scheme).trim();
        int columns = res.getInteger(R.integer.columns);
        int rowsBelow = res.getInteger(R.integer.rows_below_dock);
        boolean animations = res.getBoolean(R.bool.animations);
        boolean advancedEffects = res.getBoolean(R.bool.advanced_effects);
        boolean shamsi = res.getBoolean(R.bool.shamsi_date);
        boolean lunar = res.getBoolean(R.bool.lunar_date);
        int lunarOffset = -1;
        String greetingName = res.getString(R.string.greeting_name).trim();
        boolean moduleCards = res.getBoolean(R.bool.module_cards);
        boolean reducedMotion = res.getBoolean(R.bool.reduced_motion);
        boolean bootToLiveTv = res.getBoolean(R.bool.boot_to_live_tv);
        boolean openOnStartChoice = res.getBoolean(R.bool.open_on_start_choice);
        int openOnStartNetworkWait = res.getInteger(R.integer.open_on_start_network_wait);
        boolean openOnStartOnWake = res.getBoolean(R.bool.open_on_start_on_wake);
        boolean dockTitle = res.getBoolean(R.bool.dock_title);
        boolean dockRow = res.getBoolean(R.bool.dock_row);
        boolean dockOnly = res.getBoolean(R.bool.dock_only);
        int dockCount = res.getInteger(R.integer.dock_count);
        boolean dockShowNames = res.getBoolean(R.bool.dock_show_names);
        boolean topMenu = res.getBoolean(R.bool.top_menu);
        boolean launcherSettingsButton = res.getBoolean(R.bool.launcher_settings_button);
        boolean reorderButton = res.getBoolean(R.bool.reorder_button);
        boolean showNetworkPill = res.getBoolean(R.bool.show_network_pill);
        boolean showInputsPill = res.getBoolean(R.bool.show_inputs_pill);
        boolean iconOnlyButtons = res.getBoolean(R.bool.icon_only_buttons);
        boolean iconOnlyInputs = res.getBoolean(R.bool.icon_only_inputs);
        boolean iconOnlyVpn = res.getBoolean(R.bool.icon_only_vpn);
        boolean backOpensClock = res.getBoolean(R.bool.back_opens_clock);
        boolean glowSnap = res.getBoolean(R.bool.glow_snap);
        boolean libraryButton = res.getBoolean(R.bool.library_button);
        boolean showLibraryPill = res.getBoolean(R.bool.show_library_pill);
        int wifiLabelWidth = res.getInteger(R.integer.wifi_label_width);
        boolean alwaysShowNames = res.getBoolean(R.bool.always_show_names);
        boolean wallpaperTrueColor = res.getBoolean(R.bool.wallpaper_true_color);
        boolean focusOvershoot = res.getBoolean(R.bool.focus_overshoot);
        boolean wallpaperCaptions = res.getBoolean(R.bool.wallpaper_captions);
        boolean wallpaperVideoEnabled = res.getBoolean(R.bool.wallpaper_video_enabled);
        String wallpaperVideoManifest = res.getString(R.string.wallpaper_video_manifest).trim();
        boolean wallpaperStillsEnabled = res.getBoolean(R.bool.wallpaper_stills_enabled);
        String wallpaperStillsManifest = res.getString(R.string.wallpaper_stills_manifest).trim();
        boolean tileMenu = res.getBoolean(R.bool.tile_menu);
        String vpn = res.getString(R.string.vpn_app).trim();
        boolean homeSettings = res.getBoolean(R.bool.show_home_settings_shortcut);
        boolean showStats = res.getBoolean(R.bool.show_stats);
        String gameDay = res.getString(R.string.game_day).trim();
        boolean library = res.getBoolean(R.bool.app_library);
        boolean librarySelection = res.getBoolean(R.bool.app_library_selection);
        boolean libraryOkOpens = res.getBoolean(R.bool.library_ok_opens);
        boolean uniformTiles = res.getBoolean(R.bool.uniform_tiles);
        int background = 0xFF000000;
        int skyIntensity = res.getInteger(R.integer.sky_intensity);
        int[] settingsKeycodes = res.getIntArray(R.array.settings_key_keycodes);
        boolean settingsKeyPanel = res.getBoolean(R.bool.settings_key_panel);
        boolean restoreKeyServices = res.getBoolean(R.bool.restore_key_services);
        int[] inputKeycodes = res.getIntArray(R.array.input_key_keycodes);
        boolean handleViewInputs = res.getBoolean(R.bool.handle_view_inputs);
        List<String> appKeys = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.app_keys)));
        String stockHomeRedirect = res.getString(R.string.stock_home_redirect).trim();
        boolean cinematic = res.getBoolean(R.bool.cinematic_home);
        boolean ambientGlow = res.getBoolean(R.bool.ambient_glow);
        boolean appGlow = res.getBoolean(R.bool.app_glow);
        boolean fadeRows = res.getBoolean(R.bool.fade_rows);
        int idleClockMinutes = res.getInteger(R.integer.home_idle_clock_minutes);
        boolean keyFilter = res.getBoolean(R.bool.key_filter);
        boolean gamepadPassthrough = res.getBoolean(R.bool.gamepad_passthrough);
        boolean consumeVolumeKeys = res.getBoolean(R.bool.consume_volume_keys);
        boolean powerOnHome = res.getBoolean(R.bool.power_on_home);
        boolean homeLongPressHome = res.getBoolean(R.bool.home_long_press_home);
        boolean powerOnHomeAlways = res.getBoolean(R.bool.power_on_home_always);
        boolean inputsConnectedOnly = res.getBoolean(R.bool.inputs_connected_only);
        String clockFormat = res.getString(R.string.clock_format);
        boolean dockGlass = res.getBoolean(R.bool.dock_glass);
        boolean dockEvenPadding = res.getBoolean(R.bool.dock_even_padding);
        boolean dockBand = res.getBoolean(R.bool.dock_band);
        boolean cinematicDots = res.getBoolean(R.bool.cinematic_dots);
        boolean cinematicWhiteFocus = res.getBoolean(R.bool.cinematic_white_focus);
        boolean wifiStatusColor = res.getBoolean(R.bool.wifi_status_color);
        int cinematicArt = res.getInteger(R.integer.cinematic_art);
        int cinematicScrim = res.getInteger(R.integer.cinematic_scrim);
        Map<String, Set<String>> wallpaperMoods = moods(res.getString(R.string.wallpaper_moods));
        String glowStyle = res.getString(R.string.glow_style);
        boolean wifiStatusWarnings = res.getBoolean(R.bool.wifi_status_warnings);
        boolean dateBelowClock = res.getBoolean(R.bool.date_below_clock);
        boolean vpnPill = res.getBoolean(R.bool.vpn_pill);
        String locale = res.getString(R.string.locale).trim();
        List<String> topBarApps = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.top_bar_apps)));
        boolean showGreeting = res.getBoolean(R.bool.show_greeting);
        boolean headerWhite = res.getBoolean(R.bool.header_white);
        boolean clockWallpaper = res.getBoolean(R.bool.clock_wallpaper);
        int clockWallpaperDim = res.getInteger(R.integer.clock_wallpaper_dim);
        boolean clockGlow = res.getBoolean(R.bool.clock_glow);
        String glassStyle = res.getString(R.string.glass_style);
        boolean singleRow = res.getBoolean(R.bool.single_row);
        boolean dockBandAll = res.getBoolean(R.bool.dock_band_all);
        boolean weatherThemeLink = res.getBoolean(R.bool.weather_theme_link);
        boolean weatherEffects = res.getBoolean(R.bool.weather_effects);
        boolean weatherWallpaperLink = res.getBoolean(R.bool.weather_wallpaper_link);
        boolean magicWallpaper = res.getBoolean(R.bool.magic_wallpaper);
        int magicIntensity = res.getInteger(R.integer.magic_wallpaper_intensity);
        boolean familyAlbum = res.getBoolean(R.bool.family_album);
        boolean flipClock = res.getBoolean(R.bool.flip_clock);
        boolean clockSpectrum = res.getBoolean(R.bool.clock_spectrum);
        boolean magicSelection = res.getBoolean(R.bool.magic_selection);
        String clockTexture = res.getString(R.string.clock_texture);
        boolean rowWrap = res.getBoolean(R.bool.row_wrap);
        boolean keySounds = res.getBoolean(R.bool.key_sounds);
        String lowSpecMode = res.getString(R.string.low_spec_mode);
        boolean usbReminder = res.getBoolean(R.bool.usb_reminder);
        boolean musicIsland = res.getBoolean(R.bool.music_island);
        boolean wallpaperFilterEnabled = true;
        boolean wallpaperAvoidCards = res.getBoolean(R.bool.wallpaper_avoid_cards);
        boolean wallpaperQualityFirst = res.getBoolean(R.bool.wallpaper_quality_first);
        int fetchLimit = res.getInteger(R.integer.wallpaper_fetch_limit);
        String allowHosts = res.getString(R.string.wallpaper_allow_hosts).trim();
        String excludeHosts = res.getString(R.string.wallpaper_exclude_hosts).trim();
        String fetchKeywords = res.getString(R.string.wallpaper_fetch_keywords).trim();
        int minLongEdge = res.getInteger(R.integer.wallpaper_min_long_edge);
        int minShortEdge = res.getInteger(R.integer.wallpaper_min_short_edge);
        JSONObject weatherPalette = null;
        boolean applied = false;

        File dir = dir(ctx);
        File file = dir != null ? new File(dir, FILE_NAME) : null;
        boolean mounted = Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState());
        JSONObject json = readOverlay(ctx, file, mounted);
        if (json != null) {
            applied = true;
            dock = stringList(json, "dock_apps", dock);
            fillDock = bool(json, "fill_dock", fillDock);
            hidden = stringList(json, "hidden_apps", hidden);
            libraryApps = stringList(json, "library_apps", libraryApps);
            libraryExcludedApps = stringList(json, "library_excluded_apps", libraryExcludedApps);
            liveTv = string(json, "live_tv_package", liveTv);
            liveTvAction = string(json, "live_tv_action", liveTvAction);
            liveTvInputId = string(json, "live_tv_input_id", liveTvInputId);
            launchActions = stringList(json, "launch_actions", launchActions);
            appLabels = stringList(json, "app_labels", appLabels);
            appBanners = stringList(json, "app_banners", appBanners);
            panelService = string(json, "source_panel_service", panelService);
            panelAction = string(json, "source_panel_action", panelAction);
            panelExtra = string(json, "source_panel_extra", panelExtra).trim();
            coocaaSources = bool(json, "coocaa_sources", coocaaSources);
            inputAction = string(json, "input_action", inputAction);
            inputSources = stringList(json, "input_sources", inputSources);
            inputUriScheme = string(json, "input_uri_scheme", inputUriScheme).trim();
            columns = integer(json, "columns", columns, 1, 8);
            rowsBelow = integer(json, "rows_below_dock", rowsBelow, 0, 3);
            animations = bool(json, "animations", animations);
            advancedEffects = bool(json, "advanced_effects", advancedEffects);
            shamsi = bool(json, "shamsi_date", shamsi);
            lunar = bool(json, "lunar_date", lunar);
            lunarOffset = integer(json, "lunar_utc_offset", lunarOffset, -1, 14);
            greetingName = string(json, "greeting_name", greetingName).trim();
            moduleCards = bool(json, "module_cards", moduleCards);
            reducedMotion = bool(json, "reduced_motion", reducedMotion);
            bootToLiveTv = bool(json, "boot_to_live_tv", bootToLiveTv);
            openOnStartChoice = bool(json, "open_on_start_choice", openOnStartChoice);
            openOnStartNetworkWait = integer(json, "open_on_start_network_wait", openOnStartNetworkWait, 0, 600);
            openOnStartOnWake = bool(json, "open_on_start_on_wake", openOnStartOnWake);
            dockTitle = bool(json, "dock_title", dockTitle);
            dockRow = bool(json, "dock_row", dockRow);
            dockOnly = bool(json, "dock_only", dockOnly);
            dockCount = integer(json, "dock_count", dockCount, 1, 12);
            dockShowNames = bool(json, "dock_show_names", dockShowNames);
            topMenu = bool(json, "top_menu", topMenu);
            launcherSettingsButton = bool(json, "launcher_settings_button", launcherSettingsButton);
            reorderButton = bool(json, "reorder_button", reorderButton);
            showNetworkPill = bool(json, "show_network_pill", showNetworkPill);
            showInputsPill = bool(json, "show_inputs_pill", showInputsPill);
            iconOnlyButtons = bool(json, "icon_only_buttons", iconOnlyButtons);
            iconOnlyInputs = bool(json, "icon_only_inputs", iconOnlyInputs);
            iconOnlyVpn = bool(json, "icon_only_vpn", iconOnlyVpn);
            backOpensClock = bool(json, "back_opens_clock", backOpensClock);
            glowSnap = bool(json, "glow_snap", glowSnap);
            libraryButton = bool(json, "library_button", libraryButton);
            showLibraryPill = bool(json, "show_library_pill", showLibraryPill);
            wifiLabelWidth = integer(json, "wifi_label_width", wifiLabelWidth, 0, 300);
            alwaysShowNames = bool(json, "always_show_names", alwaysShowNames);
            wallpaperTrueColor = bool(json, "wallpaper_true_color", wallpaperTrueColor);
            focusOvershoot = bool(json, "focus_overshoot", focusOvershoot);
            wallpaperCaptions = bool(json, "wallpaper_captions", wallpaperCaptions);
            wallpaperVideoEnabled = bool(json, "wallpaper_video_enabled", wallpaperVideoEnabled);
            wallpaperVideoManifest = string(json, "wallpaper_video_manifest", wallpaperVideoManifest).trim();
            wallpaperStillsEnabled = bool(json, "wallpaper_stills_enabled", wallpaperStillsEnabled);
            wallpaperStillsManifest = string(json, "wallpaper_stills_manifest", wallpaperStillsManifest).trim();
            tileMenu = bool(json, "tile_menu", tileMenu);
            vpn = string(json, "vpn_app", vpn);
            homeSettings = bool(json, "show_home_settings_shortcut", homeSettings);
            showStats = bool(json, "show_stats", showStats);
            gameDay = string(json, "game_day", gameDay);
            library = bool(json, "app_library", library);
            librarySelection = bool(json, "app_library_selection", librarySelection);
            libraryOkOpens = bool(json, "library_ok_opens", libraryOkOpens);
            uniformTiles = bool(json, "uniform_tiles", uniformTiles);
            background = color(json, "background_color", background);
            skyIntensity = integer(json, "sky_intensity", skyIntensity, 0, 100);
            settingsKeycodes = intArray(json, "settings_key_keycodes", settingsKeycodes);
            settingsKeyPanel = bool(json, "settings_key_panel", settingsKeyPanel);
            restoreKeyServices = bool(json, "restore_key_services", restoreKeyServices);
            inputKeycodes = intArray(json, "input_key_keycodes", inputKeycodes);
            handleViewInputs = bool(json, "handle_view_inputs", handleViewInputs);
            appKeys = stringList(json, "app_keys", appKeys);
            stockHomeRedirect = string(json, "stock_home_redirect", stockHomeRedirect);
            cinematic = bool(json, "cinematic_home", cinematic);
            ambientGlow = bool(json, "ambient_glow", ambientGlow);
            appGlow = bool(json, "app_glow", appGlow);
            fadeRows = bool(json, "fade_rows", fadeRows);
            idleClockMinutes = integer(json, "home_idle_clock_minutes", idleClockMinutes, 0, 1440);
            keyFilter = bool(json, "key_filter", keyFilter);
            gamepadPassthrough = bool(json, "gamepad_passthrough", gamepadPassthrough);
            consumeVolumeKeys = bool(json, "consume_volume_keys", consumeVolumeKeys);
            powerOnHome = bool(json, "power_on_home", powerOnHome);
            homeLongPressHome = bool(json, "home_long_press_home", homeLongPressHome);
            powerOnHomeAlways = bool(json, "power_on_home_always", powerOnHomeAlways);
            inputsConnectedOnly = bool(json, "inputs_connected_only", inputsConnectedOnly);
            clockFormat = string(json, CLOCK_FORMAT_KEY, clockFormat);
            dockGlass = bool(json, "dock_glass", dockGlass);
            dockEvenPadding = bool(json, "dock_even_padding", dockEvenPadding);
            dockBand = bool(json, "dock_band", dockBand);
            cinematicDots = bool(json, "cinematic_dots", cinematicDots);
            cinematicWhiteFocus = bool(json, "cinematic_white_focus", cinematicWhiteFocus);
            wifiStatusColor = bool(json, "wifi_status_color", wifiStatusColor);
            cinematicArt = integer(json, "cinematic_art", cinematicArt, 0, 100);
            cinematicScrim = integer(json, "cinematic_scrim", cinematicScrim, 0, 100);
            JSONObject moods = json.optJSONObject("wallpaper_moods");
            if (moods != null) wallpaperMoods = moods(moods);
            wifiStatusWarnings = bool(json, "wifi_status_warnings", wifiStatusWarnings);
            dateBelowClock = bool(json, "date_below_clock", dateBelowClock);
            vpnPill = bool(json, "vpn_pill", vpnPill);
            locale = string(json, "locale", locale).trim();
            topBarApps = stringList(json, "top_bar_apps", topBarApps);
            showGreeting = bool(json, "show_greeting", showGreeting);
            headerWhite = bool(json, "header_white", headerWhite);
            clockWallpaper = bool(json, "clock_wallpaper", clockWallpaper);
            clockWallpaperDim = integer(json, "clock_wallpaper_dim", clockWallpaperDim, 0, 90);
            clockGlow = bool(json, "clock_glow", clockGlow);
            singleRow = bool(json, "single_row", singleRow);
            dockBandAll = bool(json, "dock_band_all", dockBandAll);
            glowStyle = string(json, "glow_style", glowStyle);
            glassStyle = string(json, "glass_style", glassStyle);
            weatherThemeLink = bool(json, "weather_theme_link", weatherThemeLink);
            weatherEffects = bool(json, "weather_effects", weatherEffects);
            weatherWallpaperLink = bool(json, "weather_wallpaper_link", weatherWallpaperLink);
            magicWallpaper = bool(json, "magic_wallpaper", magicWallpaper);
            magicIntensity = integer(json, "magic_wallpaper_intensity", magicIntensity, 0, 2);
            familyAlbum = bool(json, "family_album", familyAlbum);
            flipClock = bool(json, "flip_clock", flipClock);
            clockSpectrum = bool(json, "clock_spectrum", clockSpectrum);
            magicSelection = bool(json, "magic_selection", magicSelection);
            clockTexture = string(json, "clock_texture", clockTexture);
            rowWrap = bool(json, "row_wrap", rowWrap);
            keySounds = bool(json, "key_sounds", keySounds);
            lowSpecMode = string(json, "low_spec_mode", lowSpecMode);
            usbReminder = bool(json, "usb_reminder", usbReminder);
            musicIsland = bool(json, "music_island", musicIsland);
            fetchLimit = integer(json, "wallpaper_fetch_limit", fetchLimit, 1, 20);
            allowHosts = joinTerms(json.opt("wallpaper_allow_hosts"), allowHosts);
            excludeHosts = joinTerms(json.opt("wallpaper_exclude_hosts"), excludeHosts);
            fetchKeywords = joinTerms(json.opt("wallpaper_fetch_keywords"), fetchKeywords);
            minLongEdge = integer(json, "wallpaper_min_long_edge", minLongEdge, 320, 3840);
            minShortEdge = integer(json, "wallpaper_min_short_edge", minShortEdge, 240, 2160);
            wallpaperAvoidCards = bool(json, "wallpaper_avoid_cards", wallpaperAvoidCards);
            wallpaperQualityFirst = bool(json, "wallpaper_quality_first", wallpaperQualityFirst);
            weatherPalette = json.optJSONObject("weather_palette");
        }
        SharedPreferences choices = ctx.getSharedPreferences(SETTINGS_NAME, Context.MODE_PRIVATE);
        // 电视端分类设置里的开关覆盖主题默认；没选过时沿用 config.xml / config.json。
        if (choices.contains(WALLPAPER_FETCH_LIMIT_KEY)) {
            int chosenLimit = choices.getInt(WALLPAPER_FETCH_LIMIT_KEY, fetchLimit);
            if (chosenLimit >= 1 && chosenLimit <= 20) fetchLimit = chosenLimit;
        }
        if (choices.contains(WALLPAPER_FILTER_KEY))
            wallpaperFilterEnabled = choices.getBoolean(WALLPAPER_FILTER_KEY, wallpaperFilterEnabled);
        if (choices.contains(WALLPAPER_AVOID_CARDS_KEY))
            wallpaperAvoidCards = choices.getBoolean(WALLPAPER_AVOID_CARDS_KEY, wallpaperAvoidCards);
        if (choices.contains(WALLPAPER_QUALITY_KEY))
            wallpaperQualityFirst = choices.getBoolean(WALLPAPER_QUALITY_KEY, wallpaperQualityFirst);
        if (choices.contains(WEATHER_THEME_LINK_KEY))
            weatherThemeLink = choices.getBoolean(WEATHER_THEME_LINK_KEY, weatherThemeLink);
        if (choices.contains(WEATHER_EFFECTS_KEY))
            weatherEffects = choices.getBoolean(WEATHER_EFFECTS_KEY, weatherEffects);
        if (choices.contains(WEATHER_WALLPAPER_LINK_KEY))
            weatherWallpaperLink = choices.getBoolean(WEATHER_WALLPAPER_LINK_KEY, weatherWallpaperLink);
        if (choices.contains(MAGIC_WALLPAPER_KEY))
            magicWallpaper = choices.getBoolean(MAGIC_WALLPAPER_KEY, magicWallpaper);
        if (choices.contains(MAGIC_INTENSITY_KEY))
            magicIntensity = Math.max(0, Math.min(2,
                    choices.getInt(MAGIC_INTENSITY_KEY, magicIntensity)));
        if (choices.contains(FAMILY_ALBUM_KEY))
            familyAlbum = choices.getBoolean(FAMILY_ALBUM_KEY, familyAlbum);
        if (choices.contains(FLIP_CLOCK_KEY))
            flipClock = choices.getBoolean(FLIP_CLOCK_KEY, flipClock);
        if (choices.contains(CLOCK_SPECTRUM_KEY))
            clockSpectrum = choices.getBoolean(CLOCK_SPECTRUM_KEY, clockSpectrum);
        if (choices.contains(MAGIC_SELECTION_KEY))
            magicSelection = choices.getBoolean(MAGIC_SELECTION_KEY, magicSelection);
        if (choices.contains(CLOCK_TEXTURE_KEY))
            clockTexture = choices.getString(CLOCK_TEXTURE_KEY, clockTexture);
        if (choices.contains(ROW_WRAP_KEY))
            rowWrap = choices.getBoolean(ROW_WRAP_KEY, rowWrap);
        if (choices.contains(KEY_SOUNDS_KEY))
            keySounds = choices.getBoolean(KEY_SOUNDS_KEY, keySounds);
        if (choices.contains(LOW_SPEC_MODE_KEY))
            lowSpecMode = choices.getString(LOW_SPEC_MODE_KEY, lowSpecMode);
        if (choices.contains(USB_REMINDER_KEY))
            usbReminder = choices.getBoolean(USB_REMINDER_KEY, usbReminder);
        if (choices.contains(MUSIC_ISLAND_KEY))
            musicIsland = choices.getBoolean(MUSIC_ISLAND_KEY, musicIsland);
        if (choices.contains(DOCK_SHOW_NAMES_KEY))
            dockShowNames = choices.getBoolean(DOCK_SHOW_NAMES_KEY, dockShowNames);
        WallpaperFilter.Rules wallpaperFilter = new WallpaperFilter.Rules(fetchLimit,
                WallpaperFilter.terms(allowHosts), WallpaperFilter.terms(excludeHosts),
                WallpaperFilter.terms(fetchKeywords), minLongEdge, minShortEdge, null,
                wallpaperFilterEnabled, wallpaperQualityFirst, wallpaperAvoidCards);
        // A top-bar app is moved there, not copied: it leaves the grid.
        for (String pkg : topBarApps) if (!hidden.contains(pkg)) hidden.add(pkg);
        // A theme push or reset invalidates choices made on the TV. On first use, remember the
        // current theme without clearing choices from an older launcher version.
        // Unmounted storage looks like a theme reset; compare only once the file is readable.
        if (mounted) syncThemeChoices(choices, dir, file);
        // 设置页手动选过列数就用它（含 3）；没选过时按应用数自动决定：应用少用 3 列大卡，
        // 应用多自动加到 6 列让卡片变小、尽量一屏放得下。
        int chosenColumns = choices.getInt("columns", -1);
        if (chosenColumns >= 3 && chosenColumns <= 7) columns = chosenColumns;
        else columns = AutoColumns.pick(AutoColumns.countApps(ctx));
        int chosenRows = choices.getInt(ROWS_BELOW_DOCK_KEY, rowsBelow);
        if (chosenRows >= 0 && chosenRows <= 3) rowsBelow = chosenRows;
        // 桌面设置「应用数量」选过就用它（3..8），盖过主题；没选过时沿用主题/默认（dock_count）。
        int chosenDock = choices.getInt(DOCK_COUNT_KEY, -1);
        if (chosenDock >= 3 && chosenDock <= 8) dockCount = chosenDock;
        // 动效与高级动效不再出现在设置里，按机器性能自动开关：低内存 / 小内存档的电视关掉，其余打开。
        boolean lowPerf = isLowPerfDevice(ctx);
        animations = !lowPerf;
        advancedEffects = !lowPerf;
        File wallpaper = dir != null ? new File(dir, WALLPAPER_NAME) : null;
        if (wallpaper != null && !(wallpaper.isFile() && wallpaper.length() > 0)) wallpaper = null;
        // A theme can also switch the wallpaper off while the file is still there.
        boolean wallpaperEnabled = json == null || bool(json, "wallpaper", true);
        if (!wallpaperEnabled) wallpaper = null;
        int rotationMinutes = json == null ? 0 : integer(json, "wallpaper_rotation_minutes", 0, 0, 1440);
        // 桌面设置里选的轮换间隔覆盖主题（1 小时 / 1 天）。必须在下面决定「要不要读 wallpapers/ 目录」之前生效：
        // 主题没写 wallpaper_rotation_minutes 但带了壁纸目录时，选了间隔才轮播起来。
        int chosenInterval = choices.getInt(WALLPAPER_INTERVAL_KEY, 0);
        if (chosenInterval >= 10 && chosenInterval <= 1440) rotationMinutes = chosenInterval;
        int wallpaperDim = json == null ? 0 : integer(json, "wallpaper_dim", 0, 0, 90);
        int dockOpacity = json == null ? 30 : integer(json, "dock_opacity", 30, 30, 100);
        dockOpacity = chosenDockOpacity(choices.getInt(DOCK_OPACITY_KEY, -1), dockOpacity);
        int dockRadius = res.getInteger(R.integer.dock_radius);
        int dockPadding = res.getInteger(R.integer.dock_padding);
        if (json != null) {
            dockRadius = integer(json, "dock_radius", dockRadius, 0, 64);
            dockPadding = integer(json, "dock_padding", dockPadding, 0, 48);
        }
        clockFormat = choices.getString(CLOCK_FORMAT_KEY, clockFormat);
        String wallpaperOrder = json == null ? WallpaperRotation.ORDER_SHUFFLE
                : string(json, "wallpaper_order", WallpaperRotation.ORDER_SHUFFLE);
        // An unknown order must not silently change how an existing collection rotates.
        if (!WallpaperRotation.validOrder(wallpaperOrder)) wallpaperOrder = WallpaperRotation.ORDER_SHUFFLE;
        List<File> wallpapers = new ArrayList<>();
        if (rotationMinutes > 0 && dir != null && wallpaperEnabled) {
            wallpapers.addAll(WallpaperRotation.images(new File(dir, "wallpapers")));
        }
        if (wallpapers.isEmpty() && wallpaper != null) wallpapers.add(wallpaper);
        // An on-TV wallpaper pick overrides the theme: a filename from the wallpapers/
        // collection, or "none". Unset means the theme decides (off by default).
        String wallpaperChoice = choices.getString(WALLPAPER_CHOICE_KEY, null);
        List<File> chosen = WallpaperRotation.chosen(dir == null ? Collections.emptyList()
                : WallpaperRotation.images(new File(dir, "wallpapers")), wallpaper, wallpaperChoice);
        if (chosen != null) {
            wallpapers.clear();
            wallpapers.addAll(chosen);
            wallpaper = chosen.isEmpty() ? null : chosen.get(0);
            wallpaperEnabled = !chosen.isEmpty();
        }
        // Wallpaper source priority: Apple stills are the default, Bing daily wallpapers are the fallback.
        // The on-TV Bing switch still wins when the user turns it on explicitly, and an explicit on-TV
        // wallpaper pick beats any automatic source. The Bing fallback only uses pictures already on disk;
        // warmCache() tops that cache up in the background so it is ready when Apple is unreachable.
        List<File> appleStills = wallpaperStillsEnabled ? WallpaperStills.files(ctx) : Collections.emptyList();
        List<File> bingWallpapers = WallpaperBing.files(ctx);
        boolean explicitBing = WallpaperBing.enabled(ctx);
        boolean pickedOnTv = wallpaperChoice != null;
        List<File> source = null;
        if (explicitBing) {
            if (!bingWallpapers.isEmpty()) source = bingWallpapers;
            else if (!appleStills.isEmpty()) source = appleStills;
        } else if (!pickedOnTv) {
            if (!appleStills.isEmpty()) source = appleStills;
            else if (!bingWallpapers.isEmpty()) source = bingWallpapers;
        }
        if (source != null) {
            wallpapers.clear();
            wallpapers.addAll(source);
            wallpaper = null;
            wallpaperEnabled = true;
            rotationMinutes = Math.max(rotationMinutes, 10);
            wallpaperOrder = WallpaperRotation.ORDER_SHUFFLE;
            // SkyView (the weather photo layer) is painted over the wallpaper; leave it on and neither
            // Apple's nor Bing's pictures would be visible at all.
            skyIntensity = 0;
        }
        // Favourites are an explicit on-TV choice and outrank every automatic source: either one
        // picked picture held on screen, or a rotation limited to the favourites collection.
        List<File> favourites = WallpaperFavorites.files(ctx);
        String picked = WallpaperFavorites.selected(ctx);
        File pickedFile = WallpaperFavorites.find(favourites, picked);
        if (picked != null && pickedFile == null) WallpaperFavorites.clearSelection(ctx);
        if (pickedFile != null) {
            wallpapers.clear();
            wallpapers.add(pickedFile);
            wallpaper = pickedFile;
            wallpaperEnabled = true;
            rotationMinutes = 0;              // hold this one picture, do not rotate
            wallpaperOrder = WallpaperRotation.ORDER_SHUFFLE;
            skyIntensity = 0;
            wallpaperVideoEnabled = false;    // a still the user picked has to be visible
        } else if (WallpaperFavorites.only(ctx) && !favourites.isEmpty()) {
            wallpapers.clear();
            wallpapers.addAll(favourites);
            wallpaper = null;
            wallpaperEnabled = true;
            rotationMinutes = Math.max(rotationMinutes, 10);
            wallpaperOrder = WallpaperRotation.ORDER_SHUFFLE;
            skyIntensity = 0;
            wallpaperVideoEnabled = false;
        }
        // 桌面设置里选了「动态壁纸」就强制开视频壁纸，盖过上面的静态/收藏来源；选了静态壁纸会在设置页清掉这个标记。
        if (choices.getBoolean(WALLPAPER_VIDEO_KEY, false)) {
            wallpaperVideoEnabled = true;
            wallpaperEnabled = true;
            wallpaper = null;
            wallpapers.clear();
            rotationMinutes = Math.max(rotationMinutes, 10);
            skyIntensity = 0;
        }
        // 照片壁纸统一压暗一点：白色文字、图标在任何图上都要看得清（主题给的 wallpaper_dim 更高时以它为准）。
        if (wallpaperEnabled) wallpaperDim = Math.max(wallpaperDim, 22);
        // A festive skin comes only from a theme; config.xml has no festival. seasonal_skin names one the same way
        // but launchers before it ignore the key, so a theme can carry it without older ones showing the diya skin.
        Festival festival = json == null ? Festival.NONE : Festival.parse(festivalName(json),
                string(json, "festival_until", ""), string(json, "greeting", ""), string(json, "accent_color", ""));

        // 手机扫码管理里勾选隐藏的应用合并进隐藏名单；与主题配置分开存，重启和换主题都不丢。
        List<String> phoneHidden = PhoneApps.hidden(ctx);
        if (!phoneHidden.isEmpty()) {
            java.util.Set<String> mergedHidden = new java.util.LinkedHashSet<>(hidden);
            mergedHidden.addAll(phoneHidden);
            hidden = new ArrayList<>(mergedHidden);
        }

        return new Config(dock, fillDock, hidden, libraryApps, libraryExcludedApps, liveTv, liveTvAction, liveTvInputId, packageMap(launchActions), packageMap(appLabels),
                packageMap(appBanners), panelService, panelAction, panelExtra, coocaaSources, inputAction, inputSources, inputUriScheme, Math.max(1, columns),
                Math.max(0, rowsBelow), animations, advancedEffects, shamsi, greetingName, moduleCards, reducedMotion, bootToLiveTv,
                openOnStartChoice, dockTitle, dockRow, topMenu, launcherSettingsButton, reorderButton, showNetworkPill, showInputsPill,
                iconOnlyButtons, iconOnlyInputs, libraryButton, showLibraryPill, wifiLabelWidth, alwaysShowNames, wallpaperTrueColor, focusOvershoot,
                vpn, homeSettings, showStats, gameDay, library, librarySelection, libraryOkOpens, uniformTiles, background,
                Math.max(0, Math.min(100, skyIntensity)), settingsKeycodes, settingsKeyPanel, restoreKeyServices, wallpaperEnabled, wallpaper,
                wallpapers, rotationMinutes, wallpaperDim, dockOpacity, dockRadius, dockPadding, wallpaperOrder, applied, festival, inputKeycodes, appKeys, stockHomeRedirect,
                json == null ? Collections.emptyList() : raceCalendar(json), cinematic, ambientGlow, appGlow, fadeRows,
                Math.max(0, idleClockMinutes), keyFilter, dockGlass, glowStyle, wallpaperCaptions, handleViewInputs, tileMenu, dockEvenPadding,
                dockBand, cinematicDots, cinematicWhiteFocus, wifiStatusColor, cinematicScrim, cinematicArt, wallpaperMoods, gamepadPassthrough,
                consumeVolumeKeys, powerOnHome, homeLongPressHome, wifiStatusWarnings, topBarApps, showGreeting, headerWhite, clockWallpaper,
                Math.max(0, Math.min(90, clockWallpaperDim)), clockGlow, glassStyle, singleRow && dockRow, dockBandAll, lunar, lunarOffset,
                dateBelowClock, vpnPill, locale, powerOnHomeAlways, inputsConnectedOnly,
                Math.max(0, Math.min(600, openOnStartNetworkWait)), openOnStartOnWake, iconOnlyVpn, clockFormat, backOpensClock, glowSnap,
                wallpaperVideoEnabled, wallpaperVideoManifest, wallpaperStillsEnabled, wallpaperStillsManifest,
                dockOnly && dockRow, dockCount, dockShowNames,
                weatherThemeLink, weatherEffects, weatherWallpaperLink, weatherPalette, wallpaperFilter,
                magicWallpaper, magicIntensity, familyAlbum, flipClock, clockSpectrum,
                magicSelection, clockTexture, rowWrap, keySounds, lowSpecMode, usbReminder, musicIsland);
    }

    /**
     * {@code "race_calendar": [{"round": 18, "name": "United States Grand Prix", "place": "Austin",
     * "sessions": [{"name": "FP1", "start": "2026-10-23T17:30:00Z"}, ...]}, ...]}. A race or session that does
     * not parse is left out on its own; the rest of the calendar still counts.
     */
    private static List<RaceWeekend.Race> raceCalendar(JSONObject json) {
        List<RaceWeekend.Race> races = new ArrayList<>();
        JSONArray list = json.optJSONArray("race_calendar");
        if (list == null) return races;
        for (int i = 0; i < list.length(); i++) {
            JSONObject r = list.optJSONObject(i);
            JSONArray sessions = r == null ? null : r.optJSONArray("sessions");
            if (sessions == null) continue;
            List<RaceWeekend.Session> parsed = new ArrayList<>();
            for (int j = 0; j < sessions.length(); j++) {
                JSONObject s = sessions.optJSONObject(j);
                if (s == null) continue;
                String name = s.optString("name", "").trim();
                try {
                    if (!name.isEmpty()) parsed.add(new RaceWeekend.Session(name, java.time.Instant.parse(s.optString("start", ""))));
                } catch (java.time.format.DateTimeParseException ignored) {
                    // a session without a readable start time cannot be counted down
                }
            }
            if (!parsed.isEmpty()) races.add(new RaceWeekend.Race(r.optInt("round", 0),
                    r.optString("name", "Grand Prix").trim(), r.optString("place", "").trim(), parsed));
        }
        return races;
    }

    private static void syncThemeChoices(SharedPreferences choices, File dir, File config) {
        File revision = dir == null ? null : new File(dir, THEME_REVISION_NAME);
        String token = revisionToken(revision);
        String signature = fileStamp(config) + ":" + token;
        String seen = choices.getString(THEME_SIGNATURE_KEY, null);
        if (seen == null) {
            // Existing preferences survive an app upgrade, unless the first launch follows an
            // explicit theme push or reset by the updated tools.
            SharedPreferences.Editor editor = choices.edit();
            if (!"absent".equals(token)) editor.remove("columns").remove("animations")
                    .remove("advanced_effects").remove(ROWS_BELOW_DOCK_KEY).remove(WALLPAPER_CHOICE_KEY)
                    .remove(DOCK_OPACITY_KEY).remove(CLOCK_FORMAT_KEY)
                    .remove(DOCK_SHOW_NAMES_KEY).remove(WEATHER_THEME_LINK_KEY)
                    .remove(WEATHER_EFFECTS_KEY).remove(WEATHER_WALLPAPER_LINK_KEY)
                    .remove(WALLPAPER_FILTER_KEY).remove(WALLPAPER_FETCH_LIMIT_KEY)
                    .remove(WALLPAPER_AVOID_CARDS_KEY).remove(WALLPAPER_QUALITY_KEY)
                    .remove(MAGIC_WALLPAPER_KEY).remove(MAGIC_INTENSITY_KEY).remove(FAMILY_ALBUM_KEY)
                    .remove(FLIP_CLOCK_KEY).remove(CLOCK_SPECTRUM_KEY);
            editor.putString(THEME_SIGNATURE_KEY, signature).commit();
        } else if (!seen.equals(signature)) {
            choices.edit().remove("columns").remove("animations").remove("advanced_effects")
                    .remove(ROWS_BELOW_DOCK_KEY).remove(WALLPAPER_CHOICE_KEY).remove(DOCK_OPACITY_KEY)
                    .remove(CLOCK_FORMAT_KEY).remove(DOCK_SHOW_NAMES_KEY).remove(WEATHER_THEME_LINK_KEY)
                    .remove(WEATHER_EFFECTS_KEY).remove(WEATHER_WALLPAPER_LINK_KEY)
                    .remove(WALLPAPER_FILTER_KEY).remove(WALLPAPER_FETCH_LIMIT_KEY)
                    .remove(WALLPAPER_AVOID_CARDS_KEY).remove(WALLPAPER_QUALITY_KEY)
                    .putString(THEME_SIGNATURE_KEY, signature).commit();
        }
    }

    /** The dock band opacity chosen in Launcher settings, or the theme's when none (or an out-of-range one) is saved. */
    static int chosenDockOpacity(int chosen, int theme) {
        return chosen >= 30 && chosen <= 100 ? chosen : theme;
    }

    /** A weak TV (low-RAM device, or a small heap): animations and advanced effects are off by default there. */
    static boolean isLowPerfDevice(Context ctx) {
        if (ctx == null) return false;
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.KITKAT
                        && am.isLowRamDevice()) return true;
                if (am.getMemoryClass() <= 64) return true;
            }
        } catch (Exception ignored) {
            // missing service or unsupported API: treat as a normal device
        }
        return false;
    }

    private static String fileStamp(File file) {
        return file != null && file.isFile() ? file.length() + "@" + file.lastModified() : "absent";
    }

    private static String revisionToken(File file) {
        if (file == null || !file.isFile() || file.length() > 64) return "absent";
        try (InputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int n = in.read(bytes);
            return n > 0 ? new String(bytes, 0, n, StandardCharsets.US_ASCII) : "absent";
        } catch (Exception ignored) {
            return "absent";
        }
    }

    /** Reads and parses the overlay; any problem means "no overlay", never a crash on the home screen. */
    /**
     * The overlay, or before external storage is mounted, the copy kept from the last time it was read. Home can
     * start before the card is mounted (seen at every boot on a Xiaomi MiTV-MTEQ0), and without the copy it comes
     * up with the built-in dock order. A missing file on mounted storage still means no overlay.
     */
    private static JSONObject readOverlay(Context ctx, File file, boolean mounted) {
        File copy = new File(ctx.getFilesDir(), FILE_NAME);
        if (!mounted) return read(copy);
        JSONObject json = read(file);
        if (json == null) {
            copy.delete();
        } else {
            try (FileOutputStream out = new FileOutputStream(copy)) {
                out.write(json.toString().getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                Log.w(TAG, "could not keep a copy of " + file + ": " + e.getMessage());
            }
        }
        return json;
    }

    private static JSONObject read(File file) {
        if (file == null || !file.isFile()) return null;
        if (file.length() > 64 * 1024) {
            Log.w(TAG, "ignoring " + file + ": larger than 64 KB");
            return null;
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[(int) file.length()];
            int n = 0, r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            String text = new String(buf, 0, n, StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) text = text.substring(1);   // Windows editors add a BOM
            return new JSONObject(text);
        } catch (Exception e) {
            Log.w(TAG, "ignoring " + file + ": " + e.getMessage());
            return null;
        }
    }

    /** wallpaper_moods as JSON text (config.xml); empty or unreadable is no groups. */
    private static Map<String, Set<String>> moods(String text) {
        if (text.trim().isEmpty()) return Collections.emptyMap();
        try {
            return moods(new JSONObject(text));
        } catch (JSONException e) {
            return Collections.emptyMap();
        }
    }

    /** {"night": ["03-moon-lake.jpg", ...], ...}: each mood's picture names; other keys and names are left out. */
    private static Map<String, Set<String>> moods(JSONObject o) {
        Map<String, Set<String>> groups = new HashMap<>();
        for (String mood : WallpaperMood.ALL) {
            JSONArray names = o.optJSONArray(mood);
            if (names == null) continue;
            Set<String> group = new HashSet<>();
            for (int i = 0; i < names.length(); i++) {
                String name = names.optString(i, "").trim();
                if (ThemeFiles.collectionImage(name)) group.add(name);
            }
            if (!group.isEmpty()) groups.put(mood, Collections.unmodifiableSet(group));
        }
        return Collections.unmodifiableMap(groups);
    }

    private static String string(JSONObject o, String key, String fallback) {
        Object v = o.opt(key);
        return v instanceof String ? ((String) v).trim() : fallback;
    }

    /** A filter term list as either a string or a JSON array in a theme's config.json. */
    private static String joinTerms(Object v, String fallback) {
        if (v instanceof org.json.JSONArray) {
            org.json.JSONArray arr = (org.json.JSONArray) v;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                if (i > 0) sb.append(',');
                sb.append(arr.optString(i, "").trim());
            }
            return sb.toString();
        }
        return v instanceof String ? ((String) v).trim() : fallback;
    }

    /** The theme's festival: {@code festival}, or {@code seasonal_skin} when that is empty or missing. */
    static String festivalName(JSONObject o) {
        String name = string(o, "festival", "");
        return name.isEmpty() ? string(o, "seasonal_skin", "") : name;
    }

    private static boolean bool(JSONObject o, String key, boolean fallback) {
        Object v = o.opt(key);
        return v instanceof Boolean ? (Boolean) v : fallback;
    }

    private static int integer(JSONObject o, String key, int fallback, int min, int max) {
        Object v = o.opt(key);
        if (!(v instanceof Number)) return fallback;
        int i = ((Number) v).intValue();
        return i < min || i > max ? fallback : i;
    }

    private static int color(JSONObject o, String key, int fallback) {
        Object v = o.opt(key);
        if (!(v instanceof String)) return fallback;
        try {
            int c = Color.parseColor(((String) v).trim());
            return c | 0xFF000000;   // always opaque: the window behind is black anyway
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    /** Positive keycodes only (vendor remotes use codes in the thousands); a list with anything else in it is ignored as a whole. */
    private static int[] intArray(JSONObject o, String key, int[] fallback) {
        Object v = o.opt(key);
        if (!(v instanceof JSONArray)) return fallback;
        JSONArray a = (JSONArray) v;
        int[] out = new int[a.length()];
        for (int i = 0; i < a.length(); i++) {
            Object item = a.opt(i);
            if (!(item instanceof Number)) return fallback;
            out[i] = ((Number) item).intValue();
            if (out[i] < 1) return fallback;
        }
        return out;
    }

    /** "package=value" entries; an entry without both halves is skipped, and a later entry for a package wins. */
    static Map<String, String> packageMap(List<String> entries) {
        Map<String, String> out = new HashMap<>();
        for (String entry : entries) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            String pkg = entry.substring(0, eq).trim(), value = entry.substring(eq + 1).trim();
            if (!pkg.isEmpty() && !value.isEmpty()) out.put(pkg, value);
        }
        return out;
    }

    private static List<String> stringList(JSONObject o, String key, List<String> fallback) {
        Object v = o.opt(key);
        if (!(v instanceof JSONArray)) return fallback;
        JSONArray a = (JSONArray) v;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            Object item = a.opt(i);
            if (item instanceof String && !((String) item).trim().isEmpty()) out.add(((String) item).trim());
        }
        return out;
    }
}
