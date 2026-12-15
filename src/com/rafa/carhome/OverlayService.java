package com.rafa.carhome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/** Modo "barras flutuantes": as faixas de cima e de baixo ficam por cima do Waze em tela cheia. */
public class OverlayService extends Service implements Bars.Actions {
    private static OverlayService instance;
    private Bars bars;
    private View top, bottom;

    static void restartObd() {
        if (instance != null && instance.bars != null) instance.bars.restart();
    }

    static void refresh() {
        if (instance != null && instance.bars != null) {
            instance.bars.rebuildGauges();
            instance.bars.refreshWeather();
        }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("bars", "Barras flutuantes", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, "bars")
            .setContentTitle("Car Home")
            .setContentText("Barras flutuantes ativas")
            .setSmallIcon(R.drawable.ic_launcher)
            .build();
        startForeground(1, n);
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        instance = this;
        bars = new Bars(this, this);
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        int h = getResources().getDisplayMetrics().heightPixels;
        int bandH = Math.max(Ui.dp(this, 64), h / 10);
        top = bars.top();
        bottom = bars.bottom();
        wm.addView(top, params(bandH, Gravity.TOP));
        wm.addView(bottom, params(bandH, Gravity.BOTTOM));
        bars.start();
    }

    private WindowManager.LayoutParams params(int height, int gravity) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT);
        p.gravity = gravity;
        return p;
    }

    @Override public int onStartCommand(Intent i, int f, int id) { return START_STICKY; }

    @Override public void onDestroy() {
        super.onDestroy();
        instance = null;
        if (bars != null) bars.destroy();
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        try { if (top != null) wm.removeView(top); } catch (Exception ignored) {}
        try { if (bottom != null) wm.removeView(bottom); } catch (Exception ignored) {}
    }

    // As acoes com dialogo abrem a tela inicial.
    private void home(String action) {
        Intent i = new Intent(this, HomeActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtra(HomeActivity.EXTRA_ACTION, action);
        startActivity(i);
    }
    @Override public void configureGauges() { home("gauges"); }
    @Override public void gaugeMenu(int index) { home("gauge:" + index); }
    @Override public void choosePlaylist() { home("playlist"); }
    @Override public void requestLocation() { home("location"); }
    @Override public void allowMusic() { home("music"); }
    @Override public void openTank() { home("tank"); }
    @Override public void openMenu() { home("menu"); }
    @Override public void openWeather() { home("tempo"); }
    @Override public void openApps() {
        Intent i = new Intent(this, AppsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }
}
