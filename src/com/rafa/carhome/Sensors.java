package com.rafa.carhome;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nomes dos sensores em portugues do Brasil e unidades metricas.
 * O Torque Pro devolve os nomes em ingles (e as vezes em milhas, psi, Fahrenheit);
 * aqui eles viram nomes em portugues e os valores sao convertidos para o sistema metrico.
 */
final class Sensors {
    private Sensors() {}

    // ---------------------------------------------------------------- unidades

    static final int CONV_NONE = 0, CONV_MPH = 1, CONV_F = 2, CONV_PSI = 3, CONV_MILES = 4, CONV_MPG = 5,
        CONV_FEET = 6, CONV_INHG = 7, CONV_LBFT = 8, CONV_HP = 9, CONV_GAL_H = 10, CONV_MPG_UK = 11, CONV_BAR = 12;

    /** {unidade metrica, codigo de conversao} para a unidade que veio do Torque. */
    static Object[] metricUnit(String u) {
        String k = u == null ? "" : u.trim();
        String l = k.toLowerCase(Locale.ROOT).replace(" ", "");
        switch (l) {
            case "mph": return new Object[] {"km/h", CONV_MPH};
            case "°f": case "f": case "degf": return new Object[] {"°C", CONV_F};
            case "psi": return new Object[] {"kPa", CONV_PSI};
            case "bar": return new Object[] {"kPa", CONV_BAR};
            case "miles": case "mi": case "mile": return new Object[] {"km", CONV_MILES};
            case "mpg": case "mpg(us)": return new Object[] {"km/L", CONV_MPG};
            case "mpg(uk)": return new Object[] {"km/L", CONV_MPG_UK};
            case "ft": case "feet": return new Object[] {"m", CONV_FEET};
            case "inhg": return new Object[] {"kPa", CONV_INHG};
            case "ft-lb": case "lb-ft": case "ftlb": case "lbft": return new Object[] {"Nm", CONV_LBFT};
            case "hp": case "bhp": return new Object[] {"cv", CONV_HP};
            case "gal/hr": case "gal/h": case "gph": return new Object[] {"L/h", CONV_GAL_H};
            case "rpm": return new Object[] {"", CONV_NONE};
            case "kph": case "km/h": return new Object[] {"km/h", CONV_NONE};
            case "°c": case "c": case "degc": return new Object[] {"°C", CONV_NONE};
            case "l/hr": case "l/h": case "litres/hr": return new Object[] {"L/h", CONV_NONE};
            case "kpl": case "km/l": return new Object[] {"km/L", CONV_NONE};
            case "l/100km": return new Object[] {"L/100 km", CONV_NONE};
            case "secs": case "sec": case "s": return new Object[] {"s", CONV_NONE};
            case "mins": case "min": return new Object[] {"min", CONV_NONE};
            case "kw": return new Object[] {"kW", CONV_NONE};
            case "volts": case "v": return new Object[] {"V", CONV_NONE};
            case "litres": case "l": return new Object[] {"L", CONV_NONE};
            case "g/s": return new Object[] {"g/s", CONV_NONE};
            case "cc/min": return new Object[] {"mL/min", CONV_NONE};
            default: return new Object[] {k, CONV_NONE};
        }
    }

    static float convert(int conv, float v) {
        if (Float.isNaN(v)) return v;
        switch (conv) {
            case CONV_MPH: case CONV_MILES: return v * 1.609344f;
            case CONV_F: return (v - 32f) * 5f / 9f;
            case CONV_PSI: return v * 6.894757f;
            case CONV_BAR: return v * 100f;
            case CONV_MPG: return v * 0.4251437f;
            case CONV_MPG_UK: return v * 0.3540060f;
            case CONV_FEET: return v * 0.3048f;
            case CONV_INHG: return v * 3.386389f;
            case CONV_LBFT: return v * 1.355818f;
            case CONV_HP: return v * 1.013869f;
            case CONV_GAL_H: return v * 3.785412f;
            default: return v;
        }
    }

    // ---------------------------------------------------------------- nomes do Torque

    /** Nome em ingles (normalizado) -> {nome completo, nome curto}. */
    private static final Map<String, String[]> EN = new HashMap<>();
    private static void t(String en, String pt, String shortPt) { EN.put(norm(en), new String[] {pt, shortPt}); }

    /** IDs proprios do Torque (nao sao PIDs do modo 01). */
    private static final Map<String, String[]> TORQUE_IDS = new HashMap<>();

    static {
        TORQUE_IDS.put("ff1001", new String[] {"Velocidade (GPS)", "Vel. GPS"});
        TORQUE_IDS.put("ff1005", new String[] {"Longitude (GPS)", "Longitude"});
        TORQUE_IDS.put("ff1006", new String[] {"Latitude (GPS)", "Latitude"});
        TORQUE_IDS.put("ff1010", new String[] {"Altitude (GPS)", "Altitude"});
        TORQUE_IDS.put("ff1238", new String[] {"Tensão da bateria (adaptador)", "Bateria"});

        t("Engine RPM", "Rotação do motor", "RPM");
        t("Speed (OBD)", "Velocidade", "Velocidade");
        t("Speed (GPS)", "Velocidade (GPS)", "Vel. GPS");
        t("GPS vs OBD Speed difference", "Diferença de velocidade GPS x painel", "Dif. vel.");
        t("Engine Coolant Temperature", "Temperatura do motor (água)", "Motor");
        t("Intake Air Temperature", "Temperatura do ar de admissão", "Ar admissão");
        t("Ambient air temp", "Temperatura ambiente", "Ambiente");
        t("Engine Oil Temperature", "Temperatura do óleo", "Óleo");
        t("Transmission Temperature(Method 1)", "Temperatura do câmbio", "Câmbio");
        t("Transmission Temperature(Method 2)", "Temperatura do câmbio (2)", "Câmbio");
        t("Voltage (OBD Adapter)", "Tensão da bateria (adaptador)", "Bateria");
        t("Voltage (Control Module)", "Tensão do módulo (ECU)", "Módulo");
        t("Engine Load", "Carga do motor", "Carga");
        t("Engine Load(Absolute)", "Carga absoluta do motor", "Carga abs.");
        t("Throttle Position(Manifold)", "Posição da borboleta", "Borboleta");
        t("Relative Throttle Position", "Posição relativa da borboleta", "Borboleta rel.");
        t("Absolute Throttle Position B", "Posição da borboleta B", "Borboleta B");
        t("Absolute Throttle Position C", "Posição da borboleta C", "Borboleta C");
        t("Commanded Throttle Actuator", "Borboleta comandada", "Borb. cmd.");
        t("Accelerator PedalPosition D", "Posição do acelerador D", "Acelerador");
        t("Accelerator PedalPosition E", "Posição do acelerador E", "Acelerador E");
        t("Accelerator PedalPosition F", "Posição do acelerador F", "Acelerador F");
        t("Relative Accelerator Pedal Position", "Posição relativa do acelerador", "Acelerador");
        t("Intake Manifold Pressure", "Pressão do coletor de admissão", "Coletor");
        t("Barometric pressure (from vehicle)", "Pressão atmosférica", "Pressão atm.");
        t("Barometer (on Android device)", "Barômetro (da central)", "Barômetro");
        t("Turbo Boost & Vacuum Gauge", "Pressão do turbo / vácuo", "Turbo");
        t("Mass Air Flow Rate", "Fluxo de ar do motor (MAF)", "Fluxo de ar");
        t("Timing Advance", "Avanço de ignição", "Avanço");
        t("Fuel Level (From Engine ECU)", "Nível de combustível", "Tanque");
        t("Fuel Remaining (Calculated from vehicle profile)", "Combustível restante", "Restante");
        t("Distance to empty (Estimated)", "Autonomia estimada", "Autonomia");
        t("Fuel pressure", "Pressão de combustível", "Pressão comb.");
        t("Fuel Rail Pressure", "Pressão do tubo de combustível", "Pressão tubo");
        t("Fuel Rail Pressure (relative to manifold vacuum)", "Pressão do tubo de combustível (relativa)", "Pressão tubo");
        t("Ethanol Fuel %", "Percentual de etanol", "Etanol");
        t("Fuel Trim Bank 1 Short Term", "Correção curta de combustível (banco 1)", "Correção curta");
        t("Fuel Trim Bank 1 Long Term", "Correção longa de combustível (banco 1)", "Correção longa");
        t("Fuel Trim Bank 2 Short Term", "Correção curta de combustível (banco 2)", "Correção curta 2");
        t("Fuel Trim Bank 2 Long Term", "Correção longa de combustível (banco 2)", "Correção longa 2");
        t("Fuel flow rate/hour", "Consumo instantâneo (por hora)", "Consumo");
        t("Fuel flow rate/minute", "Consumo instantâneo (por minuto)", "Consumo");
        t("Fuel Rate (direct from ECU)", "Consumo instantâneo (da ECU)", "Consumo");
        t("Kilometers Per Litre(Instant)", "Consumo instantâneo (km/L)", "Consumo");
        t("Kilometers Per Litre(Long Term Average)", "Consumo médio (km/L)", "Média");
        t("Litres Per 100 Kilometer(Instant)", "Consumo instantâneo (L/100 km)", "Consumo");
        t("Litres Per 100 Kilometer(Long Term Average)", "Consumo médio (L/100 km)", "Média");
        t("Miles Per Gallon(Instant)", "Consumo instantâneo (km/L)", "Consumo");
        t("Miles Per Gallon(Long Term Average)", "Consumo médio (km/L)", "Média");
        t("Trip average KPL", "Média da viagem (km/L)", "Média viagem");
        t("Trip average MPG", "Média da viagem (km/L)", "Média viagem");
        t("Trip average Litres/100 KM", "Média da viagem (L/100 km)", "Média viagem");
        t("Trip Distance", "Distância da viagem", "Viagem");
        t("Trip distance (stored in vehicle profile)", "Distância total (perfil do carro)", "Distância");
        t("Fuel used (trip)", "Combustível gasto na viagem", "Gasto");
        t("Fuel cost (trip)", "Custo do combustível na viagem", "Custo");
        t("Cost per mile/km (Instant)", "Custo por km (instantâneo)", "R$/km");
        t("Cost per mile/km (Trip)", "Custo por km (viagem)", "R$/km");
        t("Trip Time(Since journey start)", "Tempo de viagem", "Tempo");
        t("Trip time(whilst moving)", "Tempo em movimento", "Andando");
        t("Trip time(whilst stationary)", "Tempo parado", "Parado");
        t("Average trip speed(whilst moving only)", "Velocidade média (em movimento)", "Vel. média");
        t("Average trip speed(whilst stopped or moving)", "Velocidade média (total)", "Vel. média");
        t("Run time since engine start", "Tempo desde a partida", "Ligado");
        t("Distance travelled with MIL/CEL lit", "Distância com luz de injeção acesa", "Dist. luz");
        t("Distance travelled since codes cleared", "Distância desde que apagou os códigos", "Dist. códigos");
        t("Horsepower (At the wheels)", "Potência nas rodas", "Potência");
        t("Engine kW (At the wheels)", "Potência nas rodas (kW)", "Potência");
        t("Torque", "Torque nas rodas", "Torque");
        t("Actual engine % torque", "Torque real do motor", "Torque");
        t("Drivers demand engine % torque", "Torque pedido pelo motorista", "Torque pedido");
        t("Engine reference torque", "Torque de referência do motor", "Torque ref.");
        t("Acceleration Sensor(Total)", "Aceleração total", "Aceleração");
        t("Acceleration Sensor(X axis)", "Aceleração lateral (eixo X)", "Acel. X");
        t("Acceleration Sensor(Y axis)", "Aceleração (eixo Y)", "Acel. Y");
        t("Acceleration Sensor(Z axis)", "Aceleração vertical (eixo Z)", "Acel. Z");
        t("GPS Altitude", "Altitude (GPS)", "Altitude");
        t("GPS Latitude", "Latitude (GPS)", "Latitude");
        t("GPS Longitude", "Longitude (GPS)", "Longitude");
        t("GPS Accuracy", "Precisão do GPS", "Precisão GPS");
        t("GPS Satellites", "Satélites do GPS", "Satélites");
        t("GPS Bearing", "Direção (GPS)", "Direção");
        t("CO₂ in g/km (Instantaneous)", "CO₂ instantâneo", "CO₂");
        t("CO₂ in g/km (Average)", "CO₂ médio", "CO₂ médio");
        t("Volumetric Efficiency (Calculated)", "Eficiência volumétrica", "Efic. vol.");
        t("Air Fuel Ratio(Measured)", "Mistura ar/combustível (medida)", "Mistura");
        t("Air Fuel Ratio(Commanded)", "Mistura ar/combustível (comandada)", "Mistura cmd.");
        t("Commanded Equivalence Ratio(lambda)", "Lambda comandado", "Lambda");
        t("EGR Commanded", "EGR comandada", "EGR");
        t("EGR Error", "Erro da EGR", "Erro EGR");
        t("Evap System Vapour Pressure", "Pressão de vapor do cânister", "Cânister");
        t("Commanded Evaporative Purge", "Purga do cânister comandada", "Purga");
        t("Hybrid Battery Charge (%)", "Carga da bateria do híbrido", "Híbrido");
        t("Warm-ups since codes cleared", "Aquecimentos desde que apagou os códigos", "Aquecimentos");
        t("Time since trouble codes cleared", "Tempo desde que apagou os códigos", "Tempo códigos");
        t("Time run with MIL on", "Tempo com luz de injeção acesa", "Tempo luz");
        t("0-60mph Time", "Tempo de 0 a 100 km/h", "0-100");
        t("0-100kph Time", "Tempo de 0 a 100 km/h", "0-100");
        t("0-30mph Time", "Tempo de 0 a 50 km/h", "0-50");
        t("80-120kph Time", "Tempo de 80 a 120 km/h", "80-120");
        t("Exhaust Gas Temperature 1", "Temperatura dos gases de escape", "Escape");
        t("Engine Oil Pressure", "Pressão do óleo", "Pressão óleo");
        t("Android device Battery Level", "Bateria da central", "Bateria central");
    }

    private static final Pattern O2_VOLTS = Pattern.compile("o2volts?bank(\\d)sensor(\\d)");
    private static final Pattern O2_WIDE = Pattern.compile("o2sensor(\\d).*(?:widerange|wr).*");
    private static final Pattern CAT = Pattern.compile("catalysttemperature\\(?bank(\\d)sensor(\\d)\\)?");
    private static final Pattern TRIM = Pattern.compile("fueltrimbank(\\d)sensor(\\d)");
    private static final Pattern EGT = Pattern.compile("exhaustgastemp(?:erature)?bank(\\d)sensor(\\d)");

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[\\s_]+", "").trim();
    }

    /** Parte hexadecimal do ID do Torque ("0d,..." -> "0d"). */
    static String torqueHead(String id) {
        if (id == null) return "";
        String h = id.startsWith("?") ? id.substring(1) : id;
        int comma = h.indexOf(',');
        return (comma >= 0 ? h.substring(0, comma) : h).trim().toLowerCase(Locale.ROOT);
    }

    /** PID padrao do modo 01 que corresponde a este ID do Torque, ou null. */
    static ObdDirect.Pid standardPid(String torqueId) {
        String h = torqueHead(torqueId);
        if (h.length() == 4 && h.startsWith("01")) h = h.substring(2);
        if (h.length() != 2) return null;
        return ObdDirect.PIDS.get(h.toUpperCase(Locale.ROOT));
    }

    /**
     * Traduz um sensor do Torque. Retorna {nome completo, nome curto}.
     * Ordem: PID padrao do modo 01 > ID proprio do Torque > nome em ingles conhecido > padroes > o proprio nome.
     */
    static String[] torqueName(String id, String english, String shortEnglish) {
        ObdDirect.Pid p = standardPid(id);
        if (p != null) return new String[] {p.name, p.shortName};
        String[] r = TORQUE_IDS.get(torqueHead(id));
        if (r != null) return r;
        r = translate(english);
        if (r != null) return r;
        r = translate(shortEnglish);
        if (r != null) return r;
        String n = english == null || english.trim().isEmpty() ? shortEnglish : english;
        String sh = shortEnglish == null || shortEnglish.trim().isEmpty() ? n : shortEnglish;
        return new String[] {words(n == null ? "" : n.trim()), words(sh == null ? "" : sh.trim())};
    }

    private static final String[][] WORDS = {
        {"temperature", "temperatura"}, {"temp", "temp."}, {"pressure", "pressão"}, {"engine", "motor"},
        {"speed", "velocidade"}, {"voltage", "tensão"}, {"volts", "tensão"}, {"fuel", "combustível"},
        {"oil", "óleo"}, {"air", "ar"}, {"intake", "admissão"}, {"coolant", "arrefecimento"}, {"trip", "viagem"},
        {"average", "média"}, {"time", "tempo"}, {"distance", "distância"}, {"level", "nível"},
        {"battery", "bateria"}, {"transmission", "câmbio"}, {"gear", "marcha"}, {"boost", "turbo"},
        {"bank", "banco"}, {"rate", "taxa"}, {"flow", "fluxo"}, {"throttle", "borboleta"}, {"position", "posição"},
        {"load", "carga"}, {"exhaust", "escape"}, {"instant", "instantâneo"}, {"total", "total"},
        {"remaining", "restante"}, {"used", "usado"}, {"cost", "custo"}, {"vacuum", "vácuo"}, {"ratio", "razão"},
        {"commanded", "comandado"}, {"actual", "real"}, {"relative", "relativo"}, {"absolute", "absoluto"},
        {"ambient", "ambiente"}, {"cylinder", "cilindro"}, {"injector", "injetor"}, {"knock", "detonação"},
        {"timing", "ponto"}, {"advance", "avanço"}, {"since", "desde"}, {"with", "com"}, {"and", "e"},
    };

    /** Ultimo recurso para nomes desconhecidos: troca palavra por palavra. */
    private static String words(String s) {
        if (s.isEmpty()) return s;
        StringBuilder out = new StringBuilder();
        Matcher m = Pattern.compile("[A-Za-z]+|[^A-Za-z]+").matcher(s);
        while (m.find()) {
            String w = m.group();
            String r = w;
            for (String[] p : WORDS) if (p[0].equalsIgnoreCase(w)) { r = p[1]; break; }
            out.append(r);
        }
        String t = out.toString();
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    /** Traduz pelo nome em ingles; null se nao conhecer. */
    static String[] translate(String english) {
        if (english == null || english.trim().isEmpty()) return null;
        String k = norm(english);
        String[] r = EN.get(k);
        if (r != null) return r;
        Matcher m = O2_VOLTS.matcher(k);
        if (m.matches()) return new String[] {"Sonda lambda banco " + m.group(1) + " sensor " + m.group(2) + " (tensão)", "Sonda " + m.group(1) + "." + m.group(2)};
        m = O2_WIDE.matcher(k);
        if (m.matches()) return new String[] {"Sonda lambda banda larga " + m.group(1), "Sonda larga " + m.group(1)};
        m = CAT.matcher(k);
        if (m.matches()) return new String[] {"Temperatura do catalisador banco " + m.group(1) + " sensor " + m.group(2), "Catalisador " + m.group(1) + "." + m.group(2)};
        m = TRIM.matcher(k);
        if (m.matches()) return new String[] {"Correção de combustível banco " + m.group(1) + " sensor " + m.group(2), "Correção " + m.group(1) + "." + m.group(2)};
        m = EGT.matcher(k);
        if (m.matches()) return new String[] {"Temperatura do escape banco " + m.group(1) + " sensor " + m.group(2), "Escape " + m.group(1) + "." + m.group(2)};
        // nomes curtos que o Torque costuma usar
        switch (k) {
            case "revs": case "rpm": return new String[] {"Rotação do motor", "RPM"};
            case "speed": return new String[] {"Velocidade", "Velocidade"};
            case "coolant": case "coolanttemp": return new String[] {"Temperatura do motor (água)", "Motor"};
            case "volts": case "voltage": case "adaptervoltage": return new String[] {"Tensão da bateria (adaptador)", "Bateria"};
            case "load": return new String[] {"Carga do motor", "Carga"};
            case "throttle": return new String[] {"Posição da borboleta", "Borboleta"};
            case "boost": return new String[] {"Pressão do turbo / vácuo", "Turbo"};
            case "intaketemp": case "iat": return new String[] {"Temperatura do ar de admissão", "Ar admissão"};
            case "fuel": case "fuellevel": return new String[] {"Nível de combustível", "Tanque"};
            case "oiltemp": return new String[] {"Temperatura do óleo", "Óleo"};
            case "maf": return new String[] {"Fluxo de ar do motor (MAF)", "Fluxo de ar"};
            case "map": return new String[] {"Pressão do coletor de admissão", "Coletor"};
            case "timing": return new String[] {"Avanço de ignição", "Avanço"};
            default: return null;
        }
    }

    /**
     * Ajusta um manometro salvo: nome em portugues e unidade metrica.
     * Corrige tambem configuracoes antigas, salvas com nomes em ingles.
     */
    /** Cores padrao de cada sensor (o que e bom e o que e ruim). */
    static void defaultZones(Prefs.Gauge g) {
        String k = g.id;
        if (!Tank.isTank(k) && !ObdDirect.VOLT_ID.equals(k)) {
            ObdDirect.Pid p = ObdDirect.PIDS.containsKey(k) ? ObdDirect.PIDS.get(k) : standardPid(k);
            if ("ff1238".equals(torqueHead(k))) k = ObdDirect.VOLT_ID;
            else if (p != null) k = p.id;
        }
        float n = Float.NaN;
        float[] z; // vermelho abaixo, amarelo abaixo, amarelo acima, vermelho acima
        switch (k) {
            case "0D": z = new float[] {n, n, 110, 130}; break;               // velocidade
            case "0C": z = new float[] {n, n, 5500, 6300}; break;             // rpm
            case "05": z = new float[] {n, n, 102, 110}; break;               // agua do motor
            case "5C": z = new float[] {n, n, 120, 135}; break;               // oleo
            case "0F": z = new float[] {n, n, 55, 70}; break;                 // ar de admissao
            case "RV": case "42": z = new float[] {11.8f, 12.3f, 14.8f, 15.3f}; break; // bateria
            case "2F": z = new float[] {10, 20, n, n}; break;                 // tanque
            case "04": z = new float[] {n, n, 80, 95}; break;                 // carga
            case "06": case "07": case "08": case "09": z = new float[] {-20, -10, 10, 20}; break; // correcoes
            case Tank.AVG: z = new float[] {6, 8, n, n}; break;
            case Tank.INST: z = new float[] {4, 7, n, n}; break;
            case Tank.RANGE: z = new float[] {50, 100, n, n}; break;
            case Tank.LEFT: z = new float[] {5, 10, n, n}; break;
            case Tank.DIST: case Tank.USED: z = new float[] {n, n, n, n}; break;
            default:
                float span = g.max - g.min;
                z = new float[] {n, n, g.min + span * 0.75f, g.min + span * 0.9f};
        }
        g.redLow = z[0]; g.yellowLow = z[1]; g.yellowHigh = z[2]; g.redHigh = z[3];
        g.zonesSet = true;
    }

    static void localize(Prefs.Gauge g, boolean direct) {
        if (Tank.isTank(g.id)) {
            ObdDirect.Pid t = Tank.sensor(g.id);
            if (t != null) { g.name = t.shortName; g.unit = t.unit; }
            return;
        }
        if (direct) {
            ObdDirect.Pid p = ObdDirect.PIDS.get(g.id);
            if (p != null) { g.name = p.shortName; g.unit = p.unit; }
            return;
        }
        String[] n = torqueName(g.id, g.name, g.name);
        if (n != null && n[1] != null && !n[1].isEmpty()) g.name = n[1];
        ObdDirect.Pid p = standardPid(g.id);
        if (g.conv == CONV_NONE) {
            Object[] mu = metricUnit(g.unit);
            int conv = (Integer) mu[1];
            if (conv != CONV_NONE) {
                g.conv = conv;
                g.min = Math.round(convert(conv, g.min));
                g.max = Math.round(convert(conv, g.max));
            }
            g.unit = (String) mu[0];
        }
        if (p != null && g.conv == CONV_NONE) g.unit = p.unit;
    }
}
