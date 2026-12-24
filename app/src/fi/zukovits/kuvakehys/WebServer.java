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
                new Thread(new Runnable() { public void run() { handle(s); } }).start();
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
            int contentLength = 0;
            String line, acceptLang = "";
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                String lower = line.toLowerCase();
                if (lower.startsWith("content-length:")) contentLength = Integer.parseInt(line.substring(15).trim());
                else if (lower.startsWith("accept-language:")) acceptLang = lower.substring(16).trim();
            }
            String forced = new Prefs(c).s("language");
            String lang = "en".equals(forced) || "fi".equals(forced) ? forced : acceptLang.startsWith("fi") ? "fi" : "en";
            byte[] body = new byte[Math.min(contentLength, 65536)];
            int read = 0;
            while (read < body.length) { int n = in.read(body, read, body.length - read); if (n < 0) break; read += n; }
            String[] parts = requestLine.split(" ");
            String method = parts[0], path = parts.length > 1 ? parts[1] : "/";
            String query = "";
            if (path.contains("?")) { query = path.substring(path.indexOf('?') + 1); path = path.substring(0, path.indexOf('?')); }
            route(s.getOutputStream(), method, path, query, new String(body, 0, read, "UTF-8"), lang);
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

    private void route(OutputStream out, String method, String path, String query, String body, String lang) throws IOException {
        Prefs p = new Prefs(c);
        Context lc = L.ctx(c, lang);
        switch (path) {
            case "/api/status": send(out, 200, "application/json", status().toString()); return;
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

    static JSONObject status() {
        JSONObject o = new JSONObject();
        try {
            o.put("screen", State.screenOn && !State.sleeping ? "on" : "off");
            o.put("sleeping", State.sleeping);
            o.put("last_motion_seconds", (SystemClock.elapsedRealtime() - State.lastMotion) / 1000);
            o.put("motion_score", Math.round(State.lastScore * 10) / 10.0);
            o.put("images", State.imageCount);
            o.put("sync", State.syncStatus);
            o.put("camera", State.cameraStatus);
        } catch (Exception ignored) {}
        return o;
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
                + "\r\nContent-Length: " + b.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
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
         .append("</div><form method=post action=/set>");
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
