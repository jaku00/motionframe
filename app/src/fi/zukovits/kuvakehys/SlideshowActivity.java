package fi.zukovits.kuvakehys;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

public class SlideshowActivity extends Activity implements SensorEventListener {
    public static final String ACTION_SLEEP = "fi.zukovits.kuvakehys.SLEEP";
    public static final String ACTION_NEXT = "fi.zukovits.kuvakehys.NEXT";
    static final long FADE_MS = 1400;

    private ImageView front, back;
    private TextView message, clock, date, weather, weatherDetail, infoLabel, badge;
    private LinearLayout clockPanel, eventsBox;
    private FrameLayout infoPill;
    private final Handler h = new Handler();
    private List<File> playlist = new ArrayList<>();
    private int index = 0;
    private Prefs prefs;
    private long touchDownAt = 0;
    private final Random rnd = new Random();
    private final Map<String, Boolean> portraitCache = new HashMap<>();

    // light sensor
    private SensorManager sm;
    private float luxAvg = -1;
    private float appliedBrightness = -1;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (ACTION_SLEEP.equals(i.getAction())) enterSleep();
            else if (ACTION_NEXT.equals(i.getAction()) && !State.sleeping) { h.removeCallbacks(next); next.run(); }
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        L.apply(this);
        Net.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        buildUi();
        showUpdatedBadge();

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
        } else {
            MotionService.start(this);
        }
        applyKioskPolicies();
    }

    /** After an over-the-air update, show "Updated to version X" for 30 seconds. */
    private void showUpdatedBadge() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            int seen = prefs.raw().getInt("lastVersionCode", 0);
            prefs.put("lastVersionCode", pi.versionCode);
            if (seen >= pi.versionCode || pi.lastUpdateTime <= pi.firstInstallTime) return;
            TextView t = text(18, Ui.MEDIUM, Color.WHITE);
            t.setText(getString(R.string.updated_to, pi.versionName));
            t.setBackground(Ui.darkGlass(this));
            t.setPadding(dp(24), dp(14), dp(24), dp(14));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            lp.topMargin = dp(28);
            final android.view.ViewGroup content = (android.view.ViewGroup) findViewById(android.R.id.content);
            content.addView(t, lp);
            t.postDelayed(() -> t.animate().alpha(0f).setDuration(800).withEndAction(() -> content.removeView(t)), 30000);
        } catch (Exception ignored) {}
    }

    // ---------------- Views ----------------

    private int dp(float v) { return Ui.dp(this, v); }

    private TextView text(float sp, android.graphics.Typeface tf, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTypeface(tf);
        t.setTextColor(color);
        t.setShadowLayer(dp(6), 0, dp(1), 0x66000000);
        t.setIncludeFontPadding(false);
        return t;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        back = newImage(); front = newImage();
        root.addView(back); root.addView(front);

        // Clock, weather and calendar panel (bottom left)
        clockPanel = new LinearLayout(this);
        clockPanel.setOrientation(LinearLayout.VERTICAL);
        clockPanel.setBackground(Ui.darkGlass(this));
        clockPanel.setPadding(dp(26), dp(18), dp(28), dp(20));
        clock = text(64, Ui.THIN, Color.WHITE);
        date = text(19, Ui.REGULAR, 0xE6FFFFFF);
        date.setPadding(0, dp(4), 0, 0);
        weather = text(24, Ui.LIGHT, Color.WHITE);
        weather.setPadding(0, dp(12), 0, 0);
        weatherDetail = text(14, Ui.REGULAR, 0xCCFFFFFF);
        weatherDetail.setPadding(0, dp(2), 0, 0);
        eventsBox = new LinearLayout(this);
        eventsBox.setOrientation(LinearLayout.VERTICAL);
        clockPanel.addView(clock); clockPanel.addView(date); clockPanel.addView(weather); clockPanel.addView(weatherDetail); clockPanel.addView(eventsBox);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT);
        cp.setMargins(dp(28), 0, 0, dp(28));
        root.addView(clockPanel, cp);

        // Photo details (bottom right)
        infoPill = new FrameLayout(this);
        infoPill.setBackground(Ui.darkGlass(this));
        infoPill.setPadding(dp(22), dp(12), dp(22), dp(12));
        infoLabel = text(16, Ui.MEDIUM, 0xF2FFFFFF);
        infoLabel.setMaxWidth(dp(560));
        infoPill.addView(infoLabel);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        ip.setMargins(0, 0, dp(28), dp(28));
        root.addView(infoPill, ip);

        // "On this day" badge (top left)
        badge = text(16, Ui.MEDIUM, Color.WHITE);
        badge.setBackground(Ui.darkGlass(this));
        badge.setPadding(dp(20), dp(11), dp(22), dp(11));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        bp.setMargins(dp(28), dp(28), 0, 0);
        root.addView(badge, bp);

        message = text(20, Ui.LIGHT, 0xE6FFFFFF);
        message.setGravity(Gravity.CENTER);
        message.setLineSpacing(0, 1.3f);
        root.addView(message, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        infoPill.setVisibility(View.GONE);
        badge.setVisibility(View.GONE);

        root.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                long now = SystemClock.elapsedRealtime();
                State.lastMotion = now;
                State.forceAwakeUntil = now + 5 * 60000L;
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    touchDownAt = now;
                    h.postDelayed(openSettings, 1200);
                } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                    h.removeCallbacks(openSettings);
                    if (e.getAction() == MotionEvent.ACTION_UP && now - touchDownAt < 1200) {
                        if (State.sleeping) wakeFromSleep();
                        else { h.removeCallbacks(next); next.run(); }
                    }
                }
                return true;
            }
        });
        setContentView(root);
    }

    private final Runnable openSettings = new Runnable() {
        @Override public void run() { startActivity(new Intent(SlideshowActivity.this, SettingsActivity.class)); }
    };

    private ImageView newImage() {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        return iv;
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] r) { MotionService.start(this); }

    private void applyKioskPolicies() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            if (dpm.isDeviceOwnerApp(getPackageName())) {
                ComponentName admin = new ComponentName(this, AdminReceiver.class);
                dpm.setKeyguardDisabled(admin, true);
                dpm.setStatusBarDisabled(admin, true);
                dpm.setGlobalSetting(admin, "stay_on_while_plugged_in", "0");
                IntentFilter home = new IntentFilter(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.addCategory(Intent.CATEGORY_DEFAULT);
                dpm.addPersistentPreferredActivity(admin, home, new ComponentName(this, SlideshowActivity.class));
            }
        } catch (Exception ignored) {}
    }

    // ---------------- Lifecycle ----------------

    @Override protected void onResume() {
        super.onResume();
        prefs = new Prefs(this);
        L.apply(this);
        State.slideshowVisible = true;
        State.lastMotion = SystemClock.elapsedRealtime();
        State.lastLightChange = SystemClock.elapsedRealtime();
        State.sleeping = false;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        IntentFilter f = new IntentFilter(ACTION_SLEEP);
        f.addAction(ACTION_NEXT);
        registerReceiver(receiver, f);
        hideSystemUi();
        startBrightness();
        h.post(tick);
        reloadPlaylist();
        h.removeCallbacks(next);
        next.run();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (State.sleeping) wakeFromSleep();
    }

    @Override protected void onPause() {
        State.slideshowVisible = false;
        try { unregisterReceiver(receiver); } catch (Exception ignored) {}
        sm.unregisterListener(this);
        h.removeCallbacksAndMessages(null);
        front.animate().cancel(); back.animate().cancel();
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean f) { if (f) hideSystemUi(); }

    @Override public void onBackPressed() { }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private void wakeFromSleep() {
        State.sleeping = false;
        State.lastMotion = SystemClock.elapsedRealtime();
        State.lastLightChange = SystemClock.elapsedRealtime();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        appliedBrightness = -1;
        startBrightness();
        clockPanel.setVisibility(View.VISIBLE);
        reloadPlaylist();
        h.removeCallbacks(next);
        next.run();
    }

    /** Standby: clear the photos and let the screen turn off. */
    private void enterSleep() {
        State.sleeping = true;
        h.removeCallbacks(next);
        front.animate().cancel(); back.animate().cancel();
        front.setImageDrawable(null); back.setImageDrawable(null);
        message.setText("");
        infoPill.setVisibility(View.GONE); badge.setVisibility(View.GONE); clockPanel.setVisibility(View.GONE);
        sm.unregisterListener(this);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setBrightness(0.01f);
    }

    private void reloadPlaylist() {
        playlist = Playlist.build(this, prefs);
        index = 0;
    }

    // ---------------- Clock, weather, calendar ----------------

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateWidgets();
            h.postDelayed(this, 15000);
        }
    };

    private void updateWidgets() {
        boolean showClock = prefs.b("showClock");
        boolean showWeather = prefs.b("weather") && State.weatherText != null;
        List<String> evs = State.events;
        boolean showEvents = !prefs.s("calendarUrl").trim().isEmpty() && evs != null && !evs.isEmpty();
        Calendar c = Calendar.getInstance();
        Locale loc = getResources().getConfiguration().locale;
        clock.setText(new java.text.SimpleDateFormat(getString(R.string.fmt_clock), loc).format(c.getTime()));
        String today = new java.text.SimpleDateFormat(getString(R.string.fmt_today), loc).format(c.getTime());
        date.setText(today.isEmpty() ? today : Character.toUpperCase(today.charAt(0)) + today.substring(1));
        clock.setVisibility(showClock ? View.VISIBLE : View.GONE);
        date.setVisibility(showClock ? View.VISIBLE : View.GONE);
        weather.setVisibility(showWeather ? View.VISIBLE : View.GONE);
        weatherDetail.setVisibility(showWeather && State.weatherDetail != null ? View.VISIBLE : View.GONE);
        if (showWeather) { weather.setText(State.weatherText); weatherDetail.setText(State.weatherDetail); }
        weather.setPadding(0, showClock ? dp(12) : 0, 0, 0);
        eventsBox.removeAllViews();
        if (showEvents) {
            View sep = new View(this);
            sep.setBackgroundColor(0x40FFFFFF);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.75f)));
            sl.setMargins(0, dp(14), 0, dp(10));
            eventsBox.addView(sep, sl);
            for (String line : evs) {
                TextView t = text(15, Ui.REGULAR, 0xF2FFFFFF);
                t.setText(line);
                t.setPadding(0, dp(3), 0, dp(3));
                t.setMaxWidth(dp(520));
                t.setSingleLine(true);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                eventsBox.addView(t);
            }
        }
        boolean any = showClock || showWeather || showEvents;
        clockPanel.setVisibility(any && !State.sleeping ? View.VISIBLE : View.GONE);
    }

    // ---------------- Photos ----------------

    private boolean isPortrait(File f) {
        Boolean p = portraitCache.get(f.getPath());
        if (p == null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            p = o.outHeight > o.outWidth * 1.1f;
            portraitCache.put(f.getPath(), p);
        }
        return p;
    }

    private final Runnable next = new Runnable() {
        @Override public void run() {
            if (State.sleeping) return;
            if (playlist.isEmpty() || index >= playlist.size()) reloadPlaylist();
            if (playlist.isEmpty()) {
                message.setText(getString(R.string.no_photos, State.syncStatus == null ? getString(R.string.sync_not_run) : State.syncStatus));
                h.postDelayed(this, 10000);
                return;
            }
            message.setText("");
            File f = playlist.get(index++);
            File g = null;
            boolean landscapeScreen = getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
            if (prefs.b("splitView") && landscapeScreen && isPortrait(f)) {
                for (int j = index; j < playlist.size() && j < index + 15; j++) {
                    File cand = playlist.get(j);
                    if (!cand.equals(f) && isPortrait(cand)) {
                        java.util.Collections.swap(playlist, j, index);
                        g = cand;
                        index++;
                        break;
                    }
                }
            }
            new Loader(f, g).execute();
        }
    };

    private class Loader extends AsyncTask<Void, Void, Bitmap> {
        final File a, b;
        Loader(File a, File b) { this.a = a; this.b = b; }

        @Override protected Bitmap doInBackground(Void... v) {
            try {
                DisplayMetrics dm = getResources().getDisplayMetrics();
                int sw = dm.widthPixels, sh = dm.heightPixels;
                if (b == null) return decode(a, sw, sh);
                // Two portrait photos side by side
                int gap = Ui.dp(SlideshowActivity.this, 6);
                int half = (sw - gap) / 2;
                Bitmap out = Bitmap.createBitmap(sw, sh, Bitmap.Config.RGB_565);
                Canvas cv = new Canvas(out);
                cv.drawColor(Color.BLACK);
                Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
                drawCrop(cv, p, decode(a, half, sh), new Rect(0, 0, half, sh));
                drawCrop(cv, p, decode(b, half, sh), new Rect(sw - half, 0, sw, sh));
                return out;
            } catch (Throwable t) { return null; }
        }

        @Override protected void onPostExecute(Bitmap bm) {
            if (State.sleeping || isFinishing()) return;
            if (bm != null) show(bm, a, b);
            h.removeCallbacks(next);
            h.postDelayed(next, bm != null ? prefs.slideSeconds() * 1000L : 200);
        }
    }

    static Bitmap decode(File f, int tw, int th) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int s = 1;
        while (o.outWidth / (s * 2) >= tw && o.outHeight / (s * 2) >= th) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    static void drawCrop(Canvas cv, Paint p, Bitmap src, Rect dst) {
        if (src == null) return;
        float sr = (float) src.getWidth() / src.getHeight(), dr = (float) dst.width() / dst.height();
        Rect s;
        if (sr > dr) { int w = Math.round(src.getHeight() * dr); int x = (src.getWidth() - w) / 2; s = new Rect(x, 0, x + w, src.getHeight()); }
        else { int hh = Math.round(src.getWidth() / dr); int y = (src.getHeight() - hh) / 3; s = new Rect(0, y, src.getWidth(), y + hh); }
        cv.drawBitmap(src, s, dst, p);
    }

    private void show(Bitmap bm, File a, File b) {
        State.lastLightChange = SystemClock.elapsedRealtime();
        State.lastShown = bm;
        ImageView old = front;
        front = back; back = old;
        front.animate().cancel();
        front.setImageBitmap(bm);
        front.setAlpha(0f);
        front.setScaleX(1f); front.setScaleY(1f);
        front.bringToFront();
        clockPanel.bringToFront(); infoPill.bringToFront(); badge.bringToFront(); message.bringToFront();

        front.animate().alpha(1f).setDuration(FADE_MS).setListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) {
                back.animate().cancel();
                back.setImageDrawable(null);
                back.setScaleX(1f); back.setScaleY(1f);
            }
        }).start();

        if (prefs.b("kenBurns")) {
            final ImageView v = front;
            v.setPivotX(v.getWidth() * (0.25f + rnd.nextFloat() * 0.5f));
            v.setPivotY(v.getHeight() * (0.25f + rnd.nextFloat() * 0.5f));
            boolean zoomIn = rnd.nextBoolean();
            float from = zoomIn ? 1.0f : 1.12f, to = zoomIn ? 1.12f : 1.0f;
            v.setScaleX(from); v.setScaleY(from);
            // a separate animation for scale so it does not cut the fade
            android.animation.ObjectAnimator sx = android.animation.ObjectAnimator.ofFloat(v, "scaleX", from, to);
            android.animation.ObjectAnimator sy = android.animation.ObjectAnimator.ofFloat(v, "scaleY", from, to);
            android.animation.AnimatorSet set = new android.animation.AnimatorSet();
            set.playTogether(sx, sy);
            set.setDuration(prefs.slideSeconds() * 1000L + FADE_MS * 2);
            set.setInterpolator(new LinearInterpolator());
            set.start();
        }

        // Photo details and the on-this-day badge
        Meta ma = Meta.of(a), mb = b != null ? Meta.of(b) : null;
        String label = ma.label(this);
        if (mb != null) { String lb = mb.label(this); if (!lb.isEmpty() && !lb.equals(label)) label = label.isEmpty() ? lb : label + "     |     " + lb; }
        if (prefs.b("showInfo") && !label.isEmpty()) { infoLabel.setText(label); infoPill.setVisibility(View.VISIBLE); }
        else infoPill.setVisibility(View.GONE);
        int ya = Math.max(ma.yearsAgoToday(), mb != null ? mb.yearsAgoToday() : 0);
        if (prefs.b("onThisDay") && ya > 0) {
            badge.setText(getResources().getQuantityString(R.plurals.on_this_day, ya, ya));
            badge.setVisibility(View.VISIBLE);
        } else badge.setVisibility(View.GONE);
        updateWidgets();
    }

    // ---------------- Automatic brightness ----------------

    private void startBrightness() {
        sm.unregisterListener(this);
        if (prefs.b("autoBrightness")) {
            Sensor light = sm.getDefaultSensor(Sensor.TYPE_LIGHT);
            if (light != null) sm.registerListener(this, light, SensorManager.SENSOR_DELAY_NORMAL);
        } else {
            setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        }
    }

    @Override public void onSensorChanged(SensorEvent e) {
        float lux = e.values[0];
        luxAvg = luxAvg < 0 ? lux : luxAvg * 0.8f + lux * 0.2f;
        float target = (float) (0.04 + 0.96 * Math.min(1.0, Math.log10(1 + luxAvg) / 3.0));
        if (appliedBrightness < 0 || Math.abs(target - appliedBrightness) > 0.04f) {
            if (appliedBrightness >= 0 && Math.abs(target - appliedBrightness) > 0.1f)
                State.lastLightChange = SystemClock.elapsedRealtime();
            setBrightness(target);
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int a) { }

    private void setBrightness(float v) {
        appliedBrightness = v;
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = v;
        getWindow().setAttributes(lp);
    }
}
