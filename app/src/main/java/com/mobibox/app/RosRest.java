package com.mobibox.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Klien REST API RouterOS v7 (/rest). Sertifikat self-signed router diterima
 * karena router umumnya memakai sertifikat buatan sendiri.
 */
public class RosRest {

    public static class Response {
        public final int status;
        public final String body;
        Response(int s, String b) { status = s; body = b; }
    }

    private static SSLSocketFactory trustAll;
    private static final HostnameVerifier ANY_HOST = (h, s) -> true;

    private static synchronized SSLSocketFactory trustAll() throws IOException {
        if (trustAll == null) {
            try {
                TrustManager[] tm = {new X509TrustManager() {
                    public void checkClientTrusted(X509Certificate[] c, String a) { }
                    public void checkServerTrusted(X509Certificate[] c, String a) { }
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                }};
                SSLContext ctx = SSLContext.getInstance("TLS");
                ctx.init(null, tm, new SecureRandom());
                trustAll = ctx.getSocketFactory();
            } catch (Exception e) {
                throw new IOException("TLS tidak tersedia: " + e.getMessage());
            }
        }
        return trustAll;
    }

    public static Response request(String url, String method, String user, String pass, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (c instanceof HttpsURLConnection) {
            ((HttpsURLConnection) c).setSSLSocketFactory(trustAll());
            ((HttpsURLConnection) c).setHostnameVerifier(ANY_HOST);
        }
        c.setConnectTimeout(8000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setRequestMethod(method);
        String auth = user + ":" + (pass == null ? "" : pass);
        c.setRequestProperty("Authorization", "Basic " + base64(auth.getBytes(StandardCharsets.UTF_8)));
        c.setRequestProperty("Accept", "application/json");
        if (body != null && !body.isEmpty()) {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setFixedLengthStreamingMode(b.length);
            try (OutputStream o = c.getOutputStream()) { o.write(b); }
        }
        int status = c.getResponseCode();
        InputStream is = status >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = "";
        if (is != null) {
            try (InputStream i = is) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = i.read(buf)) > 0) bo.write(buf, 0, n);
                text = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            }
        }
        c.disconnect();
        return new Response(status, text);
    }

    private static final char[] B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    static String base64(byte[] d) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length; i += 3) {
            int b0 = d[i] & 0xff, b1 = i + 1 < d.length ? d[i + 1] & 0xff : 0, b2 = i + 2 < d.length ? d[i + 2] & 0xff : 0;
            int v = (b0 << 16) | (b1 << 8) | b2;
            sb.append(B64[(v >> 18) & 63]).append(B64[(v >> 12) & 63]);
            sb.append(i + 1 < d.length ? B64[(v >> 6) & 63] : '=');
            sb.append(i + 2 < d.length ? B64[v & 63] : '=');
        }
        return sb.toString();
    }
}
