package com.halvamazd.voidcloud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * 世界树。四种状态共用同一棵树：离线灰、已连接呼吸绿、连接中脉冲光环、失败暗红。
 * 全部用 Canvas 画，不使用图片资源。
 */
public class WorldTree extends View {

    public static final int ST_OFF = 0;
    public static final int ST_CONNECTED = 1;
    public static final int ST_CONNECTING = 2;
    public static final int ST_FAIL = 3;

    private int state = ST_OFF;
    private float phase = 0f;
    private boolean animating = false;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);

    public WorldTree(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setState(int s) {
        if (state == s) return;
        state = s;
        if (s == ST_CONNECTED || s == ST_CONNECTING) start();
        else {
            stop();
            invalidate();
        }
    }

    public int getState() {
        return state;
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!animating) return;
            phase += 0.016f;
            invalidate();
            postOnAnimation(this);
        }
    };

    private void start() {
        if (animating) return;
        animating = true;
        postOnAnimation(tick);
    }

    private void stop() {
        animating = false;
        removeCallbacks(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f;
        float base = h * 0.90f;
        float unit = Math.min(w, h);

        int main;
        if (state == ST_FAIL) main = 0xFFFF8A7A;
        else if (state == ST_OFF) main = 0xFF5C7A6E;
        else main = 0xFF3BE0A0;

        float breathe = 1f;
        if (state == ST_CONNECTED) breathe = 1f + 0.022f * (float) Math.sin(phase * 1.05f);
        if (state == ST_CONNECTING) breathe = 1f + 0.035f * (float) Math.sin(phase * 2.4f);

        // 光环
        float haloR = unit * (state == ST_CONNECTING ? 0.46f : 0.42f);
        int a0 = state == ST_OFF ? 0x20 : (state == ST_CONNECTING ? 0x66 : 0x4A);
        g.reset();
        g.setShader(new RadialGradient(cx, h * 0.44f, Math.max(1f, haloR),
                new int[]{Ui.alpha(main, a0), Ui.alpha(main, a0 / 3), 0x00000000},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, h * 0.44f, haloR, g);

        // 连接中的扩散环
        if (state == ST_CONNECTING) {
            p.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < 3; i++) {
                float t = (phase * 0.34f + i * 0.333f) % 1f;
                float r = unit * (0.17f + 0.27f * t);
                p.setStrokeWidth(dp(1f));
                p.setColor(Ui.alpha(main, (int) (0x70 * (1f - t))));
                c.drawCircle(cx, h * 0.44f, r, p);
            }
        }

        // 树干
        p.setStyle(Paint.Style.STROKE);
        p.setShader(null);
        p.setShadowLayer(dp(state == ST_OFF ? 2 : 9), 0, 0,
                Ui.alpha(main, state == ST_OFF ? 0x30 : 0x70));
        branch(c, cx, base, -90f, h * 0.30f * breathe, 5, main);
        p.setShadowLayer(0, 0, 0, 0x00000000);

        // 连接中上升的光尘
        if (state == ST_CONNECTING) {
            for (int i = 0; i < 9; i++) {
                float t = (phase * 0.42f + i * 0.111f) % 1f;
                float y = base - t * h * 0.58f;
                float x = cx + (float) Math.sin(i * 1.9f + phase * 1.4f) * w * 0.17f;
                int a = (int) (0xB0 * Math.sin(Math.PI * t));
                p.setStyle(Paint.Style.FILL);
                p.setColor(Ui.alpha(main, Math.max(0, a)));
                c.drawCircle(x, y, dp(1.3f), p);
            }
        }
    }

    private void branch(Canvas c, float x, float y, float angDeg, float len, int depth, int color) {
        float sway = 0f;
        if (state != ST_OFF) {
            sway = (float) Math.sin(phase * 1.1f + depth * 0.8f) * 0.011f;
        }
        double a = Math.toRadians(angDeg + sway);
        float x2 = x + (float) Math.cos(a) * len;
        float y2 = y + (float) Math.sin(a) * len;

        p.setColor(color);
        p.setStrokeWidth(dp(depth * 0.42f + 0.55f));
        c.drawLine(x, y, x2, y2, p);

        if (depth <= 1) {
            leaves(c, x2, y2, color);
            return;
        }
        float spread = 24f + depth * 4f;
        branch(c, x2, y2, angDeg - spread, len * 0.74f, depth - 1, color);
        branch(c, x2, y2, angDeg + spread, len * 0.72f, depth - 1, color);
    }

    private void leaves(Canvas c, float x, float y, int color) {
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 4; i++) {
            float dx = (float) Math.sin(i * 2.1f + phase * 0.8f) * dp(3.3f);
            float dy = (float) Math.cos(i * 1.7f + phase * 0.6f) * dp(3.1f);
            float r = dp(0.85f + (i % 2) * 0.55f);
            int alpha = state == ST_OFF ? 0x50 : (0xA8 + (i * 18));
            p.setColor(Ui.alpha(color, Math.min(0xFF, alpha)));
            c.drawCircle(x + dx, y + dy, r, p);
        }
        p.setStyle(Paint.Style.STROKE);
    }

    private float dp(float v) {
        return Ui.dp(getContext(), v);
    }
}