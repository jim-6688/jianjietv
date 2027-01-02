package com.gathin.tvhome;

import android.animation.ArgbEvaluator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * "Magic wallpaper" ambient layer drawn between Home's wallpaper and its UI: slow roaming tiles that
 * take their colour from the focused tile and the live weather, plus three very soft, screen-wide
 * colour clouds that give a still wallpaper a blurred, out-of-focus depth. Music playback (when the
 * system exposes an active MediaSession) gives the tiles a gentle beat; storms, rain, snow and fog
 * dial the tiles back so WeatherEffectsView stays readable.
 *
 * Never focusable, never clickable, capped to 20 tiles at 20 fps and stopped off-screen. Reduced
 * motion or a low-memory TV disables it entirely.
 */
final class MagicWallpaperView extends View {

    private static final long FRAME_MS = 50L;
    private static final int MAX_TILES = 20;
    private static final ArgbEvaluator MIX = new ArgbEvaluator();

    private static final class Tile {
        float x, y, size, speedX, speedY, phase;
        int toneShift;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Tile> tiles = new ArrayList<>();
    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            invalidate();
            handler.postDelayed(this, FRAME_MS);
        }
    };

    private boolean enabled = true;
    private boolean running;
    private int intensity = 1;      // 0 = light, 1 = standard, 2 = vivid
    private float weatherAvoid = 1f;
    private int focusTone = 0xFF7FB6FF;
    private int weatherTone = 0xFF7FB6FF;
    private int currentTone = 0xFF7FB6FF;
    private float focusX = -1f, focusY = -1f;
    /** Focused tile's rect in this view's coordinates, for the optional selection outline. */
    private final RectF selection = new RectF();
    private boolean selectionStyle;
    private float energy = 0.25f;
    private long lastFrameMs;
    private MediaSessionManager sessions;

    MagicWallpaperView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFocusable(false);
        setClickable(false);
        setWillNotDraw(false);
    }

    /** App-level switch + intensity + reduced-motion/low-memory downgrade. */
    void configure(boolean on, int level) {
        boolean allow = on && level >= 0 && level <= 2;
        if (!allow) {
            enabled = false;
            stop();
            setVisibility(GONE);
            return;
        }
        enabled = true;
        intensity = level;
        setVisibility(VISIBLE);
        if (running) handler.post(frame);
    }

    void setWeatherCondition(String condition) {
        int kind = WeatherPalette.kindOf(condition);
        // Rain, snow, fog and lightning already have WeatherEffectsView on top: step back.
        weatherAvoid = (kind == WeatherPalette.RAIN || kind == WeatherPalette.SNOW
                || kind == WeatherPalette.FOG || kind == WeatherPalette.THUNDER) ? 0.35f : 1f;
        weatherTone = 0xFF000000 | WeatherPalette.of(getContext(), condition, null).glowRgb;
        if (running) invalidate();
    }

    void setWeatherTone(int argb) {
        weatherTone = argb;
        if (running) invalidate();
    }

    void setFocusTone(int argb) {
        focusTone = argb;
    }

    void setFocusAnchor(float x, float y) {
        focusX = x;
        focusY = y;
    }

    /** HaloTV-style selection outline: a soft glowing rim just outside the focused tile. */
    void setSelectionStyle(boolean on) {
        selectionStyle = on;
        if (running) invalidate();
    }

    void setSelectionRect(Rect rect) {
        if (rect == null) selection.setEmpty();
        else selection.set(rect.left, rect.top, rect.right, rect.bottom);
        if (running) invalidate();
    }

    void start() {
        if (!enabled || running) return;
        running = true;
        lastFrameMs = 0L;
        ensureTiles();
        handler.post(frame);
    }

    void stop() {
        running = false;
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        tiles.clear();
        ensureTiles();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (!running || w <= 0 || h <= 0) return;
        long now = System.currentTimeMillis();
        float dt = lastFrameMs == 0 ? FRAME_MS : Math.min(200L, now - lastFrameMs);
        lastFrameMs = now;
        ensureTiles();

        energy = sampleEnergy(now);
        int desired = blend(focusTone, weatherTone, 0.35f);
        currentTone = (int) MIX.evaluate(0.08f, currentTone, desired);

        drawClouds(canvas, w, h, now);
        drawTiles(canvas, w, h, dt, now);
        drawSelection(canvas);
    }

    /** Three concentric translucent rims round the focused tile, so the outline peeks past its rounded corners. */
    private void drawSelection(Canvas canvas) {
        if (!selectionStyle || selection.isEmpty()) return;
        float d = getContext().getResources().getDisplayMetrics().density;
        int tone = currentTone & 0x00FFFFFF;
        paint.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 3; i++) {
            float inset = (i - 1) * 3f * d;
            float radius = 14f * d + Math.max(0f, inset);
            paint.setStrokeWidth((i == 1 ? 2f : 3f) * d);
            paint.setColor(withAlpha(tone, i == 1 ? 0x88 : 0x2E));
            canvas.drawRoundRect(new RectF(selection.left + inset, selection.top + inset,
                    selection.right - inset, selection.bottom - inset), radius, radius, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Three oversized radial washes: a cheap, blur-like full-screen veil behind the tiles. */
    private void drawClouds(Canvas canvas, int w, int h, long now) {
        float baseAlpha = (intensity == 0 ? 0.035f : intensity == 1 ? 0.055f : 0.08f) * weatherAvoid;
        for (int i = 0; i < 3; i++) {
            float phase = now / (18_000L + i * 7_000L) + i * 2.1f;
            float cx = w * (0.5f + 0.32f * (float) Math.cos(phase));
            float cy = h * (0.5f + 0.28f * (float) Math.sin(phase * 0.83f));
            float radius = Math.max(w, h) * (0.38f + 0.06f * i);
            int color = withAlpha(tint(currentTone, 0.12f * i), (int) (baseAlpha * 255));
            paint.setShader(new RadialGradient(cx, cy, radius, color, Color.TRANSPARENT,
                    Shader.TileMode.CLAMP));
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRect(0, 0, w, h, paint);
        }
        paint.setShader(null);
    }

    private void drawTiles(Canvas canvas, int w, int h, float dt, long now) {
        int count = tileCount();
        float scale = Math.min(w, h) / 1080f;
        float beat = 1f + energy * (intensity == 2 ? 0.14f : 0.07f);
        float speed = (0.7f + energy * 0.8f) * weatherAvoid * (intensity == 0 ? 0.7f : 1f);
        float baseAlpha = (intensity == 0 ? 0.10f : intensity == 1 ? 0.14f : 0.20f) * weatherAvoid;
        for (int i = 0; i < count && i < tiles.size(); i++) {
            Tile t = tiles.get(i);
            t.x += t.speedX * dt * speed;
            t.y += t.speedY * dt * speed;
            float half = t.size * scale * 0.5f;
            if (t.x < -half * 2) t.x = w + half;
            if (t.x > w + half * 2) t.x = -half;
            if (t.y < -half * 2) t.y = h + half;
            if (t.y > h + half * 2) t.y = -half;

            float focusBoost = 1f;
            if (focusX >= 0 && focusY >= 0) {
                float dx = t.x - focusX, dy = t.y - focusY;
                float dist = (float) Math.sqrt(dx * dx + dy * dy) / Math.max(1, Math.min(w, h));
                focusBoost = 0.75f + Math.max(0f, 0.65f - dist) * 0.7f;
            }
            float pulse = 0.85f + 0.15f * (float) Math.sin(now / (900L + i * 37L) + t.phase);
            float size = t.size * scale * beat * (0.95f + 0.08f * pulse);
            float alpha = Math.min(0.45f, baseAlpha * focusBoost * pulse);
            int color = withAlpha(tint(currentTone, t.toneShift * 0.08f), (int) (alpha * 255));
            RectF rect = new RectF(t.x - size / 2, t.y - size / 2, t.x + size / 2, t.y + size / 2);
            // Soft halo first, then the tile core: a two-pass blur substitute without RenderEffect.
            float halo = size * 0.18f;
            paint.setColor(withAlpha(color & 0x00FFFFFF, (int) (alpha * 70)));
            canvas.drawRoundRect(new RectF(rect.left - halo, rect.top - halo,
                    rect.right + halo, rect.bottom + halo), size * 0.28f, size * 0.28f, paint);
            paint.setColor(color);
            canvas.drawRoundRect(rect, size * 0.18f, size * 0.18f, paint);
        }
    }

    private int tileCount() {
        int base = intensity == 0 ? 8 : intensity == 1 ? 14 : MAX_TILES;
        return Math.max(3, Math.round(base * weatherAvoid));
    }

    private void ensureTiles() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || !tiles.isEmpty()) return;
        java.util.Random random = new java.util.Random(0x4D414749L);
        for (int i = 0; i < MAX_TILES; i++) {
            Tile t = new Tile();
            t.x = random.nextFloat() * w;
            t.y = random.nextFloat() * h;
            t.size = 36 + random.nextFloat() * 92;
            float angle = random.nextFloat() * (float) (2 * Math.PI);
            float speed = 0.012f + random.nextFloat() * 0.022f;
            t.speedX = (float) Math.cos(angle) * speed;
            t.speedY = (float) Math.sin(angle) * speed;
            t.phase = random.nextFloat() * 6.28f;
            t.toneShift = i % 5 - 2;
            tiles.add(t);
        }
    }

    /** Active MediaSession playback supplies a beat; without permission or music, a slow breath. */
    private float sampleEnergy(long now) {
        boolean playing = false;
        try {
            if (sessions == null) sessions = (MediaSessionManager) getContext()
                    .getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (sessions != null) {
                List<MediaController> active = sessions.getActiveSessions(null);
                if (active != null) {
                    for (MediaController c : active) {
                        PlaybackState state = c.getPlaybackState();
                        if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                            playing = true;
                            break;
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // MEDIA_CONTENT_CONTROL is system-signed; fall back to the idle breath.
        }
        float breath = 0.22f + 0.18f * (float) Math.sin((now % 3200L) / 3200f * 2f * (float) Math.PI);
        float beat = playing ? 0.35f * (0.5f + 0.5f * (float) Math.sin((now % 760L) / 760f * 2f * (float) Math.PI)) : 0f;
        return breath + beat;
    }

    private static int blend(int a, int b, float ratio) {
        return (int) MIX.evaluate(Math.max(0f, Math.min(1f, ratio)), a, b);
    }

    private static int tint(int color, float towardWhite) {
        return blend(color, Color.WHITE, towardWhite);
    }

    private static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (argb & 0x00FFFFFF);
    }
}
