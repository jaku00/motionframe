package fi.zukovits.kuvakehys;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.util.List;

/**
 * Foreground service that keeps the camera open (also with the screen off), detects motion from frame
 * differences, wakes the screen and turns it off when there has been no motion.
 */
public class MotionService extends Service {
    static final String TAG = "MotionFrame";
    static final int GRID_W = 32, GRID_H = 24;
    static final long FRAME_INTERVAL_MS = 300;      // ~3 frames/s is enough
    static final long LIGHT_IGNORE_MS = 2500;       // ignore frames after a photo change or wake-up
    static final long CHECK_INTERVAL_MS = 15000;

    private HandlerThread camThread;
    private Handler camHandler;
    private Handler mainHandler;
    private Camera camera;
    private SurfaceTexture dummyTexture;
    private PowerManager.WakeLock cpuLock;
    private PowerManager pm;
    private Prefs prefs;

    private int prevW, prevH;
    private float[] prevGrid;
    private long lastFrameAt = 0;
    private int consecutiveHits = 0;
    private int cameraErrors = 0;
    private HandlerThread netThread;
    private Handler netHandler;
    private WebServer web;
    private long lastHaMotion = 0;
    private static MotionService instance;

    public static void start(Context c) {
        c.startService(new Intent(c, MotionService.class));
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        prefs = new Prefs(this);
        pm = (PowerManager) getSystemService(POWER_SERVICE);
        cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MotionFrame:cpu");
        cpuLock.setReferenceCounted(false);
        cpuLock.acquire();

        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, SettingsActivity.class), PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(L.s(this, R.string.notif_text))
                .setContentIntent(pi)
                .setOngoing(true)
                .setPriority(Notification.PRIORITY_MIN)
                .build();
        startForeground(1, n);

        mainHandler = new Handler();
        camThread = new HandlerThread("camera");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        camHandler.post(openCamera);
        mainHandler.postDelayed(checker, CHECK_INTERVAL_MS);
        // On start, assume motion so the screen stays on for a while
        State.lastMotion = SystemClock.elapsedRealtime();
        instance = this;
        Net.init(this);
        ImmichSync.schedule(this);
        netThread = new HandlerThread("network");
        netThread.start();
        netHandler = new Handler(netThread.getLooper());
        netHandler.post(infoLoop);
        netHandler.postDelayed(updateLoop, 60000);
        updateWebServer();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null ? intent.getAction() : null;
        if ("restartCamera".equals(a)) {
            camHandler.post(closeCamera);
            camHandler.post(openCamera);
        } else if ("wake".equals(a)) {
            long now = SystemClock.elapsedRealtime();
            State.lastMotion = now;
            State.forceAwakeUntil = now + prefs.awakeMinutes() * 60000L;
            wakeUp();
        } else if ("sleep".equals(a)) {
            State.forceAwakeUntil = 0;
            goToSleep(this);
        } else if ("checkUpdate".equals(a)) {
            netHandler.removeCallbacks(updateLoop);
            netHandler.post(updateLoop);
        } else if ("refreshInfo".equals(a)) {
            netHandler.removeCallbacks(infoLoop);
            netHandler.post(infoLoop);
        netHandler.postDelayed(updateLoop, 60000);
            updateWebServer();
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        camHandler.post(closeCamera);
        camThread.quitSafely();
        if (web != null) web.stop();
        netThread.quitSafely();
        instance = null;
        if (cpuLock.isHeld()) cpuLock.release();
        super.onDestroy();
    }

    // ---------------- Camera ----------------

    private final Runnable openCamera = new Runnable() {
        @Override public void run() {
            if (camera != null) return;
            try {
                int wanted = prefs.b("cameraFront")
                        ? Camera.CameraInfo.CAMERA_FACING_FRONT : Camera.CameraInfo.CAMERA_FACING_BACK;
                int id = 0;
                Camera.CameraInfo info = new Camera.CameraInfo();
                for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                    Camera.getCameraInfo(i, info);
                    if (info.facing == wanted) { id = i; break; }
                }
                camera = Camera.open(id);
                Camera.Parameters p = camera.getParameters();
                Camera.Size best = null;
                List<Camera.Size> sizes = p.getSupportedPreviewSizes();
                for (Camera.Size s : sizes) {
                    if (s.width < 320 || s.height < 240) continue;
                    if (best == null || s.width * s.height < best.width * best.height) best = s;
                }
                if (best == null) best = sizes.get(0);
                p.setPreviewSize(best.width, best.height);
                p.setPreviewFormat(ImageFormat.NV21);
                List<int[]> fps = p.getSupportedPreviewFpsRange();
                if (fps != null && !fps.isEmpty()) {
                    int[] low = fps.get(0);
                    for (int[] r : fps) if (r[1] < low[1]) low = r;
                    p.setPreviewFpsRange(low[0], low[1]);
                }
                try { camera.setParameters(p); } catch (RuntimeException e) {
                    p = camera.getParameters();
                    p.setPreviewSize(best.width, best.height);
                    camera.setParameters(p);
                }
                prevW = best.width; prevH = best.height;
                int bufSize = prevW * prevH * 3 / 2;
                for (int i = 0; i < 3; i++) camera.addCallbackBuffer(new byte[bufSize]);
                dummyTexture = new SurfaceTexture(10);
                camera.setPreviewTexture(dummyTexture);
                camera.setPreviewCallbackWithBuffer(frameCallback);
                camera.setErrorCallback(new Camera.ErrorCallback() {
                    @Override public void onError(int error, Camera c) {
                        Log.w(TAG, "camera error " + error);
                        State.cameraStatus = L.s(MotionService.this, R.string.cam_error, error);
                        camHandler.post(closeCamera);
                        camHandler.postDelayed(openCamera, 3000);
                    }
                });
                camera.startPreview();
                prevGrid = null;
                cameraErrors = 0;
                State.cameraStatus = L.s(MotionService.this, R.string.cam_running, prevW, prevH, id);
            } catch (Exception e) {
                Log.e(TAG, "opening the camera failed", e);
                State.cameraStatus = L.s(MotionService.this, R.string.cam_failed, e.getMessage());
                closeCamera.run();
                cameraErrors++;
                camHandler.postDelayed(this, Math.min(60000, 3000L * cameraErrors));
            }
        }
    };

    private final Runnable closeCamera = new Runnable() {
        @Override public void run() {
            if (camera != null) {
                try { camera.setPreviewCallbackWithBuffer(null); camera.stopPreview(); } catch (Exception ignored) {}
                try { camera.release(); } catch (Exception ignored) {}
                camera = null;
            }
            if (dummyTexture != null) { dummyTexture.release(); dummyTexture = null; }
        }
    };

    private final Camera.PreviewCallback frameCallback = new Camera.PreviewCallback() {
        @Override public void onPreviewFrame(byte[] data, Camera cam) {
            try {
                long now = SystemClock.elapsedRealtime();
                if (now - lastFrameAt >= FRAME_INTERVAL_MS) {
                    lastFrameAt = now;
                    analyze(data, now);
                }
            } finally {
                cam.addCallbackBuffer(data);
            }
        }
    };

    /** Downscale the Y channel to a grid, normalize brightness and compare with the previous frame. */
    private void analyze(byte[] nv21, long now) {
        float[] grid = new float[GRID_W * GRID_H];
        int cellW = prevW / GRID_W, cellH = prevH / GRID_H;
        float total = 0;
        for (int gy = 0; gy < GRID_H; gy++) {
            for (int gx = 0; gx < GRID_W; gx++) {
                int sum = 0, n = 0;
                int y0 = gy * cellH, x0 = gx * cellW;
                for (int y = y0; y < y0 + cellH; y += 2) {
                    int row = y * prevW;
                    for (int x = x0; x < x0 + cellW; x += 2) {
                        sum += nv21[row + x] & 0xFF;
                        n++;
                    }
                }
                float v = n > 0 ? (float) sum / n : 0;
                grid[gy * GRID_W + gx] = v;
                total += v;
            }
        }
        float mean = total / grid.length;
        if (mean < 1f) mean = 1f;
        // Normalize against mean brightness so auto exposure and the screen's own light do not trigger
        for (int i = 0; i < grid.length; i++) grid[i] = grid[i] * 100f / mean;

        float[] prev = prevGrid;
        prevGrid = grid;
        if (prev == null) return;
        if (now - State.lastLightChange < LIGHT_IGNORE_MS) { consecutiveHits = 0; return; }

        int sens = prefs.sensitivity();                 // 1..10
        float pixelThr = 40f - sens * 3f;               // 37 .. 10 (% of the mean)
        float areaThr = 6.0f - sens * 0.5f;             // 5.5% .. 1.0% of cells
        int changed = 0;
        for (int i = 0; i < grid.length; i++) {
            if (Math.abs(grid[i] - prev[i]) > pixelThr) changed++;
        }
        float score = changed * 100f / grid.length;
        State.lastScore = score;
        State.threshold = areaThr;
        if (score >= areaThr) {
            consecutiveHits++;
            if (consecutiveHits >= 2) {   // two consecutive hits -> fewer false wake-ups
                consecutiveHits = 0;
                onMotion(now);
            }
        } else {
            consecutiveHits = 0;
        }
    }

    private void onMotion(long now) {
        if (prefs.isNight() && now > State.forceAwakeUntil) return;   // at night motion does not wake
        State.lastMotion = now;
        if (now - lastHaMotion > 30000) { lastHaMotion = now; haEvent(this, "motion"); }
        if (!pm.isInteractive() || !State.slideshowVisible || State.sleeping) {
            mainHandler.post(new Runnable() { @Override public void run() { wakeUp(); } });
        }
    }

    /** Send an event to the Home Assistant webhook. */
    static void haEvent(Context c, final String event) {
        final MotionService s = instance;
        if (s == null) return;
        final Prefs p = new Prefs(c);
        final String url = p.s("haWebhook").trim();
        if (!p.b("haEnabled") || url.isEmpty()) return;
        s.netHandler.post(new Runnable() { @Override public void run() {
            try {
                Net.postJson(url, "{\"event\":\"" + event + "\",\"device\":\"" + p.s("deviceName").replace("\"", "") + "\",\"images\":" + State.imageCount + "}");
            } catch (Exception e) { Log.w(TAG, "HA webhook: " + e.getMessage()); }
        }});
    }

    private final Runnable updateLoop = new Runnable() {
        @Override public void run() {
            Updater.check(MotionService.this);
            netHandler.postDelayed(this, prefs.i("updateHours") * 3600000L);
        }
    };

    /** Used by the settings screen buttons. */
    static void runOnNet(Runnable r) {
        MotionService s = instance;
        if (s != null) s.netHandler.post(r); else new Thread(r).start();
    }

    private final Runnable infoLoop = new Runnable() {
        @Override public void run() {
            Info.refreshWeather(MotionService.this);
            Info.refreshCalendar(MotionService.this);
            netHandler.postDelayed(this, 30 * 60000L);
        }
    };

    void updateWebServer() {
        boolean want = prefs.b("webRemote") || prefs.b("haEnabled");
        int port = prefs.i("webPort");
        if (web != null && (!want || web.port != port)) { web.stop(); web = null; }
        if (want && web == null) {
            web = new WebServer(getApplicationContext(), port);
            web.start();
        }
    }

    // ---------------- Screen ----------------

    @SuppressWarnings("deprecation")
    private void wakeUp() {
        State.lastLightChange = SystemClock.elapsedRealtime();
        PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "MotionFrame:wake");
        wl.acquire(5000);
        Intent i = new Intent(this, SlideshowActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(i);
        haEvent(this, "screen_on");
    }

    private final Runnable checker = new Runnable() {
        @Override public void run() {
            long now = SystemClock.elapsedRealtime();
            long idle = now - State.lastMotion;
            State.screenOn = pm.isInteractive();
            boolean nightSleep = prefs.isNight() && now > State.forceAwakeUntil;
            if (pm.isInteractive() && !State.sleeping && (idle > prefs.awakeMinutes() * 60000L || nightSleep)) {
                goToSleep(MotionService.this);
            }
            updateWebServer();
            mainHandler.postDelayed(this, CHECK_INTERVAL_MS);
        }
    };

    /** Turn the screen off: lockNow with device owner/admin, otherwise the activity releases its keep-screen-on flag. */
    public static void goToSleep(Context c) {
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(DEVICE_POLICY_SERVICE);
        ComponentName admin = new ComponentName(c, AdminReceiver.class);
        c.sendBroadcast(new Intent(SlideshowActivity.ACTION_SLEEP).setPackage(c.getPackageName()));
        haEvent(c, "screen_off");
        if (dpm.isAdminActive(admin)) {
            try { dpm.lockNow(); } catch (SecurityException e) { Log.w(TAG, "lockNow", e); }
        }
    }
}
