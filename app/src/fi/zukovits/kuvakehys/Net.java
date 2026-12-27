package fi.zukovits.kuvakehys;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * HTTP helpers. For HTTPS, the bundled Mozilla root list is trusted in addition to the system roots, because
 * Android 6 does not know newer roots (e.g. Let's Encrypt ISRG Root X1).
 */
public final class Net {
    static final String TAG = "MotionFrame";
    private static SSLSocketFactory factory;

    public static synchronized void init(Context c) {
        if (factory != null) return;
        try {
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            InputStream in = c.getAssets().open("cacert.pem");
            String pem = new String(readAll(in), "US-ASCII");
            // Android 6 cannot parse a PEM file with comments: split the blocks ourselves
            int n = 0, pos = 0;
            while (true) {
                int b = pem.indexOf("-----BEGIN CERTIFICATE-----", pos);
                if (b < 0) break;
                int e = pem.indexOf("-----END CERTIFICATE-----", b);
                if (e < 0) break;
                String body = pem.substring(b + 27, e).replaceAll("\\s", "");
                pos = e + 25;
                try {
                    byte[] der = android.util.Base64.decode(body, android.util.Base64.DEFAULT);
                    Certificate cert = cf.generateCertificate(new java.io.ByteArrayInputStream(der));
                    ks.setCertificateEntry("ca" + (n++), cert);
                } catch (Exception ignored) {}
            }
            State.certCount = n;
            TrustManagerFactory bundled = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            bundled.init(ks);
            TrustManagerFactory system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            system.init((KeyStore) null);
            final X509TrustManager a = first(system.getTrustManagers()), b = first(bundled.getTrustManagers());
            X509TrustManager both = new X509TrustManager() {
                public void checkClientTrusted(X509Certificate[] ch, String t) throws CertificateException { a.checkClientTrusted(ch, t); }
                public void checkServerTrusted(X509Certificate[] ch, String t) throws CertificateException {
                    try { a.checkServerTrusted(ch, t); } catch (CertificateException e) { b.checkServerTrusted(ch, t); }
                }
                public X509Certificate[] getAcceptedIssuers() { return a.getAcceptedIssuers(); }
            };
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{both}, null);
            factory = ctx.getSocketFactory();
            Log.i(TAG, "root certificates loaded: " + n);
        } catch (Exception e) {
            Log.e(TAG, "loading certificates", e);
            State.certCount = -1;
        }
    }

    private static X509TrustManager first(TrustManager[] tms) {
        for (TrustManager t : tms) if (t instanceof X509TrustManager) return (X509TrustManager) t;
        throw new IllegalStateException("ei X509TrustManageria");
    }

    public static HttpURLConnection open(String url, int readTimeoutMs) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        if (h instanceof HttpsURLConnection && factory != null) ((HttpsURLConnection) h).setSSLSocketFactory(factory);
        h.setConnectTimeout(15000);
        h.setReadTimeout(readTimeoutMs);
        h.setRequestProperty("User-Agent", "MotionFrame (Android)");
        h.setInstanceFollowRedirects(true);
        return h;
    }

    static String safe(String url) { return url.replaceAll("(key|slug)=[^&]+", "$1=***"); }

    private static HttpURLConnection get(String url) throws IOException {
        HttpURLConnection h = open(url, 60000);
        h.setRequestProperty("Accept", "application/json, text/calendar, image/*, */*");
        int code = h.getResponseCode();
        if (code != 200) {
            String body = "";
            try { InputStream es = h.getErrorStream(); if (es != null) body = new String(readAll(es), "UTF-8"); } catch (Exception ignored) {}
            h.disconnect();
            if (body.length() > 200) body = body.substring(0, 200);
            throw new IOException("HTTP " + code + " " + safe(url) + " " + body);
        }
        return h;
    }

    /** Size limits: a misbehaving server cannot fill the memory or the storage. */
    static final long MAX_TEXT = 16L * 1024 * 1024, MAX_IMAGE = 80L * 1024 * 1024, MAX_APK = 300L * 1024 * 1024;

    public static String getString(String url) throws IOException {
        HttpURLConnection h = get(url);
        try {
            if (h.getContentLength() > MAX_TEXT) throw new IOException("response too large");
            return new String(readAll(new Limited(h.getInputStream(), MAX_TEXT)), "UTF-8");
        } finally { h.disconnect(); }
    }

    /** Stream that fails instead of reading past a limit. */
    static final class Limited extends java.io.FilterInputStream {
        long left;
        Limited(InputStream in, long max) { super(in); left = max; }
        @Override public int read() throws IOException { if (left <= 0) throw new IOException("response too large"); int b = super.read(); if (b >= 0) left--; return b; }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) throw new IOException("response too large");
            int n = super.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }
    }

    public static void download(String url, File target) throws IOException { download(url, target, MAX_IMAGE); }

    public static void download(String url, File target, long max) throws IOException {
        HttpURLConnection h = get(url);
        if (h.getContentLength() > max) { h.disconnect(); throw new IOException("file too large"); }
        File tmp = new File(target.getPath() + ".tmp");
        try {
            InputStream in = new Limited(h.getInputStream(), max);
            FileOutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[64 * 1024];
            int n;
            try { while ((n = in.read(buf)) > 0) out.write(buf, 0, n); } finally { out.close(); in.close(); }
            if (!tmp.renameTo(target)) throw new IOException("rename");
        } finally {
            h.disconnect();
            if (tmp.exists()) tmp.delete();
        }
    }

    public static int postJson(String url, String json) throws IOException {
        HttpURLConnection h = open(url, 15000);
        h.setDoOutput(true);
        h.setRequestMethod("POST");
        h.setRequestProperty("Content-Type", "application/json");
        byte[] b = json.getBytes("UTF-8");
        h.setFixedLengthStreamingMode(b.length);
        OutputStream o = h.getOutputStream();
        o.write(b);
        o.close();
        int code = h.getResponseCode();
        h.disconnect();
        return code;
    }

    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toByteArray();
    }

    private Net() {}
}
