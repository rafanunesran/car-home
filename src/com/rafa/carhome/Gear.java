package com.rafa.carhome;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

/**
 * Marcha engatada e marcha ideal (9.4), so com velocidade (PID 0D) e rotacao (PID 0C).
 *
 * Em cada marcha a roda gira numa proporcao fixa do motor: km/h por 1000 rpm = 60 x circunferencia
 * do pneu / (relacao da marcha x diferencial). Medindo km/h / rpm e comparando com a tabela da caixa,
 * sai a marcha. Fora de todas (embreagem pisada, ponto morto, banguela) ou parado = N.
 *
 * As relacoes de fabrica sao so o ponto de partida: com o carro andando firme numa marcha, o valor
 * medido puxa a tabela devagar para o real do carro (pneu, calibragem, diferencial), ate +-20%.
 *
 * Marcha ideal: a mais alta em que o motor fica acima da rotacao minima escolhida (economia sem
 * "afogar" o motor). Acelerando forte, pede um pouco mais de giro antes de subir.
 */
final class Gear {
    private Gear() {}

    static final String GEAR = "TK_GEAR", IDEAL = "TK_GEAR_IDEAL";

    static boolean isGear(String id) { return GEAR.equals(id) || IDEAL.equals(id); }

    // ---------------------------------------------------------------- caixas

    static final int MANUAL6 = 0, MANUAL5 = 1, AUTO4 = 2;
    static final String[] BOX_NAMES = {"Manual de 6 marchas", "Manual de 5 marchas", "Automático de 4 marchas"};
    /** Relacoes de cada marcha (1a em diante) e do diferencial. Tiida 1.8 2012 manual = 6 marchas. */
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
    private static int cand = -2, shiftCand;
    private static long candSince, shiftSince, lastAt;
    private static double lastK = Double.NaN;
    private static float lastSpeed = Float.NaN;
    private static long lastSpeedAt;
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
        cand = -2;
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

    /** PIDs que a marcha usa: velocidade, rotacao e carga do motor. */
    static final String[] INPUTS = {"0D", "0C", "04"};

    /** true se algum manometro mostra a marcha (so entao vale ler a carga do motor). */
    static boolean wanted(Context c) {
        for (Prefs.Gauge g : Prefs.gauges(c)) if (isGear(g.id)) return true;
        return false;
    }

    /** Chamado a cada leitura: velocidade (km/h), rotacao (rpm) e carga do motor (%, NaN sem). */
    static synchronized void feed(Context c, float speed, float rpm, float load) {
        engLoad = load;
        feed(c, speed, rpm);
    }

    /** Chamado a cada leitura de velocidade (km/h) e rotacao (rpm). */
    static synchronized void feed(Context c, float speed, float rpm) {
        load(c);
        long now = System.currentTimeMillis();
        lastAt = now;
        if (Float.isNaN(speed) || Float.isNaN(rpm)) { gear = ideal = idealRpm = Float.NaN; shift = 0; return; }
        // aceleracao (km/h/s), para nao mandar subir de marcha no meio de uma retomada
        if (!Float.isNaN(lastSpeed) && now > lastSpeedAt && now - lastSpeedAt < 5000) {
            float a = (speed - lastSpeed) * 1000f / (now - lastSpeedAt);
            accel += (a - accel) * 0.4f;
        } else accel = 0;
        lastSpeed = speed;
        lastSpeedAt = now;

        if (rpm < 400) { gear = ideal = idealRpm = Float.NaN; shift = 0; cand = -2; return; } // motor desligado
        int g;
        double k = Double.NaN;
        if (speed < 3) g = 0;
        else {
            k = speed / (rpm / 1000.0);
            g = match(k, c);
        }
        // a marcha so aparece depois de se manter (as leituras de rpm e velocidade nao saem juntas)
        if (g != cand) { cand = g; candSince = now; }
        boolean steady = !Double.isNaN(k) && !Double.isNaN(lastK) && Math.abs(Math.log(k / lastK)) < 0.03;
        lastK = k;
        if (now - candSince >= 600 || g == 0) gear = g;

        // aprende: andando firme (giro e velocidade estaveis), guarda o km/h por 1000 rpm medido
        if (g >= 0 && steady && speed > 12 && rpm > 1100 && Math.abs(accel) < 3) learn(c, k, now);

        // marcha ideal
        if (speed < 3) { ideal = 1; idealRpm = Float.NaN; shift = 0; shiftCand = 0; return; }
        // carga do motor (PID 04): quanto do torque disponivel o motorista esta pedindo agora.
        // O Torque devolve 0 para o que o carro nao informa: so vale depois de ver um valor > 0.
        if (!Float.isNaN(engLoad) && engLoad > 0) loadSeen = true;
        float L = loadSeen && !Float.isNaN(engLoad) ? Math.max(0, Math.min(1, engLoad / 100f)) : Float.NaN;
        if (!Float.isNaN(L)) loadF = Float.isNaN(loadF) ? L : loadF + (L - loadF) * 0.5f;
        else loadF = Float.NaN;
        int min = minRpm(c);
        int best;
        float floor;
        int s = 0;
        if (!Float.isNaN(loadF)) {
            // com carga: forca pedida = carga x curva de torque do motor na rotacao atual. Mesma
            // potencia numa marcha mais alta = rpm menor e torque maior; a marcha serve se o motor
            // ainda tem folga de torque nela e nao fica abaixo do piso (que sobe com a carga)
            float dem = loadF * torqueCurve(rpm);                    // fracao do torque maximo
            floor = min - 300 + 1400 * loadF;
            best = 0;
            for (int i = kmhPerK.length - 1; i >= 0; i--) {
                float r = (float) (speed * 1000.0 / kmhPerK[i]);
                if (r > 6000) break;
                if (r >= floor && dem * rpm / r <= 0.80f * torqueCurve(r)) { best = i + 1; break; }
            }
            if (best == 0) best = maxPowerGear(speed);           // pedindo tudo: a marcha de mais potencia
            float rb = (float) (speed * 1000.0 / kmhPerK[best - 1]);
            boolean coasting = loadF < 0.15f && accel <= 0.3f;   // tirou o pe: freio motor, nao mexe
            if (!automatic(c) && gear >= 1) {
                if (best > gear && !coasting && rb >= floor + 150 && dem * rpm / rb <= 0.72f * torqueCurve(rb)) s = +1;
                else if (best < gear && (rpm < floor - 250 || (loadF >= 0.85f && rpm < floor) || (dem >= 0.95f * torqueCurve(rpm) && rpm < 3000))) s = -1;
                if (coasting && rpm < 1100 && best < gear) s = -1; // quase morrendo
            }
        } else {
            // sem carga do motor: so pela rotacao (e pela aceleracao vinda da velocidade)
            floor = min + (accel > 2.5f ? 600 : 0);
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
        ideal = best;
        idealRpm = (float) (speed * 1000.0 / kmhPerK[best - 1]);
        // a seta so aparece depois de 1,5 s pedindo a mesma coisa
        if (s != shiftCand) { shiftCand = s; shiftSince = now; }
        shift = s == 0 || now - shiftSince >= 1500 ? s : shift == s ? s : 0;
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

    /** Marcha cujo km/h por 1000 rpm bate com o medido, ou 0 (embreagem/ponto morto). */
    private static int match(double k, Context c) {
        double tol = automatic(c) ? 0.16 : 0.10; // o conversor de torque do automatico patina um pouco
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < kmhPerK.length; i++) {
            double d = Math.abs(Math.log(k / kmhPerK[i]));
            // nao deixa a faixa de uma marcha encostar na vizinha
            double lim = tol;
            if (i > 0) lim = Math.min(lim, Math.log(kmhPerK[i] / kmhPerK[i - 1]) * 0.45);
            if (i < kmhPerK.length - 1) lim = Math.min(lim, Math.log(kmhPerK[i + 1] / kmhPerK[i]) * 0.45);
            if (d <= lim && d < bd) { bd = d; best = i + 1; }
        }
        return best;
    }

    private static boolean fresh() { return System.currentTimeMillis() - lastAt < 6000; }

    /** Valor dos sensores: marcha (0 = N) e marcha ideal. */
    static synchronized float value(Context c, String id) {
        if (!fresh()) return Float.NaN;
        // 9.6: o sensor "Marcha" mostra so o numero da marcha certa (calculo completo: carga, torque,
        // rpm, velocidade); IDEAL ficou como sinonimo para quem ja tinha esse manometro
        if (GEAR.equals(id) || IDEAL.equals(id)) return ideal;
        return Float.NaN;
    }

    /** +1 = subir, -1 = descer, 0 = esta na marcha certa (ou sem dados). */
    static synchronized int shift() { return fresh() ? shift : 0; }
    static synchronized float ideal() { return fresh() ? ideal : Float.NaN; }
    static synchronized float idealRpm() { return fresh() ? idealRpm : Float.NaN; }

    /** Texto da marcha: "1".."6" (0 = "N") ou "--". */
    static String label(float g) {
        if (Float.isNaN(g)) return "--";
        int n = Math.round(g);
        return n <= 0 ? "N" : String.valueOf(n);
    }

    /** Para o celular: shift e rpm na marcha ideal. */
    static synchronized void put(org.json.JSONObject j) throws org.json.JSONException {
        if (!fresh()) return;
        j.put("shift", shift);
        if (!Float.isNaN(ideal)) j.put("ideal", Math.round(ideal));
    }
}
