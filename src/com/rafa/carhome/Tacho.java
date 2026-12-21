package com.rafa.carhome;

import android.content.Context;
import java.io.File;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 10.0: tacografo digital. Grava o tempo todo (pela velocidade e rotacao do OBD2) como num disco de
 * tacografo: um arquivo por dia (files/tacho/AAAA-MM-DD.bin) com 8640 faixas de 10 s; cada faixa guarda
 * velocidade media, velocidade maxima e rotacao media (/50). 0xFF = sem dado (carro desligado).
 * Dela saem tempo dirigindo, parado com o carro ligado, descanso, distancia, velocidade maxima,
 * trechos (viagens) e o maior tempo dirigindo sem pausa. Guarda 60 dias. Vai para o celular em info.tacho.
 */
final class Tacho {
    private Tacho() {}

    static final int SLOT_S = 10, SLOTS = 86400 / SLOT_S, REC = 3, KEEP_DAYS = 60;
    /** Andando: media da faixa a partir de 3 km/h (ou pico de 6). */
    static final int MOVE_KMH = 3;
    /** Pausa que separa duas viagens (e conta como descanso): 15 min sem andar. */
    static final int PAUSE_S = 15 * 60;
    static final int OVER_KMH = 110;
    private static final byte NONE = (byte) 0xFF;

    static boolean enabled(Context c) { return Prefs.get(c).getBoolean("tacho_on", true); }

    // faixa atual (em memoria ate virar a proxima)
    private static String curDay;
    private static int curSlot = -1, n, rn;
    private static double sumV, sumR;
    private static float maxV;
    private static long lastFeed, lastSync, lastData;
    private static float liveV = Float.NaN, liveR = Float.NaN;
    /** Resumo dos dias que ja acabaram (nao mudam mais). */
    private static final Map<String, JSONObject> cache = new HashMap<>();

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "tacho");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static String dayOf(long t) { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(t)); }

    private static int slotOf(long t) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(t);
        int s = k.get(Calendar.HOUR_OF_DAY) * 3600 + k.get(Calendar.MINUTE) * 60 + k.get(Calendar.SECOND);
        return Math.min(SLOTS - 1, s / SLOT_S);
    }

    /**
     * Uma leitura do OBD2 (de qualquer origem: tela, servico de fundo, conexao direta). Velocidade NaN =
     * sem resposta do carro (nao grava nada: vira "desligado").
     */
    static synchronized void feed(Context c, float speed, float rpm) {
        if (!enabled(c)) return;
        long now = System.currentTimeMillis();
        lastFeed = now;
        if (Float.isNaN(speed) || Float.isInfinite(speed) || speed < 0 || speed > 300) { liveV = Float.NaN; return; }
        if (Float.isNaN(rpm) || Float.isInfinite(rpm) || rpm < 0 || rpm > 12000) rpm = Float.NaN;
        liveV = speed;
        liveR = rpm;
        lastData = now;
        String day = dayOf(now);
        int slot = slotOf(now);
        if (!day.equals(curDay) || slot != curSlot) {
            flush(c);
            boolean newDay = !day.equals(curDay);
            curDay = day;
            curSlot = slot;
            n = rn = 0;
            sumV = sumR = 0;
            maxV = 0;
            if (newDay) { cleanup(c); Remote.get(c).infoChanged(); }
        }
        n++;
        sumV += speed;
        if (speed > maxV) maxV = speed;
        if (!Float.isNaN(rpm)) { rn++; sumR += rpm; }
        // celular: manda o resumo a cada 5 min com o carro ligado
        if (now - lastSync > 5 * 60000L) { lastSync = now; Remote.get(c).infoChanged(); }
    }

    /** Grava a faixa atual no arquivo do dia. */
    private static void flush(Context c) {
        if (curDay == null || curSlot < 0 || n == 0) return;
        byte[] rec = record();
        try (RandomAccessFile f = open(c, curDay)) {
            f.seek((long) curSlot * REC);
            f.write(rec);
        } catch (Exception ignored) {}
        n = 0;
    }

    private static byte[] record() {
        int avg = (int) Math.round(sumV / Math.max(1, n));
        int mx = Math.round(maxV);
        int r = rn == 0 ? 255 : (int) Math.min(254, Math.round(sumR / rn / 50.0));
        return new byte[] {(byte) Math.min(254, avg), (byte) Math.min(254, mx), (byte) r};
    }

    private static RandomAccessFile open(Context c, String day) throws Exception {
        File f = new File(dir(c), day + ".bin");
        boolean fresh = !f.exists() || f.length() < (long) SLOTS * REC;
        RandomAccessFile r = new RandomAccessFile(f, "rw");
        if (fresh) {
            byte[] all = new byte[SLOTS * REC];
            Arrays.fill(all, NONE);
            if (r.length() > 0) { r.seek(0); r.readFully(all, 0, (int) Math.min(all.length, r.length())); }
            r.seek(0);
            r.write(all);
        }
        return r;
    }

    /** As faixas de um dia (com a faixa atual, ainda em memoria), ou null se nao ha arquivo. */
    private static synchronized byte[] read(Context c, String day) {
        File f = new File(dir(c), day + ".bin");
        byte[] all = null;
        if (f.exists()) {
            all = new byte[SLOTS * REC];
            Arrays.fill(all, NONE);
            try (RandomAccessFile r = new RandomAccessFile(f, "r")) { r.readFully(all, 0, (int) Math.min(all.length, r.length())); }
            catch (Exception ignored) {}
        }
        if (day.equals(curDay) && curSlot >= 0 && n > 0) {
            if (all == null) { all = new byte[SLOTS * REC]; Arrays.fill(all, NONE); }
            System.arraycopy(record(), 0, all, curSlot * REC, REC);
        }
        return all;
    }

    private static void cleanup(Context c) {
        File[] fs = dir(c).listFiles();
        if (fs == null) return;
        String oldest = dayOf(System.currentTimeMillis() - KEEP_DAYS * 86400000L);
        for (File f : fs) if (f.getName().endsWith(".bin") && f.getName().compareTo(oldest) < 0) f.delete();
    }

    /** Dias gravados, do mais novo ao mais antigo. */
    static List<String> days(Context c) {
        List<String> out = new ArrayList<>();
        String[] fs = dir(c).list();
        if (fs != null) for (String f : fs) if (f.endsWith(".bin")) out.add(f.substring(0, f.length() - 4));
        synchronized (Tacho.class) { if (curDay != null && !out.contains(curDay)) out.add(curDay); }
        java.util.Collections.sort(out, java.util.Collections.reverseOrder());
        return out;
    }

    private static int u(byte b) { return b & 0xFF; }
    private static boolean moving(byte[] a, int i) { return u(a[i * REC]) != 255 && (u(a[i * REC]) >= MOVE_KMH || u(a[i * REC + 1]) >= 2 * MOVE_KMH); }
    private static boolean has(byte[] a, int i) { return u(a[i * REC]) != 255; }

    /**
     * Resumo de um dia: drive/stop (s), dist (km), max, avg (km/h andando), over (s acima de 110),
     * first/last (min do dia com o carro ligado), cont (maior tempo dirigindo sem pausa de 15 min, s),
     * trips [{a,b (min do dia), drive, dist, max}], rest (s parado/desligado entre a 1a e a ultima viagem).
     */
    static synchronized JSONObject summary(Context c, String day) throws Exception {
        boolean today = day.equals(dayOf(System.currentTimeMillis()));
        if (!today) { JSONObject k = cache.get(day); if (k != null) return k; }
        byte[] a = read(c, day);
        JSONObject o = new JSONObject().put("d", day);
        int drive = 0, stop = 0, over = 0, max = 0, first = -1, last = -1;
        double dist = 0;
        JSONArray trips = new JSONArray();
        int tA = -1, tB = -1, tDrive = 0, tMax = 0, gap = 0;
        double tDist = 0;
        int cont = 0;
        if (a != null) for (int i = 0; i < SLOTS; i++) {
            boolean h = has(a, i), m = h && moving(a, i);
            if (h) {
                if (first < 0) first = i;
                last = i;
                int v = u(a[i * REC]), mx = u(a[i * REC + 1]);
                dist += v * SLOT_S / 3600.0;
                if (mx > max) max = mx;
                if (mx > OVER_KMH) over += SLOT_S;
                if (m) drive += SLOT_S; else stop += SLOT_S;
            }
            if (m) {
                if (tA < 0) { tA = i; tDrive = 0; tDist = 0; tMax = 0; }
                tB = i;
                gap = 0;
                tDrive += SLOT_S;
                tDist += u(a[i * REC]) * SLOT_S / 3600.0;
                tMax = Math.max(tMax, u(a[i * REC + 1]));
            } else if (tA >= 0) {
                if (h) tDist += u(a[i * REC]) * SLOT_S / 3600.0;
                gap += SLOT_S;
                if (gap >= PAUSE_S) { addTrip(trips, tA, tB, tDrive, tDist, tMax); cont = Math.max(cont, tDrive); tA = -1; gap = 0; }
            }
        }
        if (tA >= 0) { addTrip(trips, tA, tB, tDrive, tDist, tMax); cont = Math.max(cont, tDrive); }
        int rest = 0;
        for (int k = 1; k < trips.length(); k++) rest += (trips.getJSONObject(k).getInt("a") - trips.getJSONObject(k - 1).getInt("b")) * 60;
        o.put("drive", drive).put("stop", stop).put("dist", Math.round(dist * 10) / 10.0).put("max", max).put("over", over)
            .put("avg", drive > 0 ? Math.round(dist / (drive / 3600.0)) : 0)
            .put("first", first < 0 ? -1 : first * SLOT_S / 60).put("last", last < 0 ? -1 : (last + 1) * SLOT_S / 60)
            .put("cont", cont).put("rest", rest).put("trips", trips);
        if (!today && a != null) cache.put(day, o);
        return o;
    }

    private static void addTrip(JSONArray t, int a, int b, int drive, double dist, int max) throws Exception {
        t.put(new JSONObject().put("a", a * SLOT_S / 60).put("b", (b + 1) * SLOT_S / 60).put("drive", drive)
            .put("dist", Math.round(dist * 10) / 10.0).put("max", max));
    }

    /**
     * Curva do dia minuto a minuto para o grafico: trechos com carro ligado [inicio (min), "hex"], cada
     * minuto = 2 hex da velocidade maxima das faixas daquele minuto. Minutos sem dado ficam de fora.
     */
    static synchronized JSONArray trace(Context c, String day) {
        byte[] a = read(c, day);
        JSONArray out = new JSONArray();
        if (a == null) return out;
        int per = 60 / SLOT_S;
        StringBuilder sb = null;
        int start = -1;
        for (int m = 0; m < 1440; m++) {
            int v = -1;
            for (int k = 0; k < per; k++) {
                int i = m * per + k;
                if (has(a, i)) v = Math.max(v, u(a[i * REC + 1]));
            }
            if (v < 0) {
                if (sb != null) { out.put(new JSONArray().put(start).put(sb.toString())); sb = null; }
                continue;
            }
            if (sb == null) { sb = new StringBuilder(); start = m; }
            sb.append(String.format(Locale.ROOT, "%02x", Math.min(254, v)));
        }
        if (sb != null) out.put(new JSONArray().put(start).put(sb.toString()));
        return out;
    }

    /** Rotacao minuto a minuto (mesmo formato do trace, valor = rpm/50). */
    static synchronized JSONArray rpmTrace(Context c, String day) {
        byte[] a = read(c, day);
        JSONArray out = new JSONArray();
        if (a == null) return out;
        int per = 60 / SLOT_S;
        StringBuilder sb = null;
        int start = -1;
        for (int m = 0; m < 1440; m++) {
            int v = -1;
            for (int k = 0; k < per; k++) {
                int i = m * per + k;
                if (has(a, i) && u(a[i * REC + 2]) != 255) v = Math.max(v, u(a[i * REC + 2]));
            }
            if (v < 0) {
                if (sb != null) { out.put(new JSONArray().put(start).put(sb.toString())); sb = null; }
                continue;
            }
            if (sb == null) { sb = new StringBuilder(); start = m; }
            sb.append(String.format(Locale.ROOT, "%02x", v));
        }
        if (sb != null) out.put(new JSONArray().put(start).put(sb.toString()));
        return out;
    }

    /** Agora: velocidade, rotacao, estado e quanto tempo esta dirigindo sem pausa. */
    static synchronized JSONObject live(Context c) throws Exception {
        long now = System.currentTimeMillis();
        JSONObject o = new JSONObject();
        boolean on = now - lastData < 15000 && !Float.isNaN(liveV);
        o.put("on", on).put("since", lastData);
        if (on) {
            o.put("v", Math.round(liveV));
            if (!Float.isNaN(liveR)) o.put("rpm", Math.round(liveR));
            o.put("state", liveV >= MOVE_KMH ? "drive" : "stop");
        } else o.put("state", "off");
        return o;
    }

    /** Pagina do tacografo na central (ponte CarHome.tacho(dia)). */
    static String pageJson(Context c, String day) {
        try {
            JSONObject o = new JSONObject();
            List<String> ds = days(c);
            String today = dayOf(System.currentTimeMillis());
            if (day == null || day.isEmpty()) day = today;
            JSONArray list = new JSONArray();
            for (int i = 0; i < ds.size() && i < 30; i++) list.put(slim(summary(c, ds.get(i))));
            o.put("days", list).put("today", today).put("day", day);
            o.put("sum", summary(c, day)).put("trace", trace(c, day)).put("rpm", rpmTrace(c, day));
            o.put("live", live(c)).put("enabled", enabled(c)).put("since", ds.isEmpty() ? today : ds.get(ds.size() - 1));
            o.put("bg", TachoService.running);
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }

    private static JSONObject slim(JSONObject s) throws Exception {
        JSONObject o = new JSONObject(s.toString());
        o.put("trips", s.getJSONArray("trips").length());
        return o;
    }

    /** Para o celular (info.tacho): resumo dos ultimos 30 dias e a curva dos ultimos 7. */
    static JSONObject forPhone(Context c) {
        JSONObject o = new JSONObject();
        try {
            List<String> ds = days(c);
            JSONArray list = new JSONArray();
            JSONObject traces = new JSONObject();
            for (int i = 0; i < ds.size() && i < 30; i++) {
                JSONObject s = summary(c, ds.get(i));
                list.put(s);
                if (i < 7) traces.put(ds.get(i), trace(c, ds.get(i)));
            }
            o.put("days", list).put("trace", traces).put("at", System.currentTimeMillis());
        } catch (Exception ignored) {}
        return o;
    }

    /** Apaga tudo o que o tacografo gravou. */
    static synchronized void clear(Context c) {
        curDay = null;
        curSlot = -1;
        n = 0;
        cache.clear();
        File[] fs = dir(c).listFiles();
        if (fs != null) for (File f : fs) f.delete();
        Remote.get(c).infoChanged();
    }

    /** Ultima leitura recebida (o servico de fundo so le quando ninguem mais esta lendo). */
    static long lastFeed() { return lastFeed; }
}
