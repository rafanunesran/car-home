package com.rafa.carhome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Depois que o app se atualiza, volta para a tela inicial. */
public class UpdatedReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        A11yKeeper.ensure(c, "depois de atualizar");
        GuardService.sync(c);
        Intent h = new Intent(c, HomeActivity.class);
        h.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(h); } catch (Exception ignored) {}
        Updater.toast(c, "Car Home atualizado para " + Updater.currentName(c));
    }
}
