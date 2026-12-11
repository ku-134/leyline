package com.halvamazd.voidcloud;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.widget.TextView;

/** 地脉直连 v3 的视觉规范（对应设计稿的地脉玉绿体系）。 */
public final class Ui {

    public static final int BG = 0xFF060D0B;
    public static final int BG2 = 0xFF0A1512;
    public static final int SURF = 0xFF0F1D18;
    public static final int SURF2 = 0xFF14261F;
    public static final int LINE = 0x1F78DCB4;
    public static final int LINE_STRONG = 0x3378DCB4;
    public static final int JADE = 0xFF3BE0A0;
    public static final int JADE_SOFT = 0xFF1E8F68;
    public static final int JADE_DIM = 0x243BE0A0;
    public static final int GOLD = 0xFFEFC98A;
    public static final int TEXT = 0xFFE9F6F0;
    public static final int MUTED = 0xFF7C9A8E;
    public static final int DIM = 0xFF4E6A5F;
    public static final int DANGER = 0xFFFF7A7A;
    public static final int INK = 0xFF04140E;
    public static final int LOG_BG = 0xFF07110D;

    public static final Typeface SANS = Typeface.create("sans-serif", Typeface.NORMAL);
    public static final Typeface MED = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    public static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    public static final Typeface MONO = Typeface.MONOSPACE;

    private Ui() {
    }

    public static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    public static int dpi(Context c, float v) {
        return (int) (dp(c, v) + 0.5f);
    }

    public static TextView tv(Context c, CharSequence s, float sp, int color, Typeface tf) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (tf != null) t.setTypeface(tf);
        return t;
    }

    public static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | ((a & 0xFF) << 24);
    }

    public static GradientDrawable round(Context c, int color, int radiusPx, int stroke, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, stroke);
        return g;
    }

    public static GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    public static GradientDrawable grad(Context c, int top, int bottom, int radiusPx,
                                        int stroke, int strokePx) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, stroke);
        return g;
    }
}
