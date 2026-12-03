package com.rafa.carhome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Barra de baixo do Car Home desenhada "por cima" (Sobrepor outros apps), no mesmo lugar onde ficava a
 * barra da ADAK (com.nwd.statusbarbottom). Fica visivel em qualquer app: inicio, voltar, apps e volume.
 */
public class DockService extends Service {
    private View bar;

    static boolean wanted(Context c) {
        return Prefs.get(c).getBoolean("dock", false) && Settings.canDrawOverlays(c);
    }

    static void sync(Context c) {
        Intent s = new Intent(c, DockService.class);
        try { if (wanted(c)) c.startForegroundService(s); else c.stopService(s); } catch (Exception ignored) {}
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("dock", "Barra de baixo", NotificationManager.IMPORTANCE_MIN));
        startForeground(2, new Notification.Builder(this, "dock")
            .setContentTitle("Car Home").setContentText("Barra de baixo ativa")
            .setSmallIcon(R.drawable.ic_launcher).build());
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        int h = height();
        bar = build(h);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE);
        p.gravity = Gravity.BOTTOM;
        if (Build.VERSION.SDK_INT >= 30) {
            p.setFitInsetsTypes(0);
            p.layoutInDisplayCutoutMode = 3; // ALWAYS
        }
        try { ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(bar, p); }
        catch (Exception e) { bar = null; stopSelf(); }
    }

    /** Altura da faixa que o Android ainda reserva embaixo (medida pelo Car Home); senao, um padrao. */
    private int height() {
        int h = Prefs.get(this).getInt("dock_h", 0);
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                android.view.WindowInsets in = wm.getMaximumWindowMetrics().getWindowInsets();
                int nb = in.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                if (nb > h) h = nb;
            } catch (Throwable ignored) {}
        }
        if (h < Ui.dp(this, 40)) h = Ui.dp(this, 72);
        return h;
    }

    private View build(int h) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundColor(0xFF0A0E13);
        int pad = Ui.dp(this, 6);
        row.setPadding(pad, pad, pad, pad);
        add(row, "⌂", new Runnable() { public void run() { goHome(); } });
        add(row, "↩", new Runnable() { public void run() {
            if (!HomeGuard.back()) Toast.makeText(DockService.this, "Ative o Car Home na Acessibilidade para o voltar funcionar", Toast.LENGTH_SHORT).show(); } });
        add(row, "▦", new Runnable() { public void run() {
            start(new Intent(DockService.this, AppsActivity.class)); } });
        add(row, "🔉", new Runnable() { public void run() { volume(-1); } });
        add(row, "🔊", new Runnable() { public void run() { volume(1); } });
        return row;
    }

    private void add(LinearLayout row, String glyph, final Runnable r) {
        TextView b = Ui.button(this, glyph, Ui.CARD_2, Ui.TEXT);
        b.setTextSize(24);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.leftMargin = lp.rightMargin = Ui.dp(this, 4);
        row.addView(b, lp);
    }

    private void goHome() {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(getPackageName());
        start(i);
    }

    private void start(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); } catch (Exception ignored) {}
    }

    private void volume(int dir) {
        try {
            ((AudioManager) getSystemService(AUDIO_SERVICE)).adjustStreamVolume(AudioManager.STREAM_MUSIC,
                dir > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
        } catch (Exception ignored) {}
    }

    @Override public int onStartCommand(Intent i, int f, int id) { return START_STICKY; }

    @Override public void onDestroy() {
        super.onDestroy();
        try { if (bar != null) ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(bar); } catch (Exception ignored) {}
    }
}
