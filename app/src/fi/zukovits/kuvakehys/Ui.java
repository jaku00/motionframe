package fi.zukovits.kuvakehys;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;

/** Shared UI helpers (iOS 26 style colors, fonts and glass surfaces). */
public final class Ui {
    public static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    public static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    public static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    public static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    public static final Typeface THIN = Typeface.create("sans-serif-thin", Typeface.NORMAL);

    public static final int LABEL = 0xFF000000;
    public static final int SECONDARY = 0x993C3C43;   // iOS secondaryLabel
    public static final int TERTIARY = 0x4D3C3C43;
    public static final int SEPARATOR = 0x4A3C3C43;
    public static final int FILL = 0x1F767680;        // iOS tertiarySystemFill

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    /** Rounded surface with an outline. */
    public static GradientDrawable round(int color, float radiusPx, int strokeColor, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    /** Dark glass on top of photos. */
    public static GradientDrawable darkGlass(Context c) {
        return round(0x66000000, dp(c, 28), 0x40FFFFFF, Math.max(1, dp(c, 0.75f)));
    }

    /** Light glass for the settings screen. */
    public static GradientDrawable lightGlass(Context c, float radiusDp) {
        return round(0xC8FFFFFF, dp(c, radiusDp), 0xB3FFFFFF, Math.max(1, dp(c, 0.75f)));
    }

    private Ui() {}
}
