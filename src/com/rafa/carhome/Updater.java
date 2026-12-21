package com.rafa.carhome;

import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

/**
 * Atualizacao pelo proprio app: le version.json no site de download e, se houver versao nova,
 * baixa o APK e instala com o PackageInstaller do Android (o Android pede um toque de confirmacao).
 */
final class Updater {
    /** Endereco padrao; pode ser trocado em Configuracoes > Endereco de atualizacao. */
    static final String DEFAULT_BASE = "https://carhome-tau.vercel.app/";
    private static final long AUTO_INTERVAL = 60 * 60 * 1000L;

    private static boolean busy;

    static String base(Context c) {
        String b = Prefs.get(c).getString("update_base", DEFAULT_BASE).trim();
        if (b.isEmpty()) b = DEFAULT_BASE;
        if (!b.startsWith("http")) b = "https://" + b;
        if (!b.endsWith("/")) b += "/";
        return b;
    }

    /** Atualizar sozinho (padrao ligado). */
    static boolean auto(Context c) { return Prefs.get(c).getBoolean("update_auto", true); }

    static int currentVersion(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; }
        catch (Exception e) { return 0; }
    }

    static String currentName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    /** Verificacao automatica (no maximo a cada 1 hora). */
    static void autoCheck(final Context activity) {
        long last = Prefs.get(activity).getLong("update_last_check", 0);
        if (System.currentTimeMillis() - last < AUTO_INTERVAL) return;
        check(activity, false);
    }

    /** manual = true mostra "ja esta atualizado" e erros. */
    static void check(final Context activity, final boolean manual) {
        if (busy) return;
        busy = true;
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                JSONObject info = null;
                String err = null;
                try { info = new JSONObject(get(base(activity) + "version.json?t=" + System.currentTimeMillis())); }
                catch (Exception e) { err = e.getMessage(); }
                final JSONObject fi = info;
                final String fe = err;
                ui.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        Prefs.get(activity).edit().putLong("update_last_check", System.currentTimeMillis()).apply();
                        if (fi == null) {
                            if (manual) toast(activity, "Não consegui verificar atualizações (" + fe + ")");
                            return;
                        }
                        int code = fi.optInt("versionCode", 0);
                        if (code <= currentVersion(activity)) {
                            if (manual) toast(activity, "Car Home já está na versão mais nova (" + currentName(activity) + ")");
                            return;
                        }
                        if (!manual && code == Prefs.get(activity).getInt("update_skip", -1)) return;
                        // atualizacao automatica: instala sozinha (sem perguntar) com o carro parado
                        if (!manual && auto(activity) && activity.getPackageManager().canRequestPackageInstalls()) {
                            if (Manut.moving()) return; // tenta de novo na proxima verificacao
                            toast(activity, "Atualizando o Car Home para a " + fi.optString("versionName", "") + "…");
                            download(activity, fi.optString("apk", "CarHome.apk"), fi.optString("sha256", ""));
                            return;
                        }
                        // 9.8: a tela fechou enquanto verificava: nao abre dialogo numa tela que nao existe mais
                        if (activity instanceof android.app.Activity && (((android.app.Activity) activity).isFinishing()
                            || ((android.app.Activity) activity).isDestroyed())) return;
                        offer(activity, fi, code);
                    }
                });
            }
        }).start();
    }

    private static void offer(final Context a, final JSONObject info, final int code) {
        String name = info.optString("versionName", String.valueOf(code));
        String notes = info.optString("notes", "");
        new Dlg(a)
            .setTitle("Nova versão do Car Home: " + name)
            .setMessage((notes.isEmpty() ? "" : notes + "\n\n") + "Versão atual: " + currentName(a))
            .setPositiveButton("Atualizar agora", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { download(a, info.optString("apk", "CarHome.apk"), info.optString("sha256", "")); }
            })
            .setNeutralButton("Pular esta", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { Prefs.get(a).edit().putInt("update_skip", code).apply(); }
            })
            .setNegativeButton("Depois", null)
            .show();
    }

    private static volatile boolean downloading;

    private static void download(final Context a, final String apkName, final String sha256) {
        if (downloading) { toast(a, "A atualização já está sendo baixada…"); return; }
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            toast(a, "Permita \"Instalar apps desconhecidos\" para o Car Home e toque em Atualizar de novo.");
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { a.startActivity(i); } catch (Exception ignored) {}
            Prefs.get(a).edit().putLong("update_last_check", 0).apply();
            return;
        }
        toast(a, "Baixando a atualização…");
        downloading = true;
        final Handler ui = new Handler(Looper.getMainLooper());
        final Context app = a.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try { install(app, base(app) + apkName, sha256); }
                catch (Exception e) { err = e.getMessage(); }
                finally { downloading = false; }
                final String fe = err;
                if (fe != null) ui.post(new Runnable() {
                    @Override public void run() { toast(app, "Falha na atualização: " + fe); }
                });
            }
        }).start();
    }

    private static void install(Context c, String url, String sha256) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        try { // Android 12+: tenta atualizar sem pedir confirmacao (so funciona quando o sistema permite)
            PackageInstaller.SessionParams.class.getMethod("setRequireUserAction", int.class).invoke(params, 2);
        } catch (Throwable ignored) {}
        int id = pi.createSession(params);
        PackageInstaller.Session s = pi.openSession(id);
        HttpURLConnection conn = (HttpURLConnection) new URL(url + "?t=" + System.currentTimeMillis()).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        try {
            if (conn.getResponseCode() != 200) throw new Exception("HTTP " + conn.getResponseCode());
            InputStream in = conn.getInputStream();
            OutputStream out = s.openWrite("CarHome.apk", 0, conn.getContentLength());
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); md.update(buf, 0, n); }
            s.fsync(out);
            out.close();
            in.close();
            // 9.8: confere o APK com o version.json (download cortado pela internet do carro nao vira erro de instalacao)
            if (sha256 != null && sha256.length() == 64) {
                StringBuilder hex = new StringBuilder();
                for (byte x : md.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", x));
                if (!hex.toString().equalsIgnoreCase(sha256)) throw new Exception("download incompleto, tente de novo");
            }
        } catch (Exception e) {
            s.abandon();
            throw e;
        } finally {
            conn.disconnect();
        }
        Intent done = new Intent(c, UpdateReceiver.class);
        PendingIntent pend = PendingIntent.getBroadcast(c, id, done, PendingIntent.FLAG_UPDATE_CURRENT | 0x02000000 /* FLAG_MUTABLE */);
        s.commit(pend.getIntentSender());
        s.close();
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        try {
            if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder b = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) b.append(line);
            return b.toString();
        } finally { c.disconnect(); }
    }

    static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_LONG).show(); }
}
