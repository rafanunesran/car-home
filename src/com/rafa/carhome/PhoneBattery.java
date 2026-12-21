package com.rafa.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * Bateria do celular conectado no Bluetooth do carro (vem do app Car Home Celular, comando "phone").
 * Fica sempre visivel, em pe, a esquerda do cartao do relogio: mostra o ultimo nivel que chegou
 * (guardado para quando a central reinicia). Raio so quando esta carregando (noticia recente);
 * "!" vermelho abaixo de 10%. Sem nenhuma noticia ainda: bateria vazia com "--".
 */
final class PhoneBattery extends View {
    static final long STALE = 3 * 60000L;
    static final int LOW = 10;

    static volatile int level = -1;
    static volatile boolean charging, connected;
    static volatile long at;
    static volatile Runnable onChange;

    static void update(boolean on, int lvl, boolean chg) {
        connected = on;
        if (lvl >= 0) level = lvl;
        charging = chg;
        at = System.currentTimeMillis();
        Runnable r = onChange;
        if (r != null) r.run();
    }

    /** Noticia recente do celular conectado (o raio so vale assim). */
    static boolean visible() {
        return connected && level >= 0 && System.currentTimeMillis() - at < STALE;
    }

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
        txt = new Paint(Paint.ANTI_ALIAS_FLAG), mark = new Paint(Paint.ANTI_ALIAS_FLAG),
        edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path p = new Path();
    private final float d;
    private int saved = -2;

    PhoneBattery(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.8f * d);
        txt.setTextSize(12 * c.getResources().getDisplayMetrics().scaledDensity);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mark.setStyle(Paint.Style.FILL);
        mark.setTextAlign(Paint.Align.CENTER);
        mark.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeJoin(Paint.Join.ROUND);
        edge.setStrokeWidth(1.6f * d);
        edge.setColor(0xFF0A0E13);
        edge.setTextAlign(Paint.Align.CENTER);
        edge.setTypeface(mark.getTypeface());
        if (level < 0) {
            int v = Prefs.get(c).getInt("phone_batt_lvl", -1);
            if (v >= 0) level = v;
        }
    }

    static int color(int lvl, boolean chg) {
        if (lvl < 0) return Ui.MUTED;
        if (chg) return Ui.OK;
        return lvl < LOW ? Ui.DANGER : lvl <= 30 ? Ui.WARN : Ui.OK;
    }

    private String label() { return level < 0 ? "--" : level + "%"; }

    // corpo em pe 18x30 dp + ponta 3 dp + espaco + porcentagem embaixo
    private float bw() { return 18 * d; }
    private float bh() { return 30 * d; }
    private float capH() { return 3 * d; }

    @Override protected void onMeasure(int w, int h) {
        float tw = Math.max(txt.measureText("100%"), bw() + 2 * d);
        int width = (int) Math.ceil(tw);
        int height = (int) Math.ceil(capH() + bh() + 3 * d + txt.getFontSpacing());
        setMeasuredDimension(resolveSize(width, w), resolveSize(height, h));
    }

    @Override protected void onDraw(Canvas cv) {
        boolean chg = charging && visible();
        int col = color(level, chg);
        float cx = getWidth() / 2f, bw = bw(), bh = bh(), cap = capH();
        float total = cap + bh + 3 * d + txt.getFontSpacing();
        float top = (getHeight() - total) / 2f + stroke.getStrokeWidth() / 2;
        // ponta (em cima)
        fill.setColor(0xCCF2F5F8);
        r.set(cx - 4 * d, top, cx + 4 * d, top + cap + 1 * d);
        cv.drawRoundRect(r, 1 * d, 1 * d, fill);
        // corpo
        float bt = top + cap, bb = bt + bh;
        r.set(cx - bw / 2, bt, cx + bw / 2, bb);
        stroke.setColor(0xCCF2F5F8);
        cv.drawRoundRect(r, 3 * d, 3 * d, stroke);
        // nivel (enche de baixo para cima)
        if (level >= 0) {
            float in = 2.6f * d, lv = Math.max(0.06f, Math.min(100, level) / 100f);
            float ih = bh - 2 * in;
            fill.setColor(col);
            r.set(cx - bw / 2 + in, bb - in - ih * lv, cx + bw / 2 - in, bb - in);
            cv.drawRoundRect(r, 1.4f * d, 1.4f * d, fill);
        }
        float my = bt + bh / 2;
        if (chg) {
            // raio no meio da bateria
            float h = 18 * d, w = 12 * d, x = cx - w / 2, y = my - h / 2;
            p.reset();
            p.moveTo(x + w * 0.62f, y);
            p.lineTo(x + w * 0.08f, y + h * 0.58f);
            p.lineTo(x + w * 0.46f, y + h * 0.58f);
            p.lineTo(x + w * 0.34f, y + h);
            p.lineTo(x + w * 0.94f, y + h * 0.38f);
            p.lineTo(x + w * 0.54f, y + h * 0.38f);
            p.close();
            cv.drawPath(p, edge);
            mark.setColor(0xFFFFD23F);
            cv.drawPath(p, mark);
        } else if (level >= 0 && level < LOW) {
            // ! vermelho no meio da bateria
            mark.setTextSize(20 * d);
            edge.setTextSize(20 * d);
            float ty = my - (mark.descent() + mark.ascent()) / 2;
            edge.setStyle(Paint.Style.STROKE);
            cv.drawText("!", cx, ty, edge);
            mark.setColor(Ui.DANGER);
            cv.drawText("!", cx, ty, mark);
        }
        // porcentagem embaixo
        txt.setColor(level >= 0 && level < LOW && !chg ? Ui.DANGER : level < 0 ? Ui.MUTED : Ui.TEXT);
        cv.drawText(label(), cx, bb + 3 * d - txt.ascent(), txt);
    }

    /** Atualiza a partir do estado atual (sempre visivel; guarda o ultimo nivel). */
    void refresh() {
        int v = level;
        if (v >= 0 && v != saved) {
            saved = v;
            Prefs.get(getContext()).edit().putInt("phone_batt_lvl", v).apply();
        }
        // 9.8: o tamanho nao muda; so redesenha (antes refazia o layout da faixa de baixo a cada 20 s)
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        invalidate();
    }
}
