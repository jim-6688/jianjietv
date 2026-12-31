package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * 把桌面选中的配置地址同步到 TVBox 的「设置 → 配置地址」。
 *
 * <p>TVBox 没有导出的配置 Intent/广播，本地 HTTP 服务的 {@code do=api} 只改自定义 api_url、
 * 不改「配置地址」，非 root 下桌面也写不了它的私有 SharedPreferences，所以只能走它自己的设置页。
 * 由独立的 {@link TvBoxSyncService} 完成点击与填表（不接管遥控器按键）；
 * {@code ACTION_SET_TEXT} 直接设文本，绕开中文输入法把 URL 转成中文标点/拼音的问题。
 */
final class TvBoxConfigSync {

    private static final String TAG = "TvBoxSync";
    private static final String TVBOX_PACKAGE = "com.github.tvbox.osc";
    private static final String LABEL_SETTINGS = "设置";
    private static final String LABEL_CONFIG = "配置地址";
    private static final String ID_SUBMIT = TVBOX_PACKAGE + ":id/inputSubmit";
    private static final long STEP_INTERVAL_MS = 400L;
    private static final long TIMEOUT_MS = 30000L;

    interface Callback {
        void onDone(boolean ok, String message);
    }

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static AccessibilityService bound;
    private static Runnable pending;
    private static long token;

    private TvBoxConfigSync() {
    }

    /** TvBoxSyncService 绑定/解绑时登记，解绑会取消进行中的同步。 */
    static void setService(AccessibilityService service) {
        bound = service;
        if (service == null) cancel();
    }

    static boolean isAvailable() {
        return bound != null;
    }

    private static void cancel() {
        if (pending != null) {
            HANDLER.removeCallbacks(pending);
            pending = null;
        }
        token++;
    }

    /** 启动 TVBox 并自动把 url 填入它的配置地址；回调在主线程。 */
    static void request(Context ctx, String url, Callback cb) {
        cancel();
        long my = token;
        PackageManager pm = ctx.getPackageManager();
        Intent launch = pm.getLeanbackLaunchIntentForPackage(TVBOX_PACKAGE);
        if (launch == null) launch = pm.getLaunchIntentForPackage(TVBOX_PACKAGE);
        if (launch == null) {
            cb.onDone(false, "TVBox 未安装");
            return;
        }
        if (bound == null) {
            cb.onDone(false, "TVBox 源同步服务未启用");
            return;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(launch);
        } catch (RuntimeException e) {
            cb.onDone(false, "无法启动 TVBox");
            return;
        }

        final long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        // 0=首页找「设置」，1=设置页找「配置地址」，2=弹窗填 URL，3=点「确定」
        final int[] stage = {0};
        final int[] stalls = {0};
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (my != token || bound == null) return;
                if (System.currentTimeMillis() > deadline) {
                    pending = null;
                    Log.w(TAG, "timeout at stage " + stage[0]);
                    cb.onDone(false, "TVBox 配置页操作超时");
                    return;
                }
                AccessibilityNodeInfo root = bound.getRootInActiveWindow();
                if (root == null || !TVBOX_PACKAGE.equals(String.valueOf(root.getPackageName()))) {
                    recycle(root);
                    pending = this;
                    HANDLER.postDelayed(this, STEP_INTERVAL_MS);
                    return;
                }
                boolean advanced = false;
                switch (stage[0]) {
                    case 0: {
                        AccessibilityNodeInfo node = findExactText(root, LABEL_SETTINGS);
                        if (node != null) {
                            advanced = click(node);
                            recycle(node);
                        }
                        if (advanced) stage[0] = 1;
                        break;
                    }
                    case 1: {
                        AccessibilityNodeInfo node = findExactText(root, LABEL_CONFIG);
                        if (node != null) {
                            advanced = click(node);
                            recycle(node);
                        }
                        if (advanced) stage[0] = 2;
                        break;
                    }
                    case 2: {
                        AccessibilityNodeInfo edit = firstEditText(root);
                        if (edit != null) {
                            advanced = setText(edit, url);
                            recycle(edit);
                        }
                        if (advanced) stage[0] = 3;
                        break;
                    }
                    case 3: {
                        List<AccessibilityNodeInfo> ok = root.findAccessibilityNodeInfosByViewId(ID_SUBMIT);
                        if (ok != null && !ok.isEmpty()) {
                            advanced = click(ok.get(0));
                            for (AccessibilityNodeInfo n : ok) recycle(n);
                        }
                        if (advanced) {
                            pending = null;
                            cb.onDone(true, "TVBox 已同步配置地址");
                            return;
                        }
                        break;
                    }
                    default:
                        break;
                }
                if (advanced) Log.d(TAG, "stage " + stage[0] + " -> " + (stage[0] + 1));
                // 长时间卡在某一步（比如界面状态错位）就回到首页重来一次。
                stalls[0] = advanced ? 0 : stalls[0] + 1;
                if (stalls[0] > 30) {
                    stage[0] = 0;
                    stalls[0] = 0;
                }
                recycle(root);
                pending = this;
                HANDLER.postDelayed(this, STEP_INTERVAL_MS);
            }
        };
        Log.d(TAG, "request " + url);
        pending = tick;
        HANDLER.postDelayed(tick, 600L);
    }

    private static AccessibilityNodeInfo findExactText(AccessibilityNodeInfo root, String label) {
        List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByText(label);
        if (found == null) return null;
        AccessibilityNodeInfo match = null;
        for (AccessibilityNodeInfo n : found) {
            CharSequence text = n.getText();
            if (text != null && label.equals(text.toString())) {
                match = n;
                break;
            }
        }
        for (AccessibilityNodeInfo n : found) {
            if (n != match) recycle(n);
        }
        return match;
    }

    /** 配置弹窗里有两个 EditText（点播在上、直播在下），取最上面那个。 */
    private static AccessibilityNodeInfo firstEditText(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> edits = new ArrayList<>();
        collectEdits(root, edits);
        AccessibilityNodeInfo best = null;
        int bestTop = Integer.MAX_VALUE;
        for (AccessibilityNodeInfo n : edits) {
            android.graphics.Rect r = new android.graphics.Rect();
            n.getBoundsInScreen(r);
            if (r.top < bestTop) {
                best = n;
                bestTop = r.top;
            }
        }
        for (AccessibilityNodeInfo n : edits) {
            if (n != best) recycle(n);
        }
        return best;
    }

    private static void collectEdits(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> out) {
        if (node == null) return;
        if ("android.widget.EditText".equals(String.valueOf(node.getClassName())) && node.isEditable()) {
            out.add(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectEdits(node.getChild(i), out);
        }
    }

    private static boolean setText(AccessibilityNodeInfo edit, String url) {
        edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, url);
        boolean ok = edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        CharSequence got = edit.getText();
        return ok && got != null && url.equals(got.toString());
    }

    private static boolean click(AccessibilityNodeInfo node) {
        if (node == null) return false;
        if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        AccessibilityNodeInfo parent = node.getParent();
        if (parent == null) return false;
        boolean ok = parent.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        recycle(parent);
        return ok;
    }

    private static AccessibilityNodeInfo recycle(AccessibilityNodeInfo node) {
        if (node != null) {
            try {
                node.recycle();
            } catch (Exception ignored) {
                // 已经回收过
            }
        }
        return null;
    }
}
