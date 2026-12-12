package com.rafa.carhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.io.File;
import java.lang.reflect.Method;

/**
 * 8.4: a central desliga a Acessibilidade do Car Home quando "fecha a forca" os apps (ao desligar o carro por
 * muito tempo, limpeza de memoria, atualizacao). O Android apaga o servico da lista de ativos nesses casos.
 *
 * Com a permissao WRITE_SECURE_SETTINGS o proprio Car Home poe o servico de volta na lista, sem tela nenhuma.
 * Essa permissao se libera UMA vez (fica valendo depois de reiniciar e de atualizar):
 *  - pelo root (su), se a central tiver;
 *  - pelo app Shizuku (iniciado pela "Depuracao por Wi-Fi" da propria central).
 * Sem ela, o Car Home avisa e abre a tela da Acessibilidade ja no item certo.
 */
final class A11yKeeper {
    static final String PERM = "android.permission.WRITE_SECURE_SETTINGS";
    static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    static final int SHIZUKU_REQ = 8401;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static long lastRootTry;

    private A11yKeeper() {}

    static String me(Context c) { return new ComponentName(c, HomeGuard.class).flattenToString(); }

    /** O Car Home pode religar a Acessibilidade sozinho. */
    static boolean canAutoFix(Context c) {
        return c.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED;
    }

    /** O usuario ja usou a Acessibilidade alguma vez (so entao vale avisar quando ela some). */
    static boolean wanted(Context c) {
        return Prefs.get(c).getBoolean("home_guard", true) && Prefs.get(c).getBoolean("a11y_was_on", false);
    }

    /** Poe o HomeGuard de volta na lista de servicos ativos. Precisa de WRITE_SECURE_SETTINGS. */
    static boolean writeOn(Context c) {
        if (!canAutoFix(c)) return false;
        try {
            String me = me(c);
            String cur = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (!HomeGuard.isOn(c)) {
                String nv = (cur == null || cur.trim().isEmpty()) ? me : cur + ":" + me;
                Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, nv);
            }
            Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            return true;
        } catch (Exception e) {
            GuardService.log(c, "religar acessibilidade falhou: " + e);
            return false;
        }
    }

    /**
     * Confere se a Acessibilidade continua ligada e, se nao, religa sozinho quando possivel.
     * Chamado ao ligar a central, depois de atualizar, ao abrir o Car Home e pelo vigia.
     * @return true se esta ligada (ou foi religada agora)
     */
    static boolean ensure(final Context c, String why) {
        if (HomeGuard.isOn(c)) return true;
        if (!wanted(c)) return false;
        if (writeOn(c)) {
            GuardService.log(c, "acessibilidade estava desligada (" + why + "): religada sozinha");
            return true;
        }
        // sem a permissao: tenta liberar em segundo plano pelo root ou pelo Shizuku (se ja autorizado)
        long now = System.currentTimeMillis();
        if (now - lastRootTry > 10 * 60 * 1000L) {
            lastRootTry = now;
            final Context app = c.getApplicationContext();
            new Thread(new Runnable() { @Override public void run() {
                final boolean ok = grantSilently(app);
                if (ok) MAIN.post(new Runnable() { @Override public void run() {
                    if (writeOn(app)) GuardService.log(app, "acessibilidade religada sozinha (permissao liberada)");
                } });
            } }).start();
        }
        return false;
    }

    /** Libera WRITE_SECURE_SETTINGS sem perguntar nada: root, ou Shizuku ja autorizado. Roda fora da tela. */
    static boolean grantSilently(Context c) {
        if (canAutoFix(c)) return true;
        String cmd = "pm grant " + c.getPackageName() + " " + PERM;
        if (hasSu() && runSu(cmd)) { GuardService.log(c, "permissao liberada pelo root"); return canAutoFix(c); }
        if (shizukuReady() && shizukuGranted() && runShizuku(cmd)) {
            GuardService.log(c, "permissao liberada pelo Shizuku");
            return canAutoFix(c);
        }
        return false;
    }

    // ---------------------------------------------------------------- root

    static boolean hasSu() {
        for (String d : new String[] {"/system/bin/", "/system/xbin/", "/sbin/", "/su/bin/", "/system/sbin/", "/vendor/bin/", "/debug_ramdisk/", "/data/adb/magisk/"})
            if (new File(d + "su").exists()) return true;
        return false;
    }

    private static boolean runSu(String cmd) {
        try {
            final Process p = Runtime.getRuntime().exec(new String[] {"su", "-c", cmd});
            return waitOk(p, 20000);
        } catch (Throwable t) { return false; }
    }

    private static boolean waitOk(final Process p, long ms) throws InterruptedException {
        final int[] code = {-1};
        Thread t = new Thread(new Runnable() { @Override public void run() {
            try { code[0] = p.waitFor(); } catch (InterruptedException ignored) {}
        } });
        t.start();
        t.join(ms);
        if (t.isAlive()) { p.destroy(); return false; }
        return code[0] == 0;
    }

    // ---------------------------------------------------------------- Shizuku

    static boolean shizukuInstalled(Context c) {
        try { c.getPackageManager().getPackageInfo(SHIZUKU_PKG, 0); return true; }
        catch (Exception e) { return false; }
    }

    /** Shizuku instalado e iniciado (o binder dele chegou ao Car Home). */
    static boolean shizukuReady() {
        try { return rikka.shizuku.Shizuku.pingBinder() && !rikka.shizuku.Shizuku.isPreV11(); }
        catch (Throwable t) { return false; }
    }

    static boolean shizukuGranted() {
        try { return rikka.shizuku.Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (Throwable t) { return false; }
    }

    /** Roda um comando com os poderes do ADB (shell) pelo Shizuku. */
    static boolean runShizuku(String cmd) {
        try {
            Method m = rikka.shizuku.Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            Process p = (Process) m.invoke(null, new Object[] {new String[] {"sh", "-c", cmd}, null, null});
            return waitOk(p, 20000);
        } catch (Throwable t) { return false; }
    }

    // ---------------------------------------------------------------- telas

    /** Abre a Acessibilidade ja destacando o "Car Home (manter como tela inicial)". */
    static Intent settingsIntent(Context c) {
        Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        String me = me(c);
        Bundle args = new Bundle();
        args.putString(":settings:fragment_args_key", me);
        i.putExtra(":settings:fragment_args_key", me);
        i.putExtra(":settings:show_fragment_args", args);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    /** Pagina do Shizuku para instalar (Play Store; se nao tiver, o GitHub). */
    static Intent shizukuDownload(Context c) {
        Intent play = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + SHIZUKU_PKG));
        if (play.resolveActivity(c.getPackageManager()) != null) return play;
        return new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases"));
    }
}
