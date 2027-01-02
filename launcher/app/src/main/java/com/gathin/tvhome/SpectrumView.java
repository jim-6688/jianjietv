package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;

/**
 * Restrained spectrum strip for the flip-clock screensaver while music is playing. Driven by the
 * MediaSession playback state with a deterministic wave (no RECORD_AUDIO permission, no audio tap),
 * capped at 20 fps and stopped as soon as playback pauses or the dream ends.
 */
final class SpectrumView extends View {

    private static final int BARS = 28;
    private static final long FRAME_MS = 50L;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float[] level = new float[BARS];
    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            invalidate();
            handler.postDelayed(this, FRAME_MS);
        }
    };
    private boolean playing;
    private int tone = 0xFF9AC6FF;

    SpectrumView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFocusable(false);
        setClickable(false);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void setTone(int argb) {
        tone = argb;
        if (playing) invalidate();
    }

    void setPlaying(boolean on) {
        if (playing == on) return;
        playing = on;
        handler.removeCallbacksAndMessages(null);
        if (playing) handler.post(frame);
        else {
            for (int i = 0; i < BARS; i++) level[i] = 0f;
            invalidate();
        }
        setVisibility(on ? VISIBLE : GONE);
    }

    void stop() {
        playing = false;
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!playing) return;
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float step = w / BARS;
        long now = System.currentTimeMillis();
        float barW = Math.max(2f, step * 0.42f);
        paint.setStrokeWidth(barW);
        for (int i = 0; i < BARS; i++) {
            double wave = 0.5 + 0.5 * Math.sin(now / (240.0 + i * 13.0) + i * 0.7);
            double beat = 0.5 + 0.5 * Math.sin(now / 380.0);
            float target = (float) Math.min(1.0, 0.14 + 0.52 * wave + 0.34 * beat * (1 - Math.abs(i - BARS / 2f) / BARS));
            level[i] += (target - level[i]) * 0.24f;
            float bh = Math.max(barW, level[i] * h);
            float x = i * step + (step - barW) / 2f;
            paint.setColor(((int) (0x35 + 0x55 * level[i]) << 24) | (tone & 0x00FFFFFF));
            canvas.drawLine(x, h, x, h - bh, paint);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
}
