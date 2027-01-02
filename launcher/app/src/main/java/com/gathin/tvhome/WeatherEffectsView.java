package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * A restrained particle layer over the weather photograph: rain streaks, slow snow, sun motes,
 * twinkling stars, a thin fog veil and an occasional distant lightning wash.
 *
 * <p>Never takes focus or clicks, caps at 24 particles, ticks at ~18 Hz only while Home is in the
 * foreground, and disappears entirely under {@code reduced_motion} or low-performance devices.</p>
 */
public class WeatherEffectsView extends View {
    private static final int MAX_PARTICLES = 24;
    private static final long TICK_MS = 55;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final float[] x = new float[MAX_PARTICLES];
    private final float[] y = new float[MAX_PARTICLES];
    private final float[] speed = new float[MAX_PARTICLES];
    private final float[] size = new float[MAX_PARTICLES];
    private final float[] phase = new float[MAX_PARTICLES];

    private int kind = -1;
    private boolean night;
    private int strength;
    private int count;
    private boolean paused = true;
    private boolean running;
    private long lastTick;

    public WeatherEffectsView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        java.util.Random r = new java.util.Random();
        for (int i = 0; i < MAX_PARTICLES; i++) {
            x[i] = r.nextFloat();
            y[i] = r.nextFloat();
            speed[i] = 0.5f + r.nextFloat();
            size[i] = 0.6f + r.nextFloat() * 0.8f;
            phase[i] = r.nextFloat() * 6.28f;
        }
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    /** Applies a resolved palette; reduced motion and disabled animations turn the layer off. */
    void setPalette(@Nullable WeatherPalette.Palette palette, boolean reducedMotion, boolean animations) {
        int nextKind = palette == null ? -1 : palette.kind;
        int nextStrength = palette == null ? 0 : palette.effects;
        if (reducedMotion || !animations || nextStrength <= 0 || nextKind == WeatherPalette.CLOUDY
                || nextKind == WeatherPalette.OVERCAST) {
            stop();
            kind = -1;
            strength = 0;
            count = 0;
            setVisibility(GONE);
            return;
        }
        kind = nextKind;
        night = palette.night;
        strength = nextStrength;
        int base;
        switch (kind) {
            case WeatherPalette.RAIN:
            case WeatherPalette.THUNDER: base = 18; break;
            case WeatherPalette.SNOW: base = 20; break;
            case WeatherPalette.FOG: base = 5; break;
            case WeatherPalette.CLEAR: base = palette.night ? 12 : 8; break;
            default: base = 0;
        }
        count = Math.min(MAX_PARTICLES, Math.max(3, Math.round(base * strength / 100f)));
        setVisibility(VISIBLE);
        if (!paused) start();
        else invalidate();
    }

    /** Home pauses the layer as soon as it leaves the foreground. */
    void setPaused(boolean paused) {
        this.paused = paused;
        if (paused) stop();
        else if (kind >= 0 && getVisibility() == VISIBLE) start();
    }

    int effectKind() {
        return kind;
    }

    int particleCount() {
        return count;
    }

    private void start() {
        if (running) return;
        running = true;
        lastTick = System.currentTimeMillis();
        postDelayed(tick, TICK_MS);
    }

    private void stop() {
        running = false;
        removeCallbacks(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running || paused) return;
            long now = System.currentTimeMillis();
            float dt = Math.min(0.2f, (now - lastTick) / 1000f);
            lastTick = now;
            advance(dt);
            invalidate();
            postDelayed(this, TICK_MS);
        }
    };

    private void advance(float dt) {
        long t = System.currentTimeMillis();
        for (int i = 0; i < count; i++) {
            switch (kind) {
                case WeatherPalette.RAIN:
                case WeatherPalette.THUNDER:
                    y[i] += dt * (0.55f + speed[i] * 0.55f);
                    x[i] -= dt * 0.14f;
                    break;
                case WeatherPalette.SNOW:
                    y[i] += dt * (0.055f + speed[i] * 0.045f);
                    x[i] += (float) Math.sin(t / 1600.0 + phase[i]) * dt * 0.022f;
                    break;
                case WeatherPalette.CLEAR:
                    if (y[i] < 1f) { // day motes drift up; night stars stay put and twinkle
                        y[i] -= dt * 0.014f * speed[i];
                        x[i] += dt * 0.008f * speed[i];
                    }
                    break;
                case WeatherPalette.FOG:
                    x[i] += dt * 0.012f * speed[i];
                    break;
                default:
                    break;
            }
            if (y[i] < -0.08f) y[i] = 1.06f;
            if (y[i] > 1.08f) y[i] = -0.06f;
            if (x[i] < -0.08f) x[i] = 1.06f;
            if (x[i] > 1.08f) x[i] = -0.06f;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (kind < 0 || getVisibility() != VISIBLE) return;
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float scale = strength / 100f;
        long t = System.currentTimeMillis();

        if (kind == WeatherPalette.THUNDER) {
            // One faint, distant wash every ~7 s, never a jarring full-screen flash.
            long slot = t / 7000;
            long into = t % 7000;
            int flash = slot % 3 == 1 && into < 260
                    ? Math.round(16 * scale * (1f - into / 260f)) : 0;
            if (flash > 0) {
                paint.setColor(flash << 24 | 0xD8E6FF);
                canvas.drawRect(0, 0, w, h, paint);
            }
        }

        for (int i = 0; i < count; i++) {
            float px = x[i] * w, py = y[i] * h;
            switch (kind) {
                case WeatherPalette.RAIN:
                case WeatherPalette.THUNDER: {
                    int a = Math.round((26 + 30 * speed[i]) * scale);
                    paint.setColor(a << 24 | 0xDCEBFF);
                    paint.setStrokeWidth(1.1f * density);
                    float len = (20 + 16 * size[i]) * density;
                    canvas.drawLine(px, py, px + len * 0.24f, py + len, paint);
                    break;
                }
                case WeatherPalette.SNOW: {
                    int a = Math.round((55 + 55 * speed[i]) * scale);
                    paint.setColor(a << 24 | 0xFFFFFF);
                    canvas.drawCircle(px, py, (1.4f + size[i]) * density, paint);
                    break;
                }
                case WeatherPalette.CLEAR: {
                    float twinkle = 0.5f + 0.5f * (float) Math.sin(t / 900.0 + phase[i]);
                    int a = Math.round((18 + 36 * twinkle) * scale);
                    paint.setColor(a << 24 | (night ? 0xD9E8FF : 0xFFE9B8));
                    canvas.drawCircle(px, py, (1.2f + size[i] * 1.2f) * density, paint);
                    break;
                }
                case WeatherPalette.FOG: {
                    int a = Math.round(14 * scale);
                    paint.setColor(a << 24 | 0xEDF3FA);
                    float bh = (36 + 28 * size[i]) * density;
                    canvas.drawRoundRect(px - w * 0.25f, py, px + w * 0.25f, py + bh,
                            bh / 2, bh / 2, paint);
                    break;
                }
                default:
                    break;
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!paused) start();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
}
