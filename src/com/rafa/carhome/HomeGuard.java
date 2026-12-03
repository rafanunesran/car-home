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

    @Override protected void onServiceConnected() {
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
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = e.getPackageName();
        if (pkg == null) return;
        if (otherHomes.isEmpty()) refreshHomes();
        if (otherHomes.contains(pkg.toString())) jumpHome(false);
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

    static boolean isOn(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        String me = new ComponentName(c, HomeGuard.class).flattenToString();
        String shortMe = c.getPackageName() + "/.HomeGuard";
        for (String part : s.split(":")) if (part.equalsIgnoreCase(me) || part.equalsIgnoreCase(shortMe)) return true;
        return false;
    }
}
