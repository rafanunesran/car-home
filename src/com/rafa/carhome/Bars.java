package com.rafa.carhome;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * As duas faixas da tela: em cima os manometros do Torque Pro; embaixo relogio + clima (25%)
 * e o player de musica (75%). Usado pela tela inicial e pelo modo de barras flutuantes.
 */
final class Bars {

    interface Actions {
        void configureGauges();
        void gaugeMenu(int index);
        void choosePlaylist();
        void requestLocation();
        void allowMusic();
        void openTank();
        void openApps();
        void openMenu();
        /** 8.6: toque no relogio abre fuso horario + previsao do tempo. */
        default void openWeather() { requestLocation(); }
        /** Botao da lista: no Car Home abre o Spotify no meio / volta ao mapa. */
        default void spotifyButton() { choosePlaylist(); }
        /** 8.2: Spotify sem musica carregada (tela mostrando a ultima musica guardada): tenta pre-carregar. */
        default void spotifyNotReady() {}
        /** 9.4: toque no manometro da marcha abre o ajuste do cambio. */
        default void openGear() { openMenu(); }
    }

    private final Context c;
    private final Actions actions;
    private final Handler ui = new Handler(Looper.getMainLooper());
    final TorqueClient torque = new TorqueClient();
    private HandlerThread bgThread;
    private Handler bg;
    private boolean running;
    /** 10.0: quantas telas estao lendo o OBD2 agora (o servico do tacografo so le quando nenhuma esta). */
    static volatile int active;
    private boolean obdAcquired;

    private LinearLayout top, bottom, gaugeRow;
    private final List<GaugeView> gaugeViews = new ArrayList<>();
    private final Map<String, String> resolved = new HashMap<>();
    private TextView dtcBadge;
    private TextView obdDot, wxLine, wxCity, title, artist, playBtn;
    private ImageView art;
    private PhoneBattery phoneBatt;
    private Bitmap lastArt;
    private long lastWeather;
    private TextClock clock;
    private TextView tzLabel;

    Bars(Context c, Actions actions) {
        this.c = c;
        this.actions = actions;
    }

    // ================================================================ faixa de cima

    View top() {
        if (top != null) { detach(top); return top; }
        top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackground(Ui.card(c, Ui.CARD));
        int p = Ui.dp(c, 4);
        top.setPadding(p, p, p, p);

        gaugeRow = new LinearLayout(c);
        // os manometros ficam numa moldura para o alerta de erro (⚠) aparecer por cima, no topo da faixa
        android.widget.FrameLayout gaugeFrame = new android.widget.FrameLayout(c);
        gaugeFrame.addView(gaugeRow, new android.widget.FrameLayout.LayoutParams(-1, -1));
        dtcBadge = Ui.text(c, "", 15, 0xFF1A1000, true);
        dtcBadge.setGravity(Gravity.CENTER);
        dtcBadge.setSingleLine(true);
        dtcBadge.setBackground(Ui.pill(c, Ui.WARN));
        dtcBadge.setPadding(Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 12), Ui.dp(c, 4));
        dtcBadge.setElevation(Ui.dp(c, 6));
        dtcBadge.setVisibility(View.GONE);
        dtcBadge.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (DtcWatch.alertCount(c) > 0) openErrors(); else openManut(); }
        });
        gaugeFrame.addView(dtcBadge, new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        top.addView(gaugeFrame, new LinearLayout.LayoutParams(0, -1, 1));

        LinearLayout side = new LinearLayout(c);
        side.setOrientation(LinearLayout.VERTICAL);
        obdDot = Ui.text(c, "●", 14, Ui.MUTED, true);
        obdDot.setGravity(Gravity.CENTER);
        obdDot.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!Prefs.direct(c)) return;
                ObdDirect.get(c).reconnectNow();
                android.widget.Toast.makeText(c, "OBD2: tentando conectar de novo...", android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        side.addView(obdDot, new LinearLayout.LayoutParams(-1, 0, 1));
        // Sem botao de apps (o gesto de arrastar para cima ja abre); engrenagem grande para tocar dirigindo.
        TextView gear = Ui.text(c, "⚙", 36, Ui.TEXT, false);
        gear.setGravity(Gravity.CENTER);
        gear.setIncludeFontPadding(false);
        gear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { actions.openMenu(); }
        });
        side.addView(gear, new LinearLayout.LayoutParams(-1, 0, 4));
        top.addView(side, new LinearLayout.LayoutParams(Ui.dp(c, 64), -1));

        rebuildGauges();
        return top;
    }

    void rebuildGauges() {
        if (gaugeRow == null) return;
        gaugeRow.removeAllViews();
        gaugeViews.clear();
        List<Prefs.Gauge> gs = Prefs.gauges(c);
        for (int idx = 0; idx < gs.size(); idx++) {
            final int index = idx;
            GaugeView gv = new GaugeView(c, gs.get(idx));
            gv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (Gear.isGear(gsId(index))) { actions.openGear(); return; }
                    if (Tank.isTank(gsId(index))) { actions.openTank(); return; }
                    if (DtcWatch.alertCount(c) > 0) { openErrors(); return; }
                    if (Prefs.direct(c)) {
                        Intent sc = new Intent(c, ScannerActivity.class);
                        startSafe(sc);
                    } else openPackage(TorqueClient.PKG);
                }
            });
            gv.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { actions.gaugeMenu(index); return true; }
            });
            gaugeViews.add(gv);
        }
        // gaugeViews fica sempre na ordem da lista (os valores chegam por posicao); so a arrumacao muda
        arrange(c, gaugeRow, gaugeViews, Prefs.gaugeLayout(c), Prefs.heroIndex(c, gs));
    }

    /** Arruma os manometros: lado a lado, um em destaque no centro, ou em duas linhas. */
    static void arrange(Context c, LinearLayout row, List<? extends View> views, int layout, int hero) {
        row.removeAllViews();
        int n = views.size();
        if (layout == Prefs.LAYOUT_TWO && n >= 2) {
            row.setOrientation(LinearLayout.VERTICAL);
            int first = (n + 1) / 2;
            LinearLayout a = new LinearLayout(c), b = new LinearLayout(c);
            for (int i = 0; i < n; i++) (i < first ? a : b).addView(views.get(i), new LinearLayout.LayoutParams(0, -1, 1));
            // linha de baixo com o mesmo tamanho de casa da de cima
            if (n - first < first) b.addView(new View(c), new LinearLayout.LayoutParams(0, -1, first - (n - first)));
            row.addView(a, new LinearLayout.LayoutParams(-1, 0, 1));
            row.addView(b, new LinearLayout.LayoutParams(-1, 0, 1));
            return;
        }
        row.setOrientation(LinearLayout.HORIZONTAL);
        if (layout == Prefs.LAYOUT_HERO && n >= 2) {
            int h = Math.max(0, Math.min(n - 1, hero));
            List<View> rest = new ArrayList<>();
            for (int i = 0; i < n; i++) if (i != h) rest.add(views.get(i));
            int left = (rest.size() + 1) / 2;
            for (int i = 0; i < left; i++) row.addView(rest.get(i), new LinearLayout.LayoutParams(0, -1, 1));
            row.addView(views.get(h), new LinearLayout.LayoutParams(0, -1, 2));
            for (int i = left; i < rest.size(); i++) row.addView(rest.get(i), new LinearLayout.LayoutParams(0, -1, 1));
            return;
        }
        for (View v : views) row.addView(v, new LinearLayout.LayoutParams(0, -1, 1));
    }

    /** Abre o scanner direto na aba de codigos de erro, com o ultimo resultado da verificacao. */
    void openErrors() {
        Intent sc = new Intent(c, ScannerActivity.class);
        sc.putExtra(ScannerActivity.EXTRA_ERRORS, true);
        startSafe(sc);
    }

    /** Lista de manutencao (toque no aviso): "Ja fiz hoje" registra no celular; "Lembrar amanha" esconde o aviso. */
    void openManut() {
        if (!(c instanceof android.app.Activity)) return;
        final List<Manut.Item> its = Manut.items(c);
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(c, 20);
        l.setPadding(p, p / 2, p, 0);
        double km = Manut.odo(c);
        TextView head = Ui.text(c, Double.isNaN(km) ? "Informe o km no celular (aba Carro) para a central contar sozinha."
            : Manut.fmtKm(Manut.panelKm(km)) + " km \u00b7 " + Manut.odoText(c), 14, Ui.MUTED, false);
        l.addView(head);
        final android.app.AlertDialog[] dlg = new android.app.AlertDialog[1];
        int shown = 0;
        for (final Manut.Item it : its) {
            if (shown >= 6) break;
            shown++;
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 10));
            LinearLayout tx = new LinearLayout(c);
            tx.setOrientation(LinearLayout.VERTICAL);
            tx.addView(Ui.text(c, it.name, 17, Ui.TEXT, false));
            tx.addView(Ui.text(c, (it.st == 2 ? "\u25cf atrasado \u00b7 " : it.st == 1 ? "\u25cf em breve \u00b7 " : "") + it.text, 14,
                it.st == 2 ? Ui.DANGER : it.st == 1 ? Ui.WARN : Ui.MUTED, false));
            row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            if (it.st > 0) {
                TextView b = Ui.text(c, "\u2714 J\u00e1 fiz", 15, 0xFFFFFFFF, true);
                b.setBackground(Ui.pill(c, Ui.ACCENT));
                b.setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8));
                b.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Manut.done(c, it.id);
                        badgeShown = -1;
                        updateDtcBadge();
                        android.widget.Toast.makeText(c, it.name + ": registrado. Complete valor e oficina no celular.", android.widget.Toast.LENGTH_LONG).show();
                        if (dlg[0] != null) dlg[0].dismiss();
                    }
                });
                row.addView(b);
            }
            l.addView(row);
        }
        for (String d : Manut.docsDue(c)) l.addView(Ui.text(c, "\ud83d\udcc4 " + d, 16, Ui.WARN, false));
        if (its.isEmpty()) l.addView(Ui.text(c, "Nada recebido do celular ainda. Abra a aba Carro no celular pareado.", 15, Ui.MUTED, false));
        android.widget.ScrollView sv = new android.widget.ScrollView(c);
        sv.addView(l);
        dlg[0] = new Dlg(c).setTitle("Manuten\u00e7\u00e3o").setView(sv)
            .setPositiveButton("Fechar", null)
            .setNeutralButton("Abrir Carro", new android.content.DialogInterface.OnClickListener() {
                @Override public void onClick(android.content.DialogInterface d, int w) { if (c instanceof HomeActivity) SettingsMenu.openCarro((HomeActivity) c); }
            })
            .setNegativeButton("Lembrar amanh\u00e3", new android.content.DialogInterface.OnClickListener() {
                @Override public void onClick(android.content.DialogInterface d, int w) { Manut.snooze(c); badgeShown = -1; updateDtcBadge(); }
            }).show();
    }

    private int badgeShown = -1;

    /** Mostra/esconde o ⚠ no topo dos manometros (chamado na thread da tela). */
    private void updateDtcBadge() {
        if (dtcBadge == null) return;
        int n = DtcWatch.alertCount(c);
        String manut = n > 0 ? null : Manut.badge(c);
        int key = n <= 0 ? (manut == null ? 0 : 0x40000000 | manut.hashCode() & 0x3FFFFFFF) : 1 + DtcWatch.version * 64 + n;
        if (key == badgeShown) return;
        badgeShown = key;
        if (n <= 0 && manut != null) {
            dtcBadge.setText(manut);
            dtcBadge.setTextColor(Manut.badgeLate(c) ? 0xFFFFFFFF : 0xFF1A1000);
            dtcBadge.setBackground(Ui.pill(c, Manut.badgeLate(c) ? Ui.DANGER : Ui.WARN));
            dtcBadge.setVisibility(View.VISIBLE);
            return;
        }
        dtcBadge.setTextColor(0xFF1A1000);
        dtcBadge.setBackground(Ui.pill(c, Ui.WARN));
        if (n <= 0) { dtcBadge.setVisibility(View.GONE); return; }
        DtcWatch.Result r = DtcWatch.last(c);
        String first = r == null ? "" : r.first();
        dtcBadge.setText(n == 1 ? "\u26a0 " + first : "\u26a0 " + n + " erros do motor");
        dtcBadge.setVisibility(View.VISIBLE);
    }

    private String gsId(int index) {
        List<Prefs.Gauge> gs = Prefs.gauges(c);
        return index < gs.size() ? gs.get(index).id : "";
    }

    // ================================================================ faixa de baixo

    View bottom() {
        if (bottom != null) { detach(bottom); return bottom; }
        bottom = new LinearLayout(c);
        int gap = Ui.dp(c, 8);

        // ---- esquerda: relogio + clima
        // cartao: bateria do celular em pe a esquerda + coluna do relogio/clima
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.card(c, Ui.CARD));
        int p = Ui.dp(c, 6);
        card.setPadding(p, p, p, p);
        phoneBatt = new PhoneBattery(c);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = Ui.dp(c, 2);
        blp.rightMargin = Ui.dp(c, 4);
        card.addView(phoneBatt, blp);
        LinearLayout wx = new LinearLayout(c);
        wx.setOrientation(LinearLayout.VERTICAL);
        wx.setGravity(Gravity.CENTER);
        card.addView(wx, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout clockRow = new LinearLayout(c);
        clockRow.setGravity(Gravity.CENTER);
        clock = new TextClock(c);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextSize(26);
        clock.setTextColor(Ui.TEXT);
        clock.setIncludeFontPadding(false);
        clock.setGravity(Gravity.CENTER);
        clock.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        clockRow.addView(clock);
        tzLabel = Ui.text(c, "", 11, Ui.ACCENT, true);
        tzLabel.setSingleLine(true);
        tzLabel.setEllipsize(TextUtils.TruncateAt.END);
        tzLabel.setPadding(Ui.dp(c, 5), 0, 0, 0);
        clockRow.addView(tzLabel);
        wx.addView(clockRow);
        applyClockZone();
        wxLine = Ui.text(c, "Clima\u2026", 14, Ui.TEXT, false);
        wxLine.setGravity(Gravity.CENTER);
        wxLine.setSingleLine(true);
        wxLine.setEllipsize(TextUtils.TruncateAt.END);
        wxLine.setPadding(0, Ui.dp(c, 4), 0, 0);
        wx.addView(wxLine, new LinearLayout.LayoutParams(-1, -2));
        wxCity = Ui.text(c, "", 12, Ui.MUTED, false);
        wxCity.setGravity(Gravity.CENTER);
        wxCity.setSingleLine(true);
        wxCity.setEllipsize(TextUtils.TruncateAt.END);
        wx.addView(wxCity, new LinearLayout.LayoutParams(-1, -2));
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!hasLocationPermission()) actions.requestLocation();
                else { lastWeather = 0; refreshWeather(); actions.openWeather(); }
            }
        });
        bottom.addView(card, new LinearLayout.LayoutParams(0, -1, 25));

        // ---- meio: botao simples dos apps (o espaco sai do player)
        TextView apps = Ui.button(c, "\u25A6", Ui.CARD, Ui.TEXT);
        apps.setTextSize(30);
        apps.setPadding(0, 0, 0, 0);
        apps.setBackground(Ui.card(c, Ui.CARD));
        apps.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { actions.openApps(); }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, -1, 10);
        alp.leftMargin = gap;
        bottom.addView(apps, alp);

        // ---- direita: player
        LinearLayout pl = new LinearLayout(c);
        pl.setGravity(Gravity.CENTER_VERTICAL);
        pl.setBackground(Ui.card(c, Ui.CARD));
        pl.setPadding(p, p, p, p);
        art = new ImageView(c);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackground(Ui.card(c, Ui.CARD_2));
        art.setClipToOutline(true);
        pl.addView(art, new LinearLayout.LayoutParams(Ui.dp(c, 64), -1));

        LinearLayout info = new LinearLayout(c);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 4), 0);
        title = Ui.text(c, "", 16, Ui.TEXT, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        artist = Ui.text(c, "", 13, Ui.MUTED, false);
        artist.setSingleLine(true);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        artist.setPadding(0, Ui.dp(c, 4), 0, 0);
        info.addView(title, new LinearLayout.LayoutParams(-1, -2));
        info.addView(artist, new LinearLayout.LayoutParams(-1, -2));
        View.OnClickListener openPlayer = new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!MediaListener.isAllowed(c)) actions.allowMusic();
                else openPackage(Prefs.SPOTIFY);
            }
        };
        info.setOnClickListener(openPlayer);
        art.setOnClickListener(openPlayer);
        pl.addView(info, new LinearLayout.LayoutParams(0, -1, 1));

        // Voltar (substitui a barra de baixo da ADAK quando ela for desativada). Volume saiu na 7.1:
        // a central ja tem botoes fisicos de volume.
        if (Prefs.get(c).getBoolean("own_controls", false) && !DockService.wanted(c)) {
            pl.addView(ctrlButton("↩", 0), square());
        }
        pl.addView(mediaButton("⏮", KeyEvent.KEYCODE_MEDIA_PREVIOUS), square());
        playBtn = mediaButton("▶", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        pl.addView(playBtn, square());
        pl.addView(mediaButton("⏭", KeyEvent.KEYCODE_MEDIA_NEXT), square());
        TextView list = Ui.button(c, "☰", Ui.SPOTIFY, 0xFF06140B);
        list.setTextSize(20);
        list.setPadding(0, 0, 0, 0);
        list.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { actions.spotifyButton(); }
        });
        // toque longo: playlists salvas (tocar direto sem abrir o Spotify)
        list.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { actions.choosePlaylist(); return true; }
        });
        listBtn = list;
        pl.addView(list, square());

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 65);
        lp.leftMargin = gap;
        bottom.addView(pl, lp);
        return bottom;
    }

    private TextView listBtn;

    /** Spotify aberto no meio: o botao da lista vira "voltar ao mapa". */
    void setSpotifyShown(boolean shown) {
        if (listBtn == null) return;
        listBtn.setText(shown ? "\uD83D\uDDFA" : "☰");
        listBtn.setBackground(Ui.pill(c, shown ? Ui.WAZE : Ui.SPOTIFY));
    }

    private LinearLayout.LayoutParams square() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Ui.dp(c, 52), -1);
        l.leftMargin = Ui.dp(c, 6);
        l.topMargin = l.bottomMargin = Ui.dp(c, 2);
        return l;
    }

    /** dir 0 = voltar (pelo servico de acessibilidade); -1/+1 = volume da musica com o controle na tela. */
    private TextView ctrlButton(String glyph, final int dir) {
        TextView b = Ui.button(c, glyph, Ui.CARD_2, Ui.TEXT);
        b.setTextSize(18);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (dir == 0) {
                    if (!HomeGuard.back()) android.widget.Toast.makeText(c, "Ative o Car Home na Acessibilidade para o voltar funcionar", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                try {
                    android.media.AudioManager am = (android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
                    am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                        dir > 0 ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER,
                        android.media.AudioManager.FLAG_SHOW_UI);
                } catch (Exception ignored) {}
            }
        });
        return b;
    }

    private TextView mediaButton(String glyph, final int key) {
        TextView b = Ui.button(c, glyph, Ui.CARD_2, Ui.TEXT);
        b.setTextSize(20);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { media(key); }
        });
        return b;
    }

    private void media(int key) {
        MediaController mc = MediaListener.current(c);
        if (mc != null) {
            MediaController.TransportControls t = mc.getTransportControls();
            if (key == KeyEvent.KEYCODE_MEDIA_NEXT) t.skipToNext();
            else if (key == KeyEvent.KEYCODE_MEDIA_PREVIOUS) t.skipToPrevious();
            else {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) t.pause(); else t.play();
            }
        } else if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && isInstalled(Prefs.SPOTIFY)) {
            // Spotify fechado: pede para ele tocar (continua a ultima musica) sem abrir a tela dele
            MediaListener.sendKeyToSpotify(c, KeyEvent.KEYCODE_MEDIA_PLAY);
        } else {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        }
        ui.postDelayed(pollMedia, 300);
    }

    // ================================================================ ciclo

    void start() {
        if (running) return;
        running = true;
        active++;
        if (bgThread == null) {
            bgThread = new HandlerThread("carhome-bg");
            bgThread.start();
            bg = new Handler(bgThread.getLooper());
        }
        if (Prefs.direct(c)) { ObdDirect.get(c).acquire(); obdAcquired = true; }
        else if (isInstalled(TorqueClient.PKG)) torque.bind(c);
        bg.post(pollTorque);
        bg.post(pollGear);
        MediaListener.rebind(c);
        ui.post(pollMedia);
        Remote.get(c).start();
        refreshWeather();
        PhoneBattery.onChange = new Runnable() { @Override public void run() { ui.post(phoneTimer); } };
        ui.post(phoneTimer);
    }

    /** Bateria do celular: atualiza quando chega noticia e a cada 20 s (fica sempre visivel). */
    private final Runnable phoneTimer = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(this);
            if (phoneBatt != null) phoneBatt.refresh();
            if (running) ui.postDelayed(this, 20000);
        }
    };

    void stop() {
        if (running) active = Math.max(0, active - 1);
        running = false;
        ui.removeCallbacks(pollMedia);
        ui.removeCallbacks(phoneTimer);
        // 9.8: o clima nao continua buscando (nem o GPS ligado) com a tela fora de vista
        ui.removeCallbacks(weatherTimer);
        stopLocation();
        if (bg != null) bg.removeCallbacksAndMessages(null);
        torque.unbind(c);
        if (obdAcquired) { ObdDirect.get(c).release(); obdAcquired = false; }
    }

    /** Chamado quando muda entre Torque Pro e conexao direta. */
    void restart() {
        stop();
        resolved.clear();
        tqRateId = null;
        rebuildGauges();
        start();
    }

    void destroy() {
        stop();
        if (bgThread != null) bgThread.quitSafely();
        bgThread = null;
    }

    // ================================================================ Torque

    private final Runnable pollTorque = new Runnable() {
        @Override public void run() {
            if (!running) return;
            final List<Prefs.Gauge> gs = Prefs.gauges(c);
            if (Prefs.direct(c)) {
                ObdDirect o = ObdDirect.get(c);
                final int st = o.state;
                final float[] dv = new float[gs.size()];
                for (int i = 0; i < dv.length; i++) dv[i] = o.value(gs.get(i).id);
                Remote.get(c).feed(gs, dv, st);
                // 9.0: todos os sensores (pagina "Todos os sensores ao vivo" e celular)
                LiveSensors.directTick(c, o);
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (obdDot != null) obdDot.setTextColor(st == ObdDirect.ECU_OK ? Ui.OK : st == ObdDirect.OFF ? Ui.DANGER : Ui.WARN);
                        updateDtcBadge();
                        for (int i = 0; i < gaugeViews.size(); i++) gaugeViews.get(i).setValue(i < dv.length ? dv[i] : Float.NaN);
                    }
                });
                if (bg != null) bg.postDelayed(this, 500);
                return;
            }
            final boolean bound = torque.isBound();
            final boolean ecu = bound && torque.isConnectedToEcu();
            float[] vals = null;
            if (ecu) {
                boolean tank = Tank.active(c);
                for (Prefs.Gauge g : gs) if (Tank.isTank(g.id)) tank = true;
                // pede ao Torque os sensores dos manometros e, para o tanque, velocidade e vazao
                // e o consumo que o proprio Torque calcula ("Fuel flow rate/hour"), para a media bater com a dele
                String tqRate = tank ? torqueFuelRate() : null;
                boolean gear = Gear.wanted(c);
                String[] extra;
                if (!tank) extra = new String[] {"0D", "0C"}; // 10.0: rotacao para o tacografo
                else if (!gear) extra = new String[] {"0D", "10", "0B", "0F", "0C", "52"};
                else {
                    // 10.5: fila curta no Torque para a marcha nao atrasar: ar admitido so se o Torque nao
                    // der a vazao pronta; etanol e temperatura mudam devagar, de 10 em 10 s
                    List<String> x = new ArrayList<>(java.util.Arrays.asList("0D", "0C", "04", "11"));
                    if (tqRate == null) x.addAll(java.util.Arrays.asList("10", "0B", "0F"));
                    if (slowTick++ % 10 < 2) x.addAll(java.util.Arrays.asList("52", "05"));
                    extra = x.toArray(new String[0]);
                }
                int nx = extra.length + (tqRate != null ? 1 : 0);
                String[] ids = new String[gs.size() + nx];
                for (int i = 0; i < gs.size(); i++) ids[i] = Tank.isTank(gs.get(i).id) ? resolve("?0d") : resolve(gs.get(i).id);
                for (int k = 0; k < extra.length; k++) ids[gs.size() + k] = resolve("?" + extra[k].toLowerCase(Locale.ROOT));
                if (tqRate != null) ids[ids.length - 1] = tqRate;
                float[] all = torque.values(ids);
                if (all != null && all.length >= gs.size()) {
                    vals = new float[gs.size()];
                    for (int i = 0; i < gs.size(); i++) vals[i] = Sensors.convert(gs.get(i).conv, all[i]);
                    if (tank && all.length >= ids.length) {
                        Map<String, Float> m = new HashMap<>();
                        for (int k = 0; k < extra.length; k++) m.put(extra[k], all[gs.size() + k]);
                        if (gear) for (String s : new String[] {"52", "05"}) {
                            if (m.containsKey(s)) slow.put(s, m.get(s)); else if (slow.containsKey(s)) m.put(s, slow.get(s));
                        }
                        // o Torque devolve 0 para o que o carro nao tem
                        Float maf = m.get("10"), rpm = m.get("0C"), eth = m.get("52");
                        if (maf != null && maf <= 0 && rpm != null && rpm > 0) m.remove("10");
                        if (eth != null && eth <= 0) m.remove("52");
                        if (tqRate != null) {
                            float r = all[ids.length - 1] * tqRateScale;
                            // 7.7: usa sempre a vazao do Torque (inclusive 0, corte de combustivel), igual a media dele
                            if (r >= 0 && !Float.isNaN(r)) m.put(Tank.TORQUE_RATE, r);
                        }
                        Tank.feed(c, m);
                    }
                    for (int i = 0; i < gs.size(); i++) if (Tank.isTank(gs.get(i).id)) vals[i] = Tank.value(c, gs.get(i).id);
                    // 9.0: sem o tanque o hodometro tambem conta pela velocidade
                    if (!tank && all.length > gs.size()) Manut.feedSpeed(c, all[gs.size()]);
                    // 10.0: tacografo (velocidade e rotacao; extra[0] = 0D, 0C logo depois ou no indice 4)
                    if (all.length >= gs.size() + extra.length) {
                        int ir = java.util.Arrays.asList(extra).indexOf("0C");
                        Tacho.feed(c, all[gs.size()], ir < 0 ? Float.NaN : all[gs.size() + ir]);
                    }
                }
                long nowMs = System.currentTimeMillis();
                if (!tqEcuPrev || nowMs >= tqNextOdo) {
                    // 9.0: ao ligar o carro (e a cada 5 min) confere o km com a ECU e manda ao celular.
                    // 10.6: o Torque devolve o valor guardado e so entao le de novo, e um valor velho puxava
                    // o km para tras: pede agora e usa a resposta 6 s depois
                    tqNextOdo = nowMs + 5 * 60000L;
                    tqReadOdo = nowMs + 6000;
                    torque.values(new String[] {resolve("?a6"), resolve("?31")});
                } else if (tqReadOdo > 0 && nowMs >= tqReadOdo) {
                    tqReadOdo = 0;
                    float[] od = torque.values(new String[] {resolve("?a6"), resolve("?31")});
                    if (od != null && od.length >= 2) {
                        // o Torque devolve 0 para o que o carro nao tem
                        float odometer = od[0] > 0 ? od[0] : Float.NaN, dcc = od[1] > 0 ? od[1] : Float.NaN;
                        if (Manut.fromCar(c, odometer, dcc)) Remote.get(c).odoChanged();
                    }
                }
            }
            // 9.0: todos os sensores do Torque medindo o tempo inteiro (pagina e celular)
            if (ecu) LiveSensors.torqueTick(c, torque);
            tqEcuPrev = ecu;
            final float[] v = vals;
            Remote.get(c).feed(gs, v, ecu ? ObdDirect.ECU_OK : bound ? ObdDirect.ADAPTER_OK : ObdDirect.OFF);
            ui.post(new Runnable() {
                @Override public void run() {
                    if (obdDot != null) obdDot.setTextColor(!bound ? Ui.MUTED : ecu ? Ui.OK : Ui.WARN);
                    updateDtcBadge();
                    for (int i = 0; i < gaugeViews.size(); i++) {
                        gaugeViews.get(i).setValue(v != null && i < v.length ? v[i] : Float.NaN);
                    }
                }
            });
            if (bg != null) bg.postDelayed(this, 1000);
        }
    };

    private int slowTick;
    private final Map<String, Float> slow = new HashMap<>();

    /** 10.5: com a marcha na tela, velocidade e rotacao 4x por segundo; o resto continua a cada 1 s. */
    private final Runnable pollGear = new Runnable() {
        @Override public void run() {
            if (!running) return;
            final List<Prefs.Gauge> gs = Prefs.gauges(c);
            boolean on = Gear.wanted(c);
            if (on) {
                if (!Prefs.direct(c) && tqEcuPrev) {
                    float[] v = torque.values(new String[] {resolve("?0d"), resolve("?0c")});
                    if (v != null && v.length >= 2) Gear.feed(c, v[0], v[1]);
                }
                final float g = Gear.value(c, Gear.GEAR);
                if (Prefs.direct(c) || tqEcuPrev) ui.post(new Runnable() {
                    @Override public void run() {
                        for (int i = 0; i < gaugeViews.size() && i < gs.size(); i++) {
                            if (Gear.isGear(gs.get(i).id) && gaugeViews.get(i).cfg.id.equals(gs.get(i).id)) gaugeViews.get(i).setValue(g);
                        }
                    }
                });
            }
            if (bg != null) bg.postDelayed(this, on ? 250 : 2000);
        }
    };

    private boolean tqEcuPrev;
    private long tqNextOdo, tqReadOdo;

    private static final String NO_RATE = "";
    private String tqRateId;
    private float tqRateScale = 1f;

    /**
     * ID do sensor calculado do Torque "Fuel flow rate/hour" (vazao de combustivel que ele usa nas
     * medias dele), procurado pelo nome; null se o Torque nao tiver. Em gal/h converte para L/h.
     */
    private String torqueFuelRate() {
        if (tqRateId != null) return tqRateId == NO_RATE ? null : tqRateId;
        String[] all = torque.listAllPids();
        if (all == null || all.length == 0) return null; // Torque ainda nao respondeu: tenta de novo depois
        String[] info = torque.pidInformation(all);
        tqRateId = NO_RATE;
        if (info != null) {
            for (int i = 0; i < info.length && i < all.length; i++) {
                if (info[i] == null) continue;
                String[] f = info[i].split(",");
                String name = f[0].trim().toLowerCase(Locale.ROOT);
                if (!name.startsWith("fuel flow rate/hour")) continue;
                tqRateId = all[i];
                String unit = f.length > 2 ? f[2].trim().toLowerCase(Locale.ROOT) : "";
                tqRateScale = unit.contains("gal") ? 3.785412f : unit.startsWith("cc") || unit.startsWith("ml") ? 0.001f : 1f;
                break;
            }
        }
        return tqRateId == NO_RATE ? null : tqRateId;
    }

    /** Manometros padrao guardam "?0d" ate o Torque informar o ID completo do PID. */
    private String resolve(String id) {
        if (!id.startsWith("?")) return id;
        String r = resolved.get(id);
        if (r != null) return r;
        String hex = id.substring(1);
        String[] all = torque.listAllPids();
        if (all != null) {
            for (String s : all) {
                String head = s.split(",")[0].trim();
                if (head.equalsIgnoreCase(hex) || head.equalsIgnoreCase("01" + hex)) { r = s; break; }
            }
        }
        if (r == null) {
            // 9.8: o Torque ainda nao mandou a lista: usa o PID curto agora, mas procura de novo na proxima leitura
            if (all == null || all.length == 0) return hex;
            r = hex;
        }
        resolved.put(id, r);
        return r;
    }

    // ================================================================ musica

    private final Runnable pollMedia = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(this);
            if (!running || title == null) return;
            if (!MediaListener.isAllowed(c)) {
                title.setText("Mostrar a música do Spotify");
                artist.setText("Toque aqui para liberar o acesso");
                setArt(null);
                playBtn.setText("▶");
            } else {
                MediaController mc = MediaListener.current(c);
                MediaMetadata md = mc == null ? null : mc.getMetadata();
                String t0 = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
                boolean spotifyOrNone = mc == null || Prefs.SPOTIFY.equals(mc.getPackageName());
                if ((md == null || t0 == null || t0.isEmpty()) && spotifyOrNone) {
                    // 8.2: Spotify ainda sem musica (carro acabou de ligar): mostra a ultima musica guardada
                    // (capa + nome) e pede para o Spotify carregar ela, sem tocar.
                    android.content.SharedPreferences p = Prefs.get(c);
                    String lt = p.getString("last_song_title", null);
                    if (lt != null) {
                        title.setText(lt);
                        artist.setText(p.getString("last_song_artist", ""));
                        if (lastArt == null || savedArtShown) setArt(savedArt());
                        savedArtShown = true;
                    } else {
                        title.setText("Spotify");
                        artist.setText("Toque ▶ para tocar ou aqui para abrir");
                        setArt(null);
                    }
                    actions.spotifyNotReady();
                } else if (md == null) {
                    title.setText("Spotify");
                    artist.setText("Toque ▶ para tocar ou aqui para abrir");
                    setArt(null);
                } else {
                    savedArtShown = false;
                    String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                    String a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                    if (Prefs.SPOTIFY.equals(mc.getPackageName())) rememberSong(t, a);
                    title.setText(t == null ? "" : t);
                    artist.setText(a == null ? "" : a);
                    Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                    if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
                    if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                    if (b != null) setArt(b);
                    else {
                        String u = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
                        if (u == null) u = md.getString(MediaMetadata.METADATA_KEY_ART_URI);
                        if (u == null) u = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
                        loadArt(u);
                    }
                }
                PlaybackState st = mc == null ? null : mc.getPlaybackState();
                boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
                playBtn.setText(playing ? "⏸" : "▶");
                SpotifyResume.observe(c, mc); // 8.6: lembra se estava tocando ou pausado
            }
            ui.postDelayed(this, 1000);
        }
    };

    private String artUri;
    private Bitmap artUriBitmap;

    /** Capa por endereco (alguns players mandam so o link da imagem). */
    private void loadArt(final String uri) {
        if (uri == null || uri.isEmpty()) { setArt(null); return; }
        if (uri.equals(artUri)) { if (artUriBitmap != null) setArt(artUriBitmap); return; }
        if (bg == null) return; // sem a linha de fundo: tenta de novo na proxima leitura
        artUri = uri;
        artUriBitmap = null;
        bg.post(new Runnable() {
            @Override public void run() {
                Bitmap b = null;
                java.net.HttpURLConnection h = null;
                try {
                    java.io.InputStream in;
                    if (uri.startsWith("http")) {
                        h = (java.net.HttpURLConnection) new java.net.URL(uri).openConnection();
                        h.setConnectTimeout(5000);
                        h.setReadTimeout(5000);
                        in = h.getInputStream();
                    } else in = c.getContentResolver().openInputStream(android.net.Uri.parse(uri));
                    b = android.graphics.BitmapFactory.decodeStream(in);
                    in.close();
                } catch (Throwable ignored) { // inclui falta de memoria com capa gigante
                } finally { if (h != null) h.disconnect(); }
                final Bitmap fb = b;
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (!uri.equals(artUri)) return;
                        artUriBitmap = fb;
                        setArt(fb);
                    }
                });
            }
        });
    }

    // ---- 8.2: ultima musica do Spotify guardada (aparece ao ligar o carro, antes do Spotify carregar)
    private boolean savedArtShown;
    private Bitmap savedArtCache;
    private String savedArtKey;

    private java.io.File savedArtFile() { return new java.io.File(c.getFilesDir(), "last_song_art.jpg"); }

    private Bitmap savedArt() {
        if (savedArtCache == null) {
            try { savedArtCache = android.graphics.BitmapFactory.decodeFile(savedArtFile().getPath()); } catch (Exception ignored) {}
        }
        return savedArtCache;
    }

    private void rememberSong(String t, String a) {
        if (t == null || t.isEmpty()) return;
        android.content.SharedPreferences p = Prefs.get(c);
        if (!t.equals(p.getString("last_song_title", null)) || !(a == null ? "" : a).equals(p.getString("last_song_artist", ""))) {
            p.edit().putString("last_song_title", t).putString("last_song_artist", a == null ? "" : a).apply();
        }
    }

    /** Guarda a capa atual (pequena) para mostrar na proxima vez que o carro ligar. */
    private void rememberArt(final Bitmap b) {
        if (b == null || savedArtShown) return;
        String key = Prefs.get(c).getString("last_song_title", "") + "|" + b.getWidth() + "x" + b.getHeight();
        if (key.equals(savedArtKey)) return;
        savedArtKey = key;
        savedArtCache = b;
        if (bg == null) return;
        bg.post(new Runnable() {
            @Override public void run() {
                try {
                    Bitmap s = b;
                    int max = 300;
                    if (b.getWidth() > max || b.getHeight() > max) {
                        float k = (float) max / Math.max(b.getWidth(), b.getHeight());
                        s = Bitmap.createScaledBitmap(b, Math.max(1, (int) (b.getWidth() * k)), Math.max(1, (int) (b.getHeight() * k)), true);
                    }
                    java.io.File tmp = new java.io.File(c.getFilesDir(), "last_song_art.tmp");
                    java.io.FileOutputStream o = new java.io.FileOutputStream(tmp);
                    s.compress(Bitmap.CompressFormat.JPEG, 85, o);
                    o.close();
                    tmp.renameTo(savedArtFile());
                } catch (Exception ignored) {}
            }
        });
    }

    private void setArt(Bitmap b) {
        if (b == lastArt) return;
        lastArt = b;
        if (!savedArtShown) {
            MediaController mc = MediaListener.current(c);
            if (b != null && mc != null && Prefs.SPOTIFY.equals(mc.getPackageName())) rememberArt(b);
        }
        if (b != null) art.setImageBitmap(b);
        else art.setImageDrawable(null);
    }

    /** Toca uma playlist/album do Spotify. uri no formato spotify:playlist:ID */
    void playUri(String uri) {
        MediaController mc = MediaListener.current(c);
        if (mc != null && Prefs.SPOTIFY.equals(mc.getPackageName())) {
            try {
                mc.getTransportControls().playFromUri(android.net.Uri.parse(uri), new Bundle());
                return;
            } catch (Exception ignored) {}
        }
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri));
        i.setPackage(Prefs.SPOTIFY);
        startSafe(i);
    }

    // ================================================================ clima

    boolean hasLocationPermission() {
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** 8.6: relogio no fuso escolhido (pref tz; vazio = o do aparelho), com o nome curto ao lado. */
    void applyClockZone() {
        if (clock == null) return;
        String tz = Prefs.get(c).getString("tz", "");
        clock.setTimeZone(tz.isEmpty() ? null : tz);
        String name = Prefs.get(c).getString("tz_name", "");
        tzLabel.setText(tz.isEmpty() ? "" : "\uD83C\uDF10 " + (name.isEmpty() ? tz.substring(tz.lastIndexOf('/') + 1).replace('_', ' ') : name));
        tzLabel.setVisibility(tz.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private final Runnable weatherTimer = new Runnable() {
        @Override public void run() { refreshWeather(); }
    };

    void refreshWeather() {
        ui.removeCallbacks(weatherTimer);
        ui.postDelayed(weatherTimer, 30 * 60 * 1000L);
        if (wxLine == null) return;
        if (!hasLocationPermission()) {
            wxLine.setText("Ativar clima");
            wxCity.setText("toque aqui");
            return;
        }
        if (System.currentTimeMillis() - lastWeather < 10 * 60 * 1000L) return;
        Location loc = lastLocation();
        if (loc != null) { fetchWeather(loc.getLatitude(), loc.getLongitude()); return; }
        float lat = Prefs.get(c).getFloat("lat", Float.NaN), lon = Prefs.get(c).getFloat("lon", Float.NaN);
        if (!Float.isNaN(lat)) fetchWeather(lat, lon);
        requestOneLocation();
    }

    private Location lastLocation() {
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            return best;
        } catch (SecurityException e) {
            return null;
        }
    }

    /** 9.8: um pedido de localizacao por vez. Antes cada atualizacao do clima (30 min) somava mais um
     *  pedido em cada provedor, que ficavam ligados para sempre quando nao vinha posicao (GPS sem sinal). */
    private LocationListener locListener;
    private final Runnable locTimeout = new Runnable() { @Override public void run() { stopLocation(); } };

    private void stopLocation() {
        ui.removeCallbacks(locTimeout);
        if (locListener == null) return;
        try { ((LocationManager) c.getSystemService(Context.LOCATION_SERVICE)).removeUpdates(locListener); } catch (Exception ignored) {}
        locListener = null;
    }

    private void requestOneLocation() {
        stopLocation();
        try {
            final LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            locListener = new LocationListener() {
                @Override public void onLocationChanged(Location l) {
                    stopLocation();
                    fetchWeather(l.getLatitude(), l.getLongitude());
                }
                @Override public void onStatusChanged(String s, int i, Bundle b) {}
                @Override public void onProviderEnabled(String s) {}
                @Override public void onProviderDisabled(String s) {}
            };
            for (String p : lm.getProviders(true)) {
                if (LocationManager.PASSIVE_PROVIDER.equals(p)) continue;
                lm.requestLocationUpdates(p, 0, 0, locListener, Looper.getMainLooper());
            }
            ui.postDelayed(locTimeout, 2 * 60000L);
        } catch (Exception ignored) { stopLocation(); }
    }

    private void fetchWeather(final double lat, final double lon) {
        Prefs.get(c).edit().putFloat("lat", (float) lat).putFloat("lon", (float) lon).apply();
        if (bg == null) return;
        bg.post(new Runnable() {
            @Override public void run() {
                Weather w = null;
                try { w = Weather.fetch(lat, lon); } catch (Exception ignored) {}
                String city = null;
                try {
                    List<Address> a = new Geocoder(c, new Locale("pt", "BR")).getFromLocation(lat, lon, 1);
                    if (a != null && !a.isEmpty()) {
                        city = a.get(0).getLocality();
                        if (city == null) city = a.get(0).getSubAdminArea();
                    }
                } catch (Exception ignored) {}
                final Weather fw = w;
                final String fc = city;
                if (city != null) Prefs.get(c).edit().putString("wx_city", city).apply();
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (fw == null) {
                            if (lastWeather == 0) { wxLine.setText("Sem internet"); wxCity.setText("toque para tentar"); }
                            return;
                        }
                        lastWeather = System.currentTimeMillis();
                        wxLine.setText(fw.icon() + " " + Math.round(fw.temp) + "°  " + fw.label());
                        String range = Math.round(fw.max) + "°/" + Math.round(fw.min) + "°";
                        wxCity.setText(fc == null ? range : fc + " · " + range);
                    }
                });
            }
        });
    }

    // ================================================================ utilitarios

    private static void detach(View v) {
        if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    boolean isInstalled(String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    void openPackage(String pkg) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + pkg));
        startSafe(i);
    }

    void startSafe(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(i); } catch (Exception ignored) {}
    }
}
