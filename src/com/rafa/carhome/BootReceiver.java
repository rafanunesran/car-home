package com.rafa.carhome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Abre o Car Home quando a central termina de ligar. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent in) {
        TachoService.sync(c); // 10.0: tacografo grava desde que a central liga
        if (!Prefs.get(c).getBoolean("home_guard", true)) return;
        A11yKeeper.ensure(c, "central ligou");
        GuardService.sync(c);
        try {
            c.startActivity(new Intent(c, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {}
    }
}
