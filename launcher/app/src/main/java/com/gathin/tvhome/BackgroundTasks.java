package com.gathin.tvhome;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 电视端后台任务面板的统一入口：天气刷新、壁纸补新、聚合源生成、检查更新。
 * 全部在后台线程执行，结果落到 {@link TaskLog}，回调到主线程；不做自动安装或破坏性操作。
 */
final class BackgroundTasks {

    interface Callback {
        void onDone(boolean ok, String message);
    }

    private static final AtomicBoolean running = new AtomicBoolean(false);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private BackgroundTasks() {
    }

    static boolean busy() {
        return running.get();
    }

    static void run(Context ctx, String id, Callback cb) {
        if (!TaskLog.known(id)) {
            finish(ctx, id, false, "未知任务", cb);
            return;
        }
        if (!running.compareAndSet(false, true)) {
            finish(ctx, id, false, "已有任务正在执行，请稍候", cb);
            return;
        }
        Context app = ctx.getApplicationContext();
        new Thread(() -> execute(app, id, cb), "tvhome-task-" + id).start();
    }

    private static void execute(Context app, String id, Callback cb) {
        try {
            switch (id) {
                case "weather": {
                    HomeWeather.Report r = HomeWeather.fetch(app);
                    if (r == null) finish(app, id, false, "天气刷新失败，已保留上次数据", cb);
                    else finish(app, id, true, r.city + " " + r.condition + " " + r.temp + "°（更新 " + r.updated + "）", cb);
                    break;
                }
                case "wallpaper": {
                    Config cfg = Config.load(app);
                    int before = WallpaperStills.files(app).size();
                    final int[] after = {before};
                    final boolean[] done = {false};
                    WallpaperStills.fetchIfNeeded(app, cfg.wallpaperStillsManifest, () -> {
                        after[0] = WallpaperStills.files(app).size();
                        done[0] = true;
                    });
                    long until = System.currentTimeMillis() + 20_000;
                    while (!done[0] && System.currentTimeMillis() < until) {
                        try {
                            Thread.sleep(100);
                        } catch (InterruptedException e) {
                            break;
                        }
                    }
                    int added = Math.max(0, after[0] - before);
                    String msg = added > 0 ? "已补新 " + added + " 张，本地共 " + after[0] + " 张"
                            : "按获取间隔节流，本地共 " + after[0] + " 张，本次无需补新";
                    finish(app, id, true, msg, cb);
                    break;
                }
                case "agg": {
                    FilmSourceAggregator.Report r = FilmSourceAggregator.regenerate(app);
                    finish(app, id, r.error == null, r.summary(), cb);
                    break;
                }
                case "update": {
                    UpdateChecker.check(app, (newer, message, url) ->
                            finish(app, id, true, message == null ? "" : message.replace('\n', ' '), cb));
                    break;
                }
                default:
                    finish(app, id, false, "未知任务", cb);
            }
        } catch (Exception e) {
            finish(app, id, false, "执行异常：" + e.getMessage(), cb);
        }
    }

    private static void finish(Context ctx, String id, boolean ok, String message, Callback cb) {
        running.set(false);
        TaskLog.record(ctx, id, ok ? "ok" : "error", message);
        if (cb != null) {
            MAIN.post(() -> cb.onDone(ok, message));
        }
    }
}
