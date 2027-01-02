package com.gathin.tvhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/**
 * On-TV diagnostics screen, mirroring the phone companion's report without needing ADB.
 * Deliberately excludes passwords, Wi-Fi names, LAN/public IPs and any app secrets.
 */
final class DiagnosticsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_diagnostics);
        TextView body = findViewById(R.id.diagnosticsBody);
        String report = report();
        body.setText(report);
        findViewById(R.id.diagnosticsCopy).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("tvhome-diagnostics", report));
                Toast.makeText(this, R.string.diagnostics_copied, Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.diagnosticsBack).setOnClickListener(v -> finish());
    }

    private String report() {
        StringBuilder sb = new StringBuilder();
        String version;
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionName + " (" + info.versionCode + ")";
        } catch (Exception e) {
            version = "unknown";
        }
        line(sb, "Version", version);
        line(sb, "Device", Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.SDK_INT);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        line(sb, "Display", dm.widthPixels + "x" + dm.heightPixels + " @ " + dm.density + " density");
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mem);
            line(sb, "Memory", mb(mem.availMem) + " MB free / " + mb(mem.totalMem) + " MB total, lowRam="
                    + am.isLowRamDevice());
        }
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo resolved = getPackageManager().resolveActivity(home, 0);
        String homePkg = resolved == null || resolved.activityInfo == null
                ? "none" : resolved.activityInfo.packageName;
        line(sb, "Default home", homePkg + (getPackageName().equals(homePkg) ? " (this launcher)" : ""));
        String enabled = "";
        try {
            enabled = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        } catch (Exception ignored) {
        }
        line(sb, "Home guard", enabled != null && enabled.contains(getPackageName()) ? "active" : "inactive");
        line(sb, "VOD source", safe(FilmSourceSwitcher.currentName(this)));
        line(sb, "Live source", safe(FilmSourceSwitcher.currentLiveName(this)));
        HomeWeather.Report weather = HomeWeather.cached(this);
        line(sb, "Weather cache", weather == null ? "none"
                : safe(weather.city) + " " + safe(weather.condition) + " " + weather.temp + "° ("
                + safe(weather.updated) + ")");
        int stills = 0, videos = 0;
        File[] files = Config.dir(this) == null ? null : Config.dir(this).listFiles();
        if (files != null) {
            for (File f : files) {
                String n = f.getName().toLowerCase();
                if (f.isFile() && (n.endsWith(".jpg") || n.endsWith(".jpeg")
                        || n.endsWith(".png") || n.endsWith(".webp"))) stills++;
                if (f.isFile() && (n.endsWith(".mp4") || n.endsWith(".webm"))) videos++;
            }
        }
        line(sb, "Local wallpapers", stills + " stills / " + videos + " videos");
        line(sb, "Hidden apps", PhoneApps.hidden(this).size() + " phone-managed");
        org.json.JSONArray tasks = TaskLog.snapshot(this);
        line(sb, "Recent tasks", tasks.length() + " recorded");
        line(sb, "Last task", lastTask(tasks));
        line(sb, "Config service", ConfigServer.isRunning() ? "8899 listening" : "8899 not started");
        return sb.toString().trim();
    }

    private static String lastTask(org.json.JSONArray tasks) {
        if (tasks.length() == 0) return "none";
        org.json.JSONObject last = tasks.optJSONObject(tasks.length() - 1);
        if (last == null) return "none";
        return last.optString("name", "") + ": " + last.optString("status", "")
                + " (" + last.optString("time", "") + ")";
    }

    private static String safe(String value) {
        return value == null || value.isEmpty() ? "—" : value;
    }

    private static long mb(long bytes) {
        return Math.max(1L, bytes / (1024L * 1024L));
    }

    private static void line(StringBuilder sb, String key, String value) {
        sb.append(key).append(": ").append(safe(value)).append('\n');
    }
}
