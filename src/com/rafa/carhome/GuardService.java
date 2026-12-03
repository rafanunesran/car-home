package com.rafa.carhome;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Substitui a Acessibilidade (que a central apaga ao reiniciar): com "Acesso ao uso" o Car Home sabe qual
 * app veio para a frente e, com "Sobrepor a outros apps", pode se abrir por cima. So reage a tela de fabrica
 * da ADAK; o menu de apps e os outros apps continuam abrindo normalmente.
 */
public class GuardService extends Service {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Set<String> homes = new HashSet<>();
    private long since;
    private long lastJump;

    static boolean usageAllowed(Context c) {
        try {
            AppOpsManager ops = (AppOpsManager) c.getSystemService(APP_OPS_SERVICE);
            return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) { return false; }
    }

    /** Pronto para funcionar sem a Acessibilidade. */
    static boolean ready(Context c) { return usageAllowed(c) && Settings.canDrawOverlays(c); }

    static void sync(Context c) {
        Intent s = new Intent(c, GuardService.class);
        boolean want = Prefs.get(c).getBoolean("home_guard", true) && ready(c);
        try { if (want) c.startForegroundService(s); else c.stopService(s); } catch (Exception ignored) {}
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("guard", "Manter o Car Home", NotificationManager.IMPORTANCE_MIN));
        startForeground(3, new Notification.Builder(this, "guard")
            .setContentTitle("Car Home").setContentText("Mantendo o Car Home como tela inicial")
            .setSmallIcon(R.drawable.ic_launcher).build());
        refreshHomes();
        since = System.currentTimeMillis() - 1500;
        h.post(tick);
    }

    private void refreshHomes() {
        homes.clear();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> l = getPackageManager().queryIntentActivities(i, PackageManager.MATCH_ALL);
        for (ResolveInfo r : l) homes.add(r.activityInfo.packageName);
        homes.remove(getPackageName());
        homes.remove("com.android.settings");
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            check();
            h.postDelayed(this, 700);
        }
    };

    private void check() {
        if (!usageAllowed(this)) return;
        long now = System.currentTimeMillis();
        String top = null;
        try {
            UsageStatsManager um = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
            UsageEvents ev = um.queryEvents(since, now);
            UsageEvents.Event e = new UsageEvents.Event();
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                if (e.getEventType() == 1 /* ACTIVITY_RESUMED / MOVE_TO_FOREGROUND */) top = e.getPackageName();
            }
        } catch (Exception ignored) {}
        since = now - 200;
        if (top == null) return;
        HomeGuard.remember(this, top);
        if (homes.contains(top) || HomeGuard.blocked(this).contains(top)) jump();
    }

    private void jump() {
        if (!Prefs.get(this).getBoolean("home_guard", true)) return;
        long now = System.currentTimeMillis();
        if (now - lastJump < 800) return;
        lastJump = now;
        try {
            startActivity(new Intent(this, HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (Exception ignored) {}
    }

    @Override public int onStartCommand(Intent i, int f, int id) { return START_STICKY; }

    @Override public void onDestroy() { h.removeCallbacks(tick); super.onDestroy(); }
}
