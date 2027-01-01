package com.halvamazd.voidcloud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** 24 栅格手绘图标，避免依赖矢量资源，线条风格与设计稿一致。 */
public class IconView extends View {

    public static final int MENU = 0;
    public static final int REFRESH = 1;
    public static final int HOME = 2;
    public static final int NODE = 3;
    public static final int LOG = 4;
    public static final int USER = 5;
    public static final int SCAN = 6;
    public static final int LOCK = 7;
    public static final int CHEV = 8;
    public static final int BACK = 9;
    public static final int X = 10;
    public static final int PLUS = 11;
    public static final int LINK = 12;
    public static final int INFO = 13;
    public static final int UPLOAD = 14;
    public static final int SHARE = 15;
    public static final int TRASH = 16;

    private int type;
    private int color;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    public IconView(Context c, int type, int color) {
        super(c);
        this.type = type;
        this.color = color;
    }

    public void setColor(int c) {
        color = c;
        invalidate();
    }

    public void setType(int t) {
        type = t;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h) / 24f;
        cv.save();
        cv.translate((w - 24f * s) / 2f, (h - 24f * s) / 2f);
        cv.scale(s, s);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.9f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setShader(null);
        drawIcon(cv);
        cv.restore();
    }

    private void drawIcon(Canvas c) {
        switch (type) {
            case MENU:
                c.drawLine(4, 7, 20, 7, p);
                c.drawLine(4, 12, 20, 12, p);
                c.drawLine(4, 17, 14, 17, p);
                break;
            case REFRESH:
                rect.set(4, 4, 20, 20);
                c.drawArc(rect, -50, 300, false, p);
                c.drawLine(15.4f, 3.2f, 20.2f, 4.4f, p);
                c.drawLine(20.2f, 4.4f, 19f, 9.2f, p);
                break;
            case HOME:
                path.reset();
                path.moveTo(4, 11);
                path.lineTo(12, 4);
                path.lineTo(20, 11);
                path.lineTo(20, 20);
                path.lineTo(4, 20);
                path.close();
                c.drawPath(path, p);
                c.drawLine(10, 20, 10, 14.5f, p);
                c.drawLine(10, 14.5f, 14, 14.5f, p);
                c.drawLine(14, 14.5f, 14, 20, p);
                break;
            case NODE:
                c.drawCircle(12, 12, 3.2f, p);
                c.drawLine(12, 8.8f, 12, 4.6f, p);
                c.drawLine(9.4f, 13.6f, 5.8f, 17.2f, p);
                c.drawLine(14.6f, 13.6f, 18.2f, 17.2f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 3.6f, 1.3f, p);
                c.drawCircle(5, 18, 1.3f, p);
                c.drawCircle(19, 18, 1.3f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case LOG:
                rect.set(5, 4, 19, 20);
                c.drawRoundRect(rect, 2.4f, 2.4f, p);
                c.drawLine(8.4f, 9, 15.6f, 9, p);
                c.drawLine(8.4f, 13, 15.6f, 13, p);
                c.drawLine(8.4f, 17, 13, 17, p);
                break;
            case USER:
                c.drawCircle(12, 9, 3.6f, p);
                rect.set(5, 13.4f, 19, 25.4f);
                c.drawArc(rect, 190, 160, false, p);
                break;
            case SCAN:
                rect.set(4, 4, 20, 20);
                c.drawArc(rect, -60, 285, false, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(16.6f, 17.6f, 1.7f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case LOCK:
                rect.set(7, 11, 17, 20);
                c.drawRoundRect(rect, 2.2f, 2.2f, p);
                rect.set(9, 5.6f, 15, 13);
                c.drawArc(rect, 180, 180, false, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 15.4f, 1.2f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case CHEV:
                c.drawLine(9.4f, 6, 15.4f, 12, p);
                c.drawLine(15.4f, 12, 9.4f, 18, p);
                break;
            case BACK:
                c.drawLine(14.6f, 6, 8.6f, 12, p);
                c.drawLine(8.6f, 12, 14.6f, 18, p);
                break;
            case X:
                c.drawLine(7, 7, 17, 17, p);
                c.drawLine(17, 7, 7, 17, p);
                break;
            case PLUS:
                c.drawLine(12, 5, 12, 19, p);
                c.drawLine(5, 12, 19, 12, p);
                break;
            case LINK:
                rect.set(3, 9.5f, 12, 18.5f);
                c.drawArc(rect, 40, 280, false, p);
                rect.set(12, 5.5f, 21, 14.5f);
                c.drawArc(rect, 220, 280, false, p);
                c.drawLine(9, 15, 15, 9, p);
                break;
            case INFO:
                c.drawCircle(12, 12, 8.4f, p);
                c.drawLine(12, 11, 12, 16.4f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 7.8f, 1.1f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case UPLOAD:
                c.drawLine(12, 19, 12, 5.6f, p);
                c.drawLine(7.2f, 10.4f, 12, 5.6f, p);
                c.drawLine(16.8f, 10.4f, 12, 5.6f, p);
                c.drawLine(4.6f, 20, 19.4f, 20, p);
                break;
            case SHARE:
                c.drawCircle(17.4f, 5.6f, 2.6f, p);
                c.drawCircle(6.4f, 12, 2.6f, p);
                c.drawCircle(17.4f, 18.4f, 2.6f, p);
                c.drawLine(8.6f, 10.8f, 15.2f, 6.8f, p);
                c.drawLine(8.6f, 13.2f, 15.2f, 17.2f, p);
                break;
            case TRASH:
                c.drawLine(4.6f, 6.6f, 19.4f, 6.6f, p);
                c.drawLine(9.4f, 6.6f, 9.4f, 4.4f, p);
                c.drawLine(14.6f, 6.6f, 14.6f, 4.4f, p);
                c.drawLine(9.4f, 4.4f, 14.6f, 4.4f, p);
                c.drawLine(6.4f, 6.6f, 7.4f, 19.6f, p);
                c.drawLine(17.6f, 6.6f, 16.6f, 19.6f, p);
                c.drawLine(7.4f, 19.6f, 16.6f, 19.6f, p);
                break;
            default:
                break;
        }
    }
}