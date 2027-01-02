package com.gathin.tvhome;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 通用音乐会话中心：把各家播放器的 Android MediaSession 统一成一个只读快照 + 几个控制动作。
 *
 * <p>不依赖任何特定播放器 SDK，也不改播放器的播放链路：通过 {@link MediaSessionManager} 读取系统
 * 活跃会话（需要电视已允许本桌面的通知监听 {@link GuardRevival}），通过
 * {@link MediaController.TransportControls} 暂停/继续/切歌，通过 {@code sessionActivity} 或包启动
 * 回到播放器。</p>
 *
 * <p><b>优先适配韵栖</b>：{@code com.lyhifi.yunqi*} 的会话权重最高（含测试包），因为韵栖原生侧
 * 已经把标题、艺术家、专辑、封面 Bitmap、播放状态和 transport actions 镜像进 MediaSession；其他
 * 播放器按通用 metadata 字段自动兼容。两类会话共用同一套接口，没有专用分支。</p>
 */
final class MusicSessionHub {
    private static final String TAG = "TvHome.Music";
    /** 韵栖正式包与测试包的前缀；权重最高。 */
    private static final String YUNQI_PREFIX = "com.lyhifi.yunqi";
    /** 常见音乐播放器的通用加权名单（其余播放器仍可用，只是权重低）。 */
    private static final Set<String> MUSIC_PACKAGES = new HashSet<>(Arrays.asList(
            "com.tencent.qqmusic", "com.netease.cloudmusic", "com.kugou.android",
            "com.kuwo.widget", "com.tencent.qqlive", "com.xiaomi.music",
            "com.android.music", "org.videolan.vlc"));

    static final class Snapshot {
        final String packageName;
        final String label;
        final String title;
        final String artist;
        final String album;
        final Bitmap art;
        final boolean playing;
        final boolean canPause;
        final boolean canPlay;
        final boolean canNext;
        final boolean canPrev;
        /** 同一首歌的状态指纹，用于避免无意义的 UI 重绘。 */
        final String fingerprint;

        Snapshot(String packageName, String label, String title, String artist, String album,
                 Bitmap art, boolean playing, boolean canPause, boolean canPlay,
                 boolean canNext, boolean canPrev) {
            this.packageName = packageName == null ? "" : packageName;
            this.label = label == null ? "" : label;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.album = album == null ? "" : album;
            this.art = art;
            this.playing = playing;
            this.canPause = canPause;
            this.canPlay = canPlay;
            this.canNext = canNext;
            this.canPrev = canPrev;
            this.fingerprint = this.packageName + "|" + this.title + "|" + this.artist + "|"
                    + this.playing + "|" + (art != null ? art.hashCode() : 0);
        }

        boolean hasTrack() {
            return !title.isEmpty() || !artist.isEmpty();
        }
    }

    interface Listener {
        void onMusicSnapshot(Snapshot snap);
    }

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private MediaSessionManager manager;
    private ComponentName listenerComponent;
    private MediaController controller;
    private Snapshot cached;
    private String lastFingerprint = "";
    private boolean running;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            controllers -> refresh();

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            refresh();
            main.postDelayed(this, 2000);
        }
    };

    MusicSessionHub(Context context) {
        this.app = context.getApplicationContext();
        this.listenerComponent = new ComponentName(app, GuardRevival.class);
    }

    static String adapterLabel(String packageName) {
        if (packageName != null && packageName.startsWith(YUNQI_PREFIX)) return "韵栖";
        return "通用媒体";
    }

    static int priority(String packageName) {
        if (packageName == null) return 0;
        if (packageName.startsWith(YUNQI_PREFIX)) return 100;
        if (MUSIC_PACKAGES.contains(packageName)) return 50;
        return 10;
    }

    /** 通知监听是否已授权；未授权时 MediaSessionManager 读不到活跃会话。 */
    static boolean listenerEnabled(Context ctx) {
        try {
            String raw = Settings.Secure.getString(ctx.getContentResolver(),
                    "enabled_notification_listeners");
            if (raw == null || raw.isEmpty()) return false;
            ComponentName target = new ComponentName(ctx, GuardRevival.class);
            String flat = target.flattenToString();
            String shortName = target.flattenToShortString();
            for (String part : raw.split(":")) {
                String item = part.trim();
                if (item.equals(flat) || item.equals(shortName)) return true;
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    /** 供诊断页与设置提示使用；只输出命令本身，不代为执行。 */
    static String enableCommand() {
        return "cmd notification allow_listener " + new ComponentName(
                "com.gathin.tvhome", GuardRevival.class.getName()).flattenToShortString();
    }

    void addListener(Listener listener) {
        if (listener == null || listeners.contains(listener)) return;
        listeners.add(listener);
        if (cached != null) listener.onMusicSnapshot(cached);
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    Snapshot cached() {
        return cached;
    }

    void start() {
        if (running) return;
        running = true;
        manager = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (manager != null) {
            try {
                manager.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, main);
            } catch (RuntimeException e) {
                Log.w(TAG, "cannot listen to active sessions: " + e.getMessage());
            }
        }
        refresh();
        main.postDelayed(poll, 2000);
    }

    boolean isRunning() {
        return running;
    }

    void stop() {
        running = false;
        main.removeCallbacks(poll);
        if (manager != null) {
            try {
                manager.removeOnActiveSessionsChangedListener(sessionsListener);
            } catch (RuntimeException ignored) {
            }
        }
        controller = null;
        cached = null;
        lastFingerprint = "";
    }

    /** 在活跃会话中按「韵栖优先 → 播放中优先 → 权重 → 有标题优先」挑出一个通用会话。 */
    void refresh() {
        if (!running || manager == null) return;
        List<MediaController> sessions;
        try {
            sessions = manager.getActiveSessions(listenerComponent);
        } catch (RuntimeException e) {
            Log.w(TAG, "cannot read active sessions: " + e.getMessage());
            return;
        }
        MediaController best = null;
        int bestScore = Integer.MIN_VALUE;
        if (sessions != null) {
            for (MediaController candidate : sessions) {
                if (candidate == null) continue;
                String pkg = candidate.getPackageName() == null ? "" : candidate.getPackageName();
                MediaMetadata meta = candidate.getMetadata();
                String title = meta == null ? "" : text(meta, MediaMetadata.METADATA_KEY_TITLE);
                String artist = meta == null ? "" : text(meta, MediaMetadata.METADATA_KEY_ARTIST);
                PlaybackState state = candidate.getPlaybackState();
                boolean playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
                int score = priority(pkg) * 10 + (playing ? 5 : 0) + (title.isEmpty() ? 0 : 2)
                        + (artist.isEmpty() ? 0 : 1);
                if (score > bestScore) {
                    bestScore = score;
                    best = candidate;
                }
            }
        }
        controller = best;
        Snapshot snap = snapshot(best);
        String fingerprint = snap == null ? "" : snap.fingerprint;
        if (fingerprint.equals(lastFingerprint)) return;
        lastFingerprint = fingerprint;
        cached = snap;
        for (Listener listener : new ArrayList<>(listeners)) listener.onMusicSnapshot(snap);
    }

    private static Snapshot snapshot(MediaController c) {
        if (c == null) return null;
        String pkg = c.getPackageName() == null ? "" : c.getPackageName();
        MediaMetadata meta = c.getMetadata();
        PlaybackState state = c.getPlaybackState();
        String title = meta == null ? "" : text(meta, MediaMetadata.METADATA_KEY_TITLE);
        String artist = meta == null ? "" : text(meta, MediaMetadata.METADATA_KEY_ARTIST);
        String album = meta == null ? "" : text(meta, MediaMetadata.METADATA_KEY_ALBUM);
        Bitmap art = meta == null ? null : meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art == null && meta != null) {
            art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        }
        boolean playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        long actions = state == null ? 0 : state.getActions();
        return new Snapshot(pkg, adapterLabel(pkg), title, artist, album, art, playing,
                (actions & PlaybackState.ACTION_PAUSE) != 0,
                (actions & PlaybackState.ACTION_PLAY) != 0,
                (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0,
                (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0);
    }

    private static String text(MediaMetadata meta, String key) {
        CharSequence value = meta.getText(key);
        return value == null ? "" : value.toString().trim();
    }

    /** 短按灵动岛：回到当前播放器的界面（韵栖优先用 sessionActivity，兜底用包启动）。 */
    boolean open() {
        MediaController c = controller;
        String pkg = c != null ? c.getPackageName() : (cached != null ? cached.packageName : "");
        if (c != null) {
            PendingIntent pi = c.getSessionActivity();
            if (pi != null) {
                try {
                    pi.send();
                    return true;
                } catch (PendingIntent.CanceledException | RuntimeException ignored) {
                }
            }
        }
        if (pkg.isEmpty()) return false;
        try {
            Intent launch = app.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) return false;
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(launch);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    void toggle() {
        MediaController c = controller;
        if (c == null) return;
        boolean playing = cached != null && cached.playing;
        if (playing && c.getPlaybackState() != null
                && (c.getPlaybackState().getActions() & PlaybackState.ACTION_PAUSE) != 0) {
            c.getTransportControls().pause();
        } else {
            c.getTransportControls().play();
        }
        refresh();
    }

    void next() {
        if (controller != null) controller.getTransportControls().skipToNext();
        refresh();
    }

    void previous() {
        if (controller != null) controller.getTransportControls().skipToPrevious();
        refresh();
    }
}
