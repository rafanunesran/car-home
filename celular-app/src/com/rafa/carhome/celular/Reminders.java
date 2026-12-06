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
import java.util.Calendar;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Lembretes da aba Carro: o site manda a lista [{title, text, days}] (dias que faltam, contados
 * no dia em que foi mandada) e o app avisa por notificacao 7 dias antes, 1 dia antes, no dia e,
 * se passou, uma vez por semana. Confere todo dia as 9h, mesmo com o app fechado.
 */
public class Reminders extends BroadcastReceiver {
    static final String ACTION = "com.rafa.carhome.celular.LEMBRAR";
    static final String CH = "lembretes";

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("lembretes", Context.MODE_PRIVATE); }
    static long day(long t) { return t / 86400000L; }

    static void save(Context c, String json) {
        try {
            JSONArray in = new JSONArray(json), out = new JSONArray();
            long today = day(System.currentTimeMillis());
            for (int i = 0; i < in.length(); i++) {
                JSONObject o = in.getJSONObject(i);
                out.put(new JSONObject().put("title", o.optString("title")).put("text", o.optString("text"))
                    .put("due", today + o.optLong("days")));
            }
            sp(c).edit().putString("list", out.toString()).apply();
        } catch (Exception ignored) {}
        schedule(c);
    }

    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 9); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0);
        if (k.getTimeInMillis() <= System.currentTimeMillis()) k.add(Calendar.DAY_OF_MONTH, 1);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, Reminders.class).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, k.getTimeInMillis(), AlarmManager.INTERVAL_DAY, pi);
    }

    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) { schedule(c); return; }
        check(c);
    }

    static void check(Context c) {
        long today = day(System.currentTimeMillis());
        if (sp(c).getLong("checked", 0) == today) return;
        sp(c).edit().putLong("checked", today).apply();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(new NotificationChannel(CH, "Manutenção e vencimentos", NotificationManager.IMPORTANCE_DEFAULT));
        try {
            JSONArray l = new JSONArray(sp(c).getString("list", "[]"));
            PendingIntent open = PendingIntent.getActivity(c, 2, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            for (int n = 0; n < l.length(); n++) {
                JSONObject o = l.getJSONObject(n);
                long left = o.optLong("due") - today;
                boolean go = left == 7 || left == 1 || left == 0 || (left < 0 && (-left) % 7 == 0);
                if (!go) continue;
                String when = left == 0 ? "Hoje" : left == 1 ? "Amanhã" : left > 0 ? "Em " + left + " dias" : "Atrasado";
                Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
                b.setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(o.optString("title"))
                    .setContentText(when + " · " + o.optString("text")).setContentIntent(open).setAutoCancel(true);
                nm.notify(100 + n, b.build());
            }
        } catch (Exception ignored) {}
    }
}
