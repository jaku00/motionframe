package fi.zukovits.kuvakehys;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import java.util.Locale;

/**
 * Language handling. The app follows the device language unless the "language" setting forces English or Finnish.
 * Background code (service, sync, web server) uses {@link #ctx(Context)} so status texts match the chosen language.
 */
public final class L {
    private L() {}

    /** The language code to use: "en", "fi" or the device language. */
    public static String lang(Context c) {
        String v = new Prefs(c).s("language");
        if ("en".equals(v) || "fi".equals(v)) return v;
        return Resources.getSystem().getConfiguration().locale.getLanguage();
    }

    /** A context whose resources use the given language. */
    public static Context ctx(Context c, String lang) {
        Configuration conf = new Configuration(c.getResources().getConfiguration());
        conf.setLocale(new Locale(lang));
        return c.createConfigurationContext(conf);
    }

    /** A context whose resources use the configured language. */
    public static Context ctx(Context c) { return ctx(c, lang(c)); }

    /** Applies the configured language to an activity's resources (call in onCreate before building views). */
    @SuppressWarnings("deprecation")
    public static void apply(android.app.Activity a) {
        Resources r = a.getResources();
        Configuration conf = r.getConfiguration();
        Locale want = new Locale(lang(a.getApplicationContext()));
        if (!want.getLanguage().equals(conf.locale.getLanguage())) {
            conf.setLocale(want);
            r.updateConfiguration(conf, r.getDisplayMetrics());
        }
    }

    /** String resource by name, or "" when it does not exist (e.g. an optional subtitle). */
    public static String str(Context c, String name) {
        if (name == null) return "";
        int id = c.getResources().getIdentifier(name, "string", c.getPackageName());
        return id == 0 ? "" : c.getString(id);
    }

    /** Label of a CHOICE option. Countries use the system's own country names in the current language. */
    public static String choice(Context c, String key, String opt) {
        if (key.equals("country") && !opt.equals("auto"))
            return new Locale("", opt).getDisplayCountry(c.getResources().getConfiguration().locale);
        return str(c, "choice_" + key + "_" + opt);
    }

    /** Greeting of a theme in the given context's language: format args, "@zodiac_N" and "@country" are resolved. */
    public static String greeting(Context c, Holidays.Theme t) {
        if (t == null || t.greet == null) return null;
        String f = str(c, t.greet);
        if (f.isEmpty()) return null;
        Object[] a = t.args.clone();
        for (int i = 0; i < a.length; i++) {
            if (!(a[i] instanceof String)) continue;
            String v = (String) a[i];
            if (v.equals("@country")) a[i] = new Locale("", t.country).getDisplayCountry(c.getResources().getConfiguration().locale);
            else if (v.startsWith("@")) a[i] = str(c, v.substring(1));
        }
        try { return String.format(c.getResources().getConfiguration().locale, f, a); } catch (Exception e) { return f; }
    }

    public static String s(Context c, int id, Object... args) { return ctx(c).getString(id, args); }
}
