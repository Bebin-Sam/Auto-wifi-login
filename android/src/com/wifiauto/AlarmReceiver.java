package com.wifiauto;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/**
 * A backstop: even if OPPO/Huawei kills the service, this alarm fires every ~15 min
 * (allowed to run in Doze) and starts it again. It's a one-shot that reschedules itself.
 */
public class AlarmReceiver extends BroadcastReceiver {
    static final String ACTION = "com.wifiauto.ALARM";
    static final long EVERY = 15 * 60 * 1000L;

    static PendingIntent pending(Context c) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(ACTION);
        return PendingIntent.getBroadcast(c, 7, i,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        try {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + EVERY, pending(c));
        } catch (Exception ignored) {}
    }

    static void cancel(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am != null) am.cancel(pending(c));
    }

    @Override public void onReceive(Context c, Intent i) {
        if (new Store(c).enabled()) {
            LoginService.start(c);   // restarts it if killed; a live one just gets a nudge
            schedule(c);             // chain the next alarm
        }
    }
}
