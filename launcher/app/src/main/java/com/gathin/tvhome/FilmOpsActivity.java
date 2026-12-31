package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * 影视操作页：菜单键在影视/直播等内容 Tab 打开。
 * 切换点播源、切换直播源（分开维护）、添加源、综合搜索，全部遥控器可用。
 */
public final class FilmOpsActivity extends Activity {

    static final String EXTRA_GO_SEARCH = "go_search";

    private int fontPx;
    private int headPx;
    private LinearLayout rows;
    private boolean switching = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_film_ops);
        // 字阶统一走 TvType（1080p 基准 dp，含密度与分辨率缩放）：标题=TITLE，行=一级，分区标题=二级。
        fontPx = TvType.px(this, TvType.L1);
        headPx = TvType.px(this, TvType.L2);
        ((TextView) findViewById(R.id.title)).setTextSize(TypedValue.COMPLEX_UNIT_PX, TvType.px(this, TvType.TITLE));
        rows = findViewById(R.id.rows);
        buildRows();
    }

    private void buildRows() {
        rows.removeAllViews();

        // 点播源
        addHeader(R.string.film_ops_section_vod);
        String vodCurrent = FilmSourceSwitcher.currentName(this);
        List<String[]> vod = FilmSources.all(this);
        for (String[] source : vod) {
            addRow(source[0], TextUtils.equals(source[0], vodCurrent) ? R.string.film_ops_current : 0, () -> {
                if (switching) return;
                switching = true;
                FilmSourceSwitcher.switchTo(this, source[0], source[1], (ok, message) ->
                        runOnUiThread(() -> {
                            switching = false;
                            Toast.makeText(this, ok
                                    ? getString(R.string.film_ops_switch_ok, source[0])
                                    : getString(R.string.film_ops_switch_fail), Toast.LENGTH_SHORT).show();
                            if (ok) finish();
                        }));
            });
        }
        if (vod.isEmpty()) addEmptyRow();

        // 直播源
        addHeader(R.string.film_ops_section_live);
        String liveCurrent = FilmSourceSwitcher.currentLiveName(this);
        List<String[]> live = FilmSources.allLive(this);
        for (String[] source : live) {
            addRow(source[0], TextUtils.equals(source[0], liveCurrent) ? R.string.film_ops_current : 0, () -> {
                if (switching) return;
                switching = true;
                FilmSourceSwitcher.switchLiveTo(this, source[0], source[1], (ok, message) ->
                        runOnUiThread(() -> {
                            switching = false;
                            Toast.makeText(this, ok
                                    ? getString(R.string.film_ops_switch_ok, source[0])
                                    : getString(R.string.film_ops_switch_fail), Toast.LENGTH_SHORT).show();
                            if (ok) finish();
                        }));
            });
        }
        if (live.isEmpty()) addEmptyRow();

        // 操作
        addHeader(R.string.film_ops_section_actions);
        addRow(getString(R.string.film_ops_add), 0, () -> {
            startActivity(new Intent(this, FilmSourcesActivity.class));
            finish();
        });
        addRow(getString(R.string.film_ops_search), 0, () -> {
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_GO_SEARCH, true));
            finish();
        });
    }

    private void addHeader(int text) {
        TextView head = new TextView(this);
        head.setText(text);
        head.setTextColor(TvType.ACCENT);
        head.setTextSize(TypedValue.COMPLEX_UNIT_PX, headPx);
        head.setPadding(dp(20), dp(14), dp(20), dp(4));
        rows.addView(head);
    }

    private void addRow(String title, int statusText, Runnable action) {
        View row = getLayoutInflater().inflate(R.layout.item_film_ops_row, rows, false);
        TextView t = row.findViewById(R.id.title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontPx);
        t.setText(title);
        TextView s = row.findViewById(R.id.status);
        s.setTextSize(TypedValue.COMPLEX_UNIT_PX, TvType.px(this, TvType.L3));
        if (statusText != 0) {
            s.setText(statusText);
            s.setTextColor(TvType.ACCENT);
        }
        // 与替换页同一条经验：不设点击监听以外的抢焦点控件，方向键导航交给系统，确定键统一由行处理。
        row.setOnKeyListener((v, code, event) -> {
            if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER
                    && code != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                v.setPressed(true);
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP && v.isPressed()) {
                v.setPressed(false);
                action.run();
                return true;
            }
            return false;
        });
        row.setOnClickListener(v -> action.run());
        rows.addView(row);
    }

    private void addEmptyRow() {
        TextView empty = new TextView(this);
        empty.setText(R.string.film_ops_empty);
        empty.setTextColor(TvType.SECONDARY);
        empty.setTextSize(TypedValue.COMPLEX_UNIT_PX, TvType.px(this, TvType.L2));
        empty.setPadding(dp(20), dp(4), dp(20), dp(8));
        rows.addView(empty);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
