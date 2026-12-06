package com.rafa.carhome.celular;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

/**
 * O app do celular se atualiza sozinho: le /celular/version.json e, se houver versao nova, instala
 * sem pedir confirmacao (Android 12+, o app atualizando a si mesmo). Confere no maximo a cada 6 h.
 */
public class SelfUpdate extends BroadcastReceiver {
    static final String BASE = "https://" + MainActivity.HOST + "/celular/";

    static void check(final Activity a) {
        final Context c = a.getApplicationContext();
        long last = c.getSharedPreferences("app", Context.MODE_PRIVATE).getLong("upd_last", 0);
        if (System.currentTimeMillis() - last < 6 * 3600000L) return;
        c.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putLong("upd_last", System.currentTimeMillis()).apply();
        new Thread(new Runnable() { @Override public void run() {
            try {
                JSONObject v = new JSONObject(get(BASE + "version.json?t=" + System.currentTimeMillis()));
                int code = v.optInt("versionCode", 0);
                int mine = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
                if (code <= mine || !c.getPackageManager().canRequestPackageInstalls()) return;
                install(c, BASE + v.optString("apk", "CarHomeCelular.apk"));
            } catch (Exception ignored) {}
        } }).start();
    }

    private static void install(Context c, String url) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (android.os.Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(p);
        PackageInstaller.Session s = pi.openSession(id);
        HttpURLConnection h = (HttpURLConnection) new URL(url + "?t=" + System.currentTimeMillis()).openConnection();
        try {
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            InputStream in = h.getInputStream();
            OutputStream out = s.openWrite("app.apk", 0, h.getContentLength());
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            s.fsync(out);
            out.close();
            in.close();
        } catch (Exception e) { s.abandon(); throw e; }
        finally { h.disconnect(); }
        PendingIntent pend = PendingIntent.getBroadcast(c, id, new Intent(c, SelfUpdate.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        s.commit(pend.getIntentSender());
        s.close();
    }

    /** Resultado da instalacao: se o Android ainda exigir confirmacao, mostra a tela dele. */
    @Override public void onReceive(Context c, Intent i) {
        if (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) != PackageInstaller.STATUS_PENDING_USER_ACTION) return;
        Intent confirm = (Intent) i.getParcelableExtra(Intent.EXTRA_INTENT);
        if (confirm == null) return;
        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(confirm); } catch (Exception ignored) {}
    }

    private static String get(String u) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(10000);
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"));
            StringBuilder b = new StringBuilder();
            String l;
            while ((l = r.readLine()) != null) b.append(l);
            return b.toString();
        } finally { h.disconnect(); }
    }
}
