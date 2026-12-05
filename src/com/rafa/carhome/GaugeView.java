package com.rafa.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import java.util.Locale;

/** Manometro compacto com 4 estilos: arco, ponteiro classico, digital e barra. */
final class GaugeView extends View {
    final Prefs.Gauge cfg;
    private float value = Float.NaN;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    GaugeView(Context c, Prefs.Gauge cfg) {
        super(c);
        this.cfg = cfg;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(0xFF263140);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        big.setColor(Ui.TEXT);
        big.setTextAlign(Paint.Align.CENTER);
        big.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        small.setColor(Ui.MUTED);
        small.setTextAlign(Paint.Align.CENTER);
    }

    void setValue(float v) {
        if (Float.compare(v, value) != 0) { value = v; invalidate(); }
    }

    private boolean ok() { return !Float.isNaN(value) && !Float.isInfinite(value); }

    private float frac() {
        float span = cfg.max - cfg.min;
        return ok() && span > 0 ? Math.max(0, Math.min(1, (value - cfg.min) / span)) : 0;
    }

    private static int zoneColor(int z) { return z == 2 ? Ui.DANGER : z == 1 ? Ui.WARN : z == 0 ? Ui.OK : Ui.ACCENT; }

    /** Cor pelo valor atual e pelas faixas do manometro (verde, amarelo, vermelho). */
    private int color() { return zoneColor(ok() ? cfg.zone(value) : -1); }

    /** Sensor de combustivel no tanque (nivel em % ou litros restantes). */
    private boolean fuelSensor() {
        if (Tank.LEFT.equals(cfg.id) || "2F".equals(cfg.id)) return true;
        ObdDirect.Pid p = Sensors.standardPid(cfg.id);
        return p != null && "2F".equals(p.id);
    }

    /** Variante do tanque: porcentagem grande e litros pequenos (automatico nos sensores de combustivel). */
    private boolean fuelView() {
        return cfg.fmt == Prefs.Gauge.FMT_FUEL || (cfg.fmt == Prefs.Gauge.FMT_AUTO && fuelSensor());
    }

    /** {porcentagem, litros} do valor atual; litros NaN se nao der para calcular. */
    private float[] fuel() {
        float cap = Tank.capacity(getContext());
        if ("L".equals(cfg.unit)) return new float[] {cap > 0 ? value / cap * 100f : Float.NaN, value};
        float pct = "%".equals(cfg.unit) ? value : frac() * 100f;
        return new float[] {pct, pct / 100f * cap};
    }

    /** Observacao pequena (litros) da variante do tanque, ou "". */
    private String note() {
        if (!fuelView()) return "";
        if (!ok()) return "-- L";
        float l = fuel()[1];
        return Float.isNaN(l) ? "" : Math.round(l) + " L";
    }

    private String label() {
        if (fuelView()) return cfg.name;
        String u = cfg.fmt == Prefs.Gauge.FMT_PCT ? "%" : cfg.unit;
        return cfg.name + (u.isEmpty() ? "" : " " + u);
    }

    /** Nome com a observacao, para os estilos que tem uma linha so de texto pequeno. */
    private String labelWithNote() {
        String n = note();
        return n.isEmpty() ? label() : label() + " \u00b7 " + n;
    }

    private String text() {
        if (!ok()) return "--";
        float v = value;
        if (fuelView()) return Math.round(Math.max(0, Math.min(100, fuel()[0]))) + "%";
        switch (cfg.fmt) {
            case Prefs.Gauge.FMT_INT: return String.valueOf(Math.round(v));
            case Prefs.Gauge.FMT_1: return String.format(Locale.ROOT, "%.1f", v).replace('.', ',');
            case Prefs.Gauge.FMT_2: return String.format(Locale.ROOT, "%.2f", v).replace('.', ',');
            case Prefs.Gauge.FMT_PCT: return String.valueOf(Math.round(frac() * 100));
            default: return fmt(v, cfg.max - cfg.min);
        }
    }

    /** Diminui o texto pequeno para caber na largura (nome + litros no arco). */
    private void fitSmall(String t, float maxW) {
        float tw = small.measureText(t);
        if (tw > maxW && tw > 0) small.setTextSize(Math.max(7, small.getTextSize() * maxW / tw));
    }

    /** Posicao (0 a 1) de um valor na escala. */
    private float pos(float v) {
        float span = cfg.max - cfg.min;
        return span > 0 ? Math.max(0, Math.min(1, (v - cfg.min) / span)) : 0;
    }

    @Override protected void onDraw(Canvas c) {
        switch (cfg.style) {
            case Prefs.Gauge.NEEDLE: drawNeedle(c); break;
            case Prefs.Gauge.DIGITAL: drawDigital(c); break;
            case Prefs.Gauge.BAR: drawBar(c); break;
            default: drawArc(c); break;
        }
    }

    // ---- Arco: anel de 260 graus que enche, numero no meio
    private void drawArc(Canvas c) {
        float w = getWidth(), h = getHeight();
        float size = Math.min(w, h * 1.15f);
        float stroke = Math.max(4, size * 0.08f);
        float r = size / 2f - stroke;
        float cx = w / 2f, cy = h / 2f + stroke * 0.6f;
        box.set(cx - r, cy - r, cx + r, cy + r);
        track.setStrokeWidth(stroke);
        arc.setStrokeWidth(stroke);
        c.drawArc(box, 140, 260, false, track);
        float f = frac();
        arc.setColor(color());
        if (ok()) c.drawArc(box, 140, 260 * f, false, arc);
        big.setTextSize(r * 0.62f);
        big.setColor(Ui.TEXT);
        c.drawText(text(), cx, cy + r * 0.18f, big);
        small.setTextSize(Math.max(9, r * 0.30f));
        fitSmall(labelWithNote(), r * 1.5f);
        c.drawText(labelWithNote(), cx, cy + r * 0.80f, small);
    }

    // ---- Ponteiro classico: mostrador com escala, faixa vermelha e agulha
    private void drawNeedle(Canvas c) {
        float w = getWidth(), h = getHeight();
        float size = Math.min(w, h * 1.12f);
        float r = size / 2f - 2;
        float cx = w / 2f, cy = h / 2f + r * 0.12f;
        fill.setColor(0xFF10161E);
        c.drawCircle(cx, cy, r, fill);
        line.setColor(0xFF2A3644);
        line.setStrokeWidth(Math.max(1.5f, r * 0.03f));
        c.drawCircle(cx, cy, r, line);

        float start = 150, sweep = 240;
        // faixas amarela e vermelha conforme as cores do manometro
        float bandR = r * 0.86f;
        box.set(cx - bandR, cy - bandR, cx + bandR, cy + bandR);
        arc.setStrokeWidth(Math.max(2, r * 0.07f));
        arc.setStrokeCap(Paint.Cap.BUTT);
        final int red = 0xAAFF4D4F, yellow = 0xAAFFB020;
        if (!Float.isNaN(cfg.redLow)) seg(c, start, sweep, 0, pos(cfg.redLow), red);
        if (!Float.isNaN(cfg.yellowLow)) seg(c, start, sweep, Float.isNaN(cfg.redLow) ? 0 : pos(cfg.redLow), pos(cfg.yellowLow), yellow);
        if (!Float.isNaN(cfg.yellowHigh)) seg(c, start, sweep, pos(cfg.yellowHigh), Float.isNaN(cfg.redHigh) ? 1 : pos(cfg.redHigh), yellow);
        if (!Float.isNaN(cfg.redHigh)) seg(c, start, sweep, pos(cfg.redHigh), 1, red);
        arc.setStrokeCap(Paint.Cap.ROUND);
        // escala: 21 marcas, 5 maiores
        for (int i = 0; i <= 20; i++) {
            double a = Math.toRadians(start + sweep * i / 20f);
            boolean major = i % 5 == 0;
            float r1 = r * (major ? 0.70f : 0.78f), r2 = r * 0.90f;
            line.setColor(major ? Ui.TEXT : 0xFF5A6878);
            line.setStrokeWidth(Math.max(1, r * (major ? 0.045f : 0.025f)));
            c.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                       cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, line);
        }
        // valor e nome
        big.setTextSize(r * 0.34f);
        big.setColor(Ui.TEXT);
        c.drawText(text(), cx, cy + r * 0.52f, big);
        small.setTextSize(Math.max(8, r * 0.22f));
        fitSmall(labelWithNote(), r * 1.4f);
        c.drawText(labelWithNote(), cx, cy + r * 0.80f, small);
        // agulha
        float f = frac();
        double a = Math.toRadians(start + sweep * f);
        line.setColor(ok() ? 0xFFFF6A3D : 0xFF5A6878);
        line.setStrokeWidth(Math.max(2, r * 0.06f));
        c.drawLine(cx - (float) Math.cos(a) * r * 0.12f, cy - (float) Math.sin(a) * r * 0.12f,
                   cx + (float) Math.cos(a) * r * 0.80f, cy + (float) Math.sin(a) * r * 0.80f, line);
        fill.setColor(0xFFDDE3EA);
        c.drawCircle(cx, cy, r * 0.09f, fill);
    }

    /** Desenha um trecho da escala entre as posicoes a e b (0 a 1). */
    private void seg(Canvas c, float start, float sweep, float a, float b, int color) {
        if (b <= a) return;
        arc.setColor(color);
        c.drawArc(box, start + sweep * a, sweep * (b - a), false, arc);
    }

    // ---- Digital: so o numero, na cor da faixa (verde, amarelo, vermelho), com o nome em cima
    private void drawDigital(Canvas c) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f;
        String n = note();
        small.setTextSize(Math.max(9, h * 0.15f));
        c.drawText(label(), cx, h * 0.22f, small);
        int zn = ok() ? cfg.zone(value) : -1;
        big.setColor(!ok() ? Ui.MUTED : zn >= 0 ? zoneColor(zn) : Ui.TEXT);
        float ts = h * (n.isEmpty() ? 0.58f : 0.50f);
        big.setTextSize(ts);
        String t = text();
        float tw = big.measureText(t);
        if (tw > w * 0.92f) { ts *= w * 0.92f / tw; big.setTextSize(ts); }
        c.drawText(t, cx, n.isEmpty() ? h * 0.80f : h * 0.70f, big);
        if (!n.isEmpty()) {
            small.setTextSize(Math.max(9, h * 0.16f));
            c.drawText(n, cx, h * 0.92f, small);
        }
    }

    // ---- Barra: nome e valor em cima, barra horizontal que enche
    private void drawBar(Canvas c) {
        float w = getWidth(), h = getHeight();
        float pad = w * 0.08f;
        small.setTextAlign(Paint.Align.LEFT);
        small.setTextSize(Math.max(9, h * 0.15f));
        c.drawText(labelWithNote(), pad, h * 0.26f, small);
        small.setTextAlign(Paint.Align.CENTER);
        float f = frac();
        big.setTextAlign(Paint.Align.LEFT);
        big.setColor(ok() ? Ui.TEXT : Ui.MUTED);
        big.setTextSize(h * 0.34f);
        c.drawText(text(), pad, h * 0.60f, big);
        big.setTextAlign(Paint.Align.CENTER);
        float bh = Math.max(6, h * 0.14f), top = h * 0.72f;
        box.set(pad, top, w - pad, top + bh);
        fill.setColor(0xFF263140);
        c.drawRoundRect(box, bh / 2, bh / 2, fill);
        if (ok()) {
            box.set(pad, top, pad + (w - 2 * pad) * Math.max(0.04f, f), top + bh);
            fill.setColor(color());
            c.drawRoundRect(box, bh / 2, bh / 2, fill);
        }
    }

    /** Casas decimais so em escalas pequenas (bateria, turbo); velocidade e rpm sem decimais. */
    private static String fmt(float v, float span) {
        boolean dec = span <= 50 && Math.abs(v) < 100;
        String s = String.format(Locale.ROOT, dec ? "%.1f" : "%.0f", v);
        return s.replace('.', ',');
    }
}
