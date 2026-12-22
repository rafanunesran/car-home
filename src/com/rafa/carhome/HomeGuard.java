package com.rafa.carhome;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A central da ADAK abre a tela de fabrica dela ao ligar e no botao Home, mesmo com o Car Home
 * escolhido como tela inicial. Este servico de acessibilidade so olha o nome do app que abriu:
 * se for outra tela inicial, traz o Car Home de volta na hora.
 */
public class HomeGuard extends AccessibilityService {
    private final Set<String> otherHomes = new HashSet<>();
    private long lastJump;

    private static HomeGuard instance;

    /** Botao voltar do Car Home (a barra da ADAK pode estar desativada). */
    static boolean back() {
        HomeGuard g = instance;
        return g != null && g.performGlobalAction(GLOBAL_ACTION_BACK);
    }

    @Override public void onDestroy() { instance = null; h.removeCallbacksAndMessages(null); super.onDestroy(); }

    // ---------------------------------------------------------------- 9.1: le a tela do Waze (em rota? para onde?)
    private final Runnable routeWatch = new Runnable() {
        @Override public void run() {
            h.removeCallbacks(this);
            boolean on = true;
            try {
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
                on = pm == null || pm.isInteractive();
            } catch (Exception ignored) {}
            if (on && (WazeResume.enabled(HomeGuard.this) || Remote.watched())) {
                try {
                    AccessibilityWindowInfo w = wazeWindow();
                    if (w != null) WazeResume.readScreen(HomeGuard.this, w.getRoot());
                } catch (Exception ignored) {}
            }
            h.postDelayed(this, WazeResume.fastPoll() ? 3000 : Remote.watched() ? 5000 : 15000);
        }
    };

    @Override protected void onServiceConnected() {
        instance = this;
        Volume.watch(this);
        Prefs.get(this).edit().putBoolean("a11y_was_on", true).apply(); // 8.4: avisar/religar se a central desligar
        refreshHomes();
        h.postDelayed(routeWatch, 5000);
        // ao ligar a central o servico sobe junto: garante o Car Home na frente
        jumpHome(true);
    }

    private void refreshHomes() {
        otherHomes.clear();
        Intent h = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> l = getPackageManager().queryIntentActivities(h, PackageManager.MATCH_ALL);
        for (ResolveInfo r : l) {
            String p = r.activityInfo.packageName;
            if (!p.equals(getPackageName()) && !p.equals("com.android.settings")) otherHomes.add(p);
        }
        otherHomes.remove("com.android.settings");
        otherHomes.remove(recentsPkg());
    }

    /** App da tela de recentes (Quickstep/launcher3 tambem se declara "tela inicial"): nunca tratar como tela da ADAK. */
    static String recentsPkg() {
        try {
            android.content.res.Resources r = android.content.res.Resources.getSystem();
            int id = r.getIdentifier("config_recentsComponentName", "string", "android");
            if (id != 0) {
                String cn = r.getString(id);
                if (cn != null && cn.contains("/")) return cn.substring(0, cn.indexOf('/'));
            }
        } catch (Exception ignored) {}
        return "com.android.launcher3";
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = e.getPackageName();
        if (pkg == null) return;
        String p = pkg.toString();
        if (otherHomes.isEmpty()) refreshHomes();
        remember(this, p);
        if (otherHomes.contains(p) || blocked(this).contains(p)) {
            // 9.8: painel de volume (e outras janelinhas) da ADAK vem do mesmo app da tela de fabrica,
            // mas nao e uma tela: nao pode trazer o Car Home por cima dele no meio do aperto.
            if (!isActivity(p, e.getClassName())) return;
            if (Volume.busy()) { laterJump(p); return; }
            jumpHome(false);
            return;
        }
        // 8.4: abriu outro app (o Car Home saiu da tela): o Waze do meio sai da frente junto
        if (!ignoreForWaze(p) && isActivity(p, e.getClassName())) hideWazeSoon(700);
    }

    /** 9.8: a janela que apareceu e uma tela (Activity) de verdade? Dialogo, painel de volume, aviso: nao. */
    private boolean isActivity(String pkg, CharSequence cls) {
        if (cls == null || cls.length() == 0) return true;
        String c = cls.toString();
        if (c.startsWith("android.widget.") || c.startsWith("android.view.") || c.startsWith("android.app.Dialog")
            || c.startsWith("android.app.AlertDialog") || c.contains("Dialog") || c.contains("Volume") || c.contains("Toast")
            || c.contains("PopupWindow")) return false;
        try { getPackageManager().getActivityInfo(new ComponentName(pkg, c), 0); return true; }
        catch (PackageManager.NameNotFoundException ex) {
            // classe que nao e Activity desse app (janela de servico, view): nao e uma tela
            try { getPackageManager().getPackageInfo(pkg, 0); return false; } catch (Exception ex2) { return true; }
        } catch (Exception ex) { return true; }
    }

    private String pendingJumpPkg;
    /** Mexeram no volume: espera o painel fechar e so traz o Car Home se a tela da ADAK continuar na frente. */
    private void laterJump(String p) {
        pendingJumpPkg = p;
        h.removeCallbacks(pendingJump);
        h.postDelayed(pendingJump, Volume.remaining());
    }

    private final Runnable pendingJump = new Runnable() {
        @Override public void run() {
            if (Volume.busy()) { h.postDelayed(this, Volume.remaining()); return; }
            if (HomeActivity.shown || pendingJumpPkg == null) return;
            String top = null;
            try {
                AccessibilityNodeInfo r = getRootInActiveWindow();
                if (r != null && r.getPackageName() != null) top = r.getPackageName().toString();
            } catch (Exception ignored) {}
            if (top == null || otherHomes.contains(top) || blocked(HomeGuard.this).contains(top)) jumpHome(false);
        }
    };

    /** 9.8: o Waze ja esta aparecendo na tela? (null = nao da para saber: Acessibilidade desligada) */
    static Boolean wazeOnScreen() {
        HomeGuard g = instance;
        if (g == null) return null;
        try { return g.wazeWindow() != null; } catch (Exception e) { return null; }
    }

    // ---------------------------------------------------------------- 8.4: Waze some junto com o Car Home

    private final Handler h = new Handler(Looper.getMainLooper());
    private int wazeTries;

    private boolean ignoreForWaze(String p) {
        return p.equals(getPackageName()) || p.equals(Prefs.WAZE) || p.equals(Prefs.SPOTIFY)
            || p.equals("com.android.systemui") || p.equals("android") || p.startsWith("com.android.inputmethod")
            || p.contains("keyboard") || p.equals("org.prowl.torque") || p.equals("com.nwd.statusbarbottom");
    }

    /** O Car Home saiu da tela: depois de um instante, se ele nao voltou, tira o Waze (janela do meio) da frente. */
    static void hideWazeSoon(long delay) {
        final HomeGuard g = instance;
        if (g == null) return;
        g.h.removeCallbacks(g.hideWaze);
        g.wazeTries = 0;
        g.h.postDelayed(g.hideWaze, delay);
    }

    static void cancelHideWaze() {
        HomeGuard g = instance;
        if (g != null) g.h.removeCallbacks(g.hideWaze);
    }

    private final Runnable hideWaze = new Runnable() {
        @Override public void run() {
            if (HomeActivity.shown || !Prefs.get(HomeGuard.this).getBoolean("waze_hide_out", true)) return;
            // 9.8: painel de volume na frente nao e "saiu do Car Home": espera ele fechar e confere de novo
            if (Volume.busy()) { h.postDelayed(this, Volume.remaining()); return; }
            AccessibilityWindowInfo w = wazeWindow();
            if (w == null) { if (wazeTries > 0) GuardService.log(HomeGuard.this, "Waze saiu da frente"); return; }
            Rect b = new Rect();
            w.getBoundsInScreen(b);
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            // Waze em tela cheia (aberto pelo usuario fora do Car Home): deixa como esta
            if (b.width() >= dm.widthPixels && b.height() >= dm.heightPixels * 0.9f) return;
            wazeTries++;
            if (wazeTries == 1) {
                if (clickMinimize()) { GuardService.log(HomeGuard.this, "Waze: toquei em minimizar"); h.postDelayed(this, 700); return; }
                wazeTries++;
            }
            if (wazeTries == 2 && !Prefs.get(HomeGuard.this).getBoolean("waze_tap_failed", false)) {
                tapMinimize(b);
                h.postDelayed(this, 900);
                return;
            }
            if (wazeTries == 3) {
                // o toque na barrinha da janela nao funcionou nesta central: nao tenta mais tocar
                Prefs.get(HomeGuard.this).edit().putBoolean("waze_tap_failed", true).apply();
                GuardService.log(HomeGuard.this, "Waze continua na frente (sem botao de minimizar)");
            }
        }
    };

    /** Janela do Waze que esta na tela agora (ou null). */
    private AccessibilityWindowInfo wazeWindow() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && Prefs.WAZE.contentEquals(r.getPackageName() == null ? "" : r.getPackageName())) return w;
            }
        } catch (Exception ignored) {}
        return null;
    }

    // ---------------------------------------------------------------- 10.2: imagem do Waze para o celular

    static final class Shot {
        byte[] jpeg;
        String error;
    }

    /** Foto so da area do Waze (o resto da tela nao sai da central). Bloqueia ate 5 s: nunca chamar na thread da tela. */
    static Shot captureWaze() {
        final Shot out = new Shot();
        final HomeGuard g = instance;
        if (g == null) { out.error = "Ligue a Acessibilidade do Car Home na central (⚙ › Tela e início) para ver o Waze daqui."; return out; }
        if (android.os.Build.VERSION.SDK_INT < 30) { out.error = "Esta central não permite mostrar a tela do Waze."; return out; }
        AccessibilityWindowInfo w = g.wazeWindow();
        if (w == null) { out.error = "O Waze não está na tela da central agora."; return out; }
        final Rect area = new Rect();
        w.getBoundsInScreen(area);
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final Bitmap[] full = new Bitmap[1];
        try {
            g.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, new java.util.concurrent.Executor() {
                @Override public void execute(Runnable r) { r.run(); }
            }, new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    android.hardware.HardwareBuffer b = r.getHardwareBuffer();
                    try {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(b, r.getColorSpace());
                        if (hw != null) full[0] = hw.copy(Bitmap.Config.ARGB_8888, false);
                    } finally { b.close(); done.countDown(); }
                }
                @Override public void onFailure(int code) { done.countDown(); }
            });
            done.await(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception ignored) {}
        Bitmap b = full[0];
        if (b == null || !area.intersect(0, 0, b.getWidth(), b.getHeight())) { out.error = "A central não conseguiu copiar a tela do Waze."; return out; }
        Bitmap crop = Bitmap.createBitmap(b, area.left, area.top, area.width(), area.height());
        int width = Math.min(540, crop.getWidth());
        Bitmap small = Bitmap.createScaledBitmap(crop, width, Math.max(1, crop.getHeight() * width / crop.getWidth()), true);
        java.io.ByteArrayOutputStream os = new java.io.ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 55, os);
        out.jpeg = os.toByteArray();
        return out;
    }

    /** Botao "minimizar" da barrinha da janela (formato livre do Android), se ele for acessivel. */
    private boolean clickMinimize() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null) continue;
                for (String id : new String[] {"com.android.systemui:id/minimize_window", "com.android.wm.shell:id/minimize_window", "android:id/minimize_window"}) {
                    java.util.List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(id);
                    if (l != null) for (AccessibilityNodeInfo n : l) if (n.isVisibleToUser() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** Toca no botao "minimizar" da barrinha do topo da janela do Waze (Android 14: fechar, maximizar, minimizar da direita para a esquerda). */
    private void tapMinimize(Rect win) {
        if (android.os.Build.VERSION.SDK_INT < 24) return;
        Rect r = HomeActivity.wazeBounds(this);
        if (r == null || r.isEmpty()) r = win;
        float d = getResources().getDisplayMetrics().density;
        float x = r.right - 105 * d, y = r.top + 21 * d;
        Path p = new Path();
        p.moveTo(x, y);
        try {
            dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
            GuardService.log(this, "Waze: toque em minimizar (" + (int) x + "," + (int) y + ")");
        } catch (Exception e) { GuardService.log(this, "Waze: toque falhou " + e); }
    }

    private void jumpHome(boolean force) {
        if (!Prefs.get(this).getBoolean("home_guard", true)) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastJump < 800) return;
        lastJump = now;
        Intent i = new Intent(this, HomeActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { startActivity(i); } catch (Exception ignored) {}
    }

    @Override public void onInterrupt() {}

    /** Ultimos apps que apareceram na tela (para o usuario apontar qual e a tela da ADAK). */
    static void remember(Context c, String p) {
        if (p.equals(c.getPackageName()) || p.equals("com.android.systemui") || p.equals("android")) return;
        java.util.LinkedList<String> l = recent(c);
        l.remove(p);
        l.addFirst(p);
        while (l.size() > 10) l.removeLast();
        StringBuilder b = new StringBuilder();
        for (String x : l) { if (b.length() > 0) b.append(','); b.append(x); }
        Prefs.get(c).edit().putString("recent_pkgs", b.toString()).apply();
    }

    static java.util.LinkedList<String> recent(Context c) {
        java.util.LinkedList<String> l = new java.util.LinkedList<>();
        for (String x : Prefs.get(c).getString("recent_pkgs", "").split(",")) if (!x.isEmpty()) l.add(x);
        return l;
    }

    static Set<String> blocked(Context c) {
        Set<String> s = new HashSet<>();
        for (String x : Prefs.get(c).getString("blocked_pkgs", "").split(",")) if (!x.isEmpty()) s.add(x);
        return s;
    }

    static void setBlocked(Context c, Set<String> s) {
        StringBuilder b = new StringBuilder();
        for (String x : s) { if (b.length() > 0) b.append(','); b.append(x); }
        Prefs.get(c).edit().putString("blocked_pkgs", b.toString()).apply();
    }

    static boolean isOn(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        String me = new ComponentName(c, HomeGuard.class).flattenToString();
        String shortMe = c.getPackageName() + "/.HomeGuard";
        for (String part : s.split(":")) if (part.equalsIgnoreCase(me) || part.equalsIgnoreCase(shortMe)) return true;
        return false;
    }
}
