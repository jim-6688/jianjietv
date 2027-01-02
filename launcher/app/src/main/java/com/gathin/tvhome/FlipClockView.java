package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Calendar;

/**
 * Flip-digit clock used by the screensaver. Each changed digit turns over the horizontal split line
 * in 380 ms; unchanged digits stay still. Drawn with Canvas only (no layout churn, no textures), so
 * it remains cheap on a 1 GB TV. Honours the 12/24-hour setting via {@link #setFormat(String)}.
 */
final class FlipClockView extends View {

    private static final int FLIP_MS = 380;
    private static final String DIGITS = "0123456789";

    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] current = {0, 0, 0, 0};
    private final int[] previous = {0, 0, 0, 0};
    private float flip = 1f;
    private ValueAnimator animator;
    private String format = "system";
    private boolean pm;
    private boolean reducedMotion;
    private int digitW, digitH, gap, colonW;

    FlipClockView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFocusable(false);
        setClickable(false);
        float d = context.getResources().getDisplayMetrics().density;
        cardPaint.setColor(0x1AFFFFFF);
        linePaint.setColor(0x44FFFFFF);
        linePaint.setStrokeWidth(Math.max(1f, d));
        textPaint.setColor(0xF2FFFFFF);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(android.graphics.Typeface.create(
                context.getString(R.string.font_medium), android.graphics.Typeface.NORMAL));
        digitW = Math.round(100 * d);
        digitH = Math.round(148 * d);
        gap = Math.round(8 * d);
        colonW = Math.round(28 * d);
    }

    void setFormat(String value) {
        format = value == null ? "system" : value;
        update(true);
    }

    void setReducedMotion(boolean on) {
        reducedMotion = on;
    }

    /** Re-read the wall clock and flip only the digits that actually changed. */
    void update(boolean immediate) {
        Calendar now = Calendar.getInstance();
        int hour = now.get(Calendar.HOUR_OF_DAY);
        boolean is24 = !"12".equals(format)
                && ("24".equals(format) || android.text.format.DateFormat.is24HourFormat(getContext()));
        pm = hour >= 12;
        int shown = is24 ? hour : (hour % 12 == 0 ? 12 : hour % 12);
        int[] next = {shown / 10, shown % 10, now.get(Calendar.MINUTE) / 10, now.get(Calendar.MINUTE) % 10};
        boolean changed = false;
        for (int i = 0; i < 4; i++) if (current[i] != next[i]) changed = true;
        if (!changed) return;
        System.arraycopy(current, 0, previous, 0, 4);
        System.arraycopy(next, 0, current, 0, 4);
        if (immediate || reducedMotion) {
            flip = 1f;
            invalidate();
            return;
        }
        if (animator != null) animator.cancel();
        flip = 0f;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(FLIP_MS);
        animator.setInterpolator(new DecelerateInterpolator(1.2f));
        animator.addUpdateListener(a -> {
            flip = (Float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    boolean isPm() {
        return pm;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = digitW * 4 + gap * 5 + colonW;
        int height = digitH;
        setMeasuredDimension(
                View.resolveSizeAndState(width, widthSpec, 0),
                View.resolveSizeAndState(height, heightSpec, 0));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float textSize = digitH * 0.66f;
        textPaint.setTextSize(textSize);
        float ascent = textPaint.ascent(), descent = textPaint.descent();
        float textOffset = digitH / 2f - (ascent + descent) / 2f;
        float radius = digitH * 0.1f;
        for (int i = 0; i < 4; i++) {
            float x = gap + i * (digitW + gap) + (i >= 2 ? colonW : 0);
            RectF rect = new RectF(x, 0, x + digitW, digitH);
            boolean turning = flip < 1f && previous[i] != current[i];
            if (!turning) {
                card(canvas, rect, radius);
                digit(canvas, rect, textOffset, current[i], 0f, 1f);
            } else {
                // Old top half folds down while the new bottom half opens, clipped to the card's halves.
                card(canvas, rect, radius);
                canvas.save();
                canvas.clipRect(rect.left, rect.top, rect.right, rect.centerY());
                digit(canvas, rect, textOffset, previous[i], 0f, 1f - flip);
                canvas.restore();
                canvas.save();
                canvas.clipRect(rect.left, rect.centerY(), rect.right, rect.bottom);
                digit(canvas, rect, textOffset, current[i], flip, 1f);
                canvas.restore();
            }
            float mid = rect.centerY();
            canvas.drawLine(rect.left + radius * 0.4f, mid, rect.right - radius * 0.4f, mid, linePaint);
        }
        float colonX = gap * 3 + digitW * 2 + colonW / 2f;
        float dotR = Math.max(2f, digitW * 0.035f);
        canvas.drawCircle(colonX, digitH * 0.35f, dotR, textPaint);
        canvas.drawCircle(colonX, digitH * 0.65f, dotR, textPaint);
    }

    private void card(Canvas canvas, RectF rect, float radius) {
        canvas.drawRoundRect(rect, radius, radius, cardPaint);
    }

    /** Draw digit d into the visible fraction [from, to] of the card height, scaled like a turning leaf. */
    private void digit(Canvas canvas, RectF rect, float textOffset, int d, float from, float to) {
        if (to <= from) return;
        float top = rect.top + rect.height() * from;
        float bottom = rect.top + rect.height() * to;
        canvas.save();
        canvas.clipRect(rect.left, top, rect.right, bottom);
        canvas.drawText(DIGITS.substring(d, d + 1), rect.centerX(), rect.top + textOffset, textPaint);
        canvas.restore();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }
}
