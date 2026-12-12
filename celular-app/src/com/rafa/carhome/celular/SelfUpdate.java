package com.rafa.carhome.celular;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

/**
 * O app do celular se atualiza sozinho: le /celular/version.json ao abrir e a cada 1 h (mesmo com o
 * app fechado) e, se houver versao nova, baixa e instala. Quando o Android exige confirmacao (1a vez,
 * ou sem "instalar apps desconhecidos"), avisa por notificacao. O site mostra tudo em
 * ⋮ > Buscar atualizacoes (ponte CarHomeApp.updateInfo/checkUpdate/installUpdate).
 */
public class SelfUpdate extends BroadcastReceiver {
    static final String BASE = "https://" + MainActivity.HOST + "/celular/";
    static final String ACTION_CHECK = "com.rafa.carhome.celular.ATUALIZAR";
    static final String CH = "atualizacao";
    static final long HOUR = 3600000L;

    /** Quem quer saber do andamento (a tela do site, quando o app esta aberto). */
    interface Listener { void onStatus(String json); }
    static Listener listener;
    private static volatile boolean busy;

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("app", Context.MODE_PRIVATE); }
    static boolean auto(Context c) { return sp(c).getBoolean("upd_auto", true); }

    static int myCode(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }
    static String myName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    /** Estado atual para o site: versao instalada, ultima vista no site, ultima busca e o que esta acontecendo. */
    static String info(Context c) {
        SharedPreferences p = sp(c);
        try {
            return new JSONObject()
                .put("name", myName(c)).put("code", myCode(c))
                .put("latestName", p.getString("upd_name", "")).put("latestCode", p.getInt("upd_code", 0))
                .put("checked", p.getLong("upd_checked", 0))
                .put("status", busy ? p.getString("upd_status", "checking") : idle(c, p.getString("upd_status", "")))
                .put("error", p.getString("upd_error", ""))
                .put("auto", auto(c))
                .put("canInstall", c.getPackageManager().canRequestPackageInstalls())
                .toString();
        } catch (Exception e) { return "{}"; }
    }

    private static String idle(Context c, String st) {
        if (st.equals("checking") || st.equals("downloading") || st.equals("installing")) st = "";
        if (st.equals("") || st.equals("uptodate") || st.equals("available") || st.equals("needs_permission") || st.equals("confirm")) {
            int latest = sp(c).getInt("upd_code", 0);
            if (latest <= myCode(c)) return sp(c).getLong("upd_checked", 0) > 0 ? "uptodate" : "";
            return c.getPackageManager().canRequestPackageInstalls() ? "available" : "needs_permission";
        }
        return st;
    }

    private static void status(Context c, String st, String err) {
        sp(c).edit().putString("upd_status", st).putString("upd_error", err == null ? "" : err).apply();
        Listener l = listener;
        if (l != null) l.onStatus(info(c));
    }

    /** Agenda a busca de hora em hora (chamado ao abrir o app e quando o celular liga). */
    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 3, new Intent(c, SelfUpdate.class).setAction(ACTION_CHECK),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + HOUR, AlarmManager.INTERVAL_HOUR, pi);
    }

    /** Ao abrir o app: confere se faz mais de 1 h da ultima busca. */
    static void check(Context c) {
        schedule(c);
        if (System.currentTimeMillis() - sp(c).getLong("upd_checked", 0) < HOUR) return;
        run(c.getApplicationContext(), false, auto(c));
    }

    /**
     * Busca no site. manual = o usuario tocou em "Buscar atualizacoes" (ignora o intervalo).
     * install = se achar versao nova, ja baixa e instala.
     */
    static void run(final Context c, final boolean manual, final boolean install) {
        if (busy) return;
        busy = true;
        status(c, "checking", null);
        new Thread(new Runnable() { @Override public void run() {
            try {
                JSONObject v = new JSONObject(get(BASE + "version.json?t=" + System.currentTimeMillis()));
                int code = v.optInt("versionCode", 0);
                String name = v.optString("versionName", "");
                sp(c).edit().putLong("upd_checked", System.currentTimeMillis()).putInt("upd_code", code).putString("upd_name", name).apply();
                if (code <= myCode(c)) { busy = false; status(c, "uptodate", null); cancelNotice(c); return; }
                if (!c.getPackageManager().canRequestPackageInstalls()) {
                    busy = false;
                    status(c, "needs_permission", null);
                    if (!manual) notice(c, name, "Toque para abrir e permitir a atualização.", openApp(c));
                    return;
                }
                if (!install) { busy = false; status(c, "available", null); if (!manual) notice(c, name, "Toque para atualizar.", openApp(c)); return; }
                status(c, "downloading", null);
                download(c, BASE + v.optString("apk", "CarHomeCelular.apk"), name);
            } catch (Exception e) {
                busy = false;
                status(c, "error", manual ? "Sem conexão com o site. Confira a internet." : e.toString());
            }
        } }).start();
    }

    private static void download(Context c, String url, String name) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (android.os.Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(p);
        PackageInstaller.Session s = pi.openSession(id);
        HttpURLConnection h = (HttpURLConnection) new URL(url + "?t=" + System.currentTimeMillis()).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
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
        status(c, "installing", null);
        sp(c).edit().putString("upd_pending", name).apply();
        PendingIntent pend = PendingIntent.getBroadcast(c, id, new Intent(c, SelfUpdate.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        s.commit(pend.getIntentSender());
        s.close();
    }

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a)) { schedule(c); return; }
        if (ACTION_CHECK.equals(a)) {
            if (System.currentTimeMillis() - sp(c).getLong("upd_checked", 0) > HOUR - 300000L) run(c, false, auto(c));
            return;
        }
        // resultado da instalacao
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -99);
        if (st == -99) return;
        busy = false;
        String name = sp(c).getString("upd_pending", "");
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = (Intent) i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm == null) return;
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            status(c, "confirm", null);
            // com o app aberto mostra a tela do Android na hora; fechado, deixa uma notificacao
            if (listener != null) { try { c.startActivity(confirm); return; } catch (Exception ignored) {} }
            notice(c, name, "Pronta para instalar. Toque para confirmar.",
                PendingIntent.getActivity(c, 5, confirm, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        } else if (st == PackageInstaller.STATUS_SUCCESS) {
            status(c, "uptodate", null);
            cancelNotice(c);
        } else {
            status(c, "error", "A instalação não terminou (" + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) + ").");
        }
    }

    private static PendingIntent openApp(Context c) {
        return PendingIntent.getActivity(c, 4, new Intent(c, MainActivity.class).putExtra("open", "update")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Uma notificacao por versao (nao repete a cada hora). */
    private static void notice(Context c, String name, String text, PendingIntent open) {
        String key = name + "|" + text;
        if (key.equals(sp(c).getString("upd_noticed", ""))) return;
        sp(c).edit().putString("upd_noticed", key).apply();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(new NotificationChannel(CH, "Atualizações do app", NotificationManager.IMPORTANCE_DEFAULT));
        Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Car Home Celular " + name + " disponível")
            .setContentText(text).setContentIntent(open).setAutoCancel(true);
        try { nm.notify(90, b.build()); } catch (Exception ignored) {}
    }

    private static void cancelNotice(Context c) {
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(90);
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
