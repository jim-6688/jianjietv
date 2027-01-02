package com.gathin.tvhome;

import android.content.Context;

import org.json.JSONObject;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Weather-linked theme tokens: one compact palette per condition and day/night, shared by the sky
 * backdrop, the focus glow, the light particle layer and the wallpaper category filter.
 *
 * <p>Only a theme's {@code weather_palette} can override a token; without it the built-in palette
 * applies when {@code weather_theme_link} is on. When the link is off nothing here is consulted and
 * every existing theme renders exactly as before.</p>
 */
final class WeatherPalette {
    static final int CLEAR = 0, CLOUDY = 1, OVERCAST = 2, RAIN = 3, THUNDER = 4, SNOW = 5, FOG = 6;
    static final String[] NAMES = {"clear", "cloudy", "overcast", "rain", "thunder", "snow", "fog"};

    static final class Palette {
        final int kind;
        final boolean night;
        /** Opacity of the weather photograph over the wallpaper, 0..100. */
        final int skyIntensity;
        /** Accent colour as 0xRRGGBB, mixed sparingly into the ambient and focus glow. */
        final int glowRgb;
        /** Strength of the light weather-effect layer, 0..100. */
        final int effects;
        /** Category keyword for weather-matched wallpaper fetching, pipe-separated alternatives. */
        final String keyword;

        Palette(int kind, boolean night, int skyIntensity, int glowRgb, int effects, String keyword) {
            this.kind = kind;
            this.night = night;
            this.skyIntensity = skyIntensity;
            this.glowRgb = glowRgb;
            this.effects = effects;
            this.keyword = keyword;
        }

        boolean matches(String text) {
            if (keyword == null || keyword.isEmpty() || text == null) return false;
            String lower = text.toLowerCase(java.util.Locale.ROOT);
            for (String part : keyword.split("\\|")) {
                if (!part.isEmpty() && lower.contains(part.trim().toLowerCase(java.util.Locale.ROOT))) return true;
            }
            return false;
        }
    }

    // {sky_intensity, glow_rgb, effects, wallpaper keyword} for day and night.
    private static final int[][] DAY = {
            {32, 0xFFD166, 30}, {40, 0xBFD0E4, 12}, {44, 0xA9B6C6, 10},
            {52, 0x6FA8DC, 70}, {56, 0xC3A9FF, 85}, {48, 0xD6EEFF, 65}, {42, 0xC9D2DC, 28}
    };
    private static final int[][] NIGHT = {
            {44, 0x8AB4F8, 28}, {46, 0x9FB2CC, 10}, {50, 0x90A0B4, 10},
            {58, 0x5C8FC7, 72}, {62, 0xA88BE8, 85}, {54, 0xB8D8F0, 65}, {48, 0xA8B4C2, 28}
    };
    private static final String[] KEYWORDS = {
            "clear|sun|sunny|晴", "cloud|多云", "overcast|cloud|阴", "rain|雨",
            "storm|thunder|雷|雨", "snow|winter|雪", "fog|mist|雾"
    };

    private static final String CONDITION_FILE = "weather_condition.txt";

    private WeatherPalette() { }

    /** Last condition seen by HomeWeather, cached so wallpaper fetching needs no second network call. */
    static String savedCondition(Context context) {
        java.io.File f = new java.io.File(context.getExternalFilesDir(null), CONDITION_FILE);
        try (java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.FileReader(f))) {
            return r.readLine();
        } catch (Exception e) {
            return null;
        }
    }

    static void saveCondition(Context context, String condition) {
        if (condition == null) return;
        java.io.File f = new java.io.File(context.getExternalFilesDir(null), CONDITION_FILE);
        try {
            java.io.File dir = f.getParentFile();
            if (dir != null) dir.mkdirs();
            try (java.io.FileWriter w = new java.io.FileWriter(f)) {
                w.write(condition);
            }
        } catch (Exception ignored) { }
    }

    /** Same classification as SkyView, kept here so palette, sky photo and effects never disagree. */
    static int kindOf(String condition) {
        if (condition == null || condition.isEmpty()) return CLEAR;
        if (condition.contains("雷")) return THUNDER;
        if (condition.contains("雪") || condition.contains("冰")) return SNOW;
        if (condition.contains("雨")) return RAIN;
        if (condition.contains("雾") || condition.contains("霾") || condition.contains("沙") || condition.contains("尘")) return FOG;
        if (condition.contains("阴")) return OVERCAST;
        if (condition.contains("多云") || condition.contains("少云")) return CLOUDY;
        return CLEAR;
    }

    /** Day or night from the configured place's sunrise and sunset, as SkyView does. */
    static boolean isNight(Context context) {
        String lat = context.getString(R.string.latitude);
        String lon = context.getString(R.string.longitude);
        int rise = Sky.REF_SUNRISE, set = Sky.REF_SUNSET;
        try {
            if (!lat.isEmpty() && !lon.isEmpty()) {
                int[] sun = Sun.riseAndSet(LocalDate.now(), Double.parseDouble(lat),
                        Double.parseDouble(lon), ZoneId.systemDefault());
                if (sun != null) {
                    rise = sun[0];
                    set = sun[1];
                }
            }
        } catch (NumberFormatException ignored) {
            // keep the temperate reference day
        }
        java.util.Calendar now = java.util.Calendar.getInstance();
        int minute = Sky.minuteOfDay(now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE));
        return minute < rise || minute >= set;
    }

    /**
     * Resolves the palette for today's condition, optionally overridden by a theme's
     * {@code weather_palette}. Keys are {@code "<kind>.day"/"<kind>.night"} or a bare {@code "<kind>"},
     * each accepting {@code sky_intensity}, {@code glow_rgb} and {@code effects}.
     */
    static Palette of(Context context, String condition, JSONObject override) {
        int kind = kindOf(condition);
        boolean night = isNight(context);
        int[] base = night ? NIGHT[kind] : DAY[kind];
        int sky = base[0], glow = base[1], effects = base[2];
        String keyword = KEYWORDS[kind];
        if (override != null) {
            String name = NAMES[kind];
            JSONObject token = override.optJSONObject(name + "." + (night ? "night" : "day"));
            if (token == null) token = override.optJSONObject(name);
            if (token != null) {
                sky = clamp(intValue(token, "sky_intensity", sky), 0, 100);
                glow = colorValue(token, "glow_rgb", glow);
                effects = clamp(intValue(token, "effects", effects), 0, 100);
                String kw = token.optString("keyword", "").trim();
                if (!kw.isEmpty()) keyword = kw;
            }
        }
        return new Palette(kind, night, sky, glow, effects, keyword);
    }

    /** Blend two 0xRRGGBB colours; ratioB is how much of {@code b} shows through. */
    static int blend(int a, int b, float ratioB) {
        float t = Math.max(0f, Math.min(1f, ratioB));
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = Math.round(ar + (br - ar) * t);
        int g = Math.round(ag + (bg - ag) * t);
        int bl = Math.round(ab + (bb - ab) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private static int intValue(JSONObject o, String key, int fallback) {
        Object v = o.opt(key);
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            return v == null ? fallback : Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int colorValue(JSONObject o, String key, int fallback) {
        String s = o.optString(key, "").trim().replace("#", "");
        if (s.matches("[0-9a-fA-F]{6}")) {
            try {
                return Integer.parseInt(s, 16);
            } catch (NumberFormatException ignored) { }
        }
        return fallback;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
