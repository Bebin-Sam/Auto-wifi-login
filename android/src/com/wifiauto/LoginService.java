package com.wifiauto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Runs in the background, checks the Wi-Fi every 30 s and signs back in when the portal logs you out. */
public class LoginService extends Service {
    static final String CH = "status";
    static final String ACTION_NOW = "com.wifiauto.NOW";
    static final long INTERVAL = 30_000;

    private HandlerThread thread;
    private Handler h;
    private ConnectivityManager cm;
    private volatile Network wifi;
    private ConnectivityManager.NetworkCallback cb;
    private Store store;
    private int failStreak = 0;
    private long lastOnlineLog = 0;

    static void start(Context c) {
        Intent i = new Intent(c, LoginService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    static void checkNow(Context c) {
        Intent i = new Intent(c, LoginService.class).setAction(ACTION_NOW);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    @Override public void onCreate() {
        super.onCreate();
        store = new Store(this);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "Wi-Fi login status", NotificationManager.IMPORTANCE_LOW));
        goForeground("Starting…");
        thread = new HandlerThread("wifi-login");
        thread.start();
        h = new Handler(thread.getLooper());
        cm = getSystemService(ConnectivityManager.class);
        cb = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) { wifi = n; kick(2000); }
            @Override public void onLost(Network n) { if (n.equals(wifi)) wifi = null; update("Wi-Fi off — waiting"); }
            @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities nc) {
                wifi = n;
                // Android itself noticed the login page: sign in right away.
                if (nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) kick(500);
            }
        };
        cm.registerNetworkCallback(new NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), cb);
        AlarmReceiver.schedule(this);   // watchdog: restarts us if the phone kills the service
        h.post(loop);
    }

    /** When the network callback hasn't handed us a Wi-Fi network yet, find one directly. */
    private Network findWifi() {
        try {
            for (Network net : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(net);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return net;
            }
        } catch (Exception ignored) {}
        return null;
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        goForeground(store.status());
        if (i != null && ACTION_NOW.equals(i.getAction())) kick(0);
        return START_STICKY;
    }

    private void kick(long delay) {
        h.removeCallbacks(loop);
        h.postDelayed(loop, delay);
    }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            long next = INTERVAL;
            PowerManager.WakeLock wl = ((PowerManager) getSystemService(POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wifiauto:check");
            wl.acquire(60_000);
            try {
                Network w = wifi;
                if (w == null) w = findWifi();
                final Network n = w;
                if (n == null) { update("Wi-Fi off — waiting"); }
                else {
                    PortalLogin p = new PortalLogin(new PortalLogin.Opener() {
                        public HttpURLConnection open(URL u) throws java.io.IOException {
                            return (HttpURLConnection) n.openConnection(u); // always over Wi-Fi, never mobile data
                        }
                    }, new PortalLogin.Log() { public void log(String s) { store.log(s); } });
                    int r = p.checkAndLogin(store.user(), store.pass(), store.portal());
                    String t = new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
                    switch (r) {
                        case PortalLogin.ONLINE:
                            failStreak = 0; update("Connected · checked " + t);
                            long now = System.currentTimeMillis();
                            if (now - lastOnlineLog > 30 * 60_000) { store.log("Online, checked " + t); lastOnlineLog = now; }
                            break;
                        case PortalLogin.SIGNED_IN: failStreak = 0; update("Signed back in at " + t); break;
                        case PortalLogin.NO_NETWORK: update("Wi-Fi not reachable · " + t); break;
                        default:
                            failStreak++;
                            update("Couldn't sign in (" + t + "): " + p.lastMessage);
                            if (failStreak >= 3) next = 5 * 60_000; // don't hammer the portal (wrong password, etc.)
                    }
                }
            } catch (Throwable e) {
                store.log("Error: " + e);
            } finally {
                if (wl.isHeld()) wl.release();
                h.postDelayed(this, next);
            }
        }
    };

    private void update(String s) {
        store.setStatus(s);
        getSystemService(NotificationManager.class).notify(1, build(s));
        sendBroadcast(new Intent("com.wifiauto.UPDATE").setPackage(getPackageName()));
    }

    private Notification build(String text) {
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("WiFi Auto Login is on")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .build();
    }

    private void goForeground(String s) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, build(s), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(1, build(s));
    }

    @Override public void onDestroy() {
        try { cm.unregisterNetworkCallback(cb); } catch (Exception ignored) {}
        if (h != null) h.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        store.setStatus("Not running");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
