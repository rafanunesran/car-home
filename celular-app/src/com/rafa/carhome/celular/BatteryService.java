package com.rafa.carhome.celular;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

/**
 * Enquanto o celular esta conectado no Bluetooth do carro: manda a bateria para a central quando
 * o nivel ou o carregador mudam, e a cada 1 minuto (a central esconde se ficar 3 min sem noticia).
 */
public class BatteryService extends Service {
    static final String CH = "carro", STOP = "stop";
    static final long BEAT = 60000L;
    static volatile boolean running;

    private HandlerThread th;
    private Handler bg;
    private int lastLvl = -2;
    private boolean lastChg;

    static void start(Context c) {
        Intent i = new Intent(c, BatteryService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    static void stop(Context c) {
        if (!running) return;
        try { c.startService(new Intent(c, BatteryService.class).setAction(STOP)); } catch (Exception ignored) {}
    }

    private final BroadcastReceiver batt = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int[] b = PhoneLink.battery(c);
            if (b[0] != lastLvl || (b[1] == 1) != lastChg) sendSoon();
        }
    };

    private final Runnable beat = new Runnable() {
        @Override public void run() { sendNow(true); bg.postDelayed(this, BEAT); }
    };

    private void sendSoon() {
        bg.removeCallbacks(beat);
        bg.post(beat);
    }

    private void sendNow(boolean connected) {
        int[] b = PhoneLink.battery(this);
        lastLvl = b[0];
        lastChg = b[1] == 1;
        try { PhoneLink.send(this, connected); } catch (Exception ignored) {}
    }

    @Override public void onCreate() {
        super.onCreate();
        th = new HandlerThread("carhome-bateria");
        th.start();
        bg = new Handler(th.getLooper());
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && STOP.equals(i.getAction())) {
            if (!running) { stopSelf(); return START_NOT_STICKY; }
            running = false;
            bg.removeCallbacks(beat);
            try { unregisterReceiver(batt); } catch (Exception ignored) {}
            bg.post(new Runnable() { @Override public void run() {
                sendNow(false);
                stopForeground(true);
                stopSelf();
            } });
            return START_NOT_STICKY;
        }
        try {
            Notification n = note();
            if (Build.VERSION.SDK_INT >= 29) startForeground(3, n, 16 /* FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE */);
            else startForeground(3, n);
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        if (!running) {
            running = true;
            registerReceiver(batt, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            sendSoon();
        }
        return START_NOT_STICKY;
    }

    private Notification note() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "Conectado ao carro", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
            b = new Notification.Builder(this, CH);
        } else b = new Notification.Builder(this);
        PendingIntent open = PendingIntent.getActivity(this, 3, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return b.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Conectado ao carro")
            .setContentText("Mostrando a bateria do celular na central")
            .setContentIntent(open).setOngoing(true).build();
    }

    @Override public void onDestroy() {
        running = false;
        try { unregisterReceiver(batt); } catch (Exception ignored) {}
        if (bg != null) bg.removeCallbacksAndMessages(null);
        if (th != null) th.quitSafely();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
