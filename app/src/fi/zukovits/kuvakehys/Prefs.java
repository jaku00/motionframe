package fi.zukovits.kuvakehys;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * All settings and their schema. The same schema builds the on-device settings screen and the web remote page.
 * Titles, subtitles, group headers and footers are string resource names (res/values/strings.xml), resolved with
 * {@link L#str(Context, String)} so they follow the chosen language.
 */
public final class Prefs {
    public enum Type { BOOL, INT, SLIDER, TEXT, DECIMAL, CHOICE }

    /** One setting. */
    public static final class Def {
        public final String key, unit;
        public final Type type;
        public final Object def;
        public final int min, max, step;
        public final String[] choices;
        Def(String key, Type type, Object def, int min, int max, int step, String unit, String[] choices) {
            this.key = key; this.type = type; this.def = def;
            this.min = min; this.max = max; this.step = step; this.unit = unit; this.choices = choices;
        }
        /** String resource name of the title. */
        public String title() { return "p_" + key; }
        /** String resource name of the optional subtitle. */
        public String subtitle() { return "p_" + key + "_sub"; }
    }

    /** A group (one iOS-style card) with optional header and footer resource names. */
    public static final class Group {
        public final String header, footer;
        public final List<Def> defs = new ArrayList<>();
        Group(String header, String footer) { this.header = header; this.footer = footer; }
    }

    /** A sidebar section. */
    public static final class Section {
        public final String id, glyph;
        public final int color;
        public final List<Group> groups = new ArrayList<>();
        Section(String id, String glyph, int color) { this.id = id; this.glyph = glyph; this.color = color; }
        public String title() { return "sec_" + id; }
    }

    public static final List<Section> SECTIONS = new ArrayList<>();
    private static Section cur;
    private static Group grp;

    private static void section(String id, String glyph, int color) { cur = new Section(id, glyph, color); SECTIONS.add(cur); }
    private static void group(String header, String footer) { grp = new Group(header, footer); cur.groups.add(grp); }
    private static void bool(String k, boolean d) { grp.defs.add(new Def(k, Type.BOOL, d, 0, 0, 0, null, null)); }
    private static void num(String k, int d, int min, int max, int step, String unit) { grp.defs.add(new Def(k, Type.INT, d, min, max, step, unit, null)); }
    private static void slider(String k, int d, int min, int max) { grp.defs.add(new Def(k, Type.SLIDER, d, min, max, 1, null, null)); }
    private static void text(String k, String d) { grp.defs.add(new Def(k, Type.TEXT, d, 0, 0, 0, null, null)); }
    private static void dec(String k, String d) { grp.defs.add(new Def(k, Type.DECIMAL, d, 0, 0, 0, null, null)); }
    private static void choice(String k, String d, String... options) { grp.defs.add(new Def(k, Type.CHOICE, d, 0, 0, 0, null, options)); }

    // iOS system colors
    public static final int BLUE = 0xFF007AFF, GREEN = 0xFF34C759, ORANGE = 0xFFFF9500, RED = 0xFFFF3B30,
            INDIGO = 0xFF5856D6, TEAL = 0xFF30B0C7, PINK = 0xFFFF2D55, GRAY = 0xFF8E8E93, PURPLE = 0xFFAF52DE, YELLOW = 0xFFFFCC00;

    /** Unit markers that are translated; other units (s, min, h) are shown as is. */
    public static final String UNIT_DAYS = "@days", UNIT_HOUR = "@hour";

    static {
        section("general", "\u25B6", BLUE);
        group("g_images", "g_images_ft");
        num("slideSeconds", 20, 3, 600, 1, "s");
        bool("shuffle", true);
        group("g_effects", "g_effects_ft");
        bool("kenBurns", true);
        bool("splitView", true);

        section("immich", "\u21BB", TEAL);
        group("g_immich", "g_immich_ft");
        text("shareUrl", "");
        num("syncMinutes", 60, 5, 1440, 5, "min");
        group("g_smart", "g_smart_ft");
        bool("onThisDay", true);
        bool("recencyBoost", true);
        num("recencyDays", 14, 1, 90, 1, UNIT_DAYS);

        section("info", "\u25F7", ORANGE);
        group("g_overlay", null);
        bool("showClock", true);
        bool("showInfo", true);
        group("g_weather", "g_weather_ft");
        bool("weather", true);
        text("placeName", "");
        dec("lat", "");
        dec("lon", "");
        group("g_calendar", "g_calendar_ft");
        text("calendarUrl", "");

        section("motion", "\u25CE", GREEN);
        group("g_detection", "g_detection_ft");
        slider("sensitivity", 6, 1, 10);
        bool("cameraFront", true);
        group("g_standby", null);
        num("awakeMinutes", 30, 1, 240, 1, "min");

        section("display", "\u263E", INDIGO);
        group("g_brightness", "g_brightness_ft");
        bool("autoBrightness", true);
        group("g_night", "g_night_ft");
        bool("nightEnabled", false);
        num("nightStart", 23, 0, 23, 1, UNIT_HOUR);
        num("nightEnd", 6, 0, 23, 1, UNIT_HOUR);

        section("themes", "\u2736", PURPLE);
        group("g_themes", "g_themes_ft");
        bool("themesOn", true);
        choice("themeFreq", "hour", "hour", "half", "wake");
        num("themeSeconds", 25, 10, 60, 5, "s");
        slider("themeDensity", 6, 1, 10);
        group("g_holidays", "g_holidays_ft");
        choice("country", "auto", Holidays.COUNTRIES);
        bool("thNewYear", true);
        bool("thChristmas", true);
        bool("thValentine", true);
        bool("thEaster", true);
        bool("thHalloween", true);
        bool("thNational", true);
        bool("thTraditions", true);
        bool("thReligious", true);
        bool("thWorld", false);
        group("g_events", "g_events_ft");
        text("events", "");
        group("g_extras", null);
        bool("thSeasonal", true);
        bool("realSnow", true);
        bool("tapTheme", true);

        section("home", "\u2302", PINK);
        group("g_ha", "g_ha_ft");
        bool("haEnabled", true);
        text("haWebhook", "");
        group("g_remote", "g_remote_ft");
        bool("webRemote", false);
        text("apiKey", "");
        num("webPort", 8080, 1024, 65000, 1, null);

        section("updates", "\u2193", BLUE);
        group("g_updates", "g_updates_ft");
        text("updateUrl", "");
        text("deviceName", "MotionFrame");
        num("updateHours", 6, 1, 168, 1, "h");

        section("system", "\u2699", GRAY);
        group("g_language", null);
        choice("language", "auto", "auto", "en", "fi");
    }

    public static Def find(String key) {
        for (Section s : SECTIONS) for (Group g : s.groups) for (Def d : g.defs) if (d.key.equals(key)) return d;
        return null;
    }

    // ------------------------------------------------------------------

    private final SharedPreferences sp;

    /** Build-time defaults from assets/local.properties (not in git), e.g. shareUrl=... */
    private static java.util.Properties local;

    public Prefs(Context c) {
        // The file name is kept from the first (Finnish) version so existing installations keep their settings
        sp = c.getSharedPreferences("asetukset", Context.MODE_PRIVATE);
        // Version 1 saved every setting at once (clock off included): restore the new defaults
        if (sp.getInt("schema", 1) < 2) {
            sp.edit().remove("showClock").remove("cameraFront").putInt("schema", 2).commit();
        }
        synchronized (Prefs.class) {
            if (local == null) {
                local = new java.util.Properties();
                try {
                    java.io.InputStream in = c.getAssets().open("local.properties");
                    local.load(new java.io.InputStreamReader(in, "UTF-8"));
                    in.close();
                } catch (Exception ignored) {}
            }
        }
        persistLocalDefaults();
    }

    /** Store build-time defaults as real settings, so that later generic (CI-built) APKs do not lose them. */
    private void persistLocalDefaults() {
        if (sp.getInt("schema", 1) >= 3 || local == null) return;
        SharedPreferences.Editor e = sp.edit();
        for (String k : local.stringPropertyNames()) {
            if (!sp.contains(k) && find(k) != null && !local.getProperty(k).trim().isEmpty()) e.putString(k, local.getProperty(k).trim());
        }
        e.putInt("schema", 3).apply();
    }

    private static String localDefault(String key, String def) {
        return local != null && local.containsKey(key) ? local.getProperty(key) : def;
    }

    public SharedPreferences raw() { return sp; }

    public boolean b(String key) {
        Def d = find(key);
        boolean def = d != null && (Boolean) d.def;
        // an old version stored the camera as an int
        if (key.equals("cameraFront") && sp.contains(key)) {
            try { return sp.getBoolean(key, def); } catch (ClassCastException e) { return sp.getInt(key, 1) == 1; }
        }
        return sp.getBoolean(key, def);
    }

    public int i(String key) {
        Def d = find(key);
        int def = d != null ? (Integer) d.def : 0;
        int v = sp.getInt(key, def);
        if (d != null && d.max > d.min) v = Math.max(d.min, Math.min(d.max, v));
        return v;
    }

    public String s(String key) {
        Def d = find(key);
        return sp.getString(key, localDefault(key, d != null ? (String) d.def : ""));
    }

    public double d(String key) {
        try { return Double.parseDouble(s(key).trim().replace(',', '.')); } catch (Exception e) {
            Def d = find(key);
            return d != null ? Double.parseDouble((String) d.def) : 0;
        }
    }

    public void put(String key, Object v) {
        SharedPreferences.Editor e = sp.edit();
        if (v instanceof Boolean) e.putBoolean(key, (Boolean) v);
        else if (v instanceof Integer) e.putInt(key, (Integer) v);
        else e.putString(key, String.valueOf(v));
        e.apply();
    }

    /** Set a value from its text form (web form). */
    public void putFromString(Def d, String v) {
        switch (d.type) {
            case BOOL: put(d.key, "on".equals(v) || "true".equals(v) || "1".equals(v)); break;
            case INT: case SLIDER:
                try { int n = Integer.parseInt(v.trim()); put(d.key, Math.max(d.min, Math.min(d.max, n))); } catch (Exception ignored) {}
                break;
            default: put(d.key, v.trim());
        }
    }

    // Shortcuts
    public String shareUrl() { return s("shareUrl"); }
    public int slideSeconds() { return i("slideSeconds"); }
    public int awakeMinutes() { return i("awakeMinutes"); }
    public int sensitivity() { return i("sensitivity"); }
    public int syncMinutes() { return i("syncMinutes"); }

    /** Whether the night schedule is active now. */
    public boolean isNight() {
        if (!b("nightEnabled")) return false;
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        int s = i("nightStart"), e = i("nightEnd");
        if (s == e) return false;
        return s < e ? (h >= s && h < e) : (h >= s || h < e);
    }
}
