package com.rafa.carhome;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.Intent;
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
        // principais primeiro (aparecem no topo das listas)
        p("0D", "Velocidade", "Velocidade", "km/h", 0, 200);
        p("0C", "Rota\u00e7\u00e3o do motor", "RPM", "", 0, 7000);
        p("05", "Temperatura do motor (\u00e1gua)", "Motor", "\u00b0C", 40, 130);
        p(VOLT_ID, "Tens\u00e3o da bateria (adaptador)", "Bateria", "V", 10, 16);
        p("42", "Tens\u00e3o do m\u00f3dulo (ECU)", "M\u00f3dulo", "V", 10, 16);
        p("04", "Carga calculada do motor", "Carga", "%", 0, 100);
        p("43", "Carga absoluta", "Carga abs.", "%", 0, 150);
        p("11", "Posi\u00e7\u00e3o da borboleta", "Borboleta", "%", 0, 100);
        p("45", "Posi\u00e7\u00e3o relativa da borboleta", "Borboleta rel.", "%", 0, 100);
        p("47", "Posi\u00e7\u00e3o absoluta da borboleta B", "Borboleta B", "%", 0, 100);
        p("48", "Posi\u00e7\u00e3o absoluta da borboleta C", "Borboleta C", "%", 0, 100);
        p("4C", "Borboleta comandada", "Borb. comandada", "%", 0, 100);
        p("49", "Posi\u00e7\u00e3o do acelerador D", "Acelerador", "%", 0, 100);
        p("4A", "Posi\u00e7\u00e3o do acelerador E", "Acelerador E", "%", 0, 100);
        p("4B", "Posi\u00e7\u00e3o do acelerador F", "Acelerador F", "%", 0, 100);
        p("5A", "Posi\u00e7\u00e3o relativa do acelerador", "Acelerador rel.", "%", 0, 100);
        p("0F", "Temperatura do ar de admiss\u00e3o", "Ar admiss\u00e3o", "\u00b0C", -10, 80);
        p("46", "Temperatura ambiente", "Ambiente", "\u00b0C", -10, 50);
        p("5C", "Temperatura do \u00f3leo", "\u00d3leo", "\u00b0C", 40, 150);
        p("0B", "Press\u00e3o do coletor de admiss\u00e3o (MAP)", "Coletor", "kPa", 0, 110);
        p("33", "Press\u00e3o atmosf\u00e9rica", "Press\u00e3o atm.", "kPa", 70, 110);
        p("10", "Fluxo de ar do motor (MAF)", "Fluxo de ar", "g/s", 0, 100);
        p("0E", "Avan\u00e7o de igni\u00e7\u00e3o", "Avan\u00e7o", "\u00b0", -10, 50);
        p("5D", "Avan\u00e7o da inje\u00e7\u00e3o", "Avan\u00e7o inj.", "\u00b0", -20, 50);
        p("5E", "Consumo instant\u00e2neo", "Consumo", "L/h", 0, 20);
        p("2F", "N\u00edvel de combust\u00edvel", "Tanque", "%", 0, 100);
        p("52", "Percentual de etanol", "Etanol", "%", 0, 100);
        p("0A", "Press\u00e3o de combust\u00edvel", "Press\u00e3o comb.", "kPa", 0, 765);
        p("22", "Press\u00e3o do tubo de combust\u00edvel (rel.)", "Press\u00e3o tubo", "kPa", 0, 5000);
        p("23", "Press\u00e3o do tubo de combust\u00edvel", "Press\u00e3o tubo", "kPa", 0, 30000);
        p("59", "Press\u00e3o absoluta do tubo de combust\u00edvel", "Press\u00e3o tubo", "kPa", 0, 30000);
        p("06", "Corre\u00e7\u00e3o curta de combust\u00edvel (banco 1)", "Corre\u00e7\u00e3o curta", "%", -25, 25);
        p("07", "Corre\u00e7\u00e3o longa de combust\u00edvel (banco 1)", "Corre\u00e7\u00e3o longa", "%", -25, 25);
        p("08", "Corre\u00e7\u00e3o curta de combust\u00edvel (banco 2)", "Corre\u00e7\u00e3o curta 2", "%", -25, 25);
        p("09", "Corre\u00e7\u00e3o longa de combust\u00edvel (banco 2)", "Corre\u00e7\u00e3o longa 2", "%", -25, 25);
        p("44", "Lambda comandado", "Lambda", "", 0.7f, 1.3f);
        for (int i = 0; i < 8; i++) {
            String id = String.format(Locale.ROOT, "%02X", 0x14 + i);
            p(id, "Sonda lambda " + o2long(i) + " (tens\u00e3o)", "Sonda " + o2s(i), "V", 0, 1.1f);
        }
        for (int i = 0; i < 8; i++) {
            String id = String.format(Locale.ROOT, "%02X", 0x24 + i);
            p(id, "Sonda lambda banda larga " + o2long(i) + " (lambda)", "Sonda larga " + o2s(i), "", 0.5f, 1.5f);
        }
        for (int i = 0; i < 8; i++) {
            String id = String.format(Locale.ROOT, "%02X", 0x34 + i);
            p(id, "Sonda lambda banda larga " + o2long(i) + " (lambda, corrente)", "Sonda larga " + o2s(i), "", 0.5f, 1.5f);
        }
        p("3C", "Temperatura do catalisador banco 1 sensor 1", "Catalisador 1.1", "\u00b0C", 0, 1000);
        p("3D", "Temperatura do catalisador banco 2 sensor 1", "Catalisador 2.1", "\u00b0C", 0, 1000);
        p("3E", "Temperatura do catalisador banco 1 sensor 2", "Catalisador 1.2", "\u00b0C", 0, 1000);
        p("3F", "Temperatura do catalisador banco 2 sensor 2", "Catalisador 2.2", "\u00b0C", 0, 1000);
        p("55", "Corre\u00e7\u00e3o curta sonda traseira (banco 1)", "Corr. sonda tras.", "%", -25, 25);
        p("56", "Corre\u00e7\u00e3o longa sonda traseira (banco 1)", "Corr. sonda tras.", "%", -25, 25);
        p("57", "Corre\u00e7\u00e3o curta sonda traseira (banco 2)", "Corr. sonda tras. 2", "%", -25, 25);
        p("58", "Corre\u00e7\u00e3o longa sonda traseira (banco 2)", "Corr. sonda tras. 2", "%", -25, 25);
        p("2C", "Recircula\u00e7\u00e3o de gases (EGR) comandada", "EGR", "%", 0, 100);
        p("2D", "Erro da EGR", "Erro EGR", "%", -100, 100);
        p("2E", "Purga do c\u00e2nister comandada", "Purga", "%", 0, 100);
        p("32", "Press\u00e3o de vapor do c\u00e2nister", "C\u00e2nister", "Pa", -8000, 8000);
        p("53", "Press\u00e3o absoluta de vapor do c\u00e2nister", "C\u00e2nister abs.", "kPa", 0, 330);
        p("54", "Press\u00e3o de vapor do c\u00e2nister (larga)", "C\u00e2nister", "Pa", -32000, 32000);
        p("61", "Torque pedido pelo motorista", "Torque pedido", "%", -125, 130);
        p("62", "Torque real do motor", "Torque", "%", -125, 130);
        p("63", "Torque de refer\u00eancia do motor", "Torque ref.", "Nm", 0, 600);
        p("5B", "Bateria do h\u00edbrido (carga)", "Bateria h\u00edbrido", "%", 0, 100);
        p("1F", "Tempo desde a partida", "Ligado", "min", 0, 120);
        p("4D", "Tempo com luz de inje\u00e7\u00e3o acesa", "Tempo luz", "min", 0, 6000);
        p("4E", "Tempo desde que apagou os c\u00f3digos", "Tempo c\u00f3digos", "min", 0, 60000);
        p("21", "Dist\u00e2ncia com luz de inje\u00e7\u00e3o acesa", "Dist. luz", "km", 0, 1000);
        p("31", "Dist\u00e2ncia desde que apagou os c\u00f3digos", "Dist. c\u00f3digos", "km", 0, 5000);
        p("30", "Aquecimentos desde que apagou os c\u00f3digos", "Aquec.", "", 0, 255);
        p("01", "C\u00f3digos de erro gravados (quantidade)", "C\u00f3digos de erro", "", 0, 10);
    }

    private static String o2long(int i) { return (i < 4 ? "banco 1" : "banco 2") + " sensor " + (i % 4 + 1); }
    private static String o2s(int i) { return (i < 4 ? "1." : "2.") + (i % 4 + 1); }

    static float decode(String id, int[] b) {
        if (b.length == 0) return Float.NaN;
        int A = b[0], B = b.length > 1 ? b[1] : 0, AB = A * 256 + B;
        int n = Integer.parseInt(id, 16);
        if (n >= 0x14 && n <= 0x1B) return A / 200f;
        if ((n >= 0x24 && n <= 0x2B) || (n >= 0x34 && n <= 0x3B)) return AB * 2f / 65536f;
        if (n >= 0x3C && n <= 0x3F) return AB / 10f - 40;
        switch (id) {
            case "01": return A & 0x7F;
            case "04": case "11": case "45": case "47": case "48": case "49": case "4A": case "4B": case "4C":
            case "2F": case "2C": case "2E": case "52": case "5A": case "5B": return A * 100f / 255f;
            case "05": case "0F": case "46": case "5C": return A - 40;
            case "06": case "07": case "08": case "09": case "2D":
            case "55": case "56": case "57": case "58": return (A - 128) * 100f / 128f;
            case "0A": return A * 3;
            case "0B": case "33": case "0D": case "30": return A;
            case "0C": return AB / 4f;
            case "0E": return A / 2f - 64;
            case "10": return AB / 100f;
            case "1F": return AB / 60f;
            case "21": case "31": case "4D": case "4E": case "63": return AB;
            case "22": return AB * 0.079f;
            case "23": case "59": return AB * 10f;
            case "32": return ((short) AB) / 4f;
            case "42": return AB / 1000f;
            case "43": return AB * 100f / 255f;
            case "44": return AB * 2f / 65536f;
            case "53": return AB / 200f;
            case "54": return AB - 32767;
            case "5D": return AB / 128f - 210;
            case "5E": return AB / 20f;
            case "61": case "62": return A - 125;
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

    private volatile int torqueClosedGen = -1;

    private static boolean isInstalled(Context c, String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
    }

    /** Fecha o Torque Pro: pedido oficial de saida do Torque + encerra o processo se estiver em segundo plano. */
    static void closeTorque(Context c) {
        try {
            Intent q = new Intent("org.prowl.torque.REQUEST_TORQUE_QUIT");
            c.sendBroadcast(q);
            q.setPackage(TorqueClient.PKG);
            c.sendBroadcast(q);
        } catch (Exception ignored) {}
        try {
            ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).killBackgroundProcesses(TorqueClient.PKG);
        } catch (Exception ignored) {}
    }

    /** Hora (relogio do sistema) da proxima verificacao automatica de codigos de erro. */
    private volatile long nextDtcScan;
    /** Verificacao rodando agora (a tela mostra "Verificando..."). */
    volatile boolean dtcScanning;

    /** Pede para verificar os codigos de erro na proxima volta do laco (botao "Verificar agora"). */
    void scanDtcSoon() { nextDtcScan = 1; }

    synchronized void acquire() {
        if (nextDtcScan == 0) nextDtcScan = System.currentTimeMillis() + DtcWatch.FIRST_MS;
        refs++;
        if (thread == null) acquireThread();
    }

    synchronized void release() {
        refs = Math.max(0, refs - 1);
        if (refs == 0) stopNow();
    }

    /** Botao "Conectar de novo": derruba a tentativa atual e comeca outra na hora. */
    synchronized void reconnectNow() {
        if (thread != null) stopNow();
        if (refs > 0) acquireThread();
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

    private void readInto(Map<String, Float> m, String id) throws IOException {
        if (m.containsKey(id)) return;
        m.put(id, read(id));
        // 10.5: com a marcha na tela, velocidade e rotacao de novo a cada 3 leituras, e nao so uma vez por volta
        if (gearFast && ++sinceGear >= 3) {
            sinceGear = 0;
            float v = read("0D"), r = read("0C");
            if (!Float.isNaN(v) && !Float.isNaN(r)) Gear.feed(ctx, v, r);
        }
    }

    private boolean gearFast;
    private int sinceGear;

    private static boolean isNaN(Map<String, Float> m, String id) {
        Float f = m.get(id);
        return f == null || Float.isNaN(f);
    }

    float value(String id) {
        if (Tank.isTank(id)) return Tank.value(ctx, id);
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
                nextOdo = 0; // carro ligou (ou reconectou): confere o km logo
                initAdapter();
                state = ADAPTER_OK;
                status = "Adaptador conectado";
                detectProtocolAndPids();
                while (alive(my)) {
                    List<Prefs.Gauge> gs = Prefs.gauges(ctx);
                    boolean anyEcu = false, tank = Tank.active(ctx);
                    Map<String, Float> cycle = new java.util.HashMap<>();
                    boolean gear = Gear.wanted(ctx);
                    // 10.3: velocidade e rotacao uma logo depois da outra, senao a marcha sai errada acelerando
                    gearFast = false;
                    if (gear) { readInto(cycle, "0D"); readInto(cycle, "0C"); }
                    sinceGear = 0;
                    if (gear) {
                        Float v0 = cycle.get("0D"), r0 = cycle.get("0C");
                        if (!Float.isNaN(v0) && !Float.isNaN(r0)) Gear.feed(ctx, v0, r0);
                    }
                    gearFast = gear;
                    for (Prefs.Gauge g : gs) {
                        if (!alive(my)) break;
                        if (Tank.isTank(g.id)) { tank = true; continue; }
                        readInto(cycle, g.id);
                        float v = cycle.get(g.id);
                        if (!g.id.equals(VOLT_ID) && !Float.isNaN(v)) anyEcu = true;
                        if (Float.isNaN(v)) values.remove(g.id); else values.put(g.id, v);
                    }
                    // 9.0: mais um sensor por volta (4 com a pagina aberta), em rodizio: todos ficam medindo
                    for (String x : LiveSensors.directExtras(ctx, this, gs)) {
                        if (!alive(my) || cycle.containsKey(x)) continue;
                        float v = read(x);
                        cycle.put(x, v);
                        if (Float.isNaN(v)) values.remove(x); else values.put(x, v);
                    }
                    if (!tank && alive(my)) {
                        // 9.0: o hodometro conta pela velocidade mesmo sem o tanque configurado
                        readInto(cycle, "0D");
                        Manut.feedSpeed(ctx, cycle.get("0D"));
                    }
                    if (tank && alive(my)) {
                        // computador de bordo: velocidade + vazao de combustivel
                        readInto(cycle, "0D");
                        readInto(cycle, "5E");
                        if (isNaN(cycle, "5E")) readInto(cycle, "10");
                        if (isNaN(cycle, "5E") && isNaN(cycle, "10")) { readInto(cycle, "0B"); readInto(cycle, "0F"); }
                        readInto(cycle, "0C"); // rotacao: vazao pelo MAP e, desde a 9.4, a marcha
                        if (gear) {
                            readInto(cycle, "04"); // 9.5: carga do motor para a marcha ideal
                            readInto(cycle, "11"); // 10.3: borboleta
                            // agua muda devagar: serve a ultima leitura do rodizio de sensores
                            Float water = values.get("05");
                            if (!cycle.containsKey("05") && water != null) cycle.put("05", water);
                        }
                        readInto(cycle, "52");
                        Tank.feed(ctx, cycle);
                    }
                    // 10.0: tacografo (velocidade e rotacao), mesmo com a tela do Car Home fechada
                    if (Tacho.enabled(ctx) && alive(my)) {
                        readInto(cycle, "0D");
                        if (!isNaN(cycle, "0D")) readInto(cycle, "0C");
                        Float sp = cycle.get("0D"), rp = cycle.get("0C");
                        Tacho.feed(ctx, sp == null ? Float.NaN : sp, rp == null ? Float.NaN : rp);
                    }
                    if (anyEcu) { if (state != ECU_OK) nextOdo = 0; state = ECU_OK; status = "Conectado ao carro"; }
                    else if (state == ECU_OK) { state = ADAPTER_OK; status = "Sem resposta da ECU (ignição ligada?)"; }
                    if (!supportedKnown && state == ADAPTER_OK) detectProtocolAndPids();
                    if (state == ECU_OK && alive(my) && System.currentTimeMillis() >= nextOdo) checkOdometer();
                    if (state == ECU_OK && alive(my) && System.currentTimeMillis() >= nextDtcScan && DtcWatch.enabled(ctx)) autoDtcScan();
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
        // O Torque Pro segura o adaptador: pede para ele fechar UMA vez por conexao, ANTES de conferir o
        // Bluetooth (o Torque pode desligar o Bluetooth ao sair; antes isso acontecia a cada tentativa e
        // o OBD nunca conectava).
        if (torqueClosedGen != gen) {
            torqueClosedGen = gen;
            if (isInstalled(ctx, TorqueClient.PKG)) {
                status = "Fechando o Torque Pro...";
                closeTorque(ctx);
                try { Thread.sleep(2500); } catch (InterruptedException e) { throw new IOException("Cancelado"); }
            }
        }
        if (!a.isEnabled()) {
            // 7.5 (targetSdk 29): enable() liga o Bluetooth sozinho, sem janela nem pedido na tela.
            status = "Ligando o Bluetooth...";
            try { a.enable(); } catch (Exception ignored) {}
            for (int i = 0; i < 20 && !a.isEnabled(); i++) {
                try { Thread.sleep(500); } catch (InterruptedException e) { break; }
            }
            if (!a.isEnabled()) throw new IOException("Bluetooth desligado");
        }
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
        for (int base = 0; base <= 0xC0; base += 0x20) {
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

    private final Object io = new Object();

    private String cmd(String c, int timeoutMs) throws IOException {
        synchronized (io) { return cmdLocked(c, timeoutMs); }
    }

    private String cmdLocked(String c, int timeoutMs) throws IOException {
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

    // ---------------------------------------------------------------- scanner (chamado de outras telas)

    boolean ready() { return state >= ADAPTER_OK && out != null; }

    /** Le um sensor agora (fora do laco dos manometros). */
    float readNow(String id) {
        if (!ready()) return Float.NaN;
        try { float v = read(id); if (!Float.isNaN(v)) values.put(id, v); return v; }
        catch (Exception e) { return Float.NaN; }
    }

    /** {luzAcesa (0/1), quantidade} ou null. */
    int[] milStatus() {
        if (!ready()) return null;
        try {
            int[] b = mode01("01", 2000);
            if (b == null || b.length < 1) return null;
            return new int[] {(b[0] & 0x80) != 0 ? 1 : 0, b[0] & 0x7F};
        } catch (Exception e) { return null; }
    }

    String protocol() {
        if (!ready()) return "";
        try { return cmd("ATDP", 1500).replace("AUTO,", "").trim(); } catch (Exception e) { return ""; }
    }

    /** mode "03" gravados, "07" pendentes, "0A" permanentes. Retorna null se falhar. */
    List<String> readDtcs(String mode) {
        if (!ready()) return null;
        try {
            boolean can = isCan();
            String r = cmd(mode, 6000);
            if (r.contains("UNABLE") || r.contains("ERROR")) return null;
            return Dtc.parse(r, mode, can);
        } catch (Exception e) { return null; }
    }

    /**
     * Verificacao automatica, feita na propria thread do laco: os manometros pausam so enquanto os
     * codigos sao lidos e nao ha disputa pelo adaptador.
     */
    private void autoDtcScan() {
        dtcScanning = true;
        try {
            int[] mil = milStatus();
            List<String> stored = readDtcs("03");
            List<String> pending = readDtcs("07");
            List<String> perm = readDtcs("0A");
            if (stored == null && pending == null) { nextDtcScan = System.currentTimeMillis() + DtcWatch.RETRY_MS; return; }
            DtcWatch.save(ctx, mil, stored, pending, perm);
            nextDtcScan = System.currentTimeMillis() + DtcWatch.EVERY_MS;
        } finally { dtcScanning = false; }
    }

    /** Proxima conferencia do km com a ECU (0 = assim que o carro responder). */
    private volatile long nextOdo;

    /** 9.0: km do painel (01A6) ou distancia da ECU (0131) para acertar o hodometro e mandar ao celular. */
    private void checkOdometer() {
        nextOdo = System.currentTimeMillis() + 5 * 60000L;
        try {
            float odometer = Float.NaN, dcc = Float.NaN;
            if (!supportedKnown || supported[0xA6]) {
                int[] b = mode01("A6", 1500);
                if (b != null && b.length >= 4) odometer = (((long) b[0] << 24) | (b[1] << 16) | (b[2] << 8) | b[3]) / 10f;
            }
            if (!supportedKnown || supported[0x31]) {
                int[] b = mode01("31", 1500);
                if (b != null && b.length >= 2) dcc = b[0] * 256 + b[1];
            }
            if (Manut.fromCar(ctx, odometer, dcc)) Remote.get(ctx).odoChanged();
        } catch (Exception ignored) {}
    }

    boolean clearDtcs() {
        if (!ready()) return false;
        try { return cmd("04", 6000).replace(" ", "").contains("44"); } catch (Exception e) { return false; }
    }

    private Boolean can;
    private boolean isCan() throws IOException {
        if (can == null) {
            String n = cmd("ATDPN", 1500).replace("A", "").trim();
            int p = 0;
            try { p = Integer.parseInt(n.isEmpty() ? "0" : n.substring(n.length() - 1), 16); } catch (Exception ignored) {}
            can = p >= 6 && p <= 9;
        }
        return can;
    }

    private void closeQuietly() {
        can = null;
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        socket = null;
        in = null;
        out = null;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
