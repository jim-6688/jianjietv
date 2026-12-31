package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 应用卡右键菜单「替换为其他应用」打开的全屏本地应用选择页。
 * 枚举电视上已安装的本地应用（图标 + 名称），遥控器方向键选中、确定即把结果回传给桌面并替换该卡位。
 */
public final class ReplaceAppActivity extends Activity {

    static final String EXTRA_SLOT_KEY = "slot_key";
    static final String EXTRA_SLOT_LABEL = "slot_label";
    static final String EXTRA_IN_DOCK = "in_dock";
    static final String EXTRA_PKG = "replace_pkg";

    private static final int COLUMNS = 5;
    private static final int MAX_APPS = 400;
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private static final class AppItem {
        final String pkg;
        final String label;
        final Drawable icon;
        final boolean current;

        AppItem(String pkg, String label, Drawable icon, boolean current) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
            this.current = current;
        }
    }

    private final List<AppItem> items = new ArrayList<>();
    private String currentPkg;
    private RecyclerView grid;
    private TextView empty;
    private AppAdapter adapter;
    private int selected;
    private int fontPx;
    private int nameMaxWidth;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_replace_app);

        Intent in = getIntent();
        String slotKey = in == null ? null : in.getStringExtra(EXTRA_SLOT_KEY);
        String slotLabel = in == null ? "" : in.getStringExtra(EXTRA_SLOT_LABEL);
        boolean inDock = in != null && in.getBooleanExtra(EXTRA_IN_DOCK, false);
        if (slotKey == null) {
            finish();
            return;
        }
        currentPkg = packageOfKey(slotKey);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        // 字阶与颜色统一走 TvType（全局字体规划）。
        fontPx = TvType.px(this, TvType.L1);
        nameMaxWidth = Math.round((dm.widthPixels - 56 * dm.density) / COLUMNS - 12 * dm.density);

        TvType.primary((TextView) findViewById(R.id.title), TvType.TITLE, TvType.PRIMARY);
        TextView hint = findViewById(R.id.hint);
        TvType.secondary(hint, TvType.L2, TvType.SECONDARY);
        hint.setText(getString(R.string.replace_app_hint, slotLabel == null ? "" : slotLabel));
        TvType.primary((TextView) findViewById(R.id.currentLabel), TvType.L1, TvType.PRIMARY);
        TextView currentPlace = findViewById(R.id.currentPlace);
        TvType.secondary(currentPlace, TvType.L2, TvType.SECONDARY);
        currentPlace.setText(inDock
                ? R.string.replace_app_dock : R.string.replace_app_home);
        TextView tip = findViewById(R.id.tip);
        TvType.secondary(tip, TvType.L3, TvType.TERTIARY);
        empty = findViewById(R.id.empty);
        TvType.secondary(empty, TvType.L2, TvType.SECONDARY);

        TextView currentLabel = findViewById(R.id.currentLabel);
        currentLabel.setText(slotLabel == null ? "" : slotLabel);
        ImageView currentIcon = findViewById(R.id.currentIcon);
        if (currentPkg != null) {
            try {
                Drawable icon = getPackageManager().getApplicationIcon(currentPkg);
                if (icon != null) currentIcon.setImageDrawable(icon);
            } catch (PackageManager.NameNotFoundException ignored) {
                // 卸载或不可见：留空图标，文字仍显示
            }
        }

        grid = findViewById(R.id.grid);
        grid.setLayoutManager(new GridLayoutManager(this, COLUMNS));
        adapter = new AppAdapter();
        grid.setAdapter(adapter);
        loadApps();
    }

    /** ComponentName.flattenToShortString() 形如「包名/.Activity」；斜杠前就是完整包名。 */
    private String packageOfKey(String key) {
        int slash = key.indexOf('/');
        return slash > 0 ? key.substring(0, slash) : null;
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        String self = getPackageName();
        LOADER.execute(() -> {
            List<AppItem> found = collectApps(pm, self, currentPkg);
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                items.clear();
                items.addAll(found);
                selected = 0;
                adapter.notifyDataSetChanged();
                boolean none = items.isEmpty();
                grid.setVisibility(none ? View.GONE : View.VISIBLE);
                empty.setVisibility(none ? View.VISIBLE : View.GONE);
            });
        });
    }

    /** 与「应用库」相同的本地应用枚举：优先 TV 入口、普通启动入口，再补系统应用的可启动入口。 */
    @SuppressWarnings("deprecation")
    private static List<AppItem> collectApps(PackageManager pm, String self, String currentPkg) {
        Map<String, ResolveInfo> unique = new LinkedHashMap<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                if (info.activityInfo == null || !info.activityInfo.exported) continue;
                String pkg = info.activityInfo.packageName;
                if (pkg == null || pkg.equals(self) || unique.containsKey(pkg)) continue;
                unique.put(pkg, info);
            }
        }
        List<PackageInfo> installed;
        try {
            installed = pm.getInstalledPackages(PackageManager.GET_ACTIVITIES);
        } catch (RuntimeException unavailable) {
            installed = new ArrayList<>();
        }
        for (PackageInfo info : installed) {
            if (unique.size() >= MAX_APPS) break;
            ApplicationInfo app = info.applicationInfo;
            String pkg = info.packageName;
            if (app == null || !app.enabled || pkg == null || pkg.equals(self) || unique.containsKey(pkg)) continue;
            if (info.activities == null || info.activities.length == 0) continue;
            ActivityInfo entry = launchEntry(pm, pkg, app);
            if (entry == null) continue;
            ResolveInfo extra = new ResolveInfo();
            extra.resolvePackageName = pkg;
            extra.activityInfo = entry;
            unique.put(pkg, extra);
        }

        List<AppItem> result = new ArrayList<>();
        for (Map.Entry<String, ResolveInfo> e : unique.entrySet()) {
            String pkg = e.getKey();
            ResolveInfo info = e.getValue();
            String label;
            try {
                label = Cards.cleanLabel(String.valueOf(info.loadLabel(pm)), pkg);
            } catch (RuntimeException unavailable) {
                label = pkg;
            }
            Drawable icon;
            try {
                icon = info.loadIcon(pm);
            } catch (RuntimeException unavailable) {
                icon = pm.getDefaultActivityIcon();
            }
            result.add(new AppItem(pkg, label, icon, pkg.equals(currentPkg)));
        }
        Collator collator = Collator.getInstance(Locale.CHINESE);
        result.sort((a, b) -> {
            int cmp = collator.compare(a.label, b.label);
            return cmp != 0 ? cmp : a.pkg.compareTo(b.pkg);
        });
        return result;
    }

    private static ActivityInfo launchEntry(PackageManager pm, String pkg, ApplicationInfo app) {
        Intent launch = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (launch == null) launch = pm.getLaunchIntentForPackage(pkg);
        if (launch == null || launch.getComponent() == null) return null;
        try {
            return pm.getActivityInfo(launch.getComponent(), 0);
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
            return null;
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (items.isEmpty()) return super.onKeyDown(keyCode, event);
        int n = items.size();
        int next = selected;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT: {
                int row = selected / COLUMNS, col = selected % COLUMNS;
                col = keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? Math.max(0, col - 1)
                        : Math.min(COLUMNS - 1, col + 1);
                next = Math.min(n - 1, row * COLUMNS + col);
                break;
            }
            case KeyEvent.KEYCODE_DPAD_UP:
                next = Math.max(0, selected - COLUMNS);
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                next = Math.min(n - 1, selected + COLUMNS);
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (event.getRepeatCount() == 0) confirm();
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                finish();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
        if (next != selected) {
            int old = selected;
            selected = next;
            adapter.notifyItemChanged(old);
            adapter.notifyItemChanged(selected);
            grid.scrollToPosition(selected);
        }
        return true;
    }

    private void confirm() {
        if (selected < 0 || selected >= items.size()) return;
        AppItem app = items.get(selected);
        if (app.current || app.pkg.equals(currentPkg)) {
            Toast.makeText(this, R.string.replace_app_same, Toast.LENGTH_SHORT).show();
            return;
        }
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_PKG, app.pkg));
        Toast.makeText(this, R.string.replace_app_done, Toast.LENGTH_SHORT).show();
        finish();
    }

    private void autoFit(TextView view, String text) {
        TextPaint paint = new TextPaint();
        paint.setTypeface(view.getTypeface());
        int size = fontPx;
        while (size > 14) {
            paint.setTextSize(size);
            if (paint.measureText(text) <= nameMaxWidth) break;
            size--;
        }
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        view.setText(text);
    }

    private final class AppAdapter extends RecyclerView.Adapter<AppAdapter.ViewHolder> {

        final class ViewHolder extends RecyclerView.ViewHolder {
            final View card;
            final FrameLayout iconBox;
            final ImageView icon;
            final TextView name;
            final TextView state;

            ViewHolder(View v) {
                super(v);
                card = v.findViewById(R.id.card);
                iconBox = v.findViewById(R.id.iconBox);
                icon = v.findViewById(R.id.icon);
                name = v.findViewById(R.id.name);
                state = v.findViewById(R.id.state);
            }
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = getLayoutInflater().inflate(R.layout.item_replace_app, parent, false);
            // 不设点击监听：否则卡片会抢焦点，确定键触发它的点击而不是当前选中项。
            v.setFocusable(false);
            v.setClickable(false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder h, int position) {
            AppItem app = items.get(position);
            boolean active = position == selected;
            h.icon.setImageDrawable(app.icon);
            h.iconBox.setForeground(active ? getDrawable(R.drawable.poster_focus) : null);
            h.card.setScaleX(active ? 1.06f : 1f);
            h.card.setScaleY(active ? 1.06f : 1f);
            h.card.setAlpha(app.current ? 0.65f : 1f);
            autoFit(h.name, app.label);
            h.state.setVisibility(app.current ? View.VISIBLE : View.GONE);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }
}
