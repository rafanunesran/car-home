package com.rafa.carhome;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.net.Uri;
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
    private static final int REQ_LOCATION = 21;

    private Bars bars;
    private FrameLayout mapArea;
    private TextView mapStatus;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long lastWazeLaunch;
    private GestureDetector swipe;

    // ---------------------------------------------------------------- ciclo de vida

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        bars = new Bars(this, this);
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
        handleAction(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleAction(i);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        buildUi();
    }

    @Override protected void onStart() {
        super.onStart();
        bars.start();
        maybeLaunchTorqueInBackground();
        Updater.autoCheck(this);
    }

    @Override protected void onResume() {
        super.onResume();
        syncOverlay();
        updateMapStatus();
        if (!bars.hasLocationPermission() && !Prefs.get(this).getBoolean("asked_location", false)) {
            Prefs.get(this).edit().putBoolean("asked_location", true).apply();
            requestLocation();
        }
        // So reabre o Waze sozinho quando as barras continuam visiveis (janela no meio ou barras flutuantes).
        String mode = Prefs.mapMode(this);
        boolean barsStayVisible = (Prefs.MAP_WINDOW.equals(mode) && freeformSupported())
            || (Prefs.MAP_OVERLAY.equals(mode) && Settings.canDrawOverlays(this));
        if (Prefs.get(this).getBoolean("waze_auto", true) && barsStayVisible) {
            ui.postDelayed(new Runnable() {
                @Override public void run() {
                    if (System.currentTimeMillis() - lastWazeLaunch > 8000 && hasWindowFocus()) openWaze(null);
                }
            }, 700);
        }
    }

    @Override protected void onStop() {
        super.onStop();
        bars.stop();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        bars.destroy();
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
        else if (a.startsWith("gauge:")) gaugeMenu(Integer.parseInt(a.substring(6)));
        else if ("playlist".equals(a)) choosePlaylist();
        else if ("menu".equals(a)) openMenu();
        else if ("location".equals(a)) requestLocation();
    }

    // ---------------------------------------------------------------- layout

    private boolean overlayMode() {
        return Prefs.MAP_OVERLAY.equals(Prefs.mapMode(this)) && Settings.canDrawOverlays(this);
    }

    private void buildUi() {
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

        TextView waze = Ui.button(this, "Abrir Waze aqui", Ui.WAZE, 0xFF06121A);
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

    private void showWindowSetup() {
        boolean ff = global("enable_freeform_support") != 0;
        boolean rs = global("force_resizable_activities") != 0;
        boolean hp = global("hidden_api_policy") == 1;
        String ok = "\u2705 ", no = "\u274c ";
        String msg = (ff ? ok : no) + "Janelas de formato livre\n"
            + (rs ? ok : no) + "For\u00e7ar atividades redimension\u00e1veis\n"
            + (hp ? ok : no) + "Permitir o modo janela (s\u00f3 por ADB)\n\n"
            + "No PC, com o ADB conectado na central (veja o guia), rode:\n\n"
            + "adb shell settings put global enable_freeform_support 1\n"
            + "adb shell settings put global force_resizable_activities 1\n"
            + "adb shell settings put global hidden_api_policy 1\n"
            + "adb reboot\n\n"
            + "Depois que a central reiniciar, abra o Car Home: o Waze deve abrir dentro da \u00e1rea do meio. "
            + "Se mesmo assim abrir em tela cheia, a ROM da ADAK n\u00e3o permite janelas e o jeito \u00e9 usar \"Barras flutuantes\".";
        new AlertDialog.Builder(this)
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
    private void openWaze(String address) {
        Intent i;
        if (address != null) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://waze.com/ul?q=" + Uri.encode(address) + "&navigate=yes"));
            if (bars.isInstalled(Prefs.WAZE)) i.setPackage(Prefs.WAZE);
        } else {
            i = getPackageManager().getLaunchIntentForPackage(Prefs.WAZE);
            if (i == null) return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        lastWazeLaunch = System.currentTimeMillis();
        Bundle opts = null;
        if (Prefs.MAP_WINDOW.equals(Prefs.mapMode(this)) && freeformSupported() && mapArea != null) {
            int[] xy = new int[2];
            mapArea.getLocationOnScreen(xy);
            Rect r = new Rect(xy[0], xy[1], xy[0] + mapArea.getWidth(), xy[1] + mapArea.getHeight());
            if (r.width() > 0 && r.height() > 0) {
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setLaunchBounds(r);
                try { // API oculta; funciona na maioria das ROMs com formato livre ativo
                    Method m = ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class);
                    m.invoke(o, 5 /* WINDOWING_MODE_FREEFORM */);
                } catch (Throwable ignored) {}
                opts = o.toBundle();
            }
        }
        try { startActivity(i, opts); }
        catch (Exception e) {
            try { startActivity(i); } catch (Exception e2) { toast("Não foi possível abrir o Waze"); }
        }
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

    private void editAddress(String label, final String key, final boolean goAfter) {
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setText(Prefs.get(this).getString(key, ""));
        in.setHint("Rua, número, cidade");
        new AlertDialog.Builder(this)
            .setTitle("Endereço de " + label)
            .setView(in)
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String a = in.getText().toString().trim();
                    Prefs.get(HomeActivity.this).edit().putString(key, a).apply();
                    if (goAfter && !a.isEmpty()) openWaze(a);
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    // ---------------------------------------------------------------- barras flutuantes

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

    @Override public void configureGauges() {
        if (Prefs.direct(this)) { showDirectPicker(); return; }
        final TorqueClient t = bars.torque;
        if (!t.isBound()) {
            toast("Abra o Torque Pro e conecte o OBD2. Depois tente de novo.");
            return;
        }
        toast("Lendo sensores do Torque...");
        new Thread(new Runnable() {
            @Override public void run() {
                final String[] ids = t.listAllPids();
                final String[] info = ids == null ? null : t.pidInformation(ids);
                ui.post(new Runnable() {
                    @Override public void run() { showGaugePicker(ids, info); }
                });
            }
        }).start();
    }

    private static final String[] STYLE_NAMES = {"Arco", "Ponteiro cl\u00e1ssico", "Digital", "Barra"};

    @Override public void gaugeMenu(final int index) {
        final List<Prefs.Gauge> gs = Prefs.gauges(this);
        if (index < 0 || index >= gs.size()) { configureGauges(); return; }
        final Prefs.Gauge g = gs.get(index);
        String[] items = new String[STYLE_NAMES.length + 2];
        for (int i = 0; i < STYLE_NAMES.length; i++) items[i] = (g.style == i ? "\u25cf  " : "\u25cb  ") + STYLE_NAMES[i];
        items[STYLE_NAMES.length] = "Usar o estilo \"" + STYLE_NAMES[g.style] + "\" em todos";
        items[STYLE_NAMES.length + 1] = "Escolher sensores...";
        new AlertDialog.Builder(this)
            .setTitle(g.name + (g.unit.isEmpty() ? "" : " (" + g.unit + ")"))
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (w < STYLE_NAMES.length) g.style = w;
                    else if (w == STYLE_NAMES.length) { for (Prefs.Gauge x : gs) x.style = g.style; }
                    else { configureGauges(); return; }
                    Prefs.saveGauges(HomeActivity.this, gs);
                    gaugesChanged();
                }
            }).show();
    }

    private void showGaugePicker(final String[] ids, final String[] info) {
        if (ids == null || info == null || ids.length == 0 || info.length != ids.length) {
            toast("O Torque não respondeu. Confira se ele está aberto e conectado.");
            return;
        }
        final List<Prefs.Gauge> current = Prefs.gauges(this);
        Set<String> cur = new HashSet<>();
        for (Prefs.Gauge g : current) cur.add(g.id);
        final List<Prefs.Gauge> options = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<Boolean> checked = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            String[] f = info[i] == null ? new String[0] : info[i].split(",");
            if (f.length < 5) continue;
            float max = parse(f[3], 100), min = parse(f[4], 0);
            if (max <= min) { min = 0; max = 100; }
            String shortName = f[1].trim().isEmpty() ? f[0].trim() : f[1].trim();
            Prefs.Gauge g = new Prefs.Gauge(ids[i], shortName, f[2].trim(), min, max);
            options.add(g);
            labels.add(f[0].trim() + (f[2].trim().isEmpty() ? "" : "  (" + f[2].trim() + ")"));
            boolean on = cur.contains(ids[i]);
            for (Prefs.Gauge c : current) {
                if (c.id.equals(ids[i]) || (c.id.startsWith("?") && ids[i].split(",")[0].trim().equalsIgnoreCase(c.id.substring(1)))) g.style = c.style;
            }
            for (Prefs.Gauge c : current) {
                if (c.id.startsWith("?") && ids[i].split(",")[0].trim().equalsIgnoreCase(c.id.substring(1))) on = true;
            }
            checked.add(on);
        }
        final boolean[] sel = new boolean[options.size()];
        for (int i = 0; i < sel.length; i++) sel[i] = checked.get(i);
        new AlertDialog.Builder(this)
            .setTitle("Manômetros (até " + Prefs.MAX_GAUGES + ")")
            .setMultiChoiceItems(labels.toArray(new String[0]), sel, new DialogInterface.OnMultiChoiceClickListener() {
                @Override public void onClick(DialogInterface d, int w, boolean on) { sel[w] = on; }
            })
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    List<Prefs.Gauge> out = new ArrayList<>();
                    for (int i = 0; i < sel.length && out.size() < Prefs.MAX_GAUGES; i++) if (sel[i]) out.add(options.get(i));
                    if (out.isEmpty()) { toast("Escolha pelo menos um."); return; }
                    Prefs.saveGauges(HomeActivity.this, out);
                    gaugesChanged();
                }
            })
            .setNeutralButton("Padrão", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Prefs.resetGauges(HomeActivity.this);
                    gaugesChanged();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void gaugesChanged() {
        bars.rebuildGauges();
        OverlayService.refresh();
    }

    private void showDirectPicker() {
        ObdDirect o = ObdDirect.get(this);
        List<ObdDirect.Pid> list = o.supportedPids();
        boolean known = o.isSupportedKnown();
        if (!known) {
            list = new ArrayList<>(ObdDirect.PIDS.values());
            toast("Ainda sem resposta do carro: mostrando todos. Os que o Tiida n\u00e3o tiver ficam em \"--\".");
        }
        final List<ObdDirect.Pid> opts = list;
        final List<Prefs.Gauge> current = Prefs.gauges(this);
        String[] labels = new String[opts.size()];
        final boolean[] sel = new boolean[opts.size()];
        for (int i = 0; i < opts.size(); i++) {
            ObdDirect.Pid p = opts.get(i);
            labels[i] = p.name + (p.unit.isEmpty() ? "" : "  (" + p.unit + ")");
            for (Prefs.Gauge g : current) if (g.id.equals(p.id)) sel[i] = true;
        }
        new AlertDialog.Builder(this)
            .setTitle("Man\u00f4metros (at\u00e9 " + Prefs.MAX_GAUGES + ")")
            .setMultiChoiceItems(labels, sel, new DialogInterface.OnMultiChoiceClickListener() {
                @Override public void onClick(DialogInterface d, int w, boolean on) { sel[w] = on; }
            })
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    List<Prefs.Gauge> out = new ArrayList<>();
                    for (int i = 0; i < sel.length && out.size() < Prefs.MAX_GAUGES; i++) {
                        if (!sel[i]) continue;
                        ObdDirect.Pid p = opts.get(i);
                        Prefs.Gauge g = new Prefs.Gauge(p.id, p.shortName, p.unit, p.min, p.max);
                        for (Prefs.Gauge c : current) if (c.id.equals(p.id)) g.style = c.style;
                        out.add(g);
                    }
                    if (out.isEmpty()) { toast("Escolha pelo menos um."); return; }
                    Prefs.saveGauges(HomeActivity.this, out);
                    gaugesChanged();
                }
            })
            .setNeutralButton("Padr\u00e3o", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Prefs.resetGauges(HomeActivity.this);
                    gaugesChanged();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void chooseObdSource() {
        final boolean direct = Prefs.direct(this);
        String[] items = {
            (direct ? "\u25cb  " : "\u25cf  ") + "Torque Pro (o Torque conecta no adaptador)",
            (direct ? "\u25cf  " : "\u25cb  ") + "Direta pelo Car Home (Bluetooth, sem Torque)"
        };
        new AlertDialog.Builder(this)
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

    private void chooseAdapter() {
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
        new AlertDialog.Builder(this)
            .setTitle("Adaptador OBD2")
            .setItems(names, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Prefs.get(HomeActivity.this).edit().putString("obd_addr", w == 0 ? "" : devs.get(w - 1).getAddress()).apply();
                    ObdDirect.get(HomeActivity.this).restart();
                }
            }).show();
    }

    private static boolean torqueLaunched;

    /** Opcao "Abrir o Torque Pro em segundo plano": abre o Torque e volta para a tela inicial. */
    private void maybeLaunchTorqueInBackground() {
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
        new AlertDialog.Builder(this)
            .setTitle("Playlists")
            .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (w < n) { bars.playUri(pls.get(w)[1]); return; }
                    int k = w - n;
                    if (k == 0) addPlaylist();
                    else if (k == 1 && n > 0) removePlaylist();
                    else bars.openPackage(Prefs.SPOTIFY);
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
        new AlertDialog.Builder(this)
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
        new AlertDialog.Builder(this)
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
        final String mode = Prefs.mapMode(this);
        final boolean auto = Prefs.get(this).getBoolean("waze_auto", true);
        final boolean direct = Prefs.direct(this);
        final boolean torqueBg = Prefs.get(this).getBoolean("torque_bg", false);
        String modeName = Prefs.MAP_WINDOW.equals(mode) ? "janela no meio"
            : Prefs.MAP_OVERLAY.equals(mode) ? "barras flutuantes" : "desligado";
        String[] items = {
            "Configurar manômetros",
            "Playlists do Spotify",
            "Modo do mapa: " + modeName,
            "Abrir o Waze sozinho: " + (auto ? "sim" : "não"),
            "Endereço de Casa",
            "Endereço de Trabalho",
            "Permitir mostrar a música",
            "Permitir localização (clima)",
            "Trocar tela inicial padrão",
            "Configurações do Android"
        };
        new AlertDialog.Builder(this)
            .setTitle("Car Home")
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    switch (w) {
                        case 0: configureGauges(); break;
                        case 1: bars.startSafe(new Intent(HomeActivity.this, ScannerActivity.class)); break;
                        case 2: chooseObdSource(); break;
                        case 3:
                            if (direct) chooseAdapter();
                            else {
                                Prefs.get(HomeActivity.this).edit().putBoolean("torque_bg", !torqueBg).apply();
                                if (!torqueBg) { torqueLaunched = false; maybeLaunchTorqueInBackground(); }
                            }
                            break;
                        case 4: choosePlaylist(); break;
                        case 5: chooseMapMode(); break;
                        case 6: showWindowSetup(); break;
                        case 7: Prefs.get(HomeActivity.this).edit().putBoolean("waze_auto", !auto).apply(); break;
                        case 8: editAddress("Casa", "addr_home", false); break;
                        case 9: editAddress("Trabalho", "addr_work", false); break;
                        case 10: bars.startSafe(MediaListener.settingsIntent()); break;
                        case 11: requestLocation(); break;
                        case 12: bars.startSafe(new Intent(Settings.ACTION_HOME_SETTINGS)); break;
                        case 13: bars.startSafe(new Intent(Settings.ACTION_SETTINGS)); break;
                        case 14: Updater.check(HomeActivity.this, true); break;
                        default: editUpdateBase(); break;
                    }
                }
            }).show();
    }

    private void editUpdateBase() {
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setText(Updater.base(this));
        new AlertDialog.Builder(this)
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

    private void chooseMapMode() {
        String[] items = {
            "Janela no meio (precisa de \"janelas de formato livre\")",
            "Barras flutuantes (Waze em tela cheia, barras por cima)",
            "Desligado (Waze só quando eu tocar)"
        };
        new AlertDialog.Builder(this)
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

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
