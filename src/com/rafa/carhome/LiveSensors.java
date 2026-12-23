package com.rafa.carhome;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 9.0: todos os sensores do carro medindo o tempo inteiro (nao so os dos manometros).
 * Torque Pro: pede ao Torque o valor de todos os PIDs que ele conhece, a cada 3 s (1 s com a pagina aberta).
 * Conexao direta: o laco do ObdDirect le, entre um giro e outro dos manometros, mais um sensor suportado
 * (4 com a pagina aberta), em rodizio. Os ultimos valores ficam guardados (arquivo) e vao para o celular.
 * A pagina e o site /central/sensores.html (menu ⚙ > Manometros e OBD2 > Todos os sensores ao vivo).
 */
final class LiveSensors {
    private LiveSensors() {}

    static final class Item {
        final String id, name, shortName, unit, group; // group: tank, std, other
        final int conv, rank;
        final float min, max;
        float v = Float.NaN, lo = Float.NaN, hi = Float.NaN;
        long at;
        boolean seen; // ja deu leitura (no Torque: diferente de 0, que e o que ele devolve para o que o carro nao tem)
        Item(String id, String name, String shortName, String unit, int conv, float min, float max, String group, int rank) {
            this.id = id; this.name = name; this.shortName = shortName; this.unit = unit; this.conv = conv;
            this.min = min; this.max = max; this.group = group; this.rank = rank;
        }
    }

    private static final Object LOCK = new Object();
    private static List<Item> items = new ArrayList<>();
    private static boolean direct;
    private static long catalogAt, nextTick, savedAt;
    private static boolean loaded;
    /** Ultima vez que a pagina pediu os valores: com ela aberta, mede mais rapido. */
    static volatile long pageAskAt;
    private static int rr; // rodizio da conexao direta
    private static final int TQ_GROUP = 3;
    private static int tqRr; // rodizio do Torque com a marcha na tela

    static boolean enabled(Context c) { return Prefs.get(c).getBoolean("live_all", true); }
    static boolean pageOpen() { return System.currentTimeMillis() - pageAskAt < 5000; }

    // ---------------------------------------------------------------- Torque Pro

    /** Chamado pela leitura dos manometros (thread de fundo), a cada 1 s, com o Torque ligado ao carro. */
    static void torqueTick(Context c, TorqueClient t) {
        long now = System.currentTimeMillis();
        boolean page = pageOpen();
        if (!page && !enabled(c)) return;
        if (now < nextTick) return;
        nextTick = now + (page ? 900 : 3000);
        load(c);
        List<Item> list;
        synchronized (LOCK) {
            if (direct || items.size() <= Tank.sensors().size() || now - catalogAt > 10 * 60000L) {
                List<Item> cat = torqueCatalog(c, t);
                if (cat != null) { merge(cat, false); catalogAt = now; }
            }
            list = new ArrayList<>(items);
        }
        List<String> ids = new ArrayList<>();
        List<Item> its = new ArrayList<>();
        for (Item it : list) if (!"tank".equals(it.group)) { ids.add(it.id); its.add(it); }
        // 10.5: cada sensor pedido entra na fila do Torque, e o adaptador le um por vez: pedindo todos,
        // velocidade e rotacao demoravam segundos para renovar e a marcha atrasava. Com a marcha na tela
        // (e esta pagina fechada) os outros vao em rodizio, poucos por vez.
        if (!page && Gear.wanted(c)) {
            List<Item> seen = new ArrayList<>();
            for (Item it : its) if (it.seen) seen.add(it);
            if (!seen.isEmpty()) {
                ids.clear();
                its.clear();
                // cada grupo e pedido duas vezes: a primeira poe na fila, a segunda pega o valor novo
                int start = tqRr / 2 * TQ_GROUP % seen.size();
                boolean fresh = tqRr % 2 == 1;
                tqRr = (tqRr + 1) % 100000;
                for (int k = 0; k < Math.min(TQ_GROUP, seen.size()); k++) {
                    Item it = seen.get((start + k) % seen.size());
                    ids.add(it.id);
                    its.add(it);
                }
                nextTick = now + 1500;
                if (!fresh) {
                    t.values(ids.toArray(new String[0]));
                    return;
                }
            }
        }
        float[] v = ids.isEmpty() ? null : t.values(ids.toArray(new String[0]));
        synchronized (LOCK) {
            if (v != null) {
                for (int i = 0; i < its.size() && i < v.length; i++) {
                    float raw = v[i];
                    if (Float.isNaN(raw) || Float.isInfinite(raw)) continue;
                    Item it = its.get(i);
                    if (raw != 0) it.seen = true;
                    if (!it.seen) continue; // 0 desde sempre: o carro provavelmente nao tem
                    put(it, Sensors.convert(it.conv, raw), now);
                }
            }
            tank(c, now);
        }
        saveMaybe(c, now);
    }

    /** Todos os sensores do Torque, traduzidos e em unidades metricas (null se o Torque nao respondeu). */
    private static List<Item> torqueCatalog(Context c, TorqueClient t) {
        String[] ids = t.listAllPids();
        String[] info = ids == null ? null : t.pidInformation(ids);
        if (ids == null || info == null || info.length != ids.length || ids.length == 0) return null;
        List<String> order = new ArrayList<>(ObdDirect.PIDS.keySet());
        List<Item> out = new ArrayList<>();
        for (int k = 0; k < ids.length; k++) {
            String[] f = info[k] == null ? new String[0] : info[k].split(",");
            if (f.length < 5) continue;
            String[] pt = Sensors.torqueName(ids[k], f[0].trim(), f[1].trim());
            Object[] mu = Sensors.metricUnit(f[2].trim());
            int conv = (Integer) mu[1];
            float max = parse(f[3], 100), min = parse(f[4], 0);
            if (max <= min) { min = 0; max = 100; }
            ObdDirect.Pid sp = Sensors.standardPid(ids[k]);
            int r = sp != null ? order.indexOf(sp.id) : "ff1238".equals(Sensors.torqueHead(ids[k])) ? order.indexOf(ObdDirect.VOLT_ID) : -1;
            boolean std = r >= 0;
            if (sp != null && conv == Sensors.CONV_NONE) {
                out.add(new Item(ids[k], sp.name, sp.shortName, sp.unit, conv, sp.min, sp.max, "std", r));
            } else {
                out.add(new Item(ids[k], pt[0], pt[1], (String) mu[0], conv,
                    Math.round(Sensors.convert(conv, min)), Math.round(Sensors.convert(conv, max)), std ? "std" : "other", std ? r : 10000));
            }
        }
        return sorted(c, out);
    }

    // ---------------------------------------------------------------- conexao direta

    /** Chamado pela leitura dos manometros (thread de fundo) na conexao direta: copia os valores lidos pelo ObdDirect. */
    static void directTick(Context c, ObdDirect o) {
        long now = System.currentTimeMillis();
        boolean page = pageOpen();
        if (!page && !enabled(c)) return;
        if (now < nextTick) return;
        nextTick = now + (page ? 500 : 2000);
        load(c);
        synchronized (LOCK) {
            if (!direct || (o.isSupportedKnown() && items.size() <= Tank.sensors().size())) {
                List<Item> cat = new ArrayList<>();
                int r = 0;
                for (ObdDirect.Pid p : o.isSupportedKnown() ? o.supportedPids() : new ArrayList<ObdDirect.Pid>()) {
                    cat.add(new Item(p.id, p.name, p.shortName, p.unit, Sensors.CONV_NONE, p.min, p.max, "std", r++));
                }
                if (!cat.isEmpty() || !direct) merge(sorted(c, cat), true);
            }
            for (Item it : items) {
                if ("tank".equals(it.group)) continue;
                float v = o.value(it.id);
                if (!Float.isNaN(v) && !Float.isInfinite(v)) { it.seen = true; put(it, v, now); }
            }
            tank(c, now);
        }
        saveMaybe(c, now);
    }

    /** Laco do ObdDirect: quais sensores extras ler nesta volta (rodizio), fora os dos manometros. */
    static List<String> directExtras(Context c, ObdDirect o, List<Prefs.Gauge> gs) {
        List<String> out = new ArrayList<>();
        boolean page = pageOpen();
        if (!page && !enabled(c)) return out;
        if (!o.isSupportedKnown()) return out;
        List<ObdDirect.Pid> sup = o.supportedPids();
        if (sup.isEmpty()) return out;
        int want = page ? 4 : 1;
        for (int k = 0; k < sup.size() && out.size() < want; k++) {
            String id = sup.get((rr + k) % sup.size()).id;
            boolean inGauges = false;
            for (Prefs.Gauge g : gs) if (g.id.equals(id)) { inGauges = true; break; }
            if (!inGauges && !out.contains(id)) out.add(id);
        }
        rr = (rr + Math.max(1, want)) % sup.size();
        return out;
    }

    // ---------------------------------------------------------------- comum

    private static void put(Item it, float v, long now) {
        it.v = v;
        it.at = now;
        if (Float.isNaN(it.lo) || v < it.lo) it.lo = v;
        if (Float.isNaN(it.hi) || v > it.hi) it.hi = v;
    }

    /** Sensores calculados do tanque (consumo medio, autonomia...). */
    private static void tank(Context c, long now) {
        boolean act = Tank.active(c);
        for (Item it : items) {
            if (!"tank".equals(it.group)) continue;
            if (!act && !Gear.isGear(it.id)) continue; // a marcha nao depende do tanque
            float v = Tank.value(c, it.id);
            if (!Float.isNaN(v) && !Float.isInfinite(v)) { it.seen = true; it.v = v; it.at = now; }
        }
    }

    /** Troca a lista guardando os ultimos valores dos sensores que continuam nela. */
    private static void merge(List<Item> fresh, boolean isDirect) {
        Map<String, Item> old = new HashMap<>();
        for (Item it : items) old.put(it.id, it);
        List<Item> n = new ArrayList<>();
        for (Item it : fresh) {
            Item o = old.get(it.id);
            if (o != null) { it.v = o.v; it.lo = o.lo; it.hi = o.hi; it.at = o.at; it.seen = o.seen; }
            n.add(it);
        }
        items = n;
        direct = isDirect;
    }

    /** Tanque primeiro, depois os padrao do OBD2 (na ordem do OBD2), depois o resto em ordem alfabetica. */
    private static List<Item> sorted(Context c, List<Item> l) {
        final Collator col = Collator.getInstance(new Locale("pt", "BR"));
        Collections.sort(l, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) {
                int x = a.rank - b.rank;
                return x != 0 ? x : col.compare(a.name, b.name);
            }
        });
        List<Item> out = new ArrayList<>();
        for (ObdDirect.Pid p : Tank.sensors()) {
            float max = Tank.LEFT.equals(p.id) || Tank.USED.equals(p.id) ? Tank.capacity(c) : p.max;
            out.add(new Item(p.id, p.name, p.shortName, p.unit, Sensors.CONV_NONE, p.min, max, "tank", -1));
        }
        out.addAll(l);
        return out;
    }

    static Item find(String id) {
        synchronized (LOCK) { for (Item it : items) if (it.id.equals(id)) return it; }
        return null;
    }

    // ---------------------------------------------------------------- para a pagina e o celular

    /** Tudo, para a pagina da central. */
    static String json(Context c) {
        pageAskAt = System.currentTimeMillis();
        load(c);
        try {
            JSONObject o = new JSONObject();
            o.put("now", System.currentTimeMillis());
            o.put("direct", Prefs.direct(c));
            o.put("enabled", enabled(c));
            java.util.Set<String> inGauges = new java.util.HashSet<>();
            for (Prefs.Gauge g : Prefs.gauges(c)) inGauges.add(g.id);
            JSONArray a = new JSONArray();
            synchronized (LOCK) {
                if (items.isEmpty()) { items = sorted(c, new ArrayList<Item>()); direct = Prefs.direct(c); }
                tank(c, System.currentTimeMillis());
                for (Item it : items) a.put(itemJson(it, true).put("on", inGauges.contains(it.id)));
            }
            o.put("items", a);
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }

    /** So os que ja deram leitura, compacto, para o live do celular. */
    static JSONArray remote(Context c) {
        load(c);
        JSONArray a = new JSONArray();
        synchronized (LOCK) {
            for (Item it : items) {
                if (!it.seen || Float.isNaN(it.v)) continue;
                try { a.put(itemJson(it, false)); } catch (Exception ignored) {}
            }
        }
        return a;
    }

    private static JSONObject itemJson(Item it, boolean full) throws Exception {
        JSONObject j = new JSONObject();
        j.put("k", it.id).put("n", it.name).put("u", it.unit).put("g", it.group);
        if (full) j.put("s", it.shortName).put("min", it.min).put("max", it.max).put("seen", it.seen);
        if (!Float.isNaN(it.v)) j.put("v", round(it.v)).put("at", it.at);
        if (!Float.isNaN(it.lo)) j.put("lo", round(it.lo)).put("hi", round(it.hi));
        return j;
    }

    private static double round(float v) {
        float a = Math.abs(v);
        double f = a >= 100 ? 1 : a >= 10 ? 10 : a >= 1 ? 100 : 1000;
        return Math.round(v * f) / f;
    }

    // ---------------------------------------------------------------- guardado (aparece com o carro desligado)

    private static File file(Context c) { return new File(c.getFilesDir(), "live_sensors.json"); }

    private static void saveMaybe(Context c, long now) {
        if (now - savedAt < 30000) return;
        savedAt = now;
        try {
            JSONObject o = new JSONObject();
            o.put("direct", direct);
            JSONArray a = new JSONArray();
            synchronized (LOCK) {
                for (Item it : items) {
                    JSONObject j = itemJson(it, true).put("conv", it.conv).put("rank", it.rank);
                    a.put(j);
                }
            }
            o.put("items", a);
            FileOutputStream f = new FileOutputStream(file(c));
            try { f.write(o.toString().getBytes("UTF-8")); } finally { f.close(); }
        } catch (Exception ignored) {}
    }

    private static void load(Context c) {
        synchronized (LOCK) {
            if (loaded) return;
            loaded = true;
            File fl = file(c);
            if (!fl.exists() || !items.isEmpty()) return;
            try {
                byte[] b = new byte[(int) fl.length()];
                FileInputStream f = new FileInputStream(fl);
                try { int n = 0; while (n < b.length) { int r = f.read(b, n, b.length - n); if (r < 0) break; n += r; } } finally { f.close(); }
                JSONObject o = new JSONObject(new String(b, "UTF-8"));
                JSONArray a = o.getJSONArray("items");
                List<Item> l = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject j = a.getJSONObject(i);
                    Item it = new Item(j.getString("k"), j.getString("n"), j.optString("s", j.getString("n")), j.optString("u"),
                        j.optInt("conv"), (float) j.optDouble("min", 0), (float) j.optDouble("max", 100), j.optString("g", "other"), j.optInt("rank", 10000));
                    it.seen = j.optBoolean("seen");
                    if (j.has("v")) { it.v = (float) j.getDouble("v"); it.at = j.optLong("at"); }
                    if (j.has("lo")) { it.lo = (float) j.getDouble("lo"); it.hi = (float) j.getDouble("hi"); }
                    l.add(it);
                }
                items = l;
                direct = o.optBoolean("direct");
            } catch (Exception ignored) {}
        }
    }

    /** Toque no sensor da pagina: coloca nos manometros da tela inicial. Retorna a mensagem para mostrar. */
    static String addGauge(Context c, String id) {
        Item it = find(id);
        if (it == null) return "Sensor não encontrado";
        List<Prefs.Gauge> gs = Prefs.gauges(c);
        for (Prefs.Gauge g : gs) if (g.id.equals(id)) return it.shortName + " já está nos manômetros";
        if (gs.size() >= Prefs.MAX_GAUGES) return "Já tem " + Prefs.MAX_GAUGES + " manômetros. Troque um em Personalizar manômetros.";
        Prefs.Gauge g = new Prefs.Gauge(it.id, it.shortName, it.unit, it.min, it.max);
        g.conv = it.conv;
        if (g.max <= g.min) g.max = g.min + 1;
        gs.add(g);
        Prefs.saveGauges(c, gs);
        return it.shortName + " adicionado aos manômetros";
    }

    private static float parse(String s, float def) {
        try { return Float.parseFloat(s.trim()); } catch (Exception e) { return def; }
    }
}
