package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 桌面玻璃「音乐灵动岛」：跟随时钟放在顶栏时钟行里。
 *
 * <p>数据源是 {@link MusicSessionHub} 的通用快照（韵栖会话权重最高），短按回到播放器；
 * 长按展开上一首 / 播放暂停 / 下一首三个控制键。只读系统媒体会话，不申请录音或读取媒体文件权限。</p>
 */
final class MusicIslandView extends LinearLayout {
    private final ImageView cover;
    private final TextView source;
    private final TextView title;
    private final TextView artist;
    private final LinearLayout controls;
    private final View prevButton;
    private final TextView toggleButton;
    private final View nextButton;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MusicSessionHub hub;
    private MusicSessionHub.Snapshot snap;
    private boolean controlsShown;

    private final Runnable hideControls = this::hideControlsNow;

    MusicIslandView(Context context) {
        this(context, null);
    }

    MusicIslandView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundResource(R.drawable.glass_panel);
        setClickable(true);
        setFocusable(true);
        setPadding(dp(10), dp(4), dp(10), dp(4));

        cover = new ImageView(context);
        int coverSize = dp(34);
        cover.setLayoutParams(new LayoutParams(coverSize, coverSize));
        addView(cover);

        LinearLayout text = new LinearLayout(context);
        text.setOrientation(VERTICAL);
        text.setPadding(dp(8), 0, dp(10), 0);
        LayoutParams textParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        text.setLayoutParams(textParams);
        addView(text);

        source = new TextView(context);
        source.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        source.setTextColor(0xCCEAD9B2);
        source.setSingleLine(true);
        text.addView(source);

        title = new TextView(context);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        title.setTextColor(0xFFFFFFFF);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(title);

        artist = new TextView(context);
        artist.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        artist.setTextColor(0xBFFFFFFF);
        artist.setSingleLine(true);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(artist);

        controls = new LinearLayout(context);
        controls.setOrientation(HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setVisibility(GONE);
        addView(controls);
        prevButton = controlButton("上一首");
        toggleButton = controlButton("暂停");
        nextButton = controlButton("下一首");
        controls.addView(prevButton);
        controls.addView(toggleButton);
        controls.addView(nextButton);

        setOnClickListener(v -> {
            if (controlsShown) {
                hideControls.run();
            } else if (hub != null) {
                hub.open();
            }
        });
        setOnLongClickListener(v -> {
            showControls();
            return true;
        });
    }

    private TextView controlButton(String glyph) {
        TextView t = new TextView(getContext());
        t.setText(glyph);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTextColor(0xFFFFFFFF);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        t.setLayoutParams(new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        t.setBackgroundResource(R.drawable.settings_choice_bg);
        return t;
    }

    private void hideControlsNow() {
        controlsShown = false;
        controls.setVisibility(GONE);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int max = dp(340);
        int size = MeasureSpec.getSize(widthMeasureSpec);
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY && size > max) {
            widthMeasureSpec = MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    void bind(MusicSessionHub hub) {
        this.hub = hub;
        if (hub != null) hub.addListener(this::update);
        update(hub == null ? null : hub.cached());
    }

    void unbind() {
        main.removeCallbacks(hideControls);
        if (hub != null) hub.removeListener(this::update);
        hub = null;
    }

    private void showControls() {
        if (snap == null || hub == null) return;
        controlsShown = true;
        controls.setVisibility(VISIBLE);
        prevButton.setEnabled(snap.canPrev);
        nextButton.setEnabled(snap.canNext);
        toggleButton.setText(snap.playing ? "暂停" : "播放");
        main.removeCallbacks(hideControls);
        main.postDelayed(hideControls, 6000);
        requestFocus();
    }

    private void update(MusicSessionHub.Snapshot s) {
        this.snap = s;
        if (s == null || !s.hasTrack()) {
            setVisibility(GONE);
            return;
        }
        setVisibility(VISIBLE);
        String label = s.label + (s.playing ? " · 播放中" : "");
        source.setText(label);
        title.setText(s.title);
        artist.setText(s.artist.isEmpty() ? s.album : s.artist);
        cover.setImageBitmap(round(s.art));
        if (controlsShown) showControls();

        prevButton.setOnClickListener(v -> {
            if (hub != null) hub.previous();
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, 6000);
        });
        toggleButton.setOnClickListener(v -> {
            if (hub != null) hub.toggle();
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, 6000);
        });
        nextButton.setOnClickListener(v -> {
            if (hub != null) hub.next();
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, 6000);
        });
    }

    private static Bitmap round(Bitmap src) {
        if (src == null || src.isRecycled()) return null;
        int size = src.getWidth() < src.getHeight() ? src.getWidth() : src.getHeight();
        if (size <= 0) return null;
        int x = (src.getWidth() - size) / 2;
        int y = (src.getHeight() - size) / 2;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        float r = size * 0.18f;
        Path path = new Path();
        path.addRoundRect(0, 0, size, size, r, r, Path.Direction.CW);
        canvas.drawPath(path, paint);
        return out;
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }
}
