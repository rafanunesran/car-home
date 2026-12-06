package com.rafa.carhome;

import android.content.Context;
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Verificacao automatica de codigos de erro (conexao direta ELM327).
 * A leitura acontece dentro do proprio laco do ObdDirect (mesma thread dos manometros), entao nunca
 * briga pelo adaptador: os manometros so param por ~1-3 s enquanto os codigos sao lidos.
 * Primeira verificacao 3 min depois de o app iniciar, depois a cada 30 min.
 * O ultimo resultado fica salvo para o alerta ⚠ continuar aparecendo depois de reiniciar.
 */
final class DtcWatch {
    static final long FIRST_MS = 3 * 60 * 1000L;
    static final long EVERY_MS = 30 * 60 * 1000L;
    static final long RETRY_MS = 2 * 60 * 1000L;
    private static final String KEY = "dtc_last";

    private DtcWatch() {}

    static boolean enabled(Context c) { return Prefs.get(c).getBoolean("dtc_watch", true); }

    static final class Result {
        final int[] mil;               // {luzAcesa, quantidade} ou null
        final List<String> stored, pending, perm;
        final long when;
        Result(int[] mil, List<String> stored, List<String> pending, List<String> perm, long when) {
            this.mil = mil; this.stored = stored; this.pending = pending; this.perm = perm; this.when = when;
        }
        /** Codigos diferentes somando gravados, pendentes e permanentes. */
        int count() {
            List<String> all = new ArrayList<>();
            for (List<String> l : Arrays.asList(stored, pending, perm)) {
                if (l == null) continue;
                for (String s : l) if (!all.contains(s)) all.add(s);
            }
            return all.size();
        }
        String first() {
            for (List<String> l : Arrays.asList(stored, pending, perm)) if (l != null && !l.isEmpty()) return l.get(0);
            return "";
        }
    }

    private static Result cache;
    private static boolean loaded;
    /** Muda a cada resultado novo (a tela compara para saber se precisa redesenhar). */
    static volatile int version;

    static synchronized Result last(Context c) {
        if (!loaded) {
            loaded = true;
            cache = decode(Prefs.get(c).getString(KEY, ""));
        }
        return cache;
    }

    /** Quantidade de codigos do ultimo resultado (0 se nao ha nada ou se a verificacao esta desligada). */
    static int alertCount(Context c) {
        if (!enabled(c) || !Prefs.direct(c)) return 0;
        Result r = last(c);
        return r == null ? 0 : r.count();
    }

    static synchronized void save(Context c, int[] mil, List<String> stored, List<String> pending, List<String> perm) {
        cache = new Result(mil, stored, pending, perm, System.currentTimeMillis());
        loaded = true;
        version++;
        Prefs.get(c).edit().putString(KEY, encode(cache)).apply();
        DtcHistory.record(c, stored, pending, perm, cache.when);
    }

    static synchronized void clear(Context c) {
        cache = null;
        loaded = true;
        version++;
        Prefs.get(c).edit().remove(KEY).apply();
        DtcHistory.cleared(c, System.currentTimeMillis());
    }

    // ---- "t=123|m=1,2|s=P0420,P0171|p=|x=" (null = sem resposta -> "?")

    private static String encode(Result r) {
        return "t=" + r.when + "|m=" + (r.mil == null ? "?" : r.mil[0] + "," + r.mil[1])
            + "|s=" + list(r.stored) + "|p=" + list(r.pending) + "|x=" + list(r.perm);
    }

    private static String list(List<String> l) { return l == null ? "?" : TextUtils.join(",", l); }

    private static Result decode(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            long t = 0; int[] mil = null; List<String> st = null, pe = null, pm = null;
            for (String part : s.split("\\|", -1)) {
                int eq = part.indexOf('=');
                if (eq < 0) continue;
                String k = part.substring(0, eq), v = part.substring(eq + 1);
                switch (k) {
                    case "t": t = Long.parseLong(v); break;
                    case "m": if (!v.equals("?")) { String[] a = v.split(","); mil = new int[] {Integer.parseInt(a[0]), Integer.parseInt(a[1])}; } break;
                    case "s": st = unlist(v); break;
                    case "p": pe = unlist(v); break;
                    case "x": pm = unlist(v); break;
                }
            }
            return new Result(mil, st, pe, pm, t);
        } catch (Exception e) { return null; }
    }

    private static List<String> unlist(String v) {
        if (v.equals("?")) return null;
        List<String> l = new ArrayList<>();
        for (String x : v.split(",")) if (!x.isEmpty()) l.add(x);
        return l;
    }
}
