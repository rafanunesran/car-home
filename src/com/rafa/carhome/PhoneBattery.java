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
 * Aparece no cartao do relogio enquanto chegam noticias; some se o celular desconectar ou ficar
 * 3 minutos sem mandar nada (o app manda a cada 1 minuto).
 */
final class PhoneBattery extends View {
    static final long STALE = 3 * 60000L;

    static volatile int level = -1;
    static volatile boolean charging, connected;
    static volatile long at;
    static volatile Runnable onChange;

    static void update(boolean on, int lvl, boolean chg) {
        connected = on;
        level = lvl;
        charging = chg;
        at = System.currentTimeMillis();
        Runnable r = onChange;
        if (r != null) r.run();
    }

    static boolean visible() {
        return connected && level >= 0 && System.currentTimeMillis() - at < STALE;
    }

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
        txt = new Paint(Paint.ANTI_ALIAS_FLAG), bolt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path p = new Path();
    private final float d;

    PhoneBattery(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.6f * d);
        stroke.setColor(Ui.TEXT);
        txt.setTextSize(13 * c.getResources().getDisplayMetrics().scaledDensity);
        txt.setColor(Ui.TEXT);
        txt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        bolt.setColor(0xFFFFD23F);
        bolt.setStyle(Paint.Style.FILL);
    }

    static int color(int lvl, boolean chg) {
        if (chg) return Ui.OK;
        return lvl <= 15 ? Ui.DANGER : lvl <= 30 ? Ui.WARN : Ui.OK;
    }

    private String label() { return level + "%"; }

    // icone 22x12 dp + espaco + texto (+ raio se carregando)
    private float iconW() { return 22 * d; }
    private float boltW() { return charging ? 10 * d : 0; }

    @Override protected void onMeasure(int w, int h) {
        float tw = txt.measureText(label());
        int width = (int) Math.ceil(iconW() + 4 * d + tw + (charging ? 3 * d + boltW() : 0));
        int height = (int) Math.ceil(Math.max(14 * d, txt.getFontSpacing()));
        setMeasuredDimension(resolveSize(width, w), resolveSize(height, h));
    }

    @Override protected void onDraw(Canvas cv) {
        float cy = getHeight() / 2f, bh = 12 * d, bw = 19 * d, x0 = stroke.getStrokeWidth() / 2;
        int col = color(level, charging);
        // corpo
        r.set(x0, cy - bh / 2, x0 + bw, cy + bh / 2);
        stroke.setColor(0xCCF2F5F8);
        cv.drawRoundRect(r, 2.5f * d, 2.5f * d, stroke);
        // ponta
        fill.setColor(0xCCF2F5F8);
        r.set(x0 + bw + 1 * d, cy - 3 * d, x0 + bw + 3 * d, cy + 3 * d);
        cv.drawRoundRect(r, 1 * d, 1 * d, fill);
        // nivel
        float in = 2.4f * d, lv = Math.max(0, Math.min(100, level)) / 100f;
        fill.setColor(col);
        r.set(x0 + in, cy - bh / 2 + in, x0 + in + (bw - 2 * in) * Math.max(lv, 0.06f), cy + bh / 2 - in);
        cv.drawRoundRect(r, 1.2f * d, 1.2f * d, fill);
        // porcentagem
        float tx = iconW() + 4 * d;
        float ty = cy - (txt.descent() + txt.ascent()) / 2;
        txt.setColor(charging ? Ui.TEXT : (level <= 15 ? Ui.DANGER : Ui.TEXT));
        cv.drawText(label(), tx, ty, txt);
        // raio
        if (charging) {
            float bx = tx + txt.measureText(label()) + 3 * d, h = 13 * d, w = boltW(), top = cy - h / 2;
            p.reset();
            p.moveTo(bx + w * 0.62f, top);
            p.lineTo(bx + w * 0.08f, top + h * 0.58f);
            p.lineTo(bx + w * 0.46f, top + h * 0.58f);
            p.lineTo(bx + w * 0.34f, top + h);
            p.lineTo(bx + w * 0.94f, top + h * 0.38f);
            p.lineTo(bx + w * 0.54f, top + h * 0.38f);
            p.close();
            cv.drawPath(p, bolt);
        }
    }

    /** Atualiza a partir do estado atual (some quando o celular nao esta conectado). */
    void refresh() {
        setVisibility(visible() ? VISIBLE : GONE);
        requestLayout();
        invalidate();
    }
}
