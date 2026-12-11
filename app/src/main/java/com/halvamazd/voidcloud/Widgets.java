package com.halvamazd.voidcloud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** 几个小部件：卡片辉光、信号格、脉冲圆点。 */
public final class Widgets {

    private Widgets() {
    }

    /** 卡片顶部的柔和辉光。 */
    public static class Glow extends View {
        private final int color;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Glow(Context c, int color) {
            super(c);
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            p.setShader(new RadialGradient(w / 2f, h * 0.12f, Math.max(w, h) * 0.72f,
                    new int[]{Ui.alpha(color, 0x3D), Ui.alpha(color, 0x10), 0x00000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);
        }
    }

    /** 四格信号。level 0~4。 */
    public static class SignalBars extends View {
        private int level = 0;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        public SignalBars(Context c) {
            super(c);
        }

        public void setLevel(int l) {
            level = Math.max(0, Math.min(4, l));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float gap = Ui.dp(getContext(), 2.4f);
            float bw = Math.max(Ui.dp(getContext(), 2.2f), (w - gap * 3f) / 4f);
            float x = (w - (bw * 4 + gap * 3)) / 2f;
            int[] hs = {32, 52, 76, 100};
            for (int i = 0; i < 4; i++) {
                float bh = h * hs[i] / 100f;
                int color;
                if (level == 4) color = Ui.JADE;
                else if (level == 3) color = i < 3 ? Ui.JADE : Ui.alpha(Ui.DIM, 0x66);
                else if (level == 2) color = i < 2 ? Ui.GOLD : Ui.alpha(Ui.DIM, 0x66);
                else if (level == 1) color = i < 1 ? Ui.DANGER : Ui.alpha(Ui.DIM, 0x66);
                else color = Ui.alpha(Ui.DIM, 0x66);
                p.setColor(color);
                float top = h - bh;
                cv.drawRoundRect(x + i * (bw + gap), top, x + i * (bw + gap) + bw, h,
                        bw / 2f, bw / 2f, p);
            }
        }
    }

    /** 会呼吸的状态圆点。 */
    public static class PulseDot extends View {
        private int color;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float phase = 0f;
        private boolean run = false;

        public PulseDot(Context c, int color) {
            super(c);
            this.color = color;
        }

        public void setColor(int c) {
            color = c;
            invalidate();
        }

        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (!run) return;
                phase += 0.03f;
                invalidate();
                postOnAnimation(this);
            }
        };

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            run = true;
            postOnAnimation(tick);
        }

        @Override
        protected void onDetachedFromWindow() {
            run = false;
            removeCallbacks(tick);
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) / 2f;
            float k = 0.72f + 0.28f * (float) Math.sin(phase);

            p.setShader(new RadialGradient(cx, cy, r * 1.9f,
                    new int[]{Ui.alpha(color, (int) (0x66 * k)), 0x00000000},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, r * 1.9f, p);
            p.setShader(null);
            p.setColor(color);
            cv.drawCircle(cx, cy, r * 0.62f, p);
        }
    }
}