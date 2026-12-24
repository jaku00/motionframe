package fi.zukovits.kuvakehys;

import android.graphics.Bitmap;

/** In-process state shared between the service and the activities. */
public final class State {
    public static volatile long lastMotion = 0;
    public static volatile long lastLightChange = 0;
    /** Woken by hand (touch, HA, browser): the night schedule does not turn the screen off before this. */
    public static volatile long forceAwakeUntil = 0;
    public static volatile float lastScore = 0f;
    public static volatile float threshold = 0f;
    public static volatile String cameraStatus = null;   // null = not running
    public static volatile String syncStatus = null;     // null = not run yet
    public static volatile int imageCount = 0;
    public static volatile boolean slideshowVisible = false;
    public static volatile boolean sleeping = false;
    public static volatile boolean screenOn = true;

    // Weather
    public static volatile String weatherText = null;     // e.g. "☁  −3°"
    public static volatile String weatherDetail = null;   // e.g. "Cloudy · ↑ −1° ↓ −6°"
    public static volatile String calendarStatus = "";
    public static volatile String weatherError = null;
    public static volatile int certCount = 0;
    /** Upcoming calendar events as ready-made lines. */
    public static volatile java.util.List<String> events = new java.util.ArrayList<>();

    // Themes
    /** Set by the settings screen: "" = today's theme, an id = preview; played when the slideshow resumes. */
    public static volatile String pendingTheme = null;
    /** Slot (ms since epoch) whose theme was already played or skipped. */
    public static volatile long lastThemeSlot = 0;
    public static volatile String nextThemeText = null;
    /** Open-Meteo weather code of the current weather, -1 = unknown. */
    public static volatile int weatherCode = -1;

    /** The last shown photo, for the blurred settings background. */
    public static volatile Bitmap lastShown = null;

    private State() {}
}
