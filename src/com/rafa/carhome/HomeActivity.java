package com.rafa.carhome;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tela inicial: faixa de manometros (10%), mapa/Waze no meio (80%), relogio+clima e player (10%).
 * Arrastar para cima abre a lista de apps.
 */
public class HomeActivity extends Activity implements Bars.Actions {

    static final String EXTRA_ACTION = "carhome.action";
    private static final int REQ_LOCATION = 21, REQ_BT = 22;

    Bars bars;
    private FrameLayout mapArea;
    private TextView mapStatus;
    private final Handler ui = new Handler(Looper.getMainLooper());
    long lastWazeLaunch;
    private GestureDetector swipe;

    // ---------------------------------------------------------------- ciclo de vida

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        bars = new Bars(this, this);
        Remote.onGaugesChanged = gaugesListener;
        swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dy = e2.getY() - e1.getY(), dx = e2.getX() - e1.getX();
                if (dy < -Ui.dp(HomeActivity.this, 80) && Math.abs(dy) > Math.abs(dx) * 1.5f) {
                    openApps();
                    return true;
                }
                return false;
            }
        });
        buildUi();
        applyHideBars();
        watchNetwork();
        Volume.watch(this); // 9.8
        handleAction(getIntent());
        // 8.0: carro ligado de novo (tela acende): pre-carrega o Spotify
        try {
            android.content.IntentFilter f = new android.content.IntentFilter(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_USER_PRESENT);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screenOn, f);
        } catch (Exception ignored) {}
        // 8.6: central acabou de ligar: o Spotify volta tocando se estava tocando quando o carro desligou
        spotifyOnMiddle = false; // tela nova comeca com o mapa no meio
        if (!spotifyRestoredOnce) { spotifyRestoredOnce = true; SpotifyResume.restore(this); WazeResume.restore(this); }
    }

    private static boolean spotifyRestoredOnce;

    /** Celular mudou os manometros: redesenha (removido no onDestroy para nao segurar a tela antiga). */
    private final Runnable gaugesListener = new Runnable() { @Override public void run() { if (bars != null) bars.rebuildGauges(); } };

    private final android.content.BroadcastReceiver screenOn = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) {
            // 8.6: guarda/restaura o estado do Spotify (tocando ou pausado) entre desligar e ligar o carro
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) { SpotifyResume.onScreenOff(); WazeResume.onScreenOff(); return; }
            if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) { SpotifyResume.restore(HomeActivity.this); WazeResume.restore(HomeActivity.this); }
            // 8.2: carro religado: novas tentativas (o Spotify as vezes demora para aceitar)
            spotifyTries = 0; spotifyPrepAt = 0;
            maybeLaunchSpotifyInBackground(3000);
        }
    };

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        // Home apertado (ou volta pelo HomeGuard) com o Spotify no meio: volta para o mapa
        if (spotifyMiddle && i != null && i.getStringExtra(EXTRA_ACTION) == null) backToMap();
        handleAction(i);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        buildUi();
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        shown = true;
        HomeGuard.cancelHideWaze();
        bars.start();
        boolean torqueBefore = torqueLaunched;
        spotifyTries = 0;
        maybeLaunchTorqueInBackground();
        // 8.0: pre-carrega o Spotify em silencio (tambem quando o carro e ligado de novo) (depois do Torque, se ele acabou de abrir)
        maybeLaunchSpotifyInBackground(!torqueBefore && torqueLaunched ? 4500 : 1500);
        Updater.autoCheck(this);
        // 7.4: o Car Home nunca pede permissao de Bluetooth.
    }

    @Override protected void onResume() {
        super.onResume();
        bars.rebuildGauges(); // pode ter mudado em "Personalizar manometros"
        syncOverlay();
        ui.postDelayed(new Runnable() { @Override public void run() { syncDock(); } }, 300);
        updateMapStatus();
        GuardService.sync(this);
        TachoService.sync(this); // 10.0
        GuardService.coverOff();
        if (guardSetupPending) {
            guardSetupPending = false;
            setupGuard(); // mostra o que ja esta ok e o proximo passo
        } else if (!guardActive() && !Prefs.get(this).getBoolean("asked_guard2", false)) {
            Prefs.get(this).edit().putBoolean("asked_guard2", true).apply();
            setupGuard();
        } else if (a11yLostWarn()) {
            // 8.4: a central desligou a Acessibilidade e o Car Home nao conseguiu religar sozinho
        } else if (!bars.hasLocationPermission() && !Prefs.get(this).getBoolean("asked_location", false)) {
            Prefs.get(this).edit().putBoolean("asked_location", true).apply();
            requestLocation();
        }
        // Waze sempre aberto no meio: tenta logo ao aparecer e depois o "vigia" mantem aberto.
        ui.postDelayed(new Runnable() { @Override public void run() { keepWaze(true); } }, 500);
        ui.removeCallbacks(wazeKeeper);
        ui.postDelayed(wazeKeeper, 2000);
    }

    @Override protected void onPause() {
        super.onPause();
    }

    /** A cada 2 s: se o Car Home esta com o foco (ou seja, o Waze nao esta na frente) e nao ha menu aberto, reabre o Waze. */
    private final Runnable wazeKeeper = new Runnable() {
        @Override public void run() {
            keepWaze(false);
            ui.postDelayed(this, 2000);
        }
    };

    private boolean visible;
    /** Car Home na tela (para o HomeGuard saber se pode tirar o Waze da frente). */
    static volatile boolean shown;

    /** Area onde o Waze foi aberto pela ultima vez (posicao da janela). */
    static Rect wazeBounds(android.content.Context c) {
        return Rect.unflattenFromString(Prefs.get(c).getString("waze_rect", ""));
    }

    /** Nada do Car Home na frente do mapa: sem dialogo/menu aberto e com o Car Home na tela. */
    private boolean freeForWaze() { return visible && Dlg.open == 0 && !isFinishing() && wazeShouldStay(); }

    private void keepWaze(boolean now) {
        if (!freeForWaze() || !hasWindowFocus()) return;
        // 9.8: mexendo no volume da central o foco vai e volta; nao e motivo para reabrir o Waze
        if (Volume.busy()) return;
        if (!now && System.currentTimeMillis() - lastWazeLaunch < 4000) return;
        // 9.8: o Waze ja esta aparecendo no meio: nao abre de novo (abrir de novo fazia o Waze recarregar)
        if (!wazeOpenedOffline && Boolean.TRUE.equals(HomeGuard.wazeOnScreen())) return;
        if (wazeOpenedOffline && online()) { restartWaze(); return; }
        // Abre mesmo sem internet; quando a rede subir, reinicia o Waze para ele ficar online.
        if (!online()) { wazeOpenedOffline = true; wazeOfflineAt = System.currentTimeMillis(); }
        openWaze(null);
    }

    // ---------------------------------------------------------------- internet

    private boolean wazeOpenedOffline;
    private android.net.ConnectivityManager.NetworkCallback netCb;

    private boolean online() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Exception e) { return true; }
    }

    /** Quando a internet volta, se o Waze foi aberto sem rede, reinicia o Waze no meio para ele sair do "offline". */
    private void watchNetwork() {
        if (netCb != null) return;
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            netCb = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities nc) {
                    if (!nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return;
                    ui.post(new Runnable() { @Override public void run() { onOnline(); } });
                }
                // Perder o sinal no caminho NAO marca o Waze para reiniciar: ele reconecta sozinho e a rota continua.
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (Exception ignored) { netCb = null; }
    }

    private void onOnline() {
        // Internet voltou: so mexe no Waze se o Car Home estiver na tela e sem menu aberto
        // (senao o Waze pulava por cima de outros apps); fica pendente para quando o Car Home voltar.
        if (!wazeOpenedOffline) { keepWaze(true); return; }
        if (freeForWaze()) restartWaze();
    }

    private long wazeOfflineAt;

    private void restartWaze() {
        wazeOpenedOffline = false;
        // So reinicia logo depois de ligar a central (antes de dar tempo de montar uma rota);
        // depois de 3 min o Waze ja pode estar navegando e reiniciar faria perder a rota.
        if (System.currentTimeMillis() - wazeOfflineAt > 180000) { keepWaze(true); return; }
        Intent i = getPackageManager().getLaunchIntentForPackage(Prefs.WAZE);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK); // recria a tela do Waze para ele reconectar
        lastWazeLaunch = System.currentTimeMillis();
        launchInMiddle(i);
    }

    @Override protected void onStop() {
        super.onStop();
        visible = false;
        shown = false;
        // 8.5: o Car Home saiu da tela (outro app, tela da ADAK, desligou): o Waze do meio sai da frente junto
        if (Prefs.MAP_WINDOW.equals(Prefs.mapMode(this)) && !isChangingConfigurations()) HomeGuard.hideWazeSoon(900);
        ui.removeCallbacks(wazeKeeper);
        bars.stop();
        GuardService.poke(); // saiu da frente: se foi a tela da ADAK, o vigia reage logo
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (netCb != null) {
            try { ((android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb); } catch (Exception ignored) {}
            netCb = null;
        }
        bars.destroy();
        ui.removeCallbacksAndMessages(null);
        if (Remote.onGaugesChanged == gaugesListener) Remote.onGaugesChanged = null;
        if (shizukuListener != null) {
            try { rikka.shizuku.Shizuku.removeRequestPermissionResultListener(shizukuListener); } catch (Throwable ignored) {}
            shizukuListener = null;
        }
        try { unregisterReceiver(screenOn); } catch (Exception ignored) {}
        if (spotifyBrowser != null) { try { spotifyBrowser.disconnect(); } catch (Exception ignored) {} }
    }

    @Override public void onBackPressed() { /* tela inicial: nao sai */ }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        swipe.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    private void handleAction(Intent i) {
        if (i == null) return;
        String a = i.getStringExtra(EXTRA_ACTION);
        i.removeExtra(EXTRA_ACTION);
        if (a == null) return;
        lastWazeLaunch = System.currentTimeMillis(); // nao reabrir o Waze por cima do dialogo
        if ("gauges".equals(a)) configureGauges();
        else if (a.startsWith("gauge:")) {
            int idx = -1;
            try { idx = Integer.parseInt(a.substring(6).trim()); } catch (NumberFormatException ignored) {}
            gaugeMenu(idx);
        }
        else if ("playlist".equals(a)) choosePlaylist();
        else if ("menu".equals(a)) openMenu();
        else if ("tempo".equals(a)) openWeather();
        else if ("location".equals(a)) requestLocation();
        else if ("music".equals(a)) allowMusic();
        else if ("tank".equals(a)) openTank();
        else if (a.startsWith("nav:")) { if (spotifyMiddle) backToMap(); openWaze(a.substring(4)); }
        // 10.2: pedidos do celular (abas Rota e Musica)
        else if ("map".equals(a)) backToMap();
        else if ("spotify".equals(a)) openSpotifyMiddle();
        else if (a.startsWith("play:")) openSpotifyMiddle(new Intent(Intent.ACTION_VIEW, Uri.parse(a.substring(5))).setPackage(Prefs.SPOTIFY));
    }

    // ---------------------------------------------------------------- layout

    private boolean overlayMode() {
        return Prefs.MAP_OVERLAY.equals(Prefs.mapMode(this)) && Settings.canDrawOverlays(this);
    }

    void buildUi() {
        int pad = Ui.dp(this, 6);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Ui.BG);

        boolean overlay = overlayMode();
        View top = overlay ? new View(this) : bars.top();
        View bottom = overlay ? new View(this) : bars.bottom();

        mapArea = new FrameLayout(this);
        mapArea.addView(mapPlaceholder(), new FrameLayout.LayoutParams(-1, -1));

        root.addView(top, weight(10, 0));
        root.addView(mapArea, weight(80, pad));
        root.addView(bottom, weight(10, pad));
        setContentView(root);
    }

    private LinearLayout.LayoutParams weight(float w, int topMargin) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, 0, w);
        l.topMargin = topMargin;
        return l;
    }

    private View mapPlaceholder() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 28);
        c.setPadding(p, p, p, p);
        c.setBackground(Ui.card(this, 0xFF0F151D));

        TextView waze = Ui.button(this, "Abrindo o Waze\u2026 (toque se n\u00e3o abrir)", Ui.WAZE, 0xFF06121A);
        waze.setTextSize(26);
        waze.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openWaze(null); }
        });
        c.addView(waze, new LinearLayout.LayoutParams(-1, Ui.dp(this, 80)));

        LinearLayout row = new LinearLayout(this);
        row.addView(placeButton("Casa", "addr_home"), new LinearLayout.LayoutParams(0, Ui.dp(this, 64), 1));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, Ui.dp(this, 64), 1);
        l.leftMargin = Ui.dp(this, 12);
        row.addView(placeButton("Trabalho", "addr_work"), l);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.topMargin = Ui.dp(this, 14);
        c.addView(row, rl);

        mapStatus = Ui.text(this, "", 15, Ui.MUTED, false);
        mapStatus.setGravity(Gravity.CENTER);
        mapStatus.setLineSpacing(0, 1.25f);
        mapStatus.setPadding(0, Ui.dp(this, 22), 0, 0);
        c.addView(mapStatus);

        TextView hint = Ui.text(this, "⌃  Arraste para cima para ver os apps", 15, Ui.MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.dp(this, 26), 0, 0);
        hint.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openApps(); }
        });
        c.addView(hint);
        return c;
    }

    private void updateMapStatus() {
        if (mapStatus == null) return;
        String mode = Prefs.mapMode(this);
        mapStatus.setOnClickListener(null);
        mapStatus.setClickable(false);
        if (!bars.isInstalled(Prefs.WAZE)) {
            mapStatus.setText("Waze não está instalado.");
        } else if (Prefs.MAP_WINDOW.equals(mode) && !freeformSupported()) {
            mapStatus.setText("O Waze ainda n\u00e3o consegue abrir s\u00f3 nesta \u00e1rea: falta ativar as janelas no Android.\n"
                + "Toque aqui para ver como ativar (1 minuto com o PC).");
            mapStatus.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showWindowSetup(); }
            });
        } else if (Prefs.MAP_OVERLAY.equals(mode) && !Settings.canDrawOverlays(this)) {
            mapStatus.setText("Modo barras flutuantes: falta permitir \"Sobrepor a outros apps\".\nToque na engrenagem ⚙ > Modo do mapa.");
        } else {
            mapStatus.setText("");
        }
    }

    // ---------------------------------------------------------------- Waze no meio

    private int global(String key) {
        try { return Settings.Global.getInt(getContentResolver(), key, 0); } catch (Exception e) { return 0; }
    }

    /** Janelas de formato livre ativas (opcao do desenvolvedor ou adb). Sem isso o Android abre o Waze em tela cheia. */
    private boolean freeformSupported() {
        return global("enable_freeform_support") != 0 || global("force_desktop_mode_on_external_displays") != 0
            && getPackageManager().hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT);
    }

    void showWindowSetup() {
        boolean ff = global("enable_freeform_support") != 0;
        boolean rs = global("force_resizable_activities") != 0;
        String ok = "\u2705 ", no = "\u274c ";
        String msg = (ff ? ok : no) + "Janelas de formato livre\n"
            + (rs ? ok : no) + "For\u00e7ar atividades redimension\u00e1veis\n"
            + "\nLigue as duas em Op\u00e7\u00f5es do desenvolvedor > Apps (e tamb\u00e9m \"Ativar recursos n\u00e3o redimension\u00e1veis em v\u00e1rias janelas\") "
            + "e reinicie a central. N\u00e3o precisa de ADB.\n\n"
            + "Depois que a central reiniciar, abra o Car Home: o Waze deve abrir dentro da \u00e1rea do meio. "
            + "Se mesmo assim abrir em tela cheia, a ROM da ADAK n\u00e3o permite janelas e o jeito \u00e9 usar \"Barras flutuantes\".";
        new Dlg(this)
            .setTitle("Waze no meio da tela")
            .setMessage(msg)
            .setPositiveButton("Testar agora", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    // fecha o Waze em segundo plano para ele reabrir como janela
                    try { ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).killBackgroundProcesses(Prefs.WAZE); } catch (Exception ignored) {}
                    ui.postDelayed(new Runnable() { @Override public void run() { openWaze(null); } }, 800);
                }
            })
            .setNeutralButton("Usar barras flutuantes", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { setMapMode(Prefs.MAP_OVERLAY); }
            })
            .setNegativeButton("Fechar", null)
            .show();
    }

    /** Abre o Waze; com address != null ja inicia a navegacao. */
    /** 9.1: carro ligou e o Waze estava em rota: abre o Waze no meio ja navegando para o destino guardado. */
    void resumeWazeRoute(String dest) {
        if (spotifyMiddle) backToMap();
        openWaze(dest);
    }

    private void openWaze(String address) {
        Intent i;
        if (address != null) {
            WazeResume.startedByCarHome(this, address); // 9.1: lembra o destino para retomar a rota
            i = new Intent(Intent.ACTION_VIEW, Uri.parse(address.startsWith("ll=")
                ? "https://waze.com/ul?" + address + "&navigate=yes"
                : "https://waze.com/ul?q=" + Uri.encode(address) + "&navigate=yes"));
            if (bars.isInstalled(Prefs.WAZE)) i.setPackage(Prefs.WAZE);
        } else {
            i = getPackageManager().getLaunchIntentForPackage(Prefs.WAZE);
            if (i == null) return;
        }
        lastWazeLaunch = System.currentTimeMillis();
        if (!launchInMiddle(i)) toast("Não foi possível abrir o Waze");
    }

    /** Abre o app na area do meio (janela de formato livre) quando possivel. */
    private boolean launchInMiddle(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Bundle opts = null;
        if (Prefs.MAP_WINDOW.equals(Prefs.mapMode(this)) && freeformSupported() && mapArea != null) {
            int[] xy = new int[2];
            mapArea.getLocationOnScreen(xy);
            Rect r = new Rect(xy[0], xy[1], xy[0] + mapArea.getWidth(), xy[1] + mapArea.getHeight());
            if (r.width() > 0 && r.height() > 0) {
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setLaunchBounds(r);
                setFreeform(o);
                opts = o.toBundle();
                String pk = i.getPackage() != null ? i.getPackage() : i.getComponent() != null ? i.getComponent().getPackageName() : "";
                if (Prefs.WAZE.equals(pk)) Prefs.get(this).edit().putString("waze_rect", r.flattenToString()).apply();
            }
        }
        try { startActivity(i, opts); return true; }
        catch (Exception e) {
            try { startActivity(i); return true; } catch (Exception e2) { return false; }
        }
    }

    // ---------------------------------------------------------------- Spotify no meio

    private boolean spotifyMiddle;
    /** 10.2: o Spotify esta no lugar do mapa (o celular mostra e oferece "voltar ao mapa"). */
    static volatile boolean spotifyOnMiddle;

    private void setSpotifyMiddle(boolean on) {
        spotifyMiddle = on;
        spotifyOnMiddle = on;
        bars.setSpotifyShown(on);
        Remote.get(this).liveSoon();
    }

    @Override public void spotifyButton() {
        if (spotifyMiddle) backToMap(); else openSpotifyMiddle();
    }

    /** Abre o Spotify no lugar do Waze; o botao da lista vira "voltar ao mapa". */
    private void openSpotifyMiddle() {
        Intent i = getPackageManager().getLaunchIntentForPackage(Prefs.SPOTIFY);
        if (i == null) { toast("Spotify n\u00e3o est\u00e1 instalado"); return; }
        openSpotifyMiddle(i);
    }

    private void openSpotifyMiddle(Intent i) {
        setSpotifyMiddle(true);
        lastWazeLaunch = System.currentTimeMillis();
        if (!launchInMiddle(i)) { setSpotifyMiddle(false); toast("N\u00e3o foi poss\u00edvel abrir o Spotify"); }
    }

    /** Volta o Waze para o meio (por cima do Spotify). */
    private void backToMap() {
        setSpotifyMiddle(false);
        openWaze(null);
    }

    /** Pede ao Android a janela de formato livre (API oculta). Libera a API oculta pelo proprio app,
     *  sem precisar do "hidden_api_policy" por ADB. */
    private static void setFreeform(ActivityOptions o) {
        if (Build.VERSION.SDK_INT >= 28) {
            try { org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Landroid/app/ActivityOptions;"); }
            catch (Throwable ignored) {}
        }
        try {
            Method m = ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class);
            m.invoke(o, 5 /* WINDOWING_MODE_FREEFORM */);
            return;
        } catch (Throwable ignored) {}
        if (Build.VERSION.SDK_INT >= 28) {
            try { org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(ActivityOptions.class, o, "setLaunchWindowingMode", 5); }
            catch (Throwable ignored) {}
        }
    }

    private boolean guardSetupPending;

    boolean guardActive() { return HomeGuard.isOn(this) || GuardService.ready(this); }

    /** Volta para o Car Home quando a tela da ADAK aparecer: "Acesso ao uso" + "Sobrepor a outros apps"
     *  (nao se perdem ao reiniciar). A Acessibilidade continua como alternativa. */
    void setupGuard() {
        lastWazeLaunch = System.currentTimeMillis();
        final boolean usage = GuardService.usageAllowed(this);
        final boolean over = Settings.canDrawOverlays(this);
        final boolean battery = noBatteryLimit();
        String ok = "\u2705 ", no = "\u274c ";
        String msg = "Sempre que a tela de f\u00e1brica da ADAK aparecer (ao ligar ou no Home), o Car Home volta por cima dela. "
            + "O menu de apps e os outros apps abrem normalmente.\n\n"
            + (usage ? ok : no) + "Acesso ao uso (ver qual app abriu)\n"
            + (over ? ok : no) + "Sobrepor a outros apps (abrir por cima)\n"
            + (battery ? ok : no) + "Sem limite de bateria (a central n\u00e3o fecha o vigia)\n"
            + (HomeGuard.isOn(this) ? ok : "\u2796 ") + "Acessibilidade (opcional, mais r\u00e1pida)\n"
            + (A11yKeeper.canAutoFix(this) ? ok : "\u2796 ") + "Religar a Acessibilidade sozinho (\u2699 > Tela e in\u00edcio)\n\n"
            + "Vigia: " + (GuardService.running() ? "rodando" : "PARADO") + "\n\n"
            + (usage && over && battery ? "Tudo pronto. Se a tela da ADAK ainda aparecer, aperte o Home, espere 5 s, volte aqui e toque em \"Ver registro\"."
                : "Toque em \"Permitir\", ative o Car Home na tela que abrir e volte aqui.");
        AlertDialog.Builder b = new Dlg(this)
            .setTitle("Sempre voltar para o Car Home")
            .setMessage(msg)
            .setNegativeButton("Fechar", null);
        if (usage && over && battery) {
            b.setPositiveButton("Ver registro", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { showGuardLog(); }
            });
        } else {
            b.setPositiveButton("Permitir", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    guardSetupPending = true;
                    if (usage && over) {
                        try {
                            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) { bars.startSafe(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
                    } else if (!usage) {
                        Intent i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + getPackageName()));
                        try { startActivity(i); } catch (Exception e) { bars.startSafe(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
                    } else {
                        bars.startSafe(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                    }
                }
            });
        }
        b.setNeutralButton("A tela da ADAK ainda aparece", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { pickFactoryScreen(); }
        });
        b.show();
    }

    // ---------------------------------------------------------------- 8.4: Acessibilidade que a central desliga

    private static long a11yWarnedAt;

    /** Confere a Acessibilidade ao abrir: religa sozinho se puder; senao avisa (no maximo 1x a cada 2 h). */
    private boolean a11yLostWarn() {
        if (HomeGuard.isOn(this)) { Prefs.get(this).edit().putBoolean("a11y_was_on", true).apply(); return false; }
        if (A11yKeeper.ensure(this, "ao abrir o Car Home") || !A11yKeeper.wanted(this)) return false;
        long now = android.os.SystemClock.elapsedRealtime();
        if (a11yWarnedAt != 0 && now - a11yWarnedAt < 2 * 3600 * 1000L) return false;
        a11yWarnedAt = now;
        lastWazeLaunch = System.currentTimeMillis();
        new Dlg(this)
            .setTitle("A central desligou a Acessibilidade")
            .setMessage("A ADAK desligou a Acessibilidade do Car Home (acontece quando ela fecha os apps com o carro "
                + "desligado por muito tempo ou depois de uma atualiza\u00e7\u00e3o).\n\n"
                + "Toque em \"Religar\" e ative \"Car Home (manter como tela inicial)\".\n\n"
                + "Para n\u00e3o precisar mais fazer isso, toque em \"Religar sozinho\": o Car Home passa a ligar de volta sem perguntar.")
            .setPositiveButton("Religar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { openA11ySettings(); }
            })
            .setNeutralButton("Religar sozinho", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { setupA11y(); }
            })
            .setNegativeButton("Agora n\u00e3o", null)
            .show();
        return true;
    }

    void openA11ySettings() {
        Prefs.get(this).edit().putBoolean("a11y_was_on", true).apply();
        bars.startSafe(A11yKeeper.settingsIntent(this));
    }

    private rikka.shizuku.Shizuku.OnRequestPermissionResultListener shizukuListener;

    /** Menu \u2699 > Tela e in\u00edcio > Acessibilidade do Car Home: libera o "religar sozinho" (uma vez s\u00f3). */
    void setupA11y() {
        lastWazeLaunch = System.currentTimeMillis();
        String ok = "\u2705 ", no = "\u274c ";
        boolean on = HomeGuard.isOn(this), auto = A11yKeeper.canAutoFix(this);
        if (auto) {
            A11yKeeper.writeOn(this);
            Prefs.get(this).edit().putBoolean("a11y_was_on", true).apply();
            new Dlg(this).setTitle("Acessibilidade do Car Home")
                .setMessage(ok + "Acessibilidade ligada\n" + ok + "Religa sozinha\n\n"
                    + "Se a central desligar a Acessibilidade (carro parado muito tempo, atualiza\u00e7\u00e3o), o Car Home liga de volta sozinho, sem aparecer nada.")
                .setPositiveButton("OK", null).show();
            return;
        }
        boolean installed = A11yKeeper.shizukuInstalled(this), ready = A11yKeeper.shizukuReady();
        String msg = (on ? ok : no) + "Acessibilidade ligada\n" + no + "Religa sozinha\n\n"
            + "A ADAK desliga a Acessibilidade quando fecha os apps. Para o Car Home poder ligar de volta sozinho, ele precisa de uma permiss\u00e3o especial, liberada uma vez s\u00f3 "
            + "(continua valendo depois de reiniciar e de atualizar).\n\n"
            + "Como liberar sem computador, pelo app gratuito Shizuku:\n"
            + (installed ? ok : "1. ") + "Instalar o Shizuku\n"
            + (ready ? ok : "2. ") + "No Shizuku, tocar em \"Parear\" e depois \"Iniciar\" (usa a Depura\u00e7\u00e3o por Wi-Fi das Op\u00e7\u00f5es do desenvolvedor; a central precisa estar num Wi-Fi)\n"
            + "3. Voltar aqui e tocar em \"Liberar\" e permitir o Car Home\n\n"
            + "Depois de liberar, o Shizuku pode ser desinstalado.";
        AlertDialog.Builder b = new Dlg(this).setTitle("Religar a Acessibilidade sozinho").setMessage(msg)
            .setNegativeButton("Fechar", null)
            .setNeutralButton(on ? "Abrir Acessibilidade" : "Religar agora", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { openA11ySettings(); }
            });
        if (A11yKeeper.hasSu() || ready) {
            b.setPositiveButton("Liberar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { grantAutoFix(); }
            });
        } else if (!installed) {
            b.setPositiveButton("Baixar Shizuku", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { bars.startSafe(A11yKeeper.shizukuDownload(HomeActivity.this)); }
            });
        } else {
            b.setPositiveButton("Abrir Shizuku", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Intent i = getPackageManager().getLaunchIntentForPackage(A11yKeeper.SHIZUKU_PKG);
                    if (i != null) bars.startSafe(i);
                }
            });
        }
        b.show();
    }

    /** Pede ao Shizuku (ou ao root) para liberar WRITE_SECURE_SETTINGS para o Car Home. */
    private void grantAutoFix() {
        if (!A11yKeeper.hasSu() && A11yKeeper.shizukuReady() && !A11yKeeper.shizukuGranted()) {
            if (shizukuListener == null) {
                shizukuListener = new rikka.shizuku.Shizuku.OnRequestPermissionResultListener() {
                    @Override public void onRequestPermissionResult(int code, int result) {
                        if (code != A11yKeeper.SHIZUKU_REQ) return;
                        if (result == PackageManager.PERMISSION_GRANTED) grantAutoFix();
                        else Toast.makeText(HomeActivity.this, "O Shizuku n\u00e3o permitiu o Car Home", Toast.LENGTH_LONG).show();
                    }
                };
                try { rikka.shizuku.Shizuku.addRequestPermissionResultListener(shizukuListener); } catch (Throwable ignored) {}
            }
            try { rikka.shizuku.Shizuku.requestPermission(A11yKeeper.SHIZUKU_REQ); }
            catch (Throwable t) { Toast.makeText(this, "Shizuku n\u00e3o respondeu: abra o Shizuku e toque em Iniciar", Toast.LENGTH_LONG).show(); }
            return;
        }
        Toast.makeText(this, "Liberando\u2026", Toast.LENGTH_SHORT).show();
        final Context app = getApplicationContext();
        new Thread(new Runnable() { @Override public void run() {
            final boolean okGrant = A11yKeeper.grantSilently(app);
            ui.post(new Runnable() { @Override public void run() {
                if (okGrant) {
                    Prefs.get(app).edit().putBoolean("a11y_was_on", true).apply();
                    A11yKeeper.writeOn(app);
                    Toast.makeText(app, "Pronto: a Acessibilidade agora religa sozinha", Toast.LENGTH_LONG).show();
                    if (!isFinishing()) setupA11y();
                } else {
                    Toast.makeText(app, "N\u00e3o deu para liberar. Confira se o Shizuku est\u00e1 rodando.", Toast.LENGTH_LONG).show();
                }
            } });
        } }).start();
    }

    private boolean noBatteryLimit() {
        try { return ((android.os.PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName()); }
        catch (Exception e) { return true; }
    }

    /** O que o vigia viu e fez (para descobrir por que a tela da ADAK ainda aparece). */
    private void showGuardLog() {
        lastWazeLaunch = System.currentTimeMillis();
        String t = GuardService.logText(this);
        if (t.isEmpty()) t = "(vazio: o vigia ainda n\u00e3o registrou nada)";
        android.widget.TextView v = Ui.text(this, t, 13, Ui.TEXT, false);
        v.setTypeface(android.graphics.Typeface.MONOSPACE);
        int p = Ui.dp(this, 16);
        v.setPadding(p, p, p, p);
        v.setTextIsSelectable(true);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(v);
        new Dlg(this)
            .setTitle("Registro do vigia")
            .setView(sv)
            .setPositiveButton("Fechar", null)
            .setNeutralButton("Abrir Acessibilidade", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { openA11ySettings(); }
            })
            .show();
        final android.widget.ScrollView fsv = sv;
        sv.post(new Runnable() { @Override public void run() { fsv.fullScroll(android.view.View.FOCUS_DOWN); } });
    }

    /** Lista os ultimos apps que apareceram para o usuario marcar qual e a tela de fabrica. */
    private void pickFactoryScreen() {
        lastWazeLaunch = System.currentTimeMillis();
        final List<String> pk = new ArrayList<>(HomeGuard.recent(this));
        final Set<String> bl = HomeGuard.blocked(this);
        for (String b : bl) if (!pk.contains(b)) pk.add(b);
        if (pk.isEmpty()) { toast("Aperte o Home para a tela da ADAK aparecer e volte aqui."); return; }
        String[] names = new String[pk.size()];
        final boolean[] checked = new boolean[pk.size()];
        PackageManager pm = getPackageManager();
        for (int i = 0; i < pk.size(); i++) {
            String label = pk.get(i);
            try { label = pm.getApplicationLabel(pm.getApplicationInfo(pk.get(i), 0)) + "  (" + pk.get(i) + ")"; } catch (Exception ignored) {}
            names[i] = label;
            checked[i] = bl.contains(pk.get(i));
        }
        new Dlg(this)
            .setTitle("Qual destes \u00e9 a tela da ADAK?")
            .setMultiChoiceItems(names, checked, new DialogInterface.OnMultiChoiceClickListener() {
                @Override public void onClick(DialogInterface d, int w, boolean c) { checked[w] = c; }
            })
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Set<String> s = new HashSet<>();
                    for (int i = 0; i < pk.size(); i++) if (checked[i]) s.add(pk.get(i));
                    HomeGuard.setBlocked(HomeActivity.this, s);
                    toast("Pronto: quando essa tela aparecer, o Car Home volta.");
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    /** Waze sempre aberto: quando o Car Home volta a ficar em foco (ligou, Home, fechou um app), reabre o Waze no meio. */
    /** Experimental: esconde a barra de baixo da ADAK enquanto o Car Home esta na tela (arrastar da borda mostra de novo). */
    void applyHideBars() {
        boolean hide = Prefs.get(this).getBoolean("hide_navbar", false) && !DockService.wanted(this);
        // Tela inteira: desenha tambem no espaco que a barra da ADAK reservava embaixo
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                getWindow().setDecorFitsSystemWindows(!hide);
                android.view.WindowManager.LayoutParams a = getWindow().getAttributes();
                a.layoutInDisplayCutoutMode = hide ? 3 /* ALWAYS */ : 0;
                getWindow().setAttributes(a);
                final View content = findViewById(android.R.id.content);
                if (hide) {
                    getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
                    content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                        @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                            int top = in.getInsets(android.view.WindowInsets.Type.statusBars()).top;
                            v.setPadding(0, top, 0, 0);
                            return in;
                        }
                    });
                } else {
                    getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
                    content.setOnApplyWindowInsetsListener(null);
                    content.setPadding(0, 0, 0, 0);
                }
                content.requestApplyInsets();
            }
        } catch (Throwable ignored) {}
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController c = getWindow().getInsetsController();
                if (c == null) return;
                if (hide) {
                    c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    c.hide(android.view.WindowInsets.Type.navigationBars());
                } else c.show(android.view.WindowInsets.Type.navigationBars());
            } else {
                getWindow().getDecorView().setSystemUiVisibility(hide
                    ? View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0);
            }
        } catch (Throwable ignored) {}
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyHideBars();
        if (!hasFocus || !wazeShouldStay()) return;
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (hasWindowFocus() && freeForWaze() && System.currentTimeMillis() - lastWazeLaunch > 2500) keepWaze(true);
                else ui.postDelayed(new Runnable() { @Override public void run() { keepWaze(false); } }, 3000);
            }
        }, 800);
    }

    private boolean wazeShouldStay() {
        String mode = Prefs.mapMode(this);
        return Prefs.get(this).getBoolean("waze_always", true)
            && !spotifyMiddle
            && bars.isInstalled(Prefs.WAZE)
            && ((Prefs.MAP_WINDOW.equals(mode) && freeformSupported())
                || (Prefs.MAP_OVERLAY.equals(mode) && Settings.canDrawOverlays(this)));
    }

    private View placeButton(final String label, final String key) {
        TextView b = Ui.button(this, label, Ui.CARD_2, Ui.TEXT);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String addr = Prefs.get(HomeActivity.this).getString(key, "");
                if (addr.isEmpty()) editAddress(label, key, true); else openWaze(addr);
            }
        });
        b.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { editAddress(label, key, false); return true; }
        });
        return b;
    }

    void editAddress(String label, final String key, final boolean goAfter) {
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setText(Prefs.get(this).getString(key, ""));
        in.setHint("Rua, número, cidade");
        new Dlg(this)
            .setTitle("Endereço de " + label)
            .setView(in)
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String a = in.getText().toString().trim();
                    Prefs.get(HomeActivity.this).edit().putString(key, a).apply();
                    Remote.get(HomeActivity.this).infoChanged();
                    if (goAfter && !a.isEmpty()) openWaze(a);
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    // ---------------------------------------------------------------- barras flutuantes

    /** Mede quanto o Android reserva embaixo (onde ficava a barra da ADAK) e liga a barra do Car Home ali. */
    private void syncDock() {
        try {
            Rect vis = new Rect();
            getWindow().getDecorView().getWindowVisibleDisplayFrame(vis);
            int real;
            if (Build.VERSION.SDK_INT >= 30) real = getWindowManager().getMaximumWindowMetrics().getBounds().height();
            else { android.util.DisplayMetrics m = new android.util.DisplayMetrics(); getWindowManager().getDefaultDisplay().getRealMetrics(m); real = m.heightPixels; }
            int reserved = real - vis.bottom;
            if (reserved > Ui.dp(this, 30) && reserved < real / 4) Prefs.get(this).edit().putInt("dock_h", reserved).apply();
        } catch (Throwable ignored) {}
        if (Prefs.get(this).getBoolean("dock", false) && !Settings.canDrawOverlays(this)
                && !Prefs.get(this).getBoolean("asked_dock", false)) {
            Prefs.get(this).edit().putBoolean("asked_dock", true).apply();
            askDockPermission();
        }
        DockService.sync(this);
    }

    void askDockPermission() {
        lastWazeLaunch = System.currentTimeMillis();
        new Dlg(this)
            .setTitle("Barra de baixo do Car Home")
            .setMessage("Para o Car Home colocar a barra dele (in\u00edcio, voltar, apps e volume) no lugar da barra da ADAK, "
                + "permita \"Sobrepor a outros apps\" para o Car Home na pr\u00f3xima tela e volte.")
            .setPositiveButton("Permitir", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    bars.startSafe(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                }
            })
            .setNegativeButton("Agora n\u00e3o", null)
            .show();
    }

    private void syncOverlay() {
        boolean want = Prefs.MAP_OVERLAY.equals(Prefs.mapMode(this)) && Settings.canDrawOverlays(this);
        Intent s = new Intent(this, OverlayService.class);
        if (want) startForegroundService(s); else stopService(s);
    }

    // ---------------------------------------------------------------- Bars.Actions

    @Override public void openApps() {
        lastWazeLaunch = System.currentTimeMillis();
        Intent i = new Intent(this, AppsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        overridePendingTransition(R.anim.slide_up, R.anim.stay);
    }

    @Override public void requestLocation() {
        requestPermissions(new String[] {Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION);
    }

    @Override public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        super.onRequestPermissionsResult(req, p, r);
        if (req == REQ_LOCATION) {
            bars.refreshWeather();
            OverlayService.refresh();
        }
    }

    @Override public void configureGauges() { openGaugeSetup(-1); }

    /** Segurar o dedo em um manometro abre a mesma tela, com ele destacado. */
    @Override public void gaugeMenu(final int index) { openGaugeSetup(index); }

    private void openGaugeSetup(int index) {
        lastWazeLaunch = System.currentTimeMillis();
        Intent i = new Intent(this, GaugeSetupActivity.class);
        if (index >= 0) i.putExtra(GaugeSetupActivity.EXTRA_INDEX, index);
        bars.startSafe(i);
    }

    private void gaugesChanged() {
        bars.rebuildGauges();
        OverlayService.refresh();
    }

    void chooseObdSource() {
        final boolean direct = Prefs.direct(this);
        String[] items = {
            (direct ? "\u25cb  " : "\u25cf  ") + "Torque Pro (o Torque conecta no adaptador)",
            (direct ? "\u25cf  " : "\u25cb  ") + "Direta pelo Car Home (Bluetooth, sem Torque)"
        };
        new Dlg(this)
            .setTitle("Conex\u00e3o OBD2")
            .setMessage("O adaptador aceita um app por vez. Na conex\u00e3o direta, feche o Torque Pro.")
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    boolean d2 = w == 1;
                    if (d2 == direct) return;
                    Prefs.get(HomeActivity.this).edit().putBoolean("obd_direct", d2).apply();
                    if (d2) sendTorqueQuit();
                    bars.restart();
                    OverlayService.restartObd();
                    if (d2 && ObdDirect.pairedDevices().isEmpty())
                        toast("Pareie o adaptador OBD2 no Bluetooth da central (senha 1234 ou 0000).");
                }
            }).show();
    }

    /** Pede para o Torque Pro fechar e liberar o adaptador. */
    private void sendTorqueQuit() {
        try {
            Intent q = new Intent("org.prowl.torque.REQUEST_TORQUE_QUIT");
            sendBroadcast(q);
        } catch (Exception ignored) {}
    }

    void chooseAdapter() {
        final List<android.bluetooth.BluetoothDevice> devs = ObdDirect.pairedDevices();
        if (devs.isEmpty()) {
            toast("Nenhum aparelho pareado. Pareie o adaptador OBD2 no Bluetooth da central primeiro.");
            bars.startSafe(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            return;
        }
        String saved = Prefs.get(this).getString("obd_addr", "");
        String[] names = new String[devs.size() + 1];
        names[0] = (saved.isEmpty() ? "\u25cf  " : "\u25cb  ") + "Autom\u00e1tico (nome com OBD/ELM/V-LINK)";
        for (int i = 0; i < devs.size(); i++) {
            android.bluetooth.BluetoothDevice d = devs.get(i);
            names[i + 1] = (d.getAddress().equalsIgnoreCase(saved) ? "\u25cf  " : "\u25cb  ")
                + (d.getName() == null ? "?" : d.getName()) + "  " + d.getAddress();
        }
        new Dlg(this)
            .setTitle("Adaptador OBD2")
            .setItems(names, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Prefs.get(HomeActivity.this).edit().putString("obd_addr", w == 0 ? "" : devs.get(w - 1).getAddress()).apply();
                    ObdDirect.get(HomeActivity.this).restart();
                }
            }).show();
    }

    static boolean torqueLaunched;

    /** Opcao "Abrir o Torque Pro em segundo plano": abre o Torque e volta para a tela inicial. */
    void maybeLaunchTorqueInBackground() {
        if (torqueLaunched || Prefs.direct(this) || !Prefs.get(this).getBoolean("torque_bg", false)) return;
        Intent t = getPackageManager().getLaunchIntentForPackage(TorqueClient.PKG);
        if (t == null) return;
        torqueLaunched = true;
        lastWazeLaunch = System.currentTimeMillis();
        t.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(t); } catch (Exception e) { return; }
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                Intent h = new Intent(HomeActivity.this, HomeActivity.class);
                h.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(h);
                lastWazeLaunch = 0;
            }
        }, 3000);
    }

    private static long spotifyPrepAt;
    private android.media.browse.MediaBrowser spotifyBrowser;

    /** 8.0: pre-carrega o Spotify em silencio, sem tocar nada e sem abrir a tela dele.
     *  Roda ao iniciar e toda vez que o Car Home volta (carro desligado e ligado de novo), se o Spotify
     *  ainda nao estiver pronto. Liga o servico de midia do Spotify (MediaBrowser) e pede "prepare()",
     *  que carrega a ultima musica parada. Nunca manda play. Pref spotify_start (padrao ligado). */
    void maybeLaunchSpotifyInBackground(long delay) {
        if (!Prefs.get(this).getBoolean("spotify_start", true)) return;
        if (getPackageManager().getLaunchIntentForPackage(Prefs.SPOTIFY) == null) return;
        if (System.currentTimeMillis() - spotifyPrepAt < 15000) return;
        ui.postDelayed(new Runnable() { @Override public void run() { prepareSpotify(); } }, delay);
    }

    private static int spotifyTries;

    /** 8.2: a barra ainda nao tem a musica do Spotify: tenta de novo (a cada 20 s, ate 8 vezes por ligada). */
    @Override public void spotifyNotReady() {
        if (spotifyTries >= 8) return;
        if (System.currentTimeMillis() - spotifyPrepAt < 20000) return;
        spotifyTries++;
        maybeLaunchSpotifyInBackground(0);
    }

    private void prepareSpotify() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null && am.isMusicActive()) return; // ja tem algo tocando
        android.media.session.MediaController mc = MediaListener.current(this);
        if (mc != null && Prefs.SPOTIFY.equals(mc.getPackageName())) {
            android.media.session.PlaybackState st = mc.getPlaybackState();
            boolean idle = st == null || st.getState() == android.media.session.PlaybackState.STATE_NONE
                || st.getState() == android.media.session.PlaybackState.STATE_STOPPED;
            android.media.MediaMetadata md = mc.getMetadata();
            boolean noSong = md == null || md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) == null;
            boolean playing = st != null && st.getState() == android.media.session.PlaybackState.STATE_PLAYING;
            if ((idle || noSong) && !playing && !SpotifyResume.isRestoring()) {
                spotifyPrepAt = System.currentTimeMillis();
                try { mc.getTransportControls().prepare(); } catch (Exception ignored) {}
            }
            if (!noSong) return; // sessao do Spotify ja tem a musica: esta pronto
        }
        ComponentName svc = spotifyBrowserService();
        if (svc == null) return;
        spotifyPrepAt = System.currentTimeMillis();
        if (spotifyBrowser != null) { try { spotifyBrowser.disconnect(); } catch (Exception ignored) {} spotifyBrowser = null; }
        final android.media.browse.MediaBrowser[] ref = new android.media.browse.MediaBrowser[1];
        ref[0] = new android.media.browse.MediaBrowser(this, svc, new android.media.browse.MediaBrowser.ConnectionCallback() {
            @Override public void onConnected() {
                try {
                    android.media.session.MediaController c = new android.media.session.MediaController(HomeActivity.this, ref[0].getSessionToken());
                    android.media.session.PlaybackState st = c.getPlaybackState();
                    if ((st == null || st.getState() != android.media.session.PlaybackState.STATE_PLAYING) && !SpotifyResume.isRestoring()) c.getTransportControls().prepare();
                    // 8.2: pede tambem a raiz/recentes: faz o Spotify montar a fila da ultima musica
                    try { ref[0].subscribe(ref[0].getRoot(), new android.media.browse.MediaBrowser.SubscriptionCallback() {}); } catch (Exception ignored) {}
                } catch (Exception ignored) {}
                // fica conectado por um tempo para o Spotify nao fechar logo
                ui.postDelayed(new Runnable() { @Override public void run() { try { ref[0].disconnect(); } catch (Exception ignored) {} } }, 120000);
            }
            @Override public void onConnectionFailed() { /* Spotify recusou a conexao, mas o processo dele ja foi carregado */ }
        }, null);
        spotifyBrowser = ref[0];
        try { ref[0].connect(); } catch (Exception ignored) {}
    }

    /** Servico de midia (MediaBrowserService) do Spotify, se houver. */
    private ComponentName spotifyBrowserService() {
        try {
            Intent q = new Intent("android.media.browse.MediaBrowserService").setPackage(Prefs.SPOTIFY);
            List<android.content.pm.ResolveInfo> l = getPackageManager().queryIntentServices(q, 0);
            if (l != null && !l.isEmpty()) return new ComponentName(Prefs.SPOTIFY, l.get(0).serviceInfo.name);
        } catch (Exception ignored) {}
        return null;
    }

    private static float parse(String s, float def) {
        try { return Float.parseFloat(s.trim()); } catch (Exception e) { return def; }
    }

    @Override public void choosePlaylist() {
        final List<String[]> pls = Prefs.playlists(this);
        List<String> items = new ArrayList<>();
        for (String[] p : pls) items.add("▶  " + p[0]);
        items.add("+ Adicionar playlist");
        if (!pls.isEmpty()) items.add("− Remover playlist");
        items.add("Abrir o Spotify");
        final int n = pls.size();
        new Dlg(this)
            .setTitle("Playlists")
            .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (w < n) { bars.playUri(pls.get(w)[1]); return; }
                    int k = w - n;
                    if (k == 0) addPlaylist();
                    else if (k == 1 && n > 0) removePlaylist();
                    else openSpotifyMiddle();
                }
            }).show();
    }

    private void addPlaylist() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        l.setPadding(p, p / 2, p, 0);
        final EditText name = new EditText(this);
        name.setHint("Nome (ex.: Estrada)");
        name.setSingleLine(true);
        final EditText link = new EditText(this);
        link.setHint("Link do Spotify (Compartilhar > Copiar link)");
        link.setSingleLine(true);
        l.addView(name);
        l.addView(link);
        new Dlg(this)
            .setTitle("Nova playlist")
            .setView(l)
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String uri = spotifyUri(link.getText().toString());
                    if (uri == null) { toast("Link do Spotify inválido"); return; }
                    String nm = name.getText().toString().trim();
                    if (nm.isEmpty()) nm = "Playlist";
                    List<String[]> pls = Prefs.playlists(HomeActivity.this);
                    pls.add(new String[] {nm, uri});
                    Prefs.savePlaylists(HomeActivity.this, pls);
                    toast("Playlist salva");
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void removePlaylist() {
        final List<String[]> pls = Prefs.playlists(this);
        String[] names = new String[pls.size()];
        for (int i = 0; i < names.length; i++) names[i] = pls.get(i)[0];
        new Dlg(this)
            .setTitle("Remover qual?")
            .setItems(names, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    pls.remove(w);
                    Prefs.savePlaylists(HomeActivity.this, pls);
                }
            }).show();
    }

    /** Aceita https://open.spotify.com/playlist/ID?si=... ou spotify:playlist:ID */
    static String spotifyUri(String s) {
        s = s.trim();
        Matcher m = Pattern.compile("open\\.spotify\\.com/(?:intl-[a-z-]+/)?(playlist|album|artist|show)/([A-Za-z0-9]+)").matcher(s);
        if (m.find()) return "spotify:" + m.group(1) + ":" + m.group(2);
        if (s.matches("spotify:(playlist|album|artist|show):[A-Za-z0-9]+")) return s;
        return null;
    }

    @Override public void openMenu() {
        lastWazeLaunch = System.currentTimeMillis(); // nao reabrir o Waze por cima do menu
        WebMenu.open(this);
    }

    @Override public void openWeather() {
        lastWazeLaunch = System.currentTimeMillis();
        WebMenu.openPage(this, "central/tempo.html");
    }

    // ---------------------------------------------------------------- tanque cheio

    static String fmt1(double v) { return String.format(java.util.Locale.ROOT, "%.1f", v).replace('.', ','); }

    /** Resumo do tanque e o botao "Tanque cheio". */
    /** 9.4: menu ⚙ direto na pagina de manometros (ajuste da marcha). */
    @Override public void openGear() {
        lastWazeLaunch = System.currentTimeMillis();
        WebMenu.openPage(this, "central/menu.html?p=gauges#marcha");
    }

    @Override public void openTank() {
        lastWazeLaunch = System.currentTimeMillis();
        StringBuilder m = new StringBuilder();
        if (!Tank.active(this)) {
            m.append("Toque em \"Enchi o tanque\" sempre que completar o tanque. A partir da\u00ed o Car Home soma os km rodados e o combust\u00edvel gasto ")
             .append("(calculado pelo OBD2) e mostra consumo m\u00e9dio, combust\u00edvel restante e autonomia. ")
             .append("Coloque esses valores nos man\u00f4metros em \u2699 > Personalizar man\u00f4metros > Sensor (itens com \u26fd).");
        } else {
            float avg = Tank.value(this, Tank.AVG), range = Tank.value(this, Tank.RANGE), left = Tank.value(this, Tank.LEFT);
            m.append("Tanque cheio em ").append(new java.text.SimpleDateFormat("dd/MM HH:mm", new java.util.Locale("pt", "BR")).format(new java.util.Date(Tank.fillTime(this))))
             .append(" (").append(Tank.fuel(this) == Tank.ETANOL ? "etanol" : "gasolina").append(")\n\n")
             .append("Rodado: ").append(fmt1(Tank.km(this))).append(" km\n")
             .append("Gasto: ").append(fmt1(Tank.liters(this))).append(" L\n")
             .append("M\u00e9dia: ").append(Float.isNaN(avg) ? "rode mais um pouco" : fmt1(avg) + " km/L").append("\n")
             .append("Restante: ").append(fmt1(left)).append(" de ").append(fmt1(Tank.capacity(this))).append(" L\n")
             .append("Autonomia: ").append(Float.isNaN(range) ? "--" : Math.round(range) + " km");
        }
        m.append("\n\nTanque de ").append(fmt1(Tank.capacity(this))).append(" L, motor ").append(fmt1(Tank.displacement(this))).append(" L.");
        if (Math.abs(Tank.factor(this) - 1f) > 0.005f) m.append(" Corre\u00e7\u00e3o: ").append(Math.round(Tank.factor(this) * 100)).append("%.");
        new Dlg(this)
            .setTitle("\u26fd Tanque")
            .setMessage(m.toString())
            .setPositiveButton("Enchi o tanque", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { markTankFull(); }
            })
            .setNeutralButton("Tanque e motor", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { editTankSetup(); }
            })
            .setNegativeButton("Fechar", null)
            .show();
    }

    void markTankFull() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        l.setPadding(p, p / 2, p, 0);
        final android.widget.RadioGroup fuel = new android.widget.RadioGroup(this);
        final android.widget.RadioButton gas = new android.widget.RadioButton(this);
        gas.setText("Gasolina");
        gas.setId(View.generateViewId());
        final android.widget.RadioButton eth = new android.widget.RadioButton(this);
        eth.setText("Etanol");
        eth.setId(View.generateViewId());
        fuel.addView(gas);
        fuel.addView(eth);
        fuel.check(Tank.fuel(this) == Tank.ETANOL ? eth.getId() : gas.getId());
        l.addView(fuel);
        final EditText liters = new EditText(this);
        liters.setHint("Litros que entraram (opcional)");
        liters.setSingleLine(true);
        liters.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        l.addView(liters);
        final EditText price = new EditText(this);
        price.setHint("Pre\u00e7o por litro (opcional)");
        price.setSingleLine(true);
        price.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        // valor pago na bomba: entra nos gastos do mes (aba Carro); com os litros, calcula o preco do litro
        final EditText paid = new EditText(this);
        paid.setHint("Valor pago (R$)");
        paid.setSingleLine(true);
        paid.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        l.addView(paid, l.indexOfChild(liters));
        l.addView(price);
        new Dlg(this)
            .setTitle("Enchi o tanque")
            .setMessage(Tank.active(this)
                ? "Zera a contagem. Se informar os litros que entraram na bomba, o Car Home corrige o pr\u00f3prio c\u00e1lculo e fica mais preciso a cada tanque. O valor pago entra nos gastos do m\u00eas (aba Carro)."
                : "Zera a contagem e come\u00e7a a calcular a partir de agora. O valor pago entra nos gastos do m\u00eas (aba Carro).")
            .setView(l)
            .setPositiveButton("Marcar tanque cheio", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    float lt = Float.NaN;
                    try { lt = Float.parseFloat(liters.getText().toString().replace(',', '.').trim()); } catch (Exception ignored) {}
                    float pr = Float.NaN, total = Float.NaN;
                    try { pr = Float.parseFloat(price.getText().toString().replace(',', '.').trim()); } catch (Exception ignored) {}
                    try { String t = paid.getText().toString().trim(); if (t.contains(",")) t = t.replace(".", "").replace(',', '.'); total = Float.parseFloat(t); } catch (Exception ignored) {}
                    if (Float.isNaN(pr) && !Float.isNaN(total) && !Float.isNaN(lt) && lt > 0) pr = total / lt;
                    if (Float.isNaN(lt) && !Float.isNaN(total) && !Float.isNaN(pr) && pr > 0) lt = total / pr;
                    boolean isEth = fuel.getCheckedRadioButtonId() == eth.getId();
                    String note = Tank.markFull(HomeActivity.this, isEth ? Tank.ETANOL : Tank.GASOLINA, lt);
                    // o abastecimento vai para Gastos no celular (aba Carro)
                    Manut.fuel(HomeActivity.this, lt, pr, total, isEth);
                    Remote.get(HomeActivity.this).tankChanged();
                    toast("Tanque cheio marcado. " + note);
                    bars.rebuildGauges();
                    OverlayService.refresh();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    void editTankSetup() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        l.setPadding(p, p / 2, p, 0);
        final EditText cap = new EditText(this);
        cap.setHint("Capacidade do tanque (L)");
        cap.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        cap.setText(fmt1(Tank.capacity(this)));
        final EditText eng = new EditText(this);
        eng.setHint("Cilindrada do motor (L)");
        eng.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        eng.setText(fmt1(Tank.displacement(this)));
        l.addView(Ui.text(this, "Capacidade do tanque (litros)", 14, Ui.MUTED, false));
        l.addView(cap);
        l.addView(Ui.text(this, "Cilindrada do motor (litros)", 14, Ui.MUTED, false));
        l.addView(eng);
        new Dlg(this)
            .setTitle("Tanque e motor")
            .setMessage("Tiida 2012: tanque de 52 L e motor 1.8.")
            .setView(l)
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    try {
                        float c = Float.parseFloat(cap.getText().toString().replace(',', '.').trim());
                        float e = Float.parseFloat(eng.getText().toString().replace(',', '.').trim());
                        if (c < 10 || c > 200 || e < 0.6f || e > 8) { toast("Valores fora do normal"); return; }
                        Tank.setCapacity(HomeActivity.this, c);
                        Tank.setDisplacement(HomeActivity.this, e);
                    } catch (NumberFormatException ex) { toast("N\u00famero inv\u00e1lido"); }
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    /** Liberar o acesso a notificacoes, que o Android exige para ler a musica do Spotify. */
    @Override public void allowMusic() {
        lastWazeLaunch = System.currentTimeMillis();
        boolean ok = MediaListener.isAllowed(this);
        String msg = ok
            ? "O acesso j\u00e1 est\u00e1 liberado. Abra o Spotify e d\u00ea play: m\u00fasica, artista e capa aparecem na faixa de baixo."
            : "Para mostrar a m\u00fasica, o artista e a capa do Spotify, o Android exige liberar o \"Acesso a notifica\u00e7\u00f5es\" para o Car Home.\n\n"
            + "1. Toque em \"Acesso a notifica\u00e7\u00f5es\" e ative o Car Home.\n\n"
            + "2. Se a op\u00e7\u00e3o estiver cinza ou aparecer \"Configura\u00e7\u00e3o restrita\": toque em \"Informa\u00e7\u00f5es do app\", "
            + "depois nos tr\u00eas pontinhos (\u22ee) no canto de cima > \"Permitir configura\u00e7\u00f5es restritas\". Volte e repita o passo 1.\n\n"
            + "Pelo ADB (computador), os dois comandos fazem o mesmo:\n"
            + "adb shell appops set com.rafa.carhome ACCESS_RESTRICTED_SETTINGS allow\n"
            + "adb shell cmd notification allow_listener com.rafa.carhome/com.rafa.carhome.MediaListener";
        new Dlg(this)
            .setTitle("M\u00fasica do Spotify na tela")
            .setMessage(msg)
            .setPositiveButton(ok ? "Abrir o Spotify" : "Acesso a notifica\u00e7\u00f5es", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (MediaListener.isAllowed(HomeActivity.this)) bars.openPackage(Prefs.SPOTIFY);
                    else bars.startSafe(MediaListener.settingsIntent());
                }
            })
            .setNeutralButton("Informa\u00e7\u00f5es do app", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    bars.startSafe(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                }
            })
            .setNegativeButton("Fechar", null)
            .show();
    }

    void editUpdateBase() {
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setText(Updater.base(this));
        new Dlg(this)
            .setTitle("Endere\u00e7o de atualiza\u00e7\u00e3o")
            .setMessage("Site onde ficam version.json e CarHome.apk (ex.: o seu endere\u00e7o da Vercel).")
            .setView(in)
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Prefs.get(HomeActivity.this).edit().putString("update_base", in.getText().toString().trim()).apply();
                    Updater.check(HomeActivity.this, true);
                }
            })
            .setNeutralButton("Padr\u00e3o", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Prefs.get(HomeActivity.this).edit().remove("update_base").apply();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    void chooseMapMode() {
        String cur = Prefs.mapMode(this);
        String[] items = {
            (Prefs.MAP_WINDOW.equals(cur) ? "\u25cf  " : "\u25cb  ") + "Janela no meio (precisa de \"janelas de formato livre\")",
            (Prefs.MAP_OVERLAY.equals(cur) ? "\u25cf  " : "\u25cb  ") + "Barras flutuantes (Waze em tela cheia, barras por cima)",
            (Prefs.MAP_OFF.equals(cur) ? "\u25cf  " : "\u25cb  ") + "Desligado (Waze s\u00f3 quando eu tocar)"
        };
        new Dlg(this)
            .setTitle("Como mostrar o mapa")
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String m = w == 0 ? Prefs.MAP_WINDOW : w == 1 ? Prefs.MAP_OVERLAY : Prefs.MAP_OFF;
                    setMapMode(m);
                    if (w == 0 && !freeformSupported()) showWindowSetup();
                }
            }).show();
    }

    private void setMapMode(String m) {
        Prefs.get(this).edit().putString("map_mode", m).apply();
        if (Prefs.MAP_OVERLAY.equals(m) && !Settings.canDrawOverlays(this)) {
            toast("Permita \"Sobrepor a outros apps\" para o Car Home e volte.");
            bars.startSafe(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        }
        syncOverlay();
        buildUi();
        updateMapStatus();
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
