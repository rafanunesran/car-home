package com.rafa.carhome;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Controle pelo celular (Firebase Realtime Database, pela API REST: sem SDK).
 *
 * A central entra como usuario anonimo (nao precisa de login) e so conversa com celulares pareados
 * por um codigo de 6 digitos. Estrutura no banco:
 *   /pair/{codigo}          {car, created}           codigo vale 10 minutos
 *   /cars/{car}/owners/{u}  codigo usado no pareamento (escrito pelo celular)
 *   /cars/{car}/live        valores dos manometros, erros e musica (escrito pela central)
 *   /cars/{car}/info        manometros configurados, sensores, playlists, enderecos (escrito pela central)
 *   /cars/{car}/cmd/{id}    comandos do celular; a central executa e apaga
 * Com o celular aberto (comando "watch" a cada 25 s) a central manda os valores a cada 3 s;
 * sem ninguem olhando, so a cada 2 minutos (gasta pouca internet).
 */
final class Remote {

    static final String CONFIG_FILE = "remote.json";
    private static final long LIVE_FAST = 3000, LIVE_SLOW = 120000, WATCH_WINDOW = 70000;

    private static Remote instance;
    static synchronized Remote get(Context c) {
        if (instance == null) instance = new Remote(c.getApplicationContext());
        return instance;
    }

    /** Avisado (na thread da tela) quando o celular muda os manometros. */
    static volatile Runnable onGaugesChanged;
    /** Avisado (na thread da tela) quando o estado do pareamento muda; usado pelo menu. */
    static volatile Runnable onStatus;

    private final Context c;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Thread worker, stream;
    private volatile boolean running;
    private String idToken;
    private long tokenAt;
    private final Set<String> done = new HashSet<>();

    // ultimo retrato do carro (preenchido por Bars)
    private volatile List<Prefs.Gauge> lastGauges;
    private volatile float[] lastValues;
    private volatile int obdState = -1;
    private volatile long lastWatch, lastLive, infoDirtyAt = 1;
    volatile String status = "";
    volatile String pairCode;
    private volatile long pairUntil;

    private Remote(Context c) { this.c = c; }

    private SharedPreferences sp() { return Prefs.get(c); }

    static boolean enabled(Context c) { return Prefs.get(c).getBoolean("remote_on", true); }
    static boolean paired(Context c) { return Prefs.get(c).getBoolean("remote_paired", false); }
    String apiKey() { return sp().getString("fb_api", ""); }
    String dbUrl() { String u = sp().getString("fb_db", ""); return u.endsWith("/") ? u.substring(0, u.length() - 1) : u; }
    boolean configured() { return !apiKey().isEmpty() && !dbUrl().isEmpty(); }
    String carId() { return sp().getString("fb_uid", ""); }

    // ================================================================ ciclo

    /** 9.8: cada start() tem um numero; a linha antiga (ainda dormindo depois de um stop) sai sozinha
     *  em vez de rodar junto com a nova (desligar e ligar o controle rapido criava duas). */
    private volatile int gen;

    synchronized void start() {
        if (running || !enabled(c)) return;
        running = true;
        final int my = ++gen;
        worker = new Thread(new Runnable() { @Override public void run() { loop(my); } }, "carhome-remote");
        worker.start();
    }

    synchronized void stop() {
        running = false;
        poke();
        closeStream();
        worker = null;
        stream = null;
    }

    /** Valores dos manometros, na ordem da lista (chamado pela leitura do OBD2). */
    void feed(List<Prefs.Gauge> gs, float[] values, int state) {
        lastGauges = gs;
        lastValues = values;
        obdState = state;
    }

    /** Algo mudou nas configuracoes que o celular mostra (manometros, playlists, enderecos). */
    void infoChanged() { infoDirtyAt = System.currentTimeMillis(); }

    /** Tanque mudou na central ("Enchi o tanque"): manda ao celular ja, sem esperar os 2 min. */
    void tankChanged() { lastLive = 0; infoDirtyAt = System.currentTimeMillis(); poke(); }

    /** 9.0: km conferido com o carro ao ligar: manda ao celular ja (se estiver sem internet, assim que voltar). */
    void odoChanged() { lastLive = 0; infoDirtyAt = System.currentTimeMillis(); poke(); }

    /** 10.2: algo que o celular mostra ao vivo mudou agora. */
    void liveSoon() { lastLive = 0; poke(); }

    /** 10.2: ha um celular com o app aberto olhando. */
    static boolean watched() {
        Remote r = instance;
        return r != null && System.currentTimeMillis() - r.lastWatch < WATCH_WINDOW;
    }

    private void putOdo(JSONObject o) throws Exception {
        double odo = Manut.odo(c);
        if (Double.isNaN(odo)) return;
        o.put("odo", Manut.panelKm(odo));
        o.put("odoAt", System.currentTimeMillis());
        o.put("odoSrc", Manut.odoSrc(c));
        long chk = Manut.odoCheckedAt(c);
        if (chk > 0) o.put("odoChk", chk);
    }

    private void loop(int my) {
        long lastConfig = 0;
        while (running && my == gen) {
            try {
                if (System.currentTimeMillis() - lastConfig > 6 * 3600000L || !configured()) {
                    loadConfig();
                    lastConfig = System.currentTimeMillis();
                }
                if (!configured()) { setStatus("Aguardando a configuração do Firebase no site"); sleep(60000); continue; }
                token();
                boolean pairing = pairCode != null && System.currentTimeMillis() < pairUntil;
                if (pairing) checkOwners();
                if (!paired(c)) {
                    setStatus(pairing ? "Esperando o celular digitar o código" : "Nenhum celular pareado");
                    sleep(pairing ? 2000 : 15000);
                    continue;
                }
                if (stream == null || !stream.isAlive()) startStream();
                if (infoDirtyAt > 0) {
                    long dirty = infoDirtyAt;
                    infoDirtyAt = 0;
                    // 9.0: sem internet agora? tenta de novo assim que voltar (antes a mudanca se perdia)
                    try { publishInfo(); } catch (Exception e) { if (infoDirtyAt == 0) infoDirtyAt = dirty; throw e; }
                }
                long now = System.currentTimeMillis();
                if (Manut.hasUnsent(c) && now - lastEventSync > 60000L) { lastEventSync = now; syncEvents(); }
                // 9.4: modelo do carro cadastrado pela placa (versao FIPE) -> tipo de cambio da marcha
                if (now - lastModelSync > (sp().contains("car_model") ? 6 * 3600000L : 5 * 60000L)) { lastModelSync = now; syncCarModel(); }
                boolean watched = now - lastWatch < WATCH_WINDOW;
                if (now - lastLive >= (watched ? LIVE_FAST : LIVE_SLOW)) {
                    lastLive = now;
                    try { publishLive(); } catch (Exception e) { lastLive = 0; throw e; }
                }
                setStatus(watched ? "Celular conectado agora" : "Pareado · celular fechado");
                sleep(500);
            } catch (AuthException e) {
                idToken = null;
                setStatus("Erro de acesso ao Firebase: " + e.getMessage());
                sleep(30000);
            } catch (Exception e) {
                setStatus("Sem internet ou Firebase fora do ar");
                sleep(20000);
            }
        }
    }

    private final Object lock = new Object();
    private volatile HttpURLConnection streamConn;

    /** Espera ate ms ou ate alguem chamar poke(). */
    private void sleep(long ms) {
        synchronized (lock) { try { lock.wait(ms); } catch (InterruptedException ignored) {} }
    }

    private void poke() { synchronized (lock) { lock.notifyAll(); } }

    private void closeStream() {
        HttpURLConnection h = streamConn;
        if (h != null) try { h.disconnect(); } catch (Exception ignored) {}
    }

    private void setStatus(String s) {
        if (s.equals(status)) return;
        status = s;
        Runnable r = onStatus;
        if (r != null) ui.post(r);
    }

    /** Le apiKey e databaseURL de remote.json no site de atualizacao (mesmo lugar do version.json). */
    private void loadConfig() {
        try {
            JSONObject o = new JSONObject(http("GET", Updater.base(c) + CONFIG_FILE, null, null));
            String key = o.optString("apiKey", ""), db = o.optString("databaseURL", "");
            if (!key.isEmpty() && !db.isEmpty()) {
                if (!key.equals(apiKey())) sp().edit().remove("fb_refresh").remove("fb_uid").apply(); // outro projeto
                sp().edit().putString("fb_api", key).putString("fb_db", db).apply();
            }
        } catch (Exception ignored) {}
    }

    // ================================================================ login anonimo

    private static final class AuthException extends Exception { AuthException(String m) { super(m); } }

    private synchronized String token() throws Exception {
        if (idToken != null && System.currentTimeMillis() - tokenAt < 50 * 60000L) return idToken;
        String refresh = sp().getString("fb_refresh", "");
        JSONObject r;
        if (refresh.isEmpty()) {
            r = new JSONObject(http("POST", "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=" + apiKey(),
                "{\"returnSecureToken\":true}", "application/json"));
            sp().edit().putString("fb_refresh", r.getString("refreshToken")).putString("fb_uid", r.getString("localId"))
                .putBoolean("remote_paired", false).apply();
            idToken = r.getString("idToken");
        } else {
            try {
                r = new JSONObject(http("POST", "https://securetoken.googleapis.com/v1/token?key=" + apiKey(),
                    "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(refresh, "UTF-8"), "application/x-www-form-urlencoded"));
            } catch (AuthException e) {
                sp().edit().remove("fb_refresh").apply(); // conta anonima apagada: cria outra (precisa parear de novo)
                throw e;
            }
            idToken = r.getString("id_token");
            sp().edit().putString("fb_refresh", r.getString("refresh_token")).putString("fb_uid", r.getString("user_id")).apply();
        }
        tokenAt = System.currentTimeMillis();
        return idToken;
    }

    // ================================================================ conta do dono (aba Carro na central)
    // O celular pareado manda a sessao da conta (cmd "login"); a aba Carro da central usa os mesmos dados.

    private String accToken;
    private long accAt;
    private volatile long lastEventSync;

    void syncSoon() { lastEventSync = 0; poke(); }

    private String accUrl(String path) throws Exception {
        return dbUrl() + "/" + path + ".json?auth=" + URLEncoder.encode(accountToken(), "UTF-8");
    }

    /**
     * Abastecimentos e servicos marcados na central vao direto para os gastos/historico da conta
     * (sem depender do celular estar aberto). Acha o carro da garagem ligado a esta central; se a
     * conta tem um carro so e ele ainda nao esta ligado, liga. Marca imported/{id} para o celular
     * nao lancar de novo. Sem internet, tenta de novo depois.
     */
    private void syncEvents() {
        try {
            if (!hasAccount() || accountToken().isEmpty()) return;
            String uid = accountUid();
            String vid = garageVid(uid);
            if (vid == null) { setStatus("Aba Carro: marque no celular qual carro é desta central (✎)"); return; }
            String base = "users/" + uid + "/garage/" + vid + "/";
            JSONArray evs = Manut.events(c);
            for (int i = 0; i < evs.length(); i++) {
                JSONObject e = evs.getJSONObject(i);
                if (e.optBoolean("sent")) continue;
                String id = e.getString("id");
                String done = http("GET", accUrl(base + "imported/" + id), null, null).trim();
                if (!"true".equals(done)) {
                    JSONObject g = new JSONObject();
                    if ("fuel".equals(e.optString("t"))) {
                        double l = e.optDouble("litros", 0), p = e.optDouble("preco", 0);
                        double v = e.optDouble("valor", 0);
                        if (v <= 0 && l > 0 && p > 0) v = Math.round(l * p * 100) / 100.0;
                        g.put("data", e.optString("data")).put("cat", "comb").put("valor", v).put("cheio", true)
                            .put("comb", e.optString("comb", "Gasolina")).put("desc", "Marcado na central")
                            .put("at", new JSONObject().put(".sv", "timestamp"));
                        if (l > 0) g.put("litros", l);
                        if (p > 0) g.put("preco", p); else if (v > 0 && l > 0) g.put("preco", Math.round(v / l * 1000) / 1000.0);
                        if (e.has("km")) g.put("km", e.get("km"));
                        http("PUT", accUrl(base + "gastos/" + id), g.toString(), "application/json");
                    } else if ("done".equals(e.optString("t"))) {
                        String item = e.optString("item");
                        String nome = http("GET", accUrl(base + "plano/" + item + "/nome"), null, null);
                        nome = nome == null ? "" : nome.trim();
                        boolean temItem = nome.startsWith("\"");
                        if (temItem) g.put("desc", new JSONArray("[" + nome + "]").getString(0) + " (marcado na central)");
                        g.put("data", e.optString("data")).put("itens", new JSONArray().put(item)).put("valor", 0)
                            .put("at", new JSONObject().put(".sv", "timestamp"));
                        if (!g.has("desc")) g.put("desc", "Marcado na central");
                        if (e.has("km")) g.put("km", e.get("km"));
                        http("PUT", accUrl(base + "servicos/" + id), g.toString(), "application/json");
                        if (temItem) {
                            http("PUT", accUrl(base + "plano/" + item + "/lastDate"), JSONObject.quote(e.optString("data")), "application/json");
                            if (e.has("km")) http("PUT", accUrl(base + "plano/" + item + "/lastKm"), String.valueOf(e.get("km")), "application/json");
                        }
                    }
                    http("PUT", accUrl(base + "imported/" + id), "true", "application/json");
                }
                Manut.markSent(c, id);
            }
        } catch (Exception e) {
            // sem internet ou sem acesso: tenta de novo no proximo minuto
        }
    }

    private volatile long lastModelSync;

    /** Carro da garagem da conta ligado a esta central (liga sozinho se a conta tem um so), ou null. */
    private String garageVid(String uid) throws Exception {
        String r = http("GET", dbUrl() + "/users/" + uid + "/garage.json?shallow=true&auth="
            + URLEncoder.encode(accountToken(), "UTF-8"), null, null);
        r = r == null ? "" : r.trim();
        JSONObject keys = new JSONObject(r.isEmpty() || r.equals("null") ? "{}" : r);
        String vid = null;
        java.util.Iterator<String> it = keys.keys();
        int n = 0;
        String only = null;
        while (it.hasNext()) {
            String k = it.next();
            n++;
            only = k;
            String car = http("GET", accUrl("users/" + uid + "/garage/" + k + "/car"), null, null).trim();
            if (car.equals("\"" + carId() + "\"")) { vid = k; break; }
        }
        if (vid == null && n == 1) {
            vid = only;
            http("PUT", accUrl("users/" + uid + "/garage/" + vid + "/car"), JSONObject.quote(carId()), "application/json");
        }
        return vid;
    }

    /**
     * 9.4: le o modelo do carro cadastrado na conta (nome da garagem e versao FIPE achada pela placa,
     * ex. "Tiida S 1.8/1.8 Flex Fuel 16V Mec. 5p") e guarda em car_model; a Marcha usa para saber
     * se o cambio e manual ou automatico e quantas marchas tem.
     */
    private void syncCarModel() {
        try {
            if (!hasAccount() || accountToken().isEmpty()) return;
            String uid = accountUid();
            String vid = garageVid(uid);
            if (vid == null) return;
            // campo a campo: o carro inteiro traz fotos dos documentos
            String base = "users/" + uid + "/garage/" + vid + "/";
            String brand = str(http("GET", accUrl(base + "fipe/brandName"), null, null));
            String model = str(http("GET", accUrl(base + "fipe/modelName"), null, null));
            String year = str(http("GET", accUrl(base + "fipe/yearName"), null, null));
            String name = str(http("GET", accUrl(base + "nome"), null, null));
            String plate = str(http("GET", accUrl(base + "placa"), null, null));
            String full = model.isEmpty() ? name : (brand + " " + model + (year.isEmpty() ? "" : " " + year)).trim();
            if (full.isEmpty()) return;
            if (!full.equals(sp().getString("car_model", null))) {
                sp().edit().putString("car_model", full).putString("car_plate", plate).apply();
                Gear.modelChanged(c);
            }
        } catch (Exception e) {
            // sem internet: tenta de novo depois
        }
    }

    /** Texto de uma resposta JSON do Firebase ("..." ou null). */
    private static String str(String json) {
        if (json == null) return "";
        json = json.trim();
        if (!json.startsWith("\"")) return "";
        try { return new JSONArray("[" + json + "]").getString(0).trim(); } catch (Exception e) { return ""; }
    }

    boolean hasAccount() { return !sp().getString("acc_rt", "").isEmpty(); }
    String accountUid() { return sp().getString("acc_uid", ""); }
    String accountEmail() { return sp().getString("acc_email", ""); }

    synchronized String accountToken() throws Exception {
        if (accToken != null && System.currentTimeMillis() - accAt < 50 * 60000L) return accToken;
        String rt = sp().getString("acc_rt", "");
        if (rt.isEmpty() || !configured()) return "";
        JSONObject r;
        try {
            r = new JSONObject(http("POST", "https://securetoken.googleapis.com/v1/token?key=" + apiKey(),
                "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(rt, "UTF-8"), "application/x-www-form-urlencoded"));
        } catch (AuthException e) { forgetAccount(); return ""; }
        accToken = r.getString("id_token");
        accAt = System.currentTimeMillis();
        sp().edit().putString("acc_rt", r.getString("refresh_token")).putString("acc_uid", r.getString("user_id")).apply();
        return accToken;
    }

    synchronized void forgetAccount() {
        accToken = null;
        sp().edit().remove("acc_rt").remove("acc_uid").remove("acc_email").apply();
    }

    private synchronized void setAccount(JSONObject cmd) {
        String rt = cmd.optString("rt", "");
        if (rt.isEmpty() || rt.equals(sp().getString("acc_rt", ""))) return;
        accToken = null;
        sp().edit().putString("acc_rt", rt).putString("acc_uid", cmd.optString("uid", "")).putString("acc_email", cmd.optString("email", "")).apply();
    }

    private String url(String path) throws Exception {
        return dbUrl() + "/" + path + ".json?auth=" + token();
    }

    // ================================================================ pareamento

    /** Cria um codigo novo de 6 digitos (vale 10 minutos). Roda fora da thread da tela. */
    void newPairCode(final Runnable after) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    token();
                    String code = String.format(Locale.ROOT, "%06d", new SecureRandom().nextInt(1000000));
                    JSONObject o = new JSONObject();
                    o.put("car", carId());
                    o.put("created", new JSONObject().put(".sv", "timestamp"));
                    http("PUT", url("pair/" + code), o.toString(), "application/json");
                    pairCode = code;
                    pairUntil = System.currentTimeMillis() + 10 * 60000L;
                    infoDirtyAt = 1;
                    restartWorkerIfNeeded();
                    poke();
                } catch (Exception e) {
                    pairCode = null;
                    setStatus(configured() ? "Sem internet: não deu para criar o código" : "Firebase ainda não configurado no site");
                }
                ui.post(after);
            }
        }).start();
    }

    private synchronized void restartWorkerIfNeeded() {
        if (worker == null || !worker.isAlive()) {
            running = false;
            start();
        }
    }

    boolean pairing() { return pairCode != null && System.currentTimeMillis() < pairUntil; }

    private void checkOwners() throws Exception {
        String s = http("GET", url("cars/" + carId() + "/owners") + "&shallow=true", null, null);
        boolean has = s != null && !s.trim().equals("null");
        if (has && !paired(c)) {
            sp().edit().putBoolean("remote_paired", true).apply();
            pairCode = null;
            infoDirtyAt = 1;
            lastWatch = System.currentTimeMillis();
        }
    }

    /** Tira todos os celulares (eles precisam de um codigo novo para voltar). */
    void unpair(final Runnable after) {
        new Thread(new Runnable() {
            @Override public void run() {
                try { http("DELETE", url("cars/" + carId() + "/owners"), null, null); } catch (Exception ignored) {}
                sp().edit().putBoolean("remote_paired", false).apply();
                closeStream();
                setStatus("Nenhum celular pareado");
                ui.post(after);
            }
        }).start();
    }

    // ================================================================ envio

    private void publishLive() throws Exception {
        JSONObject o = new JSONObject();
        o.put("ts", new JSONObject().put(".sv", "timestamp"));
        o.put("obd", obdState);
        o.put("direct", Prefs.direct(c));
        JSONArray g = new JSONArray();
        List<Prefs.Gauge> gs = lastGauges;
        float[] v = lastValues;
        if (gs == null) gs = Prefs.gauges(c);
        for (int i = 0; i < gs.size(); i++) {
            Prefs.Gauge x = gs.get(i);
            JSONObject j = new JSONObject();
            j.put("name", x.name);
            j.put("unit", x.unit);
            float val = v != null && i < v.length ? v[i] : Float.NaN;
            // tanque (TK_*): o valor fica guardado na central, mesmo com o OBD2 desligado
            if (Float.isNaN(val) && Tank.isTank(x.id)) val = Tank.value(c, x.id);
            boolean fresh = !Float.isNaN(val) && !Float.isInfinite(val);
            String lk = "rl_v_" + x.id, lt = "rl_t_" + x.id;
            if (fresh) {
                // guarda o ultimo valor lido: o celular continua vendo depois que o carro desliga
                if (sp().getFloat(lk, Float.NaN) != val) sp().edit().putFloat(lk, val).putLong(lt, System.currentTimeMillis()).apply();
                else if (System.currentTimeMillis() - sp().getLong(lt, 0) > 60000L) sp().edit().putLong(lt, System.currentTimeMillis()).apply();
            } else if (sp().contains(lk)) {
                val = sp().getFloat(lk, Float.NaN);
                if (!Float.isNaN(val)) { j.put("old", true); j.put("at", sp().getLong(lt, 0)); }
            }
            if (!Float.isNaN(val) && !Float.isInfinite(val)) {
                j.put("v", Math.round(val * 100) / 100.0);
                int z = x.zone(val);
                if (z >= 0) j.put("zone", z);
            }
            j.put("fmt", x.fmt);
            // 9.4: marcha (0 = N) e a seta da marcha ideal
            if (Gear.GEAR.equals(x.id)) { j.put("gear", true); if (!j.has("old")) Gear.put(j); }
            g.put(j);
        }
        o.put("gauges", g);
        DtcWatch.Result r = DtcWatch.last(c);
        if (r != null) {
            JSONObject d = new JSONObject();
            d.put("when", r.when);
            JSONArray codes = new JSONArray();
            List<String> seen = new ArrayList<>();
            addCodes(codes, seen, r.stored, "gravado");
            addCodes(codes, seen, r.pending, "pendente");
            addCodes(codes, seen, r.perm, "permanente");
            d.put("codes", codes);
            if (r.mil != null && r.mil.length > 0) d.put("mil", r.mil[0] != 0);
            o.put("dtc", d);
        }
        o.put("tank", tankLive());
        // 10.1: resultado do ultimo "Apagar erros" pedido pelo celular
        if (sp().contains("clr_id")) o.put("clr", new JSONObject().put("id", sp().getString("clr_id", ""))
            .put("st", sp().getString("clr_st", "")).put("msg", sp().getString("clr_msg", "")).put("at", sp().getLong("clr_at", 0)));
        // 9.0: todos os sensores com o ultimo valor lido (o celular ve mesmo com o carro desligado)
        JSONArray all = LiveSensors.remote(c);
        if (all.length() > 0) o.put("sensors", all);
        o.put("media", media());
        o.put("route", WazeResume.live(c));
        o.put("mid", HomeActivity.spotifyOnMiddle ? "spotify" : "waze");
        putOdo(o);
        http("PUT", url("cars/" + carId() + "/live"), o.toString(), "application/json");
    }

    private static void addCodes(JSONArray out, List<String> seen, List<String> l, String kind) throws Exception {
        if (l == null) return;
        for (String code : l) {
            if (seen.contains(code)) continue;
            seen.add(code);
            out.put(new JSONObject().put("code", code).put("desc", Dtc.describe(code)).put("kind", kind));
        }
    }

    private JSONObject media() throws Exception {
        JSONObject m = new JSONObject();
        if (!MediaListener.isAllowed(c)) { m.put("allowed", false); return m; }
        MediaController mc = MediaListener.current(c);
        MediaMetadata md = mc == null ? null : mc.getMetadata();
        if (md != null) {
            m.put("title", nz(md.getString(MediaMetadata.METADATA_KEY_TITLE)));
            m.put("artist", nz(md.getString(MediaMetadata.METADATA_KEY_ARTIST)));
            m.put("album", nz(md.getString(MediaMetadata.METADATA_KEY_ALBUM)));
            String art = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
            if (art == null) art = md.getString(MediaMetadata.METADATA_KEY_ART_URI);
            if (art != null && art.startsWith("http")) m.put("art", art);
        }
        // sem musica agora (carro religando): manda a ultima que tocou, para o celular nao ficar vazio
        if (md != null && m.optString("title").length() > 0) {
            if (!m.optString("title").equals(sp().getString("rl_m_title", "")) || !m.optString("art").equals(sp().getString("rl_m_art", "")))
                sp().edit().putString("rl_m_title", m.optString("title")).putString("rl_m_artist", m.optString("artist"))
                .putString("rl_m_art", m.optString("art")).apply();
        } else if (sp().contains("rl_m_title")) {
            m.put("title", sp().getString("rl_m_title", ""));
            m.put("artist", sp().getString("rl_m_artist", ""));
            String a = sp().getString("rl_m_art", "");
            if (a.length() > 0) m.put("art", a);
            m.put("old", true);
        }
        PlaybackState st = mc == null ? null : mc.getPlaybackState();
        m.put("playing", st != null && st.getState() == PlaybackState.STATE_PLAYING);
        m.put("app", mc == null ? "" : mc.getPackageName());
        return m;
    }

    private static String nz(String s) { return s == null ? "" : s; }

    /** Key de um manometro para o celular: o PID padrao (0D, 0C, RV, TK_AVG...) ou o id do Torque. */
    static String key(Prefs.Gauge g, boolean direct) {
        if (direct || Tank.isTank(g.id)) return g.id;
        ObdDirect.Pid p = Sensors.standardPid(g.id);
        if (p != null) return p.id;
        if (g.id.startsWith("?")) {
            String h = g.id.substring(1).toUpperCase(Locale.ROOT);
            if ("FF1238".equals(h)) return ObdDirect.VOLT_ID;
            return h;
        }
        return g.id;
    }

    private void publishInfo() throws Exception {
        boolean direct = Prefs.direct(c);
        JSONObject o = new JSONObject();
        o.put("name", sp().getString("car_name", "Nissan Tiida 2012"));
        o.put("version", Updater.currentName(c));
        o.put("direct", direct);
        List<Prefs.Gauge> gs = Prefs.gauges(c);
        o.put("layout", Prefs.gaugeLayout(c));
        o.put("hero", Prefs.heroIndex(c, gs));
        JSONArray g = new JSONArray();
        for (Prefs.Gauge x : gs) {
            g.put(new JSONObject().put("key", key(x, direct)).put("name", x.name).put("unit", x.unit)
                .put("style", x.style).put("fmt", x.fmt));
        }
        o.put("gauges", g);
        JSONArray sensors = new JSONArray();
        for (ObdDirect.Pid p : ObdDirect.PIDS.values())
            sensors.put(new JSONObject().put("key", p.id).put("name", p.name).put("short", p.shortName).put("unit", p.unit));
        for (ObdDirect.Pid p : Tank.sensors())
            sensors.put(new JSONObject().put("key", p.id).put("name", p.name).put("short", p.shortName).put("unit", p.unit));
        o.put("sensors", sensors);
        o.put("styles", new JSONArray(java.util.Arrays.asList(GaugeSetupActivity.STYLE_NAMES)));
        o.put("layouts", new JSONArray(java.util.Arrays.asList(GaugeSetupActivity.LAYOUT_NAMES)));
        JSONArray pl = new JSONArray();
        for (String[] p : Prefs.playlists(c)) pl.put(new JSONObject().put("name", p[0]).put("uri", p[1]));
        o.put("playlists", pl);
        JSONObject places = new JSONObject();
        places.put("home", sp().getString("addr_home", ""));
        places.put("work", sp().getString("addr_work", ""));
        o.put("places", places);
        o.put("events", Manut.events(c));
        o.put("dtcLog", DtcHistory.all(c));
        o.put("tacho", Tacho.forPhone(c)); // 10.0
        putOdo(o);
        http("PUT", url("cars/" + carId() + "/info"), o.toString(), "application/json");
    }

    // ================================================================ comandos (streaming)

    private void startStream() {
        stream = new Thread(new Runnable() {
            @Override public void run() {
                while (running && paired(c)) {
                    try { listen(); }
                    catch (Exception e) { if (running) sleep(10000); }
                }
            }
        }, "carhome-remote-cmd");
        stream.start();
    }

    private void listen() throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url("cars/" + carId() + "/cmd")).openConnection();
        h.setRequestProperty("Accept", "text/event-stream");
        h.setConnectTimeout(15000);
        h.setReadTimeout(75000); // o Firebase manda keep-alive a cada 30 s
        h.setInstanceFollowRedirects(true);
        streamConn = h;
        try {
            if (h.getResponseCode() == 401) { idToken = null; throw new AuthException("401"); }
            BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"));
            String event = null, line;
            while (running && (line = r.readLine()) != null) {
                if (line.startsWith("event:")) event = line.substring(6).trim();
                else if (line.startsWith("data:")) {
                    String data = line.substring(5).trim();
                    if ("auth_revoked".equals(event) || "cancel".equals(event)) { idToken = null; return; }
                    if ("put".equals(event) || "patch".equals(event)) onStreamData(data);
                }
            }
        } finally {
            streamConn = null;
            h.disconnect();
        }
        if (System.currentTimeMillis() - tokenAt > 50 * 60000L) idToken = null;
    }

    private void onStreamData(String data) {
        try {
            JSONObject o = new JSONObject(data);
            String path = o.optString("path", "/");
            Object d = o.opt("data");
            if (d == null || d == JSONObject.NULL) return;
            if ("/".equals(path)) {
                if (!(d instanceof JSONObject)) return;
                JSONObject all = (JSONObject) d;
                Iterator<String> it = all.keys();
                while (it.hasNext()) {
                    String id = it.next();
                    Object cmd = all.opt(id);
                    if (cmd instanceof JSONObject) handle(id, (JSONObject) cmd);
                }
            } else if (d instanceof JSONObject) {
                String id = path.substring(1);
                if (id.contains("/")) return;
                handle(id, (JSONObject) d);
            }
        } catch (Exception ignored) {}
    }

    private void handle(String id, JSONObject cmd) {
        if (!done.add(id)) return;
        try {
            long at = cmd.optLong("at", 0);
            boolean fresh = at == 0 || Math.abs(System.currentTimeMillis() - at) < 5 * 60000L;
            String t = cmd.optString("t", "");
            // bateria do celular chega sozinha a cada 1 min: nao conta como "celular olhando"
            if (!"phone".equals(t)) lastWatch = System.currentTimeMillis();
            if (fresh) {
                if ("watch".equals(t)) { lastLive = 0; }
                else if ("nav".equals(t)) navigate(cmd);
                else if ("media".equals(t)) media(cmd.optString("a", "toggle"));
                else if ("play".equals(t)) play(cmd.optString("uri", ""));
                else if ("open".equals(t)) home("spotify".equals(cmd.optString("a")) ? "spotify" : "map");
                else if ("shot".equals(t)) shareWaze();
                else if ("gauges".equals(t)) applyGauges(cmd);
                else if ("setup".equals(t)) applySetup(cmd);
                else if ("refresh".equals(t)) { infoDirtyAt = 1; lastLive = 0; }
                else if ("manut".equals(t)) { Manut.apply(c, cmd); lastLive = 0; }
                else if ("login".equals(t)) setAccount(cmd);
                else if ("tankfull".equals(t)) tankFull(cmd);
                else if ("dtcclear".equals(t)) clearDtcs(id);
                else if ("phone".equals(t)) PhoneBattery.update(cmd.optBoolean("on", true), cmd.optInt("lvl", -1), cmd.optBoolean("chg", false));
            }
        } catch (Exception ignored) {}
        try { http("DELETE", url("cars/" + carId() + "/cmd/" + id), null, null); } catch (Exception ignored) {}
        if (done.size() > 500) done.clear();
    }

    /** Estado do tanque da central (8.1): o celular mostra sempre, com ou sem manometro do tanque. */
    private JSONObject tankLive() throws Exception {
        JSONObject t = new JSONObject();
        float cap = Tank.capacity(c);
        t.put("cap", Math.round(cap * 10) / 10.0);
        t.put("fuel", Tank.fuel(c) == Tank.ETANOL ? "Etanol" : "Gasolina");
        boolean act = Tank.active(c);
        t.put("active", act);
        if (act) t.put("since", Tank.fillTime(c));
        String[][] ks = {{"left", Tank.LEFT}, {"avg", Tank.AVG}, {"range", Tank.RANGE}, {"dist", Tank.DIST}, {"used", Tank.USED}, {"inst", Tank.INST}};
        for (String[] k : ks) {
            float f = Tank.value(c, k[1]);
            if (!Float.isNaN(f) && !Float.isInfinite(f)) t.put(k[0], Math.round(f * 10) / 10.0);
        }
        if (t.has("left") && cap > 0) t.put("pct", Math.max(0, Math.min(100, Math.round(t.getDouble("left") / cap * 100))));
        return t;
    }

    /**
     * 10.1: "Apagar erros" pelo celular (modo 04, igual ao botao do scanner). Roda fora do laco de comandos:
     * segura a conexao direta, espera o adaptador e o carro responderem, apaga e confere os codigos de novo.
     * O resultado vai em live.clr {id, st: "run"|"ok"|"fail", msg}.
     */
    private void clearDtcs(final String id) {
        clrResult(id, "run", "A central está apagando os códigos…");
        if (!Prefs.direct(c)) {
            clrResult(id, "fail", "Apagar pelo celular só funciona com a conexão direta pelo adaptador OBD2 (na central: ⚙ › Manômetros e OBD2). No modo Torque Pro, apague pelo próprio Torque.");
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                ObdDirect obd = ObdDirect.get(c);
                obd.acquire();
                try {
                    long until = System.currentTimeMillis() + 25000;
                    while (obd.state < ObdDirect.ECU_OK && System.currentTimeMillis() < until) Thread.sleep(500);
                    if (!obd.ready()) { clrResult(id, "fail", "O adaptador OBD2 não respondeu. Ligue a ignição e tente de novo."); return; }
                    boolean ok = obd.clearDtcs();
                    if (!ok) { clrResult(id, "fail", "O carro não confirmou. Deixe o motor desligado e a ignição ligada e tente de novo."); return; }
                    DtcWatch.clear(c);
                    obd.scanDtcSoon();
                    infoDirtyAt = System.currentTimeMillis();
                    clrResult(id, "ok", "Códigos apagados. A luz da injeção deve apagar; se o defeito continuar, o código volta.");
                } catch (InterruptedException ignored) {
                } finally { obd.release(); }
            }
        }, "carhome-dtc-clear").start();
    }

    private void clrResult(String id, String st, String msg) {
        sp().edit().putString("clr_id", id).putString("clr_st", st).putString("clr_msg", msg).putLong("clr_at", System.currentTimeMillis()).apply();
        lastLive = 0;
        poke();
    }

    /** "Enchi o tanque" marcado no celular: zera o tanque (o gasto ja foi lancado pelo celular). */
    private void tankFull(JSONObject cmd) {
        double l = cmd.optDouble("litros", 0);
        int fuel = "Etanol".equals(cmd.optString("comb")) ? Tank.ETANOL : Tank.GASOLINA;
        Tank.markFull(c, fuel, l > 0 ? (float) l : Float.NaN);
        lastLive = 0;
        ui.post(new Runnable() { @Override public void run() {
            Runnable r = onGaugesChanged;
            if (r != null) r.run();
            OverlayService.refresh();
            android.widget.Toast.makeText(c, "\u26fd Tanque cheio marcado pelo celular", android.widget.Toast.LENGTH_LONG).show();
        } });
    }

    private void navigate(JSONObject cmd) {
        String payload;
        if (cmd.has("lat") && cmd.has("lon")) payload = "ll=" + cmd.optDouble("lat") + "," + cmd.optDouble("lon");
        else {
            payload = cmd.optString("q", "").trim();
            if ("home".equals(payload)) payload = sp().getString("addr_home", "");
            else if ("work".equals(payload)) payload = sp().getString("addr_work", "");
        }
        if (!payload.isEmpty()) home("nav:" + payload);
    }

    /** Traz o Car Home para a frente com uma acao (HomeActivity.handleAction). */
    private void home(String action) {
        Intent i = new Intent(c, HomeActivity.class);
        i.putExtra(HomeActivity.EXTRA_ACTION, action);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { c.startActivity(i); } catch (Exception ignored) {}
    }

    private void media(String a) {
        MediaController mc = MediaListener.current(c);
        if (mc != null) {
            MediaController.TransportControls t = mc.getTransportControls();
            if ("next".equals(a)) t.skipToNext();
            else if ("prev".equals(a)) t.skipToPrevious();
            else if ("play".equals(a)) t.play();
            else if ("pause".equals(a)) t.pause();
            else {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) t.pause(); else t.play();
            }
        } else if (!"pause".equals(a)) {
            int key = "next".equals(a) ? KeyEvent.KEYCODE_MEDIA_NEXT : "prev".equals(a) ? KeyEvent.KEYCODE_MEDIA_PREVIOUS
                : KeyEvent.KEYCODE_MEDIA_PLAY;
            MediaListener.sendKeyToSpotify(c, key);
        }
        lastLive = 0;
    }

    private void play(String uri) {
        if (!uri.startsWith("spotify:")) return;
        MediaController mc = MediaListener.current(c);
        if (mc != null && Prefs.SPOTIFY.equals(mc.getPackageName())) {
            try { mc.getTransportControls().playFromUri(Uri.parse(uri), new Bundle()); lastLive = 0; return; }
            catch (Exception ignored) {}
        }
        home("play:" + uri); // Spotify ainda fechado: abre no meio da tela, com o Car Home em volta
    }

    // ---------------------------------------------------------------- 10.2: tela do Waze no celular

    private static final long SHOT_EVERY = 3000, SHOT_WINDOW = 25000;
    private volatile long shotUntil;
    private Thread shots;

    /**
     * O celular pede "shot" a cada 10 s enquanto a tela do Waze esta aberta nele. A central manda uma foto
     * a cada 3 s em info/shot {at, img (JPEG base64) | err} e apaga quando o celular para de pedir.
     * Fica em info porque live e regravado inteiro a cada 3 s.
     */
    private synchronized void shareWaze() {
        shotUntil = System.currentTimeMillis() + SHOT_WINDOW;
        if (shots != null && shots.isAlive()) return;
        shots = new Thread(new Runnable() {
            @Override public void run() {
                String path = "cars/" + carId() + "/info/shot";
                while (sharing()) {
                    try {
                        HomeGuard.Shot s = HomeGuard.captureWaze();
                        JSONObject o = new JSONObject().put("at", new JSONObject().put(".sv", "timestamp"));
                        if (s.jpeg != null) o.put("img", android.util.Base64.encodeToString(s.jpeg, android.util.Base64.NO_WRAP));
                        else o.put("err", s.error);
                        http("PUT", url(path), o.toString(), "application/json");
                    } catch (Exception ignored) {}
                    try { Thread.sleep(SHOT_EVERY); } catch (InterruptedException e) { break; }
                }
                try { http("DELETE", url(path), null, null); } catch (Exception ignored) {}
            }
        }, "carhome-waze-shot");
        shots.start();
    }

    /** Terminar e recomecar passam pelo mesmo cadeado: um pedido que chega no ultimo instante nao se perde. */
    private synchronized boolean sharing() {
        if (running && System.currentTimeMillis() < shotUntil) return true;
        shots = null;
        return false;
    }

    /**
     * Configuracoes que o celular guardou na conta (funciona sem parear): ao parear, ou quando mudam,
     * o celular manda tudo junto. {gauges:{layout, hero, gauges:[...]}, playlists:[{name, uri}], places:{home, work}}
     */
    private void applySetup(JSONObject cmd) throws Exception {
        JSONObject g = cmd.optJSONObject("gauges");
        if (g != null && g.optJSONArray("gauges") != null) applyGauges(g);
        JSONArray pl = cmd.optJSONArray("playlists");
        if (pl != null) {
            List<String[]> cur = Prefs.playlists(c);
            boolean changed = false;
            for (int i = 0; i < pl.length(); i++) {
                JSONObject p = pl.optJSONObject(i);
                if (p == null) continue;
                String name = p.optString("name", "").trim(), uri = p.optString("uri", "").trim();
                if (name.isEmpty() || !uri.startsWith("spotify:")) continue;
                boolean found = false;
                for (String[] x : cur) if (x[1].equals(uri)) { found = true; if (!x[0].equals(name)) { x[0] = name; changed = true; } }
                if (!found) { cur.add(new String[] {name, uri}); changed = true; }
            }
            if (changed) Prefs.savePlaylists(c, cur);
        }
        JSONObject places = cmd.optJSONObject("places");
        if (places != null) {
            SharedPreferences.Editor e = sp().edit();
            String home = places.optString("home", "").trim(), work = places.optString("work", "").trim();
            if (!home.isEmpty()) e.putString("addr_home", home);
            if (!work.isEmpty()) e.putString("addr_work", work);
            e.apply();
        }
        infoDirtyAt = 1;
        lastLive = 0;
    }

    /** {gauges:[{key, style}], layout, hero}: mantem as cores/ajustes dos manometros que ja existiam. */
    private void applyGauges(JSONObject cmd) throws Exception {
        final boolean direct = Prefs.direct(c);
        List<Prefs.Gauge> old = Prefs.gauges(c);
        JSONArray arr = cmd.optJSONArray("gauges");
        List<Prefs.Gauge> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length() && out.size() < Prefs.MAX_GAUGES; i++) {
                JSONObject j = arr.getJSONObject(i);
                String k = j.optString("key", "");
                Prefs.Gauge g = null;
                for (Prefs.Gauge o : old) if (key(o, direct).equals(k) && !out.contains(o)) { g = o; break; }
                if (g == null) g = build(k, direct);
                if (g == null) continue;
                if (j.has("style")) g.style = Math.max(0, Math.min(Prefs.Gauge.STYLES - 1, j.getInt("style")));
                if (j.has("fmt")) g.fmt = Math.max(0, Math.min(5, j.getInt("fmt")));
                out.add(g);
            }
        }
        if (!out.isEmpty()) Prefs.saveGauges(c, out);
        if (cmd.has("layout")) Prefs.setGaugeLayout(c, Math.max(0, Math.min(2, cmd.getInt("layout"))));
        List<Prefs.Gauge> now = out.isEmpty() ? old : out;
        int hero = cmd.optInt("hero", -1);
        if (hero >= 0 && hero < now.size()) Prefs.setHero(c, now.get(hero));
        infoDirtyAt = 1;
        lastLive = 0;
        Runnable r = onGaugesChanged;
        if (r != null) ui.post(r);
    }

    private static Prefs.Gauge build(String k, boolean direct) {
        ObdDirect.Pid p = Tank.isTank(k) ? Tank.sensor(k) : ObdDirect.PIDS.get(k);
        if (p == null) return null;
        String id = direct || Tank.isTank(k) ? p.id
            : ObdDirect.VOLT_ID.equals(p.id) ? "?ff1238" : "?" + p.id.toLowerCase(Locale.ROOT);
        Prefs.Gauge g = new Prefs.Gauge(id, p.shortName, p.unit, p.min, p.max);
        Sensors.defaultZones(g);
        return g;
    }

    // ================================================================ http

    private static String http(String method, String u, String body, String type) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(15000);
        h.setReadTimeout(20000);
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", type);
            OutputStream os = h.getOutputStream();
            os.write(body.getBytes("UTF-8"));
            os.close();
        }
        int code = h.getResponseCode();
        InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
        StringBuilder b = new StringBuilder();
        if (in != null) {
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) b.append(line).append('\n');
            r.close();
        }
        h.disconnect();
        if (code == 400 && u.contains("securetoken")) throw new AuthException("token");
        if (code == 401 || code == 403) throw new AuthException(code + "");
        if (code >= 400) throw new java.io.IOException("HTTP " + code + " " + b);
        return b.toString();
    }
}
