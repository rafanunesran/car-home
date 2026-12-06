package com.rafa.carhome.celular;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * App do celular: abre o controle do Car Home (carhome-tau.vercel.app/celular) em tela cheia.
 * O conteudo vem sempre do site, entao as melhorias chegam sem precisar de APK novo.
 */
public class MainActivity extends Activity {
    static final String HOST = "carhome-tau.vercel.app";
    static final String URL = "https://" + HOST + "/celular/?app=1";
    private WebView web;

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
        web.setWebChromeClient(new WebChromeClient());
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
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleLogin(i);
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
    }

    @Override protected void onPause() {
        web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
