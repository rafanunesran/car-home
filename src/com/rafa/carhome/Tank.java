package com.rafa.carhome;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Computador de bordo do tanque: a partir do "Tanque cheio", soma a distancia (velocidade) e o
 * combustivel gasto (vazao calculada pelo OBD2) para mostrar consumo medio, restante e autonomia.
 *
 * Vazao de combustivel, na ordem: PID 5E (L/h, poucos carros tem); fluxo de ar MAF (PID 10);
 * ou pressao do coletor + temperatura do ar + rotacao (PIDs 0B, 0F, 0C) com a cilindrada.
 * Para o flex: gasolina (E27) ou etanol, ou o PID 52 (percentual de etanol) quando existir.
 * Ao informar os litros que entraram no proximo tanque cheio, o fator de correcao se ajusta sozinho.
 */
final class Tank {
    private Tank() {}

    static final String AVG = "TK_AVG", RANGE = "TK_RANGE", LEFT = "TK_LEFT", DIST = "TK_DIST", USED = "TK_USED", INST = "TK_INST";
    static final float DEFAULT_CAPACITY = 52f;     // Nissan Tiida 2012
    static final float DEFAULT_DISPLACEMENT = 1.8f; // motor 1.8 flex
    static final int GASOLINA = 0, ETANOL = 1;
    /** PIDs (modo 01) que o calculo precisa ler. */
    static final String[] INPUTS = {"0D", "5E", "10", "0B", "0F", "0C", "52"};

    /** Sensores calculados, para as listas de escolha dos manometros. */
    static List<ObdDirect.Pid> sensors() {
        List<ObdDirect.Pid> l = new ArrayList<>();
        l.add(new ObdDirect.Pid(AVG, "Consumo médio do tanque", "Média tanque", "km/L", 0, 20));
        l.add(new ObdDirect.Pid(RANGE, "Autonomia estimada (tanque)", "Autonomia", "km", 0, 700));
        l.add(new ObdDirect.Pid(LEFT, "Combustível restante (tanque)", "Restante", "L", 0, DEFAULT_CAPACITY));
        l.add(new ObdDirect.Pid(INST, "Consumo instantâneo", "Consumo", "km/L", 0, 30));
        l.add(new ObdDirect.Pid(DIST, "Distância desde o tanque cheio", "Rodado", "km", 0, 700));
        l.add(new ObdDirect.Pid(USED, "Combustível gasto desde o tanque cheio", "Gasto", "L", 0, DEFAULT_CAPACITY));
        // 9.4: marcha engatada e marcha ideal (calculadas por velocidade e rotacao, ver Gear)
        l.add(new ObdDirect.Pid(Gear.GEAR, "Orientação de marcha (seta ▲ ▼ quando vale trocar)", "Marcha", "", 0, 6));
        l.add(new ObdDirect.Pid(Gear.IDEAL, "Marcha ideal (economia)", "Ideal", "", 0, 6));
        return l;
    }

    static boolean isTank(String id) { return id != null && id.startsWith("TK_"); }

    static ObdDirect.Pid sensor(String id) {
        for (ObdDirect.Pid p : sensors()) if (p.id.equals(id)) return p;
        return null;
    }

    // ---------------------------------------------------------------- estado

    private static boolean loaded;
    private static double km, liters;
    /**
     * Trecho usado na media: nao zera ao encher o tanque (7.7). Desde a 9.3 e uma janela movel por
     * distancia: a cada km rodado o que ja estava somado perde peso (e^-km/AVG_WINDOW_KM), para a
     * media acompanhar o consumo dos ultimos ~50 km em vez de arrastar milhares de km antigos.
     */
    private static double avgKm, avgL;
    /** Constante da janela movel da media (km): ~86% do peso fica nos ultimos 2x esse valor. */
    static final double AVG_WINDOW_KM = 25;
    /** Litros do tanque que vieram do calculo proprio (MAF/MAP x fator), e nao da vazao do Torque. */
    private static double ownL;
    /** Versao do calculo de consumo; ao subir, a media recomeca do zero (o restante do tanque fica). */
    private static final int CALC_VERSION = 4;
    /** true quando a ultima vazao veio do calculo proprio (com o fator de correcao). */
    private static boolean rateOwn;
    private static long lastSample, lastSave;
    private static float instKmL = Float.NaN, lastRate = Float.NaN, lastSpeed = Float.NaN, lastFlow = Float.NaN;

    private static SharedPreferences sp(Context c) { return Prefs.get(c); }

    private static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        km = sp(c).getFloat("tank_km", 0);
        liters = sp(c).getFloat("tank_l", 0);
        int v = sp(c).getInt("tank_calc_v", 1);
        if (v < 2) {
            // media antiga foi feita com o calculo errado: descarta e recomeca agora com o do Torque
            sp(c).edit().putFloat("tank_avg_km", 0).putFloat("tank_avg_l", 0)
                .remove("tank_prev_avg").remove("tank_tot_km").remove("tank_tot_l").apply();
        }
        if (v < 3) {
            // 7.6: o "Enchi o tanque" ajustava o fator comparando a bomba com litros que vinham do Torque
            // (que nao usa o fator) e de antes da 7.2; o fator ficava alto demais e inflava o gasto.
            // Volta o fator para 100% e recomeca a media deste tanque (a do tanque anterior segura o mostrador).
            sp(c).edit().putFloat("tank_factor", 1f).putFloat("tank_avg_km", 0).putFloat("tank_avg_l", 0)
                .putFloat("tank_own_l", 0).apply();
        }
        if (v < 4) {
            // 9.3: a media somava tudo desde a 7.6 (milhares de km) e levava ~200 km para mexer.
            // Encolhe o acumulado para o tamanho da janela, mantendo o mesmo valor de media.
            float k0 = sp(c).getFloat("tank_avg_km", 0), l0 = sp(c).getFloat("tank_avg_l", 0);
            if (k0 > AVG_WINDOW_KM) {
                double s = AVG_WINDOW_KM / k0;
                sp(c).edit().putFloat("tank_avg_km", (float) (k0 * s)).putFloat("tank_avg_l", (float) (l0 * s)).apply();
            }
        }
        if (v < CALC_VERSION) sp(c).edit().putInt("tank_calc_v", CALC_VERSION).apply();
        ownL = sp(c).getFloat("tank_own_l", 0);
        avgKm = sp(c).getFloat("tank_avg_km", (float) km);
        avgL = sp(c).getFloat("tank_avg_l", (float) liters);
    }

    private static synchronized void save(Context c) {
        lastSave = System.currentTimeMillis();
        sp(c).edit().putFloat("tank_km", (float) km).putFloat("tank_l", (float) liters)
            .putFloat("tank_avg_km", (float) avgKm).putFloat("tank_avg_l", (float) avgL)
            .putFloat("tank_own_l", (float) ownL).apply();
    }

    static boolean active(Context c) { return sp(c).getLong("tank_time", 0) > 0; }
    static long fillTime(Context c) { return sp(c).getLong("tank_time", 0); }
    static float capacity(Context c) { return sp(c).getFloat("tank_cap", DEFAULT_CAPACITY); }
    static float displacement(Context c) { return sp(c).getFloat("engine_l", DEFAULT_DISPLACEMENT); }
    static int fuel(Context c) { return sp(c).getInt("tank_fuel", GASOLINA); }
    static float factor(Context c) { return sp(c).getFloat("tank_factor", 1f); }

    static void setCapacity(Context c, float l) { sp(c).edit().putFloat("tank_cap", l).apply(); }
    static void setDisplacement(Context c, float l) { sp(c).edit().putFloat("engine_l", l).apply(); }

    static synchronized double km(Context c) { load(c); return km; }
    static synchronized double liters(Context c) { load(c); return liters; }

    /**
     * Marca o tanque cheio. filledLiters = litros que entraram (ou NaN): se o tanque anterior foi
     * marcado, compara com o que o app calculou e ajusta o fator de correcao.
     */
    static synchronized String markFull(Context c, int fuelType, float filledLiters) {
        load(c);
        String note = "";
        // o fator so corrige o calculo proprio: so aprende quando quase todo o tanque veio dele
        // (com o Torque a vazao e a dele, sem fator; comparar com ela estragava o fator)
        double tqL = liters - ownL;
        if (!Float.isNaN(filledLiters) && filledLiters > 0 && active(c) && ownL > 3 && ownL >= 0.9 * liters && filledLiters > tqL) {
            float f = factor(c) * (float) ((filledLiters - tqL) / ownL);
            f = Math.max(0.5f, Math.min(2f, f));
            sp(c).edit().putFloat("tank_factor", f).apply();
            note = String.format(java.util.Locale.ROOT, "Correção ajustada: o app calculou %.1f L e entraram %.1f L.",
                liters, filledLiters).replace('.', ',');
        }
        // 7.7: a media NAO zera ao encher; continua somando, como a media longa do Torque Pro
        km = 0;
        liters = 0;
        ownL = 0;
        lastSample = 0;
        lastSpeed = lastFlow = Float.NaN;
        sp(c).edit().putLong("tank_time", System.currentTimeMillis()).putInt("tank_fuel", fuelType).apply();
        save(c);
        return note;
    }

    // ---------------------------------------------------------------- calculo

    /** Vazao de combustivel em L/h a partir dos PIDs lidos, ou NaN. */
    static float fuelRate(Context c, Map<String, Float> v) {
        // o proprio calculo do Torque Pro (sensor "Fuel flow rate/hour"), o mesmo que ele usa na media dele
        rateOwn = false;
        float tq = get(v, TORQUE_RATE);
        if (!Float.isNaN(tq) && tq >= 0) return tq;
        float r = get(v, "5E");
        if (!Float.isNaN(r)) return r;
        rateOwn = true;
        float maf = get(v, "10");
        if (Float.isNaN(maf)) {
            float map = get(v, "0B"), iat = get(v, "0F"), rpm = get(v, "0C");
            if (Float.isNaN(map) || Float.isNaN(iat) || Float.isNaN(rpm)) return Float.NaN;
            // ar admitido (g/s) = rpm/120 * densidade do ar no coletor * cilindrada * eficiencia volumetrica
            double rho = map * 1000.0 / (287.05 * (iat + 273.15)); // kg/m3
            maf = (float) (rpm / 120.0 * rho * displacement(c) / 1000.0 * 0.85 * 1000.0);
        }
        float eth = get(v, "52");
        float e = !Float.isNaN(eth) ? Math.max(0, Math.min(100, eth)) / 100f : (fuel(c) == ETANOL ? 1f : 0.27f);
        // gasolina pura: AFR 14,7 e 745 g/L; etanol hidratado: AFR 8,7 e 809 g/L
        float afr = 14.7f + (8.7f - 14.7f) * e, dens = 745f + (809f - 745f) * e;
        return maf * 3600f / (afr * dens) * factor(c);
    }

    /** Vazao de combustivel ja calculada pelo Torque Pro (L/h), quando os dados vem dele. */
    static final String TORQUE_RATE = "TQ_RATE";

    private static float get(Map<String, Float> v, String k) {
        Float f = v.get(k);
        return f == null ? Float.NaN : f;
    }

    /** Chamado a cada leitura; soma distancia e combustivel desde a ultima amostra (de qualquer tela). */
    static synchronized void feed(Context c, Map<String, Float> v) {
        load(c);
        long now = System.currentTimeMillis();
        float speed = get(v, "0D");
        Gear.feed(c, speed, get(v, "0C"), get(v, "04"));
        float rate = fuelRate(c, v);
        lastRate = rate;
        Manut.feedSpeed(c, speed);
        instKmL = !Float.isNaN(speed) && !Float.isNaN(rate) && rate > 0.05f && speed > 3 ? Math.min(99, speed / rate) : Float.NaN;
        // sem velocidade ou sem vazao nao soma nada: somar so os km (sem o combustivel do trecho)
        // inflava a media; o Torque tambem so conta o trecho em que tem os dois
        if (!active(c) || Float.isNaN(speed) || Float.isNaN(rate)) { lastSample = 0; lastSpeed = lastFlow = Float.NaN; return; }
        if (lastSample > 0) {
            long dt = now - lastSample;
            if (dt > 0 && dt < 15000) { // sem leitura por mais tempo: nao inventa o trecho
                double h = dt / 3600000.0;
                // trapezio: media entre a leitura anterior e a atual, como num computador de bordo
                float vs = Float.isNaN(lastSpeed) ? speed : (speed + lastSpeed) / 2f;
                float rt = Float.isNaN(lastFlow) ? rate : (rate + lastFlow) / 2f;
                km += vs * h;
                liters += rt * h;
                double dk = vs * h;
                avgKm += dk;
                avgL += rt * h;
                // janela movel (9.3): o passado perde peso conforme o carro anda (parado nao esquece)
                double keep = Math.exp(-dk / AVG_WINDOW_KM);
                avgKm *= keep;
                avgL *= keep;
                if (rateOwn) ownL += rt * h;
            }
        }
        lastSpeed = speed;
        lastFlow = rate;
        lastSample = now;
        if (now - lastSave > 10000) save(c);
    }

    /** Valor de um sensor calculado (TK_*). */
    static synchronized float value(Context c, String id) {
        if (Gear.isGear(id)) return Gear.value(c, id);
        load(c);
        boolean act = active(c);
        float avg = act ? average(c) : Float.NaN;
        float left = act ? Math.max(0, capacity(c) - (float) liters) : Float.NaN;
        switch (id) {
            case AVG: return avg;
            case LEFT: return left;
            case RANGE: return Float.isNaN(avg) ? Float.NaN : left * avg;
            case DIST: return act ? (float) km : Float.NaN;
            case USED: return act ? (float) liters : Float.NaN;
            case INST: return instKmL;
            default: return Float.NaN;
        }
    }

    /**
     * Media continua (7.7), sem zerar no "Enchi o tanque": km / litros da janela movel (9.3), que
     * pesa os ultimos ~50 km. Aparece a partir de 1 km.
     */
    private static float average(Context c) {
        return avgL > 0.05 && avgKm > 1 ? (float) (avgKm / avgL) : Float.NaN;
    }

    static float lastRate() { return lastRate; }
}
