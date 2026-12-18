package com.rafa.carhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import java.util.List;

/**
 * Precisa estar ativado em "Acesso a notificacoes" para o Car Home ler a musica que esta tocando
 * (titulo, artista, capa) e controlar o player.
 */
public class MediaListener extends NotificationListenerService {

    static boolean isAllowed(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(c.getPackageName());
    }

    /** Depois de atualizar o app o Android as vezes desliga o servico; pede para religar. */
    static void rebind(Context c) {
        if (!isAllowed(c)) return;
        try { NotificationListenerService.requestRebind(new ComponentName(c, MediaListener.class)); } catch (Exception ignored) {}
    }

    /** Envia uma tecla de midia direto para o Spotify (funciona com ele fechado). */
    static void sendKeyToSpotify(Context c, int key) {
        for (int action : new int[] {android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP}) {
            Intent i = new Intent(Intent.ACTION_MEDIA_BUTTON);
            i.setPackage(Prefs.SPOTIFY);
            i.putExtra(Intent.EXTRA_KEY_EVENT, new android.view.KeyEvent(action, key));
            try { c.sendBroadcast(i); } catch (Exception ignored) {}
        }
    }

    /** 8.6: o aviso do Spotify muda a cada play/pausa: lembra o estado mesmo com o Car Home fora da tela. */
    @Override public void onNotificationPosted(android.service.notification.StatusBarNotification sbn) {
        if (sbn == null) return;
        // 9.1: aviso de navegacao do Waze = Waze em rota (para retomar a rota ao ligar o carro)
        if (Prefs.WAZE.equals(sbn.getPackageName())) {
            try { WazeResume.onWazeNotification(this, sbn.getNotification(), false); } catch (Exception ignored) {}
            return;
        }
        if (!Prefs.SPOTIFY.equals(sbn.getPackageName())) return;
        try { SpotifyResume.observe(this, current(this)); } catch (Exception ignored) {}
    }

    @Override public void onNotificationRemoved(android.service.notification.StatusBarNotification sbn) {
        if (sbn == null || !Prefs.WAZE.equals(sbn.getPackageName())) return;
        try { WazeResume.onWazeNotification(this, sbn.getNotification(), true); } catch (Exception ignored) {}
    }

    private static MediaListener instance;

    @Override public void onListenerConnected() { instance = this; }
    @Override public void onListenerDisconnected() { instance = null; }

    /** 9.1: o Waze esta com o aviso de navegacao na barra agora. */
    static boolean wazeNavigating() {
        MediaListener m = instance;
        if (m == null) return false;
        try {
            android.service.notification.StatusBarNotification[] a = m.getActiveNotifications();
            if (a != null) for (android.service.notification.StatusBarNotification s : a)
                if (Prefs.WAZE.equals(s.getPackageName()) && WazeResume.isNavNotification(s.getNotification())) return true;
        } catch (Exception ignored) {}
        return false;
    }

    static Intent settingsIntent() {
        return new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
    }

    /** Sessao do Spotify se existir; senao a que estiver tocando; senao a primeira. */
    static MediaController current(Context c) {
        if (!isAllowed(c)) return null;
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> list = m.getActiveSessions(new ComponentName(c, MediaListener.class));
            if (list == null || list.isEmpty()) return null;
            for (MediaController mc : list) if (Prefs.SPOTIFY.equals(mc.getPackageName())) return mc;
            for (MediaController mc : list) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return mc;
            }
            return list.get(0);
        } catch (Exception e) {
            return null;
        }
    }
}
