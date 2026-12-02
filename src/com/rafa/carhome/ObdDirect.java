package com.rafa.carhome;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Conexao direta com adaptador OBD2 ELM327 por Bluetooth (SPP), sem o Torque Pro.
 * Le os PIDs padrao do modo 01 (SAE J1979) e a tensao da bateria pelo proprio adaptador (ATRV).
 * Uma unica conexao para o app todo: tela inicial e barras flutuantes compartilham os valores.
 */
final class ObdDirect implements Runnable {

    static final int OFF = 0, CONNECTING = 1, ADAPTER_OK = 2, ECU_OK = 3;
    static final String VOLT_ID = "RV";
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final String[] NAME_HINTS = {"OBD", "ELM", "V-LINK", "VLINK", "VGATE", "KONNWEI", "SCAN", "CAR"};

    // ---------------------------------------------------------------- tabela de PIDs (modo 01)

    static final class Pid {
        final String id, name, shortName, unit;
        final float min, max;
        Pid(String id, String name, String shortName, String unit, float min, float max) {
            this.id = id; this.name = name; this.shortName = shortName; this.unit = unit; this.min = min; this.max = max;
        }
    }

    static final Map<String, Pid> PIDS = new LinkedHashMap<>();
    private static void p(String id, String name, String sh, String unit, float min, float max) {
        PIDS.put(id, new Pid(id, name, sh, unit, min, max));
    }
    static {
        p("0D", "Velocidade", "Veloc.", "km/h", 0, 200);
        p("0C", "Rotação do motor", "RPM", "", 0, 7000);
        p("05", "Temperatura do motor (água)", "Motor", "°C", 40, 130);
        p(VOLT_ID, "Tensão da bateria (adaptador)", "Bateria", "V", 10, 16);
        p("42", "Tensão do módulo (ECU)", "Módulo", "V", 10, 16);
        p("04", "Carga do motor", "Carga", "%", 0, 100);
        p("11", "Posição da borboleta", "Borbol.", "%", 0, 100);
        p("45", "Borboleta relativa", "Borb.rel", "%", 0, 100);
        p("49", "Pedal do acelerador (D)", "Pedal", "%", 0, 100);
        p("4A", "Pedal do acelerador (E)", "Pedal E", "%", 0, 100);
        p("0F", "Temperatura do ar de admissão", "Ar adm.", "°C", -10, 80);
        p("46", "Temperatura ambiente", "Ambiente", "°C", -10, 50);
        p("0B", "Pressão do coletor (MAP)", "MAP", "kPa", 0, 110);
        p("33", "Pressão atmosférica", "Barom.", "kPa", 70, 110);
        p("10", "Fluxo de ar (MAF)", "MAF", "g/s", 0, 100);
        p("0E", "Avanço de ignição", "Avanço", "°", -10, 50);
        p("06", "Correção curta de combustível B1", "STFT", "%", -25, 25);
        p("07", "Correção longa de combustível B1", "LTFT", "%", -25, 25);
        p("14", "Sonda lambda B1S1 (tensão)", "Sonda 1", "V", 0, 1.1f);
        p("15", "Sonda lambda B1S2 (tensão)", "Sonda 2", "V", 0, 1.1f);
        p("44", "Razão lambda comandada", "Lambda", "", 0.7f, 1.3f);
        p("2F", "Nível de combustível", "Tanque", "%", 0, 100);
        p("43", "Carga absoluta", "Carga abs", "%", 0, 150);
        p("1F", "Tempo desde a partida", "Ligado", "min", 0, 120);
        p("5C", "Temperatura do óleo", "Óleo", "°C", 40, 150);
        p("5E", "Consumo instantâneo", "Consumo", "L/h", 0, 20);
        p("21", "Distância com luz de injeção acesa", "Dist MIL", "km", 0, 1000);
        p("31", "Distância desde que apagou os códigos", "Dist DTC", "km", 0, 5000);
    }

    static float decode(String id, int[] b) {
        if (b.length == 0) return Float.NaN;
        int A = b[0], B = b.length > 1 ? b[1] : 0;
        switch (id) {
            case "04": case "11": case "45": case "49": case "4A": case "2F": return A * 100f / 255f;
            case "05": case "0F": case "46": case "5C": return A - 40;
            case "06": case "07": return (A - 128) * 100f / 128f;
            case "0B": case "33": case "0D": return A;
            case "0C": return (A * 256 + B) / 4f;
            case "0E": return A / 2f - 64;
            case "10": return (A * 256 + B) / 100f;
            case "14": case "15": return A / 200f;
            case "1F": return (A * 256 + B) / 60f;
            case "21": case "31": return A * 256 + B;
            case "42": return (A * 256 + B) / 1000f;
            case "43": return (A * 256 + B) * 100f / 255f;
            case "44": return (A * 256 + B) * 2f / 65536f;
            case "5E": return (A * 256 + B) / 20f;
            default: return A;
        }
    }

    // ---------------------------------------------------------------- singleton

    private static ObdDirect instance;
    static synchronized ObdDirect get(Context c) {
        if (instance == null) instance = new ObdDirect(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private int refs;
    private Thread thread;
    private volatile boolean running;
    private volatile int gen;
    private BluetoothSocket socket;
    private InputStream in;
    private OutputStream out;

    volatile int state = OFF;
    volatile String status = "Desligado";
    volatile String deviceName = "";
    private final boolean[] supported = new boolean[256];
    private volatile boolean supportedKnown;
    private final Map<String, Float> values = new ConcurrentHashMap<>();

    private ObdDirect(Context c) { ctx = c; }

    synchronized void acquire() {
        refs++;
        if (thread == null) acquireThread();
    }

    synchronized void release() {
        refs = Math.max(0, refs - 1);
        if (refs == 0) stopNow();
    }

    /** Reconecta (ex.: trocou o adaptador escolhido). */
    synchronized void restart() {
        if (thread == null) return;
        stopNow();
        if (refs > 0) acquireThread();
    }

    private void acquireThread() {
        gen++;
        running = true;
        thread = new Thread(this, "obd-direct");
        thread.start();
    }

    private void stopNow() {
        running = false;
        gen++;
        closeQuietly();
        if (thread != null) thread.interrupt();
        thread = null;
        state = OFF;
        status = "Desligado";
        values.clear();
    }

    float value(String id) {
        Float f = values.get(id);
        return f == null ? Float.NaN : f;
    }

    /** PIDs que a ECU disse suportar (mais a tensao do adaptador). Vazio se ainda nao conectou. */
    List<Pid> supportedPids() {
        List<Pid> l = new ArrayList<>();
        for (Pid p : PIDS.values()) {
            if (p.id.equals(VOLT_ID)) { l.add(p); continue; }
            if (!supportedKnown) continue;
            int n = Integer.parseInt(p.id, 16);
            if (supported[n]) l.add(p);
        }
        return l;
    }

    boolean isSupportedKnown() { return supportedKnown; }

    // ---------------------------------------------------------------- laco principal

    private boolean alive(int my) { return running && my == gen; }

    @Override public void run() {
        final int my = gen;
        while (alive(my)) {
            try {
                connect();
                initAdapter();
                state = ADAPTER_OK;
                status = "Adaptador conectado";
                detectProtocolAndPids();
                while (alive(my)) {
                    List<Prefs.Gauge> gs = Prefs.gauges(ctx);
                    boolean anyEcu = false;
                    for (Prefs.Gauge g : gs) {
                        if (!alive(my)) break;
                        float v = read(g.id);
                        if (!g.id.equals(VOLT_ID) && !Float.isNaN(v)) anyEcu = true;
                        if (Float.isNaN(v)) values.remove(g.id); else values.put(g.id, v);
                    }
                    if (anyEcu) { state = ECU_OK; status = "Conectado ao carro"; }
                    else if (state == ECU_OK) { state = ADAPTER_OK; status = "Sem resposta da ECU (ignição ligada?)"; }
                    if (!supportedKnown && state == ADAPTER_OK) detectProtocolAndPids();
                    sleep(150);
                }
            } catch (Exception e) {
                if (!alive(my)) return; // outra conexao assumiu; nao mexe no socket dela
                {
                    state = OFF;
                    if (e.getMessage() != null && !e.getMessage().isEmpty()) status = e.getMessage();
                    else status = "Falha na conexão";
                }
                closeQuietly();
                values.clear();
                sleep(5000);
            }
        }
    }

    private void connect() throws IOException {
        state = CONNECTING;
        status = "Conectando ao adaptador...";
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) throw new IOException("Esta central não tem Bluetooth");
        if (!a.isEnabled()) throw new IOException("Bluetooth desligado");
        BluetoothDevice dev = pickDevice(a);
        if (dev == null) throw new IOException("Adaptador OBD2 não pareado (escolha nas configurações)");
        deviceName = dev.getName() == null ? dev.getAddress() : dev.getName();
        try { a.cancelDiscovery(); } catch (Exception ignored) {}
        BluetoothSocket s;
        try {
            s = dev.createRfcommSocketToServiceRecord(SPP);
            s.connect();
        } catch (Exception first) {
            try { // alternativa usada por muitos adaptadores baratos
                Method m = dev.getClass().getMethod("createRfcommSocket", int.class);
                s = (BluetoothSocket) m.invoke(dev, 1);
                s.connect();
            } catch (Exception second) {
                throw new IOException("Não conectou em " + deviceName);
            }
        }
        socket = s;
        in = s.getInputStream();
        out = s.getOutputStream();
    }

    static List<BluetoothDevice> pairedDevices() {
        List<BluetoothDevice> l = new ArrayList<>();
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a != null && a.getBondedDevices() != null) l.addAll(a.getBondedDevices());
        } catch (SecurityException ignored) {}
        return l;
    }

    private BluetoothDevice pickDevice(BluetoothAdapter a) {
        String addr = Prefs.get(ctx).getString("obd_addr", "");
        List<BluetoothDevice> paired = pairedDevices();
        for (BluetoothDevice d : paired) if (d.getAddress().equalsIgnoreCase(addr)) return d;
        for (BluetoothDevice d : paired) {
            String n = d.getName() == null ? "" : d.getName().toUpperCase(Locale.ROOT);
            for (String h : NAME_HINTS) if (n.contains(h)) return d;
        }
        return null;
    }

    private void initAdapter() throws IOException {
        cmd("ATZ", 3000);
        sleep(500);
        cmd("ATE0", 1500);   // sem eco
        cmd("ATL0", 1500);   // sem quebra de linha extra
        cmd("ATS0", 1500);   // sem espacos
        cmd("ATH0", 1500);   // sem cabecalhos
        cmd("ATAT1", 1500);  // tempo de resposta adaptativo
        cmd("ATSP0", 1500);  // protocolo automatico (o Tiida 2012 costuma usar CAN 11 bits 500k)
    }

    private void detectProtocolAndPids() throws IOException {
        status = "Procurando o protocolo do carro...";
        for (int base = 0; base <= 0x80; base += 0x20) {
            String pid = String.format(Locale.ROOT, "%02X", base);
            int[] b = mode01(pid, base == 0 ? 8000 : 2000);
            if (b == null || b.length < 4) {
                if (base == 0) { status = "Adaptador ok, carro não respondeu (ligue a ignição)"; return; }
                break;
            }
            long mask = ((long) b[0] << 24) | (b[1] << 16) | (b[2] << 8) | b[3];
            for (int i = 0; i < 32; i++) supported[base + i + 1] = (mask & (1L << (31 - i))) != 0;
            if (!supported[base + 0x20]) break;
        }
        supportedKnown = true;
        state = ECU_OK;
        status = "Conectado ao carro";
    }

    private float read(String id) throws IOException {
        if (VOLT_ID.equals(id)) {
            String r = cmd("ATRV", 1500).replace("V", "").replace(",", ".");
            try { return Float.parseFloat(r.trim()); } catch (NumberFormatException e) { return Float.NaN; }
        }
        if (!PIDS.containsKey(id)) return Float.NaN;
        if (supportedKnown && !supported[Integer.parseInt(id, 16)]) return Float.NaN;
        int[] b = mode01(id, 1500);
        return b == null ? Float.NaN : decode(id, b);
    }

    /** Envia "01XX" e devolve os bytes de dados da primeira ECU que respondeu. */
    private int[] mode01(String pid, int timeout) throws IOException {
        String r = cmd("01" + pid, timeout);
        String want = "41" + pid.toUpperCase(Locale.ROOT);
        for (String line : r.split("[\\r\\n]+")) {
            String l = line.replace(" ", "").trim().toUpperCase(Locale.ROOT);
            int i = l.indexOf(want);
            if (i < 0) continue;
            String hex = l.substring(i + want.length());
            int n = hex.length() / 2;
            int[] out = new int[n];
            try {
                for (int k = 0; k < n; k++) out[k] = Integer.parseInt(hex.substring(k * 2, k * 2 + 2), 16);
            } catch (NumberFormatException e) { return null; }
            return out;
        }
        return null;
    }

    private String cmd(String c, int timeoutMs) throws IOException {
        if (out == null) throw new IOException("Desconectado");
        while (in.available() > 0) in.read();
        out.write((c + "\r").getBytes("US-ASCII"));
        out.flush();
        StringBuilder sb = new StringBuilder();
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (in.available() > 0) {
                int ch = in.read();
                if (ch < 0) throw new IOException("Adaptador desconectou");
                if (ch == '>') break;
                sb.append((char) ch);
            } else {
                sleep(8);
            }
        }
        return sb.toString().replace("SEARCHING...", "").trim();
    }

    private void closeQuietly() {
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        socket = null;
        in = null;
        out = null;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
