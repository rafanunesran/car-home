package com.rafa.carhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.view.View;

/**
 * Dialogo do Car Home que o "Waze sempre aberto" respeita: enquanto houver um aberto, o Waze nao e reaberto,
 * e se o Waze acabou de abrir por cima, o Car Home volta para a frente para o dialogo ficar visivel.
 */
class Dlg extends AlertDialog.Builder {
    static int open;
    private final Context ctx;

    Dlg(Context c) { super(c); ctx = c; }

    @Override public AlertDialog show() {
        final AlertDialog d = super.show();
        open++;
        View decor = d.getWindow() != null ? d.getWindow().getDecorView() : null;
        if (decor != null) decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { if (open > 0) open--; }
        });
        if (ctx instanceof Activity && decor != null) {
            final Activity a = (Activity) ctx;
            Runnable front = new Runnable() { @Override public void run() {
                if (!d.isShowing() || a.isFinishing() || d.getWindow().getDecorView().hasWindowFocus()) return;
                try { ((ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE)).moveTaskToFront(a.getTaskId(), 0); }
                catch (Exception ignored) {}
            } };
            decor.postDelayed(front, 700);
            decor.postDelayed(front, 1800);
        }
        return d;
    }
}
