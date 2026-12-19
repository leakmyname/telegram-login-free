package com.tglight.direct;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Line icons drawn by hand so the app stays free of image assets.
 * kinds: 0 chat, 1 person, 2 settings, 3 search, 4 eye, 5 refresh, 6 close,
 * 7 back, 8 star, 9 chevron, 10 paper plane, 11 document, 12 play.
 */
public class Glyph extends View {
    public int kind;
    public int color;
    public boolean filled;

    public Glyph(Context ctx, int kind, int color) {
        super(ctx);
        this.kind = kind;
        this.color = color;
        setWillNotDraw(false);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int size = MeasureSpec.getSize(wSpec);
        if (size <= 0) {
            size = (int) (24 * getResources().getDisplayMetrics().density + 0.5f);
        }
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float s = getWidth() / 24f;
        canvas.save();
        canvas.scale(s, s);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(color);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.9f);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(color);
        fill.setStyle(Paint.Style.FILL);
        switch (kind) {
            case 0:
                canvas.drawRoundRect(new RectF(2.6f, 3.6f, 21.4f, 16.4f), 4.6f, 4.6f, stroke);
                Path tail = new Path();
                tail.moveTo(7.2f, 16.4f);
                tail.lineTo(7.2f, 20.6f);
                tail.lineTo(12.4f, 16.4f);
                canvas.drawPath(tail, stroke);
                canvas.drawCircle(8.2f, 10f, 1.25f, fill);
                canvas.drawCircle(12f, 10f, 1.25f, fill);
                canvas.drawCircle(15.8f, 10f, 1.25f, fill);
                break;
            case 1:
                canvas.drawCircle(12f, 8.1f, 3.7f, stroke);
                canvas.drawArc(new RectF(4.4f, 14.2f, 19.6f, 26f), 180f, 180f, false, stroke);
                break;
            case 2: {
                Paint gear = new Paint(Paint.ANTI_ALIAS_FLAG);
                gear.setColor(color);
                gear.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 8; i++) {
                    canvas.save();
                    canvas.rotate(i * 45f, 12f, 12f);
                    canvas.drawRoundRect(new RectF(10.35f, 2.2f, 13.65f, 6f), 1.2f, 1.2f, gear);
                    canvas.restore();
                }
                stroke.setStrokeWidth(2.2f);
                canvas.drawCircle(12f, 12f, 7f, stroke);
                canvas.drawCircle(12f, 12f, 2.9f, stroke);
                break;
            }
            case 3:
                canvas.drawCircle(10.8f, 10.8f, 6.2f, stroke);
                canvas.drawLine(15.4f, 15.4f, 20.2f, 20.2f, stroke);
                break;
            case 4: {
                Path eye = new Path();
                eye.addOval(new RectF(2.6f, 7.2f, 21.4f, 16.8f), Path.Direction.CW);
                canvas.drawPath(eye, stroke);
                canvas.drawCircle(12f, 12f, 2.4f, fill);
                break;
            }
            case 5:
                canvas.drawArc(new RectF(4f, 4f, 20f, 20f), 40f, 260f, false, stroke);
                Path arrow = new Path();
                arrow.moveTo(17.4f, 2.4f);
                arrow.lineTo(21.4f, 6.2f);
                arrow.lineTo(16.2f, 8.2f);
                canvas.drawPath(arrow, fill);
                break;
            case 6:
                canvas.drawLine(6.6f, 6.6f, 17.4f, 17.4f, stroke);
                canvas.drawLine(17.4f, 6.6f, 6.6f, 17.4f, stroke);
                break;
            case 7: {
                Path back = new Path();
                back.moveTo(14.6f, 4.8f);
                back.lineTo(8.4f, 12f);
                back.lineTo(14.6f, 19.2f);
                canvas.drawPath(back, stroke);
                break;
            }
            case 9: {
                Path next = new Path();
                next.moveTo(9.4f, 4.8f);
                next.lineTo(15.6f, 12f);
                next.lineTo(9.4f, 19.2f);
                canvas.drawPath(next, stroke);
                break;
            }
            case 10: {
                Path plane = new Path();
                plane.moveTo(3f, 11.4f);
                plane.lineTo(21f, 3.4f);
                plane.lineTo(15.6f, 20.6f);
                plane.lineTo(11.6f, 13.6f);
                plane.close();
                canvas.drawPath(plane, fill);
                Path fold = new Path();
                fold.moveTo(11.6f, 13.6f);
                fold.lineTo(21f, 3.4f);
                Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
                light.setColor(0x66000000);
                light.setStyle(Paint.Style.FILL);
                canvas.drawPath(fold, light);
                break;
            }
            case 11: {
                Path doc = new Path();
                doc.moveTo(6.2f, 2.8f);
                doc.lineTo(14f, 2.8f);
                doc.lineTo(18f, 6.9f);
                doc.lineTo(18f, 21.2f);
                doc.lineTo(6.2f, 21.2f);
                doc.close();
                canvas.drawPath(doc, stroke);
                Path corner = new Path();
                corner.moveTo(14f, 2.8f);
                corner.lineTo(14f, 6.9f);
                corner.lineTo(18f, 6.9f);
                canvas.drawPath(corner, stroke);
                canvas.drawLine(8.8f, 12.2f, 15.4f, 12.2f, stroke);
                canvas.drawLine(8.8f, 16.2f, 15.4f, 16.2f, stroke);
                break;
            }
            case 12: {
                Path play = new Path();
                play.moveTo(8.6f, 5.4f);
                play.lineTo(19.2f, 12f);
                play.lineTo(8.6f, 18.6f);
                play.close();
                canvas.drawPath(play, fill);
                break;
            }
            case 8: {
                Path star = new Path();
                for (int i = 0; i < 10; i++) {
                    double a = (i * Math.PI / 5.0) - Math.PI / 2;
                    double r = i % 2 == 0 ? 8.6 : 3.8;
                    float x = (float) (Math.cos(a) * r + 12.0);
                    float y = (float) (Math.sin(a) * r + 12.0);
                    if (i == 0) {
                        star.moveTo(x, y);
                    } else {
                        star.lineTo(x, y);
                    }
                }
                star.close();
                canvas.drawPath(star, filled ? fill : stroke);
                break;
            }
            default:
                break;
        }
        canvas.restore();
    }
}
