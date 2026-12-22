package com.rafa.carhome;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.accessibility.AccessibilityNodeInfo;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 9.1: o Waze volta em rota do jeito que estava quando o carro desligou (como o SpotifyResume faz com a musica).
 *
 * Como sabe que o Waze esta em rota:
 *  - aviso (notificacao) de navegacao do Waze (MediaListener), e/ou
 *  - leitura da tela do Waze pela acessibilidade (HomeGuard, a cada 15 s): horario de chegada + distancia em km.
 * Para onde:
 *  - rota aberta pelo Car Home (Casa, Trabalho, celular): o endereco enviado ao Waze;
 *  - rota escolhida dentro do Waze: o nome/endereco que aparece na tela "Ir agora" antes de comecar.
 *
 * Tela apagada (carro desligando) congela o que foi guardado. Ao ligar, se estava em rota ha menos de 3 h,
 * reabre o Waze com o destino e navigate=yes (e toca em "Ir agora" se o Waze pedir).
 * Tudo vai para o registro (Menu ⚙ > Sempre voltar > Ver registro) como "Rota: ...".
 */
final class WazeResume {
    private WazeResume() {}

    static final String ON = "waze_route_on", DEST = "waze_route_dest", NAME = "waze_route_name", AT = "waze_route_at";
    private static final long MAX_OFF_MS = 3 * 3600_000L;
    private static final long CAND_FRESH_MS = 20 * 60_000L;

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Context app;
    private static WeakReference<HomeActivity> home = new WeakReference<>(null);

    private static boolean screenOff;
    private static long screenOnAt = System.currentTimeMillis();
    private static long lastNavSeen;
    private static long restoringUntil;
    private static boolean goTapped;
    private static int restoreTries;
    /** So conta "nao esta em rota" de uma fonte que ja mostrou que sabe ver a rota. */
    private static boolean notifWorks, screenWorks;
    private static String cand, candName;
    private static long candAt;
    private static boolean screenLogged;
    private static int notifLogs;
    private static String lastNotifLog = "";

    static boolean enabled(Context c) { return Prefs.get(c).getBoolean("waze_resume", true); }

    /** Texto para o menu: destino guardado ("" = sem rota guardada). */
    static String saved(Context c) {
        SharedPreferences p = Prefs.get(c);
        if (!p.getBoolean(ON, false)) return "";
        String n = p.getString(NAME, "");
        return n.isEmpty() ? "destino não identificado" : n;
    }

    static void forget(Context c) {
        Prefs.get(c).edit().putBoolean(ON, false).apply();
        restoringUntil = 0;
        H.removeCallbacks(tryResume);
        log(c, "esquecida pelo menu");
    }

    // ------------------------------------------------------------ guardar

    /** O Car Home mandou o Waze navegar (Casa, Trabalho, celular, ou a propria retomada). */
    static void startedByCarHome(Context c, String address) {
        if (address == null || address.isEmpty()) return;
        cand = address;
        candName = address.startsWith("ll=") ? "ponto no mapa" : address;
        candAt = System.currentTimeMillis();
    }

    static void onScreenOff() {
        screenOff = true;
        H.removeCallbacks(confirmGone);
    }

    private static void navSeen(Context c, String from) {
        app = c.getApplicationContext();
        long now = System.currentTimeMillis();
        lastNavSeen = now;
        H.removeCallbacks(confirmGone);
        SharedPreferences p = Prefs.get(c);
        boolean was = p.getBoolean(ON, false);
        SharedPreferences.Editor e = p.edit();
        boolean freshCand = cand != null && now - candAt < CAND_FRESH_MS;
        if (freshCand && !cand.equals(p.getString(DEST, ""))) {
            e.putString(DEST, cand).putString(NAME, candName);
            eta = left = time = ""; // rota nova: os numeros da anterior nao valem mais
            log(c, "Waze em rota para " + candName + " (" + from + ")");
        } else if (!was && !freshCand && now > restoringUntil) {
            // rota nova sem destino visto: nao reaproveita o destino de uma viagem antiga
            e.putString(DEST, "").putString(NAME, "");
            log(c, "Waze em rota, destino não identificado (" + from + ")");
        }
        if (freshCand) cand = null;
        if (!was) e.putBoolean(ON, true);
        // AT so precisa ser aproximado: grava no maximo a cada 1 min
        if (!was || now - p.getLong(AT, 0) > 60_000) e.putLong(AT, now);
        e.apply();
        if (now < restoringUntil) { restoringUntil = 0; H.removeCallbacks(tryResume); log(c, "retomada: Waze navegando de novo"); }
    }

    /** Uma fonte disse que o Waze nao esta em rota: confirma depois de 25 s (sem nenhum sinal de rota nesse tempo). */
    private static void navGone(Context c) {
        app = c.getApplicationContext();
        if (screenOff || !isInteractive(c) || System.currentTimeMillis() < restoringUntil) return;
        if (System.currentTimeMillis() - screenOnAt < 90_000) return; // Waze ainda subindo depois de ligar
        if (!Prefs.get(c).getBoolean(ON, false)) return;
        H.removeCallbacks(confirmGone);
        H.postDelayed(confirmGone, 25_000);
    }

    private static final Runnable confirmGone = new Runnable() {
        @Override public void run() {
            Context c = app;
            if (c == null || screenOff || !isInteractive(c)) return;
            if (System.currentTimeMillis() - lastNavSeen < 25_000) return;
            if (!Prefs.get(c).getBoolean(ON, false)) return;
            Prefs.get(c).edit().putBoolean(ON, false).apply();
            log(c, "Waze saiu da rota (chegou ou cancelou)");
        }
    };

    // ------------------------------------------------------------ aviso do Waze (MediaListener)

    private static final Pattern DIST = Pattern.compile("\\d+([.,]\\d+)?\\s?(m|km)\\b(?!/)", Pattern.CASE_INSENSITIVE);

    static boolean isNavNotification(Notification n) {
        if (n == null) return false;
        if (Notification.CATEGORY_NAVIGATION.equals(n.category)) return true;
        boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
        return ongoing && DIST.matcher(notifText(n)).find();
    }

    private static String notifText(Notification n) {
        Bundle x = n.extras;
        if (x == null) return "";
        return str(x.getCharSequence(Notification.EXTRA_TITLE)) + " | " + str(x.getCharSequence(Notification.EXTRA_TEXT))
            + " | " + str(x.getCharSequence(Notification.EXTRA_SUB_TEXT));
    }

    static void onWazeNotification(Context c, Notification n, boolean removed) {
        boolean nav = isNavNotification(n);
        if (!removed && notifLogs < 4) {
            // diagnostico: como e o aviso do Waze nesta central (poucas linhas por vez)
            String s = (n.category == null ? "-" : n.category) + " " + cut(notifText(n), 90);
            if (!s.equals(lastNotifLog)) { lastNotifLog = s; notifLogs++; log(c, "aviso do Waze: " + s); }
        }
        if (nav && !removed) { notifWorks = true; navSeen(c, "aviso"); }
        else if (nav && notifWorks) navGone(c);
    }

    // ------------------------------------------------------------ tela do Waze (HomeGuard, acessibilidade)

    private static final Pattern CLOCK = Pattern.compile("(^|\\D)\\d{1,2}:\\d{2}(\\D|$)");
    private static final Pattern KM = Pattern.compile("\\d+([.,]\\d+)?\\s?km\\b(?!/)", Pattern.CASE_INSENSITIVE);
    private static final String[] GO = {"ir agora", "go now", "partiu", "vamos", "vamos lá", "iniciar", "go", "ir", "começar"};

    /** Chamado pelo HomeGuard a cada 15 s com a janela do Waze na tela. */
    static void readScreen(Context c, AccessibilityNodeInfo root) {
        if (root == null) return;
        List<String> texts = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        AccessibilityNodeInfo[] go = new AccessibilityNodeInfo[1];
        walk(root, texts, ids, go, 0);
        if (!screenLogged && !texts.isEmpty()) {
            screenLogged = true;
            StringBuilder b = new StringBuilder();
            for (String t : texts) { if (b.length() > 160) break; b.append(cut(t, 30)).append(" · "); }
            log(c, "tela do Waze: " + b);
        }
        boolean clock = false, km = false;
        for (String t : texts) {
            if (CLOCK.matcher(t).find()) clock = true;
            if (KM.matcher(t).find()) km = true;
        }
        boolean nav = (clock && km) || hasNavId(ids);
        long now = System.currentTimeMillis();
        if (go[0] != null && !nav) {
            // tela de confirmar a rota ("Ir agora"): guarda o destino que aparece nela
            String[] d = destination(texts);
            if (d != null && now >= restoringUntil) {
                cand = d[1].isEmpty() ? d[0] : d[0] + ", " + d[1];
                candName = d[0];
                candAt = now;
            }
            if (now < restoringUntil && !goTapped) {
                goTapped = true;
                boolean ok = go[0].performAction(AccessibilityNodeInfo.ACTION_CLICK);
                log(c, "retomada: toquei em \"" + str(go[0].getText()) + "\"" + (ok ? "" : " (falhou)"));
            }
        }
        if (nav) { screenWorks = true; readTrip(texts, now); navSeen(c, "tela"); }
        else if (screenWorks) navGone(c);
    }

    // ------------------------------------------------------------ 10.2: rota para o celular (copiloto)

    private static final Pattern DURATION = Pattern.compile("(\\d+\\s?h(\\s?\\d+(\\s?min)?)?|\\d+\\s?min)\\.?", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLOCK_ONLY = Pattern.compile("\\b\\d{1,2}:\\d{2}\\b");
    private static volatile String eta = "", left = "", time = "";
    private static volatile long tripAt;

    /** Chegada, distancia e tempo que faltam. Ha mais de um "km" na tela (o da proxima curva): o que falta e o maior. */
    private static void readTrip(List<String> texts, long now) {
        String e = "", k = "", d = "";
        double best = -1;
        for (String t : texts) {
            java.util.regex.Matcher m = CLOCK_ONLY.matcher(t);
            if (e.isEmpty() && m.find()) e = m.group();
            m = KM.matcher(t);
            while (m.find()) {
                double v;
                try { v = Double.parseDouble(m.group().replaceAll("[^0-9.,]", "").replace(',', '.')); } catch (NumberFormatException x) { continue; }
                if (v > best) { best = v; k = m.group(); }
            }
            if (d.isEmpty() && DURATION.matcher(t).matches()) d = t;
        }
        eta = e; left = k; time = d; tripAt = now;
    }

    /** Rota atual para o celular: {on, name, dest, eta, km, min, at}. Fora de rota manda so o ultimo destino. */
    static org.json.JSONObject live(Context c) throws org.json.JSONException {
        SharedPreferences p = Prefs.get(c);
        boolean on = p.getBoolean(ON, false) && navigatingNow(c);
        org.json.JSONObject o = new org.json.JSONObject().put("on", on)
            .put("name", p.getString(NAME, "")).put("dest", p.getString(DEST, ""));
        if (on && tripAt > screenOnAt) o.put("eta", eta).put("km", left).put("min", time).put("at", tripAt);
        return o;
    }

    private static void walk(AccessibilityNodeInfo n, List<String> texts, List<String> ids, AccessibilityNodeInfo[] go, int depth) {
        if (n == null || depth > 40 || texts.size() > 120) return;
        if (n.isVisibleToUser()) {
            String t = str(n.getText());
            if (t.isEmpty()) t = str(n.getContentDescription());
            t = t.trim();
            if (!t.isEmpty()) {
                texts.add(t);
                if (go[0] == null && isGo(t)) {
                    AccessibilityNodeInfo k = n;
                    for (int i = 0; i < 3 && k != null && !k.isClickable(); i++) k = k.getParent();
                    if (k != null && k.isClickable()) go[0] = k;
                }
            }
            String id = n.getViewIdResourceName();
            if (id != null) ids.add(id.toLowerCase(java.util.Locale.ROOT));
        }
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), texts, ids, go, depth + 1);
    }

    private static boolean isGo(String t) {
        String s = t.toLowerCase(java.util.Locale.ROOT).replace("!", "").trim();
        for (String g : GO) if (s.equals(g)) return true;
        return false;
    }

    private static boolean hasNavId(List<String> ids) {
        for (String id : ids) if (id.contains("eta") && (id.contains("nav") || id.contains("bar") || id.contains("panel"))) return true;
        return false;
    }

    /** Nome e endereco na tela de confirmar a rota: os primeiros textos que nao sao botao, hora, distancia ou tempo. */
    private static String[] destination(List<String> texts) {
        String name = null, addr = "";
        for (String t : texts) {
            if (t.length() < 3 || t.length() > 90 || isGo(t) || CLOCK.matcher(t).find() || DIST.matcher(t).find()) continue;
            if (t.matches("(?i).*\\d+\\s?(min|h)\\b.*") || t.matches("(?i)(voltar|back|cancelar|cancel|rotas|routes|opções|options|salvar|save|enviar|send|compartilhar|share|sair depois|leave later).*")) continue;
            if (name == null) name = t; else { addr = t; break; }
        }
        return name == null ? null : new String[] {name, addr};
    }

    // ------------------------------------------------------------ retomar ao ligar

    /** Carro ligou (central iniciou ou tela acendeu): se o Waze estava em rota, retoma a rota. */
    static void restore(HomeActivity h) {
        app = h.getApplicationContext();
        home = new WeakReference<>(h);
        boolean wasOff = screenOff;
        screenOff = false;
        screenOnAt = System.currentTimeMillis();
        H.removeCallbacks(tryResume);
        SharedPreferences p = Prefs.get(h);
        if (!enabled(h) || !p.getBoolean(ON, false)) return;
        long age = System.currentTimeMillis() - p.getLong(AT, 0);
        if (age > MAX_OFF_MS) {
            p.edit().putBoolean(ON, false).apply();
            log(h, "rota de " + (age / 3600_000L) + " h atrás não foi retomada");
            return;
        }
        if (p.getString(DEST, "").isEmpty()) {
            log(h, "Waze estava em rota, mas o destino não foi identificado");
            return;
        }
        restoreTries = 0;
        goTapped = false;
        restoringUntil = System.currentTimeMillis() + 90_000;
        H.postDelayed(tryResume, wasOff ? 4000 : 6000);
    }

    private static final Runnable tryResume = new Runnable() {
        @Override public void run() {
            Context c = app;
            HomeActivity h = home.get();
            if (c == null || System.currentTimeMillis() > restoringUntil) return;
            if (navigatingNow(c)) { restoringUntil = 0; log(c, "Waze continua em rota, nada a fazer"); return; }
            if (h == null || !HomeActivity.shown) {
                if (++restoreTries < 8) H.postDelayed(this, 4000);
                return;
            }
            String dest = Prefs.get(c).getString(DEST, "");
            log(c, "retomando a rota para " + Prefs.get(c).getString(NAME, dest));
            h.resumeWazeRoute(dest);
        }
    };

    /** Retomando agora: o HomeGuard le a tela do Waze mais vezes (para tocar em "Ir agora" logo). */
    static boolean fastPoll() { return System.currentTimeMillis() < restoringUntil; }

    /** O aviso de navegacao do Waze esta na barra agora (ou a tela mostrou rota depois de ligar). */
    private static boolean navigatingNow(Context c) {
        if (lastNavSeen > screenOnAt) return true;
        return MediaListener.wazeNavigating();
    }

    // ------------------------------------------------------------ util

    private static void log(Context c, String m) { GuardService.log(c, "Rota: " + m); }
    private static String str(CharSequence s) { return s == null ? "" : s.toString(); }
    private static String cut(String s, int n) { return s.length() <= n ? s : s.substring(0, n) + "…"; }

    private static boolean isInteractive(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Exception e) { return true; }
    }
}
