package fi.zukovits.kuvakehys;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Transparent layer over the photos that plays theme animations. Everything is drawn with code (no GIF or video
 * files): particles, paths and gradients, so the APK stays small and the result is sharp on any screen.
 *
 * One show at a time ({@link #play}); in between an optional light snowfall ({@link #setAmbientSnow}).
 */
public class ThemeView extends View {
    private final Random rnd = new Random();
    private final float u;   // 1 dp in px
    private Fx fx, ambient;
    private long last;
    private float t, duration;
    private boolean ambientOn;
    private final RectF obstacle = new RectF();
    private Runnable onDone;

    public ThemeView(Context c) {
        super(c);
        u = c.getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
    }

    public boolean isPlaying() { return fx != null; }

    /** Top edge where snow can settle (the clock panel); empty = none. */
    public void setObstacle(RectF r) { if (r == null) obstacle.setEmpty(); else obstacle.set(r); }

    public void setOnDone(Runnable r) { onDone = r; }

    /** Play a theme for the given number of seconds; density 1..10. */
    public void play(Holidays.Theme th, String greeting, String greeting2, float seconds, int density) {
        if (getWidth() == 0) return;
        Fx f = create(th, density);
        f.init(this, getWidth(), getHeight(), th, density, greeting, greeting2);
        fx = f;
        t = 0;
        duration = seconds;
        last = System.nanoTime();
        postInvalidateOnAnimation();
    }

    public void stop() { fx = null; invalidate(); }

    public void setAmbientSnow(boolean on) {
        if (on == ambientOn) return;
        ambientOn = on;
        if (on && getWidth() > 0) {
            ambient = new Snow(false, 0.35f);
            ambient.init(this, getWidth(), getHeight(), null, 4, null, null);
            last = System.nanoTime();
            postInvalidateOnAnimation();
        } else if (!on) ambient = null;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (ambientOn && ambient == null && w > 0) { ambientOn = false; setAmbientSnow(true); }
    }

    @Override protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        frame(c, dt);
    }

    /** One frame (separate from onDraw so it can be rendered off-device in tests). */
    void frame(Canvas c, float dt) {
        try { frameInner(c, dt); }
        catch (RuntimeException e) {   // never take the slideshow down because of an animation
            android.util.Log.e("MotionFrame", "theme", e);
            fx = null; ambient = null; ambientOn = false;
            if (onDone != null) onDone.run();
        }
    }

    private void frameInner(Canvas c, float dt) {
        if (fx != null) {
            t += dt;
            boolean spawning = t < duration;
            float fade = t < 1.2f ? t / 1.2f : spawning ? 1f : Math.max(0f, 1f - (t - duration) / 2.5f);
            fx.step(dt, t, spawning);
            fx.draw(c, fade);
            if (!spawning && fade <= 0) {   // everything fades out over 2.5 s after the show
                fx = null;
                if (onDone != null) onDone.run();
            }
            postInvalidateOnAnimation();
        } else if (ambient != null) {
            ambient.step(dt, 0, true);
            ambient.draw(c, 1f);
            postInvalidateDelayed(33);  // ~30 fps is plenty for a gentle snowfall
        }
    }

    // ================================================================== effects

    private Fx create(Holidays.Theme th, int density) {
        switch (th.id) {
            case "christmas": return new Christmas();
            case "newyear": return new Fireworks(null, false);
            case "midnight": return new Fireworks(null, true);
            case "national": return new National();
            case "valentine": return new Hearts();
            case "easter": return new Easter();
            case "halloween": return new Halloween();
            case "midsummer": return new Bonfire(false, true);
            case "bonfire": return new Bonfire(true, false);
            case "mayday": return new Party(true, false);
            case "birthday": return new Party(false, false);
            case "carnival": return new Party(false, true);
            case "celebration": return new Fireworks(null, false).withConfetti();
            case "thanksgiving": case "autumn": return new Falling(Falling.LEAF);
            case "spring": return new Falling(Falling.PETAL);
            case "stpatrick": return new Falling(Falling.SHAMROCK);
            case "muertos": return new Muertos();
            case "summer": return new Summer();
            case "winter": return new Snow(false, 0.6f);
            case "lunar": return new Lunar();
            case "diwali": return new Diwali();
            case "holi": return new Holi();
            case "hanukkah": return new Hanukkah();
            case "eid": return new Eid();
            default: return new Fireworks(null, false);
        }
    }

    /** A particle; each effect uses the fields its own way. */
    static final class P {
        float x, y, vx, vy, life, max, size, rot, vr, phase, a = 1;
        int color, kind;
        P trail;
    }

    /** Base class: shared helpers, greeting banner, paints. */
    abstract static class Fx {
        ThemeView v;
        int w, h, density;
        float u, time, fadeNow = 1;
        Random rnd;
        Holidays.Theme th;
        String line1, line2;
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), text2 = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint add = new Paint(Paint.ANTI_ALIAS_FLAG);
        final List<P> ps = new ArrayList<>();
        float bannerAt = 0.8f;   // seconds before the greeting appears

        void init(ThemeView view, int w, int h, Holidays.Theme th, int density, String l1, String l2) {
            v = view; this.w = w; this.h = h; this.th = th; this.density = density; u = view.u; rnd = view.rnd;
            line1 = l1; line2 = l2;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            add.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(Color.WHITE);
            text.setTextSize(Math.min(w, h) * 0.075f);
            text.setShadowLayer(14 * u, 0, 2 * u, 0xAA000000);
            text2.set(text);
            text2.setTextSize(text.getTextSize() * 0.55f);
            setup();
            bannerBmp = renderBanner();
        }

        android.graphics.Bitmap bannerBmp;
        final Paint bannerPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

        /**
         * The greeting is drawn once into a bitmap (software canvas, shadow included) and then only faded.
         * A text shadow whose colour changes every frame makes Android 6's hardware renderer blur it again and
         * again with RenderScript, which crashes on this Samsung (SIGSEGV in ScriptIntrinsicBlur).
         */
        android.graphics.Bitmap renderBanner() {
            if (line1 == null || line1.isEmpty()) return null;
            boolean two = line2 != null && !line2.isEmpty();
            float pad = 30 * u;
            float tw = Math.max(text.measureText(line1), two ? text2.measureText(line2) : 0);
            Paint.FontMetrics fm = text.getFontMetrics();
            float hgt = -fm.ascent + fm.descent + (two ? text2.getTextSize() * 1.5f : 0);
            int bw = (int) Math.min(w, tw + pad * 2), bh = (int) (hgt + pad * 2);
            try {
                android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(Math.max(1, bw), Math.max(1, bh), android.graphics.Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                float base = pad - fm.ascent;
                c.drawText(line1, bw / 2f, base, text);
                if (two) c.drawText(line2, bw / 2f, base + text2.getTextSize() * 1.5f, text2);
                bannerTop = pad - fm.ascent;
                return b;
            } catch (Throwable t) { return null; }
        }
        float bannerTop;

        void setup() {}

        /** Advance; return true while something is still visible. */
        abstract boolean step(float dt, float t, boolean spawning);

        abstract void paint(Canvas c, float fade);

        void draw(Canvas c, float fade) {
            fadeNow = fade;
            paint(c, fade);
            banner(c, fade);
        }

        float rate(float perSecondAtDensity6) { return perSecondAtDensity6 * (0.4f + density * 0.1f); }

        boolean chance(float perSecond, float dt) { return rnd.nextFloat() < perSecond * dt; }

        float r(float a, float b) { return a + rnd.nextFloat() * (b - a); }

        int alpha(int color, float a) {
            int ca = Color.alpha(color);
            return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, (int) (ca * a))) << 24);
        }

        void banner(Canvas c, float fade) {
            if (bannerBmp == null) return;
            float a = Math.min(1f, Math.max(0f, (time - bannerAt) / 1.2f)) * fade;
            if (a <= 0) return;
            float y = h * bannerY();   // baseline of the first line
            bannerPaint.setAlpha((int) (255 * a));
            c.drawBitmap(bannerBmp, (w - bannerBmp.getWidth()) / 2f, y - bannerTop, bannerPaint);
        }

        float bannerY() { return 0.2f; }

        // ---------- shared fireworks engine (used by several themes)

        final List<P> sparks = new ArrayList<>(), rockets = new ArrayList<>();
        int[] palette = {0xFFFF4D4D, 0xFFFFD24D, 0xFF4DFF88, 0xFF4DB8FF, 0xFFD24DFF, 0xFFFFFFFF, 0xFFFF9A3C};
        final List<float[]> flashes = new ArrayList<>();
        boolean hearts;   // heart-shaped bursts (own days)

        void launch(float x, float targetY) {
            P r = new P();
            r.x = x; r.y = h + 10 * u;
            float height = h - targetY;
            r.vy = -(float) Math.sqrt(2 * 260 * u * height);
            r.vx = r(-40, 40) * u;
            r.color = palette[rnd.nextInt(palette.length)];
            r.kind = rnd.nextInt(hearts ? 5 : 4);
            rockets.add(r);
        }

        void burst(float x, float y, int color, int kind, float scale) {
            int n = (int) ((kind == 1 ? 60 : 90) * scale * (0.6f + density * 0.07f));
            float speed = r(150, 260) * u * scale;
            int second = palette[rnd.nextInt(palette.length)];
            for (int i = 0; i < n; i++) {
                P s = new P();
                s.x = x; s.y = y;
                double ang = Math.PI * 2 * i / n + r(-0.05f, 0.05f);
                float sp;
                if (kind == 1) sp = speed;                           // ring
                else if (kind == 4) {                                 // heart
                    double tt = Math.PI * 2 * i / n;
                    float hx = (float) (16 * Math.pow(Math.sin(tt), 3));
                    float hy = (float) -(13 * Math.cos(tt) - 5 * Math.cos(2 * tt) - 2 * Math.cos(3 * tt) - Math.cos(4 * tt));
                    s.vx = hx * speed / 16f; s.vy = hy * speed / 16f;
                    s.max = s.life = r(1.4f, 1.9f);
                    s.color = 0xFFFF4D7A; s.size = 2.6f * u;
                    sparks.add(s);
                    continue;
                } else sp = speed * (float) Math.sqrt(rnd.nextFloat());  // filled sphere
                s.vx = (float) Math.cos(ang) * sp;
                s.vy = (float) Math.sin(ang) * sp;
                s.max = s.life = kind == 2 ? r(2.4f, 3.2f) : r(1.2f, 1.9f);
                s.color = kind == 2 ? 0xFFFFC76A : (kind == 3 && i % 2 == 0) ? second : color;
                s.kind = kind;
                s.size = (kind == 2 ? 2f : 2.6f) * u;
                sparks.add(s);
            }
            flashes.add(new float[]{x, y, 0.25f, color});
        }

        void stepFireworks(float dt) {
            for (Iterator<P> it = rockets.iterator(); it.hasNext(); ) {
                P r = it.next();
                r.x += r.vx * dt; r.y += r.vy * dt;
                r.vy += 260 * u * dt;
                if (rnd.nextFloat() < 0.8f) {
                    P s = new P();
                    s.x = r.x + r(-1, 1) * u; s.y = r.y; s.vx = r(-15, 15) * u; s.vy = r(10, 50) * u;
                    s.max = s.life = r(0.3f, 0.6f); s.color = 0xFFFFD9A0; s.size = 1.6f * u; s.kind = 9;
                    sparks.add(s);
                }
                if (r.vy >= -20 * u) {
                    burst(r.x, r.y, r.color, r.kind, r(0.8f, 1.2f));
                    it.remove();
                }
            }
            for (Iterator<P> it = sparks.iterator(); it.hasNext(); ) {
                P s = it.next();
                s.life -= dt;
                if (s.life <= 0) { it.remove(); continue; }
                float drag = s.kind == 2 ? 2.4f : 1.6f;
                s.vx -= s.vx * drag * dt; s.vy -= s.vy * drag * dt;
                s.vy += (s.kind == 2 ? 60 : 90) * u * dt;
                s.x += s.vx * dt; s.y += s.vy * dt;
                if (s.kind == 3 && s.life < s.max * 0.35f && s.phase == 0) { s.phase = 1; s.size *= 1.6f; s.color = 0xFFFFFFFF; }
            }
            for (Iterator<float[]> it = flashes.iterator(); it.hasNext(); ) {
                float[] f = it.next();
                f[2] -= dt;
                if (f[2] <= 0) it.remove();
            }
        }

        void drawFireworks(Canvas c, float fade) {
            for (float[] f : flashes) {
                add.setShader(new RadialGradient(f[0], f[1], 120 * u, alpha((int) f[3], 0.55f * f[2] / 0.25f * fade), 0, Shader.TileMode.CLAMP));
                c.drawCircle(f[0], f[1], 120 * u, add);
            }
            add.setShader(null);
            for (P s : sparks) {
                float k = s.life / s.max;
                float a = (s.kind == 3 && s.phase == 1) ? (rnd.nextFloat() < 0.5f ? 1 : 0.2f) : Math.min(1f, k * 1.6f);
                if (s.kind == 2) a *= 0.5f + 0.5f * (float) Math.abs(Math.sin(s.life * 40 + s.x));  // glitter
                add.setColor(alpha(s.color, a * fade));
                c.drawCircle(s.x, s.y, s.size * (0.6f + 0.4f * k), add);
            }
            for (P r : rockets) {
                add.setColor(alpha(0xFFFFE6C0, fade));
                c.drawCircle(r.x, r.y, 2.6f * u, add);
            }
        }

        boolean fireworksAlive() { return !sparks.isEmpty() || !rockets.isEmpty(); }

        // ---------- confetti

        final List<P> confetti = new ArrayList<>();
        int[] confettiColors = {0xFFFF4D6D, 0xFFFFC93C, 0xFF4DD6FF, 0xFF7CFF6B, 0xFFB06BFF, 0xFFFF8F3C, 0xFFFFFFFF};

        void addConfetti(float x, float y) {
            P p = new P();
            p.x = x; p.y = y;
            p.vx = r(-30, 30) * u; p.vy = r(40, 110) * u;
            p.size = r(5, 9) * u; p.rot = r(0, 360); p.vr = r(-300, 300); p.phase = r(0, 6.28f);
            p.color = confettiColors[rnd.nextInt(confettiColors.length)];
            p.kind = rnd.nextInt(3);
            confetti.add(p);
        }

        void stepConfetti(float dt) {
            for (Iterator<P> it = confetti.iterator(); it.hasNext(); ) {
                P p = it.next();
                p.phase += dt * 6;
                p.x += (p.vx + (float) Math.sin(p.phase) * 35 * u) * dt;
                p.y += p.vy * dt;
                p.rot += p.vr * dt;
                if (p.y > h + 20 * u) it.remove();
            }
        }

        void drawConfetti(Canvas c, float fade) {
            for (P p : confetti) {
                c.save();
                c.translate(p.x, p.y);
                c.rotate(p.rot);
                c.scale(1f, (float) Math.cos(p.phase * 0.7f));   // flipping in 3D
                fill.setColor(alpha(p.color, fade));
                if (p.kind == 0) c.drawRect(-p.size / 2, -p.size / 4, p.size / 2, p.size / 4, fill);
                else if (p.kind == 1) c.drawCircle(0, 0, p.size / 3, fill);
                else c.drawRect(-p.size / 3, -p.size / 3, p.size / 3, p.size / 3, fill);
                c.restore();
            }
        }

        // ---------- shapes

        Path heart(float s) {
            Path p = new Path();
            p.moveTo(0, s * 0.35f);
            p.cubicTo(-s * 0.9f, -s * 0.25f, -s * 0.45f, -s * 0.95f, 0, -s * 0.45f);
            p.cubicTo(s * 0.45f, -s * 0.95f, s * 0.9f, -s * 0.25f, 0, s * 0.35f);
            p.close();
            return p;
        }

        Path star(float r1, float r2, int n) {
            Path p = new Path();
            for (int i = 0; i < n * 2; i++) {
                double a = Math.PI * i / n - Math.PI / 2;
                float rr = i % 2 == 0 ? r1 : r2;
                float x = (float) Math.cos(a) * rr, y = (float) Math.sin(a) * rr;
                if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            p.close();
            return p;
        }

        void flame(Canvas c, float x, float y, float s, float flicker, float fade) {
            float fh = s * (1f + 0.18f * flicker);
            glow.setShader(new RadialGradient(x, y - fh * 0.4f, s * 2.4f, alpha(0xFFFFB347, 0.35f * fade), 0, Shader.TileMode.CLAMP));
            c.drawCircle(x, y - fh * 0.4f, s * 2.4f, glow);
            glow.setShader(null);
            Path p = new Path();
            p.moveTo(x, y - fh);
            p.cubicTo(x + s * 0.45f, y - fh * 0.45f, x + s * 0.35f, y, x, y);
            p.cubicTo(x - s * 0.35f, y, x - s * 0.45f, y - fh * 0.45f, x, y - fh);
            fill.setColor(alpha(0xFFFFA726, fade));
            c.drawPath(p, fill);
            c.save();
            c.scale(0.55f, 0.6f, x, y);
            fill.setColor(alpha(0xFFFFF3B0, fade));
            c.drawPath(p, fill);
            c.restore();
        }
    }

    // ------------------------------------------------------------------ snow (also seasonal winter and ambient)

    static class Snow extends Fx {
        final boolean settle;
        final float amount;
        float[] drift, panelDrift;
        float wind;
        Snow(boolean settle, float amount) { this.settle = settle; this.amount = amount; }

        @Override void setup() {
            drift = new float[w / 6 + 2];
            panelDrift = new float[w / 6 + 2];
            int n = (int) (rate(110) * amount);
            for (int i = 0; i < n; i++) { P p = flake(); p.y = r(-h, h); ps.add(p); }
        }

        P flake() {
            P p = new P();
            float z = rnd.nextFloat();
            p.x = r(-50, w + 50); p.y = r(-40, -10) * u;
            p.size = (2f + z * z * 6f) * u;
            p.vy = (25 + z * 70) * u;
            p.phase = r(0, 6.28f);
            p.a = 0.55f + z * 0.45f;
            p.kind = z > 0.92f ? 1 : 0;  // a few larger crystals
            return p;
        }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            wind = (float) Math.sin(t * 0.25f) * 25 * u + (float) Math.sin(t * 0.9f) * 8 * u;
            int target = (int) (rate(110) * amount);
            for (Iterator<P> it = ps.iterator(); it.hasNext(); ) {
                P p = it.next();
                p.phase += dt * 1.3f;
                p.x += (wind * (p.size / (4 * u)) + (float) Math.sin(p.phase) * 12 * u) * dt;
                p.y += p.vy * dt;
                p.rot += dt * 40;
                boolean gone = false;
                if (settle) {
                    int col = Math.max(0, Math.min(drift.length - 1, (int) (p.x / 6)));
                    RectF o = v.obstacle;
                    if (!o.isEmpty() && p.x > o.left + 6 * u && p.x < o.right - 6 * u && p.y >= o.top - panelDrift[col] && p.y < o.top + 6 * u) {
                        pile(panelDrift, col, p.size, 16 * u); gone = true;
                    } else if (p.y >= h - drift[col]) { pile(drift, col, p.size, 46 * u); gone = true; }
                } else if (p.y > h + 10 * u) gone = true;
                if (gone || p.x < -80 || p.x > w + 80) {
                    if (spawning && ps.size() <= target) { P n = flake(); p.x = n.x; p.y = n.y; p.vy = n.vy; p.size = n.size; p.a = n.a; p.kind = n.kind; }
                    else it.remove();
                }
            }
            return !ps.isEmpty();
        }

        void pile(float[] d, int col, float s, float max) {
            float add = s * 0.9f;
            for (int k = -4; k <= 4; k++) {
                int i = col + k;
                if (i < 0 || i >= d.length) continue;
                d[i] = Math.min(max, d[i] + add * (1f - Math.abs(k) / 5f));
            }
        }

        @Override void paint(Canvas c, float fade) {
            if (settle) {
                drawDrift(c, drift, h, fade, false);
                if (!v.obstacle.isEmpty()) drawDrift(c, panelDrift, v.obstacle.top, fade, true);
            }
            for (P p : ps) {
                fill.setColor(alpha(0xFFFFFFFF, p.a * fade));
                if (p.kind == 1) {
                    stroke.setColor(fill.getColor());
                    stroke.setStrokeWidth(1.1f * u);
                    c.save();
                    c.translate(p.x, p.y);
                    c.rotate(p.rot);
                    for (int i = 0; i < 3; i++) { c.drawLine(-p.size * 1.3f, 0, p.size * 1.3f, 0, stroke); c.rotate(60); }
                    c.restore();
                } else c.drawCircle(p.x, p.y, p.size * 0.5f, fill);
            }
        }

        void drawDrift(Canvas c, float[] d, float base, float fade, boolean panel) {
            Path path = new Path();
            RectF o = v.obstacle;
            float x0 = panel ? o.left : 0, x1 = panel ? o.right : w;
            path.moveTo(x0, base);
            boolean any = false;
            for (int i = 0; i < d.length; i++) {
                float x = i * 6;
                if (x < x0 || x > x1) continue;
                float s = 0, n = 0;
                for (int k = -3; k <= 3; k++) { int j = i + k; if (j >= 0 && j < d.length) { s += d[j]; n++; } }
                float hgt = s / n;
                if (hgt > 0.5f) any = true;
                path.lineTo(x, base - hgt);
            }
            if (!any) return;
            path.lineTo(x1, base);
            path.close();
            fill.setShader(new LinearGradient(0, base - 46 * u, 0, base, alpha(0xFFFFFFFF, 0.97f * fade), alpha(0xFFE3ECF7, 0.95f * fade), Shader.TileMode.CLAMP));
            c.drawPath(path, fill);
            fill.setShader(null);
        }
    }

    // ------------------------------------------------------------------ Christmas: snow that settles + sleigh

    static final class Christmas extends Snow {
        float sleighT = -1;
        final List<P> dust = new ArrayList<>();
        Christmas() { super(true, 1.3f); }

        @Override void setup() { super.setup(); bannerAt = 1.5f; }

        @Override boolean step(float dt, float t, boolean spawning) {
            boolean alive = super.step(dt, t, spawning);
            if (sleighT < 0 && t > 3.5f) sleighT = 0;
            if (sleighT >= 0 && sleighT < 1.2f) {
                sleighT += dt / 11f;
                float[] pos = sleighPos(sleighT);
                for (int i = 0; i < 3; i++) {
                    P p = new P();
                    p.x = pos[0] - 110 * u + r(-10, 10) * u; p.y = pos[1] + r(-6, 12) * u;
                    p.vx = r(-20, 10) * u; p.vy = r(5, 40) * u; p.max = p.life = r(0.8f, 1.6f); p.size = r(1.2f, 3f) * u;
                    p.color = rnd.nextBoolean() ? 0xFFFFE08A : 0xFFFFFFFF;
                    dust.add(p);
                }
            }
            for (Iterator<P> it = dust.iterator(); it.hasNext(); ) {
                P p = it.next();
                p.life -= dt; p.x += p.vx * dt; p.y += p.vy * dt;
                if (p.life <= 0) it.remove();
            }
            return alive || !dust.isEmpty() || (sleighT >= 0 && sleighT < 1.2f);
        }

        float[] sleighPos(float k) {
            float x = -260 * u + k * (w + 520 * u);
            float y = h * 0.44f - (float) Math.sin(k * Math.PI) * h * 0.16f + (float) Math.sin(k * 18) * 6 * u;
            return new float[]{x, y};
        }

        @Override void paint(Canvas c, float fade) {
            super.paint(c, fade);
            for (P p : dust) {
                add.setColor(alpha(p.color, p.life / p.max * fade));
                c.drawCircle(p.x, p.y, p.size, add);
            }
            if (sleighT >= 0 && sleighT < 1.2f) {
                float[] pos = sleighPos(sleighT);
                float[] ahead = sleighPos(sleighT + 0.01f);
                float ang = (float) Math.toDegrees(Math.atan2(ahead[1] - pos[1], ahead[0] - pos[0]));
                c.save();
                c.translate(pos[0], pos[1]);
                c.rotate(ang * 0.6f);
                drawSleigh(c, fade);
                c.restore();
            }
        }

        void drawSleigh(Canvas c, float fade) {
            int gold = alpha(0xFFFFD27A, 0.95f * fade);
            glow.setShader(new RadialGradient(0, -10 * u, 170 * u, alpha(0xFFFFE6A8, 0.18f * fade), 0, Shader.TileMode.CLAMP));
            c.drawCircle(0, -10 * u, 170 * u, glow);
            glow.setShader(null);
            fill.setColor(gold);
            stroke.setColor(gold);
            stroke.setStrokeWidth(2.2f * u);
            float leg = (float) Math.sin(time * 9) * 6 * u;
            // Reindeer (two pairs in front)
            for (int i = 0; i < 3; i++) {
                float rx = 120 * u - i * 46 * u;
                float bob = (float) Math.sin(time * 9 + i) * 3 * u;
                c.drawOval(new RectF(rx - 16 * u, -8 * u + bob, rx + 14 * u, 5 * u + bob), fill);           // body
                c.drawLine(rx + 10 * u, -4 * u + bob, rx + 18 * u, -16 * u + bob, stroke);                  // neck
                c.drawCircle(rx + 20 * u, -18 * u + bob, 4.2f * u, fill);                                     // head
                c.drawLine(rx + 18 * u, -22 * u + bob, rx + 14 * u, -31 * u + bob, stroke);                 // antlers
                c.drawLine(rx + 15 * u, -27 * u + bob, rx + 10 * u, -29 * u + bob, stroke);
                c.drawLine(rx + 21 * u, -22 * u + bob, rx + 24 * u, -31 * u + bob, stroke);
                c.drawLine(rx - 10 * u, 3 * u + bob, rx - 14 * u - leg, 14 * u + bob, stroke);              // legs
                c.drawLine(rx + 8 * u, 3 * u + bob, rx + 12 * u + leg, 14 * u + bob, stroke);
                if (i == 0) { fill.setColor(alpha(0xFFFF3B30, fade)); c.drawCircle(rx + 24 * u, -18 * u + bob, 2.4f * u, fill); fill.setColor(gold); }
            }
            stroke.setStrokeWidth(1.2f * u);
            c.drawLine(-30 * u, -2 * u, 104 * u, -6 * u, stroke);   // reins
            stroke.setStrokeWidth(2.2f * u);
            // Sleigh
            Path s = new Path();
            s.moveTo(-90 * u, -18 * u);
            s.lineTo(-40 * u, -18 * u);
            s.quadTo(-30 * u, -4 * u, -22 * u, -2 * u);
            s.lineTo(-22 * u, 10 * u);
            s.lineTo(-86 * u, 10 * u);
            s.quadTo(-96 * u, 0, -90 * u, -18 * u);
            c.drawPath(s, fill);
            Path runner = new Path();
            runner.moveTo(-96 * u, 18 * u);
            runner.lineTo(-24 * u, 18 * u);
            runner.quadTo(-10 * u, 18 * u, -12 * u, 8 * u);
            c.drawPath(runner, stroke);
            c.drawLine(-80 * u, 10 * u, -80 * u, 18 * u, stroke);
            c.drawLine(-40 * u, 10 * u, -40 * u, 18 * u, stroke);
            // Santa
            fill.setColor(alpha(0xFFFF4136, fade));
            c.drawCircle(-62 * u, -26 * u, 11 * u, fill);
            fill.setColor(alpha(0xFFFFF1E0, fade));
            c.drawCircle(-56 * u, -40 * u, 6.5f * u, fill);
            fill.setColor(alpha(0xFFFF4136, fade));
            Path hat = new Path();
            hat.moveTo(-63 * u, -44 * u); hat.lineTo(-49 * u, -44 * u); hat.lineTo(-62 * u, -56 * u); hat.close();
            c.drawPath(hat, fill);
            fill.setColor(alpha(0xFFFFFFFF, fade));
            c.drawCircle(-62 * u, -56 * u, 2.5f * u, fill);
            // Sack
            fill.setColor(alpha(0xFF8B5A2B, fade));
            c.drawCircle(-80 * u, -24 * u, 9 * u, fill);
        }
    }

    // ------------------------------------------------------------------ fireworks (New Year, celebrations)

    static class Fireworks extends Fx {
        final boolean midnight;
        boolean withConfetti;
        Fireworks(int[] pal, boolean midnight) { this.midnight = midnight; if (pal != null) palette = pal; }
        Fireworks withConfetti() { withConfetti = true; hearts = true; return this; }

        @Override void setup() {
            if (th != null && th.colors != null) palette = th.colors;
            bannerAt = midnight ? 10.6f : 1.0f;
        }

        @Override float bannerY() { return midnight ? 0.5f : 0.2f; }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            boolean counting = midnight && t < 10.5f;
            if (spawning && !counting) {
                float per = midnight && t < 25 ? rate(5.5f) : rate(2.2f);
                if (chance(per, dt)) launch(r(0.12f, 0.88f) * w, r(0.12f, 0.42f) * h);
                if (withConfetti && chance(rate(22), dt)) addConfetti(r(0, w), -10 * u);
            }
            stepFireworks(dt);
            stepConfetti(dt);
            return fireworksAlive() || !confetti.isEmpty() || counting;
        }

        @Override void paint(Canvas c, float fade) {
            drawFireworks(c, fade);
            drawConfetti(c, fade);
            if (midnight && time < 10.6f) {
                int n = Math.max(0, 10 - (int) time);
                float frac = time - (int) time;
                Paint p = new Paint(text);
                p.clearShadowLayer();   // see renderBanner(): no per-frame text shadows
                p.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
                p.setTextSize(h * 0.42f * (1.15f - 0.15f * frac));
                p.setAlpha((int) (255 * (1f - frac * 0.7f) * fade));
                Paint.FontMetrics fm = p.getFontMetrics();
                c.drawText(String.valueOf(n), w / 2f, h / 2f - (fm.ascent + fm.descent) / 2, p);
            }
        }
    }

    // ------------------------------------------------------------------ national day: waving flag + fireworks

    static final class National extends Fireworks {
        android.graphics.Bitmap flagBmp;
        float fw, fh;
        National() { super(null, false); }

        @Override void setup() {
            super.setup();
            Holidays.Flag f = th.flag;
            if (f == null) return;
            fw = Math.min(w * 0.36f, h * 0.5f);
            fh = fw * (f.type.equals("CH") ? 1f : f.type.equals("US") ? 0.53f : f.type.equals("NORDIC") ? 0.62f : 0.6f);
            flagBmp = android.graphics.Bitmap.createBitmap((int) fw, (int) fh, android.graphics.Bitmap.Config.ARGB_8888);
            drawFlag(new Canvas(flagBmp), f, 0, 0, (int) fw, (int) fh, 1f);
        }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && t > 2 && chance(rate(1.1f), dt)) launch(r(0.1f, 0.9f) * w, r(0.1f, 0.35f) * h);
            stepFireworks(dt);
            return fireworksAlive();
        }

        @Override float bannerY() { return 0.78f; }

        @Override void paint(Canvas c, float fade) {
            drawFireworks(c, fade);
            if (flagBmp != null) {
                float x0 = (w - fw) / 2f, y0 = h * 0.3f;
                int strips = 48;
                int bw = flagBmp.getWidth(), bh = flagBmp.getHeight();
                Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG);
                bp.setAlpha((int) (255 * fade));
                android.graphics.Rect src = new android.graphics.Rect();
                RectF dst = new RectF();
                for (int i = 0; i < strips; i++) {
                    float k = i / (float) strips;
                    float off = (float) Math.sin(time * 3.2f - k * 6) * 10 * u * k;
                    float shade = 0.82f + 0.18f * (float) Math.cos(time * 3.2f - k * 6);
                    int sx0 = bw * i / strips, sx1 = bw * (i + 1) / strips;
                    src.set(sx0, 0, sx1, bh);
                    dst.set(x0 + sx0, y0 + off, x0 + sx1 + 0.6f, y0 + off + bh);
                    c.drawBitmap(flagBmp, src, dst, bp);
                    fill.setColor(alpha(0xFF000000, (1 - shade) * 0.9f * fade));
                    c.drawRect(dst, fill);
                }
                stroke.setColor(alpha(0xFFDDDDDD, fade));
                stroke.setStrokeWidth(3 * u);
                c.drawLine(x0 - 2 * u, y0 - 8 * u, x0 - 2 * u, y0 + fh * 1.5f, stroke);
            }
            if ("FI".equals(th.country)) {   // two candles on the window sill
                for (int i = 0; i < 2; i++) {
                    float cx = w * (i == 0 ? 0.38f : 0.62f), base = h - 30 * u, ch = 70 * u;
                    fill.setColor(alpha(0xFFF5F5F5, fade));
                    c.drawRoundRect(new RectF(cx - 11 * u, base - ch, cx + 11 * u, base), 3 * u, 3 * u, fill);
                    flame(c, cx, base - ch - 3 * u, 11 * u, (float) Math.sin(time * 13 + i * 2) * 0.5f + rnd.nextFloat() * 0.3f, fade);
                }
            }
        }

        void drawFlag(Canvas c, Holidays.Flag f, float x, float y, float fw, float fh, float fade) {
            int[] col = f.colors;
            switch (f.type) {
                case "H": case "V": {
                    float total = 0;
                    for (int i = 0; i < col.length; i++) total += f.weights == null ? 1 : f.weights[i];
                    float pos = 0;
                    for (int i = 0; i < col.length; i++) {
                        float wgt = (f.weights == null ? 1 : f.weights[i]) / total;
                        fill.setColor(alpha(col[i], fade));
                        if (f.type.equals("H")) c.drawRect(x, y + pos * fh, x + fw, y + (pos + wgt) * fh + 1, fill);
                        else c.drawRect(x + pos * fw, y, x + (pos + wgt) * fw + 1, y + fh, fill);
                        pos += wgt;
                    }
                    break;
                }
                case "NORDIC": {
                    fill.setColor(alpha(col[0], fade));
                    c.drawRect(x, y, x + fw, y + fh, fill);
                    float cw = fh * 0.24f, cx = x + fw * 0.36f;
                    fill.setColor(alpha(col[1], fade));
                    c.drawRect(cx - cw / 2, y, cx + cw / 2, y + fh, fill);
                    c.drawRect(x, y + fh / 2 - cw / 2, x + fw, y + fh / 2 + cw / 2, fill);
                    if (col.length > 2) {
                        float iw = cw * 0.5f;
                        fill.setColor(alpha(col[2], fade));
                        c.drawRect(cx - iw / 2, y, cx + iw / 2, y + fh, fill);
                        c.drawRect(x, y + fh / 2 - iw / 2, x + fw, y + fh / 2 + iw / 2, fill);
                    }
                    break;
                }
                case "US": {
                    for (int i = 0; i < 13; i++) { fill.setColor(alpha(i % 2 == 0 ? col[0] : col[1], fade)); c.drawRect(x, y + i * fh / 13, x + fw, y + (i + 1) * fh / 13 + 1, fill); }
                    float cw = fw * 0.4f, chh = fh * 7 / 13f;
                    fill.setColor(alpha(col[2], fade));
                    c.drawRect(x, y, x + cw, y + chh, fill);
                    fill.setColor(alpha(0xFFFFFFFF, fade));
                    Path st = star(chh * 0.045f, chh * 0.018f, 5);
                    for (int r = 0; r < 9; r++) for (int k = 0; k < (r % 2 == 0 ? 6 : 5); k++) {
                        c.save();
                        c.translate(x + cw * ((r % 2 == 0 ? 0.083f : 0.166f) + k * 0.166f), y + chh * (0.1f + r * 0.1f));
                        c.drawPath(st, fill);
                        c.restore();
                    }
                    break;
                }
                case "JP":
                    fill.setColor(alpha(col[0], fade)); c.drawRect(x, y, x + fw, y + fh, fill);
                    fill.setColor(alpha(col[1], fade)); c.drawCircle(x + fw / 2, y + fh / 2, fh * 0.3f, fill);
                    break;
                case "CH": {
                    fill.setColor(alpha(col[0], fade)); c.drawRect(x, y, x + fw, y + fh, fill);
                    fill.setColor(alpha(col[1], fade));
                    float a = fh * 0.1f, b = fh * 0.31f, cx = x + fw / 2, cy = y + fh / 2;
                    c.drawRect(cx - a, cy - b, cx + a, cy + b, fill);
                    c.drawRect(cx - b, cy - a, cx + b, cy + a, fill);
                    break;
                }
                case "CA": {
                    fill.setColor(alpha(col[0], fade)); c.drawRect(x, y, x + fw, y + fh, fill);
                    fill.setColor(alpha(col[1], fade)); c.drawRect(x + fw / 4, y, x + fw * 3 / 4, y + fh, fill);
                    fill.setColor(alpha(col[0], fade));
                    c.save(); c.translate(x + fw / 2, y + fh / 2); c.drawPath(maple(fh * 0.32f), fill); c.restore();
                    break;
                }
                case "CN": {
                    fill.setColor(alpha(col[0], fade)); c.drawRect(x, y, x + fw, y + fh, fill);
                    fill.setColor(alpha(col[1], fade));
                    c.save(); c.translate(x + fw * 0.166f, y + fh * 0.25f); c.drawPath(star(fh * 0.15f, fh * 0.06f, 5), fill); c.restore();
                    float[][] sm = {{0.333f, 0.1f}, {0.4f, 0.2f}, {0.4f, 0.35f}, {0.333f, 0.45f}};
                    for (float[] s : sm) { c.save(); c.translate(x + fw * s[0], y + fh * s[1]); c.drawPath(star(fh * 0.05f, fh * 0.02f, 5), fill); c.restore(); }
                    break;
                }
                case "TR": {
                    fill.setColor(alpha(col[0], fade)); c.drawRect(x, y, x + fw, y + fh, fill);
                    float cx = x + fw * 0.38f, cy = y + fh / 2;
                    fill.setColor(alpha(col[1], fade)); c.drawCircle(cx, cy, fh * 0.25f, fill);
                    fill.setColor(alpha(col[0], fade)); c.drawCircle(cx + fh * 0.0625f, cy, fh * 0.2f, fill);
                    fill.setColor(alpha(col[1], fade));
                    c.save(); c.translate(cx + fh * 0.33f, cy); c.rotate(-18); c.drawPath(star(fh * 0.125f, fh * 0.05f, 5), fill); c.restore();
                    break;
                }
                case "BR": {
                    fill.setColor(alpha(col[0], fade)); c.drawRect(x, y, x + fw, y + fh, fill);
                    Path d = new Path();
                    d.moveTo(x + fw / 2, y + fh * 0.08f); d.lineTo(x + fw * 0.94f, y + fh / 2); d.lineTo(x + fw / 2, y + fh * 0.92f); d.lineTo(x + fw * 0.06f, y + fh / 2); d.close();
                    fill.setColor(alpha(col[1], fade)); c.drawPath(d, fill);
                    fill.setColor(alpha(col[2], fade)); c.drawCircle(x + fw / 2, y + fh / 2, fh * 0.25f, fill);
                    break;
                }
                case "IN": {
                    for (int i = 0; i < 3; i++) { fill.setColor(alpha(col[i], fade)); c.drawRect(x, y + i * fh / 3, x + fw, y + (i + 1) * fh / 3 + 1, fill); }
                    stroke.setColor(alpha(col[3], fade)); stroke.setStrokeWidth(fh * 0.012f);
                    float r = fh * 0.14f, cx = x + fw / 2, cy = y + fh / 2;
                    c.drawCircle(cx, cy, r, stroke);
                    for (int i = 0; i < 24; i++) { double a = Math.PI * i / 12; c.drawLine(cx, cy, cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r, stroke); }
                    break;
                }
                case "CZ": {
                    fill.setColor(alpha(col[0], fade)); c.drawRect(x, y, x + fw, y + fh / 2, fill);
                    fill.setColor(alpha(col[1], fade)); c.drawRect(x, y + fh / 2, x + fw, y + fh, fill);
                    Path tri = new Path(); tri.moveTo(x, y); tri.lineTo(x + fw / 2, y + fh / 2); tri.lineTo(x, y + fh); tri.close();
                    fill.setColor(alpha(col[2], fade)); c.drawPath(tri, fill);
                    break;
                }
            }
        }
    }

    static Path maple(float s) {
        float[][] pts = {{0, -1}, {0.12f, -0.72f}, {0.3f, -0.8f}, {0.25f, -0.38f}, {0.6f, -0.6f}, {0.52f, -0.42f}, {0.92f, -0.36f},
                {0.82f, -0.22f}, {0.98f, -0.06f}, {0.58f, 0.18f}, {0.66f, 0.38f}, {0.08f, 0.3f}, {0.08f, 0.82f}};
        Path p = new Path();
        p.moveTo(0, -s);
        for (float[] q : pts) p.lineTo(q[0] * s, q[1] * s);
        for (int i = pts.length - 1; i >= 0; i--) p.lineTo(-pts[i][0] * s, pts[i][1] * s);
        p.close();
        return p;
    }

    // ------------------------------------------------------------------ Valentine's Day

    static final class Hearts extends Fx {
        Path shape;
        @Override void setup() { shape = heart(40 * u); }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && chance(rate(5), dt)) {
                P p = new P();
                p.x = r(0, w); p.y = h + 40 * u; p.vy = -r(60, 130) * u; p.size = r(0.4f, 1.3f);
                p.phase = r(0, 6.28f); p.color = rnd.nextInt(3) == 0 ? 0xFFFF8FB1 : rnd.nextBoolean() ? 0xFFFF3B6B : 0xFFE0102F;
                p.a = r(0.65f, 0.95f);
                ps.add(p);
            }
            for (Iterator<P> it = ps.iterator(); it.hasNext(); ) {
                P p = it.next();
                p.phase += dt * 1.6f;
                p.y += p.vy * dt;
                p.x += (float) Math.sin(p.phase) * 30 * u * dt;
                if (p.y < -60 * u) it.remove();
            }
            return !ps.isEmpty();
        }

        @Override void paint(Canvas c, float fade) {
            for (P p : ps) {
                c.save();
                c.translate(p.x, p.y);
                float beat = 1f + 0.06f * (float) Math.sin(time * 7 + p.phase);
                c.scale(p.size * beat, p.size * beat);
                c.rotate((float) Math.sin(p.phase) * 12);
                fill.setColor(alpha(p.color, p.a * fade));
                c.drawPath(shape, fill);
                c.restore();
            }
        }
    }

    // ------------------------------------------------------------------ Easter: eggs, chicks, feathers

    static final class Easter extends Fx {
        final List<P> eggs = new ArrayList<>(), chicks = new ArrayList<>(), feathers = new ArrayList<>();
        final int[] pastel = {0xFFFFB3C7, 0xFFB5E8FF, 0xFFFFF0A3, 0xFFC5F5B5, 0xFFD9C2FF, 0xFFFFD1A3};

        @Override void setup() {
            int n = 5 + density / 2;
            for (int i = 0; i < n; i++) {
                P e = new P();
                e.x = w * (i + 0.5f) / n + r(-20, 20) * u; e.y = -r(60, 600) * u; e.size = r(44, 62) * u;
                e.color = pastel[i % pastel.length]; e.kind = rnd.nextInt(3); e.rot = r(-15, 15); e.phase = rnd.nextInt(pastel.length);
                eggs.add(e);
            }
        }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            for (P e : eggs) {
                float ground = h - e.size * 0.75f;
                if (e.y < ground || Math.abs(e.vy) > 30 * u) {
                    e.vy += 900 * u * dt; e.y += e.vy * dt;
                    if (e.y > ground) { e.y = ground; e.vy = -e.vy * 0.35f; }
                }
            }
            if (spawning && chicks.size() < 3 && (t > 2 && chicks.isEmpty() || chance(0.25f, dt))) {
                P c = new P();
                boolean left = rnd.nextBoolean();
                c.x = left ? -40 * u : w + 40 * u; c.vx = (left ? 1 : -1) * r(50, 80) * u; c.y = h - 22 * u; c.size = r(26, 34) * u;
                chicks.add(c);
            }
            for (Iterator<P> it = chicks.iterator(); it.hasNext(); ) {
                P c = it.next();
                c.phase += dt;
                c.x += c.vx * dt;
                if (c.x < -80 * u || c.x > w + 80 * u) it.remove();
            }
            if (spawning && chance(rate(2.5f), dt)) {
                P f = new P();
                f.x = r(0, w); f.y = -30 * u; f.vy = r(30, 60) * u; f.size = r(32, 48) * u; f.rot = r(0, 360);
                f.color = new int[]{0xFFFF3B8D, 0xFFFFD300, 0xFF00C2FF, 0xFF7CFF4D, 0xFFFF7A00, 0xFFB44DFF}[rnd.nextInt(6)];
                f.phase = r(0, 6.28f);
                feathers.add(f);
            }
            for (Iterator<P> it = feathers.iterator(); it.hasNext(); ) {
                P f = it.next();
                f.phase += dt * 2;
                f.y += f.vy * dt; f.x += (float) Math.sin(f.phase) * 40 * u * dt; f.rot = (float) Math.sin(f.phase) * 40;
                if (f.y > h + 40 * u) it.remove();
            }
            return spawning || !feathers.isEmpty();
        }

        @Override void paint(Canvas c, float fade) {
            for (P f : feathers) {
                c.save();
                c.translate(f.x, f.y);
                c.rotate(f.rot);
                fill.setColor(alpha(f.color, 0.9f * fade));
                c.drawOval(new RectF(-f.size * 0.22f, -f.size / 2, f.size * 0.22f, f.size / 2), fill);
                stroke.setColor(alpha(0xFFFFFFFF, 0.7f * fade));
                stroke.setStrokeWidth(1 * u);
                c.drawLine(0, -f.size / 2, 0, f.size * 0.65f, stroke);
                c.restore();
            }
            for (P e : eggs) {
                c.save();
                c.translate(e.x, e.y);
                c.rotate(e.rot);
                RectF o = new RectF(-e.size * 0.62f, -e.size * 0.8f, e.size * 0.62f, e.size * 0.75f);
                Path egg = new Path();
                egg.addOval(o, Path.Direction.CW);
                fill.setColor(alpha(e.color, fade));
                c.drawPath(egg, fill);
                c.save();
                c.clipPath(egg);
                int deco = pastel[((int) e.phase + 2) % pastel.length];
                fill.setColor(alpha(darker(deco), fade));
                if (e.kind == 0) {
                    Path z = new Path();
                    z.moveTo(-e.size, -e.size * 0.05f);
                    for (int i = 0; i < 10; i++) z.lineTo(-e.size + (i + 0.5f) * e.size * 0.22f, (i % 2 == 0 ? -0.22f : 0.12f) * e.size);
                    z.lineTo(e.size, 0.25f * e.size); z.lineTo(-e.size, 0.25f * e.size); z.close();
                    c.drawPath(z, fill);
                } else if (e.kind == 1) {
                    for (int i = 0; i < 7; i++) c.drawCircle((i % 3 - 1) * e.size * 0.32f, (i / 3 - 1) * e.size * 0.42f, e.size * 0.09f, fill);
                } else {
                    c.drawRect(-e.size, -e.size * 0.3f, e.size, -e.size * 0.15f, fill);
                    c.drawRect(-e.size, e.size * 0.1f, e.size, e.size * 0.25f, fill);
                }
                c.restore();
                fill.setColor(alpha(0x33FFFFFF, fade));
                c.drawOval(new RectF(-e.size * 0.35f, -e.size * 0.6f, -e.size * 0.05f, -e.size * 0.15f), fill);
                c.restore();
            }
            for (P ch : chicks) {
                float hop = Math.abs((float) Math.sin(ch.phase * 8)) * 8 * u;
                float dir = Math.signum(ch.vx);
                c.save();
                c.translate(ch.x, ch.y - hop);
                c.scale(dir, 1);
                fill.setColor(alpha(0xFFFFD93B, fade));
                c.drawCircle(0, 0, ch.size, fill);
                c.drawCircle(ch.size * 0.75f, -ch.size * 0.85f, ch.size * 0.62f, fill);
                fill.setColor(alpha(0xFFFF9800, fade));
                Path beak = new Path();
                beak.moveTo(ch.size * 1.3f, -ch.size * 0.95f); beak.lineTo(ch.size * 1.65f, -ch.size * 0.8f); beak.lineTo(ch.size * 1.3f, -ch.size * 0.65f); beak.close();
                c.drawPath(beak, fill);
                fill.setColor(alpha(0xFF222222, fade));
                c.drawCircle(ch.size * 0.95f, -ch.size * 1.0f, ch.size * 0.1f, fill);
                stroke.setColor(alpha(0xFFFF9800, fade)); stroke.setStrokeWidth(2 * u);
                c.drawLine(-ch.size * 0.2f, ch.size * 0.9f, -ch.size * 0.3f, ch.size * 1.25f + hop * 0.3f, stroke);
                c.drawLine(ch.size * 0.25f, ch.size * 0.9f, ch.size * 0.3f, ch.size * 1.25f + hop * 0.3f, stroke);
                c.restore();
            }
        }

        int darker(int col) {
            float[] hsv = new float[3];
            Color.colorToHSV(col, hsv);
            hsv[1] = Math.min(1f, hsv[1] + 0.35f); hsv[2] *= 0.88f;
            return Color.HSVToColor(hsv);
        }
    }

    // ------------------------------------------------------------------ balloons + confetti (birthday, May Day, carnival)

    static final class Party extends Fx {
        final boolean serpentine, heavyConfetti;
        final List<P> balloons = new ArrayList<>(), streamers = new ArrayList<>();
        Party(boolean serpentine, boolean heavyConfetti) { this.serpentine = serpentine; this.heavyConfetti = heavyConfetti; }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && !heavyConfetti && chance(rate(1.6f), dt)) {
                P b = new P();
                b.x = r(0.05f, 0.95f) * w; b.y = h + 80 * u; b.vy = -r(70, 120) * u; b.size = r(28, 42) * u; b.phase = r(0, 6.28f);
                b.color = confettiColors[rnd.nextInt(confettiColors.length - 1)];
                balloons.add(b);
            }
            for (Iterator<P> it = balloons.iterator(); it.hasNext(); ) {
                P b = it.next();
                b.phase += dt * 1.2f;
                b.y += b.vy * dt; b.x += (float) Math.sin(b.phase) * 18 * u * dt;
                if (b.y < -b.size * 4) it.remove();
            }
            if (spawning && chance(rate(heavyConfetti ? 45 : 14), dt)) addConfetti(r(0, w), -10 * u);
            if (spawning && (serpentine || heavyConfetti) && chance(rate(0.9f), dt)) {
                P s = new P();
                s.x = r(0, w); s.y = -40 * u; s.vy = r(70, 120) * u; s.phase = r(0, 6.28f); s.size = r(60, 110) * u;
                s.color = confettiColors[rnd.nextInt(confettiColors.length)];
                streamers.add(s);
            }
            for (Iterator<P> it = streamers.iterator(); it.hasNext(); ) {
                P s = it.next();
                s.phase += dt * 3; s.y += s.vy * dt;
                if (s.y > h + s.size) it.remove();
            }
            stepConfetti(dt);
            return !balloons.isEmpty() || !confetti.isEmpty() || !streamers.isEmpty();
        }

        @Override void paint(Canvas c, float fade) {
            for (P s : streamers) {
                Path p = new Path();
                p.moveTo(s.x, s.y - s.size);
                for (int i = 1; i <= 24; i++) {
                    float k = i / 24f;
                    p.lineTo(s.x + (float) Math.sin(s.phase + k * 12) * 12 * u, s.y - s.size + k * s.size);
                }
                stroke.setColor(alpha(s.color, fade)); stroke.setStrokeWidth(3 * u);
                c.drawPath(p, stroke);
            }
            drawConfetti(c, fade);
            for (P b : balloons) {
                float sway = (float) Math.sin(b.phase) * 8;
                stroke.setColor(alpha(0xCCFFFFFF, fade)); stroke.setStrokeWidth(1.2f * u);
                Path str = new Path();
                str.moveTo(b.x, b.y + b.size * 1.15f);
                str.quadTo(b.x + (float) Math.sin(b.phase * 1.7f) * 14 * u, b.y + b.size * 2.2f, b.x - sway * u, b.y + b.size * 3.2f);
                c.drawPath(str, stroke);
                c.save();
                c.translate(b.x, b.y);
                c.rotate(sway);
                fill.setShader(new RadialGradient(-b.size * 0.3f, -b.size * 0.4f, b.size * 1.4f, lighten(b.color), b.color, Shader.TileMode.CLAMP));
                fill.setAlpha((int) (240 * fade));
                c.drawOval(new RectF(-b.size * 0.85f, -b.size, b.size * 0.85f, b.size * 1.05f), fill);
                fill.setShader(null);
                fill.setColor(alpha(b.color, fade));
                Path knot = new Path();
                knot.moveTo(0, b.size * 1.02f); knot.lineTo(-b.size * 0.12f, b.size * 1.18f); knot.lineTo(b.size * 0.12f, b.size * 1.18f); knot.close();
                c.drawPath(knot, fill);
                fill.setColor(alpha(0x66FFFFFF, fade));
                c.drawOval(new RectF(-b.size * 0.5f, -b.size * 0.7f, -b.size * 0.2f, -b.size * 0.25f), fill);
                c.restore();
            }
        }

        int lighten(int col) {
            return Color.rgb(Math.min(255, Color.red(col) + 90), Math.min(255, Color.green(col) + 90), Math.min(255, Color.blue(col) + 90));
        }
    }

    // ------------------------------------------------------------------ bonfire (midsummer, Bonfire Night, Walpurgis)

    static final class Bonfire extends Fireworks {
        final boolean fireworks, fireflies;
        final List<P> flames = new ArrayList<>(), flies = new ArrayList<>();
        Bonfire(boolean fireworks, boolean fireflies) { super(null, false); this.fireworks = fireworks; this.fireflies = fireflies; }

        @Override void setup() {
            super.setup();
            if (fireflies) for (int i = 0; i < 18 + density * 3; i++) {
                P f = new P();
                f.x = r(0, w); f.y = r(0.35f, 0.95f) * h; f.phase = r(0, 6.28f); f.vr = r(0.5f, 1.5f);
                flies.add(f);
            }
        }

        @Override float bannerY() { return 0.22f; }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            float fx = w / 2f, base = h - 26 * u;
            if (spawning) for (int i = 0; i < 8; i++) {
                P p = new P();
                p.x = fx + r(-90, 90) * u; p.y = base; p.vy = -r(120, 260) * u; p.vx = r(-20, 20) * u;
                p.max = p.life = r(0.6f, 1.3f); p.size = r(20, 40) * u;
                flames.add(p);
            }
            if (spawning && chance(10, dt)) {
                P s = new P();
                s.x = fx + r(-40, 40) * u; s.y = base - 60 * u; s.vy = -r(120, 260) * u; s.vx = r(-50, 50) * u;
                s.max = s.life = r(1, 2.2f); s.size = 1.8f * u; s.kind = 1;
                flames.add(s);
            }
            for (Iterator<P> it = flames.iterator(); it.hasNext(); ) {
                P p = it.next();
                p.life -= dt;
                p.x += (p.vx + (float) Math.sin(t * 3 + p.y * 0.02f) * 20 * u) * dt; p.y += p.vy * dt;
                if (p.life <= 0) it.remove();
            }
            for (P f : flies) {
                f.phase += dt * f.vr;
                f.x += (float) Math.cos(f.phase * 1.3f) * 22 * u * dt;
                f.y += (float) Math.sin(f.phase) * 16 * u * dt;
            }
            if (fireworks && spawning && chance(rate(1.2f), dt)) launch(r(0.1f, 0.9f) * w, r(0.1f, 0.35f) * h);
            stepFireworks(dt);
            return !flames.isEmpty() || fireworksAlive();
        }

        @Override void paint(Canvas c, float fade) {
            drawFireworks(c, fade);
            float fx = w / 2f, base = h - 26 * u;
            glow.setShader(new RadialGradient(fx, base - 60 * u, 360 * u, alpha(0xFFFF8A2B, 0.35f * fade), 0, Shader.TileMode.CLAMP));
            c.drawCircle(fx, base - 60 * u, 360 * u, glow);
            glow.setShader(null);
            stroke.setColor(alpha(0xFF4A2A12, fade)); stroke.setStrokeWidth(12 * u);
            stroke.setStrokeWidth(16 * u);
            c.drawLine(fx - 120 * u, base + 10 * u, fx + 100 * u, base - 24 * u, stroke);
            c.drawLine(fx + 120 * u, base + 10 * u, fx - 100 * u, base - 24 * u, stroke);
            for (P p : flames) {
                float k = p.life / p.max;
                if (p.kind == 1) { add.setColor(alpha(0xFFFFD27A, k * fade)); c.drawCircle(p.x, p.y, p.size, add); continue; }
                int col = k > 0.7f ? 0xFFFFF0A0 : k > 0.4f ? 0xFFFFA22B : 0xFFE5401A;
                add.setColor(alpha(col, k * 0.55f * fade));
                c.drawCircle(p.x, p.y, p.size * (0.4f + k * 0.6f), add);
            }
            for (P f : flies) {
                float a = 0.5f + 0.5f * (float) Math.sin(f.phase * 3.3f);
                glow.setShader(new RadialGradient(f.x, f.y, 10 * u, alpha(0xFFD4FF6B, a * 0.7f * fade), 0, Shader.TileMode.CLAMP));
                c.drawCircle(f.x, f.y, 10 * u, glow);
                glow.setShader(null);
                add.setColor(alpha(0xFFF4FFB0, a * fade));
                c.drawCircle(f.x, f.y, 2 * u, add);
            }
        }
    }

    // ------------------------------------------------------------------ Halloween: bats, pumpkins, mist

    static final class Halloween extends Fx {
        final List<P> bats = new ArrayList<>(), mist = new ArrayList<>();
        int pumpkins;

        @Override void setup() {
            pumpkins = 3 + density / 3;
            for (int i = 0; i < 10; i++) { P m = new P(); m.x = r(0, w); m.y = h - r(10, 90) * u; m.size = r(120, 260) * u; m.vx = r(-12, 12) * u; mist.add(m); }
        }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && chance(rate(1.3f), dt)) {
                int n = 1 + rnd.nextInt(4);
                boolean left = rnd.nextBoolean();
                float y0 = r(0.1f, 0.55f) * h;
                for (int i = 0; i < n; i++) {
                    P b = new P();
                    b.x = left ? -40 * u - i * r(30, 70) * u : w + 40 * u + i * r(30, 70) * u; b.y = y0 + r(-60, 60) * u;
                    b.vx = (left ? 1 : -1) * r(160, 260) * u; b.size = r(14, 26) * u; b.phase = r(0, 6.28f);
                    bats.add(b);
                }
            }
            for (Iterator<P> it = bats.iterator(); it.hasNext(); ) {
                P b = it.next();
                b.phase += dt;
                b.x += b.vx * dt; b.y += (float) Math.sin(b.phase * 4) * 40 * u * dt;
                if (b.x < -120 * u || b.x > w + 120 * u) it.remove();
            }
            for (P m : mist) { m.x += m.vx * dt; if (m.x < -m.size) m.x = w + m.size; if (m.x > w + m.size) m.x = -m.size; }
            return spawning || !bats.isEmpty();
        }

        @Override void paint(Canvas c, float fade) {
            for (P m : mist) {
                glow.setShader(new RadialGradient(m.x, m.y, m.size, alpha(0xFFD8E0F0, 0.16f * fade), 0, Shader.TileMode.CLAMP));
                c.drawCircle(m.x, m.y, m.size, glow);
            }
            glow.setShader(null);
            for (int i = 0; i < pumpkins; i++) {
                float px = w * (i + 0.5f) / pumpkins, py = h - 34 * u, s = (34 + (i * 7) % 12) * u;
                float flick = 0.75f + 0.25f * (float) Math.sin(time * 11 + i * 3) + rnd.nextFloat() * 0.1f;
                glow.setShader(new RadialGradient(px, py, s * 2.6f, alpha(0xFFFF8C1A, 0.3f * flick * fade), 0, Shader.TileMode.CLAMP));
                c.drawCircle(px, py, s * 2.6f, glow);
                glow.setShader(null);
                fill.setColor(alpha(0xFFE8741C, fade));
                for (int k = -1; k <= 1; k++) c.drawOval(new RectF(px - s * 0.62f + k * s * 0.38f, py - s * 0.78f, px + s * 0.62f + k * s * 0.38f, py + s * 0.72f), fill);
                fill.setColor(alpha(0xFF3E7A2A, fade));
                c.drawRect(px - s * 0.08f, py - s * 1.02f, px + s * 0.08f, py - s * 0.7f, fill);
                fill.setColor(alpha(0xFFFFD54F, flick * fade));
                Path face = new Path();
                face.moveTo(px - s * 0.45f, py - s * 0.15f); face.lineTo(px - s * 0.25f, py - s * 0.45f); face.lineTo(px - s * 0.08f, py - s * 0.15f); face.close();
                face.moveTo(px + s * 0.45f, py - s * 0.15f); face.lineTo(px + s * 0.25f, py - s * 0.45f); face.lineTo(px + s * 0.08f, py - s * 0.15f); face.close();
                face.moveTo(px - s * 0.5f, py + s * 0.12f);
                for (int k = 0; k <= 6; k++) face.lineTo(px - s * 0.5f + k * s / 6f, py + s * (k % 2 == 0 ? 0.18f : 0.32f));
                face.lineTo(px + s * 0.4f, py + s * 0.45f); face.lineTo(px - s * 0.4f, py + s * 0.45f); face.close();
                c.drawPath(face, fill);
            }
            fill.setColor(alpha(0xFF14101C, 0.92f * fade));
            for (P b : bats) {
                float flap = (float) Math.sin(b.phase * 22);
                c.save();
                c.translate(b.x, b.y);
                c.scale(Math.signum(b.vx), 1);
                Path p = new Path();
                float s = b.size, wy = -flap * s * 0.7f;
                p.moveTo(0, 0);
                p.quadTo(-s * 0.6f, wy - s * 0.2f, -s * 1.4f, wy);
                p.quadTo(-s * 1.0f, wy * 0.3f + s * 0.15f, -s * 0.9f, s * 0.35f);
                p.quadTo(-s * 0.5f, s * 0.1f, 0, s * 0.25f);
                p.quadTo(s * 0.5f, s * 0.1f, s * 0.9f, s * 0.35f);
                p.quadTo(s * 1.0f, wy * 0.3f + s * 0.15f, s * 1.4f, wy);
                p.quadTo(s * 0.6f, wy - s * 0.2f, 0, 0);
                c.drawPath(p, fill);
                c.drawCircle(0, -s * 0.05f, s * 0.22f, fill);
                c.restore();
            }
        }
    }

    // ------------------------------------------------------------------ falling things: leaves, petals, shamrocks

    static final class Falling extends Fx {
        static final int LEAF = 0, PETAL = 1, SHAMROCK = 2;
        final int kind;
        Path shape;
        int[] colors;
        Falling(int kind) { this.kind = kind; }

        @Override void setup() {
            if (kind == LEAF) { shape = maple(26 * u); colors = new int[]{0xFFD9481C, 0xFFF08A24, 0xFFE8B425, 0xFFA8401E, 0xFFC8661A}; }
            else if (kind == PETAL) {
                shape = new Path();
                shape.moveTo(0, -16 * u);
                shape.cubicTo(14 * u, -12 * u, 12 * u, 12 * u, 0, 16 * u);
                shape.cubicTo(-12 * u, 12 * u, -14 * u, -12 * u, 0, -16 * u);
                colors = new int[]{0xFFFFC1D6, 0xFFFFE3EC, 0xFFFFA8C5, 0xFFFFFFFF};
            } else {
                shape = new Path();
                for (int i = 0; i < 3; i++) {
                    Path leaf = heart(22 * u);
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.postTranslate(0, -9 * u);
                    m.postRotate(180 + i * 120);
                    leaf.transform(m);
                    shape.addPath(leaf);
                }
                colors = new int[]{0xFF2EB84D, 0xFF1F9A3E, 0xFF59D16B, 0xFF3CCB5A};
            }
        }

        @Override float bannerY() { return 0.2f; }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            float per = th != null && th.priority <= 10 ? rate(2.2f) : rate(5);
            if (spawning && chance(per, dt)) {
                P p = new P();
                p.x = r(-40, w + 40); p.y = -30 * u; p.vy = r(40, 90) * u; p.size = r(0.7f, 1.6f);
                p.rot = r(0, 360); p.vr = r(-90, 90); p.phase = r(0, 6.28f); p.color = colors[rnd.nextInt(colors.length)];
                ps.add(p);
            }
            for (Iterator<P> it = ps.iterator(); it.hasNext(); ) {
                P p = it.next();
                p.phase += dt * 2.2f;
                p.x += ((float) Math.sin(p.phase) * 55 + 15) * u * dt;
                p.y += p.vy * dt * (0.75f + 0.25f * (float) Math.cos(p.phase));
                p.rot += p.vr * dt;
                if (p.y > h + 40 * u) it.remove();
            }
            if (kind == SHAMROCK) {   // a few gold glints
                if (spawning && chance(rate(6), dt)) { P s = new P(); s.x = r(0, w); s.y = r(0, h); s.max = s.life = r(0.4f, 0.9f); s.kind = 9; sparks.add(s); }
                for (Iterator<P> it = sparks.iterator(); it.hasNext(); ) { P s = it.next(); s.life -= dt; if (s.life <= 0) it.remove(); }
            }
            return !ps.isEmpty();
        }

        @Override void paint(Canvas c, float fade) {
            for (P s : sparks) {
                float k = (float) Math.sin(Math.PI * s.life / s.max);
                add.setColor(alpha(0xFFFFD54F, k * fade));
                c.save(); c.translate(s.x, s.y); c.drawPath(star(7 * u * k + 1, 1.5f * u, 4), add); c.restore();
            }
            for (P p : ps) {
                c.save();
                c.translate(p.x, p.y);
                c.rotate(p.rot);
                c.scale(p.size * (float) Math.cos(p.phase * 0.8f), p.size);
                fill.setColor(alpha(p.color, 0.92f * fade));
                c.drawPath(shape, fill);
                if (kind == SHAMROCK) { stroke.setColor(fill.getColor()); stroke.setStrokeWidth(2.5f * u); c.drawLine(0, 0, 6 * u, 24 * u, stroke); }
                c.restore();
            }
        }
    }

    // ------------------------------------------------------------------ summer: dandelion seeds and butterflies

    static final class Summer extends Fx {
        final List<P> butterflies = new ArrayList<>();

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && chance(rate(2.2f), dt)) {
                P p = new P();
                p.x = r(-40, w * 0.6f); p.y = h + 20 * u; p.vy = -r(25, 55) * u; p.vx = r(20, 50) * u; p.size = r(18, 26) * u; p.phase = r(0, 6.28f);
                ps.add(p);
            }
            if (spawning && butterflies.size() < 2 && (t > 1.5f && butterflies.isEmpty() && t < 3 || chance(0.15f, dt))) {
                P b = new P();
                b.x = -30 * u; b.y = r(0.3f, 0.8f) * h; b.vx = r(60, 100) * u; b.size = r(24, 32) * u; b.phase = r(0, 6.28f);
                b.color = new int[]{0xFFFFB300, 0xFF4FC3F7, 0xFFFF7043, 0xFFFFFFFF}[rnd.nextInt(4)];
                butterflies.add(b);
            }
            for (Iterator<P> it = ps.iterator(); it.hasNext(); ) {
                P p = it.next();
                p.phase += dt;
                p.x += (p.vx + (float) Math.sin(p.phase * 1.5f) * 25 * u) * dt; p.y += p.vy * dt;
                if (p.y < -30 * u || p.x > w + 30 * u) it.remove();
            }
            for (Iterator<P> it = butterflies.iterator(); it.hasNext(); ) {
                P b = it.next();
                b.phase += dt;
                b.x += b.vx * dt; b.y += (float) Math.sin(b.phase * 2.3f) * 60 * u * dt;
                if (b.x > w + 40 * u) it.remove();
            }
            return !ps.isEmpty() || !butterflies.isEmpty();
        }

        @Override void paint(Canvas c, float fade) {
            stroke.setStrokeWidth(0.9f * u);
            for (P p : ps) {
                c.save();
                c.translate(p.x, p.y);
                c.rotate((float) Math.sin(p.phase) * 20);
                stroke.setColor(alpha(0xEEFFFFFF, fade));
                c.drawLine(0, 0, 0, p.size, stroke);
                for (int i = 0; i < 10; i++) {
                    double a = -Math.PI / 2 + (i - 4.5) * 0.28;
                    c.drawLine(0, 0, (float) Math.cos(a) * p.size * 0.8f, (float) Math.sin(a) * p.size * 0.8f, stroke);
                }
                fill.setColor(alpha(0xFFC8B89A, fade));
                c.drawCircle(0, p.size, 1.6f * u, fill);
                c.restore();
            }
            for (P b : butterflies) {
                float flap = Math.abs((float) Math.cos(b.phase * 16));
                c.save();
                c.translate(b.x, b.y);
                fill.setColor(alpha(b.color, 0.95f * fade));
                for (int s = -1; s <= 1; s += 2) {
                    c.save();
                    c.scale(s * (0.25f + 0.75f * flap), 1);
                    c.drawOval(new RectF(0, -b.size, b.size, 0), fill);
                    c.drawOval(new RectF(0, -b.size * 0.1f, b.size * 0.75f, b.size * 0.6f), fill);
                    c.restore();
                }
                fill.setColor(alpha(0xFF333333, fade));
                c.drawRect(-1.2f * u, -b.size * 0.8f, 1.2f * u, b.size * 0.5f, fill);
                c.restore();
            }
        }
    }

    // ------------------------------------------------------------------ Día de Muertos: papel picado + marigold petals

    static final class Muertos extends Fx {
        final int[] banners = {0xFFFF3B8D, 0xFFFFA000, 0xFF00BCD4, 0xFF8BC34A, 0xFF9C27B0, 0xFFFF5722, 0xFFFFEB3B};
        Path banner;

        @Override void setup() {
            float bw = 86 * u, bh = 96 * u;
            Path p = new Path();
            p.setFillType(Path.FillType.EVEN_ODD);
            p.moveTo(-bw / 2, 0); p.lineTo(bw / 2, 0); p.lineTo(bw / 2, bh);
            for (int k = 0; k < 6; k++) p.lineTo(bw / 2 - (k + 0.5f) * bw / 6, bh + (k % 2 == 0 ? 8 : 0) * u);
            p.lineTo(-bw / 2, bh); p.close();
            // cut-outs: a flower in the middle and small windows
            p.addCircle(0, bh * 0.48f, bw * 0.12f, Path.Direction.CW);
            for (int k = 0; k < 8; k++) {
                double a = Math.PI * 2 * k / 8;
                p.addCircle((float) Math.cos(a) * bw * 0.25f, bh * 0.48f + (float) Math.sin(a) * bw * 0.25f, bw * 0.06f, Path.Direction.CW);
            }
            for (int k = 0; k < 4; k++) p.addRect(-bw * 0.4f + k * bw * 0.26f, bh * 0.1f, -bw * 0.34f + k * bw * 0.26f, bh * 0.16f, Path.Direction.CW);
            banner = p;
        }

        @Override float bannerY() { return 0.42f; }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && chance(rate(9), dt)) {
                P p = new P();
                p.x = r(0, w); p.y = -10 * u; p.vy = r(50, 100) * u; p.size = r(5, 9) * u; p.phase = r(0, 6.28f); p.rot = r(0, 360);
                p.color = rnd.nextBoolean() ? 0xFFFF9800 : 0xFFFFC107;
                ps.add(p);
            }
            for (Iterator<P> it = ps.iterator(); it.hasNext(); ) {
                P p = it.next();
                p.phase += dt * 3; p.y += p.vy * dt; p.x += (float) Math.sin(p.phase) * 30 * u * dt; p.rot += 120 * dt;
                if (p.y > h + 20 * u) it.remove();
            }
            return spawning || !ps.isEmpty();
        }

        @Override void paint(Canvas c, float fade) {
            for (int row = 0; row < 2; row++) {
                float y0 = (24 + row * 120) * u, bw = 86 * u, bh = 96 * u;
                int n = (int) (w / (bw + 10 * u)) + 2;
                stroke.setColor(alpha(0xFFEEEEEE, fade)); stroke.setStrokeWidth(1.5f * u);
                c.drawLine(0, y0, w, y0 + 6 * u, stroke);
                for (int i = 0; i < n; i++) {
                    float x = i * (bw + 10 * u) - (row * bw / 2);
                    float sway = (float) Math.sin(time * 1.8f + i * 0.7f + row) * 4;
                    c.save();
                    c.translate(x + bw / 2, y0);
                    c.rotate(sway);
                    fill.setColor(alpha(banners[(i + row * 3) % banners.length], 0.92f * fade));
                    c.drawPath(banner, fill);
                    c.restore();
                }
            }
            for (P p : ps) {
                c.save(); c.translate(p.x, p.y); c.rotate(p.rot);
                fill.setColor(alpha(p.color, fade));
                c.drawOval(new RectF(-p.size, -p.size * 0.45f, p.size, p.size * 0.45f), fill);
                c.restore();
            }
        }
    }

    // ------------------------------------------------------------------ Lunar New Year: lanterns, gold sparkle, fireworks

    static final class Lunar extends Fireworks {
        Lunar() { super(new int[]{0xFFFF3B30, 0xFFFFD54F, 0xFFFF8A65, 0xFFFFFFFF}, false); }

        @Override float bannerY() { return 0.62f; }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && chance(rate(0.9f), dt)) launch(r(0.1f, 0.9f) * w, r(0.15f, 0.4f) * h);
            if (spawning && chance(rate(8), dt)) { P s = new P(); s.x = r(0, w); s.y = -10 * u; s.vy = r(40, 90) * u; s.max = s.life = 6; s.size = r(1.5f, 3f) * u; ps.add(s); }
            for (Iterator<P> it = ps.iterator(); it.hasNext(); ) { P s = it.next(); s.y += s.vy * dt; s.life -= dt; if (s.y > h) it.remove(); }
            stepFireworks(dt);
            return spawning || fireworksAlive();
        }

        @Override void paint(Canvas c, float fade) {
            drawFireworks(c, fade);
            for (P s : ps) { add.setColor(alpha(0xFFFFD54F, (0.5f + 0.5f * (float) Math.sin(s.y * 0.05f)) * fade)); c.drawCircle(s.x, s.y, s.size, add); }
            int n = 5;
            for (int i = 0; i < n; i++) {
                float ax = w * (i + 0.5f) / n, len = (60 + (i % 2) * 70) * u;
                float ang = (float) Math.sin(time * 1.4f + i) * 7;
                c.save();
                c.rotate(ang, ax, 0);
                stroke.setColor(alpha(0xFFB8860B, fade)); stroke.setStrokeWidth(2 * u);
                c.drawLine(ax, 0, ax, len, stroke);
                float s = 46 * u, cy = len + s;
                glow.setShader(new RadialGradient(ax, cy, s * 2.2f, alpha(0xFFFF5A3C, 0.35f * fade), 0, Shader.TileMode.CLAMP));
                c.drawCircle(ax, cy, s * 2.2f, glow);
                glow.setShader(null);
                fill.setColor(alpha(0xFFFFC107, fade));
                c.drawRect(ax - s * 0.45f, cy - s * 0.95f, ax + s * 0.45f, cy - s * 0.78f, fill);
                c.drawRect(ax - s * 0.45f, cy + s * 0.78f, ax + s * 0.45f, cy + s * 0.95f, fill);
                fill.setShader(new RadialGradient(ax - s * 0.2f, cy - s * 0.2f, s * 1.2f, alpha(0xFFFF6E4A, fade), alpha(0xFFC81E1E, fade), Shader.TileMode.CLAMP));
                c.drawOval(new RectF(ax - s, cy - s * 0.82f, ax + s, cy + s * 0.82f), fill);
                fill.setShader(null);
                stroke.setColor(alpha(0x66FFD54F, fade)); stroke.setStrokeWidth(1.5f * u);
                for (int k = -2; k <= 2; k++) c.drawOval(new RectF(ax - s * Math.abs(k) * 0.32f - 1, cy - s * 0.8f, ax + s * Math.abs(k) * 0.32f + 1, cy + s * 0.8f), stroke);
                stroke.setColor(alpha(0xFFFFC107, fade)); stroke.setStrokeWidth(1.4f * u);
                for (int k = -3; k <= 3; k++) c.drawLine(ax + k * 3 * u, cy + s * 0.95f, ax + k * 3.5f * u, cy + s * 1.5f, stroke);
                c.restore();
            }
        }
    }

    // ------------------------------------------------------------------ Diwali: rows of diyas and warm fireworks

    static final class Diwali extends Fireworks {
        Diwali() { super(new int[]{0xFFFFC107, 0xFFFF9800, 0xFFFF5722, 0xFFFFEB3B, 0xFFE91E63}, false); }

        @Override float bannerY() { return 0.3f; }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && chance(rate(1.1f), dt)) launch(r(0.1f, 0.9f) * w, r(0.1f, 0.35f) * h);
            stepFireworks(dt);
            return spawning || fireworksAlive();
        }

        @Override void paint(Canvas c, float fade) {
            drawFireworks(c, fade);
            int n = Math.max(5, (int) (w / (170 * u)));
            for (int i = 0; i < n; i++) {
                float x = w * (i + 0.5f) / n, y = h - 40 * u, s = 54 * u;
                Path bowl = new Path();
                bowl.moveTo(x - s, y - s * 0.3f);
                bowl.quadTo(x - s * 0.6f, y + s * 0.5f, x, y + s * 0.45f);
                bowl.quadTo(x + s * 0.6f, y + s * 0.5f, x + s * 1.15f, y - s * 0.4f);
                bowl.quadTo(x + s * 0.2f, y - s * 0.1f, x - s, y - s * 0.3f);
                fill.setShader(new LinearGradient(0, y - s * 0.4f, 0, y + s * 0.5f, alpha(0xFFE07A2E, fade), alpha(0xFF8D3B12, fade), Shader.TileMode.CLAMP));
                c.drawPath(bowl, fill);
                fill.setShader(null);
                fill.setColor(alpha(0xFFFFD54F, fade));
                for (int k = -2; k <= 2; k++) c.drawCircle(x + k * s * 0.3f, y + s * 0.15f, 2 * u, fill);
                flame(c, x + s * 0.85f, y - s * 0.38f, s * 0.38f, (float) Math.sin(time * 12 + i * 1.7f) * 0.5f + rnd.nextFloat() * 0.3f, fade);
            }
        }
    }

    // ------------------------------------------------------------------ Holi: clouds of coloured powder

    static final class Holi extends Fx {
        final int[] colors = {0xFFFF1E8C, 0xFFFFD000, 0xFF00D26A, 0xFF1E90FF, 0xFFFF7A00, 0xFFB000FF, 0xFF00E5FF};

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && chance(rate(1.5f), dt)) {
                float x = r(0.1f, 0.9f) * w, y = r(0.2f, 0.85f) * h;
                int col = colors[rnd.nextInt(colors.length)];
                P cloud = new P();
                cloud.x = x; cloud.y = y; cloud.size = r(60, 110) * u; cloud.max = cloud.life = r(3.5f, 5f); cloud.color = col; cloud.kind = 1;
                ps.add(cloud);
                for (int i = 0; i < 40; i++) {
                    P d = new P();
                    double a = r(0, 6.28f);
                    float sp = r(60, 320) * u;
                    d.x = x; d.y = y; d.vx = (float) Math.cos(a) * sp; d.vy = (float) Math.sin(a) * sp;
                    d.size = r(2, 6) * u; d.max = d.life = r(1.2f, 2.6f); d.color = col;
                    ps.add(d);
                }
            }
            for (Iterator<P> it = ps.iterator(); it.hasNext(); ) {
                P p = it.next();
                p.life -= dt;
                if (p.kind == 1) p.size += 70 * u * dt;
                else { p.vx -= p.vx * 2.2f * dt; p.vy -= p.vy * 2.2f * dt; p.vy += 25 * u * dt; p.x += p.vx * dt; p.y += p.vy * dt; }
                if (p.life <= 0) it.remove();
            }
            return !ps.isEmpty();
        }

        @Override void paint(Canvas c, float fade) {
            for (P p : ps) {
                float k = p.life / p.max;
                if (p.kind == 1) {
                    glow.setShader(new RadialGradient(p.x, p.y, p.size, new int[]{alpha(p.color, 0.8f * k * fade), alpha(p.color, 0.45f * k * fade), 0},
                            new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP));
                    c.drawCircle(p.x, p.y, p.size, glow);
                } else {
                    fill.setColor(alpha(p.color, k * fade));
                    c.drawCircle(p.x, p.y, p.size, fill);
                }
            }
            glow.setShader(null);
        }
    }

    // ------------------------------------------------------------------ Hanukkah: menorah with tonight's candles

    static final class Hanukkah extends Fx {
        @Override float bannerY() { return 0.2f; }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            if (spawning && chance(rate(7), dt)) {
                P p = new P();
                p.x = r(0, w); p.y = -10 * u; p.vy = r(30, 70) * u; p.size = r(3, 7) * u; p.rot = r(0, 360); p.vr = r(-60, 60);
                p.color = rnd.nextBoolean() ? 0xFF8EC5FF : 0xFFE8EEF5;
                ps.add(p);
            }
            for (Iterator<P> it = ps.iterator(); it.hasNext(); ) { P p = it.next(); p.y += p.vy * dt; p.rot += p.vr * dt; if (p.y > h + 10 * u) it.remove(); }
            return spawning || !ps.isEmpty();
        }

        @Override void paint(Canvas c, float fade) {
            for (P p : ps) {
                c.save(); c.translate(p.x, p.y); c.rotate(p.rot);
                stroke.setColor(alpha(p.color, 0.8f * fade)); stroke.setStrokeWidth(1.2f * u);
                Path s = new Path();   // small Star of David outline
                for (int k = 0; k < 2; k++) {
                    for (int i = 0; i < 3; i++) {
                        double a = Math.PI * 2 * i / 3 + k * Math.PI;
                        float x = (float) Math.sin(a) * p.size, y = -(float) Math.cos(a) * p.size;
                        if (i == 0) s.moveTo(x, y); else s.lineTo(x, y);
                    }
                    s.close();
                }
                c.drawPath(s, stroke);
                c.restore();
            }
            int lit = th == null ? 8 : Math.max(1, Math.min(8, th.count));
            float cx = w * 0.6f, base = h - 40 * u, span = Math.min(w * 0.5f, 620 * u), arm = span / 8f;
            int gold = alpha(0xFFE6B84D, fade);
            stroke.setColor(gold); stroke.setStrokeWidth(7 * u);
            fill.setColor(gold);
            c.drawRect(cx - 60 * u, base - 10 * u, cx + 60 * u, base, fill);
            c.drawLine(cx, base - 10 * u, cx, base - 210 * u, stroke);
            for (int i = 1; i <= 4; i++) {
                float r = arm * i, rv = 150 * u * i / 4f;
                RectF o = new RectF(cx - r, base - 210 * u - rv, cx + r, base - 210 * u + rv);
                c.drawArc(o, 0, 180, false, stroke);
            }
            float top = base - 210 * u;
            for (int i = -4; i <= 4; i++) {
                float x = cx + i * arm;
                boolean shamash = i == 0;
                float holder = shamash ? top - 40 * u : top;
                c.drawRect(x - 12 * u, holder - 6 * u, x + 12 * u, holder, fill);
                // candles are added right to left, the newest lit first; shamash always lit
                int idxFromRight = i > 0 ? 4 - i + 1 : i < 0 ? 4 + (-i) : 0;
                boolean on = shamash || (idxFromRight >= 1 && idxFromRight <= lit);
                if (i == 0 || on) {
                    float ch = 44 * u;
                    fill.setColor(alpha(shamash ? 0xFFFFFFFF : 0xFF9CC9FF, fade));
                    c.drawRect(x - 5 * u, holder - 6 * u - ch, x + 5 * u, holder - 6 * u, fill);
                    fill.setColor(gold);
                    flame(c, x, holder - 8 * u - ch, 9 * u, (float) Math.sin(time * 14 + i) * 0.5f + rnd.nextFloat() * 0.3f, fade);
                }
            }
        }
    }

    // ------------------------------------------------------------------ Eid: crescent, star, lanterns, twinkling stars

    static final class Eid extends Fx {
        final List<P> stars = new ArrayList<>();
        Path moon;

        @Override void setup() {
            float mx = w * 0.8f, my = h * 0.22f, mr = Math.min(w, h) * 0.11f;
            moon = new Path();
            moon.addCircle(mx, my, mr, Path.Direction.CW);
            Path cut = new Path();
            cut.addCircle(mx + mr * 0.42f, my - mr * 0.12f, mr * 0.86f, Path.Direction.CW);
            moon.op(cut, Path.Op.DIFFERENCE);
            for (int i = 0; i < 40 + density * 4; i++) { P s = new P(); s.x = r(0, w); s.y = r(0, h * 0.7f); s.phase = r(0, 6.28f); s.size = r(1.5f, 3.5f) * u; stars.add(s); }
        }

        @Override float bannerY() { return 0.66f; }

        @Override boolean step(float dt, float t, boolean spawning) {
            time = t;
            for (P s : stars) s.phase += dt * 2.5f;
            return spawning;
        }

        @Override void paint(Canvas c, float fade) {
            for (P s : stars) {
                float a = 0.4f + 0.6f * (float) Math.abs(Math.sin(s.phase));
                add.setColor(alpha(0xFFFFF3C4, a * fade));
                c.save(); c.translate(s.x, s.y); c.drawPath(star(s.size * 2, s.size * 0.5f, 4), add); c.restore();
            }
            float mx = w * 0.8f, my = h * 0.22f, mr = Math.min(w, h) * 0.11f;
            glow.setShader(new RadialGradient(mx, my, mr * 2.2f, alpha(0xFFFFE9A8, 0.3f * fade), 0, Shader.TileMode.CLAMP));
            c.drawCircle(mx, my, mr * 2.2f, glow);
            glow.setShader(null);
            fill.setColor(alpha(0xFFFFE08A, fade));
            c.drawPath(moon, fill);
            c.save(); c.translate(mx + mr * 0.55f, my - mr * 0.1f); c.drawPath(star(mr * 0.28f, mr * 0.11f, 5), fill); c.restore();
            int n = 4;
            for (int i = 0; i < n; i++) {
                float ax = w * (0.08f + i * 0.17f), len = (50 + (i % 2) * 80) * u;
                c.save();
                c.rotate((float) Math.sin(time * 1.2f + i * 1.3f) * 6, ax, 0);
                stroke.setColor(alpha(0xFFC9A44C, fade)); stroke.setStrokeWidth(1.6f * u);
                c.drawLine(ax, 0, ax, len, stroke);
                float s = 30 * u, cy = len + s * 1.4f;
                glow.setShader(new RadialGradient(ax, cy, s * 2.6f, alpha(0xFFFFC56B, 0.4f * fade), 0, Shader.TileMode.CLAMP));
                c.drawCircle(ax, cy, s * 2.6f, glow);
                glow.setShader(null);
                Path lan = new Path();
                lan.moveTo(ax, cy - s * 1.4f); lan.lineTo(ax + s * 0.5f, cy - s); lan.lineTo(ax + s * 0.7f, cy + s * 0.6f);
                lan.lineTo(ax, cy + s * 1.2f); lan.lineTo(ax - s * 0.7f, cy + s * 0.6f); lan.lineTo(ax - s * 0.5f, cy - s); lan.close();
                fill.setColor(alpha(0xFFFFD98A, 0.85f * fade));
                c.drawPath(lan, fill);
                stroke.setColor(alpha(0xFFB8862E, fade)); stroke.setStrokeWidth(2 * u);
                c.drawPath(lan, stroke);
                c.drawLine(ax, cy - s * 1.4f, ax, cy + s * 1.2f, stroke);
                c.drawLine(ax - s * 0.6f, cy, ax + s * 0.6f, cy, stroke);
                c.restore();
            }
        }
    }
}
