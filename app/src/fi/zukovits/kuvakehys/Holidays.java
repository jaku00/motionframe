package fi.zukovits.kuvakehys;

import android.content.Context;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Which theme belongs to a given day. Pure date logic (no Android views), so it can be unit tested on the JVM
 * through {@link #pick(Rules, int, int, int, int)}.
 *
 * Dates: Easter, carnival, midsummer and Thanksgiving are computed. Hanukkah uses the arithmetic Hebrew calendar
 * (exact). Eid al-Fitr uses the tabular Islamic calendar, which can be a day off from the moon sighting, so the
 * theme covers a few days. Lunar New Year, Diwali and Holi follow lunisolar calendars and come from tables.
 */
public final class Holidays {
    private Holidays() {}

    // ------------------------------------------------------------------ result

    /** A theme to show. */
    public static final class Theme {
        public final String id;          // effect: see ThemeView
        public final int priority;
        public String greet;             // string resource name of the greeting, or null
        public Object[] args = new Object[0];
        public String native_;           // greeting in the holiday's own script, or null
        public int[] colors;             // palette for fireworks etc.
        public Flag flag;                // national day
        public int count;                // Hanukkah: night 1..8
        public String country;           // national day: ISO code
        Theme(String id, int priority) { this.id = id; this.priority = priority; }
        Theme greet(String res, Object... a) { greet = res; args = a; return this; }
    }

    /** Simple flag description, drawn by ThemeView. */
    public static final class Flag {
        public final String type;        // H, V, NORDIC, US, JP, CH, CA, CN, TR, BR, IN, CZ
        public final int[] colors;
        public final float[] weights;
        Flag(String type, int[] colors, float[] weights) { this.type = type; this.colors = colors; this.weights = weights; }
    }

    /** What is enabled. Built from Prefs on the device, by hand in tests. */
    public static final class Rules {
        public String country = "";
        public boolean newYear = true, christmas = true, valentine = true, easter = true, halloween = true,
                national = true, traditions = true, religious = true, world = false, seasonal = true;
        public double lat = 60;
        public String events = "";
    }

    public static Rules rules(Prefs p, Context c) {
        Rules r = new Rules();
        r.country = country(p);
        r.newYear = p.b("thNewYear"); r.christmas = p.b("thChristmas"); r.valentine = p.b("thValentine");
        r.easter = p.b("thEaster"); r.halloween = p.b("thHalloween"); r.national = p.b("thNational");
        r.traditions = p.b("thTraditions"); r.religious = p.b("thReligious"); r.world = p.b("thWorld");
        r.seasonal = p.b("thSeasonal");
        double lat = p.d("lat");
        r.lat = lat == 0 ? 60 : lat;
        r.events = p.s("events");
        return r;
    }

    /** The chosen country, or the device's region for "auto". */
    public static String country(Prefs p) {
        String c = p.s("country");
        if (c.isEmpty() || c.equals("auto")) c = android.content.res.Resources.getSystem().getConfiguration().locale.getCountry();
        return c == null ? "" : c.toUpperCase(Locale.ROOT);
    }

    /** The best holiday theme for this moment (hour/minute matter on New Year's Eve), or null. */
    public static Theme pick(Rules r, int y, int m, int d, int hour) {
        List<Theme> all = all(r, y, m, d, hour);
        Theme best = null;
        for (Theme t : all) if (best == null || t.priority > best.priority) best = t;
        return best;
    }

    /** Season effect for this date, or null when seasons are off. */
    public static Theme seasonal(Rules r, int m) {
        if (!r.seasonal) return null;
        int mm = r.lat < 0 ? (m + 5) % 12 + 1 : m;  // southern hemisphere: shift six months
        String id = mm >= 3 && mm <= 5 ? "spring" : mm >= 6 && mm <= 8 ? "summer" : mm >= 9 && mm <= 11 ? "autumn" : "winter";
        return new Theme(id, 10);
    }

    // ------------------------------------------------------------------ rules

    static List<Theme> all(Rules r, int y, int m, int d, int hour) {
        List<Theme> out = new ArrayList<>();
        long day = epochDay(y, m, d);
        String cc = r.country;

        // Own days and birthdays
        for (Theme t : events(r.events, y, m, d)) out.add(t);

        // New Year
        if (r.newYear) {
            if (m == 12 && d == 31) out.add(new Theme("newyear", 90).greet(hour >= 18 ? "g_newyear_eve" : null, y + 1));
            if (m == 1 && d == 1) out.add(new Theme("newyear", 90).greet("g_newyear", y));
        }
        // Christmas
        if (r.christmas && m == 12 && d <= 26) {
            Theme t = new Theme("christmas", d >= 24 ? 75 : 40);
            if (d >= 24) t.greet("g_christmas");
            out.add(t);
        }
        if (r.valentine && m == 2 && d == 14) out.add(new Theme("valentine", 60).greet("g_valentine"));
        long easter = easter(y);
        if (r.easter && day >= easter - 2 && day <= easter + 1) out.add(new Theme("easter", 60).greet("g_easter"));
        if (r.halloween && m == 10 && d == 31) out.add(new Theme("halloween", 60).greet("g_halloween"));

        // National day
        if (r.national) {
            for (Object[] n : NATIONAL) {
                if (n[0].equals(cc) && (Integer) n[1] == m && (Integer) n[2] == d) {
                    Theme t = new Theme("national", 80);
                    t.country = cc;
                    t.flag = (Flag) n[4];
                    t.colors = (int[]) n[5];
                    t.greet((Boolean) n[3] ? "g_independence" : "g_national", "@country");
                    out.add(t);
                }
            }
        }

        boolean w = r.world;
        // Local traditions
        if (r.traditions) {
            if ((w || in(cc, "FI", "SE")) && isMidsummer(y, m, d)) out.add(new Theme("midsummer", 70).greet("g_midsummer"));
            else if (in(cc, "NO", "DK", "EE", "LV", "LT") && m == 6 && (d == 23 || d == 24)) out.add(new Theme("midsummer", 70).greet("g_midsummer"));
            if ((w || cc.equals("FI")) && ((m == 4 && d == 30) || (m == 5 && d == 1))) out.add(new Theme("mayday", 70).greet("g_mayday"));
            if (cc.equals("SE") && m == 4 && d == 30) out.add(new Theme("bonfire", 70).greet("g_valborg"));
            if ((w || cc.equals("US")) && m == 11 && d == nthWeekday(y, 11, Calendar.THURSDAY, 4)) out.add(new Theme("thanksgiving", 70).greet("g_thanksgiving"));
            if (cc.equals("CA") && m == 10 && d == nthWeekday(y, 10, Calendar.MONDAY, 2)) out.add(new Theme("thanksgiving", 70).greet("g_thanksgiving"));
            if ((w || cc.equals("GB")) && m == 11 && d == 5) out.add(new Theme("bonfire", 70).greet("g_bonfire"));
            if ((w || in(cc, "IE", "GB", "US", "CA", "AU", "NZ")) && m == 3 && d == 17) out.add(new Theme("stpatrick", 72).greet("g_stpatrick"));
            if ((w || in(cc, "BR", "DE", "AT", "CH", "IT", "ES", "PT", "BE", "NL", "FR")) && day >= easter - 50 && day <= easter - 47)
                out.add(new Theme("carnival", 70).greet("g_carnival"));
            if ((w || cc.equals("MX")) && m == 11 && (d == 1 || d == 2)) out.add(new Theme("muertos", 70).greet("g_muertos"));
            long lny = table(LUNAR, y);
            if ((w || in(cc, "CN", "TW", "HK", "SG", "MY", "VN", "KR")) && lny > 0 && day >= lny - 1 && day <= lny + 3) {
                Theme t = new Theme("lunar", 70).greet("g_lunar", "@zodiac_" + fmod(y - 4, 12));
                t.native_ = "\u65B0\u5E74\u5FEB\u4E50";
                out.add(t);
            }
        }
        // Religious festivals
        if (r.religious) {
            long dw = table(DIWALI, y);
            if ((w || in(cc, "IN", "NP", "SG", "MY", "LK", "MU", "FJ", "GY", "TT")) && dw > 0 && day >= dw - 2 && day <= dw + 2) {
                Theme t = new Theme("diwali", 70).greet("g_diwali");
                t.native_ = "\u0936\u0941\u092D \u0926\u0940\u092A\u093E\u0935\u0932\u0940";
                out.add(t);
            }
            long ho = table(HOLI, y);
            if ((w || in(cc, "IN", "NP")) && ho > 0 && day >= ho - 1 && day <= ho) out.add(new Theme("holi", 70).greet("g_holi"));
            long hk = hanukkahEve(y);
            if ((w || in(cc, "IL", "US")) && day >= hk && day <= hk + 7) {
                Theme t = new Theme("hanukkah", 70);
                t.count = (int) (day - hk + 1);
                t.greet("g_hanukkah", t.count);
                t.native_ = "\u05D7\u05D2 \u05E9\u05DE\u05D7";
                out.add(t);
            }
            if (w || in(cc, "SA", "AE", "QA", "KW", "BH", "OM", "EG", "MA", "DZ", "TN", "JO", "TR", "PK", "BD", "ID", "MY", "IR", "IQ")) {
                for (long e : eidFitr(y)) {
                    if (day >= e - 1 && day <= e + 2) {
                        Theme t = new Theme("eid", 70).greet("g_eid");
                        t.native_ = "\u0639\u064A\u062F \u0645\u0628\u0627\u0631\u0643";
                        out.add(t);
                    }
                }
            }
        }
        return out;
    }

    static boolean in(String cc, String... list) { for (String s : list) if (s.equals(cc)) return true; return false; }

    /** Finnish/Swedish midsummer: Midsummer Eve is the Friday between 19 and 25 June; theme on Friday and Saturday. */
    static boolean isMidsummer(int y, int m, int d) {
        if (m != 6) return false;
        for (int dd = 19; dd <= 25; dd++) {
            if (weekday(y, 6, dd) == Calendar.FRIDAY) return d == dd || d == dd + 1;
        }
        return false;
    }

    // ------------------------------------------------------------------ own days

    /**
     * Own days, separated by ';' or new lines:
     * "12.3 Liisa" birthday, "12.3.1990 Liisa" birthday with age, "20.8 !Our wedding day" fireworks with the text.
     * ISO dates also work: "1990-03-12 Liisa", "03-12 Liisa".
     */
    static List<Theme> events(String spec, int y, int m, int d) {
        List<Theme> out = new ArrayList<>();
        if (spec == null) return out;
        for (String raw : spec.split("[;\\n]")) {
            String e = raw.trim();
            if (e.isEmpty()) continue;
            int sp = e.indexOf(' ');
            String date = sp < 0 ? e : e.substring(0, sp), text = sp < 0 ? "" : e.substring(sp + 1).trim();
            int dd, mm, yy = 0;
            try {
                if (date.contains("-")) {
                    String[] p = date.split("-");
                    if (p.length == 3) { yy = Integer.parseInt(p[0]); mm = Integer.parseInt(p[1]); dd = Integer.parseInt(p[2]); }
                    else { mm = Integer.parseInt(p[0]); dd = Integer.parseInt(p[1]); }
                } else {
                    String[] p = date.split("\\.");
                    dd = Integer.parseInt(p[0]); mm = Integer.parseInt(p[1]);
                    if (p.length > 2 && !p[2].isEmpty()) yy = Integer.parseInt(p[2]);
                }
            } catch (Exception ex) { continue; }
            if (mm != m || dd != d) continue;
            if (text.startsWith("!")) {
                Theme t = new Theme("celebration", 100);
                t.greet("g_text", text.substring(1).trim());
                out.add(t);
            } else if (yy > 1900 && yy < y) {
                out.add(new Theme("birthday", 100).greet("g_birthday_age", text, y - yy));
            } else {
                out.add(new Theme("birthday", 100).greet(text.isEmpty() ? "g_birthday_anon" : "g_birthday", text));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ previews

    public static final String[] PREVIEWS = {"newyear", "midnight", "christmas", "valentine", "easter", "halloween", "national",
            "midsummer", "mayday", "bonfire", "thanksgiving", "stpatrick", "carnival", "muertos", "lunar", "diwali", "holi",
            "hanukkah", "eid", "birthday", "spring", "summer", "autumn", "winter"};

    /** A sample of each theme for the preview list. */
    public static Theme preview(String id, Rules r, int year) {
        Theme t;
        switch (id) {
            case "newyear": t = new Theme(id, 90).greet("g_newyear", year + 1); break;
            case "midnight": t = new Theme(id, 90).greet("g_newyear", year + 1); break;
            case "christmas": t = new Theme(id, 75).greet("g_christmas"); break;
            case "national": {
                String cc = r.country;
                Object[] row = null;
                for (Object[] n : NATIONAL) if (n[0].equals(cc)) row = n;
                if (row == null) row = NATIONAL[0];
                t = new Theme(id, 80);
                t.country = (String) row[0]; t.flag = (Flag) row[4]; t.colors = (int[]) row[5];
                t.greet((Boolean) row[3] ? "g_independence" : "g_national", "@country");
                break;
            }
            case "lunar": t = new Theme(id, 70).greet("g_lunar", "@zodiac_" + fmod(year + 1 - 4, 12)); t.native_ = "\u65B0\u5E74\u5FEB\u4E50"; break;
            case "diwali": t = new Theme(id, 70).greet("g_diwali"); t.native_ = "\u0936\u0941\u092D \u0926\u0940\u092A\u093E\u0935\u0932\u0940"; break;
            case "hanukkah": t = new Theme(id, 70); t.count = 8; t.greet("g_hanukkah", 8); t.native_ = "\u05D7\u05D2 \u05E9\u05DE\u05D7"; break;
            case "eid": t = new Theme(id, 70).greet("g_eid"); t.native_ = "\u0639\u064A\u062F \u0645\u0628\u0627\u0631\u0643"; break;
            case "birthday": t = new Theme(id, 100).greet("g_birthday_anon"); break;
            case "spring": case "summer": case "autumn": case "winter": t = new Theme(id, 10); break;
            default: t = new Theme(id, 70).greet("g_" + id);
        }
        return t;
    }

    // ------------------------------------------------------------------ national days

    static final int WHITE = 0xFFFFFFFF, BLACK = 0xFF111111;
    static Flag f(String type, int... colors) { return new Flag(type, colors, null); }
    static Flag fw(String type, float[] weights, int... colors) { return new Flag(type, colors, weights); }
    static int[] c(int... v) { return v; }

    /** {country, month, day, independence day?, flag or null, fireworks colours} */
    static final Object[][] NATIONAL = {
            {"FI", 12, 6, true, f("NORDIC", WHITE, 0xFF002F6C), c(WHITE, 0xFF2A6BD1, 0xFF9CC3FF)},
            {"SE", 6, 6, false, f("NORDIC", 0xFF006AA7, 0xFFFECC02), c(0xFF2C8BE0, 0xFFFECC02)},
            {"NO", 5, 17, false, f("NORDIC", 0xFFBA0C2F, WHITE, 0xFF00205B), c(0xFFE0243F, WHITE, 0xFF3A6BD8)},
            {"DK", 6, 5, false, f("NORDIC", 0xFFC8102E, WHITE), c(0xFFE0243F, WHITE)},
            {"IS", 6, 17, true, f("NORDIC", 0xFF02529C, WHITE, 0xFFDC1E35), c(0xFF3A7BD5, WHITE, 0xFFE0243F)},
            {"EE", 2, 24, true, f("H", 0xFF0072CE, BLACK, WHITE), c(0xFF2C8BE0, WHITE)},
            {"LV", 11, 18, true, fw("H", new float[]{2, 1, 2}, 0xFF9E3039, WHITE, 0xFF9E3039), c(0xFFC2404D, WHITE)},
            {"LT", 2, 16, false, f("H", 0xFFFDB913, 0xFF006A44, 0xFFC1272D), c(0xFFFDB913, 0xFF2EAA6A, 0xFFE0243F)},
            {"DE", 10, 3, false, f("H", BLACK, 0xFFDD0000, 0xFFFFCE00), c(0xFFFF3030, 0xFFFFCE00, WHITE)},
            {"AT", 10, 26, false, f("H", 0xFFED2939, WHITE, 0xFFED2939), c(0xFFFF3B3B, WHITE)},
            {"CH", 8, 1, false, f("CH", 0xFFDA291C, WHITE), c(0xFFFF3B3B, WHITE)},
            {"FR", 7, 14, false, f("V", 0xFF002395, WHITE, 0xFFED2939), c(0xFF3A6BFF, WHITE, 0xFFFF3B3B)},
            {"IT", 6, 2, false, f("V", 0xFF009246, WHITE, 0xFFCE2B37), c(0xFF2EC36A, WHITE, 0xFFFF3B3B)},
            {"ES", 10, 12, false, fw("H", new float[]{1, 2, 1}, 0xFFAA151B, 0xFFF1BF00, 0xFFAA151B), c(0xFFFF3B3B, 0xFFF1BF00)},
            {"PT", 6, 10, false, fw("V", new float[]{2, 3}, 0xFF006600, 0xFFFF0000), c(0xFF2EC36A, 0xFFFF3B3B, 0xFFFFE000)},
            {"NL", 4, 27, false, f("H", 0xFFAE1C28, WHITE, 0xFF21468B), c(0xFFFF8C00, 0xFFFF3B3B, WHITE, 0xFF3A6BD8)},
            {"BE", 7, 21, false, f("V", BLACK, 0xFFFDDA24, 0xFFEF3340), c(0xFFFDDA24, 0xFFFF3B3B, WHITE)},
            {"PL", 11, 11, true, f("H", WHITE, 0xFFDC143C), c(WHITE, 0xFFFF3B5B)},
            {"CZ", 10, 28, true, f("CZ", WHITE, 0xFFD7141A, 0xFF11457E), c(WHITE, 0xFFFF3B3B, 0xFF3A6BD8)},
            {"HU", 8, 20, false, f("H", 0xFFCE2939, WHITE, 0xFF477050), c(0xFFFF3B3B, WHITE, 0xFF4CAF50)},
            {"RU", 6, 12, false, f("H", WHITE, 0xFF0039A6, 0xFFD52B1E), c(WHITE, 0xFF3A6BD8, 0xFFFF3B3B)},
            {"UA", 8, 24, true, f("H", 0xFF0057B7, 0xFFFFD700), c(0xFF3A8BFF, 0xFFFFD700)},
            {"TR", 10, 29, false, f("TR", 0xFFE30A17, WHITE), c(0xFFFF3B3B, WHITE)},
            {"US", 7, 4, true, f("US", 0xFFB22234, WHITE, 0xFF3C3B6E), c(0xFFFF3B3B, WHITE, 0xFF4A6BFF)},
            {"CA", 7, 1, false, f("CA", 0xFFD80621, WHITE), c(0xFFFF3B3B, WHITE)},
            {"MX", 9, 16, true, f("V", 0xFF006847, WHITE, 0xFFCE1126), c(0xFF2EC36A, WHITE, 0xFFFF3B3B)},
            {"BR", 9, 7, true, f("BR", 0xFF009C3B, 0xFFFFDF00, 0xFF002776), c(0xFF2EC36A, 0xFFFFDF00, 0xFF3A6BD8)},
            {"AR", 7, 9, true, f("H", 0xFF74ACDF, WHITE, 0xFF74ACDF), c(0xFF74ACDF, WHITE, 0xFFF6B40E)},
            {"AU", 1, 26, false, null, c(0xFF3A5BD8, WHITE, 0xFFE4002B)},
            {"NZ", 2, 6, false, null, c(0xFF3A5BD8, WHITE, 0xFFC8102E)},
            {"JP", 2, 11, false, f("JP", WHITE, 0xFFBC002D), c(WHITE, 0xFFFF3B5B)},
            {"KR", 8, 15, false, null, c(WHITE, 0xFFCD2E3A, 0xFF3A6BD8)},
            {"CN", 10, 1, false, f("CN", 0xFFEE1C25, 0xFFFFFF00), c(0xFFFF3B3B, 0xFFFFE000)},
            {"IN", 8, 15, true, f("IN", 0xFFFF9933, WHITE, 0xFF138808, 0xFF000080), c(0xFFFF9933, WHITE, 0xFF2EC36A)},
            {"ZA", 4, 27, false, null, c(0xFF2EC36A, 0xFFFFB612, 0xFFFF3B3B, 0xFF3A6BD8)},
            {"SG", 8, 9, false, null, c(0xFFFF3B3B, WHITE)},
            {"GR", 3, 25, true, null, c(0xFF2C7BE0, WHITE)},
    };

    /** Country codes offered in the settings (sorted by English name on screen). */
    public static final String[] COUNTRIES = {"auto", "AR", "AT", "AU", "BE", "BR", "CA", "CH", "CN", "CZ", "DE", "DK", "EE", "EG",
            "ES", "FI", "FR", "GB", "GR", "HK", "HU", "ID", "IE", "IL", "IN", "IS", "IT", "JP", "KR", "LT", "LV", "MX", "MY", "NL",
            "NO", "NP", "NZ", "PK", "PL", "PT", "RU", "SA", "SE", "SG", "TR", "TW", "UA", "US", "VN", "ZA"};

    // ------------------------------------------------------------------ tables (month*100+day by year from 2025)

    static final int TABLE_FROM = 2025;
    /** Lunar New Year (first day). */
    static final int[] LUNAR = {129, 217, 206, 126, 213, 203, 123, 211, 131, 219, 208, 128, 215, 204, 124, 212};
    /** Diwali, main day (Lakshmi Puja), 2025-2038. */
    static final int[] DIWALI = {1021, 1108, 1029, 1017, 1105, 1026, 1114, 1102, 1022, 1110, 1030, 1019, 1107, 1027};
    /** Holi (festival of colours), 2025-2035. */
    static final int[] HOLI = {314, 304, 322, 311, 301, 320, 310, 327, 316, 305, 323};

    static long table(int[] t, int y) {
        int i = y - TABLE_FROM;
        if (i < 0 || i >= t.length) return -1;
        return epochDay(y, t[i] / 100, t[i] % 100);
    }

    // ------------------------------------------------------------------ calendar maths

    // Math.floorMod/floorDiv are not available on Android 6
    static long fdiv(long a, long b) { long q = a / b; if ((a % b != 0) && ((a < 0) != (b < 0))) q--; return q; }
    static int fmod(long a, long b) { return (int) (a - fdiv(a, b) * b); }

    /** Days since 1970-01-01 (proleptic Gregorian). */
    public static long epochDay(int y, int m, int d) {
        long yy = y - (m <= 2 ? 1 : 0);
        long era = fdiv(yy, 400);
        long yoe = yy - era * 400;
        long doy = (153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1;
        long doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097 + doe - 719468;
    }

    /** {year, month, day} of an epoch day. */
    public static int[] civil(long z) {
        z += 719468;
        long era = fdiv(z, 146097);
        long doe = z - era * 146097;
        long yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
        long y = yoe + era * 400;
        long doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        long mp = (5 * doy + 2) / 153;
        long d = doy - (153 * mp + 2) / 5 + 1;
        long m = mp + (mp < 10 ? 3 : -9);
        return new int[]{(int) (y + (m <= 2 ? 1 : 0)), (int) m, (int) d};
    }

    /** Calendar.SUNDAY..SATURDAY */
    static int weekday(int y, int m, int d) {
        return (int) fmod(epochDay(y, m, d) + 4, 7) + 1;  // 1970-01-01 was a Thursday
    }

    static int nthWeekday(int y, int m, int wd, int n) {
        int first = weekday(y, m, 1);
        return 1 + fmod(wd - first, 7) + 7 * (n - 1);
    }

    /** Western Easter Sunday (anonymous Gregorian algorithm). */
    public static long easter(int y) {
        int a = y % 19, b = y / 100, c = y % 100, d = b / 4, e = b % 4, f = (b + 8) / 25, g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30, i = c / 4, k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31, day = ((h + l - 7 * m + 114) % 31) + 1;
        return epochDay(y, month, day);
    }

    // Hebrew calendar (Calendrical Calculations). RD 1 = 0001-01-01; epoch day = RD - 719163.
    static long hebElapsed(long y) {
        long months = fdiv(235 * y - 234, 19);
        long parts = 12084 + 13753 * months;
        long days = 29 * months + fdiv(parts, 25920);
        return fmod(3 * (days + 1), 7) < 3 ? days + 1 : days;
    }

    static long hebNewYear(long y) {
        long ny0 = hebElapsed(y - 1), ny1 = hebElapsed(y), ny2 = hebElapsed(y + 1);
        long corr = ny2 - ny1 == 356 ? 2 : ny1 - ny0 == 382 ? 1 : 0;
        return -1373427 + ny1 + corr;  // RD
    }

    /** Epoch day of the evening the first Hanukkah candle is lit (eve of 25 Kislev) in Gregorian year g. */
    public static long hanukkahEve(int g) {
        long y = g + 3761;
        long ny = hebNewYear(y), len = hebNewYear(y + 1) - ny;
        long cheshvan = len % 10 == 5 ? 30 : 29;
        long rd = ny + 30 + cheshvan + 24;  // 25 Kislev
        return rd - 1 - 719163;
    }

    /** Eid al-Fitr (1 Shawwal) dates in Gregorian year g, tabular Islamic calendar (can be a day early/late). */
    public static List<Long> eidFitr(int g) {
        List<Long> out = new ArrayList<>();
        for (int y = (int) ((g - 622) * 1.0307) - 2; y < (int) ((g - 622) * 1.0307) + 3; y++) {
            long rd = 227014 + 354L * (y - 1) + fdiv(3 + 11L * y, 30) + 29 * 9 + 5 + 1;
            long ed = rd - 719163;
            if (civil(ed)[0] == g) out.add(ed);
        }
        return out;
    }
}
