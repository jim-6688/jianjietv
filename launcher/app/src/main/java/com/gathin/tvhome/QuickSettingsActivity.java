package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;
import java.util.List;

/**
 * 控制中心：遥控器设置键（settings_key_panel 开启时）或首页顶栏 / 设置抽屉进入的玻璃双栏面板。
 * 左栏是桌面快捷操作，右栏是系统设置与守护状态。独立 task，不打断背后正在播放的应用；按返回关闭。
 */
public final class QuickSettingsActivity extends Activity {
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(UiScale.wrap(LauncherLocale.wrap(base)));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_quick_settings);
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

        LinearLayout quick = findViewById(R.id.rows);
        LinearLayout system = findViewById(R.id.systemRows);
        for (String id : ControlLayout.entries(this)) {
            switch (id) {
                case "settings":
                    addRow(quick, R.drawable.ic_home_settings_pill,
                            R.string.launcher_settings, "",
                            homeIntent(MainActivity.ACTION_LAUNCHER_SETTINGS));
                    break;
                case "phone":
                    addRow(quick, R.drawable.ic_qr, R.string.control_phone_scan, "",
                            homeIntent(MainActivity.ACTION_PHONE_SCAN));
                    break;
                case "history":
                    addRow(quick, R.drawable.ic_history_pill, R.string.playback_history, "",
                            homeIntent(MainActivity.ACTION_HISTORY));
                    break;
                case "inputs":
                    addRow(quick, R.drawable.ic_input, R.string.signal_source, "",
                            homeIntent(MainActivity.ACTION_VIEW_INPUTS));
                    break;
                case "update":
                    addRow(quick, R.drawable.ic_settings, R.string.control_check_update, "",
                            this::checkUpdate);
                    break;
                case "tasks":
                    addRow(quick, R.drawable.ic_swap_vert, R.string.control_tasks, "", () -> {
                        try {
                            startActivity(new Intent(this, TaskPanelActivity.class));
                        } catch (ActivityNotFoundException e) {
                            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                        }
                        finish();
                    });
                    break;
                default:
                    break;
            }
        }
        addRow(quick, R.drawable.ic_edit, R.string.control_edit_entries, "",
                this::editEntries);

        addRow(system, R.drawable.ic_settings, R.string.tv_settings, "",
                SystemSettings.intent(this, Settings.ACTION_SETTINGS));
        addRow(system, R.drawable.ic_picture, R.string.quick_picture, "",
                SystemSettings.intent(this, Settings.ACTION_DISPLAY_SETTINGS));
        addRow(system, R.drawable.ic_wifi, R.string.quick_network, "",
                SystemSettings.intent(this, Settings.ACTION_WIFI_SETTINGS));
        addRow(system, R.drawable.ic_apps, R.string.quick_apps, "",
                SystemSettings.intent(this, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        boolean isDefault = isDefaultHome();
        addRow(system, isDefault ? R.drawable.ic_lock : R.drawable.ic_lock_open,
                R.string.control_guard,
                getString(isDefault ? R.string.control_guard_default : R.string.control_guard_guard),
                SystemSettings.intent(this, Settings.ACTION_HOME_SETTINGS));

        String version = "";
        int code = 0;
        try {
            android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionName == null ? "" : info.versionName;
            code = info.versionCode;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        ((TextView) findViewById(R.id.versionText))
                .setText(getString(R.string.about_version_fmt, version, code));
        AppearanceMode.apply(findViewById(R.id.panel), AppearanceMode.isLight(this),
                R.drawable.glass_panel_light, R.drawable.glass_panel);
        quick.getChildAt(0).requestFocus();
    }

    private Intent homeIntent(String action) {
        return new Intent(this, MainActivity.class).setAction(action);
    }

    private boolean isDefaultHome() {
        try {
            ResolveInfo info = getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            return info != null && info.activityInfo != null
                    && getPackageName().equals(info.activityInfo.packageName);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void checkUpdate() {
        UpdateChecker.check(this, (newer, message, url) -> {
            if (isFinishing() || isDestroyed()) return;
            AlertDialog.Builder builder = new AlertDialog.Builder(this)
                    .setTitle(R.string.control_check_update)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, null);
            if (newer && url != null && !url.isEmpty()) {
                builder.setNeutralButton(R.string.control_open_in_browser, (d, which) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                    }
                });
            }
            builder.show();
        });
    }

    /** Settings pressed again while the panel is up. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        finish();
    }

    /** Anything else taking the screen (Home, an app, a screensaver) closes the panel. */
    @Override
    @SuppressWarnings("deprecation")
    protected void onPause() {
        super.onPause();
        finish();
        overridePendingTransition(0, 0);
    }

    private void addRow(LinearLayout rows, int icon, int title, String status, Intent target) {
        View row = inflateRow(rows, icon, getString(title), status);
        row.setOnClickListener(v -> {
            try {
                startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
            }
            finish();
        });
        rows.addView(row);
    }

    private void addRow(LinearLayout rows, int icon, int title, String status, Runnable action) {
        View row = inflateRow(rows, icon, getString(title), status);
        row.setOnClickListener(v -> action.run());
        rows.addView(row);
    }

    /** 编辑快捷入口：勾选切换显隐，上移/下移调整顺序，保持至少一项显示。 */
    private void editEntries() {
        ControlEditDialog.show(this, this::finish);
    }

    private View inflateRow(LinearLayout rows, int icon, String title, String status) {
        View row = getLayoutInflater().inflate(R.layout.item_control_row, rows, false);
        ImageView iconView = row.findViewById(R.id.icon);
        iconView.setImageResource(icon);
        TextView titleView = row.findViewById(R.id.title);
        titleView.setText(title);
        TextView hint = row.findViewById(R.id.status);
        if (status == null || status.isEmpty()) hint.setVisibility(View.GONE);
        else hint.setText(status);
        if (ControlLayout.highContrast(this)) {
            row.setBackgroundResource(R.drawable.control_row_contrast);
            android.content.res.ColorStateList text = new android.content.res.ColorStateList(
                    new int[][]{{android.R.attr.state_selected, android.R.attr.state_focused}, {}},
                    new int[]{0xFF14181F, 0xFFFFFFFF});
            titleView.setTextColor(text);
            iconView.setImageTintList(text);
            hint.setTextColor(text);
        }
        return row;
    }
}
