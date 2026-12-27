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

    /** Device health for apkdock's device list: free storage, uptimes, last crash, photo count. */
    static String health(Context c) {
        StringBuilder q = new StringBuilder();
        try {
            q.append("&free=").append(c.getFilesDir().getUsableSpace() / (1024 * 1024));
            q.append("&uptime=").append(android.os.SystemClock.elapsedRealtime() / 1000);
            q.append("&appUptime=").append((android.os.SystemClock.elapsedRealtime() - CrashLog.STARTED) / 1000);
            String crash = CrashLog.last(c);
            if (crash != null && crash.length() >= 19) q.append("&crash=").append(android.net.Uri.encode(crash.substring(0, 19)));
            if (State.imageCount > 0) q.append("&info=").append(android.net.Uri.encode(State.imageCount + " photos"));
        } catch (Exception ignored) {}
        return q.toString();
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
                    + "&versionName=" + android.net.Uri.encode(currentName(c))
                    + health(c);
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
            long free = c.getCacheDir().getUsableSpace();
            if (free < 100L * 1024 * 1024) { status = L.s(c, R.string.upd_failed, "storage full"); busy = false; return; }
            status = L.s(c, R.string.upd_downloading, latestName);
            Net.download(latestUrl, f, Net.MAX_APK);
            if (latestSha != null && !latestSha.isEmpty()) {
                String got = sha256(f);
                if (!got.equalsIgnoreCase(latestSha)) { status = L.s(c, R.string.upd_checksum); f.delete(); busy = false; return; }
            }
            String bad = verify(c, f);
            if (bad != null) {   // never install what is not a newer build of this very app
                Log.e(TAG, "update refused: " + bad);
                status = L.s(c, R.string.upd_failed, bad);
                f.delete(); busy = false; return;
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

    /**
     * The downloaded APK must be this app (same package name), signed with the same key as the installed app and
     * newer. As device owner the app installs without asking, so a wrong or tampered server must not be able to
     * slip in another app. Returns null when everything matches, otherwise the reason.
     */
    @SuppressWarnings("deprecation")
    static String verify(Context c, File f) {
        android.content.pm.PackageManager pm = c.getPackageManager();
        android.content.pm.PackageInfo a = pm.getPackageArchiveInfo(f.getPath(), android.content.pm.PackageManager.GET_SIGNATURES);
        if (a == null) return "not an APK";
        if (!c.getPackageName().equals(a.packageName)) return "wrong package " + a.packageName;
        if (a.versionCode <= currentCode(c)) return "not newer (" + a.versionCode + ")";
        try {
            android.content.pm.PackageInfo me = pm.getPackageInfo(c.getPackageName(), android.content.pm.PackageManager.GET_SIGNATURES);
            if (a.signatures == null || a.signatures.length == 0) return "not signed";
            java.util.Set<String> mine = new java.util.HashSet<>(), theirs = new java.util.HashSet<>();
            for (android.content.pm.Signature s : me.signatures) mine.add(s.toCharsString());
            for (android.content.pm.Signature s : a.signatures) theirs.add(s.toCharsString());
            if (!mine.equals(theirs)) return "signed with a different key";
        } catch (Exception e) {
            return "signature check failed";
        }
        return null;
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
