package com.rafa.carhome;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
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

    @Override public void onDestroy() { instance = null; super.onDestroy(); }

    @Override protected void onServiceConnected() {
        instance = this;
        Prefs.get(this).edit().putBoolean("a11y_was_on", true).apply(); // 8.4: avisar/religar se a central desligar
        refreshHomes();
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
        if (otherHomes.contains(p) || blocked(this).contains(p)) jumpHome(false);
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
