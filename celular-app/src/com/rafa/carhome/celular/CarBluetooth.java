package com.rafa.carhome.celular;

import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Celular conectou/desconectou do Bluetooth do carro: liga/desliga o envio da bateria. */
public class CarBluetooth extends BroadcastReceiver {
    @Override public void onReceive(final Context c, Intent i) {
        if (!PhoneLink.on(c) || !PhoneLink.linked(c)) return;
        BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        final boolean conn = BluetoothDevice.ACTION_ACL_CONNECTED.equals(i.getAction());
        if (!conn && !BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(i.getAction())) return;
        try { if (!PhoneLink.isCar(c, d)) return; } catch (Exception e) { return; }
        if (conn) {
            try { BatteryService.start(c); return; } catch (Exception ignored) {}
            // o sistema nao deixou abrir o servico: manda ao menos uma vez agora
        } else if (BatteryService.running) { BatteryService.stop(c); return; }
        final PendingResult pr = goAsync();
        new Thread(new Runnable() { @Override public void run() {
            try { PhoneLink.send(c, conn); } catch (Exception ignored) {}
            pr.finish();
        } }).start();
    }
}
