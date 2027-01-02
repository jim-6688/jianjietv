package com.gathin.tvhome;

import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 电视端遥控器快捷键绑定：先选按键（数字 1-4 / 四色键），再选应用或清除绑定。 */
final class RemoteShortcutsDialog {
    private RemoteShortcutsDialog() { }

    static void show(Context ctx) {
        Map<Integer, String> bound = RemoteShortcuts.load(ctx);
        String[] slots = new String[RemoteShortcuts.SLOTS.length];
        for (int i = 0; i < slots.length; i++) {
            int key = RemoteShortcuts.SLOTS[i];
            String pkg = bound.get(key);
            slots[i] = RemoteShortcuts.slotLabel(key) + "  →  "
                    + (pkg == null || pkg.isEmpty() ? "未绑定" : appLabel(ctx, pkg));
        }
        new AlertDialog.Builder(ctx)
                .setTitle(R.string.remote_shortcut_bind_title)
                .setItems(slots, (d, which) -> pickApp(ctx, RemoteShortcuts.SLOTS[which]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void pickApp(Context ctx, int keycode) {
        PackageManager pm = ctx.getPackageManager();
        List<PackageInfo> installed;
        try {
            installed = pm.getInstalledPackages(0);
        } catch (RuntimeException e) {
            Toast.makeText(ctx, "读取应用列表失败", Toast.LENGTH_SHORT).show();
            return;
        }
        List<ApplicationInfo> apps = new ArrayList<>();
        for (PackageInfo info : installed) {
            if (info == null || info.applicationInfo == null) continue;
            if (pm.getLaunchIntentForPackage(info.packageName) == null) continue;
            apps.add(info.applicationInfo);
        }
        Collections.sort(apps, (a, b) -> {
            boolean ay = a.packageName.startsWith("com.lyhifi.yunqi");
            boolean by = b.packageName.startsWith("com.lyhifi.yunqi");
            if (ay != by) return ay ? -1 : 1;
            String la = a.loadLabel(pm).toString();
            String lb = b.loadLabel(pm).toString();
            return la.compareToIgnoreCase(lb);
        });
        final List<ApplicationInfo> candidates = apps.size() > 60 ? apps.subList(0, 60) : apps;

        String[] labels = new String[candidates.size() + 1];
        labels[0] = ctx.getString(R.string.remote_shortcut_clear);
        for (int i = 0; i < candidates.size(); i++) {
            labels[i + 1] = candidates.get(i).loadLabel(pm).toString() + " (" + candidates.get(i).packageName + ")";
        }
        new AlertDialog.Builder(ctx)
                .setTitle(RemoteShortcuts.slotLabel(keycode))
                .setItems(labels, (d, which) -> {
                    String pkg = which == 0 ? "" : candidates.get(which - 1).packageName;
                    RemoteShortcuts.bind(ctx, keycode, pkg);
                    Toast.makeText(ctx, ctx.getString(R.string.remote_shortcut_bound,
                            RemoteShortcuts.slotLabel(keycode),
                            pkg.isEmpty() ? ctx.getString(R.string.remote_shortcut_clear) : appLabel(ctx, pkg)),
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String appLabel(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            return info.loadLabel(pm).toString();
        } catch (Exception ignored) {
            return pkg;
        }
    }
}
