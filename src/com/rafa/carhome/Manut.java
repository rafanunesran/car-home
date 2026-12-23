package com.rafa.carhome;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Manutencao na central: hodometro (km somado pela velocidade do OBD2, acertado pelo km que o
 * usuario informa no celular), lembretes vindos do celular (comando "manut") e eventos feitos na
 * central (servico feito, abastecimento) que o celular importa para o historico/gastos.
 */
final class Manut {
    private Manut() {}

    private static boolean loaded;
    private static double odo = Double.NaN;
    private static long lastSample, lastSave;
    private static float lastSpeed;
    private static double savedOdo;
    private static final OdoCal cal = new OdoCal(); // 10.6
    static volatile int version; // muda quando o aviso precisa ser redesenhado

    private static SharedPreferences sp(Context c) { return Prefs.get(c); }
    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()); }

    // ---------------------------------------------------------------- hodometro

    private static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        float f = sp(c).getFloat("odo_km", -1);
        odo = f < 0 ? Double.NaN : f;
        cal.k = sp(c).getFloat("odo_k", 1);
        cal.anchor = sp(c).getFloat("odo_anchor", -1);
        cal.fix = sp(c).getFloat("odo_fix", 0);
    }

    /** Km atual do carro, ou NaN se o usuario ainda nao informou o km no celular. */
    static synchronized double odo(Context c) { load(c); return odo; }

    /** Km como o painel mostra: so os km completos (arredondar mostrava 1 km a mais na metade do tempo). */
    static long panelKm(double km) { return (long) Math.floor(km); }

    /** Soma a distancia pela velocidade (km/h), chamado a cada leitura do OBD2. */
    private static volatile long movingAt;
    /** O carro andou nos ultimos 20 s (pela velocidade do OBD2). */
    static boolean moving() { return System.currentTimeMillis() - movingAt < 20000; }

    static synchronized void feedSpeed(Context c, float speed) {
        load(c);
        long now = System.currentTimeMillis();
        if (!Float.isNaN(speed) && speed > 3) movingAt = now;
        if (Double.isNaN(odo) || Float.isNaN(speed)) { lastSample = 0; return; }
        if (lastSample > 0) {
            long dt = now - lastSample;
            if (dt > 0 && dt < 15000) odo += (speed + lastSpeed) / 2 * (dt / 3600000.0) * cal.k;
        }
        lastSample = now;
        lastSpeed = speed;
        // 10.6: a cada 10 s andando (antes 30): ao desligar o carro perdia ate meio km
        if (now - lastSave > 10000 && Math.abs(odo - savedOdo) >= 0.01) {
            lastSave = now;
            savedOdo = odo;
            sp(c).edit().putFloat("odo_km", (float) odo).apply();
        }
    }

    private static synchronized void setOdo(Context c, double km) {
        odo = km;
        loaded = true;
        sp(c).edit().putFloat("odo_km", (float) km).apply();
    }

    // ---------------------------------------------------------------- km lido do carro ao ligar (9.0)

    /** De onde veio o km atual: "obd" odometro do painel (PID A6), "ecu" acertado pela ECU (PID 31), "soma", "celular". */
    static String odoSrc(Context c) { return sp(c).getString("odo_src", "soma"); }
    /** "conferido com o carro hoje 08:12" / "somado pela central". */
    static String odoText(Context c) {
        long chk = odoCheckedAt(c);
        String src = odoSrc(c);
        if (chk > 0 && ("obd".equals(src) || "ecu".equals(src))) {
            boolean today = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(chk)).equals(today());
            String when = new SimpleDateFormat(today ? "'hoje' HH:mm" : "dd/MM HH:mm", Locale.ROOT).format(new Date(chk));
            return ("obd".equals(src) ? "lido do painel " : "conferido com o carro ") + when;
        }
        return "celular".equals(src) ? "informado no celular, somado pela central" : "somado pela central";
    }

    /** Quando o km foi conferido com o carro pela ultima vez (0 = nunca). */
    static long odoCheckedAt(Context c) { return sp(c).getLong("odo_chk", 0); }

    /**
     * Chamado ao ligar o carro (e a cada 5 min com o carro ligado) com o que a ECU respondeu.
     * odometer: PID 01A6 (km do painel, so carros mais novos) ou NaN.
     * dcc: PID 0131 "distancia desde que apagou os codigos" (o Tiida 2012 tem) ou NaN. Ela conta os km
     * de verdade, entao a diferenca entre duas leituras acerta o hodometro somado pela velocidade.
     * Devolve true se o km mudou ou foi conferido agora (para mandar ao celular ja).
     */
    static synchronized boolean fromCar(Context c, float odometer, float dcc) {
        load(c);
        SharedPreferences.Editor e = sp(c).edit();
        long now = System.currentTimeMillis();
        boolean ok = false;
        if (!Float.isNaN(odometer) && odometer > 0) {
            odo = odometer;
            e.putFloat("odo_km", odometer).putString("odo_src", "obd");
            ok = true;
        } else if (!Float.isNaN(dcc) && dcc >= 0 && !Double.isNaN(odo)) {
            float base = sp(c).getFloat("odo_dcc", -1), baseOdo = sp(c).getFloat("odo_dcc_odo", -1);
            float d = dcc - base;
            if (base >= 0 && baseOdo > 0 && d >= 0 && d < 20000) {
                double real = baseOdo + d * cal.k;
                // a ECU conta de 1 em 1 km: so troca se a soma pela velocidade se afastou mais que isso
                if (Math.abs(real - odo) > 1.0) odo = real;
                e.putFloat("odo_km", (float) odo).putString("odo_src", "ecu");
                if (d >= 1) e.putFloat("odo_dcc", dcc).putFloat("odo_dcc_odo", (float) real); // base exata, sem somar erro
            } else {
                // primeira leitura, ou os codigos foram apagados (contador voltou a zero): nova base
                e.putFloat("odo_dcc", dcc).putFloat("odo_dcc_odo", (float) odo);
            }
            ok = true;
        }
        if (ok) { e.putLong("odo_chk", now); version++; }
        e.apply();
        return ok;
    }

    // ---------------------------------------------------------------- lembretes vindos do celular

    /**
     * 10.6: km do painel digitado pelo usuario: vale sempre, mesmo que a diferenca seja de 1 km (antes,
     * diferenca menor que 2 km era ignorada), e ensina o fator de correcao da soma.
     */
    private static synchronized void typedKm(Context c, double km, long at) {
        load(c);
        odo = cal.typed(odo, km);
        lastSample = 0;
        sp(c).edit().putFloat("odo_km", (float) odo).putString("odo_src", "celular").putLong("odo_kt", at)
            .putFloat("odo_k", (float) cal.k).putFloat("odo_anchor", (float) cal.anchor).putFloat("odo_fix", (float) cal.fix)
            .remove("odo_dcc").remove("odo_dcc_odo").apply(); // a base da ECU recomeca deste km
    }

    /** Comando {t:"manut", its:[...], docs:[...], km, kmAt, typed:{km, ms}}. */
    static void apply(Context c, JSONObject cmd) {
        try {
            double km = cmd.optDouble("km", 0);
            String kmAt = cmd.optString("kmAt", "");
            double lastPhone = sp(c).getFloat("odo_phone_km", -1);
            String odoAt = sp(c).getString("odo_at", "");
            JSONObject typed = cmd.optJSONObject("typed");
            if (typed != null && typed.optDouble("km", 0) > 0) {
                // so uma vez por km digitado: o celular repete o comando a cada mudanca nos lembretes
                if (typed.optLong("ms") != sp(c).getLong("odo_kt", 0)) typedKm(c, typed.getDouble("km"), typed.optLong("ms"));
            }
            // site antigo no celular (sem "typed"): so quando e um valor novo
            else if (km > 0 && (Double.isNaN(odo(c)) || (Math.abs(km - lastPhone) > 0.5 && kmAt.compareTo(odoAt) >= 0))) {
                // 9.0: o celular copia o km da central; se for so o mesmo km de volta, nao mexe
                if (Double.isNaN(odo(c)) || Math.abs(km - odo(c)) >= 2) {
                    setOdo(c, km);
                    // km digitado no celular: a base da ECU recomeca a partir dele
                    sp(c).edit().putString("odo_src", "celular").remove("odo_dcc").remove("odo_dcc_odo").apply();
                }
                sp(c).edit().putFloat("odo_phone_km", (float) km).putString("odo_at", kmAt).apply();
            }
            JSONObject keep = new JSONObject();
            keep.put("its", cmd.optJSONArray("its") != null ? cmd.optJSONArray("its") : new JSONArray());
            keep.put("docs", cmd.optJSONArray("docs") != null ? cmd.optJSONArray("docs") : new JSONArray());
            sp(c).edit().putString("manut_json", keep.toString()).apply();
            version++;
        } catch (Exception ignored) {}
    }

    static final class Item {
        String id, name, text;
        int st; // 0 em dia, 1 em breve, 2 atrasado
        double order;
    }

    /** Itens com a situacao recalculada pelo km da central e pela data de hoje. */
    static List<Item> items(Context c) {
        List<Item> out = new ArrayList<>();
        try {
            JSONObject j = new JSONObject(sp(c).getString("manut_json", "{}"));
            JSONArray its = j.optJSONArray("its");
            double now = odo(c);
            for (int i = 0; its != null && i < its.length(); i++) {
                JSONObject o = its.getJSONObject(i);
                Item it = new Item();
                it.id = o.optString("id");
                it.name = o.optString("n");
                Double fk = null; Integer fd = null;
                if (o.optDouble("lk", 0) > 0 && o.optDouble("ik", 0) > 0 && !Double.isNaN(now)) fk = o.optDouble("lk") + o.optDouble("ik") - now;
                else if (!o.isNull("km") && o.has("km")) fk = o.optDouble("km");
                if (!o.optString("ld", "").isEmpty() && o.optInt("im", 0) > 0) fd = daysTo(addMonths(o.optString("ld"), o.optInt("im")));
                else if (!o.isNull("d") && o.has("d")) fd = o.optInt("d");
                boolean late = (fk != null && fk < 0) || (fd != null && fd < 0);
                boolean soon = (fk != null && fk <= 1000) || (fd != null && fd <= 30);
                it.st = late ? 2 : soon ? 1 : 0;
                StringBuilder t = new StringBuilder();
                if (late) {
                    if (fk != null && fk < 0) t.append("passou ").append(fmtKm(-fk)).append(" km");
                    if (fd != null && fd < 0) t.append(t.length() > 0 ? " · " : "").append("venceu há ").append(-fd).append(" dias");
                } else {
                    if (fk != null) t.append("faltam ").append(fmtKm(fk)).append(" km");
                    if (fd != null) t.append(t.length() > 0 ? " ou " : "em ").append(fd).append(" dias");
                }
                it.text = t.toString();
                it.order = Math.min(fk != null ? fk / 40.0 : 1e6, fd != null ? fd : 1e6);
                out.add(it);
            }
        } catch (Exception ignored) {}
        java.util.Collections.sort(out, new java.util.Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return Double.compare(a.order, b.order); }
        });
        return out;
    }

    /** Documentos que vencem em ate 7 dias: "IPVA 2027 vence em 3 dias". */
    static List<String> docsDue(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray d = new JSONObject(sp(c).getString("manut_json", "{}")).optJSONArray("docs");
            for (int i = 0; d != null && i < d.length(); i++) {
                JSONObject o = d.getJSONObject(i);
                int n = daysTo(o.optString("v"));
                if (n <= 7) out.add(o.optString("n") + (n < 0 ? " venceu" : n == 0 ? " vence hoje" : " vence em " + n + (n == 1 ? " dia" : " dias")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    // 9.8: o aviso e consultado a cada leitura do OBD2 (2x por segundo, na thread da tela); guarda o
    // resultado e so recalcula se algo mudou (lembretes, km inteiro, dia ou "lembrar depois").
    private static String badgeKey, badgeText;
    private static boolean badgeIsLate;

    private static String badgeKeyNow(Context c) {
        double km = odo(c);
        return version + "|" + (Double.isNaN(km) ? -1 : panelKm(km)) + "|" + today() + "|"
            + (System.currentTimeMillis() < sp(c).getLong("manut_snooze", 0)) + "|" + sp(c).getString("manut_json", "").length();
    }

    /** Texto do aviso no topo dos manometros, ou null (nada a avisar ou "lembrar depois"). */
    static synchronized String badge(Context c) {
        String k = badgeKeyNow(c);
        if (k.equals(badgeKey)) return badgeText;
        badgeText = computeBadge(c);
        boolean late = false;
        for (Item i : items(c)) if (i.st == 2) late = true;
        badgeIsLate = late;
        badgeKey = k;
        return badgeText;
    }

    private static String computeBadge(Context c) {
        if (System.currentTimeMillis() < sp(c).getLong("manut_snooze", 0)) return null;
        List<Item> its = items(c);
        int late = 0, soon = 0;
        Item first = null;
        for (Item i : its) { if (i.st == 2) late++; else if (i.st == 1) soon++; if (i.st > 0 && (first == null || i.st > first.st)) first = i; }
        List<String> docs = docsDue(c);
        if (late + soon == 0) return docs.isEmpty() ? null : "📄 " + docs.get(0);
        if (late + soon == 1) return "🔧 " + first.name + (first.st == 2 ? " atrasado" : " · " + first.text.replace("faltam ", ""));
        return "🔧 " + (late + soon) + " serviços " + (late > 0 ? "pendentes" : "chegando");
    }
    static synchronized boolean badgeLate(Context c) { badge(c); return badgeIsLate; }

    static void snooze(Context c) {
        sp(c).edit().putLong("manut_snooze", System.currentTimeMillis() + 20 * 3600000L).apply();
        version++;
    }

    // ---------------------------------------------------------------- eventos para o celular

    /** "Ja fiz hoje" na central: marca o item e avisa o celular, que registra no historico. */
    static void done(Context c, String itemId) {
        double km = odo(c);
        try {
            JSONObject j = new JSONObject(sp(c).getString("manut_json", "{}"));
            JSONArray its = j.optJSONArray("its");
            for (int i = 0; its != null && i < its.length(); i++) {
                JSONObject o = its.getJSONObject(i);
                if (!itemId.equals(o.optString("id"))) continue;
                o.put("ld", today());
                if (!Double.isNaN(km)) o.put("lk", panelKm(km));
                o.remove("km"); o.remove("d");
            }
            sp(c).edit().putString("manut_json", j.toString()).apply();
            JSONObject e = new JSONObject().put("t", "done").put("item", itemId).put("data", today());
            if (!Double.isNaN(km)) e.put("km", panelKm(km));
            addEvent(c, e);
        } catch (Exception ignored) {}
        version++;
    }

    /** Abastecimento marcado na central ("Enchi o tanque"). */
    static void fuel(Context c, float liters, float price, float total, boolean ethanol) {
        try {
            JSONObject e = new JSONObject().put("t", "fuel").put("data", today()).put("cheio", true)
                .put("comb", ethanol ? "Etanol" : "Gasolina");
            if (!Float.isNaN(liters) && liters > 0) e.put("litros", liters);
            if (!Float.isNaN(price) && price > 0) e.put("preco", Math.round(price * 1000) / 1000.0);
            if (!Float.isNaN(total) && total > 0) e.put("valor", Math.round(total * 100) / 100.0);
            double km = odo(c);
            if (!Double.isNaN(km)) e.put("km", panelKm(km));
            addEvent(c, e);
        } catch (Exception ignored) {}
    }

    private static synchronized void addEvent(Context c, JSONObject e) throws Exception {
        JSONArray old = new JSONArray(sp(c).getString("manut_events", "[]"));
        e.put("id", "e" + System.currentTimeMillis());
        JSONArray out = new JSONArray();
        int from = Math.max(0, old.length() - 29);
        for (int i = from; i < old.length(); i++) out.put(old.get(i));
        out.put(e);
        sp(c).edit().putString("manut_events", out.toString()).apply();
        Remote.get(c).infoChanged();
        Remote.get(c).syncSoon();
    }

    static boolean hasUnsent(Context c) {
        JSONArray a = events(c);
        for (int i = 0; i < a.length(); i++) if (!a.optJSONObject(i).optBoolean("sent")) return true;
        return false;
    }

    static synchronized void markSent(Context c, String id) {
        try {
            JSONArray a = events(c);
            for (int i = 0; i < a.length(); i++) if (id.equals(a.getJSONObject(i).optString("id"))) a.getJSONObject(i).put("sent", true);
            sp(c).edit().putString("manut_events", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    static JSONArray events(Context c) {
        try { return new JSONArray(sp(c).getString("manut_events", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    // ---------------------------------------------------------------- datas

    static String addMonths(String ymd, int m) {
        try {
            Calendar k = Calendar.getInstance();
            k.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(ymd));
            k.add(Calendar.MONTH, m);
            return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(k.getTime());
        } catch (Exception e) { return ymd; }
    }

    static int daysTo(String ymd) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            long a = f.parse(today()).getTime(), b = f.parse(ymd).getTime();
            return (int) Math.round((b - a) / 86400000.0);
        } catch (Exception e) { return 99999; }
    }

    static String fmtKm(double km) {
        return String.format(Locale.ROOT, "%,d", Math.round(km)).replace(',', '.');
    }
}
