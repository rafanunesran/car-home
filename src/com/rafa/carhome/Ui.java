package com.rafa.carhome;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.TextView;

/** Pequenos utilitarios de interface (cores, cartoes, textos). */
final class Ui {
    static final int BG = 0xFF0A0E13;
    static final int CARD = 0xFF141B24;
    static final int CARD_2 = 0xFF1B2430;
    static final int TEXT = 0xFFF2F5F8;
    static final int MUTED = 0xFF8A96A6;
    static final int ACCENT = 0xFF3DA5FF;
    static final int WAZE = 0xFF33CCFF;
    static final int SPOTIFY = 0xFF1ED760;
    static final int OK = 0xFF2BD47D;
    static final int WARN = 0xFFFFB020;
    static final int DANGER = 0xFFFF4D4F;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static Drawable card(Context c, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, 20));
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, g);
    }

    static Drawable pill(Context c, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, 999));
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, g);
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    static TextView button(Context c, String s, int bg, int fg) {
        TextView t = text(c, s, 20, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(pill(c, bg));
        int p = dp(c, 14);
        t.setPadding(p, p, p, p);
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }
}
