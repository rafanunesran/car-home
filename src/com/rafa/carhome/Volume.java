package com.rafa.carhome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

/**
 * 9.8: botoes de volume da central. O Car Home NAO mexe no volume, mas quando o painel de volume
 * da ADAK aparece/some ele tirava o foco do Car Home; o Car Home achava que tinha "voltado para a tela"
 * e reabria o Waze, ou o vigia achava que era a tela da ADAK e trazia o Car Home de volta no meio do
 * aperto (o painel fechava, o aperto seguinte saia atrasado ou ao contrario).
 * Agora, enquanto o volume esta sendo mexido (e alguns segundos depois), o Car Home nao reage a nada.
 */
final class Volume {
    private Volume() {}

    /** Quanto tempo depois do ultimo aperto o Car Home fica quieto. */
    private static final long QUIET_MS = 4000;
    private static volatile long last;
    private static boolean registered;
    private static long lastLog;

    /** Ouve as mudancas de volume (vale para os botoes fisicos, o painel da ADAK e o volante). */
    static synchronized void watch(Context c) {
        if (registered) return;
        final Context app = c.getApplicationContext();
        IntentFilter f = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        f.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
        f.addAction("android.media.MASTER_VOLUME_CHANGED_ACTION");
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context cx, Intent i) { touched(app); }
        };
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            else app.registerReceiver(r, f);
            registered = true;
        } catch (Exception ignored) {}
    }

    static void touched(Context c) {
        long now = System.currentTimeMillis();
        last = now;
        if (now - lastLog > 10000) { lastLog = now; GuardService.log(c, "Volume mexido: Car Home espera o painel de volume fechar"); }
    }

    /** Volume mexido ha pouco: nao reabrir o Waze nem trazer o Car Home para a frente agora. */
    static boolean busy() { return System.currentTimeMillis() - last < QUIET_MS; }

    /** Quanto falta para acabar a espera (para tentar de novo depois). */
    static long remaining() { return Math.max(0, QUIET_MS - (System.currentTimeMillis() - last)) + 300; }
}
