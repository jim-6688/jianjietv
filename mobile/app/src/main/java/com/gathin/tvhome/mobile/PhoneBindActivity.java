package com.gathin.tvhome.mobile;

import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 扫码绑定管理：手机扫电视二维码（http://电视IP:8899/）后绑定电视，直接整理首页应用排序与隐藏，
 * 并查看/触发电视端后台任务。全程走局域网 ConfigServer，不依赖 ADB 或配对码。
 */
public class PhoneBindActivity extends ToolActivity {

    private static final String TAG = "TvHome.PhoneBind";
    private static final String[] TASK_IDS = {"weather", "wallpaper", "agg", "update"};
    private static final String[] TASK_LABELS = {"刷新天气", "壁纸补新", "生成聚合源", "检查更新"};

    private EditText urlInput;
    private LinearLayout appsBox;
    private String baseUrl = "";
    private final List<String> order = new ArrayList<>();
    private final Set<String> hidden = new LinkedHashSet<>();
    private final Map<String, String> labels = new HashMap<>();

    @Override
    protected String title() {
        return "扫码绑定管理";
    }

    @Override
    protected String initialStatus() {
        String host = Prefs.host(this);
        baseUrl = host.isEmpty() ? "" : "http://" + host + ":8899/";
        return baseUrl.isEmpty() ? "尚未绑定 · 请扫描电视二维码或填入管理页地址"
                : "已按扫描发现的电视填入：" + baseUrl;
    }

    @Override
    protected void build() {
        heading("绑定电视管理页");
        line("在电视「控制中心 → 手机扫码」或「设置 → 手机连接」打开二维码，"
                + "用手机相机扫码，把得到的地址（形如 http://192.168.1.100:8899/）粘贴到下方。");
        urlInput = new EditText(this);
        urlInput.setHint("http://电视IP:8899/");
        urlInput.setText(baseUrl);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addView(urlInput);
        action(R.drawable.ic_scan, "绑定这个地址并读取应用", v -> {
            String typed = urlInput.getText().toString().trim();
            if (!typed.isEmpty()) baseUrl = normalize(typed);
            if (TextUtils.isEmpty(baseUrl)) {
                status("请先扫电视二维码并粘贴管理页地址");
                return;
            }
            status("正在连接 " + baseUrl + " …");
            background(this::loadApps);
        });

        heading("应用排序与隐藏");
        line("▲ ▼ 调整首页应用顺序；勾选「隐藏」即从桌面移除，取消勾选即可恢复。");
        action(R.drawable.ic_apps, "读取电视应用列表", v -> {
            if (!ready()) return;
            status("正在读取电视应用…");
            background(this::loadApps);
        });
        appsBox = new LinearLayout(this);
        appsBox.setOrientation(LinearLayout.VERTICAL);
        addView(appsBox);
        action(R.drawable.ic_apps, "找回隐藏应用并恢复默认顺序", v -> {
            if (!ready()) return;
            status("正在恢复电视应用…");
            background(this::restoreApps);
        });

        heading("电视端后台任务");
        for (int i = 0; i < TASK_IDS.length; i++) {
            final String id = TASK_IDS[i];
            final String label = TASK_LABELS[i];
            action(R.drawable.ic_sync, label, v -> {
                if (!ready()) return;
                status("已触发：" + label + "，稍后可读取任务记录");
                background(() -> triggerTask(id, label));
            });
        }
        action(R.drawable.ic_smartphone, "读取最近任务记录", v -> {
            if (!ready()) return;
            status("正在读取后台任务记录…");
            background(this::loadTasks);
        });
    }

    private boolean ready() {
        String typed = urlInput == null ? "" : urlInput.getText().toString().trim();
        if (!typed.isEmpty()) baseUrl = normalize(typed);
        if (TextUtils.isEmpty(baseUrl)) {
            status("尚未绑定电视：请先扫电视二维码并填入地址");
            return false;
        }
        return true;
    }

    private static String normalize(String raw) {
        String url = raw.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://" + url;
        if (!url.endsWith("/")) url += "/";
        return url;
    }

    /** GET /api/apps：读取电视应用、当前排序与手机端隐藏名单，并渲染可编辑列表。 */
    private void loadApps() {
        try {
            String body = request("GET", "api/apps", null);
            JSONObject json = new JSONObject(body);
            JSONArray list = json.optJSONArray("apps");
            if (list == null) throw new IOException("电视未返回应用列表");
            List<String> nextOrder = new ArrayList<>();
            Set<String> nextHidden = new LinkedHashSet<>();
            Map<String, String> nextLabels = new HashMap<>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) continue;
                String key = item.optString("key", "");
                String pkg = item.optString("pkg", "");
                if (key.isEmpty() || pkg.isEmpty()) continue;
                nextLabels.put(key, item.optString("label", pkg) + "\n" + pkg);
                if (item.optBoolean("hidden") || isHidden(json, pkg)) nextHidden.add(pkg);
            }
            JSONArray savedOrder = json.optJSONArray("order");
            if (savedOrder != null) {
                for (int i = 0; i < savedOrder.length(); i++) {
                    String key = savedOrder.optString(i, "");
                    if (nextLabels.containsKey(key) && !nextOrder.contains(key)) nextOrder.add(key);
                }
            }
            for (int i = 0; i < list.length(); i++) {
                String key = list.optJSONObject(i).optString("key", "");
                if (nextLabels.containsKey(key) && !nextOrder.contains(key)) nextOrder.add(key);
            }
            JSONArray savedHidden = json.optJSONArray("hidden");
            if (savedHidden != null) {
                for (int i = 0; i < savedHidden.length(); i++) {
                    String pkg = savedHidden.optString(i, "");
                    if (!pkg.isEmpty()) nextHidden.add(pkg);
                }
            }
            synchronized (this) {
                order.clear();
                order.addAll(nextOrder);
                hidden.clear();
                hidden.addAll(nextHidden);
                labels.clear();
                labels.putAll(nextLabels);
            }
            runOnUiThread(() -> {
                renderApps();
                status("已绑定 " + baseUrl + " · 共 " + order.size() + " 个应用，隐藏 " + hidden.size() + " 个");
            });
        } catch (Exception e) {
            Log.w(TAG, "load apps failed", e);
            status("读取失败：" + e.getMessage() + "（请确认电视桌面在前台且同一 Wi-Fi）");
        }
    }

    private static boolean isHidden(JSONObject json, String pkg) {
        JSONArray arr = json.optJSONArray("hidden");
        if (arr == null) return false;
        for (int i = 0; i < arr.length(); i++) {
            if (pkg.equals(arr.optString(i, ""))) return true;
        }
        return false;
    }

    private void renderApps() {
        appsBox.removeAllViews();
        synchronized (this) {
            for (int i = 0; i < order.size(); i++) {
                final String key = order.get(i);
                final int index = i;
                String pkg = key.contains("/") ? key.substring(0, key.indexOf('/')) : key;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(4, 8, 4, 8);

                Button up = smallButton("▲", v -> swap(index, -1));
                Button down = smallButton("▼", v -> swap(index, 1));
                TextView label = new TextView(this);
                label.setText(labels.containsKey(key) ? labels.get(key) : key);
                label.setTextSize(14);
                label.setTextColor(getColor(R.color.on_surface));
                label.setLayoutParams(new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                label.setPadding(10, 0, 10, 0);

                CheckBox hide = new CheckBox(this);
                hide.setChecked(hidden.contains(pkg));
                hide.setOnCheckedChangeListener((b, checked) -> {
                    if (checked) hidden.add(pkg);
                    else hidden.remove(pkg);
                });

                row.addView(up);
                row.addView(down);
                row.addView(label);
                row.addView(hide);
                appsBox.addView(row);
            }
        }
        if (order.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("点上方「读取电视应用列表」加载应用");
            empty.setTextColor(getColor(R.color.on_surface_variant));
            appsBox.addView(empty);
            return;
        }
        Button save = new Button(this);
        save.setText("保存排序与隐藏（电视即时生效）");
        save.setAllCaps(false);
        save.setOnClickListener(v -> {
            if (!ready()) return;
            status("正在保存到电视…");
            background(this::saveApps);
        });
        appsBox.addView(save);
    }

    private Button smallButton(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setPadding(8, 4, 8, 4);
        b.setOnClickListener(listener);
        return b;
    }

    private void swap(int index, int delta) {
        int target = index + delta;
        synchronized (this) {
            if (target < 0 || target >= order.size()) return;
            String a = order.get(index), b = order.get(target);
            order.set(index, b);
            order.set(target, a);
        }
        renderApps();
    }

    /** POST /api/apps：提交完整顺序与隐藏包名。 */
    private void saveApps() {
        try {
            String body;
            synchronized (this) {
                body = "order=" + URLEncoder.encode(TextUtils.join(",", order), "UTF-8")
                        + "&hidden=" + URLEncoder.encode(TextUtils.join(",", hidden), "UTF-8");
            }
            String result = request("POST", "api/apps", body);
            JSONObject json = new JSONObject(result);
            boolean ok = json.optBoolean("ok", false);
            runOnUiThread(() -> status(ok
                    ? "已保存：排序 " + json.optInt("order") + " 个，隐藏 " + json.optInt("hidden")
                    + " 个；电视首页已即时更新"
                    : "电视保存失败，请重试"));
        } catch (Exception e) {
            Log.w(TAG, "save apps failed", e);
            status("保存失败：" + e.getMessage());
        }
    }

    private void restoreApps() {
        try {
            String result = request("POST", "api/apps/restore", "");
            JSONObject json = new JSONObject(result);
            boolean ok = json.optBoolean("ok", false);
            runOnUiThread(() -> {
                status(ok ? "已找回隐藏应用并恢复默认顺序" : "恢复失败，请稍后再试");
                if (ok && appsBox != null) appsBox.removeAllViews();
            });
        } catch (Exception e) {
            Log.w(TAG, "restore apps failed", e);
            status("恢复失败：" + e.getMessage());
        }
    }

    private void triggerTask(String id, String label) {
        try {
            String result = request("POST", "api/tasks", "task=" + URLEncoder.encode(id, "UTF-8"));
            JSONObject json = new JSONObject(result);
            boolean ok = json.optBoolean("ok", false);
            runOnUiThread(() -> status(ok ? "已触发「" + label + "」，约数秒后可在电视后台任务面板查看结果"
                    : "触发失败：" + json.optString("error", "未知原因")));
        } catch (Exception e) {
            Log.w(TAG, "trigger task failed", e);
            status("触发失败：" + e.getMessage());
        }
    }

    private void loadTasks() {
        try {
            JSONObject json = new JSONObject(request("GET", "api/tasks", null));
            JSONArray arr = json.optJSONArray("tasks");
            StringBuilder sb = new StringBuilder();
            if (arr != null) {
                for (int i = arr.length() - 1; i >= 0; i--) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    sb.append(item.optString("time", "")).append(" · ")
                            .append(item.optString("name", "")).append(" · ")
                            .append("ok".equals(item.optString("status")) ? "完成" : "失败")
                            .append("：").append(item.optString("message", "")).append('\n');
                }
            }
            final String text = sb.length() == 0 ? "电视上还没有后台任务记录" : sb.toString().trim();
            runOnUiThread(() -> {
                status("已读取后台任务记录");
                line(text);
            });
        } catch (Exception e) {
            Log.w(TAG, "load tasks failed", e);
            status("读取失败：" + e.getMessage());
        }
    }

    private String request(String method, String path, String form) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(baseUrl + path).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(15000);
        if (form != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(form.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        byte[] bytes = in == null ? new byte[0] : readAll(in);
        conn.disconnect();
        String body = new String(bytes, StandardCharsets.UTF_8);
        if (code != 200) throw new IOException("电视管理页返回 HTTP " + code + " " + body);
        return body;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
