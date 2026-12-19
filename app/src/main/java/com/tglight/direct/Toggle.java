package com.tglight.direct;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Pill switch used by every boolean setting. */
public class Toggle extends View {
    public boolean on;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent;
    private final int offColor;

    public Toggle(Context ctx, boolean on, int accent, int offColor) {
        super(ctx);
        this.on = on;
        this.accent = accent;
        this.offColor = offColor;
        float d = ctx.getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        setContentDescription(on ? "已开启" : "已关闭");
        setMeasuredDimension((int) (46 * d + 0.5f), (int) (26 * d + 0.5f));
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        float d = getResources().getDisplayMetrics().density;
        setMeasuredDimension((int) (46 * d + 0.5f), (int) (26 * d + 0.5f));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) {
            performClick();
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float r = h / 2f;
        p.clearShadowLayer();
        p.setColor(on ? accent : offColor);
        canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, p);
        p.setColor(0xFFFFFFFF);
        p.setShadowLayer(2f, 0f, 1f, 0x33000000);
        canvas.drawCircle(on ? w - r : r, r, r - 2.5f, p);
        p.clearShadowLayer();
    }
}
