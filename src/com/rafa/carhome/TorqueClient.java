package com.rafa.carhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;

/**
 * Cliente minimo da API de plugins do Torque Pro (org.prowl.torque.remote.ITorqueService).
 * Fala direto com o Binder; codigo de transacao = posicao do metodo na interface AIDL (1, 2, 3...).
 */
final class TorqueClient implements ServiceConnection {
    static final String PKG = "org.prowl.torque";
    private static final String DESCRIPTOR = "org.prowl.torque.remote.ITorqueService";
    private static final int TX_IS_CONNECTED_TO_ECU = 15;
    private static final int TX_LIST_ALL_PIDS = 31;
    private static final int TX_GET_PID_VALUES = 34;
    private static final int TX_GET_PID_INFORMATION = 35;

    private volatile IBinder binder;
    private boolean bound;

    void bind(Context c) {
        if (bound) return;
        Intent i = new Intent();
        i.setClassName(PKG, "org.prowl.torque.remote.TorqueService");
        try { bound = c.bindService(i, this, Context.BIND_AUTO_CREATE); }
        catch (Exception e) { bound = false; }
    }

    void unbind(Context c) {
        if (!bound) return;
        try { c.unbindService(this); } catch (Exception ignored) {}
        bound = false;
        binder = null;
    }

    boolean isBound() { return binder != null; }

    @Override public void onServiceConnected(ComponentName n, IBinder b) { binder = b; }
    @Override public void onServiceDisconnected(ComponentName n) { binder = null; }

    boolean isConnectedToEcu() {
        IBinder b = binder;
        if (b == null) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESCRIPTOR);
            b.transact(TX_IS_CONNECTED_TO_ECU, d, r, 0);
            r.readException();
            return r.readInt() != 0;
        } catch (Exception e) {
            return false;
        } finally { d.recycle(); r.recycle(); }
    }

    /** IDs de todos os PIDs do Torque (o primeiro trecho antes da virgula e o PID em hexadecimal). */
    String[] listAllPids() { return stringsCall(TX_LIST_ALL_PIDS, null); }

    /** Para cada ID: "nomeLongo,nomeCurto,unidade,max,min,escala". */
    String[] pidInformation(String[] ids) { return stringsCall(TX_GET_PID_INFORMATION, ids); }

    float[] values(String[] ids) {
        IBinder b = binder;
        if (b == null || ids.length == 0) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESCRIPTOR);
            d.writeStringArray(ids);
            b.transact(TX_GET_PID_VALUES, d, r, 0);
            r.readException();
            return r.createFloatArray();
        } catch (Exception e) {
            return null;
        } finally { d.recycle(); r.recycle(); }
    }

    private String[] stringsCall(int code, String[] arg) {
        IBinder b = binder;
        if (b == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESCRIPTOR);
            if (arg != null) d.writeStringArray(arg);
            b.transact(code, d, r, 0);
            r.readException();
            return r.createStringArray();
        } catch (Exception e) {
            return null;
        } finally { d.recycle(); r.recycle(); }
    }
}
