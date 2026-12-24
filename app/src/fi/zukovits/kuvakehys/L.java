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

    public static String s(Context c, int id, Object... args) { return ctx(c).getString(id, args); }
}
