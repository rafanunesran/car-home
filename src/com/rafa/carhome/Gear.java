package com.rafa.carhome;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

/**
 * Marcha engatada e orientacao de troca.
 *
 * Em cada marcha a roda gira numa proporcao fixa do motor: km/h por 1000 rpm = 60 x circunferencia
 * do pneu / (relacao da marcha x diferencial). O GearTracker junta isso com outras pistas e diz a
 * marcha engatada (ou N).
 *
 * As relacoes da caixa sao o ponto de partida; andando, o app acerta o que varia de carro para carro
 * (pneu, diferencial, erro do velocimetro).
 *
 * Orientacao: a mais alta em que o motor fica acima da rotacao minima e com folga de torque, usando
 * carga (04), borboleta (11), temperatura da agua (05) e aceleracao.
 *
 * 10.4: o numero e SEMPRE a marcha engatada; a seta e o texto pequeno recomendam a troca.
 */
final class Gear {
    private Gear() {}

    static final String GEAR = "TK_GEAR", IDEAL = "TK_GEAR_IDEAL";

    static boolean isGear(String id) { return GEAR.equals(id) || IDEAL.equals(id); }

    // ---------------------------------------------------------------- caixas

    static final int MANUAL6 = 0, MANUAL5 = 1, AUTO4 = 2;
    static final String[] BOX_NAMES = {"Manual de 6 marchas", "Manual de 5 marchas", "Automático de 4 marchas"};
    /**
     * Relacoes de cada marcha (1a em diante) e do diferencial. Tiida 1.8 2012 manual = caixa RS6F94R de
     * 6 marchas, relacoes conferidas (iguais no Versa 1.8 e no Sentra 2.0). O diferencial varia (3,933 no
     * Sentra, 4,214 em outros) e nao foi confirmado para o Tiida: sai do aprendizado.
     */
    private static final double[][] RATIOS = {
        {3.727, 2.105, 1.519, 1.171, 0.914, 0.767},
        {3.333, 1.955, 1.286, 0.926, 0.733},
        {2.861, 1.562, 1.000, 0.697},
    };
    private static final double[] FINAL = {4.214, 4.067, 4.072};
    /** Pneu 195/55 R16 do Tiida: 406,4 mm de aro + 2 x 107 mm de flanco = 0,621 m de diametro. */
    private static final double TIRE_CIRC_M = Math.PI * 0.6209;

    static final int[] RPM_CHOICES = {1500, 1700, 1800, 2000, 2200, 2500};
    static final int DEFAULT_MIN_RPM = 1700;
    /** Quanto a tabela aprendida pode se afastar da de fabrica. */
    private static final double LEARN_LIMIT = 0.25;
    /** Histograma do ln(km/h por 1000 rpm) andando firme: faixas de 1%, de 4 a 60 km/h/1000 rpm. */
    private static final double H_MIN = Math.log(4), H_STEP = 0.01;
    private static final int H_BINS = (int) Math.ceil((Math.log(60) - H_MIN) / H_STEP);

    /** Cambio: o escolhido no menu, ou (padrao, gear_box = -1) o do modelo cadastrado pela placa. */
    static int box(Context c) {
        int b = Prefs.get(c).getInt("gear_box", -1);
        return b >= 0 && b <= 2 ? b : fromModel(Prefs.get(c).getString("car_model", ""));
    }

    /** true quando o cambio veio do modelo do carro (cadastro pela placa) e nao de uma escolha. */
    static boolean boxFromModel(Context c) { return Prefs.get(c).getInt("gear_box", -1) < 0; }

    /**
     * Cambio pelo nome da versao FIPE (ex. "Nissan Tiida S 1.8/1.8 Flex Fuel 16V Mec. 5p 2012"):
     * "Aut."/CVT = automatico; senao manual. Tiida, Sentra e Livina 1.8/2.0 manuais tem 6 marchas;
     * outros carros manuais, 5. Sem modelo cadastrado = Tiida 1.8 manual.
     */
    static int fromModel(String model) {
        String m = " " + (model == null ? "" : model.toLowerCase(Locale.ROOT)) + " ";
        if (m.trim().isEmpty()) return MANUAL6;
        if (m.contains("aut") || m.contains(" at ") || m.contains("cvt") || m.contains("x-tronic")) return AUTO4;
        boolean six = (m.contains("tiida") || m.contains("sentra") || m.contains("livina")) && (m.contains("1.8") || m.contains("2.0"));
        return six || m.contains("6 marchas") || m.contains("6m") ? MANUAL6 : MANUAL5;
    }

    static synchronized void modelChanged(Context c) { if (dirty && loadedBox >= 0) save(c); loadedBox = -1; }
    static int minRpm(Context c) { return Prefs.get(c).getInt("gear_min_rpm", DEFAULT_MIN_RPM); }
    static boolean automatic(Context c) { return box(c) == AUTO4; }

    /** km/h por 1000 rpm de fabrica, por marcha. */
    static double[] factory(int box) {
        double[] r = RATIOS[box];
        double[] k = new double[r.length];
        for (int i = 0; i < r.length; i++) k[i] = 60.0 * TIRE_CIRC_M / (r[i] * FINAL[box]);
        return k;
    }

    // ---------------------------------------------------------------- estado

    private static int loadedBox = -1;
    private static double[] kmhPerK;   // tabela em uso (aprendida)
    private static int[] learned;      // amostras aprendidas por marcha
    private static int[] hist;         // histograma (ver H_*)
    private static int histNew;
    private static long lastSave;
    private static boolean dirty;

    private static float gear = Float.NaN, ideal = Float.NaN, idealRpm = Float.NaN;
    private static int shift;          // +1 subir, -1 descer, 0 nada
    private static final GearTracker tracker = new GearTracker();
    private static int shiftCand;
    private static long shiftSince, lastAt;
    private static float lastSpeed = Float.NaN;
    private static float accSpeed = Float.NaN;
    private static long accAt, stepAt;
    private static float accel;        // km/h por segundo, suavizado

    private static SharedPreferences sp(Context c) { return Prefs.get(c); }

    private static void load(Context c) {
        int b = box(c);
        if (b == loadedBox) return;
        loadedBox = b;
        double[] f = factory(b);
        kmhPerK = f.clone();
        learned = new int[f.length];
        String s = sp(c).getString("gear_k_" + b, "");
        String[] p = s.isEmpty() ? new String[0] : s.split(";");
        for (int i = 0; i < p.length && i < f.length; i++) {
            String[] kv = p[i].split(":");
            try {
                double v = Double.parseDouble(kv[0]);
                if (v > f[i] * (1 - LEARN_LIMIT) && v < f[i] * (1 + LEARN_LIMIT)) kmhPerK[i] = v;
                if (kv.length > 1) learned[i] = Integer.parseInt(kv[1]);
            } catch (Exception ignored) {}
        }
        hist = new int[H_BINS];
        String h = sp(c).getString("gear_h_" + b, "");
        if (!h.isEmpty()) {
            String[] hv = h.split(",");
            for (int i = 0; i < hv.length && i < H_BINS; i++) {
                try { hist[i] = hv[i].isEmpty() ? 0 : Integer.parseInt(hv[i]); } catch (Exception ignored) {}
            }
        }
        gear = ideal = idealRpm = Float.NaN;
        shift = 0;
        tracker.reset();
        // 10.3: refaz a tabela com o que ja foi medido (a de antes pode ter ficado na marcha errada)
        if (b == MANUAL6) { kmhPerK = f.clone(); learned = new int[f.length]; calibrate(); }
    }

    private static void save(Context c) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < kmhPerK.length; i++) {
            if (i > 0) b.append(';');
            b.append(String.format(Locale.ROOT, "%.4f:%d", kmhPerK[i], learned[i]));
        }
        StringBuilder h = new StringBuilder();
        for (int i = 0; i < hist.length; i++) { if (i > 0) h.append(','); if (hist[i] > 0) h.append(hist[i]); }
        sp(c).edit().putString("gear_k_" + loadedBox, b.toString()).putString("gear_h_" + loadedBox, h.toString()).apply();
        dirty = false;
        lastSave = System.currentTimeMillis();
    }

    /** Esquece o que aprendeu e volta as relacoes de fabrica da caixa escolhida. */
    static synchronized void reset(Context c) {
        sp(c).edit().remove("gear_k_" + box(c)).remove("gear_h_" + box(c)).apply();
        loadedBox = -1;
        load(c);
    }

    static synchronized void setBox(Context c, int b) {
        if (dirty && loadedBox >= 0) save(c);
        sp(c).edit().putInt("gear_box", b).apply();
        load(c);
    }

    /** Quantas marchas ja foram aprendidas (andou firme nelas por um tempo). */
    static synchronized int learnedCount(Context c) {
        load(c);
        int n = 0;
        for (int v : learned) if (v >= 15) n++;
        return n;
    }

    static synchronized int gears(Context c) { load(c); return kmhPerK.length; }

    // ---------------------------------------------------------------- calculo

    private static float engLoad = Float.NaN, loadF = Float.NaN;
    private static boolean loadSeen;

    private static float throttle = Float.NaN, coolant = Float.NaN, maf = Float.NaN;
    private static float thrMin = Float.NaN, pedal = Float.NaN, pedalRate;
    /** Acima desta velocidade nao se manda reduzir para a 1a. */
    private static final float FIRST_MAX_KMH = 10f;

    /** true se algum manometro mostra a marcha (so entao vale ler carga, borboleta e temperatura). */
    static boolean wanted(Context c) {
        for (Prefs.Gauge g : Prefs.gauges(c)) if (isGear(g.id)) return true;
        return false;
    }

    /**
     * Chamado a cada leitura: velocidade (km/h), rotacao (rpm), carga do motor (%), borboleta (%),
     * temperatura da agua (C) e ar admitido (g/s). NaN no que o carro nao informa.
     */
    static synchronized void feed(Context c, float speed, float rpm, float load, float thr, float water, float air) {
        long now = System.currentTimeMillis();
        engLoad = load;
        throttle = thr > 0 ? thr : Float.NaN; // o Torque devolve 0 para o que o carro nao tem
        coolant = water > 0 ? water : Float.NaN;
        maf = air > 0 ? air : Float.NaN;
        feedPedal(now - pedalAt);
        pedalAt = now;
        // com a leitura rapida ligada, esta velocidade/rotacao pode ser mais velha que a ultima ja usada
        if (now < fastAt || now - fastAt > 1500) step(c, speed, rpm);
    }

    /** Quanto o pe esta no acelerador (0 a 1): a borboleta fechada nao marca 0, o minimo visto e o zero. */
    private static void feedPedal(long dt) {
        if (Float.isNaN(throttle)) { pedal = Float.NaN; pedalRate = 0; return; }
        if (Float.isNaN(thrMin) || throttle < thrMin) thrMin = throttle;
        float base = Math.min(thrMin, 20);
        float p = Math.max(0, Math.min(1, (throttle - base) / (80 - base)));
        pedalRate = Float.isNaN(pedal) || dt <= 0 || dt > 5000 ? 0 : (p - pedal) * 1000f / dt;
        pedal = p;
    }

    private static long pedalAt;
    private static float lastRpm = Float.NaN;

    /**
     * So velocidade e rotacao, varias vezes por segundo (10.5): e o que faz a marcha trocar na hora.
     * A mesma leitura repetida nao conta de novo (o Torque devolve o ultimo valor ate ter outro).
     */
    static synchronized void feed(Context c, float speed, float rpm) {
        fastAt = System.currentTimeMillis();
        step(c, speed, rpm);
    }

    private static long fastAt;

    private static void step(Context c, float speed, float rpm) {
        load(c);
        long now = System.currentTimeMillis();
        lastAt = now;
        if (Float.isNaN(speed) || Float.isNaN(rpm)) { gear = ideal = idealRpm = Float.NaN; shift = 0; return; }
        if (speed == lastSpeed && rpm == lastRpm && now >= stepAt && now - stepAt < 900) return;
        stepAt = now;
        lastRpm = rpm;
        // aceleracao (km/h/s), para nao mandar subir de marcha no meio de uma retomada
        // medida a cada 0,9 s: a velocidade vem em km/h inteiros e em menos tempo que isso daria saltos
        if (Float.isNaN(accSpeed) || now < accAt || now - accAt >= 5000) { accel = 0; accSpeed = speed; accAt = now; }
        else if (now - accAt >= 900) {
            float a = (speed - accSpeed) * 1000f / (now - accAt);
            accel += (a - accel) * 0.4f;
            accSpeed = speed;
            accAt = now;
        }
        lastSpeed = speed;

        if (rpm < 400) { gear = ideal = idealRpm = Float.NaN; shift = 0; tracker.stopped(); return; } // motor desligado
        if (speed < 3) { tracker.stopped(); gear = 0; }
        else {
            tracker.step(now, speed, rpm, kmhPerK, automatic(c) ? 0.07 : 0.03); // o conversor do automatico patina um pouco
            gear = tracker.gear(now);
            // aprende: marcha certa, giro e velocidade estaveis e motor puxando (nao embalado em ponto morto)
            if (tracker.solid() && speed > 12 && rpm > 1100 && Math.abs(accel) < 3) learn(c, speed / (rpm / 1000.0), now);
        }

        // marcha ideal
        if (speed < 3) { ideal = 1; idealRpm = Float.NaN; shift = 0; shiftCand = 0; return; }
        // carga do motor (PID 04): quanto do torque disponivel o motorista esta pedindo agora.
        // O Torque devolve 0 para o que o carro nao informa: so vale depois de ver um valor > 0.
        if (!Float.isNaN(engLoad) && engLoad > 0) loadSeen = true;
        // sem o PID 04, a carga sai do ar admitido: g/s sobre o que o motor engoliria cheio nessa rotacao
        if (!loadSeen && !Float.isNaN(maf)) engLoad = (float) Math.min(100, maf / (rpm / 120.0 * Tank.displacement(c) * 1.18) * 100);
        float L = (loadSeen || !Float.isNaN(maf)) && !Float.isNaN(engLoad) ? Math.max(0, Math.min(1, engLoad / 100f)) : Float.NaN;
        if (!Float.isNaN(L)) loadF = Float.isNaN(loadF) ? L : loadF + (L - loadF) * 0.5f;
        else loadF = Float.NaN;
        int best;
        float floor = floorRpm(c, loadF);
        int s = 0;
        if (!Float.isNaN(loadF)) {
            // com carga: forca pedida = carga x curva de torque do motor na rotacao atual. Mesma
            // potencia numa marcha mais alta = rpm menor e torque maior; a marcha serve se o motor
            // ainda tem folga de torque nela e nao fica abaixo do piso (que sobe com a carga)
            float dem = loadF * torqueCurve(rpm);                    // fracao do torque maximo
            best = 0;
            for (int i = kmhPerK.length - 1; i >= 0; i--) {
                float r = (float) (speed * 1000.0 / kmhPerK[i]);
                if (r > 6000) break;
                if (r >= floor && dem * rpm / r <= 0.80f * torqueCurve(r)) { best = i + 1; break; }
            }
            if (best == 0) best = maxPowerGear(speed);           // pedindo tudo: a marcha de mais potencia
            float rb = (float) (speed * 1000.0 / kmhPerK[best - 1]);
            boolean coasting = (Float.isNaN(pedal) ? loadF < 0.15f : pedal < 0.03f) && accel <= 0.3f; // tirou o pe: freio motor, nao mexe
            boolean flooring = pedal > 0.8f || pedalRate > 0.25f; // pisou fundo ou esta pisando: quer forca
            if (!automatic(c) && gear >= 1) {
                if (best > gear && !coasting && !flooring && rb >= floor + 150 && dem * rpm / rb <= 0.72f * torqueCurve(rb)) s = +1;
                else if (best < gear && (rpm < floor - 250 || ((loadF >= 0.85f || pedal > 0.8f) && rpm < floor) || (dem >= 0.95f * torqueCurve(rpm) && rpm < 3000))) s = -1;
                if (coasting && rpm < 1100 && best < gear) s = -1; // quase morrendo
            }
        } else {
            // sem carga do motor: so pela rotacao (e pela aceleracao vinda da velocidade)
            best = 1;
            for (int i = kmhPerK.length - 1; i >= 0; i--) {
                float r = (float) (speed * 1000.0 / kmhPerK[i]);
                if (r >= floor && r <= 6000) { best = i + 1; break; }
            }
            float rb = (float) (speed * 1000.0 / kmhPerK[best - 1]);
            if (!automatic(c) && gear >= 1) {
                if (best > gear && rb >= floor + 150) s = +1;
                else if (best < gear && rpm < floor - 250) s = -1;
            }
        }
        // ninguem reduz para a 1a com o carro andando: em baixa velocidade a 2a e a marcha certa
        if (best == 1 && gear >= 2 && speed > FIRST_MAX_KMH) {
            best = 2;
            if (gear == 2) s = 0;
        }
        ideal = best;
        idealRpm = (float) (speed * 1000.0 / kmhPerK[best - 1]);
        // a seta so aparece depois de 1 s pedindo a mesma coisa
        if (s != shiftCand) { shiftCand = s; shiftSince = now; }
        shift = s == 0 || now - shiftSince >= 1000 ? s : shift == s ? s : 0;
    }

    /**
     * Onde o motor esta dentro da marcha engatada (10.5): 0 = giro de reduzir, 1 = giro de subir. Os dois
     * limites sao os mesmos da seta, entao sobem com a carga do motor. A 1a comeca em 800 rpm (nao ha para
     * onde reduzir) e a ultima enche em 5000 (nao ha para onde subir).
     */
    static synchronized float progress(Context c) {
        if (!fresh() || Float.isNaN(gear) || gear < 1 || Float.isNaN(lastRpm)) return 0;
        if (shift > 0) return 1;
        if (shift < 0) return 0;
        int g = Math.round(gear), n = kmhPerK.length;
        float load = Float.isNaN(loadF) ? 0.3f : loadF;
        float floor = floorRpm(c, loadF);
        float lo = g == 1 ? 800 : floor - 250, hi = 5000;
        if (g < n) {
            double step = kmhPerK[g - 1] / kmhPerK[g]; // quanto o giro cai ao subir uma marcha
            for (float r = lo + 300; r < hi; r += 50) {
                float rb = (float) (r * step);
                if (rb >= floor + 150 && load * torqueCurve(r) * r / rb <= 0.72f * torqueCurve(rb)) { hi = r; break; }
            }
        }
        // cheio ou vazio de verdade so junto com a seta
        return Math.max(0.05f, Math.min(0.95f, (lastRpm - lo) / (hi - lo)));
    }

    /** Rotacao minima boa agora: a escolhida no menu, mais com o motor frio, com carga ou acelerando. */
    private static float floorRpm(Context c, float load) {
        // motor frio (ate 60 C): pede ate 250 rpm a mais antes de subir
        int min = minRpm(c) + (Float.isNaN(coolant) ? 0 : Math.round(250 * Math.max(0, Math.min(1, (60 - coolant) / 30f))));
        return Float.isNaN(load) ? min + (accel > 2.5f ? 600 : 0) : min - 300 + 1400 * load;
    }

    /**
     * Curva de torque do motor 1.8 16V flex do Tiida (MR18, 17,9 kgfm a 4800 rpm), como fracao do
     * maximo. Serve tambem de forma geral para outros motores aspirados.
     */
    private static final float[][] CURVE = {
        {800, 0.62f}, {1000, 0.70f}, {1500, 0.80f}, {2000, 0.86f}, {2500, 0.90f}, {3000, 0.93f},
        {3500, 0.95f}, {4000, 0.97f}, {4800, 1.00f}, {5500, 0.96f}, {6000, 0.91f}, {6500, 0.84f}};

    static float torqueCurve(float rpm) {
        if (rpm <= CURVE[0][0]) return CURVE[0][1];
        for (int i = 1; i < CURVE.length; i++) {
            if (rpm <= CURVE[i][0]) {
                float t = (rpm - CURVE[i - 1][0]) / (CURVE[i][0] - CURVE[i - 1][0]);
                return CURVE[i - 1][1] + (CURVE[i][1] - CURVE[i - 1][1]) * t;
            }
        }
        return CURVE[CURVE.length - 1][1];
    }

    /** Marcha em que o motor entrega mais potencia (torque x rpm) nesta velocidade, ate 6200 rpm. */
    private static int maxPowerGear(float speed) {
        int best = 1;
        float bp = -1;
        for (int i = 0; i < kmhPerK.length; i++) {
            float r = (float) (speed * 1000.0 / kmhPerK[i]);
            if (r > 6200) continue;
            float pw = torqueCurve(r) * r;
            if (pw > bp) { bp = pw; best = i + 1; }
        }
        return best;
    }

    /**
     * Soma a amostra no histograma e, de tempos em tempos, procura os picos: cada pico e uma marcha
     * em que o carro andou. Com o numero certo de picos, eles viram a tabela na ordem (1a = menor);
     * senao cada pico corrige a marcha mais proxima, e as que ainda nao apareceram seguem a mesma
     * proporcao (pneu e diferencial diferentes da tabela mexem em todas por igual).
     */
    private static void learn(Context c, double k, long now) {
        int bin = (int) Math.round((Math.log(k) - H_MIN) / H_STEP);
        if (bin < 0 || bin >= H_BINS) return;
        hist[bin]++;
        dirty = true;
        int total = 0;
        for (int v : hist) total += v;
        if (total > 40000) for (int i = 0; i < hist.length; i++) hist[i] /= 2; // o recente pesa mais
        if (++histNew >= 20) { histNew = 0; calibrate(); }
        if (now - lastSave > 30000) save(c);
    }

    private static void calibrate() {
        if (loadedBox == MANUAL6) { calibrateScale(); return; }
        double[] f = factory(loadedBox);
        int n = f.length;
        // suaviza (+-2 faixas) e acha os picos
        double[] sm = new double[H_BINS];
        double top = 0;
        for (int i = 0; i < H_BINS; i++) {
            double s = 0;
            for (int j = Math.max(0, i - 2); j <= Math.min(H_BINS - 1, i + 2); j++) s += hist[j];
            sm[i] = s;
            top = Math.max(top, s);
        }
        java.util.List<double[]> peaks = new java.util.ArrayList<>(); // {ln k, amostras}
        for (int i = 1; i < H_BINS - 1; i++) {
            if (sm[i] < 25 || sm[i] < top * 0.04 || sm[i] < sm[i - 1] || sm[i] <= sm[i + 1]) continue;
            double w = 0, m = 0;
            for (int j = Math.max(0, i - 3); j <= Math.min(H_BINS - 1, i + 3); j++) { w += hist[j]; m += hist[j] * (H_MIN + j * H_STEP); }
            if (w <= 0) continue;
            double[] pk = {m / w, w};
            // dois picos a menos de 6% sao a mesma marcha
            if (!peaks.isEmpty() && pk[0] - peaks.get(peaks.size() - 1)[0] < 0.06) {
                double[] last = peaks.get(peaks.size() - 1);
                if (pk[1] > last[1]) peaks.set(peaks.size() - 1, pk);
                continue;
            }
            peaks.add(pk);
        }
        if (peaks.isEmpty()) return;
        if (peaks.size() > n) {
            // mais picos que marchas: fica com os mais fortes (os outros sao trocas, embreagem)
            java.util.Collections.sort(peaks, new java.util.Comparator<double[]>() {
                @Override public int compare(double[] a, double[] b) { return Double.compare(b[1], a[1]); }
            });
            peaks = new java.util.ArrayList<>(peaks.subList(0, n));
            java.util.Collections.sort(peaks, new java.util.Comparator<double[]>() {
                @Override public int compare(double[] a, double[] b) { return Double.compare(a[0], b[0]); }
            });
        }
        double[] nk;
        if (peaks.size() == 1) {
            // um pico so: corrige a marcha mais proxima e nada mais (pouco para saber pneu/diferencial)
            double pk = peaks.get(0)[0];
            int bi = 0;
            for (int i = 1; i < n; i++) if (Math.abs(pk - Math.log(f[i])) < Math.abs(pk - Math.log(f[bi]))) bi = i;
            if (Math.abs(pk - Math.log(f[bi])) > 0.15) return;
            nk = kmhPerK.clone();
            nk[bi] = Math.exp(pk);
            learned[bi] = (int) peaks.get(0)[1];
        } else {
            // varios picos: em ordem (a 1a tem o menor km/h por 1000 rpm), escolhe quais marchas eles
            // sao pela combinacao que melhor bate com a tabela depois de uma proporcao unica (pneu,
            // diferencial); as marchas sem pico seguem essa proporcao
            int m = Math.min(peaks.size(), n);
            int[] comb = new int[m], best = null;
            for (int i = 0; i < m; i++) comb[i] = i;
            double bestCost = Double.MAX_VALUE, bestScale = 0;
            while (true) {
                double sum = 0;
                for (int j = 0; j < m; j++) sum += peaks.get(j)[0] - Math.log(f[comb[j]]);
                double sc = sum / m, cost = 0.02 * sc * sc;
                for (int j = 0; j < m; j++) { double d = peaks.get(j)[0] - Math.log(f[comb[j]]) - sc; cost += d * d; }
                if (cost < bestCost) { bestCost = cost; best = comb.clone(); bestScale = sc; }
                // proxima combinacao crescente de m marchas entre n
                int i = m - 1;
                while (i >= 0 && comb[i] == n - m + i) i--;
                if (i < 0) break;
                comb[i]++;
                for (int j = i + 1; j < m; j++) comb[j] = comb[j - 1] + 1;
            }
            nk = new double[n];
            for (int i = 0; i < n; i++) nk[i] = f[i] * Math.exp(bestScale);
            for (int j = 0; j < m; j++) { nk[best[j]] = Math.exp(peaks.get(j)[0]); learned[best[j]] = (int) peaks.get(j)[1]; }
        }
        // a tabela tem que continuar em ordem e perto da de fabrica
        for (int i = 0; i < n; i++) nk[i] = Math.max(f[i] * (1 - LEARN_LIMIT), Math.min(f[i] * (1 + LEARN_LIMIT), nk[i]));
        for (int i = 1; i < n; i++) if (nk[i] <= nk[i - 1] * 1.05) return;
        kmhPerK = nk;
    }

    /** Quanto pneu, diferencial e velocimetro podem mudar a tabela toda (menos que o vao entre marchas). */
    private static final double SCALE_LIMIT = 0.13;

    /**
     * Caixa com relacoes conhecidas: so falta uma proporcao unica (pneu, diferencial, velocimetro).
     * Procura a que melhor encaixa todas as medidas de uma vez, sem adivinhar qual pico e qual marcha.
     */
    private static void calibrateScale() {
        double[] f = factory(loadedBox);
        int n = f.length;
        double total = 0;
        for (int v : hist) total += v;
        if (total < 40) return;
        double bestScore = -1, bestSc = 0;
        for (double sc = -SCALE_LIMIT; sc <= SCALE_LIMIT + 1e-9; sc += 0.005) {
            double score = 0;
            for (int i = 0; i < n; i++) {
                double w = 0;
                int mid = (int) Math.round((Math.log(f[i]) + sc - H_MIN) / H_STEP);
                for (int j = Math.max(0, mid - 8); j <= Math.min(H_BINS - 1, mid + 8); j++) {
                    double d = (j - mid) / 2.5;
                    w += hist[j] * Math.exp(-0.5 * d * d);
                }
                score += Math.sqrt(w); // raiz: varias marchas batendo valem mais que uma so muito usada
            }
            score *= 1 - 0.5 * sc * sc; // no empate, mais perto da tabela
            if (score > bestScore) { bestScore = score; bestSc = sc; }
        }
        double[] nk = new double[n];
        for (int i = 0; i < n; i++) {
            nk[i] = f[i] * Math.exp(bestSc);
            // ajuste fino de cada marcha (+-4%) com as medidas dela
            int mid = (int) Math.round((Math.log(nk[i]) - H_MIN) / H_STEP);
            double w = 0, m = 0;
            for (int j = Math.max(0, mid - 4); j <= Math.min(H_BINS - 1, mid + 4); j++) { w += hist[j]; m += hist[j] * (double) (j - mid); }
            learned[i] = (int) w;
            if (w >= 25) nk[i] *= Math.exp(m / w * H_STEP);
        }
        kmhPerK = nk;
    }

    private static boolean fresh() { return System.currentTimeMillis() - lastAt < 6000; }

    /** Valor dos sensores: marcha (0 = N) e marcha ideal. */
    static synchronized float value(Context c, String id) {
        if (!fresh()) return Float.NaN;
        // sempre a engatada (0 = N: parado, ponto morto ou embreagem); a recomendacao sai em shift()/advice()
        // IDEAL ficou como sinonimo para quem ja tinha esse manometro
        if (isGear(id)) return gear;
        return Float.NaN;
    }

    /** +1 = subir, -1 = descer, 0 = esta na marcha certa (ou sem dados). */
    static synchronized int shift() { return fresh() ? shift : 0; }
    /** Troca recomendada em palavras ("suba para 5\u00aa", "reduza para 3\u00aa"), ou "" na marcha certa. */
    static synchronized String advice() {
        int s = shift();
        if (s == 0 || Float.isNaN(ideal)) return "";
        return (s > 0 ? "suba para " : "reduza para ") + Math.round(ideal) + "\u00aa";
    }
    static synchronized float ideal() { return fresh() ? ideal : Float.NaN; }
    static synchronized float idealRpm() { return fresh() ? idealRpm : Float.NaN; }

    /** Texto da marcha: "1".."6" (0 = "N") ou "--". */
    static String label(float g) {
        if (Float.isNaN(g)) return "--";
        int n = Math.round(g);
        return n <= 0 ? "N" : String.valueOf(n);
    }

    /** Para o celular: a seta e, com seta, a marcha recomendada (to; so existe desde a 10.4). */
    static synchronized void put(org.json.JSONObject j) throws org.json.JSONException {
        if (!fresh()) return;
        j.put("shift", shift);
        if (shift != 0 && !Float.isNaN(ideal)) j.put("to", Math.round(ideal));
        if (!Float.isNaN(ideal)) j.put("ideal", Math.round(ideal));
    }
}
