package fi.zukovits.kuvakehys;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Photo metadata (capture date, place, people) from the side file <id>.json. */
public final class Meta {
    public int year = 0, month = 0, day = 0;   // month 1..12
    public String city = "", country = "";
    public List<String> people = new ArrayList<>();


    private static final Map<String, Meta> cache = new HashMap<>();

    public static File sidecar(File img) {
        String n = img.getName();
        int dot = n.lastIndexOf('.');
        return new File(img.getParentFile(), (dot > 0 ? n.substring(0, dot) : n) + ".json");
    }

    public static synchronized Meta of(File img) {
        String k = img.getPath();
        Meta m = cache.get(k);
        if (m != null) return m;
        m = new Meta();
        File sc = sidecar(img);
        if (sc.exists()) {
            try {
                FileInputStream in = new FileInputStream(sc);
                m.parse(new JSONObject(new String(Net.readAll(in), "UTF-8")));
            } catch (Exception ignored) {}
        }
        cache.put(k, m);
        return m;
    }

    public static synchronized void invalidate() { cache.clear(); }

    void parse(JSONObject o) {
        String date = o.optString("date", "");
        if (date.length() >= 10) {
            try {
                year = Integer.parseInt(date.substring(0, 4));
                month = Integer.parseInt(date.substring(5, 7));
                day = Integer.parseInt(date.substring(8, 10));
            } catch (Exception ignored) {}
        }
        city = clean(o.optString("city", ""));
        country = clean(o.optString("country", ""));
        JSONArray p = o.optJSONArray("people");
        if (p != null) for (int i = 0; i < p.length(); i++) {
            String s = clean(p.optString(i, ""));
            if (!s.isEmpty()) people.add(s);
        }
    }

    static String clean(String s) { return s == null || "null".equals(s) ? "" : s.trim(); }

    /** Write the side file. */
    public static void write(File img, String date, String city, String country, List<String> people) {
        try {
            JSONObject o = new JSONObject();
            o.put("date", date == null ? "" : date);
            o.put("city", city == null ? "" : city);
            o.put("country", country == null ? "" : country);
            JSONArray a = new JSONArray();
            if (people != null) for (String s : people) a.put(s);
            o.put("people", a);
            FileOutputStream out = new FileOutputStream(sidecar(img));
            out.write(o.toString().getBytes("UTF-8"));
            out.close();
        } catch (Exception ignored) {}
    }

    public boolean hasDate() { return year > 1900 && month > 0 && day > 0; }

    /** How many years ago this photo was taken on this day, or 0. */
    public int yearsAgoToday() {
        if (!hasDate()) return 0;
        Calendar c = Calendar.getInstance();
        if (c.get(Calendar.MONTH) + 1 == month && c.get(Calendar.DAY_OF_MONTH) == day) {
            int y = c.get(Calendar.YEAR) - year;
            return y > 0 ? y : 0;
        }
        return 0;
    }

    /** "June 12, 2021 · Porvoo · Anna, Mikko" in the configured language. */
    public String label(android.content.Context c) {
        StringBuilder sb = new StringBuilder();
        if (hasDate()) {
            android.content.Context lc = L.ctx(c);
            Calendar cal = Calendar.getInstance();
            cal.set(year, month - 1, day);
            sb.append(new java.text.SimpleDateFormat(lc.getString(R.string.fmt_photo_date),
                    lc.getResources().getConfiguration().locale).format(cal.getTime()));
        }
        String place = !city.isEmpty() ? city : country;
        if (!place.isEmpty()) { if (sb.length() > 0) sb.append("  ·  "); sb.append(place); }
        if (!people.isEmpty()) {
            if (sb.length() > 0) sb.append("  ·  ");
            for (int i = 0; i < people.size() && i < 4; i++) { if (i > 0) sb.append(", "); sb.append(people.get(i)); }
            if (people.size() > 4) sb.append(" +").append(people.size() - 4);
        }
        return sb.toString();
    }
}
