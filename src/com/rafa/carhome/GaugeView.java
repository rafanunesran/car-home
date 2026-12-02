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

    private static int colorFor(float f) { return f >= 0.9f ? Ui.DANGER : f >= 0.75f ? Ui.WARN : Ui.ACCENT; }

    private String label() { return cfg.name + (cfg.unit.isEmpty() ? "" : " " + cfg.unit); }

    private String text() { return ok() ? fmt(value, cfg.max - cfg.min) : "--"; }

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
        arc.setColor(colorFor(f));
        if (ok()) c.drawArc(box, 140, 260 * f, false, arc);
        big.setTextSize(r * 0.62f);
        big.setColor(Ui.TEXT);
        c.drawText(text(), cx, cy + r * 0.18f, big);
        small.setTextSize(Math.max(9, r * 0.30f));
        c.drawText(label(), cx, cy + r * 0.80f, small);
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
        // faixa vermelha nos ultimos 15%
        float bandR = r * 0.86f;
        box.set(cx - bandR, cy - bandR, cx + bandR, cy + bandR);
        arc.setStrokeWidth(Math.max(2, r * 0.07f));
        arc.setColor(0xAAFF4D4F);
        arc.setStrokeCap(Paint.Cap.BUTT);
        c.drawArc(box, start + sweep * 0.85f, sweep * 0.15f, false, arc);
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
        c.drawText(label(), cx, cy + r * 0.80f, small);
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

    // ---- Digital: numero grande, nome em cima, linha de cor embaixo
    private void drawDigital(Canvas c) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f;
        small.setTextSize(Math.max(9, h * 0.15f));
        c.drawText(label(), cx, h * 0.22f, small);
        float f = frac();
        big.setColor(ok() ? (f >= 0.75f ? colorFor(f) : Ui.TEXT) : Ui.MUTED);
        float ts = h * 0.52f;
        big.setTextSize(ts);
        String t = text();
        float tw = big.measureText(t);
        if (tw > w * 0.92f) { ts *= w * 0.92f / tw; big.setTextSize(ts); }
        c.drawText(t, cx, h * 0.70f, big);
        line.setStrokeWidth(Math.max(2, h * 0.04f));
        line.setColor(0xFF263140);
        float y = h * 0.88f, x0 = w * 0.18f, x1 = w * 0.82f;
        c.drawLine(x0, y, x1, y, line);
        if (ok()) {
            line.setColor(colorFor(f));
            c.drawLine(x0, y, x0 + (x1 - x0) * Math.max(0.02f, f), y, line);
        }
    }

    // ---- Barra: nome e valor em cima, barra horizontal que enche
    private void drawBar(Canvas c) {
        float w = getWidth(), h = getHeight();
        float pad = w * 0.08f;
        small.setTextAlign(Paint.Align.LEFT);
        small.setTextSize(Math.max(9, h * 0.15f));
        c.drawText(label(), pad, h * 0.26f, small);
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
            fill.setColor(colorFor(f));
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
