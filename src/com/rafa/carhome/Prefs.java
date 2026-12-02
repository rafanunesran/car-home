package com.rafa.carhome;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/** Preferencias salvas: manometros, playlists, enderecos, modo do mapa. */
final class Prefs {
    static final String WAZE = "com.waze";
    static final String SPOTIFY = "com.spotify.music";
    static final int MAX_GAUGES = 6;

    static final String MAP_WINDOW = "window";    // Waze em janela no meio (formato livre)
    static final String MAP_OVERLAY = "overlay";  // Waze em tela cheia, barras flutuando por cima
    static final String MAP_OFF = "off";          // so abre o Waze quando tocar

    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences("carhome", Context.MODE_PRIVATE);
    }

    // ------------------------------------------------ manometros

    static final class Gauge {
        static final int ARC = 0, NEEDLE = 1, DIGITAL = 2, BAR = 3;
        String id, name, unit;
        float min, max;
        int style;
        Gauge(String id, String name, String unit, float min, float max) {
            this.id = id; this.name = name; this.unit = unit; this.min = min; this.max = max;
        }
    }

    /** Padrao ate o usuario escolher; o id real e resolvido quando o Torque conecta (ver Bars). */
    static List<Gauge> defaultGauges() {
        List<Gauge> l = new ArrayList<>();
        l.add(new Gauge("?0d", "Veloc.", "km/h", 0, 200));
        l.add(new Gauge("?0c", "RPM", "", 0, 7000));
        l.add(new Gauge("?05", "Motor", "°C", 40, 130));
        l.add(new Gauge("?ff1238", "Bateria", "V", 10, 16));
        return l;
    }

    /** true = conexao direta com o adaptador; false = valores vem do Torque Pro. */
    static boolean direct(Context c) { return get(c).getBoolean("obd_direct", false); }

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
        if (s.isEmpty()) return direct(c) ? defaultDirectGauges() : defaultGauges();
        List<Gauge> l = new ArrayList<>();
        for (String line : s.split("\n")) {
            String[] p = line.split("\t");
            if (p.length < 5) continue;
            try {
                Gauge g = new Gauge(p[0], p[1], p[2], Float.parseFloat(p[3]), Float.parseFloat(p[4]));
                if (p.length > 5) g.style = Integer.parseInt(p[5]);
                l.add(g);
            }
            catch (NumberFormatException ignored) {}
        }
        if (l.isEmpty()) return direct(c) ? defaultDirectGauges() : defaultGauges();
        return l;
    }

    static void saveGauges(Context c, List<Gauge> l) {
        StringBuilder b = new StringBuilder();
        for (Gauge g : l) {
            if (b.length() > 0) b.append('\n');
            b.append(clean(g.id)).append('\t').append(clean(g.name)).append('\t').append(clean(g.unit))
             .append('\t').append(g.min).append('\t').append(g.max).append('\t').append(g.style);
        }
        get(c).edit().putString(gaugesKey(c), b.toString()).apply();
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
    }

    static String mapMode(Context c) { return get(c).getString("map_mode", MAP_WINDOW); }

    private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' '); }
}
