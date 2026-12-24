package fi.zukovits.kuvakehys;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** iOS-style controls drawn by hand (Android 6 has none of these built in). */
public final class IosViews {

    public interface OnChange<T> { void changed(T value); }

    /** iOS switch, 51×31. */
    public static class Switch extends View {
        private boolean on;
        private float pos;                    // 0..1
        private OnChange<Boolean> listener;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        public Switch(Context c, boolean on) {
            super(c);
            this.on = on;
            pos = on ? 1 : 0;
            setLayerType(LAYER_TYPE_SOFTWARE, null);  // for the shadow
            knob.setColor(Color.WHITE);
            knob.setShadowLayer(Ui.dp(c, 2.5f), 0, Ui.dp(c, 1.5f), 0x30000000);
            setOnClickListener(new OnClickListener() { public void onClick(View v) { set(!Switch.this.on, true); } });
        }

        public void setListener(OnChange<Boolean> l) { listener = l; }
        public boolean isOn() { return on; }

        public void set(boolean value, boolean notify) {
            if (value == on) return;
            on = value;
            ValueAnimator a = ValueAnimator.ofFloat(pos, on ? 1 : 0);
            a.setDuration(260);
            a.setInterpolator(new DecelerateInterpolator(1.6f));
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator va) { pos = (Float) va.getAnimatedValue(); invalidate(); }
            });
            a.start();
            if (notify && listener != null) listener.changed(on);
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(Ui.dp(getContext(), 51) + Ui.dp(getContext(), 6), Ui.dp(getContext(), 31) + Ui.dp(getContext(), 6));
        }

        @Override protected void onDraw(Canvas c) {
            float pad = Ui.dp(getContext(), 3);
            float w = getWidth() - pad * 2, h = getHeight() - pad * 2;
            r.set(pad, pad, pad + w, pad + h);
            track.setColor(blend(0xFFE9E9EA, Prefs.GREEN, pos));
            c.drawRoundRect(r, h / 2, h / 2, track);
            float kr = h / 2 - Ui.dp(getContext(), 2);
            float cx = pad + h / 2 + (w - h) * pos;
            c.drawCircle(cx, pad + h / 2, kr, knob);
        }
    }

    /** iOS slider for integers. */
    public static class Slider extends View {
        private final int min, max;
        private int value;
        private OnChange<Integer> listener;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), knob = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Slider(Context c, int min, int max, int value) {
            super(c);
            this.min = min; this.max = max; this.value = value;
            setLayerType(LAYER_TYPE_SOFTWARE, null);
            knob.setColor(Color.WHITE);
            knob.setShadowLayer(Ui.dp(c, 3), 0, Ui.dp(c, 1.5f), 0x33000000);
        }

        public void setListener(OnChange<Integer> l) { listener = l; }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(getContext(), 40));
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            getParent().requestDisallowInterceptTouchEvent(true);
            float pad = Ui.dp(getContext(), 14);
            float f = (e.getX() - pad) / (getWidth() - pad * 2);
            int v = Math.round(min + Math.max(0, Math.min(1, f)) * (max - min));
            if (v != value) { value = v; invalidate(); if (listener != null) listener.changed(v); }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float pad = Ui.dp(getContext(), 14), cy = getHeight() / 2f, th = Ui.dp(getContext(), 4);
            float x = pad + (getWidth() - pad * 2) * (value - min) / (float) (max - min);
            p.setColor(0x33787880);
            c.drawRoundRect(new RectF(pad, cy - th / 2, getWidth() - pad, cy + th / 2), th, th, p);
            p.setColor(Prefs.BLUE);
            c.drawRoundRect(new RectF(pad, cy - th / 2, x, cy + th / 2), th, th, p);
            c.drawCircle(x, cy, Ui.dp(getContext(), 13), knob);
        }
    }

    /** Motion meter: bar and threshold line. */
    public static class Meter extends View {
        private float value, limit;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Meter(Context c) { super(c); }

        public void set(float value, float limit) { this.value = value; this.limit = limit; invalidate(); }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(getContext(), 10)); }

        @Override protected void onDraw(Canvas c) {
            float full = 20f;   // 20 % of cells = full bar
            float rr = getHeight() / 2f;
            p.setColor(0x26787880);
            c.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), rr, rr, p);
            float x = getWidth() * Math.min(1f, value / full);
            p.setColor(value >= limit ? Prefs.GREEN : Prefs.BLUE);
            if (x > 0) c.drawRoundRect(new RectF(0, 0, Math.max(x, getHeight()), getHeight()), rr, rr, p);
            float lx = getWidth() * Math.min(1f, limit / full);
            p.setColor(Prefs.RED);
            c.drawRect(lx - Ui.dp(getContext(), 1), 0, lx + Ui.dp(getContext(), 1), getHeight(), p);
        }
    }

    /** Settings icon: colored rounded square with a white vector symbol (iOS style). */
    public static class Icon extends View {
        private final String kind;
        private int bg;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG), back = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Icon(Context c, String kind, int bg) {
            super(c);
            this.kind = kind; this.bg = bg;
            fill.setColor(Color.WHITE);
            stroke.setColor(Color.WHITE);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), s = Math.min(w, h);
            back.setColor(bg);
            c.drawRoundRect(new RectF(0, 0, w, h), s * 0.24f, s * 0.24f, back);
            float cx = w / 2, cy = h / 2, u = s / 30f;   // 30-unit grid
            stroke.setStrokeWidth(2.2f * u);
            android.graphics.Path p = new android.graphics.Path();
            switch (kind) {
                case "general":   // play
                    p.moveTo(cx - 5 * u, cy - 8 * u); p.lineTo(cx + 8 * u, cy); p.lineTo(cx - 5 * u, cy + 8 * u); p.close();
                    stroke.setStrokeWidth(1.6f * u); c.drawPath(p, fill); c.drawPath(p, stroke);
                    break;
                case "immich": {  // photo: frame, sun and mountain
                    stroke.setStrokeWidth(1.9f * u);
                    c.drawRoundRect(new RectF(cx - 9 * u, cy - 7 * u, cx + 9 * u, cy + 7 * u), 2.5f * u, 2.5f * u, stroke);
                    c.drawCircle(cx + 4 * u, cy - 2.5f * u, 1.8f * u, fill);
                    p.moveTo(cx - 8 * u, cy + 6 * u); p.lineTo(cx - 3 * u, cy - 0.5f * u); p.lineTo(cx + 1 * u, cy + 3.5f * u);
                    p.lineTo(cx + 3.5f * u, cy + 1.5f * u); p.lineTo(cx + 8 * u, cy + 6 * u); p.close();
                    c.drawPath(p, fill);
                    break;
                }
                case "info":      // clock
                    c.drawCircle(cx, cy, 8.5f * u, stroke);
                    c.drawLine(cx, cy, cx, cy - 5.5f * u, stroke);
                    c.drawLine(cx, cy, cx + 4 * u, cy + 2 * u, stroke);
                    break;
                case "motion":    // two waves and a dot
                    c.drawCircle(cx, cy, 2.2f * u, fill);
                    stroke.setStrokeWidth(1.9f * u);
                    for (int i = 0; i < 2; i++) {
                        float r = (5.5f + i * 4) * u;
                        RectF o = new RectF(cx - r, cy - r, cx + r, cy + r);
                        c.drawArc(o, -50, 100, false, stroke);
                        c.drawArc(o, 130, 100, false, stroke);
                    }
                    break;
                case "display": { // crescent moon
                    android.graphics.Path a = new android.graphics.Path(), b = new android.graphics.Path();
                    a.addCircle(cx - 1 * u, cy, 8.5f * u, android.graphics.Path.Direction.CW);
                    b.addCircle(cx + 4 * u, cy - 3.5f * u, 7.5f * u, android.graphics.Path.Direction.CW);
                    a.op(b, android.graphics.Path.Op.DIFFERENCE);
                    c.drawPath(a, fill);
                    break;
                }
                case "themes": {  // sparkles: one large and two small four-point stars
                    float[][] st = {{-2f, 1.5f, 8f}, {6.5f, -6f, 3.6f}, {6f, 6.5f, 2.6f}};
                    for (float[] q : st) {
                        float x = cx + q[0] * u, y = cy + q[1] * u, r = q[2] * u, k = r * 0.28f;
                        p.moveTo(x, y - r);
                        p.quadTo(x + k, y - k, x + r, y);
                        p.quadTo(x + k, y + k, x, y + r);
                        p.quadTo(x - k, y + k, x - r, y);
                        p.quadTo(x - k, y - k, x, y - r);
                        p.close();
                    }
                    c.drawPath(p, fill);
                    break;
                }
                case "home":      // house
                    p.moveTo(cx, cy - 9 * u); p.lineTo(cx + 9.5f * u, cy - 1 * u); p.lineTo(cx + 7 * u, cy - 1 * u);
                    p.lineTo(cx + 7 * u, cy + 8 * u); p.lineTo(cx + 2.2f * u, cy + 8 * u); p.lineTo(cx + 2.2f * u, cy + 2.5f * u);
                    p.lineTo(cx - 2.2f * u, cy + 2.5f * u); p.lineTo(cx - 2.2f * u, cy + 8 * u); p.lineTo(cx - 7 * u, cy + 8 * u);
                    p.lineTo(cx - 7 * u, cy - 1 * u); p.lineTo(cx - 9.5f * u, cy - 1 * u); p.close();
                    c.drawPath(p, fill);
                    break;
                case "updates":   // arrow down into a tray
                    stroke.setStrokeWidth(2.3f * u);
                    c.drawLine(cx, cy - 8.5f * u, cx, cy + 2.5f * u, stroke);
                    c.drawLine(cx - 4.5f * u, cy - 2 * u, cx, cy + 2.5f * u, stroke);
                    c.drawLine(cx + 4.5f * u, cy - 2 * u, cx, cy + 2.5f * u, stroke);
                    p.moveTo(cx - 8.5f * u, cy + 2 * u); p.lineTo(cx - 8.5f * u, cy + 8 * u); p.lineTo(cx + 8.5f * u, cy + 8 * u); p.lineTo(cx + 8.5f * u, cy + 2 * u);
                    c.drawPath(p, stroke);
                    break;
                default: {        // gear
                    for (int i = 0; i < 8; i++) {
                        c.save();
                        c.rotate(i * 45, cx, cy);
                        c.drawRoundRect(new RectF(cx - 1.9f * u, cy - 10 * u, cx + 1.9f * u, cy - 5 * u), 0.8f * u, 0.8f * u, fill);
                        c.restore();
                    }
                    c.drawCircle(cx, cy, 7 * u, fill);
                    back.setColor(bg);
                    c.drawCircle(cx, cy, 3.2f * u, back);
                }
            }
        }
    }

    static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    private IosViews() {}
}
