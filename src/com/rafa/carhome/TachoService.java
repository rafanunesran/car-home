package com.rafa.carhome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import java.util.HashMap;
import java.util.Map;

/**
 * 10.0: mantem o tacografo gravando com o Car Home fora da tela (outro app na frente, menu de apps...).
 * Enquanto a tela do Car Home le o OBD2, ela mesma alimenta o tacografo e este servico so espera.
 * Fora dela: na conexao direta segura a conexao com o adaptador (o laco do ObdDirect grava); no Torque
 * Pro le velocidade e rotacao a cada 2 s.
 */
public class TachoService extends Service {
    static volatile boolean running;
    private HandlerThread thread;
    private Handler bg;
    private final TorqueClient torque = new TorqueClient();
    private final Map<String, String> resolved = new HashMap<>();
    private boolean obdHeld;

    static void sync(Context c) {
        Intent s = new Intent(c, TachoService.class);
        try { if (Tacho.enabled(c)) c.startForegroundService(s); else c.stopService(s); } catch (Exception ignored) {}
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("tacho", "Tacógrafo", NotificationManager.IMPORTANCE_MIN));
        startForeground(4, new Notification.Builder(this, "tacho")
            .setContentTitle("Car Home").setContentText("Tacógrafo gravando")
            .setSmallIcon(R.drawable.ic_launcher).build());
        running = true;
        thread = new HandlerThread("carhome-tacho");
        thread.start();
        bg = new Handler(thread.getLooper());
        bg.post(tick);
    }

    @Override public int onStartCommand(Intent i, int f, int id) { return START_STICKY; }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try { step(); } catch (Throwable ignored) {}
            bg.postDelayed(this, 2000);
        }
    };

    private void step() {
        Context c = this;
        if (!Tacho.enabled(c)) { stopSelf(); return; }
        boolean direct = Prefs.direct(c);
        // conexao direta: segurar a conexao faz o laco do ObdDirect continuar lendo (e gravando) sem a tela
        if (direct && !obdHeld) { ObdDirect.get(c).acquire(); obdHeld = true; }
        else if (!direct && obdHeld) { ObdDirect.get(c).release(); obdHeld = false; }
        if (direct) return;
        torque.bind(c);
        // a tela do Car Home esta lendo: ela ja alimenta o tacografo
        if (Bars.active > 0 || System.currentTimeMillis() - Tacho.lastFeed() < 3000) return;
        if (!torque.isBound() || !torque.isConnectedToEcu()) { Tacho.feed(c, Float.NaN, Float.NaN); return; }
        float[] v = torque.values(new String[] {resolve("0d"), resolve("0c")});
        if (v == null || v.length < 2) return;
        Tacho.feed(c, v[0], v[1]);
        Manut.feedSpeed(c, v[0]); // o km tambem continua contando
    }

    /** ID do Torque para um PID padrao (mesma busca da tela). */
    private String resolve(String hex) {
        String r = resolved.get(hex);
        if (r != null) return r;
        String[] all = torque.listAllPids();
        if (all == null || all.length == 0) return hex;
        r = hex;
        for (String s : all) {
            String head = s.split(",")[0].trim();
            if (head.equalsIgnoreCase(hex) || head.equalsIgnoreCase("01" + hex)) { r = s; break; }
        }
        resolved.put(hex, r);
        return r;
    }

    @Override public void onDestroy() {
        super.onDestroy();
        running = false;
        if (bg != null) bg.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        torque.unbind(this);
        if (obdHeld) { ObdDirect.get(this).release(); obdHeld = false; }
    }
}
