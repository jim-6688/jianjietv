package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

/**
 * 应用卡片容器：在卡片下方绘制多层柔和落影，让 16:9 卡片浮在壁纸之上，呈现立体层次。
 *
 * <p>阴影直接跟随 {@code R.id.card} 的实时缩放/位移矩阵，聚焦放大或抬起时同步扩散加深；
 * 不用系统 elevation，避免 TV 端父容器裁切或阴影过淡导致看不出效果。圆角与
 * {@link AppAdapter#cornerRadius(int, float)} 保持一致。</p>
 */
public class CardShadowLayout extends FrameLayout {
    private static final int LAYERS = 10;
    private static final int SHADOW_COLOR = 0xFF0A0705;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] corners = new float[8];
    private final RectF band = new RectF();
    private View card;

    private boolean enabled = true;
    private float strength = 1f;
    /** -1 = 按卡片缩放自动推算；>=0 = 固定聚焦强度（关闭缩放动效时使用）。 */
    private float focusOverride = -1f;

    public CardShadowLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
        paint.setColor(SHADOW_COLOR);
    }

    public void setShadowEnabled(boolean enabled) {
        if (this.enabled != enabled) {
            this.enabled = enabled;
            invalidate();
        }
    }

    public void setShadowStrength(float strength) {
        this.strength = Math.max(0f, Math.min(1.5f, strength));
        invalidate();
    }

    public void setFocusOverride(float focus) {
        this.focusOverride = focus;
        invalidate();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (enabled && strength > 0f) drawCardShadow(canvas);
        super.dispatchDraw(canvas);
    }

    private void drawCardShadow(Canvas canvas) {
        if (card == null) card = findViewById(R.id.card);
        if (card == null || card.getVisibility() != View.VISIBLE
                || card.getWidth() <= 0 || card.getHeight() <= 0) return;

        float w = card.getWidth();
        float h = card.getHeight();
        corners[0] = 0; corners[1] = 0;
        corners[2] = w; corners[3] = 0;
        corners[4] = w; corners[5] = h;
        corners[6] = 0; corners[7] = h;
        card.getMatrix().mapPoints(corners);
        float left = Math.min(Math.min(corners[0], corners[2]), Math.min(corners[4], corners[6]));
        float right = Math.max(Math.max(corners[0], corners[2]), Math.max(corners[4], corners[6]));
        float top = Math.min(Math.min(corners[1], corners[3]), Math.min(corners[5], corners[7]));
        float bottom = Math.max(Math.max(corners[1], corners[3]), Math.max(corners[5], corners[7]));

        float focus = focusOverride >= 0f ? focusOverride
                : clamp((card.getScaleX() - 1f) / 0.12f, 0f, 1f);
        float d = getResources().getDisplayMetrics().density;
        float spread = (11f + 13f * focus) * d * strength;
        float offsetY = (4f + 7f * focus) * d * strength;
        float scale = (right - left) / w;
        float corner = AppAdapter.cornerRadius((int) w, d) * scale;
        // 每层很淡，十层叠加后卡片下缘形成柔和的近浓远淡落影。
        float layerAlpha = (0.095f + 0.055f * focus) * strength;

        for (int i = LAYERS - 1; i >= 0; i--) {
            float t = i / (float) (LAYERS - 1);
            float s = spread * t;
            paint.setAlpha(Math.max(0, Math.min(255, (int) (255f * layerAlpha * (1f - t * 0.72f)))));
            float radius = Math.max(0f, corner + s * 0.7f);
            band.set(left - s, top + offsetY - s * 0.45f, right + s, bottom + offsetY + s * 0.85f);
            canvas.drawRoundRect(band, radius, radius, paint);
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }
}
