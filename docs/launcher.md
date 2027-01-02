# The launcher

[Back to the README](../README.md#the-launcher)

A native home screen for Android TV: plain Java, built for TVs with 1 GB of RAM. This page has the details the
README leaves out: settings, languages, remote keys and building it yourself. Every key a theme can
set is in [`themes/README.md`](../themes/README.md#keys), and the opt-in switches with their
screenshots are in [`docs/switches.md`](switches.md).

## Which TVs

The **TV** needs Android 8.0 (API 26) or newer: `minSdk` is a compile-time floor in
[`launcher/app/build.gradle`](../launcher/app/build.gradle), and the install script asks the TV for
`ro.build.version.sdk` before it builds, so an older set is told both numbers instead of failing at
`pm install` (see [Troubleshooting](TROUBLESHOOTING.md) for what is left on such a set).

## Build it yourself

It needs JDK 17 and Android SDK platform 34. On macOS: `brew install openjdk@17 android-commandlinetools`
and `sdkmanager "platforms;android-34" "build-tools;34.0.0"`. On Linux the install script finds
`~/Android/Sdk` and the `java` on your PATH.

## Configure

[`config.xml`](../launcher/app/src/main/res/values/config.xml) sets:

- the dock order, hidden apps and the Live TV package;
- columns (3 wide 16:9 app cards by default; **Auto** picks 3..6 from the app count, and a manual
  choice in Settings wins) and rows under the dock;
  a card is the app's artwork: a TV banner fills it, or a large icon (half the card height) sits
  centred on a tinted card with `fitCenter`, so low-resolution TV icons stay sharp and in proportion.
  Banners carry no caption or scrim; the name is the line under the card, shown on focus (or always
  with `always_show_names`). Only icon tiles print their name inside.
- in the top bar the clock sits at the left edge and the pills at the right, both vertically centred
  in the bar; the network line shows the broadband ISP name by default and only prints the LAN/WAN
  IP lines when **Show IP** is on in the settings; the drawer's panel uses the same opacity as the bar;
- an optional VPN app for the network pill;
- `reduced_motion`, for TVs whose GPU cannot keep up.

Themes set the same keys plus a background colour and a wallpaper.

## Launcher settings and the default home

Click **Settings** for the TV's own settings. Hold OK on it for its menu:

- **Launcher settings**. With `launcher_settings_button` a click opens those instead, and the menu
  leaves the row out.
- **Native settings**, where the TV ships a settings app of its own beside Android's - Xiaomi China,
  TCL/FFALCON and Fire OS are in `settings_fallback_components` - because that app holds pages
  Android's has no row for, such as Xiaomi's Account & Security with the ADB switch.
- **Module cards**, with `module_cards`.
- **Edit dock**, with `dock_row`. A place can also be filled straight from the app library: hold OK on
  a card there and choose **Add to dock**. That matters on firmware where only a handful of apps declare
  a TV entry, since Home lists only those and the settings page or the media player would otherwise have
  no tile to pick.
- **Reorder apps**: OK picks an app up, the arrows move it, Back places it, and Back again finishes.
  With `tile_menu` (on by default since 3.3), holding OK on a tile offers **Move**, which picks that app up straight away.
- **Restart…** while `HomeKeyService` runs, which opens the system power menu (a launcher may not
  restart the TV itself).

The launcher's own settings use a two-pane layout (a vertical category rail on the left, one category's
rows on the right), modelled on HaloTV's settings: **Appearance**, **Apps & Dock**, **Film & Live**,
**Time & Weather**, **Remote & Inputs**, **Phone connection**, and **About & Support**. Press Right on a
category to enter its rows; press Left from the leftmost column to go back to the rail. The rows across
those categories are:

- **Show internal &amp; external IP** prints the LAN and WAN IP lines in the top bar. Off by default, when
  the bar shows the broadband ISP name (read from the public-IP echo service) and the connection type
  instead (Remote & Inputs).
- **Signal source** opens the TV's HDMI/tuner input picker, the same page the remote's input key shows
  (Remote & Inputs).
- **Control centre** opens the two-column glass control panel (also reachable from the top-bar icon and,
  when `settings_key_panel` is on, the remote's Settings key): desktop settings, phone pairing, playback
  history, signal source, **Check for updates** and **Background tasks** on the left; TV settings,
  picture, network, apps and Home guard status on the right. Updates only report the latest version,
  download link and SHA-256; nothing is downloaded or installed automatically (Remote & Inputs).
  **Background tasks** is also listed under Phone connection: manual runs of weather refresh, wallpaper
  fetch, aggregated source generation and update check, with the last 24 local results.
- **Film sources** opens the source list in the same drawer: pick a source for the film app, or scan the
  QR code with a phone on the same Wi-Fi to switch it or add a custom URL. A `.py` uploaded from the
  phone is a config source in its own right: it goes **above every built-in source** (newest upload
  first) and Home switches to it automatically. The small LAN server stays up for the whole Home
  process, so that address still works after the drawer is closed (Film & Live). **History** opens the
  playback history page in the same way as the top-bar clock button.
- **System settings** opens the TV's own settings app (the same page the menu's **TV system settings**
  row opens; About & Support).
- **Filter fetched wallpapers** toggles the `WallpaperFilter` gate on online wallpaper/video fetching,
  with **New wallpapers per fetch** set to 3, 6 or 10 (Appearance). **Avoid app card area** screens out
  bright or busy compositions behind the app grid and bottom dock and adds a soft bottom scrim;
  **Prefer high-quality wallpapers** ranks 4K/2K/HEVC video clips and 4K/2K stills ahead of
  low-resolution ones (Appearance, 4.8). Built-in video wallpaper now begins with Apple's verified
  4K SDR HEVC Aerial clips and falls back to the 2K AVC list.
- **Magic roaming tiles** turns on the magic wallpaper layer (roaming tiles, soft full-screen colour
  wash, focus/weather/music tinting, automatic downgrade under reduced motion or low RAM), with
  **Roaming intensity** set to **Light**, **Standard** or **Vivid**; **Family album rotation** adds
  favourited and phone-uploaded photos to the static wallpaper rotation (Appearance).
- **Show app names** toggles `dock_show_names`; **Open app library** closes the drawer and opens the app
  library for sorting, renaming, hiding and adding apps to the dock (Apps & Dock).
- **Clock format** picks 12, 24 or **System**; **Weather city** takes a 9-digit itboy city code;
  **Weather theme colours**, **Weather particle effects** and **Match wallpapers to weather** toggle the
  weather-linked palette, particle layer and weather keyword preference (Time & Weather).
- **Flip clock screensaver** switches the idle dream clock to animated flip digits with a now-playing
  line and magic backdrop; **Music spectrum on clock** shows the playback spectrum strip (Time & Weather).
- **Weather card** shows live temperature, condition, city/prefecture, humidity, air quality, wind and
  update time next to a 3-day forecast on a frosted panel whose rim picks up the weather palette. A
  single API call feeds both the card and the weather theme; the report is cached on disk so cold starts
  render at once and a failed refresh keeps the previous reading instead of blanking the card.
- **Magic selection outline** draws a soft glowing rim around the focused tile from the magic layer;
  **Clock texture** switches the top-bar clock between **Glass** (light rim) and **Frosted** (denser matte)
  (Appearance).
- **Wrap row focus** wraps Left/Right at the ends of a single row instead of stopping; **Remote key
  sounds** adds a short navigation click and a summary of mapped remote keys is shown underneath
  (Remote & Inputs).
- **Low-spec downgrade** picks **Auto** (low-RAM detection), **Simplified** (disables the magic layer
  and weather particles) or **Full**; **USB drive reminder** shows a light toast when removable storage
  is mounted without installing anything automatically; **Diagnostics report** shows local device and
  launcher status safe to copy (no passwords, Wi-Fi names or public IPs); **Restore hidden apps**
  clears phone-managed hidden apps and the custom order (About & Support).
- **Music island (MediaSession)** shows a glass now-playing pill beside the clock from Android's active
  media sessions through one universal interface (`MusicSessionHub`): any player exposing `MediaMetadata`
  and `PlaybackState` works, with **Yunqi** (`com.lyhifi.yunqi*`) given top priority because its native
  `MediaSessionBridge` publishes title, artist, album, cover art and transport actions. Short-press opens
  the player; long-press expands Previous / Play-Pause / Next, and the flip-clock screensaver reads the
  same snapshot. It requires the launcher's notification listener (`GuardRevival`) to be allowed; the
  setting shows the exact `cmd notification allow_listener` command when it is not (Time & Weather).
- **Appearance mode** cycles Dark, Light, Auto (light 07:00–19:00 by the TV's local clock) and Follow
  system, changing the settings drawer and control centre's glass contrast without touching the wallpaper
  or system theme (Appearance).
- **Edit control centre** opens a checklist to hide or restore any quick entry and move entries up or
  down; **High-contrast focus** switches the control centre's focused row to a bright white rim with
  dark text for dim TV panels (Remote & Inputs).
- **Remote app shortcuts** binds numeric 1–4 and the four colour keys to any installed app on the TV;
  the binding is stored separately from themes and only fires on the Home screen with no overlay open
  (Remote & Inputs).
- **Open phone management page** shows the QR code and LAN URL for the phone's source/upload page
  (Phone connection). The same LAN server accepts local video uploads (mp4/webm/mkv/m4v up to 80 MB)
  into the dynamic wallpaper favourites, and `GET/POST /api/videos`, `POST /api/videos/delete` let the
  phone companion list and remove uploaded clips with a confirmed on-TV result.
- **Reset on-TV settings** clears only the on-TV choices, leaving themes and film sources untouched
  (About & Support).

The rest of the picture, wallpaper and clock choices live in the settings drawer and the theme instead:

- **Background opacity** 100%, 70%, 50% or 30%, which also sets the top bar, the weather card and this
  drawer's own panel (`dock_opacity`; 30 when a theme names nothing).
- **Static / Dynamic wallpaper** picks a rotating picture collection or a muted, looping video clip.
  Both follow the same **rotation interval**: **Immediate** (hold the current one), **1 hour**, or
  **24 hours**; a theme can set `wallpaper_rotation_minutes` instead. Rotation is scheduled against an
  absolute wall-clock deadline shared with the clock screensaver, so a delayed tick, Home being covered
  or the TV sleeping does not accumulate drift.
- **Bing daily wallpapers (live)** on or off, and **Refresh wallpaper**, which changes the picture now and fetches
  a fresh batch from the public Bing wallpaper archive (`ygnstudio/bing_wallpaper_archive`, sourced from Bing's
  HPImageArchive). Apple stills, Bing and remote manifests all apply the same URL-level filter before
  downloading (direct http(s) media links, host allow/deny lists, keywords, weather category), cap new
  additions per pass with **New wallpapers per fetch**, and throttle acquisition to the rotation cadence.
  Shuffled stills avoid recently shown pictures; video clips advance in order, skip a failed URL before
  falling back to stills, and a remote video manifest is cached on disk for cold starts.
- **★ (top bar)** saves or unsaves the picture currently on screen with one tap. The star turns
  champagne gold while that picture is saved, and follows the rotation as the picture changes.
  Long-press it to open **Wallpaper favourites** without going into settings. Video wallpaper has no
  still to save, but the long-press list can still switch Home back to a saved picture.
- **Favourite this wallpaper** copies the picture currently on screen into a private favourites folder, so
  a later wallpaper refresh cannot delete it. The row reads **Remove this wallpaper from favourites**
  while that picture is saved. Video wallpaper has no still to save.
- **Wallpaper favourites** opens the saved pictures: pick one to hold it on screen, long-press one to
  remove it, or turn on **Favourites only** to rotate through the saved pictures alone. Either choice
  outranks the theme, the Apple stills and Bing, and **Follow theme** clears both.
- **Films** (top-bar pill) opens the content page, a full-screen wall of real posters from Douban's public
  subject collections (`movie_showing`, `tv_hot`, `tv_animation`, …), cached per collection. Cards show the
  Douban title, subtitle/rating and cover. Tapping a card passes the **title**, not the category, to
  `com.fongmi.android.tv` through `ACTION_SEARCH`; when the film app has no search entry it just launches,
  and when it is not installed Home says so. Home stores no streams and plays nothing — playback happens
  inside the film app. Douban's collection API gives no synopsis or watch progress, so neither is shown.
  Down from the last app row still launches the film app directly: the content page is a separate entry.
- **Animations** on or off, and **Advanced effects** (tile lift, icon zoom and smooth ambient-colour
  transitions; they may use more memory) once animations are on.
- **Open on start**, only with `open_on_start_choice`: Off, or an app that opens instead of Home the first
  time Home comes up after the TV starts. Once per boot, so Home and Back still reach the launcher.
- **Follow theme (reset on-TV choices)**, which clears every choice above. Pushing or resetting a theme
  clears them too.
- **Choose default home** opens Android's home picker, and **TV system settings** the TV's own settings
  page.

**Change the default home:** Launcher settings and the optional Default-home tile
(`show_home_settings_shortcut`) open Android's home picker. Choose the original launcher to stop using
CleanYourTV as Home, or CleanYourTV to return. The original launcher must be enabled; if the install
script disabled it, run the [restore script](../README.md#restoring-your-tv) first. Some TVs provide no
home picker.

## Languages

English, German, Danish, Spanish, Latin American Spanish, Catalan, French, Russian, Serbian (Latin), Polish, Czech, Italian, Portuguese,
Turkish, Arabic, Hebrew, Simplified Chinese, Traditional Chinese (Taiwan), Thai, Finnish, Vietnamese,
Bangla, Indonesian, Norwegian Bokmål, Swedish, Dutch, Uzbek (Latin), Ukrainian, Korean and Asturian. The launcher follows the TV's language. Android 13+ can set it for the launcher
alone: `tools/tv.py 'cmd locale set-app-locales com.gathin.tvhome --locales ca'`.

Hebrew mirrors the layout:

- menu buttons on the left, date and clock on the right with the greeting above;
- dock and app rows starting on the right, with matching remote navigation;
- the input selector's icons and labels on the right;
- dates with the month prefix ב (for example, 19 באוקטובר).

The Clock screensaver right-aligns its date and time. Russian covers every screen, including race
weekends, festival greetings and the Shamsi date. Other languages keep their original layouts.

## Module cards

Any TV app can declare its own tile (label, caption, glow). The launcher asks you once per app, keeps it
hidden by default, and remembers the answer for that app's signing key and card name. Hold OK on Settings
and choose Module cards to change your mind. How to make one: [`docs/modules.md`](modules.md); the
contract: [`docs/specs/card.md`](specs/card.md). Ready-made ones are in [`addons/`](../addons/), and
[cleanyour.tv/addons](https://cleanyour.tv/addons) shows the themes, switches and add-ons together.

## Clock screensaver

Pick "Clock" in the TV's screensaver settings, or over ADB:

```bash
tools/tv.py 'settings put secure screensaver_components com.gathin.tvhome/.ClockDream; settings put secure screensaver_enabled 1'
```

## Remote keys

- An optional accessibility service keeps the remote's **Input** button working on Google TV
  (`INPUT_KEY_SERVICE=1` at install).
- It can bring back other buttons only the stock launcher answered, such as the **YouTube** button
  (`app_keys` and `input_key_keycodes`, in config.xml or a theme; `HOME_KEY_SERVICE=1` reads `app_keys` too).
- A `hold:` prefix on an `app_keys` entry gives that button a second app: a normal press opens the
  unprefixed app, holding for half a second opens the hold one (by keycode or `hold:scan:...`). An entry can
  name an activity (`package/.Activity`), such as an add-on's quick bar, instead of the app's launcher entry.
- In place of an app, an `app_keys` entry can name an action: `back`, `home`, `recents`, `mute`, `sleep`,
  `screensaver`, `settings` or `wifi`, so a spare colour button can mute the TV or, held, put it in standby.
- `HOME_KEY_SERVICE=1` also fixes sticks whose Home key sends ALL_APPS, and opens Settings from the remote's
  **gear** button, even one Android does not map (scancodes or keycodes in config.xml).
- With `settings_key_panel` the gear opens a [small quick settings panel](quick-settings-panel.jpg)
  over Home or any app: TV settings, Display, Network, Apps and Launcher settings.

The full `app_keys` format is in the [`themes/README.md` keys table](../themes/README.md#keys).

## Navigation and artwork

Up and Down move one row. The top buttons never fall through to tiles, and Down from them returns to the
dock tile you came from. The last focused app is remembered, and installing or removing an app refreshes
the tiles while Home is open. App banners load at xhdpi or better, so low-density TV UIs do not downsample
them before the focus zoom.

## Phone pairing and background tasks

The QR code in **Control centre → Phone pairing** (or **Settings → Phone connection**) opens the
TV's LAN `ConfigServer` at `http://<tv-ip>:8899/`. Besides source switching and wallpaper upload, the
page now offers:

- **App order and hiding**: up/down reorder buttons and a Hide checkbox per launcher app. Saving posts
  to `/api/apps`, writes `files/phone_apps.json` and `order.txt`, and rebuilds the dock immediately
  without restarting the launcher or changing the active theme. `GET /api/apps` returns the app list,
  current order and phone-managed hidden packages.
- **Background tasks**: manual runs of weather refresh, wallpaper fetch, aggregated source generation
  and update check via `POST /api/tasks`; `GET /api/tasks` returns the last 24 results from
  `files/tasks.json`. The same panel is available on the TV from **Control centre → Background tasks**
  or **Settings → Phone connection → Background tasks**. Tasks never download/install APKs or disable
  apps.

- **Restore hidden apps**: `POST /api/apps/restore` (also a button on the LAN page, the phone companion
  and **Settings → About & Support**) clears `phone_apps.json`, removes `order.txt` and rebuilds the
  dock, recovering from an accidental hide or reorder.

The phone companion's **TV maintenance → Scan-to-bind management** (`PhoneBindActivity`) uses the same
JSON endpoints, so the same Wi-Fi QR code binds the phone app without ADB or a pairing code.

**Diagnostics report** in **Settings → About & Support** (`DiagnosticsActivity`) collects version,
device, display, memory, default home, guard state, source names, weather cache, local wallpaper counts,
recent task results and service status. It excludes passwords, Wi-Fi names and LAN/public IPs, and can
be copied from the TV with one click.
