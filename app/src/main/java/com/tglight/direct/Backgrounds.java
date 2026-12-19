package com.tglight.direct;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Backgrounds: procedural wallpapers, glass panels and swatches. */
public final class Backgrounds {
    private Backgrounds() {
    }

    /** Draws the decorative wallpaper for one of the built-in background ids. */
    public static class BgArt extends Drawable {
        private final BaseActivity act;
        private final String id;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        public BgArt(BaseActivity act, String id) {
            this.act = act;
            this.id = id;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.isEmpty()) {
                return;
            }
            boolean dark = act.prefs.dark;
            int[] grad = Theme.bgGradient(id);
            if (grad == null) {
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(act.C_BG);
                canvas.drawRect(b, p);
                return;
            }
            p.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    dark ? grad[2] : grad[0], dark ? grad[3] : grad[1], Shader.TileMode.CLAMP));
            canvas.drawRect(b, p);
            p.setShader(null);

            int[][] blobs = blobs(dark);
            for (int i = 0; i + 3 < blobs.length; i += 4) {
                int color = blobs[i][0];
                float x = b.left + b.width() * blobs[i][1] / 100f;
                float y = b.top + b.height() * blobs[i][2] / 100f;
                float r = Math.max(b.width(), b.height()) * blobs[i][3] / 100f;
                if (r <= 0) {
                    continue;
                }
                p.setShader(new RadialGradient(x, y, r, color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawCircle(x, y, r, p);
                p.setShader(null);
            }
            if ("bubbles".equals(id) || "doodle".equals(id)) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(act.dp(2));
                p.setColor(act.wa(dark ? 0xFFFFFFFF : 0xFF2B3949, dark ? 20 : 26));
                for (int i = 0; i < 9; i++) {
                    float f = i;
                    float cx = b.left + b.width() * (((0.11f * f) % 0.8f) + 0.1f);
                    float cy = b.top + b.height() * (((f * 0.17f) % 0.85f) + 0.08f);
                    float rw = b.width() * (((i % 4) * 0.035f) + 0.06f);
                    if ("bubbles".equals(id)) {
                        canvas.drawCircle(cx, cy, rw, p);
                    } else {
                        canvas.drawArc(new RectF(cx - rw, cy - rw * 0.6f, cx + rw, cy + rw * 0.6f),
                                20f, 220f, false, p);
                    }
                }
                p.setStyle(Paint.Style.FILL);
            }
            if ("dots".equals(id)) {
                p.setColor(act.wa(dark ? 0xFFFFFFFF : 0xFF2B3949, dark ? 22 : 24));
                int step = act.dp(26);
                float r = act.dp(1.6f);
                for (int y = b.top + step / 2; y < b.bottom; y += step) {
                    for (int x = b.left + step / 2; x < b.right; x += step) {
                        canvas.drawCircle(x, y, r, p);
                    }
                }
            }
            if ("waves".equals(id)) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(act.dp(1.6f));
                float unit = act.dp(1f);
                for (int i = 0; i < 7; i++) {
                    p.setColor(act.wa(dark ? 0xFFFFFFFF : 0xFF1C2A38, dark ? 18 : 22));
                    float base = b.top + b.height() * ((0.13f * i) + 0.12f);
                    Path path = new Path();
                    path.moveTo(b.left, base);
                    int step = Math.max(2, act.dp(6));
                    for (int x = 0; x <= b.width(); x += step) {
                        double phase = (x / unit) / 46.0 + i;
                        path.lineTo(b.left + x, (float) Math.sin(phase) * act.dp(10f) + base);
                    }
                    canvas.drawPath(path, p);
                }
                p.setStyle(Paint.Style.FILL);
            }
            if ("stars".equals(id) || "space".equals(id)) {
                long seed = 12345;
                for (int i = 0; i < 90; i++) {
                    seed = seed * 6364136223846793005L + 1442695040888963407L;
                    int px = (int) ((seed >>> 33) % 1000);
                    seed = seed * 6364136223846793005L + 1442695040888963407L;
                    int py = (int) ((seed >>> 33) % 1000);
                    float x = b.left + b.width() * px / 1000f;
                    float y = b.top + b.height() * py / 1000f;
                    float r = act.dp(((i % 4) * 0.5f) + 0.6f);
                    p.setColor(act.wa(0xFFFFFFFF, dark ? ((i % 5) * 12) + 48 : 64));
                    canvas.drawCircle(x, y, r, p);
                }
            }
            if ("grid".equals(id)) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(act.dp(0.7f));
                p.setColor(act.wa(dark ? 0xFFFFFFFF : 0xFF2B3949, dark ? 16 : 18));
                int step = act.dp(28);
                for (int x = b.left; x < b.right; x += step) {
                    canvas.drawLine(x, b.top, x, b.bottom, p);
                }
                for (int y = b.top; y < b.bottom; y += step) {
                    canvas.drawLine(b.left, y, b.right, y, p);
                }
                p.setStyle(Paint.Style.FILL);
            }
        }

        private int[][] blobs(boolean dark) {
            if ("aurora".equals(id)) {
                return new int[][]{
                        {act.wa(act.C_ACCENT, 80), 22, 15, 46},
                        {act.wa(0xFF9B6BF2, 68), 82, 30, 42},
                        {act.wa(0xFF22B8A8, 51), 55, 88, 50}};
            }
            if ("ocean".equals(id)) {
                return new int[][]{
                        {act.wa(act.C_ACCENT, 74), 25, 78, 55},
                        {act.wa(0xFF3FC3F5, 48), 85, 12, 40}};
            }
            if ("sunset".equals(id)) {
                return new int[][]{
                        {act.wa(0xFFE0834B, 80), 20, 22, 50},
                        {act.wa(0xFFE05B84, 68), 85, 78, 48}};
            }
            if ("forest".equals(id)) {
                return new int[][]{
                        {act.wa(0xFF22B8A8, 72), 30, 25, 50},
                        {act.wa(0xFF5CB85C, 46), 82, 80, 45}};
            }
            if ("paper".equals(id)) {
                return new int[][]{
                        {act.wa(0xFFD8B98A, dark ? 42 : 51), 80, 15, 45},
                        {act.wa(0xFFFFFFFF, dark ? 16 : 102), 20, 85, 50}};
            }
            if ("sakura".equals(id)) {
                return new int[][]{
                        {act.wa(0xFFF08CB0, dark ? 58 : 68), 22, 18, 46},
                        {act.wa(0xFFB48CE8, 48), 82, 80, 44}};
            }
            if ("bubbles".equals(id)) {
                return new int[][]{
                        {act.wa(0xFF3FC3F5, dark ? 58 : 48), 24, 20, 42},
                        {act.wa(0xFF7BE0C6, 42), 78, 72, 40}};
            }
            if ("clouds".equals(id)) {
                return new int[][]{
                        {act.wa(0xFFFFFFFF, dark ? 20 : 136), 26, 22, 52},
                        {act.wa(0xFFBFD8F2, dark ? 30 : 85), 76, 76, 50}};
            }
            if ("waves".equals(id)) {
                return new int[][]{{act.wa(0xFF2BA7D8, dark ? 52 : 46), 30, 78, 48}};
            }
            if ("stars".equals(id)) {
                return new int[][]{{act.wa(0xFF7FA6FF, dark ? 48 : 51), 70, 26, 46}};
            }
            if ("doodle".equals(id)) {
                return new int[][]{{act.wa(0xFFC8B48A, dark ? 34 : 64), 24, 30, 44}};
            }
            if ("neon".equals(id)) {
                return new int[][]{
                        {act.wa(0xFF9B4BFF, dark ? 86 : 68), 24, 22, 50},
                        {act.wa(0xFF2AE0E0, 62), 80, 74, 46}};
            }
            if ("space".equals(id)) {
                return new int[][]{
                        {act.wa(0xFF5B5BFF, dark ? 68 : 51), 22, 70, 52},
                        {act.wa(0xFFB24BFF, 46), 78, 22, 40}};
            }
            return new int[0][];
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }

    /** Frosted / liquid glass panel used for cards and the dock. */
    public static class GlassPanel extends Drawable {
        private final BaseActivity act;
        private final float radius;
        private final boolean liquid;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        public GlassPanel(BaseActivity act, float radiusDp, boolean liquid) {
            this.act = act;
            this.radius = act.cr(radiusDp);
            this.liquid = liquid;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) {
                return;
            }
            RectF r = new RectF(b);
            float rad = act.dp(radius);
            boolean dark = act.prefs.dark;
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(dark ? (liquid ? 0x1DFFFFFF : 0x15000000)
                    : (liquid ? 0xA6FFFFFF : 0xC4FFFFFF));
            canvas.drawRoundRect(r, rad, rad, p);
            if (liquid) {
                p.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                        dark ? 0x24FFFFFF : 0xE6FFFFFF,
                        dark ? 0x0CFFFFFF : 0x8AFFFFFF, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(act.dp(1));
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    dark ? (liquid ? 0x81000000 : 0x4DFFFFFF) : 0xFFFFFFFF,
                    dark ? 0x15000000 : 0x33FFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(r.left + act.dp(0.5f), r.top + act.dp(0.5f),
                    r.right - act.dp(0.5f), r.bottom - act.dp(0.5f)), rad, rad, p);
            p.setShader(null);
            if (liquid) {
                p.setStyle(Paint.Style.FILL);
                p.setShader(new LinearGradient(r.left, r.top, r.left, r.top + act.dp(30),
                        dark ? 0x27000000 : 0x67000000, 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(new RectF(r.left + act.dp(1.5f), r.top + act.dp(1.5f),
                        r.right - act.dp(1.5f), r.top + act.dp(30)), rad, rad, p);
                p.setShader(null);
            }
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Soft colour field behind the app when glass mode is on. */
    public static class GlassBackdrop extends Drawable {
        private final BaseActivity act;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        public GlassBackdrop(BaseActivity act) {
            this.act = act;
        }

        @Override
        public void draw(Canvas canvas) {
            int w = getBounds().width();
            int h = getBounds().height();
            if (w <= 0 || h <= 0) {
                return;
            }
            boolean dark = act.prefs.dark;
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(act.C_BG);
            canvas.drawRect(0, 0, w, h, p);
            blob(canvas, w * 0.15f, h * 0.08f, w, dark ? act.wa(act.C_ACCENT, 85) : 0x3D2AABEE);
            blob(canvas, w * 0.94f, h * 0.26f, w * 0.9f, dark ? 0x447B6CF6 : 0x338B7CFF);
            blob(canvas, w * 0.3f, h * 0.8f, w * 1.1f, dark ? 0x3A22B8A8 : 0x2A22B8A8);
            blob(canvas, w * 0.75f, h * 0.96f, w * 0.7f,
                    dark ? 0x262AABEE : act.wa(act.C_ACCENT, 26));
            if (act.prefs.liquidGlass) {
                blob(canvas, w * 0.05f, h * 0.55f, w * 0.6f, dark ? 0x2222B8A8 : 0x1866D6C8);
            }
        }

        private void blob(Canvas canvas, float x, float y, float r, int color) {
            p.setShader(new RadialGradient(x, y, Math.max(1f, r), color, color & 0x00FFFFFF,
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, r, p);
            p.setShader(null);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Small preview of one wallpaper used by the background picker. */
    public static class Swatch extends Drawable {
        private final BaseActivity act;
        private final String id;
        private final boolean ring;

        public Swatch(BaseActivity act, String id, boolean ring) {
            this.act = act;
            this.id = id;
            this.ring = ring;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float min = Math.min(b.width(), b.height()) / 2f;
            float cx = b.centerX();
            float cy = b.centerY();
            Path clip = new Path();
            clip.addCircle(cx, cy, min - (ring ? act.dp(3) : 0), Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(clip);
            BgArt art = new BgArt(act, id);
            art.setBounds(b);
            art.draw(canvas);
            canvas.restoreToCount(save);
            if (ring) {
                Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
                s.setStyle(Paint.Style.STROKE);
                s.setStrokeWidth(act.dp(2.5f));
                s.setColor(act.C_ACCENT);
                canvas.drawCircle(cx, cy, min - act.dp(1.4f), s);
            }
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }
}
