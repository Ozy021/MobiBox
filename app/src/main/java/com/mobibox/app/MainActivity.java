package com.mobibox.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private WebView web;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Map<String, RosApi> conns = new HashMap<>();

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 21) w.setStatusBarColor(Color.parseColor("#8FA6C6"));
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "AndroidRos");
        if (b != null) web.restoreState(b);
        else web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(window.__onBack && window.__onBack()) ? '1' : '0'", v -> {
            if (!"\"1\"".equals(v)) finish();
        });
    }

    @Override
    protected void onDestroy() {
        closeAllConns();
        pool.shutdownNow();
        super.onDestroy();
    }

    private void reply(String id, JSONObject o) {
        final String js = "window.__rosCb(" + JSONObject.quote(id) + "," + JSONObject.quote(o.toString()) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    private void replyError(String id, Throwable e) {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", false);
            String m = e.getMessage();
            if (e instanceof java.net.ConnectException) m = "Koneksi ditolak. Pastikan service API/www di router aktif dan port benar.";
            else if (e instanceof java.net.SocketTimeoutException) m = "Timeout: router tidak merespon (cek IP, port, firewall).";
            else if (e instanceof java.net.UnknownHostException) m = "Alamat router tidak ditemukan: " + m;
            else if (e instanceof java.net.NoRouteToHostException) m = "Tidak ada rute ke router. Cek jaringan/WiFi HP.";
            o.put("error", m == null ? e.getClass().getSimpleName() : m);
            reply(id, o);
        } catch (Exception ignored) { }
    }

    private synchronized RosApi conn(String host, int port, String user, String pass, boolean fresh) throws IOException {
        String key = host + ":" + port + ":" + user;
        RosApi c = conns.get(key);
        if (c != null && (fresh || c.isClosed())) { c.close(); conns.remove(key); c = null; }
        if (c == null) {
            c = new RosApi(host, port, 8000, 30000);
            try {
                c.login(user, pass);
            } catch (IOException e) {
                c.close();
                throw e;
            }
            conns.put(key, c);
        }
        return c;
    }

    private synchronized void closeAllConns() {
        for (RosApi c : conns.values()) c.close();
        conns.clear();
    }

    private static JSONArray toArr(List<Map<String, String>> l) {
        JSONArray a = new JSONArray();
        for (Map<String, String> m : l) a.put(new JSONObject(m));
        return a;
    }

    /** Dipanggil dari JavaScript (window.AndroidRos). Semua kerja jaringan di thread latar. */
    public class Bridge {

        @JavascriptInterface
        public void api(final String id, final String host, final int port, final String user, final String pass, final String wordsJson) {
            pool.execute(() -> {
                try {
                    JSONArray ja = new JSONArray(wordsJson);
                    String[] words = new String[ja.length()];
                    for (int i = 0; i < words.length; i++) words[i] = ja.getString(i);
                    RosApi.Result r;
                    try {
                        r = conn(host, port, user, pass, false).exec(words);
                    } catch (RosApi.TrapException te) {
                        throw te;
                    } catch (IOException ioe) {
                        // koneksi lama putus: coba sekali lagi dengan koneksi baru
                        r = conn(host, port, user, pass, true).exec(words);
                    }
                    JSONObject o = new JSONObject();
                    o.put("ok", true);
                    o.put("re", toArr(r.re));
                    o.put("done", new JSONObject(r.done));
                    reply(id, o);
                } catch (Throwable e) {
                    replyError(id, e);
                }
            });
        }

        @JavascriptInterface
        public void rest(final String id, final String url, final String method, final String user, final String pass, final String body) {
            pool.execute(() -> {
                try {
                    RosRest.Response r = RosRest.request(url, method, user, pass, body);
                    JSONObject o = new JSONObject();
                    o.put("ok", true);
                    o.put("status", r.status);
                    o.put("body", r.body);
                    reply(id, o);
                } catch (Throwable e) {
                    replyError(id, e);
                }
            });
        }

        @JavascriptInterface
        public void discover(final String id, final int ms) {
            pool.execute(() -> {
                WifiManager.MulticastLock lock = null;
                try {
                    WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                    if (wm != null) {
                        lock = wm.createMulticastLock("mobibox-mndp");
                        lock.setReferenceCounted(false);
                        lock.acquire();
                    }
                    List<Map<String, String>> l = Mndp.discover(ms);
                    JSONObject o = new JSONObject();
                    o.put("ok", true);
                    o.put("list", toArr(l));
                    reply(id, o);
                } catch (Throwable e) {
                    replyError(id, e);
                } finally {
                    if (lock != null) try { lock.release(); } catch (Exception ignored) { }
                }
            });
        }

        @JavascriptInterface
        public void closeAll() {
            pool.execute(MainActivity.this::closeAllConns);
        }
    }
}
