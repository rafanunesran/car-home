package com.rafa.carhome;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import java.util.Locale;

/** Manometro compacto com 12 estilos (arco, ponteiro, digital, barra, LEDs, neon, meia-lua, coluna, bloco, grafico, regua, LCD). */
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

    /** 9.4: manometro da marcha engatada (desenho proprio, com a seta da marcha ideal). */
    private final boolean gear;

    GaugeView(Context c, Prefs.Gauge cfg) {
        super(c);
        this.cfg = cfg;
        gear = Gear.GEAR.equals(cfg.id);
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

    // historico para o estilo Grafico: uma amostra a cada 2 s, ultimos 5 minutos
    private static final int HIST = 150;
    private final float[] hist = new float[HIST];
    private int histN, histPos;
    private long lastSample;
    private final Path path = new Path();

    void setValue(float v) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (!Float.isNaN(v) && !Float.isInfinite(v) && now - lastSample >= 2000) {
            lastSample = now;
            hist[histPos] = v;
            histPos = (histPos + 1) % HIST;
            if (histN < HIST) histN++;
            if (cfg.style == Prefs.Gauge.SPARK && Float.compare(v, value) == 0) invalidate();
        }
        if (Float.compare(v, value) != 0) { value = v; invalidate(); }
        else if (gear) invalidate(); // a seta da marcha ideal muda sem a marcha mudar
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
        if (p != null && "2F".equals(p.id)) return true;
        // sensores do Torque com ID proprio (nivel do tanque ou combustivel restante), reconhecidos pelo nome
        if (!"%".equals(cfg.unit) && !"L".equals(cfg.unit)) return false;
        String n = cfg.name == null ? "" : cfg.name.trim().toLowerCase(Locale.ROOT);
        return n.equals("tanque") || n.equals("restante") || n.startsWith("nível de combust")
            || n.startsWith("combustível restante") || n.startsWith("fuel level") || n.startsWith("fuel remaining");
    }

    /** Variante do tanque: porcentagem grande e litros pequenos (automatico nos sensores de combustivel). */
    private boolean fuelView() {
        return cfg.fmt == Prefs.Gauge.FMT_FUEL
            || ((cfg.fmt == Prefs.Gauge.FMT_AUTO || cfg.fmt == Prefs.Gauge.FMT_PCT) && fuelSensor());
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
        if (Gear.isGear(cfg.id)) return Gear.label(value) + (Gear.IDEAL.equals(cfg.id) ? "\u00aa" : "");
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
        if (gear) { drawGear(c); return; }
        switch (cfg.style) {
            case Prefs.Gauge.NEEDLE: drawNeedle(c); break;
            case Prefs.Gauge.DIGITAL: drawDigital(c); break;
            case Prefs.Gauge.BAR: drawBar(c); break;
            case Prefs.Gauge.LED: drawLed(c); break;
            case Prefs.Gauge.NEON: drawNeon(c); break;
            case Prefs.Gauge.HALF: drawHalf(c); break;
            case Prefs.Gauge.COLUMN: drawColumn(c); break;
            case Prefs.Gauge.TILE: drawTile(c); break;
            case Prefs.Gauge.SPARK: drawSpark(c); break;
            case Prefs.Gauge.RULER: drawRuler(c); break;
            case Prefs.Gauge.LCD: drawLcd(c); break;
            case Prefs.Gauge.TILE_FILL: drawTileFill(c, false); break;
            case Prefs.Gauge.TILE_FILL_V: drawTileFill(c, true); break;
            default: drawArc(c); break;
        }
    }

    // ---- Marcha (9.5): so a orientacao. Seta verde (subir) ou amarela (reduzir) com a marcha certa;
    // na marcha certa um ✓; parado, embreagem pisada ou sem dados, um traco.
    private void drawGear(Canvas c) {
        c0 = c;
        float w = getWidth(), h = getHeight();
        int sh = ok() && value >= 1 ? Gear.shift() : 0;
        float target = Gear.ideal();
        if (Float.isNaN(target)) sh = 0;
        if (sh == 0) {
            boolean good = ok() && value >= 1;
            small.setColor(Ui.MUTED);
            small.setTextSize(Math.max(9, h * 0.15f));
            c.drawText(cfg.name, w / 2f, h * 0.22f, small);
            big.setColor(good ? Ui.OK : Ui.MUTED);
            big.setTextSize(h * (good ? 0.52f : 0.56f));
            c.drawText(good ? "\u2713" : "\u2013", w / 2f, h * 0.80f, big);
            big.setColor(Ui.TEXT);
            return;
        }
        int col = sh > 0 ? Ui.OK : Ui.WARN;
        // fundo levemente colorido para chamar a atencao sem tirar o olho da rua
        float pad = Math.min(w, h) * 0.05f;
        box.set(pad, pad, w - pad, h - pad);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor((col & 0x00FFFFFF) | 0x2E000000);
        c.drawRoundRect(box, h * 0.14f, h * 0.14f, fill);
        String tip = (sh > 0 ? "Suba p/ " : "Reduza p/ ") + Gear.label(target) + "\u00aa";
        smallText(tip, w / 2f, h * 0.24f, Math.max(9, h * 0.15f), w - pad * 4, col, Paint.Align.CENTER);
        // seta e a marcha certa, centralizadas
        String t = Gear.label(target);
        big.setTextSize(h * 0.56f);
        float tw = big.measureText(t), aw = h * 0.30f, gap = h * 0.08f;
        float x0 = (w - (aw + gap + tw)) / 2f, ax = x0 + aw / 2f, ay = h * 0.62f, ah = h * 0.40f;
        Path p = new Path();
        if (sh > 0) { p.moveTo(ax, ay - ah / 2); p.lineTo(ax + aw / 2, ay + ah / 2); p.lineTo(ax - aw / 2, ay + ah / 2); }
        else { p.moveTo(ax, ay + ah / 2); p.lineTo(ax + aw / 2, ay - ah / 2); p.lineTo(ax - aw / 2, ay - ah / 2); }
        p.close();
        fill.setColor(col);
        c.drawPath(p, fill);
        big.setColor(col);
        big.setTextAlign(Paint.Align.LEFT);
        c.drawText(t, x0 + aw + gap, h * 0.84f, big);
        big.setTextAlign(Paint.Align.CENTER);
        big.setColor(Ui.TEXT);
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

    // ================================================================ estilos novos (5.2)

    private static int alpha(int color, float a) { return (Math.round(a * 255) << 24) | (color & 0xFFFFFF); }

    /** Cor da escala numa posicao (0 a 1): pelas faixas do manometro, ou azul se nao tiver faixas. */
    private int scaleColor(float p) {
        return cfg.hasZones() ? zoneColor(cfg.zone(cfg.min + (cfg.max - cfg.min) * p)) : Ui.ACCENT;
    }

    /** Cor do numero: a da faixa do valor atual; branco sem faixas; cinza sem leitura. */
    private int valueColor() {
        if (!ok()) return Ui.MUTED;
        int z = cfg.zone(value);
        return z >= 0 ? zoneColor(z) : Ui.TEXT;
    }

    /** Cor de destaque (anel, barra): a da faixa, ou azul sem faixas. */
    private int accentColor() { return ok() ? color() : 0xFF5A6878; }

    private float fitBig(String t, float size, float maxW) {
        big.setTextSize(size);
        float tw = big.measureText(t);
        if (tw > maxW && tw > 0) { size *= maxW / tw; big.setTextSize(size); }
        return size;
    }

    private void smallText(String t, float x, float y, float size, float maxW, int color, Paint.Align al) {
        small.setTextAlign(al);
        small.setColor(color);
        small.setTextSize(size);
        fitSmall(t, maxW);
        c0.drawText(t, x, y, small);
        small.setTextAlign(Paint.Align.CENTER);
        small.setColor(Ui.MUTED);
    }
    private Canvas c0;

    /** Desenha as faixas amarela/vermelha num arco (para meia-lua e regua usa-se a versao reta). */
    private void zoneSegs(Canvas c, float start, float sweep, float a) {
        int n = 40;
        for (int i = 0; i < n; i++) {
            float p0 = i / (float) n, p1 = (i + 1) / (float) n;
            arc.setColor(alpha(scaleColor((p0 + p1) / 2), a));
            c.drawArc(box, start + sweep * p0, sweep * (p1 - p0) + 0.6f, false, arc);
        }
    }

    // ---- LEDs em gomos: arco de 16 gomos que acendem na cor da faixa de cada posicao
    private void drawLed(Canvas c) {
        float w = getWidth(), h = getHeight();
        float r = Math.min(w * 0.42f, h * 0.48f);
        float cx = w / 2f, cy = h * 0.56f;
        int n = 16; float start = 150, sweep = 240;
        int on = ok() ? Math.round(frac() * n) : 0;
        float rr = r * 0.9f;
        box.set(cx - rr, cy - rr, cx + rr, cy + rr);
        arc.setStrokeCap(Paint.Cap.BUTT);
        arc.setStrokeWidth(r * 0.17f);
        for (int i = 0; i < n; i++) {
            float a0 = start + sweep * i / n + 2, a1 = start + sweep * (i + 1) / n - 2;
            arc.setColor(i < on ? scaleColor((i + 0.5f) / n) : 0xFF1E2733);
            c.drawArc(box, a0, a1 - a0, false, arc);
        }
        arc.setStrokeCap(Paint.Cap.ROUND);
        String t = text();
        float s = fitBig(t, r * 0.62f, r * 1.3f);
        big.setColor(ok() ? Ui.TEXT : Ui.MUTED);
        c.drawText(t, cx, cy + s * 0.33f, big);
        c0 = c;
        smallText(labelWithNote(), cx, h * 0.95f, Math.max(9, h * 0.12f), w * 0.95f, Ui.MUTED, Paint.Align.CENTER);
    }

    // ---- Anel neon: circulo completo que enche, com brilho na cor da faixa
    private void drawNeon(Canvas c) {
        float w = getWidth(), h = getHeight();
        float r = Math.min(w * 0.40f, h * 0.40f);
        float cx = w / 2f, cy = h / 2f;
        box.set(cx - r, cy - r, cx + r, cy + r);
        track.setStrokeWidth(r * 0.12f);
        int old = track.getColor();
        track.setColor(0xFF1A222D);
        c.drawCircle(cx, cy, r, track);
        track.setColor(old);
        int col = accentColor();
        if (ok()) {
            arc.setStrokeWidth(r * 0.12f);
            arc.setColor(col);
            arc.setMaskFilter(new BlurMaskFilter(r * 0.22f, BlurMaskFilter.Blur.NORMAL));
            c.drawArc(box, -90, 360 * frac(), false, arc);
            arc.setMaskFilter(null);
            c.drawArc(box, -90, 360 * frac(), false, arc);
        }
        String t = text();
        float s = fitBig(t, r * 0.62f, r * 1.5f);
        big.setColor(ok() ? Ui.TEXT : Ui.MUTED);
        big.setShadowLayer(ok() ? r * 0.12f : 0, 0, 0, col);
        c.drawText(t, cx, cy + s * 0.2f, big);
        big.clearShadowLayer();
        c0 = c;
        smallText(labelWithNote(), cx, cy + r * 0.62f, Math.max(8, r * 0.24f), r * 1.25f, Ui.MUTED, Paint.Align.CENTER);
    }

    // ---- Meia-lua: semicirculo com faixas coloridas, escala e ponteiro; numero embaixo
    private void drawHalf(Canvas c) {
        float w = getWidth(), h = getHeight();
        float r = Math.min(w * 0.44f, h * 0.56f);
        float cx = w / 2f, cy = h * 0.66f;
        float br = r * 0.92f;
        box.set(cx - br, cy - br, cx + br, cy + br);
        arc.setStrokeCap(Paint.Cap.BUTT);
        arc.setStrokeWidth(r * 0.10f);
        zoneSegs(c, 180, 180, 0.75f);
        arc.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i <= 10; i++) {
            double a = Math.toRadians(180 + 180 * i / 10f);
            boolean major = i % 5 == 0;
            float r1 = r * (major ? 0.68f : 0.74f), r2 = r * 0.82f;
            line.setColor(major ? Ui.TEXT : 0xFF5A6878);
            line.setStrokeWidth(Math.max(1, r * (major ? 0.04f : 0.02f)));
            c.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                       cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, line);
        }
        double a = Math.toRadians(180 + 180 * frac());
        line.setColor(ok() ? 0xFFFF6A3D : 0xFF5A6878);
        line.setStrokeWidth(Math.max(2, r * 0.06f));
        c.drawLine(cx, cy, cx + (float) Math.cos(a) * r * 0.86f, cy + (float) Math.sin(a) * r * 0.86f, line);
        fill.setColor(0xFFDDE3EA);
        c.drawCircle(cx, cy, r * 0.08f, fill);
        String t = text();
        float s = fitBig(t, h * 0.22f, w * 0.8f);
        big.setColor(ok() ? Ui.TEXT : Ui.MUTED);
        c.drawText(t, cx, Math.min(h - 2, cy + s * 0.95f), big);
        c0 = c;
        smallText(labelWithNote(), cx, h * 0.16f, Math.max(8, h * 0.11f), w * 0.95f, Ui.MUTED, Paint.Align.CENTER);
    }

    // ---- Coluna: barra vertical a esquerda que enche de baixo para cima; nome, numero e unidade ao lado
    private void drawColumn(Canvas c) {
        float w = getWidth(), h = getHeight();
        float bw = Math.max(6, Math.min(w * 0.14f, h * 0.2f)), bx = w * 0.10f, top = h * 0.12f, bh = h * 0.76f;
        box.set(bx, top, bx + bw, top + bh);
        fill.setColor(0xFF263140);
        c.drawRoundRect(box, bw / 2, bw / 2, fill);
        if (ok()) {
            float fh = bh * Math.max(0.08f, frac());
            box.set(bx, top + bh - fh, bx + bw, top + bh);
            fill.setColor(color());
            c.drawRoundRect(box, bw / 2, bw / 2, fill);
        }
        float tx = bx + bw + w * 0.07f, maxW = w - tx - 4;
        c0 = c;
        smallText(cfg.name, tx, h * 0.30f, Math.max(9, h * 0.12f), maxW, Ui.MUTED, Paint.Align.LEFT);
        String t = text();
        big.setTextAlign(Paint.Align.LEFT);
        fitBig(t, h * 0.34f, maxW);
        big.setColor(ok() ? Ui.TEXT : Ui.MUTED);
        c.drawText(t, tx, h * 0.66f, big);
        big.setTextAlign(Paint.Align.CENTER);
        String u = note().isEmpty() ? (fuelView() ? "" : (cfg.fmt == Prefs.Gauge.FMT_PCT ? "%" : cfg.unit)) : note();
        if (!u.isEmpty()) smallText(u, tx, h * 0.86f, Math.max(9, h * 0.11f), maxW, Ui.MUTED, Paint.Align.LEFT);
    }

    // ---- Bloco colorido: o quadrado inteiro fica verde, amarelo ou vermelho; texto escuro por cima
    private void drawTile(Canvas c) {
        float w = getWidth(), h = getHeight();
        float m = Math.max(3, Math.min(w, h) * 0.04f);
        box.set(m, m, w - m, h - m);
        int bg = ok() ? color() : 0xFF263140;
        fill.setColor(bg);
        float rad = Math.min(w, h) * 0.12f;
        c.drawRoundRect(box, rad, rad, fill);
        int ink = ok() ? 0xFF0A0E13 : Ui.MUTED, inkSoft = ok() ? 0xBF0A0E13 : Ui.MUTED;
        String n = note();
        c0 = c;
        small.setTypeface(Typeface.DEFAULT_BOLD);
        smallText(label(), w / 2, h * 0.27f, Math.max(8, h * 0.11f), w * 0.85f, inkSoft, Paint.Align.CENTER);
        String t = text();
        fitBig(t, h * 0.42f, w * 0.84f);
        big.setColor(ink);
        c.drawText(t, w / 2, h * (n.isEmpty() ? 0.74f : 0.68f), big);
        if (!n.isEmpty()) smallText(n, w / 2, h * 0.88f, Math.max(8, h * 0.11f), w * 0.85f, inkSoft, Paint.Align.CENTER);
        small.setTypeface(Typeface.DEFAULT);
    }

    // ---- Grafico: nome, numero na cor da faixa e a linha dos ultimos minutos
    private void drawSpark(Canvas c) {
        float w = getWidth(), h = getHeight();
        float p = w * 0.08f;
        c0 = c;
        smallText(labelWithNote(), p, h * 0.22f, Math.max(9, h * 0.115f), w - 2 * p, Ui.MUTED, Paint.Align.LEFT);
        String t = text();
        big.setTextAlign(Paint.Align.LEFT);
        fitBig(t, h * 0.32f, w - 2 * p);
        big.setColor(valueColor());
        c.drawText(t, p, h * 0.52f, big);
        big.setTextAlign(Paint.Align.CENTER);
        if (histN < 2) return;
        float mn = Float.MAX_VALUE, mx = -Float.MAX_VALUE;
        for (int i = 0; i < histN; i++) { float v = hist[(histPos - histN + i + HIST) % HIST]; mn = Math.min(mn, v); mx = Math.max(mx, v); }
        float span = mx - mn;
        // escala minima para nao transformar ruido em montanha
        float minSpan = (cfg.max - cfg.min) * 0.05f;
        if (span < minSpan) { float mid = (mx + mn) / 2; mn = mid - minSpan / 2; mx = mid + minSpan / 2; span = minSpan; }
        if (span <= 0) span = 1;
        float y0 = h * 0.62f, gh = h * 0.28f, gw = w - 2 * p;
        path.reset();
        float lx = p, ly = y0;
        for (int i = 0; i < histN; i++) {
            float v = hist[(histPos - histN + i + HIST) % HIST];
            lx = p + gw * i / (histN - 1);
            ly = y0 + gh - (v - mn) / span * gh;
            if (i == 0) path.moveTo(lx, ly); else path.lineTo(lx, ly);
        }
        int col = accentColor();
        line.setColor(col);
        line.setStrokeWidth(Math.max(2, h * 0.02f));
        line.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(path, line);
        path.lineTo(p + gw, y0 + gh);
        path.lineTo(p, y0 + gh);
        path.close();
        fill.setShader(new LinearGradient(0, y0, 0, y0 + gh, alpha(col, 0.35f), alpha(col, 0f), Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        fill.setColor(col);
        c.drawCircle(lx, ly, Math.max(2.5f, h * 0.028f), fill);
    }

    // ---- Regua: nome, numero e uma escala reta com marcador triangular
    private void drawRuler(Canvas c) {
        float w = getWidth(), h = getHeight();
        float p = w * 0.08f, gw = w - 2 * p;
        c0 = c;
        smallText(labelWithNote(), w / 2, h * 0.22f, Math.max(9, h * 0.115f), w * 0.92f, Ui.MUTED, Paint.Align.CENTER);
        String t = text();
        fitBig(t, h * 0.30f, w * 0.85f);
        big.setColor(ok() ? Ui.TEXT : Ui.MUTED);
        c.drawText(t, w / 2, h * 0.52f, big);
        float y = h * 0.72f, th = Math.max(3, h * 0.03f);
        int n = 40;
        for (int i = 0; i < n; i++) {
            fill.setColor(alpha(scaleColor((i + 0.5f) / n), 0.55f));
            c.drawRect(p + gw * i / n, y, p + gw * (i + 1) / n + 0.5f, y + th, fill);
        }
        for (int i = 0; i <= 10; i++) {
            boolean major = i % 5 == 0;
            fill.setColor(major ? Ui.TEXT : 0xFF5A6878);
            float x = p + gw * i / 10f, tl = major ? h * 0.12f : h * 0.07f;
            c.drawRect(x - 0.75f, y + th, x + 0.75f, y + th + tl, fill);
        }
        if (ok()) {
            float mx = p + gw * frac(), s = Math.max(5, h * 0.06f);
            path.reset();
            path.moveTo(mx, y + 2);
            path.lineTo(mx - s, y - s * 1.6f);
            path.lineTo(mx + s, y - s * 1.6f);
            path.close();
            fill.setColor(color());
            c.drawPath(path, fill);
        }
    }

    // ---- LCD retro: visor verde-escuro com numeros de 7 segmentos na cor da faixa
    private static final String[] SEG = {"abcdef", "bc", "abged", "abgcd", "fgbc", "afgcd", "afgedc", "abc", "abcdefg", "abcdfg"};

    private void seg7(Canvas c, char ch, float x, float y, float dw, float dh, int on, int off) {
        String lit = ch == '-' ? "g" : (ch >= '0' && ch <= '9') ? SEG[ch - '0'] : "";
        float t = dw * 0.2f, hh = dh / 2;
        float[][] r = {
            {x + t * 0.6f, y, dw - t * 1.2f, t},                 // a
            {x + dw - t, y + t * 0.6f, t, hh - t * 0.9f},        // b
            {x + dw - t, y + hh + t * 0.3f, t, hh - t * 0.9f},   // c
            {x + t * 0.6f, y + dh - t, dw - t * 1.2f, t},        // d
            {x, y + hh + t * 0.3f, t, hh - t * 0.9f},            // e
            {x, y + t * 0.6f, t, hh - t * 0.9f},                 // f
            {x + t * 0.6f, y + hh - t / 2, dw - t * 1.2f, t},    // g
        };
        for (int i = 0; i < 7; i++) {
            fill.setColor(lit.indexOf((char) ('a' + i)) >= 0 ? on : off);
            box.set(r[i][0], r[i][1], r[i][0] + r[i][2], r[i][1] + r[i][3]);
            c.drawRoundRect(box, t / 2, t / 2, fill);
        }
    }

    private void drawLcd(Canvas c) {
        float w = getWidth(), h = getHeight();
        float m = Math.max(3, Math.min(w, h) * 0.05f);
        box.set(m, m, w - m, h - m);
        fill.setColor(0xFF0B1A10);
        float rad = Math.min(w, h) * 0.09f;
        c.drawRoundRect(box, rad, rad, fill);
        line.setColor(0xFF1F3A26);
        line.setStrokeWidth(1.5f);
        c.drawRoundRect(box, rad, rad, line);
        int col = ok() ? (cfg.hasZones() ? color() : Ui.OK) : 0xFF2E4A36;
        int off = 0x1A50785A;
        c0 = c;
        small.setTypeface(Typeface.DEFAULT_BOLD);
        smallText(label().toUpperCase(Locale.ROOT), w / 2, h * 0.24f, Math.max(8, h * 0.095f), w * 0.85f, alpha(col, 0.8f), Paint.Align.CENTER);
        String t = ok() ? text() : "--";
        boolean pct = t.endsWith("%");
        if (pct) t = t.substring(0, t.length() - 1);
        int digits = 0; boolean comma = false;
        for (char ch : t.toCharArray()) { if (ch == ',') comma = true; else digits++; }
        float dh = h * 0.42f, dw = dh * 0.52f, gap = dw * 0.22f;
        float total = digits * dw + Math.max(0, digits - 1) * gap + (comma ? gap : 0);
        float maxW = w * (pct ? 0.64f : 0.8f);
        if (total > maxW) { float k = maxW / total; dw *= k; gap *= k; total = maxW; }
        float x = w / 2 - total / 2 - (pct ? w * 0.07f : 0), y = h * 0.34f;
        for (char ch : t.toCharArray()) {
            if (ch == ',') {
                fill.setColor(col);
                c.drawCircle(x - gap / 2, y + dh - dw * 0.1f, dw * 0.11f, fill);
                x += gap;
                continue;
            }
            seg7(c, ch, x, y, dw, dh, col, off);
            x += dw + gap;
        }
        if (pct) {
            big.setTextAlign(Paint.Align.LEFT);
            big.setTextSize(dh * 0.5f);
            big.setColor(col);
            c.drawText("%", x + 2, y + dh, big);
            big.setTextAlign(Paint.Align.CENTER);
        }
        String n = note();
        if (!n.isEmpty()) smallText(n, w / 2, h * 0.93f, Math.max(8, h * 0.09f), w * 0.85f, alpha(col, 0.8f), Paint.Align.CENTER);
        small.setTypeface(Typeface.DEFAULT);
    }

    // ---- Bloco que enche: fundo pintado ate a porcentagem do valor (35% = 35% pintado), da esquerda ou de baixo
    private void drawTileFill(Canvas c, boolean vertical) {
        float w = getWidth(), h = getHeight();
        float m = Math.max(3, Math.min(w, h) * 0.04f);
        float rad = Math.min(w, h) * 0.12f;
        int col = ok() ? color() : 0xFF5A6878;
        box.set(m, m, w - m, h - m);
        fill.setColor(alpha(col, 0.16f));
        c.drawRoundRect(box, rad, rad, fill);
        if (ok()) {
            float f = frac();
            c.save();
            if (vertical) c.clipRect(m, h - m - (h - 2 * m) * f, w - m, h - m);
            else c.clipRect(m, m, m + (w - 2 * m) * f, h - m);
            fill.setColor(col);
            c.drawRoundRect(box, rad, rad, fill);
            c.restore();
        }
        line.setColor(alpha(col, 0.55f));
        line.setStrokeWidth(Math.max(1.5f, h * 0.012f));
        c.drawRoundRect(box, rad, rad, line);
        String n = note();
        c0 = c;
        small.setTypeface(Typeface.DEFAULT_BOLD);
        small.setShadowLayer(h * 0.03f, 0, 0, 0xCC000000);
        smallText(label(), w / 2, h * 0.27f, Math.max(8, h * 0.11f), w * 0.85f, Ui.TEXT, Paint.Align.CENTER);
        String t = text();
        fitBig(t, h * 0.42f, w * 0.84f);
        big.setColor(ok() ? Ui.TEXT : Ui.MUTED);
        big.setShadowLayer(h * 0.04f, 0, 0, 0xCC000000);
        c.drawText(t, w / 2, h * (n.isEmpty() ? 0.74f : 0.68f), big);
        big.clearShadowLayer();
        if (!n.isEmpty()) smallText(n, w / 2, h * 0.88f, Math.max(8, h * 0.11f), w * 0.85f, Ui.TEXT, Paint.Align.CENTER);
        small.clearShadowLayer();
        small.setTypeface(Typeface.DEFAULT);
    }

    /** Casas decimais so em escalas pequenas (bateria, turbo); velocidade e rpm sem decimais. */
    private static String fmt(float v, float span) {
        boolean dec = span <= 50 && Math.abs(v) < 100;
        String s = String.format(Locale.ROOT, dec ? "%.1f" : "%.0f", v);
        return s.replace('.', ',');
    }
}
