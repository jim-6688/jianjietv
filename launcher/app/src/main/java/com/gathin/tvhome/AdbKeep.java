package com.gathin.tvhome;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

/**
 * Keeps network ADB enabled on China-market TVs whose firmware turns adb_enabled off at boot.
 *
 * GuardRevival (notification listener) is re-bound by the system after a force stop and at boot,
 * so this observer survives the firmware's own launcher restarts. It only writes adb_enabled=1
 * when the value is 0; no notification content is ever read.
 */
final class AdbKeep {
    private static final String TAG = "AdbKeep";
    private static ContentObserver observer;

    private AdbKeep() { }

    static void start(Context context) {
        ContentResolver cr = context.getContentResolver();
        ensure(cr);
        if (observer != null) return;
        observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                ensure(cr);
            }
        };
        try {
            cr.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), false, observer);
        } catch (RuntimeException ignored) {
            observer = null;
        }
    }

    private static void ensure(ContentResolver cr) {
        try {
            if (Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 0) {
                Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1);
            }
        } catch (RuntimeException ignored) {
        }
    }
}
