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
        instance = this;
        Volume.watch(this);
        refreshHomes();
        since = System.currentTimeMillis() - 1500;
        h.post(tick);
        // 8.4: se a central tirar a Acessibilidade enquanto o vigia roda, poe de volta na hora
        try {
            getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, a11yWatch);
        } catch (Exception ignored) {}
        A11yKeeper.ensure(this, "vigia ligou");
        log("vigia ligado; telas de fabrica: " + homes + " " + HomeGuard.blocked(this));
    }

    private void refreshHomes() {
        homes.clear();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> l = getPackageManager().queryIntentActivities(i, PackageManager.MATCH_ALL);
        for (ResolveInfo r : l) homes.add(r.activityInfo.packageName);
        homes.remove(getPackageName());
        homes.remove("com.android.settings");
        homes.remove(HomeGuard.recentsPkg());
    }

    private final android.database.ContentObserver a11yWatch = new android.database.ContentObserver(h) {
        @Override public void onChange(boolean self) {
            h.postDelayed(new Runnable() { @Override public void run() { A11yKeeper.ensure(GuardService.this, "foi desligada"); } }, 1000);
        }
    };
    private int ticks;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (++ticks % 40 == 0) A11yKeeper.ensure(GuardService.this, "conferencia"); // ~30 s
            check();
            h.postDelayed(this, 700);
        }
    };

    private String curTop;
    private long lastEventTs;
    private int tries;

    private void check() {
        if (!usageAllowed(this)) return;
        // 9.8: com a tela apagada (carro desligado) nao ha tela da ADAK para tirar da frente
        try { if (!((android.os.PowerManager) getSystemService(POWER_SERVICE)).isInteractive()) return; } catch (Exception ignored) {}
        long now = System.currentTimeMillis();
        String top = null;
        try {
            UsageStatsManager um = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
            // janela larga (eventos podem chegar atrasados); so processa os que ainda nao vimos
            UsageEvents ev = um.queryEvents(Math.max(since, now - 10000), now + 1000);
            UsageEvents.Event e = new UsageEvents.Event();
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                if (e.getEventType() == 1 /* ACTIVITY_RESUMED */ && e.getTimeStamp() > lastEventTs) {
                    top = e.getPackageName();
                    lastEventTs = e.getTimeStamp();
                }
            }
        } catch (Exception ex) { log("erro ao ler uso: " + ex); }
        since = now - 3000;
        if (top != null && !top.equals(curTop)) {
            curTop = top;
            tries = 0;
            HomeGuard.remember(this, top);
            log("na frente: " + top + (isFactory(top) ? "  (tela da ADAK)" : ""));
        }
        if (curTop == null) return;
        if (isFactory(curTop) && Volume.busy()) return; // 9.8: mexendo no volume: espera o painel fechar
        if (isFactory(curTop)) {
            // continua tentando enquanto a tela da ADAK estiver na frente (ate ~20 s)
            if (tries < 12 && now - lastJump > 1500) { tries++; showCover(); jump(); }
        } else hideCover(); // menu de apps, Waze, Spotify, Car Home...: a camada sai da frente
    }

    private boolean isFactory(String p) { return homes.contains(p) || HomeGuard.blocked(this).contains(p); }

    /** O Car Home saiu da frente: confere logo em vez de esperar o proximo ciclo. */
    static void poke() {
        final GuardService g = instance;
        if (g == null) return;
        g.h.postDelayed(new Runnable() { @Override public void run() { g.check(); } }, 300);
        g.h.postDelayed(new Runnable() { @Override public void run() { g.check(); } }, 1000);
    }

    static boolean running() { return instance != null; }

    // ---------------------------------------------------------------- registro para diagnostico

    private static final java.util.LinkedList<String> LOG = new java.util.LinkedList<>();

    static void log(Context c, String m) {
        String line = new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date()) + "  " + m;
        synchronized (LOG) {
            if (LOG.isEmpty()) for (String x : Prefs.get(c).getString("guard_log", "").split("\n")) if (!x.isEmpty()) LOG.add(x);
            LOG.addLast(line);
            while (LOG.size() > 40) LOG.removeFirst();
            StringBuilder b = new StringBuilder();
            for (String x : LOG) b.append(x).append('\n');
            Prefs.get(c).edit().putString("guard_log", b.toString()).apply();
        }
    }

    private void log(String m) { log(this, m); }

    static String logText(Context c) {
        synchronized (LOG) {
            if (LOG.isEmpty()) return Prefs.get(c).getString("guard_log", "");
            StringBuilder b = new StringBuilder();
            for (String x : LOG) b.append(x).append('\n');
            return b.toString();
        }
    }

    // ---------------------------------------------------------------- camada por cima da tela da ADAK

    private static GuardService instance;
    private android.view.View cover;

    /** Chamado pelo Car Home quando ele aparece: tira a camada. */
    static void coverOff() {
        final GuardService g = instance;
        if (g != null) { g.tries = 99; }
        if (g != null) g.h.post(new Runnable() { @Override public void run() { g.hideCover(); } });
    }

    /** Cobre a tela da ADAK com o Car Home (Sobrepor a outros apps). Com uma janela visivel o Android
     *  tambem deixa o Car Home se abrir por cima; se nao abrir, um toque na camada abre. */
    private void showCover() {
        if (cover != null || !Settings.canDrawOverlays(this)) return;
        android.widget.LinearLayout v = new android.widget.LinearLayout(this);
        v.setOrientation(android.widget.LinearLayout.VERTICAL);
        v.setGravity(android.view.Gravity.CENTER);
        v.setBackgroundColor(0xFF0A0E13);
        android.widget.TextView clock = Ui.text(this, new java.text.SimpleDateFormat("HH:mm").format(new java.util.Date()), 64, Ui.TEXT, true);
        clock.setGravity(android.view.Gravity.CENTER);
        android.widget.TextView hint = Ui.text(this, "Car Home \u2014 toque para abrir", 20, Ui.MUTED, false);
        hint.setGravity(android.view.Gravity.CENTER);
        hint.setPadding(0, Ui.dp(this, 16), 0, 0);
        v.addView(clock);
        v.addView(hint);
        v.setOnClickListener(new android.view.View.OnClickListener() {
            @Override public void onClick(android.view.View x) { lastJump = 0; jump(); }
        });
        android.view.WindowManager.LayoutParams p = new android.view.WindowManager.LayoutParams(
            -1, -1, android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.OPAQUE);
        try { ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).addView(v, p); cover = v; log("camada mostrada"); }
        catch (Exception ex) { log("camada falhou: " + ex); }
        // seguranca: nunca deixa a camada presa por mais de 15 s
        h.postDelayed(new Runnable() { @Override public void run() { hideCover(); } }, 15000);
    }

    private void hideCover() {
        if (cover == null) return;
        try { ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).removeView(cover); } catch (Exception ignored) {}
        cover = null;
    }

    private void jump() {
        if (!Prefs.get(this).getBoolean("home_guard", true)) return;
        long now = System.currentTimeMillis();
        if (now - lastJump < 800) return;
        lastJump = now;
        final Intent i = new Intent(this, HomeActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { startActivity(i); log("abrindo o Car Home (tentativa " + tries + ")"); }
        catch (Exception ex) { log("abrir falhou: " + ex); }
        // de novo logo depois, ja com a camada visivel (o Android libera abrir por cima)
        h.postDelayed(new Runnable() { @Override public void run() {
            if (cover != null) try { startActivity(i); } catch (Exception ignored) {} } }, 400);
    }

    @Override public int onStartCommand(Intent i, int f, int id) { return START_STICKY; }

    @Override public void onDestroy() { log("vigia desligado"); h.removeCallbacks(tick); hideCover();
        try { getContentResolver().unregisterContentObserver(a11yWatch); } catch (Exception ignored) {} instance = null; super.onDestroy(); }
}
