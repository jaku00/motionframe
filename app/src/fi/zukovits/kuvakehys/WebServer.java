package fi.zukovits.kuvakehys;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;

/**
 * Small HTTP server for the local network: Home Assistant control API (/api/...) and the optional web remote (/).
 */
public class WebServer {
    static final String TAG = "MotionFrame";
    final int port;
    private final Context c;
    private ServerSocket server;
    private volatile boolean running;
    /** At most this many requests at a time: a flood of connections cannot exhaust the tablet. */
    private final java.util.concurrent.Semaphore slots = new java.util.concurrent.Semaphore(8);
    /** Per-start secret for the settings form (CSRF): a page on another site cannot know it. */
    private final String csrf = randomToken();

    static String randomToken() {
        byte[] b = new byte[16];
        new java.security.SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** Request headers the server cares about. */
    static final class Req {
        String method, path, query = "", body = "", lang = "en";
        String host = "", origin = null, referer = null, auth = "", cookie = "";
    }

    WebServer(Context c, int port) { this.c = c; this.port = port; }

    void start() {
        running = true;
        new Thread(new Runnable() { public void run() { loop(); } }, "web").start();
    }

    void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
    }

    private void loop() {
        try {
            server = new ServerSocket(port);
            Log.i(TAG, "web server on port " + port);
            while (running) {
                final Socket s = server.accept();
                if (!slots.tryAcquire()) { try { s.close(); } catch (IOException ignored) {} continue; }
                new Thread(new Runnable() { public void run() {
                    try { handle(s); } finally { slots.release(); }
                } }, "web-req").start();
            }
        } catch (IOException e) {
            if (running) Log.w(TAG, "web: " + e.getMessage());
        }
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(10000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null) { s.close(); return; }
            int contentLength = 0, headers = 0;
            String line, acceptLang = "";
            Req r = new Req();
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                if (++headers > 100) { s.close(); return; }
                String lower = line.toLowerCase(java.util.Locale.ROOT);
                String value = line.indexOf(':') > 0 ? line.substring(line.indexOf(':') + 1).trim() : "";
                if (lower.startsWith("content-length:")) contentLength = Math.max(0, Integer.parseInt(value));
                else if (lower.startsWith("accept-language:")) acceptLang = value.toLowerCase(java.util.Locale.ROOT);
                else if (lower.startsWith("host:")) r.host = value;
                else if (lower.startsWith("origin:")) r.origin = value;
                else if (lower.startsWith("referer:")) r.referer = value;
                else if (lower.startsWith("authorization:")) r.auth = value;
                else if (lower.startsWith("cookie:")) r.cookie = value;
            }
            String forced = new Prefs(c).s("language");
            r.lang = "en".equals(forced) || "fi".equals(forced) ? forced : acceptLang.startsWith("fi") ? "fi" : "en";
            byte[] body = new byte[Math.min(contentLength, 65536)];
            int read = 0;
            while (read < body.length) { int n = in.read(body, read, body.length - read); if (n < 0) break; read += n; }
            String[] parts = requestLine.split(" ");
            r.method = parts[0];
            r.path = parts.length > 1 ? parts[1] : "/";
            if (r.path.contains("?")) { r.query = r.path.substring(r.path.indexOf('?') + 1); r.path = r.path.substring(0, r.path.indexOf('?')); }
            r.body = new String(body, 0, read, "UTF-8");
            route(s.getOutputStream(), r);
            s.close();
        } catch (Exception e) {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int ch;
        while ((ch = in.read()) >= 0) {
            if (ch == '\n') break;
            if (ch != '\r') b.write(ch);
            if (b.size() > 8192) break;
        }
        if (ch < 0 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    // ---------------- request checks

    /**
     * DNS rebinding guard: a web page on a public domain that resolves to the tablet's address would otherwise be
     * "same origin". Allowed Host names: IP addresses, single-label names and local suffixes.
     */
    static boolean hostAllowed(String host) {
        String h = host.toLowerCase(java.util.Locale.ROOT);
        if (h.startsWith("[")) return true;                                    // IPv6 literal
        int colon = h.lastIndexOf(':');
        if (colon >= 0) h = h.substring(0, colon);
        if (h.isEmpty()) return true;                                          // HTTP/1.0 clients
        if (h.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return true;
        if (!h.contains(".")) return true;
        return h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home") || h.endsWith(".internal") || h.endsWith(".home.arpa");
    }

    /** CSRF guard: browsers send Origin (or at least Referer) with cross-site POSTs; it must be this server. */
    static boolean sameOrigin(Req r) {
        String o = r.origin != null ? r.origin : r.referer;
        if (o == null) return true;                     // not a browser (Home Assistant, curl)
        if (o.equals("null")) return false;
        try { return new java.net.URI(o).getRawAuthority().equalsIgnoreCase(r.host); } catch (Exception e) { return false; }
    }

    static String param(String query, String name) {
        for (String kv : query.split("&")) if (kv.startsWith(name + "=")) {
            try { return URLDecoder.decode(kv.substring(name.length() + 1), "UTF-8"); } catch (Exception e) { return ""; }
        }
        return null;
    }

    static String cookie(String header, String name) {
        for (String part : header.split(";")) {
            String t = part.trim();
            if (t.startsWith(name + "=")) return t.substring(name.length() + 1);
        }
        return null;
    }

    static boolean eq(String a, String b) {
        if (a == null || b == null) return false;
        return java.security.MessageDigest.isEqual(a.getBytes(java.nio.charset.Charset.forName("UTF-8")), b.getBytes(java.nio.charset.Charset.forName("UTF-8")));
    }

    /** Optional access key (Settings - Home Assistant - Access key): header, ?key= or the page's cookie. */
    static boolean keyOk(Prefs p, Req r) {
        String key = p.s("apiKey").trim();
        if (key.isEmpty()) return true;
        String a = r.auth.regionMatches(true, 0, "Bearer ", 0, 7) ? r.auth.substring(7).trim() : null;
        return eq(key, a) || eq(key, param(r.query, "key")) || eq(key, cookie(r.cookie, "mfkey"));
    }

    private void route(OutputStream out, Req r) throws IOException {
        Prefs p = new Prefs(c);
        Context lc = L.ctx(c, r.lang);
        String method = r.method, path = r.path, query = r.query, body = r.body;
        if (!hostAllowed(r.host)) { send(out, 403, "text/plain", "host not allowed"); return; }
        if (!keyOk(p, r)) {
            if (path.equals("/")) { send(out, 401, "text/html; charset=utf-8", keyPage(lc)); return; }
            send(out, 401, "application/json", "{\"error\":\"access key required\"}");
            return;
        }
        if (path.equals("/") && param(query, "key") != null) {   // remember the key in a cookie, then drop it from the address
            out.write(("HTTP/1.1 303 See Other\r\nLocation: /\r\nSet-Cookie: mfkey=" + param(query, "key").replaceAll("[^\\x21-\\x7e]", "")
                    + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=31536000\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            return;
        }
        boolean action = path.startsWith("/api/") && !path.equals("/api/status");
        if ((action || path.equals("/set")) && (!method.equals("POST") || !sameOrigin(r))) {
            // commands only as POST from this server's own page or a non-browser client: no <img src=...> tricks
            send(out, method.equals("POST") ? 403 : 405, "application/json", "{\"error\":\"use POST from the same origin\"}");
            return;
        }
        switch (path) {
            case "/api/status": send(out, 200, "application/json", status(c).toString()); return;
            case "/api/wake": service("wake"); send(out, 200, "application/json", "{\"ok\":true}"); return;
            case "/api/sleep": service("sleep"); send(out, 200, "application/json", "{\"ok\":true}"); return;
            case "/api/next":
                c.sendBroadcast(new Intent(SlideshowActivity.ACTION_NEXT).setPackage(c.getPackageName()));
                send(out, 200, "application/json", "{\"ok\":true}"); return;
            case "/api/sync": ImmichSync.syncNow(c); send(out, 200, "application/json", "{\"ok\":true}"); return;
            case "/api/theme": {   // ?id=<theme> for a preview; without id today's theme
                String id = "";
                for (String kv : query.split("&")) if (kv.startsWith("id=")) id = kv.substring(3).replaceAll("[^a-z]", "");
                c.sendBroadcast(new Intent(SlideshowActivity.ACTION_THEME).setPackage(c.getPackageName()).putExtra("id", id));
                send(out, 200, "application/json", "{\"ok\":true}"); return;
            }
        }
        if (!p.b("webRemote")) { send(out, 404, "text/plain; charset=utf-8", lc.getString(R.string.web_disabled)); return; }
        if (path.equals("/set") && method.equals("POST")) {
            Map<String, String> form = parseForm(body);
            if (!eq(csrf, form.get("csrf"))) { send(out, 403, "text/plain", "form expired - reload the page"); return; }
            String oldUrl = p.shareUrl();
            for (Prefs.Section sec : Prefs.SECTIONS) for (Prefs.Group g : sec.groups) for (Prefs.Def d : g.defs) {
                if (d.type == Prefs.Type.BOOL) p.putFromString(d, form.containsKey(d.key) ? "on" : "off");
                else if (form.containsKey(d.key)) p.putFromString(d, form.get(d.key));
            }
            service("refreshInfo");
            if (!oldUrl.equals(p.shareUrl())) ImmichSync.syncNow(c);
            out.write(("HTTP/1.1 303 See Other\r\nLocation: /?saved=1\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            return;
        }
        if (path.equals("/")) { send(out, 200, "text/html; charset=utf-8", page(p, query.contains("saved=1"), lc)); return; }
        send(out, 404, "text/plain", "404");
    }

    private void service(String action) {
        c.startService(new Intent(c, MotionService.class).setAction(action));
    }

    static JSONObject status(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("screen", State.screenOn && !State.sleeping ? "on" : "off");
            o.put("sleeping", State.sleeping);
            o.put("last_motion_seconds", (SystemClock.elapsedRealtime() - State.lastMotion) / 1000);
            o.put("motion_score", Math.round(State.lastScore * 10) / 10.0);
            o.put("images", State.imageCount);
            o.put("sync", State.syncStatus);
            o.put("camera", State.cameraStatus);
            String crash = CrashLog.last(c);
            o.put("last_crash", crash == null ? JSONObject.NULL : crash.substring(0, Math.min(crash.length(), 19)));
        } catch (Exception ignored) {}
        return o;
    }

    /** Asks for the access key when one is set. */
    private static String keyPage(Context lc) {
        return "<!DOCTYPE html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>"
                + esc(lc.getString(R.string.app_name)) + "</title></head><body style='font:17px -apple-system,Roboto,sans-serif;max-width:420px;margin:60px auto;padding:0 18px'>"
                + "<h2>" + esc(lc.getString(R.string.app_name)) + "</h2><form method=get action=/><p>" + esc(lc.getString(R.string.web_key_prompt))
                + "</p><input name=key type=password autofocus style='font:inherit;padding:10px;width:100%;box-sizing:border-box'>"
                + "<p><button style='font:inherit;padding:10px 18px'>OK</button></p></form></body></html>";
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> m = new HashMap<>();
        for (String kv : body.split("&")) {
            int i = kv.indexOf('=');
            if (i <= 0) continue;
            try { m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8")); } catch (Exception ignored) {}
        }
        return m;
    }

    private static void send(OutputStream out, int code, String type, String body) throws IOException {
        byte[] b = body.getBytes("UTF-8");
        String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Error") + "\r\nContent-Type: " + type
                + "\r\nContent-Length: " + b.length + "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff"
                + "\r\nX-Frame-Options: DENY\r\nReferrer-Policy: same-origin\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        out.write(b);
        out.flush();
    }

    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** iOS-style settings page, built from the same schema as the on-device settings. */
    private String page(Prefs p, boolean saved, Context lc) {
        StringBuilder h = new StringBuilder();
        h.append("<!DOCTYPE html><html lang=fi><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>")
         .append("<title>").append(esc(lc.getString(R.string.app_name))).append("</title><style>")
         .append("body{margin:0;font:17px -apple-system,BlinkMacSystemFont,'SF Pro Text',Segoe UI,Roboto,sans-serif;background:linear-gradient(160deg,#e9eefc,#f6eef5 60%,#eef6f2);min-height:100vh;color:#000}")
         .append(".w{max-width:720px;margin:0 auto;padding:28px 18px 80px}h1{font-size:34px;font-weight:700;margin:8px 4px 18px}")
         .append("h2{font-size:22px;font-weight:700;margin:30px 4px 10px;display:flex;align-items:center;gap:10px}")
         .append(".ic{width:30px;height:30px;border-radius:8px;color:#fff;display:inline-flex;align-items:center;justify-content:center;font-size:16px}")
         .append(".hd{font-size:13px;color:#6d6d72;text-transform:uppercase;margin:18px 16px 6px}.ft{font-size:13px;color:#6d6d72;margin:6px 16px 0}")
         .append(".card{background:rgba(255,255,255,.72);backdrop-filter:blur(30px);-webkit-backdrop-filter:blur(30px);border:1px solid rgba(255,255,255,.8);border-radius:26px;overflow:hidden;box-shadow:0 8px 30px rgba(0,0,0,.06)}")
         .append(".row{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:12px 18px;min-height:30px;border-top:.5px solid rgba(60,60,67,.2)}.row:first-child{border-top:0}")
         .append(".row input[type=text],.row input[type=number]{border:0;background:transparent;text-align:right;font:inherit;color:#3c3c43;flex:1;min-width:0;outline:0}")
         .append(".row input[type=number]{max-width:110px}.sub{font-size:13px;color:#8e8e93}")
         .append(".sw{position:relative;width:51px;height:31px;flex:none}.sw input{opacity:0;width:0;height:0}.sl{position:absolute;inset:0;background:#e9e9ea;border-radius:31px;transition:.25s}")
         .append(".sl:before{content:'';position:absolute;width:27px;height:27px;left:2px;top:2px;background:#fff;border-radius:50%;box-shadow:0 3px 8px rgba(0,0,0,.15);transition:.25s}")
         .append(".sw input:checked+.sl{background:#34c759}.sw input:checked+.sl:before{transform:translateX(20px)}")
         .append("input[type=range]{flex:1;accent-color:#007aff}")
         .append(".bar{position:sticky;bottom:16px;display:flex;gap:10px;justify-content:center;margin-top:28px;flex-wrap:wrap}")
         .append("button{font:600 17px inherit;border:0;border-radius:999px;padding:14px 22px;background:rgba(255,255,255,.75);backdrop-filter:blur(20px);-webkit-backdrop-filter:blur(20px);box-shadow:0 6px 20px rgba(0,0,0,.1);color:#007aff;cursor:pointer}")
         .append("button.p{background:#007aff;color:#fff}.ok{background:#34c759;color:#fff;border-radius:16px;padding:12px 18px;margin-bottom:14px}")
         .append(".st{font-size:15px;color:#3c3c43}</style></head><body><div class=w><h1>").append(esc(lc.getString(R.string.app_name))).append("</h1>");
        if (saved) h.append("<div class=ok>").append(esc(lc.getString(R.string.web_saved))).append("</div>");
        h.append("<div class=card>")
         .append(row(lc.getString(R.string.st_screen), lc.getString(State.sleeping || !State.screenOn ? R.string.web_standby : R.string.web_on)))
         .append(row("Immich", State.syncStatus == null ? lc.getString(R.string.sync_not_run) : State.syncStatus))
         .append(row(lc.getString(R.string.motion_now), lc.getString(R.string.web_motion_line, State.lastScore, State.threshold)))
         .append("</div><div class=bar style='position:static;margin-top:14px'>")
         .append(btn("/api/wake", lc.getString(R.string.web_wake))).append(btn("/api/next", lc.getString(R.string.web_next)))
         .append(btn("/api/sleep", lc.getString(R.string.web_sleep))).append(btn("/api/sync", lc.getString(R.string.web_sync)))
         .append(btn("/api/theme", lc.getString(R.string.web_theme)))
         .append("</div><form method=post action=/set><input type=hidden name=csrf value=").append(csrf).append(">");
        for (Prefs.Section sec : Prefs.SECTIONS) {
            if (sec.groups.isEmpty()) continue;
            h.append("<h2><span class=ic style='background:#").append(String.format("%06X", sec.color & 0xFFFFFF)).append("'>")
             .append(esc(sec.glyph)).append("</span>").append(esc(L.str(lc, sec.title()))).append("</h2>");
            for (Prefs.Group g : sec.groups) {
                if (g.header != null) h.append("<div class=hd>").append(esc(L.str(lc, g.header))).append("</div>");
                h.append("<div class=card>");
                for (Prefs.Def d : g.defs) {
                    h.append("<label class=row><span>").append(esc(L.str(lc, d.title())));
                    String sub = L.str(lc, d.subtitle());
                    if (!sub.isEmpty()) h.append("<br><span class=sub>").append(esc(sub)).append("</span>");
                    h.append("</span>");
                    switch (d.type) {
                        case BOOL:
                            h.append("<span class=sw><input type=checkbox name=").append(d.key).append(p.b(d.key) ? " checked" : "").append("><span class=sl></span></span>");
                            break;
                        case SLIDER:
                            h.append("<input type=range name=").append(d.key).append(" min=").append(d.min).append(" max=").append(d.max)
                             .append(" value=").append(p.i(d.key)).append(">");
                            break;
                        case INT: {
                            String unit = Prefs.UNIT_DAYS.equals(d.unit) ? lc.getString(R.string.unit_days) : Prefs.UNIT_HOUR.equals(d.unit) ? ":00" : d.unit;
                            h.append("<input type=number name=").append(d.key).append(" min=").append(d.min).append(" max=").append(d.max)
                             .append(" value=").append(p.i(d.key)).append(">").append(unit != null ? "<span class=sub>" + esc(unit) + "</span>" : "");
                            break;
                        }
                        case CHOICE:
                            h.append("<select name=").append(d.key).append(">");
                            for (String o : d.choices) h.append("<option value=").append(o).append(o.equals(p.s(d.key)) ? " selected>" : ">")
                                    .append(esc(L.choice(lc, d.key, o))).append("</option>");
                            h.append("</select>");
                            break;
                        default:
                            h.append("<input type=text name=").append(d.key).append(" value=\"").append(esc(p.s(d.key))).append("\">");
                    }
                    h.append("</label>");
                }
                h.append("</div>");
                if (g.footer != null) h.append("<div class=ft>").append(esc(L.str(lc, g.footer))).append("</div>");
            }
        }
        h.append("<div class=bar><button class=p type=submit>").append(esc(lc.getString(R.string.web_save))).append("</button></div></form></div>")
         .append("<script>document.querySelectorAll('[data-a]').forEach(b=>b.onclick=e=>{e.preventDefault();fetch(b.dataset.a,{method:'POST'}).then(()=>setTimeout(()=>location.reload(),800))})</script>")
         .append("</body></html>");
        return h.toString();
    }

    private static String row(String k, String v) {
        return "<div class=row><span>" + esc(k) + "</span><span class=st>" + esc(v) + "</span></div>";
    }

    private static String btn(String a, String t) { return "<button data-a='" + a + "'>" + esc(t) + "</button>"; }
}
