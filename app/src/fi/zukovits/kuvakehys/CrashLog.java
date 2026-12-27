package fi.zukovits.kuvakehys;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Remembers the last crash of the app (time and stack trace) so it can be read in Settings - System and from
 * /api/status without a USB cable. Android's own handler still runs afterwards (the app restarts as usual).
 */
public final class CrashLog {
    private static volatile boolean installed;
    /** When this process started (elapsedRealtime), for the app uptime in apkdock's device list. */
    public static final long STARTED = android.os.SystemClock.elapsedRealtime();

    public static void install(Context c) {
        if (installed) return;
        installed = true;
        final Context app = c.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    String trace = sw.toString();
                    if (trace.length() > 4000) trace = trace.substring(0, 4000);
                    String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date());
                    prefs(app).edit().putString("lastCrash", when + " [" + t.getName() + "] " + trace).commit();
                } catch (Throwable ignored) {}
                if (previous != null) previous.uncaughtException(t, e);
            }
        });
    }

    /** "yyyy-MM-dd HH:mm:ss [thread] exception..." or null. */
    public static String last(Context c) { return prefs(c).getString("lastCrash", null); }

    public static void clear(Context c) { prefs(c).edit().remove("lastCrash").apply(); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("asetukset", Context.MODE_PRIVATE); }

    private CrashLog() {}
}
