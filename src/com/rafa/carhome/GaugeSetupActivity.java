package com.rafa.carhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Tela "Personalizar manometros": quantidade, sensor, estilo, faixa e ordem de cada manometro,
 * com previa ao vivo. Aberta pela engrenagem (menu) ou segurando o dedo em um manometro.
 */
public class GaugeSetupActivity extends Activity {

    static final String EXTRA_INDEX = "index";
    static final String[] STYLE_NAMES = {"Arco", "Ponteiro clássico", "Digital", "Barra",
        "LEDs em gomos", "Anel neon", "Meia-lua com ponteiro", "Coluna vertical",
        "Bloco colorido", "Gráfico (últimos minutos)", "Régua com marcador", "Visor LCD retrô", "Bloco que enche (horizontal)", "Bloco que enche (vertical)"};
    static final String[] LAYOUT_NAMES = {"Lado a lado", "Destaque no centro", "Duas linhas"};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final TorqueClient torque = new TorqueClient();
    private List<Prefs.Gauge> gs;
    private LinearLayout preview, countRow, layoutRow, list;
    private int highlight = -1;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        highlight = getIntent().getIntExtra(EXTRA_INDEX, -1);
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
        TextView title = Ui.text(this, "Personalizar manômetros", 24, Ui.TEXT, true);
        title.setPadding(pad, 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top);

        preview = new LinearLayout(this);
        preview.setBackground(Ui.card(this, Ui.CARD));
        int pp = Ui.dp(this, 6);
        preview.setPadding(pp, pp, pp, pp);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 120));
        plp.topMargin = pad;
        root.addView(preview, plp);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1);
        slp.topMargin = Ui.dp(this, 8);
        root.addView(scroll, slp);

        body.addView(section("Quantidade de manômetros"));
        countRow = new LinearLayout(this);
        body.addView(countRow, new LinearLayout.LayoutParams(-1, Ui.dp(this, 56)));

        body.addView(section("Disposição na faixa de cima"));
        layoutRow = new LinearLayout(this);
        body.addView(layoutRow, new LinearLayout.LayoutParams(-1, Ui.dp(this, 56)));

        body.addView(section("Manômetros (da esquerda para a direita)"));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        body.addView(list);

        LinearLayout actions = new LinearLayout(this);
        TextView all = Ui.button(this, "Mesmo estilo em todos", Ui.CARD_2, Ui.TEXT);
        all.setTextSize(16);
        all.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { styleForAll(); } });
        actions.addView(all, new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1));
        TextView reset = Ui.button(this, "Restaurar padrão", Ui.CARD_2, Ui.TEXT);
        reset.setTextSize(16);
        reset.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { confirmReset(); } });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1);
        rlp.leftMargin = Ui.dp(this, 8);
        actions.addView(reset, rlp);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = pad;
        body.addView(actions, alp);

        TextView hint = Ui.text(this, (Prefs.direct(this)
                ? "Sensores lidos pela conexão direta com o adaptador OBD2."
                : "Sensores lidos pelo Torque Pro. Com o Torque aberto e conectado aparecem todos os sensores dele.")
            + "\nAtalho: na tela inicial, segure o dedo em um manômetro para abrir esta tela.", 14, Ui.MUTED, false);
        hint.setLineSpacing(0, 1.2f);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = pad;
        body.addView(hint, hlp);

        setContentView(root);
        gs = Prefs.gauges(this);
        refresh();
    }

    @Override protected void onStart() {
        super.onStart();
        if (!Prefs.direct(this)) torque.bind(this);
    }

    @Override protected void onStop() {
        super.onStop();
        torque.unbind(this);
    }

    // ---------------------------------------------------------------- tela

    private TextView section(String s) {
        TextView t = Ui.text(this, s, 18, Ui.TEXT, true);
        t.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 8));
        return t;
    }

    private void refresh() {
        List<GaugeView> pv = new java.util.ArrayList<>();
        for (Prefs.Gauge g : gs) {
            GaugeView v = new GaugeView(this, g);
            v.setValue(g.min + (g.max - g.min) * 0.62f);
            pv.add(v);
        }
        final int layout = Prefs.gaugeLayout(this);
        Bars.arrange(this, preview, pv, layout, Prefs.heroIndex(this, gs));

        layoutRow.removeAllViews();
        for (int k = 0; k < LAYOUT_NAMES.length; k++) {
            final int lay = k;
            boolean on = k == layout;
            TextView b = Ui.button(this, LAYOUT_NAMES[k], on ? Ui.ACCENT : Ui.CARD, on ? 0xFF06121A : Ui.TEXT);
            b.setTextSize(15);
            b.setPadding(0, 0, 0, 0);
            b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { setLayout(lay); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            if (k > 0) lp.leftMargin = Ui.dp(this, 6);
            layoutRow.addView(b, lp);
        }

        countRow.removeAllViews();
        for (int n = 1; n <= Prefs.MAX_GAUGES; n++) {
            final int count = n;
            boolean on = n == gs.size();
            TextView b = Ui.button(this, String.valueOf(n), on ? Ui.ACCENT : Ui.CARD, on ? 0xFF06121A : Ui.TEXT);
            b.setPadding(0, 0, 0, 0);
            b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { setCount(count); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            if (n > 1) lp.leftMargin = Ui.dp(this, 6);
            countRow.addView(b, lp);
        }

        list.removeAllViews();
        for (int i = 0; i < gs.size(); i++) list.addView(row(i), rowParams());
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 8);
        return lp;
    }

    private View row(final int i) {
        final Prefs.Gauge g = gs.get(i);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setBackground(Ui.card(this, i == highlight ? 0xFF1C3350 : Ui.CARD));
        int p = Ui.dp(this, 12);
        r.setPadding(p, p, p, p);

        final boolean heroMode = Prefs.gaugeLayout(this) == Prefs.LAYOUT_HERO;
        final boolean isHero = heroMode && Prefs.heroIndex(this, gs) == i;
        TextView name = Ui.text(this, (i + 1) + ".  " + g.name + (g.unit.isEmpty() ? "" : " (" + g.unit + ")")
            + (isHero ? "   ★ no centro" : ""), 19, isHero ? Ui.ACCENT : Ui.TEXT, true);
        r.addView(name);
        TextView info = Ui.text(this, "Estilo: " + STYLE_NAMES[Math.max(0, Math.min(STYLE_NAMES.length - 1, g.style))]
            + "   ·   Escala: " + num(g.min) + " a " + num(g.max)
            + "   ·   Número: " + FMT_NAMES[Math.max(0, Math.min(5, g.fmt))]
            + "\nCores: " + zonesText(g), 14, Ui.MUTED, false);
        info.setLineSpacing(0, 1.25f);
        info.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 10));
        r.addView(info);

        LinearLayout btns = new LinearLayout(this);
        btns.addView(small("Sensor", new Runnable() { @Override public void run() { pickSensor(i); } }), weight(2.2f, false));
        btns.addView(small("Estilo", new Runnable() { @Override public void run() { pickStyle(i); } }), weight(2f, true));
        btns.addView(small("◀", new Runnable() { @Override public void run() { move(i, -1); } }), weight(1f, true));
        btns.addView(small("▶", new Runnable() { @Override public void run() { move(i, 1); } }), weight(1f, true));
        btns.addView(small("✕", new Runnable() { @Override public void run() { remove(i); } }), weight(1f, true));
        r.addView(btns, new LinearLayout.LayoutParams(-1, Ui.dp(this, 48)));
        LinearLayout btns2 = new LinearLayout(this);
        btns2.addView(small("Mín. e máx.", new Runnable() { @Override public void run() { editRange(i); } }), weight(1f, false));
        btns2.addView(small("Número", new Runnable() { @Override public void run() { pickFormat(i); } }), weight(1f, true));
        btns2.addView(small("Cores", new Runnable() { @Override public void run() { editColors(i); } }), weight(1f, true));
        if (heroMode) btns2.addView(small(isHero ? "★ Centro" : "☆ Centro", new Runnable() { @Override public void run() {
            Prefs.setHero(GaugeSetupActivity.this, gs.get(i));
            save();
        } }), weight(1f, true));
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(-1, Ui.dp(this, 48));
        b2.topMargin = Ui.dp(this, 6);
        r.addView(btns2, b2);
        return r;
    }

    private TextView small(String s, final Runnable action) {
        TextView b = Ui.button(this, s, Ui.CARD_2, Ui.TEXT);
        b.setTextSize(15);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { action.run(); } });
        return b;
    }

    private LinearLayout.LayoutParams weight(float w, boolean gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, w);
        if (gap) lp.leftMargin = Ui.dp(this, 6);
        return lp;
    }

    private void save() {
        Prefs.saveGauges(this, gs);
        gs = Prefs.gauges(this);
        OverlayService.refresh();
        refresh();
    }

    // ---------------------------------------------------------------- acoes

    private void setCount(int n) {
        highlight = -1;
        while (gs.size() > n) gs.remove(gs.size() - 1);
        while (gs.size() < n) {
            Prefs.Gauge g = Prefs.suggestion(this, gs);
            if (g == null) break;
            gs.add(g);
        }
        save();
    }

    private void setLayout(int l) {
        Prefs.setGaugeLayout(this, l);
        if (l == Prefs.LAYOUT_HERO) toast("Toque em \"☆ Centro\" no manômetro que deve ficar grande no meio.");
        save();
    }

    private void move(int i, int d) {
        int j = i + d;
        if (j < 0 || j >= gs.size()) return;
        Collections.swap(gs, i, j);
        highlight = j;
        save();
    }

    private void remove(int i) {
        if (gs.size() <= 1) { toast("Precisa ter pelo menos um manômetro."); return; }
        gs.remove(i);
        highlight = -1;
        save();
    }

    private void pickStyle(final int i) {
        new Dlg(this)
            .setTitle("Estilo de " + gs.get(i).name)
            .setSingleChoiceItems(STYLE_NAMES, Math.min(STYLE_NAMES.length - 1, gs.get(i).style), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    gs.get(i).style = w;
                    d.dismiss();
                    save();
                }
            }).show();
    }

    private void styleForAll() {
        new Dlg(this)
            .setTitle("Estilo para todos")
            .setItems(STYLE_NAMES, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    for (Prefs.Gauge g : gs) g.style = w;
                    save();
                }
            }).show();
    }

    private void confirmReset() {
        new Dlg(this)
            .setTitle("Restaurar padrão?")
            .setMessage("Volta para Velocidade, RPM, Motor e Bateria, no estilo Arco.")
            .setPositiveButton("Restaurar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Prefs.resetGauges(GaugeSetupActivity.this);
                    gs = Prefs.gauges(GaugeSetupActivity.this);
                    highlight = -1;
                    OverlayService.refresh();
                    refresh();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void editRange(final int i) {
        final Prefs.Gauge g = gs.get(i);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        l.setPadding(p, p / 2, p, 0);
        final EditText min = numberField("Mínimo", g.min);
        final EditText max = numberField("Máximo", g.max);
        l.addView(min);
        l.addView(max);
        new Dlg(this)
            .setTitle("Faixa de " + g.name + (g.unit.isEmpty() ? "" : " (" + g.unit + ")"))
            .setMessage("Valores do começo e do fim da escala do manômetro. As cores (bom e ruim) ficam em \"Cores\".")
            .setView(l)
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    try {
                        float a = Float.parseFloat(min.getText().toString().replace(',', '.').trim());
                        float b = Float.parseFloat(max.getText().toString().replace(',', '.').trim());
                        if (b <= a) { toast("O máximo precisa ser maior que o mínimo."); return; }
                        g.min = a;
                        g.max = b;
                        save();
                    } catch (NumberFormatException e) { toast("Número inválido"); }
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    static final String[] FMT_NAMES = {"Automático", "Inteiro (123)", "1 casa decimal (12,3)", "2 casas decimais (1,23)", "Porcentagem da escala (%)", "Combustível: % grande e litros pequenos (100% · 52 L)"};

    private void pickFormat(final int i) {
        new Dlg(this)
            .setTitle("Número de " + gs.get(i).name)
            .setSingleChoiceItems(FMT_NAMES, gs.get(i).fmt, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    gs.get(i).fmt = w;
                    d.dismiss();
                    highlight = i;
                    save();
                }
            }).show();
    }

    private static String zonesText(Prefs.Gauge g) {
        if (!g.hasZones()) return "sem cores";
        StringBuilder b = new StringBuilder();
        if (!Float.isNaN(g.redLow)) b.append("vermelho até ").append(num(g.redLow)).append(", ");
        if (!Float.isNaN(g.yellowLow)) b.append("amarelo até ").append(num(g.yellowLow)).append(", ");
        b.append("verde");
        if (!Float.isNaN(g.yellowHigh)) b.append(", amarelo a partir de ").append(num(g.yellowHigh));
        if (!Float.isNaN(g.redHigh)) b.append(", vermelho a partir de ").append(num(g.redHigh));
        return b.toString();
    }

    /** O que e bom e o que e ruim: limites de amarelo e vermelho, abaixo e acima. */
    private void editColors(final int i) {
        final Prefs.Gauge g = gs.get(i);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        l.setPadding(p, p / 2, p, 0);
        final EditText rl = colorField(l, "Vermelho quando for até (baixo ruim)", g.redLow, Ui.DANGER);
        final EditText yl = colorField(l, "Amarelo quando for até", g.yellowLow, Ui.WARN);
        final EditText yh = colorField(l, "Amarelo a partir de", g.yellowHigh, Ui.WARN);
        final EditText rh = colorField(l, "Vermelho a partir de (alto ruim)", g.redHigh, Ui.DANGER);
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        new Dlg(this)
            .setTitle("Cores de " + g.name + (g.unit.isEmpty() ? "" : " (" + g.unit + ")"))
            .setMessage("Entre os limites fica verde. Deixe em branco o que não usar: "
                + "quando alto é ruim (temperatura, rotação), preencha só os \"a partir de\"; quando baixo é ruim (combustível, média), só os \"até\"; "
                + "a bateria usa os quatro. Tudo em branco = sem cores.")
            .setView(sv)
            .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    try {
                        float a = opt(rl), b = opt(yl), c = opt(yh), e = opt(rh);
                        if ((!Float.isNaN(a) && !Float.isNaN(b) && a > b) || (!Float.isNaN(c) && !Float.isNaN(e) && c > e)
                            || (!Float.isNaN(b) && !Float.isNaN(c) && b >= c)) {
                            toast("Os limites precisam estar em ordem: vermelho baixo < amarelo baixo < amarelo alto < vermelho alto.");
                            return;
                        }
                        g.redLow = a; g.yellowLow = b; g.yellowHigh = c; g.redHigh = e;
                        g.zonesSet = true;
                        highlight = i;
                        save();
                    } catch (NumberFormatException ex) { toast("Número inválido"); }
                }
            })
            .setNeutralButton("Padrão do sensor", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Sensors.defaultZones(g);
                    highlight = i;
                    save();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private EditText colorField(LinearLayout l, String label, float v, int color) {
        TextView t = Ui.text(this, label, 14, color, true);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        l.addView(t);
        EditText e = numberField("em branco = não usa", v);
        if (Float.isNaN(v)) e.setText("");
        l.addView(e);
        return e;
    }

    private static float opt(EditText e) {
        String s = e.getText().toString().replace(',', '.').trim();
        return s.isEmpty() ? Float.NaN : Float.parseFloat(s);
    }

    private EditText numberField(String hint, float v) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        e.setText(num(v));
        return e;
    }

    private static String num(float v) {
        if (v == Math.round(v)) return String.valueOf(Math.round(v));
        return String.format(Locale.ROOT, "%.2f", v).replace('.', ',');
    }

    // ---------------------------------------------------------------- escolha do sensor

    private void pickSensor(final int i) {
        if (Prefs.direct(this)) { showSensorList(i, directOptions()); return; }
        if (!torque.isBound()) {
            toast("Torque Pro não conectado: mostrando os sensores padrão do OBD2.");
            showSensorList(i, standardTorqueOptions());
            return;
        }
        toast("Lendo sensores do Torque...");
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Prefs.Gauge> opts = torqueOptions();
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (isFinishing()) return;
                        if (opts.isEmpty()) {
                            toast("O Torque não respondeu: mostrando os sensores padrão do OBD2.");
                            showSensorList(i, standardTorqueOptions());
                        } else showSensorList(i, opts);
                    }
                });
            }
        }).start();
    }

    private void showSensorList(final int i, final List<Prefs.Gauge> opts) {
        if (i >= gs.size()) return;
        String[] labels = new String[opts.size()];
        int checked = -1;
        String cur = gs.get(i).id;
        for (int k = 0; k < opts.size(); k++) {
            Prefs.Gauge o = opts.get(k);
            String full = longNames.size() > k ? longNames.get(k) : o.name;
            labels[k] = full + (o.unit.isEmpty() ? "" : "  (" + o.unit + ")");
            if (o.id.equals(cur) || Sensors.torqueHead(o.id).equals(Sensors.torqueHead(cur))) checked = k;
        }
        new Dlg(this)
            .setTitle("Sensor do manômetro " + (i + 1))
            .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    d.dismiss();
                    Prefs.Gauge n = opts.get(w);
                    n.style = gs.get(i).style;
                    gs.set(i, n);
                    highlight = i;
                    save();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    /** Nomes completos da ultima lista montada (mesma ordem das opcoes). */
    private final List<String> longNames = new ArrayList<>();

    private List<Prefs.Gauge> directOptions() {
        ObdDirect o = ObdDirect.get(this);
        List<ObdDirect.Pid> pids = o.isSupportedKnown() ? o.supportedPids() : new ArrayList<>(ObdDirect.PIDS.values());
        List<Prefs.Gauge> l = new ArrayList<>();
        longNames.clear();
        addTank(l, longNames);
        for (ObdDirect.Pid p : pids) {
            l.add(new Prefs.Gauge(p.id, p.shortName, p.unit, p.min, p.max));
            longNames.add(p.name);
        }
        return l;
    }

    /** Sem o Torque conectado: PIDs padrao, resolvidos pelo Torque depois (ids "?0d"). */
    private List<Prefs.Gauge> standardTorqueOptions() {
        List<Prefs.Gauge> l = new ArrayList<>();
        longNames.clear();
        addTank(l, longNames);
        for (ObdDirect.Pid p : ObdDirect.PIDS.values()) {
            String id = ObdDirect.VOLT_ID.equals(p.id) ? "?ff1238" : "?" + p.id.toLowerCase(Locale.ROOT);
            l.add(new Prefs.Gauge(id, p.shortName, p.unit, p.min, p.max));
            longNames.add(p.name);
        }
        return l;
    }

    /** Todos os sensores do Torque, traduzidos e em unidades metricas. Roda fora da tela. */
    private List<Prefs.Gauge> torqueOptions() {
        final List<Prefs.Gauge> out = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        String[] ids = torque.listAllPids();
        String[] info = ids == null ? null : torque.pidInformation(ids);
        if (ids == null || info == null || info.length != ids.length) return out;
        final List<Integer> rank = new ArrayList<>();
        List<String> order = new ArrayList<>(ObdDirect.PIDS.keySet());
        for (int k = 0; k < ids.length; k++) {
            String[] f = info[k] == null ? new String[0] : info[k].split(",");
            if (f.length < 5) continue;
            String[] pt = Sensors.torqueName(ids[k], f[0].trim(), f[1].trim());
            Object[] mu = Sensors.metricUnit(f[2].trim());
            int conv = (Integer) mu[1];
            float max = parse(f[3], 100), min = parse(f[4], 0);
            if (max <= min) { min = 0; max = 100; }
            ObdDirect.Pid sp = Sensors.standardPid(ids[k]);
            Prefs.Gauge g;
            if (sp != null && conv == Sensors.CONV_NONE) {
                g = new Prefs.Gauge(ids[k], sp.shortName, sp.unit, sp.min, sp.max);
            } else {
                g = new Prefs.Gauge(ids[k], pt[1], (String) mu[0],
                    Math.round(Sensors.convert(conv, min)), Math.round(Sensors.convert(conv, max)));
                g.conv = conv;
                if (g.max <= g.min) g.max = g.min + 1;
            }
            out.add(g);
            names.add(pt[0]);
            int r = sp != null ? order.indexOf(sp.id) : "ff1238".equals(Sensors.torqueHead(ids[k])) ? order.indexOf(ObdDirect.VOLT_ID) : 10000;
            rank.add(r < 0 ? 10000 : r);
        }
        // padrao primeiro (na ordem do OBD2), depois o resto em ordem alfabetica
        List<Integer> idx = new ArrayList<>();
        for (int k = 0; k < out.size(); k++) idx.add(k);
        final Collator col = Collator.getInstance(new Locale("pt", "BR"));
        Collections.sort(idx, new Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) {
                int c = rank.get(a) - rank.get(b);
                return c != 0 ? c : col.compare(names.get(a), names.get(b));
            }
        });
        final List<Prefs.Gauge> sorted = new ArrayList<>();
        final List<String> sortedNames = new ArrayList<>();
        addTank(sorted, sortedNames);
        for (int k : idx) { sorted.add(out.get(k)); sortedNames.add(names.get(k)); }
        ui.post(new Runnable() { @Override public void run() { longNames.clear(); longNames.addAll(sortedNames); } });
        return sorted;
    }

    /** Sensores calculados do tanque (consumo medio, autonomia...) no topo da lista. */
    private void addTank(List<Prefs.Gauge> l, List<String> names) {
        for (ObdDirect.Pid p : Tank.sensors()) {
            float max = Tank.LEFT.equals(p.id) || Tank.USED.equals(p.id) ? Tank.capacity(this) : p.max;
            l.add(new Prefs.Gauge(p.id, p.shortName, p.unit, p.min, max));
            names.add("\u26fd " + p.name);
        }
    }

    private static float parse(String s, float def) {
        try { return Float.parseFloat(s.trim()); } catch (Exception e) { return def; }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
