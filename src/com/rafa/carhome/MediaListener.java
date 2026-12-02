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
