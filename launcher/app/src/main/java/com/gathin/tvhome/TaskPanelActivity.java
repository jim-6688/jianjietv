package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 电视端后台任务面板：控制中心或设置进入，手动触发天气、壁纸、聚合源与更新检查，
 * 并查看 {@link TaskLog} 的最近执行记录。不自动下载安装，也不碰系统或已安装应用。
 */
public final class TaskPanelActivity extends Activity {

    private LinearLayout history;
    private TextView hint;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(UiScale.wrap(LauncherLocale.wrap(base)));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_task_panel);
        if (getResources().getBoolean(R.bool.rtl_menu_bar)) {
            View panel = findViewById(R.id.panel);
            android.widget.FrameLayout.LayoutParams position =
                    (android.widget.FrameLayout.LayoutParams) panel.getLayoutParams();
            position.gravity = Gravity.TOP | Gravity.LEFT;
            int inset = position.getMarginEnd();
            position.setMarginEnd(0);
            position.setMargins(inset, position.topMargin, 0, position.bottomMargin);
            panel.setLayoutParams(position);
        }
        findViewById(R.id.scrim).setOnClickListener(v -> finish());
        history = findViewById(R.id.historyRows);
        hint = findViewById(R.id.taskHint);

        LinearLayout rows = findViewById(R.id.taskRows);
        int[] icons = {R.drawable.ic_wifi, R.drawable.ic_picture, R.drawable.ic_swap_vert, R.drawable.ic_home_settings};
        for (int i = 0; i < TaskLog.IDS.length; i++) {
            String id = TaskLog.IDS[i];
            View row = getLayoutInflater().inflate(R.layout.item_control_row, rows, false);
            ((ImageView) row.findViewById(R.id.icon)).setImageResource(icons[i]);
            ((TextView) row.findViewById(R.id.title)).setText(TaskLog.LABELS[i]);
            row.findViewById(R.id.status).setVisibility(View.GONE);
            row.setOnClickListener(v -> run(id));
            rows.addView(row);
        }
        renderHistory();
        rows.getChildAt(0).requestFocus();
    }

    private void run(String id) {
        if (BackgroundTasks.busy()) {
            Toast.makeText(this, R.string.task_panel_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        hint.setText(getString(R.string.task_panel_running, TaskLog.label(id)));
        BackgroundTasks.run(this, id, (ok, message) -> {
            if (isFinishing() || isDestroyed()) return;
            hint.setText(getString(R.string.task_panel_result, TaskLog.label(id), message));
            renderHistory();
        });
    }

    private void renderHistory() {
        history.removeAllViews();
        JSONArray list = TaskLog.snapshot(this);
        if (list.length() == 0) {
            addLine(getString(R.string.task_panel_empty), false);
            return;
        }
        for (int i = list.length() - 1; i >= 0; i--) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            boolean ok = "ok".equals(item.optString("status"));
            String text = item.optString("time", "") + " · " + item.optString("name", "")
                    + (ok ? " · " : " · 失败：") + item.optString("message", "");
            addLine(text, ok);
        }
    }

    private void addLine(String text, boolean ok) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(13);
        view.setTextColor(ok ? 0xE6FFFFFF : 0xFFFFB0A0);
        view.setPadding(8, 8, 8, 8);
        view.setFocusable(true);
        view.setBackgroundResource(R.drawable.settings_choice_bg);
        history.addView(view, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** Settings pressed again while the panel is up. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        finish();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onPause() {
        super.onPause();
        finish();
        overridePendingTransition(0, 0);
    }
}
