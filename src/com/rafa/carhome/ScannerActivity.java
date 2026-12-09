package com.rafa.carhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Scanner OBD2 da conexao direta: todos os sensores ao vivo e leitor/apagador de codigos de erro. */
public class ScannerActivity extends Activity {

    /** Abre direto na aba de codigos de erro (toque no alerta ⚠ dos manometros). */
    static final String EXTRA_ERRORS = "erros";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ObdDirect obd;
    private volatile boolean live;
    private Thread worker;
    private TextView status, tabSensors, tabErrors;
    private LinearLayout body;
    private boolean showingErrors;
    private final List<ObdDirect.Pid> rows = new ArrayList<>();
    private final List<TextView> rowValues = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = Ui.dp(this, 16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Ui.BG);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Ui.button(this, "←", Ui.CARD, Ui.TEXT);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        top.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 64), Ui.dp(this, 56)));
        TextView title = Ui.text(this, "Scanner OBD2", 26, Ui.TEXT, true);
        title.setPadding(pad, 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView retry = Ui.button(this, "\u21bb Conectar", Ui.ACCENT, 0xFF06121A);
        retry.setTextSize(18);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (obd == null) return;
                obd.reconnectNow();
                toast("Tentando conectar de novo...");
            }
        });
        top.addView(retry, new LinearLayout.LayoutParams(-2, Ui.dp(this, 56)));
        root.addView(top);

        status = Ui.text(this, "", 15, Ui.MUTED, false);
        status.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), 0, Ui.dp(this, 12));
        status.setLineSpacing(0, 1.2f);
        root.addView(status);

        LinearLayout tabs = new LinearLayout(this);
        tabSensors = Ui.button(this, "Sensores", Ui.ACCENT, 0xFF06121A);
        tabErrors = Ui.button(this, "Códigos de erro", Ui.CARD, Ui.TEXT);
        tabSensors.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showSensors(); } });
        tabErrors.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showErrors(); } });
        tabs.addView(tabSensors, new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1);
        tl.leftMargin = Ui.dp(this, 10);
        tabs.addView(tabErrors, tl);
        root.addView(tabs);

        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, Ui.dp(this, 12), 0, 0);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (!Prefs.direct(this)) { showNeedsDirect(); return; }
        obd = ObdDirect.get(this);
        if (getIntent().getBooleanExtra(EXTRA_ERRORS, false)) {
            showErrors();
            DtcWatch.Result r = DtcWatch.last(this);
            if (r != null) showCodes(r.mil, r.stored, r.pending, r.perm, r.when);
        } else showSensors();
    }

    @Override protected void onStart() {
        super.onStart();
        if (obd != null) { obd.acquire(); startLive(); }
    }

    @Override protected void onStop() {
        super.onStop();
        live = false;
        if (obd != null) obd.release();
    }

    // ---------------------------------------------------------------- precisa da conexao direta

    private void showNeedsDirect() {
        status.setText("O scanner usa a conexão direta com o adaptador OBD2. No modo Torque Pro, use o próprio Torque para ler sensores e erros.");
        tabSensors.setVisibility(View.GONE);
        tabErrors.setVisibility(View.GONE);
        TextView b = Ui.button(this, "Usar conexão direta", Ui.ACCENT, 0xFF06121A);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!Prefs.directAvailable()) {
                    android.widget.Toast.makeText(ScannerActivity.this, "Conex\u00e3o direta desativada para o Car Home n\u00e3o pedir Bluetooth. Use o Torque Pro.", android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                Prefs.get(ScannerActivity.this).edit().putBoolean("obd_direct", true).apply();
                try { sendBroadcast(new android.content.Intent("org.prowl.torque.REQUEST_TORQUE_QUIT")); } catch (Exception ignored) {}
                OverlayService.restartObd();
                recreate();
            }
        });
        body.addView(b, new LinearLayout.LayoutParams(-1, Ui.dp(this, 64)));
    }

    // ---------------------------------------------------------------- sensores ao vivo

    private void showSensors() {
        showingErrors = false;
        tabSensors.setBackground(Ui.pill(this, Ui.ACCENT)); tabSensors.setTextColor(0xFF06121A);
        tabErrors.setBackground(Ui.pill(this, Ui.CARD)); tabErrors.setTextColor(Ui.TEXT);
        body.removeAllViews();
        rows.clear();
        rowValues.clear();
        List<ObdDirect.Pid> list = obd.isSupportedKnown() ? obd.supportedPids() : new ArrayList<ObdDirect.Pid>();
        if (list.isEmpty()) {
            body.addView(hint("Esperando o carro responder. Ligue a ignição e aguarde alguns segundos.\nA lista aparece sozinha."));
            return;
        }
        body.addView(hint("Toque longo em um sensor para colocá-lo nos manômetros da tela inicial."));
        for (final ObdDirect.Pid p : list) {
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            int pp = Ui.dp(this, 14);
            r.setPadding(pp, pp, pp, pp);
            r.setBackground(Ui.card(this, Ui.CARD));
            TextView name = Ui.text(this, p.name, 17, Ui.TEXT, false);
            r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView val = Ui.text(this, "--", 20, Ui.TEXT, true);
            val.setGravity(Gravity.END);
            r.addView(val, new LinearLayout.LayoutParams(Ui.dp(this, 150), -2));
            r.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { addGauge(p); return true; }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dp(this, 8);
            body.addView(r, lp);
            rows.add(p);
            rowValues.add(val);
        }
    }

    private void addGauge(ObdDirect.Pid p) {
        List<Prefs.Gauge> gs = Prefs.gauges(this);
        for (Prefs.Gauge g : gs) if (g.id.equals(p.id)) { toast(p.shortName + " já está nos manômetros"); return; }
        if (gs.size() >= Prefs.MAX_GAUGES) { toast("Já tem " + Prefs.MAX_GAUGES + " manômetros. Remova um em ⚙ > Personalizar manômetros."); return; }
        gs.add(new Prefs.Gauge(p.id, p.shortName, p.unit, p.min, p.max));
        Prefs.saveGauges(this, gs);
        OverlayService.refresh();
        toast(p.shortName + " adicionado aos manômetros");
    }

    private void startLive() {
        live = true;
        if (worker != null && worker.isAlive()) return;
        worker = new Thread(new Runnable() {
            @Override public void run() {
                String proto = "";
                while (live) {
                    final int st = obd.state;
                    if (proto.isEmpty() && obd.ready()) proto = obd.protocol();
                    final String fp = proto;
                    ui.post(new Runnable() { @Override public void run() { showStatus(st, fp); } });
                    if (!showingErrors && obd.ready()) {
                        if (rows.isEmpty() && obd.isSupportedKnown()) {
                            ui.post(new Runnable() { @Override public void run() { if (!showingErrors) showSensors(); } });
                        }
                        List<ObdDirect.Pid> snapshot = new ArrayList<>(rows);
                        for (int i = 0; i < snapshot.size() && live && !showingErrors; i++) {
                            final int idx = i;
                            final ObdDirect.Pid p = snapshot.get(i);
                            final float v = obd.readNow(p.id);
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    if (idx < rowValues.size() && rows.get(idx) == p) rowValues.get(idx).setText(fmt(v, p));
                                }
                            });
                        }
                    }
                    try { Thread.sleep(400); } catch (InterruptedException e) { return; }
                }
            }
        }, "scanner");
        worker.start();
    }

    private void showStatus(int st, String proto) {
        String s = obd.status + (obd.deviceName.isEmpty() ? "" : " · " + obd.deviceName);
        if (!proto.isEmpty()) s += "\nProtocolo: " + proto;
        status.setText(s);
        status.setTextColor(st == ObdDirect.ECU_OK ? Ui.OK : st == ObdDirect.OFF ? Ui.DANGER : Ui.WARN);
    }

    private static String fmt(float v, ObdDirect.Pid p) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return "--";
        float span = p.max - p.min;
        String s = span <= 2 ? String.format(Locale.ROOT, "%.3f", v)
                 : span <= 50 ? String.format(Locale.ROOT, "%.1f", v)
                 : String.format(Locale.ROOT, "%.0f", v);
        return s.replace('.', ',') + (p.unit.isEmpty() ? "" : " " + p.unit);
    }

    // ---------------------------------------------------------------- codigos de erro

    private void showErrors() {
        showingErrors = true;
        tabErrors.setBackground(Ui.pill(this, Ui.ACCENT)); tabErrors.setTextColor(0xFF06121A);
        tabSensors.setBackground(Ui.pill(this, Ui.CARD)); tabSensors.setTextColor(Ui.TEXT);
        body.removeAllViews();
        rows.clear();
        rowValues.clear();
        TextView read = Ui.button(this, "Ler códigos de erro", Ui.ACCENT, 0xFF06121A);
        read.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { readCodes(); } });
        body.addView(read, new LinearLayout.LayoutParams(-1, Ui.dp(this, 64)));
        body.addView(hint("Lê os códigos gravados, pendentes e permanentes da central do motor. Use com a ignição ligada."));
    }

    private void readCodes() {
        if (!obd.ready()) { toast("Adaptador ainda não conectado: " + obd.status); return; }
        body.removeAllViews();
        body.addView(hint("Lendo..."));
        new Thread(new Runnable() {
            @Override public void run() {
                final int[] mil = obd.milStatus();
                final List<String> stored = obd.readDtcs("03");
                final List<String> pending = obd.readDtcs("07");
                final List<String> perm = obd.readDtcs("0A");
                if (stored != null || pending != null) DtcWatch.save(ScannerActivity.this, mil, stored, pending, perm);
                ui.post(new Runnable() {
                    @Override public void run() { if (showingErrors) showCodes(mil, stored, pending, perm, 0); }
                });
            }
        }).start();
    }

    /** when > 0: resultado da verificacao automatica (mostra a hora em que foi lido). */
    private void showCodes(int[] mil, List<String> stored, List<String> pending, List<String> perm, long when) {
        body.removeAllViews();
        TextView again = Ui.button(this, "Ler de novo", Ui.CARD_2, Ui.TEXT);
        again.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { readCodes(); } });
        body.addView(again, new LinearLayout.LayoutParams(-1, Ui.dp(this, 56)));
        if (when > 0) {
            String hora = new java.text.SimpleDateFormat("HH:mm", Locale.ROOT).format(new java.util.Date(when));
            boolean today = android.text.format.DateUtils.isToday(when);
            String dia = today ? "hoje" : new java.text.SimpleDateFormat("dd/MM", Locale.ROOT).format(new java.util.Date(when));
            body.addView(hint("Encontrado na verificação automática de " + dia + " às " + hora + ". Toque em \"Ler de novo\" para conferir agora."));
        }

        TextView milView = Ui.text(this, mil == null ? "Luz de injeção: sem resposta"
            : (mil[0] == 1 ? "● Luz de injeção ACESA" : "● Luz de injeção apagada") + " · " + mil[1] + " código(s) gravado(s)",
            18, mil != null && mil[0] == 1 ? Ui.WARN : Ui.OK, true);
        milView.setPadding(Ui.dp(this, 4), Ui.dp(this, 16), 0, Ui.dp(this, 4));
        body.addView(milView);

        section("Gravados", stored, "Confirmados pela central. Geralmente acendem a luz de injeção.");
        section("Pendentes", pending, "Detectados no ciclo atual, ainda não confirmados.");
        section("Permanentes", perm, "Só somem sozinhos depois que a central confirmar o reparo.");

        TextView clear = Ui.button(this, "Apagar códigos", 0xFF3A1A1C, Ui.DANGER);
        clear.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { confirmClear(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 60));
        lp.topMargin = Ui.dp(this, 24);
        body.addView(clear, lp);
    }

    private void section(String title, List<String> codes, String help) {
        TextView t = Ui.text(this, title + (codes == null ? " (sem resposta)" : " (" + codes.size() + ")"), 20, Ui.TEXT, true);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 20), 0, Ui.dp(this, 2));
        body.addView(t);
        body.addView(hint(help));
        if (codes == null) return;
        if (codes.isEmpty()) { body.addView(hint("Nenhum código.")); return; }
        for (String c : codes) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.VERTICAL);
            int pp = Ui.dp(this, 14);
            r.setPadding(pp, pp, pp, pp);
            r.setBackground(Ui.card(this, Ui.CARD));
            r.addView(Ui.text(this, c, 22, Ui.WARN, true));
            TextView d = Ui.text(this, Dtc.describe(c), 16, Ui.TEXT, false);
            d.setPadding(0, Ui.dp(this, 6), 0, 0);
            r.addView(d);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dp(this, 8);
            body.addView(r, lp);
        }
    }

    private void confirmClear() {
        new Dlg(this)
            .setTitle("Apagar códigos de erro?")
            .setMessage("Isso apaga os códigos gravados e pendentes, desliga a luz de injeção e zera os testes de prontidão da central (podem ser necessários alguns dias rodando para eles voltarem).\n\n"
                + "Não conserta o defeito: se o problema continuar, o código volta.\n\nFaça com o motor desligado e a ignição ligada.")
            .setPositiveButton("Apagar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    new Thread(new Runnable() {
                        @Override public void run() {
                            final boolean ok = obd.clearDtcs();
                            if (ok) DtcWatch.clear(ScannerActivity.this);
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    toast(ok ? "Códigos apagados" : "A central não confirmou (motor desligado e ignição ligada?)");
                                    readCodes();
                                }
                            });
                        }
                    }).start();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    // ---------------------------------------------------------------- util

    private TextView hint(String s) {
        TextView t = Ui.text(this, s, 15, Ui.MUTED, false);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 10), 0, Ui.dp(this, 4));
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
