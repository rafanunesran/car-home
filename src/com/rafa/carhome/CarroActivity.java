package com.rafa.carhome;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Aba "Carro" na central (manutencao, gastos, documentos, consulta): a mesma pagina do celular
 * (/celular/?central=1), usando a conta do dono que o celular pareado mandou (sem digitar senha).
 */
public class CarroActivity extends Activity {
    static final String URL_PATH = "celular/?central=1";
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private static final int PICK = 7;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0b0f14"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUserAgentString(s.getUserAgentString() + " CarHomeCentral/1");
        web.addJavascriptInterface(new Bridge(), "CarHomeCentral");
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try { startActivityForResult(Intent.createChooser(p.createIntent(), "Escolher foto"), PICK); }
                catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        final String host = Uri.parse(Updater.base(this)).getHost();
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (host != null && host.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
                return true;
            }
        });
        setContentView(web);
        web.loadUrl(Updater.base(this) + URL_PATH);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || fileCb == null) return;
        fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
        fileCb = null;
    }

    /** window.CarHomeCentral: sessao da conta e dados do Firebase para a pagina. */
    final class Bridge {
        @JavascriptInterface public String token() {
            try { return Remote.get(CarroActivity.this).accountToken(); } catch (Exception e) { return ""; }
        }
        @JavascriptInterface public String uid() { return Remote.get(CarroActivity.this).accountUid(); }
        @JavascriptInterface public String email() { return Remote.get(CarroActivity.this).accountEmail(); }
        @JavascriptInterface public String db() { return Remote.get(CarroActivity.this).dbUrl(); }
        @JavascriptInterface public String car() { return Remote.paired(CarroActivity.this) ? Remote.get(CarroActivity.this).carId() : ""; }
        @JavascriptInterface public void logout() { Remote.get(CarroActivity.this).forgetAccount(); }
        @JavascriptInterface public void close() { runOnUiThread(new Runnable() { @Override public void run() { finish(); } }); }
    }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
