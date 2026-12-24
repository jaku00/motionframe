package fi.zukovits.kuvakehys;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Weather (Open-Meteo) and calendar (iCal). Runs on the service's network thread. */
public final class Info {
    static final String TAG = "MotionFrame";

    public static void refreshWeather(Context c) {
        Prefs p = new Prefs(c);
        if (!p.b("weather")) { State.weatherText = null; State.weatherDetail = null; State.weatherCode = -1; return; }
        if (p.s("lat").trim().isEmpty() || p.s("lon").trim().isEmpty()) {
            State.weatherText = null; State.weatherError = L.s(c, R.string.wx_no_location); return;
        }
        try {
            String url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                    + "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1",
                    p.d("lat"), p.d("lon"));
            JSONObject o = new JSONObject(Net.getString(url));
            JSONObject cur = o.getJSONObject("current");
            int code = cur.optInt("weather_code", 0);
            State.weatherCode = code;
            boolean day = cur.optInt("is_day", 1) == 1;
            long t = Math.round(cur.getDouble("temperature_2m"));
            JSONObject d = o.optJSONObject("daily");
            String range = "";
            if (d != null) {
                long hi = Math.round(d.getJSONArray("temperature_2m_max").getDouble(0));
                long lo = Math.round(d.getJSONArray("temperature_2m_min").getDouble(0));
                range = "  ↑" + deg(hi) + "  ↓" + deg(lo);
            }
            State.weatherText = symbol(code, day) + "  " + deg(t);
            String place = p.s("placeName").trim();
            State.weatherDetail = (place.isEmpty() ? "" : place + " · ") + L.s(c, describe(code)) + range;
            State.weatherError = null;
        } catch (Exception e) {
            Log.e(TAG, "weather: " + e);
            State.weatherError = e.toString();
        }
    }

    static String deg(long v) { return (v < 0 ? "−" + (-v) : String.valueOf(v)) + "°"; }

    static String symbol(int c, boolean day) {
        if (c == 0) return day ? "☀" : "☾";
        if (c <= 2) return day ? "⛅" : "☁";
        if (c == 3) return "☁";
        if (c == 45 || c == 48) return "≋";
        if (c >= 71 && c <= 77 || c == 85 || c == 86) return "❄";
        if (c >= 95) return "ϟ";
        return "☂";
    }

    static int describe(int c) {
        if (c == 0) return R.string.wx_clear;
        if (c == 1) return R.string.wx_mainly_clear;
        if (c == 2) return R.string.wx_partly;
        if (c == 3) return R.string.wx_cloudy;
        if (c == 45 || c == 48) return R.string.wx_fog;
        if (c >= 51 && c <= 57) return R.string.wx_drizzle;
        if (c >= 61 && c <= 67) return R.string.wx_rain;
        if (c >= 71 && c <= 77) return R.string.wx_snow;
        if (c >= 80 && c <= 82) return R.string.wx_showers;
        if (c == 85 || c == 86) return R.string.wx_snow_showers;
        if (c >= 95) return R.string.wx_thunder;
        return R.string.wx_cloudy;
    }

    // ---------------- Calendar ----------------


    static final class Ev { long start; boolean allDay; String title; }

    public static void refreshCalendar(Context c) {
        Prefs p = new Prefs(c);
        String url = p.s("calendarUrl").trim();
        if (url.isEmpty()) { State.events = new ArrayList<>(); State.calendarStatus = L.s(c, R.string.cal_not_set); return; }
        if (url.startsWith("webcal://")) url = "https://" + url.substring(9);
        try {
            String ics = Net.getString(url);
            List<Ev> evs = parse(ics);
            long now = System.currentTimeMillis(), end = now + 7 * 86400000L;
            Calendar today = Calendar.getInstance();
            today.set(Calendar.HOUR_OF_DAY, 0); today.set(Calendar.MINUTE, 0); today.set(Calendar.SECOND, 0); today.set(Calendar.MILLISECOND, 0);
            List<Ev> up = new ArrayList<>();
            for (Ev e : evs) {
                if (e.allDay ? (e.start >= today.getTimeInMillis() && e.start < end) : (e.start >= now - 3600000 && e.start < end)) up.add(e);
            }
            Collections.sort(up, new Comparator<Ev>() { public int compare(Ev a, Ev b) { return Long.compare(a.start, b.start); } });
            List<String> lines = new ArrayList<>();
            Calendar ec = Calendar.getInstance();
            Context lc = L.ctx(c);
            Locale loc = lc.getResources().getConfiguration().locale;
            for (int i = 0; i < up.size() && i < 4; i++) {
                Ev e = up.get(i);
                ec.setTimeInMillis(e.start);
                String day;
                long dd = (e.start - today.getTimeInMillis()) / 86400000L;
                if (dd == 0) day = lc.getString(R.string.cal_today); else if (dd == 1) day = lc.getString(R.string.cal_tomorrow);
                else day = new SimpleDateFormat(lc.getString(R.string.fmt_cal_day), loc).format(new Date(e.start));
                String time = e.allDay ? "" : " " + new SimpleDateFormat(lc.getString(R.string.fmt_time), loc).format(new Date(e.start));
                lines.add(day + time + "   " + e.title);
            }
            State.events = lines;
            State.calendarStatus = L.s(c, R.string.cal_status, evs.size(), up.size());
        } catch (Exception e) {
            Log.e(TAG, "calendar: " + e);
            State.calendarStatus = L.s(c, R.string.cal_error, e.getMessage());
        }
    }

    /** Lightweight iCal parser (VEVENT: DTSTART + SUMMARY). Recurring events are not expanded. */
    static List<Ev> parse(String ics) {
        List<Ev> out = new ArrayList<>();
        String unfolded = ics.replace("\r\n ", "").replace("\r\n\t", "").replace("\n ", "").replace("\n\t", "");
        Ev cur = null;
        for (String raw : unfolded.split("\r?\n")) {
            String line = raw.trim();
            if (line.equals("BEGIN:VEVENT")) cur = new Ev();
            else if (line.equals("END:VEVENT")) { if (cur != null && cur.start > 0 && cur.title != null) out.add(cur); cur = null; }
            else if (cur != null) {
                int colon = line.indexOf(':');
                if (colon < 0) continue;
                String name = line.substring(0, colon), val = line.substring(colon + 1);
                String base = name.contains(";") ? name.substring(0, name.indexOf(';')) : name;
                if (base.equals("SUMMARY")) cur.title = val.replace("\\,", ",").replace("\\;", ";").replace("\\n", " ");
                else if (base.equals("DTSTART")) {
                    try {
                        if (val.length() == 8) {
                            cur.allDay = true;
                            cur.start = new SimpleDateFormat("yyyyMMdd", Locale.US).parse(val).getTime();
                        } else {
                            SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US);
                            if (val.endsWith("Z")) f.setTimeZone(TimeZone.getTimeZone("UTC"));
                            else if (name.contains("TZID=")) {
                                String tz = name.substring(name.indexOf("TZID=") + 5);
                                if (tz.contains(";")) tz = tz.substring(0, tz.indexOf(';'));
                                f.setTimeZone(TimeZone.getTimeZone(tz.replace("\"", "")));
                            }
                            Date d = f.parse(val.replace("Z", ""));
                            cur.start = d.getTime();
                        }
                    } catch (Exception ignored) {}
                }
            }
        }
        return out;
    }

    private Info() {}
}
