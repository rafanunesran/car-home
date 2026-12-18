package com.rafa.carhome;

import android.Manifest;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Menu da engrenagem em tela cheia: categorias em cartoes na primeira pagina e, dentro de cada uma,
 * itens agrupados com o estado atual (chave liga/desliga ou valor + ">"). O menu continua aberto ao
 * mexer em algo e se atualiza sozinho quando volta de outro dialogo ou tela.
 */
final class SettingsMenu {

    private static final int HOME = 0, GAUGES = 1, MAP = 2, MUSIC = 3, SCREEN = 4, TANK = 5, ADVANCED = 6, PHONE = 7, CARRO = 8;
    private static final String[] TITLES = {"Configurações", "Manômetros e OBD2", "Mapa e Waze", "Música",
        "Tela e início", "Tanque e consumo", "Avançado", "Controle pelo celular", "Carro"};
    private static final String[] ICONS = {"⚙", "⏲", "🗺", "🎵", "🖥", "⛽", "🔧", "📱", "🚗"};
    private static final int[] COLORS = {Ui.ACCENT, Ui.ACCENT, Ui.WAZE, Ui.SPOTIFY, Ui.WARN, Ui.OK, Ui.MUTED, Ui.ACCENT, Ui.DANGER};
    /** Ordem dos cartoes na primeira pagina. */
    private static final int[] ORDER = {CARRO, GAUGES, MAP, MUSIC, SCREEN, TANK, PHONE, ADVANCED};
    private static final int LINE = 0xFF1F2935, SWITCH_OFF = 0xFF3A4656;

    private final HomeActivity h;
    private final FrameLayout frame;
    private AlertDialog dlg;
    private int page = HOME;
    private ScrollView scroll;

    static void open(HomeActivity h) { new SettingsMenu(h).show(); }

    private SettingsMenu(HomeActivity h) {
        this.h = h;
        frame = new FrameLayout(h);
        frame.setBackgroundColor(Ui.BG);
    }

    private void show() {
        render(false);
        dlg = new Dlg(h).setView(frame).show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            dlg.getWindow().getDecorView().setPadding(0, 0, 0, 0);
            // Voltou de outro dialogo/tela (ex.: escolheu o modo do mapa): mostra o estado novo
            dlg.getWindow().getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(
                new ViewTreeObserver.OnWindowFocusChangeListener() {
                    @Override public void onWindowFocusChanged(boolean focus) { if (focus && dlg.isShowing()) render(true); }
                });
        }
        dlg.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override public boolean onKey(DialogInterface d, int code, KeyEvent e) {
                if (code != KeyEvent.KEYCODE_BACK || page == HOME) return false;
                if (e.getAction() == KeyEvent.ACTION_UP) go(HOME);
                return true;
            }
        });
    }

    private void go(int p) { page = p; render(false); }

    /** Monta a pagina atual. keepScroll: mantem a posicao (ao ligar/desligar algo). */
    private void render(boolean keepScroll) {
        final int y = keepScroll && scroll != null ? scroll.getScrollY() : 0;
        frame.removeAllViews();
        LinearLayout root = new LinearLayout(h);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(header());
        scroll = new ScrollView(h);
        LinearLayout body = new LinearLayout(h);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        body.setPadding(p, 0, p, p);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        frame.addView(root, new FrameLayout.LayoutParams(-1, -1));
        switch (page) {
            case GAUGES: gaugesPage(body); break;
            case MAP: mapPage(body); break;
            case MUSIC: musicPage(body); break;
            case SCREEN: screenPage(body); break;
            case TANK: tankPage(body); break;
            case ADVANCED: advancedPage(body); break;
            case PHONE: phonePage(body); break;
            default: homePage(body);
        }
        if (y > 0) scroll.post(new Runnable() { @Override public void run() { scroll.scrollTo(0, y); } });
    }

    private View header() {
        LinearLayout top = new LinearLayout(h);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(16);
        top.setPadding(p, p, p, dp(8));
        if (page != HOME) {
            TextView back = Ui.button(h, "←", Ui.CARD, Ui.TEXT);
            back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { go(HOME); } });
            top.addView(back, new LinearLayout.LayoutParams(dp(60), dp(56)));
        }
        TextView t = Ui.text(h, page == HOME ? ICONS[HOME] + "  " + TITLES[HOME] : TITLES[page], 26, Ui.TEXT, true);
        t.setPadding(page == HOME ? dp(4) : dp(14), 0, 0, 0);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = Ui.button(h, "✕", Ui.CARD, Ui.TEXT);
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dlg.dismiss(); } });
        top.addView(close, new LinearLayout.LayoutParams(dp(60), dp(56)));
        return top;
    }

    // ------------------------------------------------------------------ paginas

    private void homePage(LinearLayout body) {
        String mode = Prefs.mapMode(h);
        boolean direct = Prefs.direct(h);
        int n = Prefs.gauges(h).size();
        String tank = "Toque ao encher o tanque";
        if (Tank.active(h)) {
            float avg = Tank.value(h, Tank.AVG), range = Tank.value(h, Tank.RANGE);
            tank = (Float.isNaN(avg) ? "Calculando a média" : HomeActivity.fmt1(avg) + " km/L")
                + (Float.isNaN(range) ? "" : " · " + Math.round(range) + " km de autonomia");
        }
        String[] subs = {
            null,
            n + (n == 1 ? " manômetro" : " manômetros") + " · " + (direct ? "conexão direta" : "Torque Pro"),
            mapModeName(mode) + (Prefs.get(h).getBoolean("waze_always", true) ? " · sempre aberto" : ""),
            "Spotify · " + playlistsText() + (MediaListener.isAllowed(h) ? "" : " · falta permitir"),
            (Prefs.get(h).getBoolean("hide_navbar", false) ? "Tela inteira" : "Com a barra da ADAK")
                + " · " + (h.guardActive() ? "volta ao Car Home" : "não volta sozinho"),
            tank,
            "Barra própria, Android e atualização",
            phoneSummary(),
            carroSummary()
        };
        LinearLayout row = null;
        for (int c : ORDER) {
            if (row == null) {
                row = new LinearLayout(h);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(150));
                lp.topMargin = dp(12);
                body.addView(row, lp);
            }
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -1, 1);
            if (row.getChildCount() == 1) cl.leftMargin = dp(12);
            row.addView(categoryCard(c, subs[c]), cl);
            if (row.getChildCount() == 2) row = null;
        }
        if (row != null) row.addView(new View(h), new LinearLayout.LayoutParams(0, -1, 1)); // cartao sozinho fica com meia largura
        body.addView(sectionTitle("Atalhos rápidos"));
        LinearLayout g = group(body);
        nav(g, "Personalizar manômetros", null, null, 0, new Runnable() { public void run() { h.configureGauges(); } });
        nav(g, "Scanner OBD2", "Sensores e códigos de erro", null, 0, new Runnable() { public void run() {
            h.bars.startSafe(new Intent(h, ScannerActivity.class)); } });
        nav(g, "Playlists do Spotify", null, null, 0, new Runnable() { public void run() { h.choosePlaylist(); } });

        LinearLayout foot = new LinearLayout(h);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setBackground(Ui.card(h, Ui.CARD));
        int p = dp(16);
        foot.setPadding(p + dp(2), p, p, p);
        LinearLayout txt = new LinearLayout(h);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(Ui.text(h, "Car Home " + Updater.currentName(h), 18, Ui.TEXT, false));
        TextView s = Ui.text(h, "Atualiza sozinho pelo site", 14, Ui.MUTED, false);
        s.setPadding(0, dp(4), 0, 0);
        txt.addView(s);
        foot.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
        TextView upd = Ui.text(h, "Procurar atualização", 16, 0xFF04121F, true);
        upd.setBackground(Ui.pill(h, Ui.ACCENT));
        upd.setPadding(dp(18), dp(12), dp(18), dp(12));
        upd.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Updater.check(h, true); } });
        foot.addView(upd);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
        fl.topMargin = dp(16);
        body.addView(foot, fl);
    }

    private void gaugesPage(LinearLayout body) {
        final boolean direct = Prefs.direct(h);
        body.addView(sectionTitle("Manômetros"));
        LinearLayout g = group(body);
        nav(g, "Personalizar manômetros", "Quantidade, sensor, estilo e disposição", null, 0,
            new Runnable() { public void run() { h.configureGauges(); } });
        nav(g, "Scanner OBD2", "Todos os sensores e códigos de erro", null, 0, new Runnable() { public void run() {
            h.bars.startSafe(new Intent(h, ScannerActivity.class)); } });
        body.addView(sectionTitle("Conexão com o carro"));
        g = group(body);
        nav(g, "Ler os dados por", "Torque Pro ou direto pelo adaptador Bluetooth", direct ? "Direta" : "Torque Pro", Ui.ACCENT,
            new Runnable() { public void run() { h.chooseObdSource(); } });
        if (direct) {
            String a = Prefs.get(h).getString("obd_addr", "");
            nav(g, "Adaptador OBD2 Bluetooth", "Qual aparelho pareado usar", a.isEmpty() ? "Automático" : a, Ui.ACCENT,
                new Runnable() { public void run() { h.chooseAdapter(); } });
        } else {
            final boolean bg = Prefs.get(h).getBoolean("torque_bg", false);
            toggle(g, "Abrir o Torque em segundo plano", "Liga o Torque Pro sozinho junto com o Car Home", bg, new Runnable() { public void run() {
                Prefs.get(h).edit().putBoolean("torque_bg", !bg).apply();
                if (!bg) { HomeActivity.torqueLaunched = false; h.maybeLaunchTorqueInBackground(); } } });
        }

        body.addView(sectionTitle("Códigos de erro"));
        g = group(body);
        final boolean watch = DtcWatch.enabled(h);
        toggle(g, "Verificar erros do motor sozinho",
            direct ? "3 min depois de ligar e a cada 30 min · avisa com ⚠ em cima dos manômetros"
                   : "Só funciona na conexão direta (ELM327). No modo Torque Pro o adaptador fica com o Torque: veja os erros no próprio Torque.",
            watch, new Runnable() { public void run() { Prefs.get(h).edit().putBoolean("dtc_watch", !watch).apply(); } });
        if (direct && watch) {
            DtcWatch.Result r = DtcWatch.last(h);
            String last = r == null ? "Ainda não verificou"
                : (r.count() == 0 ? "Nenhum erro" : r.count() + (r.count() == 1 ? " erro" : " erros"))
                  + " · " + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(new java.util.Date(r.when));
            nav(g, "Verificar agora", "Lê os códigos na próxima volta da leitura dos manômetros", last,
                r != null && r.count() > 0 ? Ui.WARN : Ui.MUTED, new Runnable() { public void run() {
                    ObdDirect.get(h).scanDtcSoon();
                    android.widget.Toast.makeText(h, "Verificando os códigos de erro...", android.widget.Toast.LENGTH_SHORT).show(); } });
        }
    }

    private void mapPage(LinearLayout body) {
        final boolean auto = Prefs.get(h).getBoolean("waze_always", true);
        body.addView(sectionTitle("Mapa"));
        LinearLayout g = group(body);
        nav(g, "Como mostrar o mapa", "Janela no meio, barras flutuantes ou desligado", mapModeName(Prefs.mapMode(h)), Ui.ACCENT,
            new Runnable() { public void run() { h.chooseMapMode(); } });
        toggle(g, "Waze sempre aberto no meio", "Reabre o Waze quando você volta para o Car Home", auto, new Runnable() { public void run() {
            Prefs.get(h).edit().putBoolean("waze_always", !auto).apply(); } });
        final boolean resume = WazeResume.enabled(h);
        toggle(g, "Retomar a rota ao ligar o carro", "Se o Waze estava em rota quando o carro desligou, a rota volta sozinha", resume, new Runnable() { public void run() {
            Prefs.get(h).edit().putBoolean("waze_resume", !resume).apply(); } });
        body.addView(sectionTitle("Destinos rápidos"));
        g = group(body);
        nav(g, "Casa", address("addr_home"), null, 0, new Runnable() { public void run() { h.editAddress("Casa", "addr_home", false); } });
        nav(g, "Trabalho", address("addr_work"), null, 0, new Runnable() { public void run() { h.editAddress("Trabalho", "addr_work", false); } });
        body.addView(sectionTitle("Ajuda"));
        g = group(body);
        nav(g, "Waze em janela no meio: como ativar", "Opções do desenvolvedor e reinício da central", null, 0,
            new Runnable() { public void run() { h.showWindowSetup(); } });
    }

    private void musicPage(LinearLayout body) {
        boolean ok = MediaListener.isAllowed(h);
        body.addView(sectionTitle("Spotify"));
        LinearLayout g = group(body);
        nav(g, "Playlists", "Tocar, adicionar ou remover playlists salvas", playlistsText(), Ui.ACCENT,
            new Runnable() { public void run() { h.choosePlaylist(); } });
        nav(g, "Mostrar música e capa na tela", "Precisa do acesso a notificações", ok ? "Permitido" : "Falta permitir",
            ok ? Ui.OK : Ui.WARN, new Runnable() { public void run() { h.allowMusic(); } });
        final boolean start = Prefs.get(h).getBoolean("spotify_start", true);
        toggle(g, "Pré-carregar o Spotify", "Ao ligar o carro, carrega em silêncio para o play começar rápido", start, new Runnable() { public void run() {
            Prefs.get(h).edit().putBoolean("spotify_start", !start).apply(); } });
    }

    private void screenPage(LinearLayout body) {
        final boolean hideNav = Prefs.get(h).getBoolean("hide_navbar", false);
        final boolean own = Prefs.get(h).getBoolean("own_controls", false);
        boolean guard = h.guardActive();
        body.addView(sectionTitle("Tela"));
        LinearLayout g = group(body);
        toggle(g, "Tela inteira", "Usa o espaço da barra de baixo da ADAK", hideNav, new Runnable() { public void run() {
            Prefs.get(h).edit().putBoolean("hide_navbar", !hideNav).apply(); h.applyHideBars(); h.buildUi(); } });
        toggle(g, "Botão de voltar", "Aparece ao lado do player", own, new Runnable() { public void run() {
            Prefs.get(h).edit().putBoolean("own_controls", !own).apply(); h.buildUi(); } });
        body.addView(sectionTitle("Início"));
        g = group(body);
        nav(g, "Sempre voltar para o Car Home", "No lugar da tela de fábrica da ADAK", guard ? "Ligado" : "Desligado",
            guard ? Ui.OK : Ui.MUTED, new Runnable() { public void run() { h.setupGuard(); } });
        final boolean a11yAuto = A11yKeeper.canAutoFix(h), a11yOn = HomeGuard.isOn(h);
        nav(g, "Acessibilidade do Car Home", "Religar sozinha quando a central desligar",
            a11yAuto ? "Religa sozinha" : (a11yOn ? "Ligada" : "Desligada"), a11yAuto ? Ui.OK : (a11yOn ? Ui.MUTED : Ui.WARN),
            new Runnable() { public void run() { h.setupA11y(); } });
        nav(g, "Trocar tela inicial padrão", "Escolher qual app abre no botão Home", null, 0, new Runnable() { public void run() {
            h.bars.startSafe(new Intent(Settings.ACTION_HOME_SETTINGS)); } });
        body.addView(sectionTitle("Clima"));
        g = group(body);
        boolean loc = h.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        nav(g, "Localização para o clima", "Previsão do tempo de onde a central está", loc ? "Permitida" : "Falta permitir",
            loc ? Ui.OK : Ui.WARN, new Runnable() { public void run() { h.requestLocation(); } });
    }

    private void tankPage(LinearLayout body) {
        body.addView(sectionTitle("Tanque"));
        LinearLayout g = group(body);
        nav(g, "Consumo e autonomia", "Média, combustível restante e km rodados", null, 0,
            new Runnable() { public void run() { h.openTank(); } });
        nav(g, "Enchi o tanque", "Zera a contagem a partir de agora", null, 0, new Runnable() { public void run() { h.markTankFull(); } });
        nav(g, "Tanque e motor", "Capacidade do tanque e cilindrada",
            HomeActivity.fmt1(Tank.capacity(h)) + " L · " + HomeActivity.fmt1(Tank.displacement(h)), Ui.ACCENT,
            new Runnable() { public void run() { h.editTankSetup(); } });
    }

    private void advancedPage(LinearLayout body) {
        final boolean dock = Prefs.get(h).getBoolean("dock", false);
        final boolean perm = Settings.canDrawOverlays(h);
        body.addView(sectionTitle("Barra de baixo"));
        LinearLayout g = group(body);
        toggle(g, "Barra de baixo do Car Home", dock && !perm ? "Falta a permissão \"Sobrepor a outros apps\""
            : "Coloca a barra do Car Home no lugar da barra da ADAK", dock, new Runnable() { public void run() {
                if (dock && !perm) { h.askDockPermission(); return; }
                Prefs.get(h).edit().putBoolean("dock", !dock).apply(); DockService.sync(h); h.buildUi(); } });
        body.addView(sectionTitle("Sistema"));
        g = group(body);
        nav(g, "Configurações do Android", null, null, 0, new Runnable() { public void run() {
            h.bars.startSafe(new Intent(Settings.ACTION_SETTINGS)); } });
        nav(g, "Informações do app", "Permissões e armazenamento do Car Home", null, 0, new Runnable() { public void run() {
            h.bars.startSafe(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + h.getPackageName()))); } });
        body.addView(sectionTitle("Atualização"));
        g = group(body);
        nav(g, "Procurar atualização", "Versão " + Updater.currentName(h), null, 0,
            new Runnable() { public void run() { Updater.check(h, true); } });
        nav(g, "Endereço de atualização", host(Updater.base(h)), null, 0, new Runnable() { public void run() { h.editUpdateBase(); } });
    }

    private String phoneSummary() {
        Remote r = Remote.get(h);
        if (!Remote.enabled(h)) return "Desligado";
        if (r.pairing()) return "Código " + r.pairCode;
        if (Remote.paired(h)) return r.status.isEmpty() ? "Celular pareado" : r.status;
        return "Acompanhe e controle pelo celular";
    }

    private void phonePage(LinearLayout body) {
        final Remote r = Remote.get(h);
        final boolean on = Remote.enabled(h);
        Remote.onStatus = new Runnable() { public void run() { if (dlg != null && dlg.isShowing() && page == PHONE) render(true); } };
        if (on && r.pairing()) {
            LinearLayout box = new LinearLayout(h);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setBackground(Ui.card(h, Ui.CARD));
            box.setPadding(dp(16), dp(20), dp(16), dp(20));
            TextView a = Ui.text(h, "No celular, abra carhome-tau.vercel.app/celular, entre na sua conta e digite:", 16, Ui.MUTED, false);
            a.setGravity(Gravity.CENTER);
            box.addView(a);
            String code = r.pairCode;
            TextView cd = Ui.text(h, code.substring(0, 3) + " " + code.substring(3), 56, Ui.ACCENT, true);
            cd.setLetterSpacing(0.15f);
            cd.setGravity(Gravity.CENTER);
            cd.setPadding(0, dp(10), 0, dp(6));
            box.addView(cd);
            TextView st = Ui.text(h, r.status + " · vale 10 minutos", 14, Ui.MUTED, false);
            st.setGravity(Gravity.CENTER);
            box.addView(st);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
            bl.topMargin = dp(12);
            body.addView(box, bl);
        }
        body.addView(sectionTitle("Celular"));
        LinearLayout g = group(body);
        toggle(g, "Controle pelo celular", "Manda manômetros, erros e música para o celular e recebe rota, música e manômetros",
            on, new Runnable() { public void run() {
                Prefs.get(h).edit().putBoolean("remote_on", !on).apply();
                if (on) r.stop(); else r.start(); } });
        if (on) {
            String state = Remote.paired(h) ? (r.status.isEmpty() ? "Pareado" : r.status) : r.status.isEmpty() ? "Nenhum celular" : r.status;
            nav(g, Remote.paired(h) ? "Parear outro celular" : "Parear celular", "Mostra um código de 6 dígitos para digitar no celular",
                null, 0, new Runnable() { public void run() {
                    r.newPairCode(new Runnable() { public void run() { render(false); } }); } });
            nav(g, "Situação", state, null, 0, new Runnable() { public void run() { render(true); } });
            if (Remote.paired(h)) nav(g, "Desparear todos os celulares", "Eles vão precisar de um código novo", null, 0,
                new Runnable() { public void run() { r.unpair(new Runnable() { public void run() { render(true); } }); } });
        }
        body.addView(sectionTitle("Como funciona"));
        g = group(body);
        row(g, "A central precisa de internet", "Chip 4G ou o roteador do celular. Com o celular fechado, gasta muito pouco.");
        row(g, "Não precisa de login na central", "Quem entra na conta é o celular; a central só mostra o código.");
    }

    // ------------------------------------------------------------------ pecas

    /** Resumo do cartao Carro: o aviso de manutencao, ou de onde vem a conta. */
    private String carroSummary() {
        String b = Manut.badge(h);
        if (b != null) return b.replaceFirst("^\\S+ ", "");
        if (!Remote.get(h).hasAccount()) return "Manutenção, gastos, documentos e consulta";
        return "Manutenção, gastos, documentos e consulta · em dia";
    }

    static void openCarro(HomeActivity h) {
        if (!Remote.paired(h) || !Remote.get(h).hasAccount()) {
            new Dlg(h).setTitle("🚗 Carro")
                .setMessage(Remote.paired(h)
                    ? "Abra o Car Home no celular pareado (aba Carro) com a internet ligada: ele libera a sua conta aqui na central. Depois toque de novo em Carro."
                    : "A aba Carro usa os dados da sua conta. Pareie o celular em ⚙ › Controle pelo celular e abra o Car Home nele uma vez.")
                .setPositiveButton("OK", null).show();
            return;
        }
        h.bars.startSafe(new Intent(h, CarroActivity.class));
    }

    private View categoryCard(final int c, String sub) {
        LinearLayout card = new LinearLayout(h);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card(h, Ui.CARD));
        int p = dp(16);
        card.setPadding(p, p, p, p);
        TextView ic = Ui.text(h, ICONS[c], 24, Ui.TEXT, false);
        ic.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor((COLORS[c] & 0x00FFFFFF) | 0x26000000);
        bg.setCornerRadius(dp(14));
        ic.setBackground(bg);
        card.addView(ic, new LinearLayout.LayoutParams(dp(46), dp(46)));
        TextView t = Ui.text(h, TITLES[c], 19, Ui.TEXT, true);
        t.setPadding(0, dp(12), 0, 0);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(t);
        TextView s = Ui.text(h, sub, 14, Ui.MUTED, false);
        s.setPadding(0, dp(6), 0, 0);
        s.setMaxLines(2);
        s.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(s);
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (c == CARRO) { openCarro(h); return; }
            go(c);
        } });
        return card;
    }

    private TextView sectionTitle(String s) {
        TextView t = Ui.text(h, s.toUpperCase(new java.util.Locale("pt", "BR")), 13, Ui.ACCENT, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(8), dp(20), 0, dp(8));
        return t;
    }

    private LinearLayout group(LinearLayout body) {
        LinearLayout g = new LinearLayout(h);
        g.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.CARD);
        bg.setCornerRadius(dp(20));
        g.setBackground(bg);
        g.setClipToOutline(true);
        body.addView(g, new LinearLayout.LayoutParams(-1, -2));
        return g;
    }

    /** Linha que abre algo: titulo, explicacao, valor atual (opcional) e ">". */
    private void nav(LinearLayout g, String title, String sub, String value, int valueColor, final Runnable r) {
        LinearLayout row = row(g, title, sub);
        if (value != null) {
            TextView v = Ui.text(h, value, 15, valueColor, false);
            v.setPadding(dp(8), 0, dp(8), 0);
            v.setMaxWidth(dp(170));
            v.setSingleLine(true);
            v.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(v);
        }
        row.addView(Ui.text(h, "›", 28, Ui.MUTED, false));
        row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } });
    }

    /** Linha liga/desliga: toque em qualquer lugar da linha troca e a pagina se atualiza na hora. */
    private void toggle(LinearLayout g, String title, String sub, boolean on, final Runnable r) {
        LinearLayout row = row(g, title, sub);
        FrameLayout sw = new FrameLayout(h);
        GradientDrawable track = new GradientDrawable();
        track.setColor(on ? Ui.OK : SWITCH_OFF);
        track.setCornerRadius(dp(999));
        sw.setBackground(track);
        View knob = new View(h);
        GradientDrawable kd = new GradientDrawable();
        kd.setShape(GradientDrawable.OVAL);
        kd.setColor(0xFFFFFFFF);
        knob.setBackground(kd);
        FrameLayout.LayoutParams kl = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER_VERTICAL | (on ? Gravity.END : Gravity.START));
        kl.leftMargin = kl.rightMargin = dp(3);
        sw.addView(knob, kl);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(dp(52), dp(30));
        sl.leftMargin = dp(10);
        row.addView(sw, sl);
        row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            r.run();
            render(true);
        } });
    }

    private LinearLayout row(LinearLayout g, String title, String sub) {
        if (g.getChildCount() > 0) {
            View line = new View(h);
            line.setBackgroundColor(LINE);
            g.addView(line, new LinearLayout.LayoutParams(-1, 1));
        }
        LinearLayout row = new LinearLayout(h);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(72));
        row.setPadding(dp(18), dp(12), dp(14), dp(12));
        row.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33FFFFFF), null, new ColorDrawable(0xFFFFFFFF)));
        row.setClickable(true);
        LinearLayout txt = new LinearLayout(h);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(Ui.text(h, title, 18, Ui.TEXT, false));
        if (sub != null) {
            TextView s = Ui.text(h, sub, 14, Ui.MUTED, false);
            s.setPadding(0, dp(4), 0, 0);
            txt.addView(s);
        }
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        g.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    // ------------------------------------------------------------------ textos

    static String mapModeName(String mode) {
        return Prefs.MAP_WINDOW.equals(mode) ? "Janela no meio" : Prefs.MAP_OVERLAY.equals(mode) ? "Barras flutuantes" : "Desligado";
    }

    private String playlistsText() {
        int n = Prefs.playlists(h).size();
        return n == 0 ? "nenhuma playlist" : n == 1 ? "1 playlist" : n + " playlists";
    }

    private String address(String key) {
        String a = Prefs.get(h).getString(key, "");
        return a.isEmpty() ? "Não definido" : a;
    }

    private static String host(String url) {
        try { String hst = Uri.parse(url).getHost(); return hst == null ? url : hst; } catch (Exception e) { return url; }
    }

    private int dp(float v) { return Ui.dp(h, v); }
}
