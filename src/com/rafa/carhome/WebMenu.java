package com.rafa.carhome;

import android.Manifest;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONObject;

/**
 * Menu ⚙ como pagina do site (/central/menu.html): o visual, os textos e a organizacao mudam sem APK.
 * A pagina fica guardada na central (service worker) e funciona sem internet. O que ela le e muda
 * passa por window.CarHome (state/set/act). Se a pagina nao abrir, cai no menu nativo (SettingsMenu).
 */
final class WebMenu {
    private final HomeActivity h;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private AlertDialog dlg;
    private WebView web;
    private boolean failed;

    static void open(HomeActivity h) {
        if (!Prefs.get(h).getBoolean("menu_web", true)) { SettingsMenu.open(h); return; }
        new WebMenu(h, "central/menu.html").show();
    }

    /** 8.6: outra pagina do site com a mesma ponte (ex.: central/tempo.html). Sem internet e sem copia: avisa. */
    static void openPage(HomeActivity h, String path) { new WebMenu(h, path).show(); }

    private final String path;
    private final Runnable statusCb = new Runnable() { public void run() { ui.post(new Runnable() { public void run() { refresh(); } }); } };

    private WebMenu(HomeActivity h, String path) { this.h = h; this.path = path; }

    private void show() {
        web = new WebView(h);
        web.setBackgroundColor(Ui.BG);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUserAgentString(s.getUserAgentString() + " CarHomeCentral/1");
        web.addJavascriptInterface(new Bridge(), "CarHome");
        web.setWebViewClient(new WebViewClient() {
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) fallback();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return false; }
        });
        dlg = new Dlg(h).setView(web).show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            dlg.getWindow().getDecorView().setPadding(0, 0, 0, 0);
            // 9.8: dialogo com WebView nao abria o teclado nos campos da pagina (busca de sensores, codigos de erro)
            dlg.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            // voltou de um dialogo/tela nativa: a pagina mostra o estado novo
            dlg.getWindow().getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(
                new ViewTreeObserver.OnWindowFocusChangeListener() {
                    @Override public void onWindowFocusChanged(boolean focus) { if (focus) refresh(); }
                });
        }
        dlg.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override public boolean onKey(DialogInterface d, int code, KeyEvent e) {
                if (code != KeyEvent.KEYCODE_BACK) return false;
                if (e.getAction() == KeyEvent.ACTION_UP) web.evaluateJavascript("window.menuBack ? menuBack() : false", new android.webkit.ValueCallback<String>() {
                    @Override public void onReceiveValue(String handled) { if (!"true".equals(handled)) dlg.dismiss(); }
                });
                return true;
            }
        });
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) {
                if (Remote.onStatus == statusCb) Remote.onStatus = null; // 9.8: nao apaga o aviso de outra pagina aberta por baixo
                if (web != null) { web.destroy(); web = null; }
            }
        });
        Remote.onStatus = statusCb;
        web.loadUrl(Updater.base(h) + path);
    }

    private void refresh() { if (web != null && !failed) web.evaluateJavascript("window.menuRefresh && menuRefresh()", null); }

    /** Sem internet e sem copia guardada: abre o menu nativo. */
    private void fallback() {
        if (failed) return;
        failed = true;
        ui.post(new Runnable() { public void run() {
            if (dlg != null) dlg.dismiss();
            if (path.contains("menu.html")) SettingsMenu.open(h);
            else android.widget.Toast.makeText(h, path.contains("tempo") ? "Sem internet para abrir a previsão do tempo" : "Sem internet para abrir esta página", android.widget.Toast.LENGTH_LONG).show();
        } });
    }

    private String state() throws Exception {
        android.content.SharedPreferences p = Prefs.get(h);
        JSONObject o = new JSONObject();
        o.put("version", Updater.currentName(h));
        o.put("versionCode", Updater.currentVersion(h));
        boolean direct = Prefs.direct(h);
        o.put("direct", direct);
        o.put("gauges", Prefs.gauges(h).size());
        o.put("obd_addr", p.getString("obd_addr", ""));
        o.put("torque_bg", p.getBoolean("torque_bg", false));
        o.put("dtc_watch", DtcWatch.enabled(h));
        o.put("live_all", LiveSensors.enabled(h));
        o.put("tacho_on", Tacho.enabled(h)); // 10.0
        DtcWatch.Result r = DtcWatch.last(h);
        if (r != null) o.put("dtc_count", r.count()).put("dtc_when", r.when);
        String mode = Prefs.mapMode(h);
        o.put("map_mode", SettingsMenu.mapModeName(mode)).put("map_on", !Prefs.MAP_OFF.equals(mode));
        o.put("waze_always", p.getBoolean("waze_always", true));
        o.put("waze_resume", WazeResume.enabled(h)).put("waze_route", WazeResume.saved(h));
        o.put("addr_home", p.getString("addr_home", "")).put("addr_work", p.getString("addr_work", ""));
        o.put("playlists", Prefs.playlists(h).size());
        o.put("music_allowed", MediaListener.isAllowed(h));
        o.put("spotify_start", p.getBoolean("spotify_start", true));
        o.put("hide_navbar", p.getBoolean("hide_navbar", false));
        o.put("own_controls", p.getBoolean("own_controls", false));
        o.put("guard", h.guardActive());
        o.put("a11y_on", HomeGuard.isOn(h)).put("a11y_auto", A11yKeeper.canAutoFix(h));
        o.put("tz", p.getString("tz", "")).put("tz_name", p.getString("tz_name", ""));
        float lat = p.getFloat("lat", Float.NaN), lon = p.getFloat("lon", Float.NaN);
        if (!Float.isNaN(lat)) o.put("lat", lat).put("lon", lon);
        o.put("city", p.getString("wx_city", ""));
        o.put("location", h.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED);
        o.put("tank_active", Tank.active(h));
        float avg = Tank.value(h, Tank.AVG), range = Tank.value(h, Tank.RANGE);
        if (!Float.isNaN(avg)) o.put("tank_avg", Math.round(avg * 10) / 10.0);
        if (!Float.isNaN(range)) o.put("tank_range", Math.round(range));
        o.put("tank_cap", Tank.capacity(h)).put("engine_l", Tank.displacement(h));
        o.put("dock", p.getBoolean("dock", false)).put("overlay", Settings.canDrawOverlays(h));
        o.put("update_base", Updater.base(h)).put("update_auto", Updater.auto(h));
        Remote rm = Remote.get(h);
        o.put("remote_on", Remote.enabled(h)).put("paired", Remote.paired(h)).put("remote_status", rm.status);
        if (rm.pairing()) o.put("pair_code", rm.pairCode);
        o.put("account", rm.hasAccount());
        String b = Manut.badge(h);
        if (b != null) o.put("manut", b);
        double odo = Manut.odo(h);
        if (!Double.isNaN(odo)) o.put("odo", Manut.panelKm(odo));
        // 9.4: marcha engatada / marcha ideal
        o.put("gear_box", Gear.BOX_NAMES[Gear.box(h)]).put("gear_auto", Gear.boxFromModel(h));
        o.put("car_model", p.getString("car_model", ""));
        o.put("gear_rpm", Gear.minRpm(h)).put("gear_learned", Gear.learnedCount(h)).put("gear_n", Gear.gears(h));
        boolean gearOn = false;
        for (Prefs.Gauge g : Prefs.gauges(h)) if (Gear.GEAR.equals(g.id)) gearOn = true;
        o.put("gear_on", gearOn);
        return o.toString();
    }

    private void set(String k, boolean v) {
        android.content.SharedPreferences.Editor e = Prefs.get(h).edit();
        switch (k) {
            case "torque_bg": e.putBoolean(k, v).apply(); if (v) { HomeActivity.torqueLaunched = false; h.maybeLaunchTorqueInBackground(); } break;
            case "dtc_watch": case "waze_always": case "update_auto": case "spotify_start": case "waze_resume": e.putBoolean(k, v).apply(); break;
            case "hide_navbar": e.putBoolean(k, v).apply(); h.applyHideBars(); h.buildUi(); break;
            case "own_controls": e.putBoolean(k, v).apply(); h.buildUi(); break;
            case "dock":
                if (v && !Settings.canDrawOverlays(h)) { h.askDockPermission(); return; }
                e.putBoolean(k, v).apply(); DockService.sync(h); h.buildUi(); break;
            case "remote_on": e.putBoolean(k, v).apply(); if (v) Remote.get(h).start(); else Remote.get(h).stop(); break;
            case "menu_web": e.putBoolean(k, v).apply(); break;
            case "live_all": e.putBoolean(k, v).apply(); break;
            case "tacho_on": e.putBoolean(k, v).apply(); TachoService.sync(h); break;
            default: return;
        }
        refresh();
    }

    /** 8.6: valores de texto (fuso horario do relogio). */
    private void setStr(String k, String v) {
        switch (k) {
            case "tz": case "tz_name":
                Prefs.get(h).edit().putString(k, v == null ? "" : v).apply();
                h.bars.applyClockZone();
                break;
            default: return;
        }
        refresh();
    }

    /** 9.4: coloca o manometro da marcha na tela inicial. */
    private void addGear() {
        java.util.List<Prefs.Gauge> gs = Prefs.gauges(h);
        String msg;
        boolean has = false;
        for (Prefs.Gauge g : gs) if (Gear.GEAR.equals(g.id)) has = true;
        if (has) msg = "A marcha já está nos manômetros";
        else if (gs.size() >= Prefs.MAX_GAUGES) msg = "Já tem " + Prefs.MAX_GAUGES + " manômetros. Troque um em Personalizar manômetros.";
        else {
            Prefs.Gauge g = new Prefs.Gauge(Gear.GEAR, "Marcha", "", 0, 6);
            g.style = Prefs.Gauge.DIGITAL;
            gs.add(g);
            Prefs.saveGauges(h, gs);
            h.bars.rebuildGauges();
            Remote.get(h).infoChanged();
            msg = "Marcha adicionada aos manômetros";
        }
        android.widget.Toast.makeText(h, msg, android.widget.Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void chooseGearBox() {
        String model = Prefs.get(h).getString("car_model", "");
        final String[] items = new String[Gear.BOX_NAMES.length + 1];
        items[0] = "Pelo carro cadastrado (" + (model.isEmpty() ? "Tiida 1.8 manual" : model) + ")";
        for (int i = 0; i < Gear.BOX_NAMES.length; i++) items[i + 1] = Gear.BOX_NAMES[i];
        new Dlg(h).setTitle("Câmbio do carro").setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { Gear.setBox(h, w - 1); refresh(); }
        }).show();
    }

    private void chooseGearRpm() {
        final int[] r = Gear.RPM_CHOICES;
        String[] items = new String[r.length];
        for (int i = 0; i < r.length; i++) {
            items[i] = r[i] + " rpm" + (r[i] <= 1500 ? " (mais econômico)" : r[i] == Gear.DEFAULT_MIN_RPM ? " (padrão)" : r[i] >= 2500 ? " (mais força)" : "");
        }
        new Dlg(h).setTitle("Marcha ideal: manter o motor acima de").setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { Prefs.get(h).edit().putInt("gear_min_rpm", r[w]).apply(); refresh(); }
        }).show();
    }

    private void act(String a) {
        switch (a) {
            case "gauges": h.configureGauges(); break;
            case "scanner": h.bars.startSafe(new Intent(h, ScannerActivity.class)); break;
            case "obd_source": h.chooseObdSource(); break;
            case "adapter": h.chooseAdapter(); break;
            case "dtc_now": ObdDirect.get(h).scanDtcSoon(); android.widget.Toast.makeText(h, "Verificando os códigos de erro...", android.widget.Toast.LENGTH_SHORT).show(); break;
            case "map_mode": h.chooseMapMode(); break;
            case "addr_home": h.editAddress("Casa", "addr_home", false); break;
            case "addr_work": h.editAddress("Trabalho", "addr_work", false); break;
            case "window_help": h.showWindowSetup(); break;
            case "waze_forget": WazeResume.forget(h); refresh(); break;
            case "playlists": h.choosePlaylist(); break;
            case "music": h.allowMusic(); break;
            case "guard": h.setupGuard(); break;
            case "a11y": h.setupA11y(); break;
            case "home_settings": h.bars.startSafe(new Intent(Settings.ACTION_HOME_SETTINGS)); break;
            case "location": h.requestLocation(); break;
            case "tank": h.openTank(); break;
            case "gear_add": addGear(); break;
            case "gear_box": chooseGearBox(); break;
            case "gear_rpm": chooseGearRpm(); break;
            case "gear_reset":
                new Dlg(h).setTitle("Aprender as marchas de novo?")
                    .setMessage("Esquece o que o Car Home aprendeu sobre as marchas deste carro e volta para a tabela de fábrica. Use se trocou o tamanho dos pneus ou o câmbio.")
                    .setPositiveButton("Aprender de novo", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { Gear.reset(h); refresh(); }
                    }).setNegativeButton("Cancelar", null).show();
                break;
            case "tank_full": h.markTankFull(); break;
            case "tank_setup": h.editTankSetup(); break;
            case "android_settings": h.bars.startSafe(new Intent(Settings.ACTION_SETTINGS)); break;
            case "app_info": h.bars.startSafe(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + h.getPackageName()))); break;
            case "update_check": Updater.check(h, true); break;
            case "update_base": h.editUpdateBase(); break;
            case "pair": Remote.get(h).newPairCode(new Runnable() { public void run() { refresh(); } }); break;
            case "unpair": Remote.get(h).unpair(new Runnable() { public void run() { refresh(); } }); break;
            case "carro": SettingsMenu.openCarro(h); break;
            case "manut": h.bars.openManut(); break;
            case "native_menu": dlg.dismiss(); SettingsMenu.open(h); break;
            case "close": dlg.dismiss(); break;
            case "tempo": h.openWeather(); break;
            case "tacho_clear":
                new Dlg(h).setTitle("Apagar o tacógrafo?")
                    .setMessage("Apaga todos os dias gravados pelo tacógrafo, na central e no celular. Não dá para desfazer.")
                    .setPositiveButton("Apagar", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { Tacho.clear(h); refresh(); }
                    }).setNegativeButton("Cancelar", null).show();
                break;
            default: break;
        }
    }

    /** window.CarHome na pagina do menu. */
    final class Bridge {
        @JavascriptInterface public String state() {
            final String[] out = {"{}"};
            final java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
            ui.post(new Runnable() { public void run() { try { out[0] = WebMenu.this.state(); } catch (Exception ignored) {} l.countDown(); } });
            try { l.await(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            return out[0];
        }
        @JavascriptInterface public void set(final String k, final boolean v) { ui.post(new Runnable() { public void run() { WebMenu.this.set(k, v); } }); }
        @JavascriptInterface public void setStr(final String k, final String v) { ui.post(new Runnable() { public void run() { WebMenu.this.setStr(k, v); } }); }
        /** 9.0: todos os sensores com o ultimo valor (pagina sensores.html). */
        @JavascriptInterface public String sensors() { return LiveSensors.json(h); }
        /** 9.0: coloca o sensor nos manometros da tela inicial. */
        @JavascriptInterface public void addGauge(final String id) {
            ui.post(new Runnable() { public void run() {
                String msg = LiveSensors.addGauge(h, id);
                h.bars.rebuildGauges();
                Remote.get(h).infoChanged();
                android.widget.Toast.makeText(h, msg, android.widget.Toast.LENGTH_SHORT).show();
                refresh();
            } });
        }
        /** 10.0: tacografo (pagina tacografo.html): resumo, curva do dia e ultimos dias. "" = hoje. */
        @JavascriptInterface public String tacho(String day) { return Tacho.pageJson(h, day); }
        @JavascriptInterface public void act(final String a) { ui.post(new Runnable() { public void run() { WebMenu.this.act(a); } }); }
    }
}
