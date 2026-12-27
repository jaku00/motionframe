package fi.zukovits.kuvakehys;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Downloads the photos of an Immich share link (album or individual share) and keeps a local cache up to date.
 * Supports the old assets list, the album API and the newer timeline API. Stores metadata for each photo (<id>.json).
 */
public final class ImmichSync {
    static final String TAG = "MotionFrame";
    private static Handler handler;
    private static Context app;

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "kuvat");   // folder name kept for existing installations
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static synchronized void schedule(Context c) {
        if (handler != null) return;
        app = c.getApplicationContext();
        Net.init(app);
        HandlerThread t = new HandlerThread("immich");
        t.start();
        handler = new Handler(t.getLooper());
        handler.post(loop);
    }

    public static synchronized void syncNow(Context c) {
        schedule(c);
        handler.removeCallbacks(loop);
        handler.post(loop);
    }

    private static final Runnable loop = new Runnable() {
        @Override public void run() {
            Prefs p = new Prefs(app);
            long delay = p.syncMinutes() * 60000L;
            try {
                runOnce(app, p.shareUrl());
            } catch (Throwable e) {
                Log.e(TAG, "sync", e);
                State.syncStatus = L.s(app, R.string.sync_retry, stamp(app), e.getMessage());
                delay = 60000L;
            }
            handler.postDelayed(this, delay);
        }
    };

    static String stamp(Context c) {
        Context l = L.ctx(c);
        return new SimpleDateFormat(l.getString(R.string.fmt_stamp), l.getResources().getConfiguration().locale).format(new Date());
    }

    static void runOnce(Context c, String shareUrl) throws Exception {
        if (shareUrl == null || shareUrl.trim().isEmpty()) { State.syncStatus = L.s(c, R.string.sync_no_link); return; }
        Uri u = Uri.parse(shareUrl.trim());
        String base = u.getScheme() + "://" + u.getEncodedAuthority();
        String path = u.getEncodedPath() == null ? "" : u.getEncodedPath();
        String auth;
        int si = path.indexOf("/share/"), sl = path.indexOf("/s/");
        if (si >= 0) { base += path.substring(0, si); auth = "key=" + Uri.encode(path.substring(si + 7).replace("/", "")); }
        else if (sl >= 0) { base += path.substring(0, sl); auth = "slug=" + Uri.encode(path.substring(sl + 3).replace("/", "")); }
        else { State.syncStatus = L.s(c, R.string.sync_bad_link); return; }

        State.syncStatus = L.s(c, R.string.sync_listing, stamp(c));
        JSONObject link = new JSONObject(Net.getString(base + "/api/shared-links/me?" + auth));
        JSONArray assets = link.optJSONArray("assets");
        JSONObject album = link.optJSONObject("album");
        if ((assets == null || assets.length() == 0) && album != null) {
            String albumId = album.getString("id");
            try {
                JSONObject a = new JSONObject(Net.getString(base + "/api/albums/" + albumId + "?" + auth));
                assets = a.optJSONArray("assets");
            } catch (Exception e) { Log.w(TAG, "albums call: " + e.getMessage()); }
            if (assets == null || assets.length() == 0) assets = timeline(base, albumId, auth);
        }
        if (assets == null) assets = new JSONArray();

        File dir = dir(c);
        Set<String> wanted = new HashSet<>();
        int downloaded = 0, failed = 0, images = 0, metaFetched = 0;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            if (!"IMAGE".equalsIgnoreCase(a.optString("type", "IMAGE"))) continue;
            if (a.optBoolean("isTrashed", false)) continue;
            images++;
            String id = a.getString("id");
            if (!id.matches("[A-Za-z0-9-]{1,64}")) continue;   // ids become file names: no "../" from a server
            File f = new File(dir, id + ".jpg");
            wanted.add(f.getName());
            wanted.add(id + ".json");
            if (!f.exists() || f.length() == 0) {
                State.syncStatus = L.s(c, R.string.sync_downloading, stamp(c), i + 1, assets.length());
                try { Net.download(base + "/api/assets/" + id + "/thumbnail?size=preview&" + auth, f); downloaded++; }
                catch (Exception e) { Log.w(TAG, "download " + id + ": " + e.getMessage()); failed++; continue; }
            }
            if (!Meta.sidecar(f).exists()) {
                writeMeta(base, auth, a, f);
                metaFetched++;
            }
        }
        int removed = 0;
        File[] existing = dir.listFiles();
        if (existing != null && images > 0) {
            for (File f : existing) if (!wanted.contains(f.getName()) && f.delete()) removed++;
        }
        if (metaFetched > 0) Meta.invalidate();
        State.imageCount = images;
        Log.e(TAG, "sync done: photos " + images + ", downloaded " + downloaded + ", metadata " + metaFetched + ", failed " + failed);
        State.syncStatus = L.s(c, R.string.sync_done, stamp(c), images)
                + (downloaded > 0 ? L.s(c, R.string.sync_new, downloaded) : "")
                + (removed > 0 ? L.s(c, R.string.sync_removed, removed / 2) : "")
                + (failed > 0 ? L.s(c, R.string.sync_failed, failed) : "");
    }

    /** Fetch photo details (date, place, people). If the share hides metadata, the list data is used. */
    static void writeMeta(String base, String auth, JSONObject a, File f) {
        String date = localDate(a);
        String city = a.optString("city", ""), country = a.optString("country", "");
        List<String> people = new ArrayList<>();
        try {
            JSONObject full = new JSONObject(Net.getString(base + "/api/assets/" + a.getString("id") + "?" + auth));
            String d2 = localDate(full);
            if (d2 != null) date = d2;
            JSONObject ex = full.optJSONObject("exifInfo");
            if (ex != null) {
                if (!Meta.clean(ex.optString("city")).isEmpty()) city = ex.optString("city");
                if (!Meta.clean(ex.optString("country")).isEmpty()) country = ex.optString("country");
            }
            JSONArray pp = full.optJSONArray("people");
            if (pp != null) for (int j = 0; j < pp.length(); j++) {
                String n = Meta.clean(pp.getJSONObject(j).optString("name", ""));
                if (!n.isEmpty()) people.add(n);
            }
        } catch (Exception e) { Log.w(TAG, "metadata: " + e.getMessage()); }
        Meta.write(f, date, Meta.clean(city), Meta.clean(country), people);
    }

    /** Local capture time as yyyy-MM-dd... */
    static String localDate(JSONObject a) {
        String ldt = Meta.clean(a.optString("localDateTime", ""));
        if (ldt.length() >= 10) return ldt;
        String fc = Meta.clean(a.optString("fileCreatedAt", ""));
        if (fc.length() < 19) return fc.isEmpty() ? null : fc;
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = in.parse(fc.substring(0, 19));
            double off = a.optDouble("localOffsetHours", Double.NaN);
            SimpleDateFormat out = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            if (!Double.isNaN(off) && off >= -14 && off <= 14) {   // real time zones only; ignore nonsense from the server
                out.setTimeZone(TimeZone.getTimeZone("UTC"));
                d = new Date(d.getTime() + (long) (off * 3600000));
            }
            return out.format(d);
        } catch (Exception e) { return fc; }
    }

    /** Newer Immich: album photos by time bucket. */
    static JSONArray timeline(String base, String albumId, String auth) throws Exception {
        JSONArray out = new JSONArray();
        String q = "albumId=" + albumId + "&" + auth;
        String sizeParam = "";
        String bucketsJson;
        try { bucketsJson = Net.getString(base + "/api/timeline/buckets?" + q); }
        catch (IOException e) { sizeParam = "&size=MONTH"; bucketsJson = Net.getString(base + "/api/timeline/buckets?" + q + sizeParam); }
        JSONArray buckets = new JSONArray(bucketsJson);
        for (int i = 0; i < buckets.length(); i++) {
            String tb = buckets.getJSONObject(i).getString("timeBucket");
            String t = Net.getString(base + "/api/timeline/bucket?" + q + sizeParam + "&timeBucket=" + Uri.encode(tb)).trim();
            if (t.startsWith("[")) {
                JSONArray arr = new JSONArray(t);
                for (int j = 0; j < arr.length(); j++) out.put(arr.getJSONObject(j));
            } else {
                JSONObject o = new JSONObject(t);
                JSONArray ids = o.optJSONArray("id");
                if (ids == null) continue;
                JSONArray isImage = o.optJSONArray("isImage"), trashed = o.optJSONArray("isTrashed"),
                        created = o.optJSONArray("fileCreatedAt"), offs = o.optJSONArray("localOffsetHours"),
                        city = o.optJSONArray("city"), country = o.optJSONArray("country");
                for (int j = 0; j < ids.length(); j++) {
                    JSONObject a = new JSONObject();
                    a.put("id", ids.getString(j));
                    a.put("type", isImage == null || isImage.optBoolean(j, true) ? "IMAGE" : "VIDEO");
                    a.put("isTrashed", trashed != null && trashed.optBoolean(j, false));
                    if (created != null) a.put("fileCreatedAt", created.optString(j, ""));
                    if (offs != null && !offs.isNull(j)) a.put("localOffsetHours", offs.optDouble(j, 0));
                    if (city != null) a.put("city", city.optString(j, ""));
                    if (country != null) a.put("country", country.optString(j, ""));
                    out.put(a);
                }
            }
        }
        return out;
    }

    private ImmichSync() {}
}
