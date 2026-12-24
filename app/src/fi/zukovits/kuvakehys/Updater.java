package fi.zukovits.kuvakehys;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Updates from an apkdock server on the local network (https://github.com/jaku00/apkdock).
 * Checks run in the background at a configurable interval; installing happens only from the settings button.
 * As device owner the installation needs no confirmation from Android.
 */
public final class Updater {
    static final String TAG = "MotionFrame";

    public static volatile int latestCode = 0;
    public static volatile String latestName = null;
    public static volatile String latestNotes = null;
    public static volatile String status = null;   // null = not checked yet
    public static volatile boolean busy = false;
    private static volatile String latestUrl = null, latestSha = null;

    public static int currentCode(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    public static String currentName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    public static boolean available(Context c) { return latestCode > currentCode(c) && latestUrl != null; }

    static String base(Prefs p) {
        String u = p.s("updateUrl").trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        // Some keyboards type ':' instead of '.' in numbers: 192:168:1:10:8090 -> 192.168.1.10:8090
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,3})[:,](\\d{1,3})[:,](\\d{1,3})[:,](\\d{1,3})").matcher(u);
        if (m.find()) u = u.substring(0, m.start()) + m.group(1) + "." + m.group(2) + "." + m.group(3) + "." + m.group(4) + u.substring(m.end());
        u = u.replace(" ", "");
        if (!u.isEmpty() && !u.startsWith("http")) u = "http://" + u;
        return u;
    }

    static String stamp(Context c) { return ImmichSync.stamp(c); }

    /** Ask the server for the newest version (does not install). Runs on the network thread. */
    public static void check(Context c) {
        Prefs p = new Prefs(c);
        String base = base(p);
        if (base.isEmpty()) { status = L.s(c, R.string.upd_no_server); return; }
        try {
            // The device reports its name and version for apkdock's device list
            String id = android.provider.Settings.Secure.getString(c.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
            String q = "/api/latest?package=" + c.getPackageName()
                    + "&device=" + android.net.Uri.encode(id == null ? "" : id)
                    + "&name=" + android.net.Uri.encode(p.s("deviceName").trim().isEmpty() ? "MotionFrame" : p.s("deviceName").trim())
                    + "&version=" + currentCode(c)
                    + "&versionName=" + android.net.Uri.encode(currentName(c));
            JSONObject o = new JSONObject(Net.getString(base + q));
            latestCode = o.getInt("versionCode");
            latestName = o.optString("versionName", String.valueOf(latestCode));
            latestSha = o.optString("sha256", null);
            latestNotes = o.optString("notes", "").trim();
            String url = o.getString("url");
            latestUrl = url.startsWith("http") ? url : base + (url.startsWith("/") ? "" : "/") + url;
            status = available(c) ? L.s(c, R.string.upd_available, stamp(c), latestName) : L.s(c, R.string.upd_uptodate, stamp(c));
        } catch (Exception e) {
            if (String.valueOf(e.getMessage()).startsWith("HTTP 404")) { status = L.s(c, R.string.upd_unknown_app, stamp(c)); return; }
            Log.e(TAG, "update check: " + e);
            status = L.s(c, R.string.upd_error, stamp(c), e.getMessage());
        }
    }

    /** Download, verify the SHA-256 and install. Runs on a background thread. */
    public static void install(Context c) {
        if (busy) return;
        busy = true;
        try {
            if (!available(c)) { check(c); if (!available(c)) { busy = false; return; } }
            File f = new File(c.getCacheDir(), "update.apk");
            status = L.s(c, R.string.upd_downloading, latestName);
            Net.download(latestUrl, f);
            if (latestSha != null && !latestSha.isEmpty()) {
                String got = sha256(f);
                if (!got.equalsIgnoreCase(latestSha)) { status = L.s(c, R.string.upd_checksum); f.delete(); busy = false; return; }
            }
            status = L.s(c, R.string.upd_installing, latestName);
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(c.getPackageName());
            int id = pi.createSession(sp);
            PackageInstaller.Session s = pi.openSession(id);
            OutputStream out = s.openWrite("base.apk", 0, f.length());
            InputStream in = new FileInputStream(f);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            s.fsync(out);
            out.close();
            Intent done = new Intent(c, Result.class);
            PendingIntent pend = PendingIntent.getBroadcast(c, id, done, PendingIntent.FLAG_UPDATE_CURRENT);
            s.commit(pend.getIntentSender());
            s.close();
            // On success Android stops the app; BootReceiver starts it again (MY_PACKAGE_REPLACED), and as HOME app it returns anyway
        } catch (Exception e) {
            Log.e(TAG, "update", e);
            status = L.s(c, R.string.upd_failed, e.getMessage());
            busy = false;
        }
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        in.close();
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** Installation result. If the app is not device owner, Android asks for confirmation. */
    public static class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); c.startActivity(confirm); }
                status = L.s(c, R.string.upd_confirm);
            } else if (st == PackageInstaller.STATUS_SUCCESS) {
                status = L.s(c, R.string.upd_installed);
            } else {
                status = L.s(c, R.string.upd_failed, i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            }
            busy = false;
        }
    }

    private Updater() {}
}
