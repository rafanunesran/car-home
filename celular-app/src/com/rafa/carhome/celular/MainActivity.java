package com.rafa.carhome.celular;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONObject;

/**
 * App do celular: abre o controle do Car Home (carhome-tau.vercel.app/celular) em tela cheia.
 * O conteudo vem sempre do site, entao as melhorias chegam sem precisar de APK novo.
 */
public class MainActivity extends Activity {
    static final String HOST = "carhome-tau.vercel.app";
    static final String URL = "https://" + HOST + "/celular/?app=1";
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private static final int PICK = 7;
    private WebView printView;

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || fileCb == null) return;
        fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
        fileCb = null;
    }

    /** Ponte com o site (window.CarHomeApp): PDF do historico e lembretes de manutencao/vencimentos. */
    final class Bridge {
        @JavascriptInterface public void printHtml(final String html, final String name) {
            runOnUiThread(new Runnable() { @Override public void run() {
                printView = new WebView(MainActivity.this);
                printView.setWebViewClient(new WebViewClient() {
                    @Override public void onPageFinished(WebView v, String u) {
                        android.print.PrintManager pm = (android.print.PrintManager) getSystemService(PRINT_SERVICE);
                        pm.print(name, v.createPrintDocumentAdapter(name), new android.print.PrintAttributes.Builder().build());
                    }
                });
                printView.loadDataWithBaseURL("https://" + HOST + "/", html, "text/html", "UTF-8", null);
            } });
        }
        /** O site pede para liberar "instalar apps desconhecidos" (uma vez) para o app se atualizar sozinho. */
        @JavascriptInterface public boolean canSelfUpdate() { return getPackageManager().canRequestPackageInstalls(); }
        @JavascriptInterface public void allowSelfUpdate() {
            try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); }
            catch (Exception ignored) {}
        }
        /** Menu "Buscar atualizacoes" do site: estado, buscar agora, instalar, ligar/desligar automatico. */
        @JavascriptInterface public String updateInfo() { return SelfUpdate.info(MainActivity.this); }
        @JavascriptInterface public void checkUpdate() { SelfUpdate.run(getApplicationContext(), true, true); }
        @JavascriptInterface public void setAutoUpdate(boolean on) {
            SelfUpdate.sp(MainActivity.this).edit().putBoolean("upd_auto", on).apply();
            pushUpdate(SelfUpdate.info(MainActivity.this));
        }
        /** Bateria do celular na central: o site passa a sessao da conta e o carro aberto. */
        @JavascriptInterface public void setPhoneLink(String json) {
            PhoneLink.setSession(MainActivity.this, json);
            askBt(false); // uma vez: "Dispositivos proximos", para saber quando conectou no carro
            PhoneLink.checkConnected(getApplicationContext());
        }
        @JavascriptInterface public void clearPhoneLink() { PhoneLink.clear(MainActivity.this); }
        @JavascriptInterface public String phoneLinkInfo() { return PhoneLink.info(MainActivity.this); }
        @JavascriptInterface public void setPhoneLinkOn(boolean on) {
            PhoneLink.sp(MainActivity.this).edit().putBoolean("on", on).apply();
            if (on) PhoneLink.checkConnected(getApplicationContext()); else BatteryService.stop(MainActivity.this);
        }
        /** Qual aparelho Bluetooth e o carro ("" = descobrir sozinho). */
        @JavascriptInterface public void setPhoneLinkDevice(String addr) {
            PhoneLink.sp(MainActivity.this).edit().putString("dev", addr == null ? "" : addr).apply();
            BatteryService.stop(MainActivity.this);
            PhoneLink.checkConnected(getApplicationContext());
        }
        @JavascriptInterface public void askBluetooth() { askBt(true); }
        @JavascriptInterface public void schedule(String json) {
            Reminders.save(MainActivity.this, json);
            askNotifications();
        }
    }

    /** Manda o andamento da atualizacao para a tela do site (window.carhomeUpdate). */
    private void pushUpdate(final String json) {
        runOnUiThread(new Runnable() { @Override public void run() {
            if (web != null) web.evaluateJavascript("window.carhomeUpdate && window.carhomeUpdate(" + JSONObject.quote(json) + ")", null);
        } });
    }

    /** Permissao "Dispositivos proximos" (Android 12+) para saber quando conectou no carro. */
    private void askBt(boolean force) {
        if (PhoneLink.hasPerm(this) || android.os.Build.VERSION.SDK_INT < 31) return;
        android.content.SharedPreferences ap = getSharedPreferences("app", MODE_PRIVATE);
        if (!force && ap.getBoolean("asked_bt", false)) return;
        ap.edit().putBoolean("asked_bt", true).apply();
        runOnUiThread(new Runnable() { @Override public void run() {
            if (force && !shouldShowRequestPermissionRationale(PhoneLink.PERM) && getSharedPreferences("app", MODE_PRIVATE).getBoolean("bt_denied", false)) {
                try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
                catch (Exception ignored) {}
                return;
            }
            requestPermissions(new String[] {PhoneLink.PERM}, 9);
        } });
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != 9) return;
        boolean ok = res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("bt_denied", !ok).apply();
        if (ok) PhoneLink.checkConnected(getApplicationContext());
        pushPhoneLink();
    }

    private void pushPhoneLink() {
        final String json = PhoneLink.info(this);
        runOnUiThread(new Runnable() { @Override public void run() {
            if (web != null) web.evaluateJavascript("window.carhomePhoneLink && window.carhomePhoneLink(" + JSONObject.quote(json) + ")", null);
        } });
    }

    private void askNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        if (getSharedPreferences("app", MODE_PRIVATE).getBoolean("asked_notif", false)) return;
        getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("asked_notif", true).apply();
        runOnUiThread(new Runnable() { @Override public void run() { requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 8); } });
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0b0f14"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " CarHomeApp/1");
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebChromeClient(new WebChromeClient() {
            // foto da nota/comprovante na aba Carro
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try { startActivityForResult(Intent.createChooser(p.createIntent(), "Escolher foto"), PICK); }
                catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "CarHomeApp");
        // link de download (APK) abre no navegador, que sabe baixar
        web.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String ua, String cd, String mime, long len) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String h = u.getHost() == null ? "" : u.getHost();
                // o site e o login do Firebase ficam no app; o resto (Waze, mapas...) abre fora
                // login com Google: o Google nao deixa entrar dentro do app, entao vai para o Chrome
                if (h.equals(HOST) && u.getPath() != null && u.getPath().startsWith("/celular/google")) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                    return true;
                }
                if (h.equals(HOST) || h.endsWith(".firebaseapp.com") || h.endsWith(".googleapis.com")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true;
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (!r.isForMainFrame()) return;
                v.loadData("<html><body style='background:#0b0f14;color:#eef3f7;font-family:sans-serif;text-align:center;padding:80px 24px'>"
                    + "<h2>Sem internet</h2><p style='color:#8aa0b2'>O Car Home Celular precisa de internet para falar com o carro.</p>"
                    + "<p><a style='color:#4fc3f7;font-size:20px' href='" + URL + "'>Tentar de novo</a></p></body></html>", "text/html", "UTF-8");
            }
        });
        setContentView(web);
        if (b != null) web.restoreState(b); else web.loadUrl(URL);
        handleLogin(getIntent());
        handleOpen(getIntent());
        SelfUpdate.check(this);
        askNotifications();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleLogin(i);
        handleOpen(i);
    }

    /** Notificacao de atualizacao: abre direto a tela "Buscar atualizacoes" do site. */
    private void handleOpen(Intent i) {
        if (i == null || !"update".equals(i.getStringExtra("open"))) return;
        i.removeExtra("open");
        web.postDelayed(new Runnable() { @Override public void run() {
            web.evaluateJavascript("window.carhomeOpenUpdate && window.carhomeOpenUpdate()", null);
        } }, 1500);
    }

    /** Recebe o token do Google vindo do Chrome e entrega para o site fazer o login no Firebase. */
    private void handleLogin(Intent i) {
        if (i == null) return;
        String tok = i.getStringExtra("idToken");
        if (tok == null && i.getData() != null) tok = i.getData().getQueryParameter("idToken");
        if (tok == null || !tok.matches("[A-Za-z0-9._\\-]+")) return;
        i.removeExtra("idToken");
        final String js = "window.carhomeGoogleToken && window.carhomeGoogleToken('" + tok + "')";
        web.postDelayed(new Runnable() { @Override public void run() { web.evaluateJavascript(js, null); } }, 800);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        SelfUpdate.listener = new SelfUpdate.Listener() { @Override public void onStatus(String json) { pushUpdate(json); } };
        pushUpdate(SelfUpdate.info(this)); // volta das configuracoes (permissao) ja mostra o estado novo
        pushPhoneLink();
        PhoneLink.checkConnected(getApplicationContext());
    }

    @Override protected void onPause() {
        web.onPause();
        SelfUpdate.listener = null;
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
