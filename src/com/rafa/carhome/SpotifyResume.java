package com.rafa.carhome;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.KeyEvent;

/**
 * 8.6: o Spotify volta do jeito que estava quando o carro desligou.
 * Tocando -> ao ligar manda tocar de novo. Pausado -> fica pausado (so mostra a ultima musica).
 *
 * Guarda o estado em "spotify_was_playing". Uma pausa so e gravada se durar 8 s com a tela ligada:
 * assim a pausa que a propria central faz ao desligar (corta o som e apaga a tela) nao conta.
 * Enquanto a tela esta apagada ou o Car Home esta restaurando, nada e gravado.
 */
final class SpotifyResume {
    private SpotifyResume() {}

    static final String PREF = "spotify_was_playing";
    private static final long PAUSE_CONFIRM_MS = 8000;
    private static final int MAX_TRIES = 10;
    private static final long TRY_EVERY_MS = 4000;

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static boolean screenOff;
    private static boolean restoring;
    private static int tries;
    private static long pausedSince;
    /** Nao conseguiu voltar a tocar: mantem "tocando" guardado ate o usuario tocar algo de novo. */
    private static boolean keepPlayingFlag;
    private static Context app;

    static boolean enabled(Context c) { return Prefs.get(c).getBoolean("spotify_start", true); }

    /** Tela apagou (carro desligando): congela o estado guardado. */
    static void onScreenOff() {
        screenOff = true;
        pausedSince = 0;
        H.removeCallbacks(confirmPause);
    }

    /** Chamado a cada leitura do player (barra do Car Home e avisos do Spotify). */
    static void observe(Context c, MediaController mc) {
        if (mc == null || !Prefs.SPOTIFY.equals(mc.getPackageName())) return;
        app = c.getApplicationContext();
        PlaybackState st = mc.getPlaybackState();
        int s = st == null ? PlaybackState.STATE_NONE : st.getState();
        if (s == PlaybackState.STATE_PLAYING) {
            pausedSince = 0;
            H.removeCallbacks(confirmPause);
            if (restoring) finish();
            keepPlayingFlag = false;
            if (!screenOff && isInteractive(c)) save(c, true);
            return;
        }
        if (restoring || screenOff || keepPlayingFlag) return;
        boolean hasSong = false;
        MediaMetadata md = mc.getMetadata();
        if (md != null) {
            String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
            hasSong = t != null && !t.isEmpty();
        }
        if ((s == PlaybackState.STATE_PAUSED || s == PlaybackState.STATE_STOPPED) && hasSong && pausedSince == 0) {
            pausedSince = System.currentTimeMillis();
            H.removeCallbacks(confirmPause);
            H.postDelayed(confirmPause, PAUSE_CONFIRM_MS);
        }
    }

    private static final Runnable confirmPause = new Runnable() {
        @Override public void run() {
            Context c = app;
            if (c == null || pausedSince == 0 || restoring || screenOff || keepPlayingFlag || !isInteractive(c)) return;
            MediaController mc = MediaListener.current(c);
            if (mc == null || !Prefs.SPOTIFY.equals(mc.getPackageName())) return;
            PlaybackState st = mc.getPlaybackState();
            if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return;
            save(c, false);
        }
    };

    /** Carro ligou (tela acendeu / central iniciou): se estava tocando, volta a tocar. */
    static void restore(Context c) {
        app = c.getApplicationContext();
        screenOff = false;
        pausedSince = 0;
        H.removeCallbacks(confirmPause);
        H.removeCallbacks(tryPlay);
        if (!enabled(c) || !Prefs.get(c).getBoolean(PREF, false)) { restoring = false; return; }
        restoring = true;
        keepPlayingFlag = false;
        tries = 0;
        H.postDelayed(tryPlay, 2500);
    }

    private static final Runnable tryPlay = new Runnable() {
        @Override public void run() {
            Context c = app;
            if (c == null || !restoring) return;
            MediaController mc = MediaListener.current(c);
            boolean spotify = mc != null && Prefs.SPOTIFY.equals(mc.getPackageName());
            if (spotify) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) { finish(); return; }
            }
            if (++tries > MAX_TRIES) { keepPlayingFlag = true; finish(); return; }
            android.media.AudioManager am = (android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            boolean otherPlaying = am != null && am.isMusicActive() && !spotify;
            if (!otherPlaying) {
                if (spotify) {
                    try { mc.getTransportControls().play(); } catch (Exception ignored) {}
                } else {
                    // Spotify ainda sem sessao: tecla de play direto para ele (continua a ultima musica, sem abrir a tela)
                    MediaListener.sendKeyToSpotify(c, KeyEvent.KEYCODE_MEDIA_PLAY);
                }
            }
            H.postDelayed(this, TRY_EVERY_MS);
        }
    };

    /** Restaurando (vai mandar play): o pre-carregamento nao deve mandar prepare() por cima. */
    static boolean isRestoring() { return restoring; }

    private static void finish() {
        restoring = false;
        H.removeCallbacks(tryPlay);
    }

    private static void save(Context c, boolean playing) {
        android.content.SharedPreferences p = Prefs.get(c);
        if (!p.contains(PREF) || p.getBoolean(PREF, false) != playing) p.edit().putBoolean(PREF, playing).apply();
    }

    private static boolean isInteractive(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Exception e) { return true; }
    }
}
