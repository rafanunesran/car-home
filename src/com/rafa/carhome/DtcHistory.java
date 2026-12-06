package com.rafa.carhome;

import android.content.Context;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONObject;

/**
 * Historico dos codigos de erro sem duplicar: cada ocorrencia de um codigo e UMA entrada
 * (id = CODIGO_inicio). Leituras seguintes so atualizam "last" e "seen". Quando o codigo some
 * da leitura (ou e apagado no scanner) a ocorrencia fecha; se voltar depois, abre outra.
 * Fica guardado na central e vai para o celular junto com as informacoes do carro.
 */
final class DtcHistory {
    private static final String KEY = "dtc_hist";
    private static final int MAX = 150;

    private DtcHistory() {}

    private static JSONObject load(Context c) {
        try { return new JSONObject(Prefs.get(c).getString(KEY, "{}")); }
        catch (Exception e) { return new JSONObject(); }
    }

    private static void store(Context c, JSONObject h) {
        prune(h);
        Prefs.get(c).edit().putString(KEY, h.toString()).apply();
        Remote.get(c).infoChanged();
    }

    /** Ocorrencias, mais novas primeiro limitadas a MAX (descarta as fechadas mais antigas). */
    private static void prune(JSONObject h) {
        while (h.length() > MAX) {
            String oldest = null;
            long t = Long.MAX_VALUE;
            Iterator<String> it = h.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONObject e = h.optJSONObject(k);
                if (e == null || e.optBoolean("open")) continue;
                if (e.optLong("last") < t) { t = e.optLong("last"); oldest = k; }
            }
            if (oldest == null) return;
            h.remove(oldest);
        }
    }

    static JSONObject all(Context c) { return load(c); }

    /** Resultado de uma leitura. Listas null = o carro nao respondeu aquela parte (nao fecha nada por ela). */
    static synchronized void record(Context c, List<String> stored, List<String> pending, List<String> perm, long now) {
        if (stored == null && pending == null && perm == null) return;
        JSONObject h = load(c);
        Set<String> present = new LinkedHashSet<>();
        try {
            mark(h, present, stored, "gravado", now);
            mark(h, present, pending, "pendente", now);
            mark(h, present, perm, "permanente", now);
            // so fecha quando a leitura foi completa (gravados e pendentes responderam)
            if (stored != null && pending != null) {
                Iterator<String> it = h.keys();
                while (it.hasNext()) {
                    JSONObject e = h.optJSONObject(it.next());
                    if (e == null || !e.optBoolean("open") || present.contains(e.optString("code"))) continue;
                    e.put("open", false);
                    e.put("end", now);
                    e.put("how", "sumiu");
                }
            }
        } catch (Exception ignored) {}
        store(c, h);
    }

    private static void mark(JSONObject h, Set<String> present, List<String> l, String kind, long now) throws Exception {
        if (l == null) return;
        for (String code : l) {
            if (code == null || code.isEmpty() || present.contains(code)) continue;
            present.add(code);
            JSONObject e = open(h, code);
            if (e == null) {
                e = new JSONObject();
                e.put("code", code);
                e.put("desc", Dtc.describe(code));
                e.put("first", now);
                e.put("seen", 0);
                e.put("open", true);
                h.put(safe(code) + "_" + now, e);
            }
            e.put("last", now);
            e.put("seen", e.optInt("seen") + 1);
            e.put("kind", kind);
        }
    }

    private static JSONObject open(JSONObject h, String code) {
        Iterator<String> it = h.keys();
        while (it.hasNext()) {
            JSONObject e = h.optJSONObject(it.next());
            if (e != null && e.optBoolean("open") && code.equals(e.optString("code"))) return e;
        }
        return null;
    }

    /** Codigos apagados pelo scanner: fecha todas as ocorrencias abertas como "apagado". */
    static synchronized void cleared(Context c, long now) {
        JSONObject h = load(c);
        List<String> keys = new ArrayList<>();
        Iterator<String> it = h.keys();
        while (it.hasNext()) keys.add(it.next());
        try {
            for (String k : keys) {
                JSONObject e = h.optJSONObject(k);
                if (e == null || !e.optBoolean("open")) continue;
                e.put("open", false);
                e.put("end", now);
                e.put("how", "apagado");
            }
        } catch (Exception ignored) {}
        store(c, h);
    }

    /** Chave do Firebase nao aceita . $ # [ ] / */
    private static String safe(String s) { return s.replaceAll("[.$#\\[\\]/\\s]", "_"); }
}
