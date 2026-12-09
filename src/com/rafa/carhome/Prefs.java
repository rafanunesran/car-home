package com.rafa.carhome;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/** Preferencias salvas: manometros, playlists, enderecos, modo do mapa. */
final class Prefs {
    static final String WAZE = "com.waze";
    static final String SPOTIFY = "com.spotify.music";
    static final int MAX_GAUGES = 8;

    static final String MAP_WINDOW = "window";    // Waze em janela no meio (formato livre)
    static final String MAP_OVERLAY = "overlay";  // Waze em tela cheia, barras flutuando por cima
    static final String MAP_OFF = "off";          // so abre o Waze quando tocar

    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences("carhome", Context.MODE_PRIVATE);
    }

    // ------------------------------------------------ manometros

    static final class Gauge {
        static final int ARC = 0, NEEDLE = 1, DIGITAL = 2, BAR = 3,
            LED = 4, NEON = 5, HALF = 6, COLUMN = 7, TILE = 8, SPARK = 9, RULER = 10, LCD = 11, TILE_FILL = 12, TILE_FILL_V = 13;
        static final int STYLES = 14;
        String id, name, unit;
        float min, max;
        int style;
        int conv; // conversao para o sistema metrico (Sensors.CONV_*)
        static final int FMT_AUTO = 0, FMT_INT = 1, FMT_1 = 2, FMT_2 = 3, FMT_PCT = 4, FMT_FUEL = 5;
        int fmt; // formato do numero
        /** Faixas de cor por valor (NaN = nao usa): vermelho/amarelo abaixo de, amarelo/vermelho acima de. */
        float redLow = Float.NaN, yellowLow = Float.NaN, yellowHigh = Float.NaN, redHigh = Float.NaN;
        boolean zonesSet;
        Gauge(String id, String name, String unit, float min, float max) {
            this.id = id; this.name = name; this.unit = unit; this.min = min; this.max = max;
        }

        boolean hasZones() {
            return !Float.isNaN(redLow) || !Float.isNaN(yellowLow) || !Float.isNaN(yellowHigh) || !Float.isNaN(redHigh);
        }

        /** -1 sem cores definidas, 0 bom (verde), 1 atencao (amarelo), 2 ruim (vermelho). */
        int zone(float v) {
            if (!hasZones()) return -1;
            if ((!Float.isNaN(redLow) && v <= redLow) || (!Float.isNaN(redHigh) && v >= redHigh)) return 2;
            if ((!Float.isNaN(yellowLow) && v <= yellowLow) || (!Float.isNaN(yellowHigh) && v >= yellowHigh)) return 1;
            return 0;
        }
    }

    /** Padrao ate o usuario escolher; o id real e resolvido quando o Torque conecta (ver Bars). */
    static List<Gauge> defaultGauges() {
        List<Gauge> l = new ArrayList<>();
        l.add(new Gauge("?0d", "Velocidade", "km/h", 0, 200));
        l.add(new Gauge("?0c", "RPM", "", 0, 7000));
        l.add(new Gauge("?05", "Motor", "°C", 40, 130));
        l.add(new Gauge("?ff1238", "Bateria", "V", 10, 16));
        return l;
    }

    /** true = conexao direta com o adaptador; false = valores vem do Torque Pro. */
    static boolean direct(Context c) { return directAvailable() && get(c).getBoolean("obd_direct", false); }

    /** 7.4: o app nao declara mais BLUETOOTH_CONNECT (o pedido desconfigurava a acessibilidade da ADAK).
     *  Sem ela, no Android 12+ a conexao direta ELM327 nao funciona: fica sempre no Torque Pro. */
    static boolean directAvailable() { return android.os.Build.VERSION.SDK_INT < 31; }

    private static String gaugesKey(Context c) { return direct(c) ? "gauges_direct" : "gauges"; }

    static List<Gauge> defaultDirectGauges() {
        List<Gauge> l = new ArrayList<>();
        for (String id : new String[] {"0D", "0C", "05", ObdDirect.VOLT_ID}) {
            ObdDirect.Pid p = ObdDirect.PIDS.get(id);
            l.add(new Gauge(p.id, p.shortName, p.unit, p.min, p.max));
        }
        return l;
    }

    static List<Gauge> gauges(Context c) {
        String s = get(c).getString(gaugesKey(c), "");
        if (s.isEmpty()) return withZones(direct(c) ? defaultDirectGauges() : defaultGauges());
        List<Gauge> l = new ArrayList<>();
        for (String line : s.split("\n")) {
            String[] p = line.split("\t");
            if (p.length < 5) continue;
            try {
                Gauge g = new Gauge(p[0], p[1], p[2], Float.parseFloat(p[3]), Float.parseFloat(p[4]));
                if (p.length > 5) g.style = Integer.parseInt(p[5]);
                if (p.length > 6) g.conv = Integer.parseInt(p[6]);
                if (p.length > 7) g.fmt = Integer.parseInt(p[7]);
                if (p.length > 11) {
                    g.redLow = Float.parseFloat(p[8]); g.yellowLow = Float.parseFloat(p[9]);
                    g.yellowHigh = Float.parseFloat(p[10]); g.redHigh = Float.parseFloat(p[11]);
                    g.zonesSet = true;
                }
                Sensors.localize(g, direct(c));
                if (!g.zonesSet) Sensors.defaultZones(g);
                l.add(g);
            }
            catch (NumberFormatException ignored) {}
        }
        if (l.isEmpty()) return withZones(direct(c) ? defaultDirectGauges() : defaultGauges());
        return l;
    }

    private static List<Gauge> withZones(List<Gauge> l) {
        for (Gauge g : l) Sensors.defaultZones(g);
        return l;
    }

    static void saveGauges(Context c, List<Gauge> l) {
        StringBuilder b = new StringBuilder();
        for (Gauge g : l) {
            if (!g.zonesSet) Sensors.defaultZones(g);
            if (b.length() > 0) b.append('\n');
            b.append(clean(g.id)).append('\t').append(clean(g.name)).append('\t').append(clean(g.unit))
             .append('\t').append(g.min).append('\t').append(g.max).append('\t').append(g.style).append('\t').append(g.conv)
             .append('\t').append(g.fmt).append('\t').append(g.redLow).append('\t').append(g.yellowLow)
             .append('\t').append(g.yellowHigh).append('\t').append(g.redHigh);
        }
        get(c).edit().putString(gaugesKey(c), b.toString()).apply();
        Remote.get(c).infoChanged();
    }

    /** Sensor sugerido ao aumentar a quantidade de manometros (o primeiro que ainda nao esta na tela). */
    static Gauge suggestion(Context c, List<Gauge> current) {
        boolean d = direct(c);
        String[] order = {"0D", "0C", "05", ObdDirect.VOLT_ID, "11", "0F", "04", "0B", "2F", "0E", "10", "46"};
        for (String id : order) {
            String gid = d ? id : (ObdDirect.VOLT_ID.equals(id) ? "?ff1238" : "?" + id.toLowerCase(java.util.Locale.ROOT));
            boolean used = false;
            for (Gauge g : current) {
                if (g.id.equals(gid) || (!d && Sensors.torqueHead(g.id).equals(Sensors.torqueHead(gid)))) used = true;
                ObdDirect.Pid sp = d ? null : Sensors.standardPid(g.id);
                if (sp != null && sp.id.equals(id)) used = true;
            }
            if (used) continue;
            ObdDirect.Pid p = ObdDirect.PIDS.get(id);
            Gauge g = new Gauge(gid, p.shortName, p.unit, p.min, p.max);
            if (!current.isEmpty()) g.style = current.get(current.size() - 1).style;
            return g;
        }
        return null;
    }

    // ------------------------------------------------ disposicao da faixa de cima

    static final int LAYOUT_ROW = 0;    // todos lado a lado
    static final int LAYOUT_HERO = 1;   // um manometro em destaque no centro (largura dobrada)
    static final int LAYOUT_TWO = 2;    // duas linhas

    static int gaugeLayout(Context c) { return get(c).getInt("gauge_layout", LAYOUT_ROW); }
    static void setGaugeLayout(Context c, int l) { get(c).edit().putInt("gauge_layout", l).apply(); Remote.get(c).infoChanged(); }

    /** Posicao (na lista atual) do manometro em destaque no centro; guardado pelo sensor, nao pela posicao. */
    static int heroIndex(Context c, List<Gauge> l) {
        String id = get(c).getString(direct(c) ? "gauge_hero_direct" : "gauge_hero", "");
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return i;
        return 0;
    }
    static void setHero(Context c, Gauge g) {
        get(c).edit().putString(direct(c) ? "gauge_hero_direct" : "gauge_hero", g.id).apply();
        Remote.get(c).infoChanged();
    }

    static void resetGauges(Context c) { get(c).edit().remove(gaugesKey(c)).apply(); }

    // ------------------------------------------------ playlists

    /** Cada item: {nome, uri spotify:...}. */
    static List<String[]> playlists(Context c) {
        List<String[]> l = new ArrayList<>();
        String s = get(c).getString("playlists", "");
        if (s.isEmpty()) return l;
        for (String line : s.split("\n")) {
            String[] p = line.split("\t");
            if (p.length == 2) l.add(p);
        }
        return l;
    }

    static void savePlaylists(Context c, List<String[]> l) {
        StringBuilder b = new StringBuilder();
        for (String[] p : l) {
            if (b.length() > 0) b.append('\n');
            b.append(clean(p[0])).append('\t').append(clean(p[1]));
        }
        get(c).edit().putString("playlists", b.toString()).apply();
        Remote.get(c).infoChanged();
    }

    static String mapMode(Context c) { return get(c).getString("map_mode", MAP_WINDOW); }

    private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' '); }
}
