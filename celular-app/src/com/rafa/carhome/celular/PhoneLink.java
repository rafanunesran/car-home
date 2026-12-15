package com.rafa.carhome.celular;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Scanner;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bateria do celular na central: com o celular conectado no Bluetooth do carro, manda o nivel da
 * bateria (e se esta carregando) para a central pelo mesmo caminho dos comandos do site
 * (cars/{car}/cmd, comando "phone"). O site passa a sessao da conta (setPhoneLink) ao abrir o carro.
 */
final class PhoneLink {
    static final String PERM = "android.permission.BLUETOOTH_CONNECT";

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("phonelink", Context.MODE_PRIVATE); }

    static boolean on(Context c) { return sp(c).getBoolean("on", true); }
    static boolean linked(Context c) { return !sp(c).getString("rt", "").isEmpty() && !sp(c).getString("car", "").isEmpty(); }

    static boolean hasPerm(Context c) {
        return Build.VERSION.SDK_INT < 31 || c.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED;
    }

    /** Sessao vinda do site: {rt, uid, car, api, db}. */
    static void setSession(Context c, String json) {
        try {
            JSONObject o = new JSONObject(json);
            String rt = o.optString("rt", ""), car = o.optString("car", "");
            if (rt.isEmpty() || car.isEmpty()) return;
            SharedPreferences.Editor e = sp(c).edit().putString("rt", rt).putString("uid", o.optString("uid", ""))
                .putString("car", car).putString("api", o.optString("api", "")).putString("db", o.optString("db", ""));
            if (!rt.equals(sp(c).getString("rt", ""))) e.remove("tok");
            e.apply();
        } catch (Exception ignored) {}
    }

    static void clear(Context c) {
        sp(c).edit().remove("rt").remove("uid").remove("car").remove("tok").apply();
        BatteryService.stop(c);
    }

    // ------------------------------------------------------------------ qual Bluetooth e o carro

    /** Aparelho escolhido no app; sem escolha, vale som de carro/viva-voz (e fica lembrado). */
    static boolean isCar(Context c, BluetoothDevice d) {
        if (d == null) return false;
        String chosen = sp(c).getString("dev", "");
        if (!chosen.isEmpty()) return chosen.equalsIgnoreCase(d.getAddress());
        if (!looksLikeCar(d)) return false;
        sp(c).edit().putString("dev", d.getAddress()).apply();
        return true;
    }

    static boolean looksLikeCar(BluetoothDevice d) {
        try {
            BluetoothClass k = d.getBluetoothClass();
            if (k == null) return false;
            int dc = k.getDeviceClass();
            return dc == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || dc == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE;
        } catch (Exception e) { return false; }
    }

    /** Estado para a tela do site: ligado, permissao, aparelhos pareados e qual e o carro. */
    static String info(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("on", on(c)).put("perm", hasPerm(c)).put("linked", linked(c)).put("dev", sp(c).getString("dev", ""))
                .put("sending", BatteryService.running).put("last", sp(c).getLong("sent_at", 0));
            JSONArray list = new JSONArray();
            if (hasPerm(c)) {
                BluetoothAdapter a = adapter(c);
                if (a != null) for (BluetoothDevice d : a.getBondedDevices()) {
                    list.put(new JSONObject().put("name", String.valueOf(d.getName())).put("addr", d.getAddress()).put("car", looksLikeCar(d)));
                }
            }
            o.put("devices", list);
        } catch (Exception ignored) {}
        return o.toString();
    }

    static BluetoothAdapter adapter(Context c) {
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    /** Ao abrir o app: se o carro ja esta conectado (viva-voz ou musica), comeca a mandar. */
    static void checkConnected(final Context c) {
        if (!on(c) || !linked(c) || !hasPerm(c)) return;
        final BluetoothAdapter a = adapter(c);
        if (a == null || !a.isEnabled()) return;
        for (final int profile : new int[] {BluetoothProfile.HEADSET, BluetoothProfile.A2DP}) {
            try {
                a.getProfileProxy(c, new BluetoothProfile.ServiceListener() {
                    @Override public void onServiceConnected(int p, BluetoothProfile proxy) {
                        try {
                            for (BluetoothDevice d : proxy.getConnectedDevices())
                                if (isCar(c, d)) { BatteryService.start(c); break; }
                        } catch (Exception ignored) {}
                        try { a.closeProfileProxy(p, proxy); } catch (Exception ignored) {}
                    }
                    @Override public void onServiceDisconnected(int p) {}
                }, profile);
            } catch (Exception ignored) {}
        }
    }

    // ------------------------------------------------------------------ envio

    /** Nivel (0-100) e se esta carregando, lidos do ultimo aviso de bateria do sistema. */
    static int[] battery(Context c) {
        Intent b = c.registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) return new int[] {-1, 0};
        int lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean chg = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            || b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        return new int[] {scale > 0 && lvl >= 0 ? Math.round(lvl * 100f / scale) : -1, chg ? 1 : 0};
    }

    /** Manda {t:"phone", on, lvl, chg} para a central. Roda fora da thread da tela. */
    static void send(Context c, boolean connected) throws Exception {
        if (!linked(c)) return;
        int[] b = battery(c);
        JSONObject cmd = new JSONObject().put("t", "phone").put("on", connected).put("lvl", b[0]).put("chg", b[1] == 1)
            .put("name", Build.MODEL).put("at", new JSONObject().put(".sv", "timestamp"));
        String db = sp(c).getString("db", "");
        if (db.endsWith("/")) db = db.substring(0, db.length() - 1);
        String url = db + "/cars/" + sp(c).getString("car", "") + "/cmd.json?auth=" + URLEncoder.encode(token(c), "UTF-8");
        http("POST", url, cmd.toString(), "application/json");
        sp(c).edit().putLong("sent_at", System.currentTimeMillis()).apply();
    }

    private static synchronized String token(Context c) throws Exception {
        SharedPreferences s = sp(c);
        String tok = s.getString("tok", "");
        if (!tok.isEmpty() && System.currentTimeMillis() - s.getLong("tok_at", 0) < 50 * 60000L) return tok;
        JSONObject r = new JSONObject(http("POST", "https://securetoken.googleapis.com/v1/token?key=" + s.getString("api", ""),
            "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(s.getString("rt", ""), "UTF-8"),
            "application/x-www-form-urlencoded"));
        tok = r.getString("id_token");
        s.edit().putString("tok", tok).putLong("tok_at", System.currentTimeMillis()).putString("rt", r.getString("refresh_token")).apply();
        return tok;
    }

    static String http(String method, String url, String body, String type) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(15000);
        h.setRequestMethod(method);
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", type);
            OutputStream o = h.getOutputStream();
            o.write(body.getBytes("UTF-8"));
            o.close();
        }
        int code = h.getResponseCode();
        InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
        String out = "";
        if (in != null) { Scanner sc = new Scanner(in, "UTF-8").useDelimiter("\\A"); out = sc.hasNext() ? sc.next() : ""; in.close(); }
        h.disconnect();
        if (code >= 400) throw new Exception("HTTP " + code);
        return out;
    }
}
