package com.tglight.direct;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.text.Spanned;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shared theme, small view builders and image loading. Everything is built in
 * code so the app ships without layout XML or third-party libraries.
 */
public abstract class BaseActivity extends Activity {
    public Prefs prefs;
    public float density;
    public final Handler ui = new Handler(Looper.getMainLooper());
    public final ExecutorService pool = Executors.newFixedThreadPool(4);

    public int C_BG;
    public int C_CARD;
    public int C_CARD2;
    public int C_TEXT;
    public int C_SUB;
    public int C_HINT;
    public int C_ACCENT;
    public int C_ACCENT2;
    public int C_LINE;
    public int C_DOCK;
    public int C_SWITCH_OFF;

    public LruCache<String, Bitmap> imgCache = new LruCache<String, Bitmap>(16384) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount() / 1024;
        }
    };

    /** Recreates the bitmap cache with the size the user picked. */
    public void resetImageCache(int megabytes) {
        int kb = Math.max(1, megabytes) * 1024;
        int limit = (int) (Runtime.getRuntime().maxMemory() / 1024) / 6;
        imgCache = new LruCache<String, Bitmap>(Math.max(kb, Math.min(kb * 2, limit))) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value == null ? 0 : value.getByteCount() / 1024;
            }
        };
    }

    public final ViewOutlineProvider OVAL = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            outline.setOval(0, 0, view.getWidth(), view.getHeight());
        }
    };

    // ------------------------------------------------------------- metrics

    public int dp(float v) {
        return (int) (v * density + 0.5f);
    }

    public float cr(float v) {
        return Math.max(3f, v * prefs.crScale);
    }

    /** Replaces the alpha channel of a colour. */
    public int wa(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    public int animDur() {
        return prefs.animSpeedIdx == 0 ? 340 : prefs.animSpeedIdx == 2 ? 150 : 240;
    }

    public int dockFillAlpha() {
        int i = prefs.dockGlassIdx;
        if (i == 0) {
            return prefs.dark ? 74 : 138;
        }
        if (i == 2) {
            return prefs.dark ? 224 : 242;
        }
        return prefs.dark ? 166 : 216;
    }

    public void applyColors() {
        if (prefs.dark) {
            C_BG = 0xFF0E1621;
            C_CARD = 0xFF17212B;
            C_CARD2 = 0xFF212D3A;
            C_TEXT = 0xFFEFF5FA;
            C_SUB = 0xFF8698A8;
            C_HINT = 0xFF5D707F;
            C_ACCENT = 0xFF2AABEE;
            C_ACCENT2 = 0xFF1C7FD0;
            C_LINE = 0xFF22303C;
            C_DOCK = 0xFF101B26;
            C_SWITCH_OFF = 0xFF3A4855;
        } else {
            C_BG = 0xFFEDF1F5;
            C_CARD = 0xFFFFFFFF;
            C_CARD2 = 0xFFF2F6FA;
            C_TEXT = 0xFF0F1720;
            C_SUB = 0xFF6B7B8A;
            C_HINT = 0xFF97A6B3;
            C_ACCENT = 0xFF2E8FE6;
            C_ACCENT2 = 0xFF1F6FC0;
            C_LINE = 0xFFE4EBF1;
            C_DOCK = 0xFFFFFFFF;
            C_SWITCH_OFF = 0xFFCBD5DE;
        }
        int[] pair = Theme.accentPair(prefs.accentIdx);
        if (pair != null) {
            C_ACCENT = pair[0];
            C_ACCENT2 = pair[1];
        }
        if (glassOn() && !prefs.dark) {
            C_SUB = 0xFF4B4F52;
            C_HINT = 0xFF6E7377;
        }
    }

    public boolean glassOn() {
        return prefs.liquidGlass || prefs.frosted;
    }

    // ------------------------------------------------------------- shapes

    public GradientDrawable bg(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(cr(radius)));
        return d;
    }

    public GradientDrawable grad(int c1, int c2, float radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        d.setCornerRadius(dp(cr(radius)));
        return d;
    }

    public GradientDrawable strokeBg(int color, float radius, int stroke) {
        GradientDrawable d = bg(color, radius);
        d.setStroke(dp(1f), stroke);
        return d;
    }

    public android.graphics.drawable.Drawable panel(float radius) {
        return glassOn() ? new Backgrounds.GlassPanel(this, radius, prefs.liquidGlass)
                : strokeBg(C_CARD, radius, C_LINE);
    }

    public android.graphics.drawable.Drawable bgOrGlass(int color, float radius) {
        return glassOn() ? new Backgrounds.GlassPanel(this, radius, prefs.liquidGlass) : bg(color, radius);
    }

    // ---------------------------------------------------------- primitives

    public TextView tv(String text, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return t;
    }

    public Spanned fromHtml(String html) {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                return Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY);
            }
            return Html.fromHtml(html);
        } catch (Throwable ignored) {
            return Html.fromHtml(html.replace("<", "&lt;").replace(">", "&gt;"));
        }
    }

    public void toast(String text) {
        try {
            Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    public void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && getCurrentFocus() != null) {
                imm.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    public int initialColor(String s) {
        int[] colors = Theme.avatarColors();
        return colors[((s == null ? 0 : s.hashCode()) & Integer.MAX_VALUE) % colors.length];
    }

    public String initial(String s) {
        if (s == null || s.trim().isEmpty()) {
            return "T";
        }
        return s.trim().substring(0, 1).toUpperCase(Locale.US);
    }

    // ------------------------------------------------------------ builders

    public LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public LinearLayout.LayoutParams lpTop(int dpTop) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(dpTop);
        return p;
    }

    public LinearLayout card() {
        LinearLayout l = vbox();
        l.setBackground(panel(20f));
        l.setPadding(dp(16), dp(16), dp(16), dp(16));
        if (prefs.cardShadow && !glassOn() && Build.VERSION.SDK_INT >= 21) {
            try {
                l.setElevation(dp(2));
            } catch (Throwable ignored) {
            }
        }
        return l;
    }

    public LinearLayout groupCard() {
        LinearLayout l = vbox();
        l.setBackground(panel(20f));
        if (prefs.cardShadow && !glassOn() && Build.VERSION.SDK_INT >= 21) {
            try {
                l.setElevation(dp(2));
            } catch (Throwable ignored) {
            }
        }
        l.setPadding(dp(4), dp(2), dp(4), dp(2));
        return l;
    }

    public View divider() {
        View v = new View(this);
        if (!prefs.showDividers) {
            v.setLayoutParams(new LinearLayout.LayoutParams(-1, 0));
            return v;
        }
        v.setBackgroundColor(C_LINE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.6f)));
        p.leftMargin = dp(14);
        p.rightMargin = dp(4);
        v.setLayoutParams(p);
        return v;
    }

    public TextView sectionTitle(String text) {
        TextView t = tv(text, 12f, C_SUB, true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(20);
        p.bottomMargin = dp(9);
        p.leftMargin = dp(3);
        t.setLayoutParams(p);
        t.setLetterSpacing(0.05f);
        return t;
    }

    public TextView pillButton(String text, int fill, int textColor) {
        TextView t = tv(text, 12.5f, textColor, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(bg(fill, 11f));
        t.setPadding(dp(14), dp(9), dp(14), dp(9));
        return t;
    }

    public View glyph(int kind, int color, int sizeDp) {
        Glyph g = new Glyph(this, kind, color);
        g.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return g;
    }

    public View actionRow(String title, String sub, final Runnable action) {
        LinearLayout row = hbox();
        int v = prefs.compactRows ? 9 : 13;
        row.setPadding(dp(12), dp(v), dp(12), dp(v));
        LinearLayout texts = vbox();
        texts.addView(tv(title, 14.5f, C_TEXT, false));
        if (sub != null) {
            TextView s = tv(sub, 11f, C_SUB, false);
            s.setPadding(0, dp(3), 0, 0);
            texts.addView(s);
        }
        row.addView(texts, lp(0, -2, 1f));
        row.addView(glyph(9, C_HINT, 17));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        return row;
    }

    /**
     * Boolean setting row. Writes {@code key} and then either runs {@code after}
     * or reloads the settings and rebuilds the screen.
     */
    public View boolRow(String title, String sub, final boolean value, final String key,
                        final Runnable after) {
        LinearLayout row = hbox();
        int v = prefs.compactRows ? 8 : 11;
        row.setPadding(dp(12), dp(v), dp(10), dp(v));
        LinearLayout texts = vbox();
        texts.addView(tv(title, 14.5f, C_TEXT, false));
        if (sub != null && !sub.isEmpty()) {
            TextView s = tv(sub, 11f, C_SUB, false);
            s.setPadding(0, dp(3), 0, 0);
            texts.addView(s);
        }
        row.addView(texts, lp(0, -2, 1f));
        Toggle toggle = new Toggle(this, value, C_ACCENT, C_SWITCH_OFF);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(46), dp(26));
        tp.leftMargin = dp(10);
        toggle.setLayoutParams(tp);
        row.addView(toggle);
        View.OnClickListener click = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.sp.edit().putBoolean(key, !value).apply();
                if (after != null) {
                    after.run();
                } else {
                    prefs.load();
                    rebuild();
                }
            }
        };
        toggle.setOnClickListener(click);
        row.setOnClickListener(click);
        return row;
    }

    public interface Seg {
        void pick(int index);
    }

    public LinearLayout segmented(String[] labels, int selected, final Seg seg) {
        LinearLayout row = hbox();
        row.setPadding(0, dp(10), 0, 0);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean on = i == selected;
            TextView t = tv(labels[i], 12f, on ? 0xFFFFFFFF : C_SUB, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(on ? grad(C_ACCENT, C_ACCENT2, 10f) : bgOrGlass(C_CARD2, 10f));
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    seg.pick(idx);
                }
            });
            LinearLayout.LayoutParams p = lp(0, dp(36), 1f);
            p.rightMargin = i < labels.length - 1 ? dp(7) : 0;
            row.addView(t, p);
        }
        return row;
    }

    public View segRow(String title, String[] labels, int selected, Seg seg) {
        LinearLayout l = vbox();
        l.setPadding(dp(12), dp(12), dp(12), dp(13));
        l.addView(tv(title, 14.5f, C_TEXT, false));
        l.addView(segmented(labels, selected, seg));
        return l;
    }

    public View avatar(String url, String title, int sizePx) {
        FrameLayout frame = new FrameLayout(this);
        TextView letter = new TextView(this);
        letter.setText(initial(title));
        letter.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sizePx / density / 2.7f);
        letter.setTextColor(0xFFFFFFFF);
        letter.setTypeface(Typeface.DEFAULT_BOLD);
        letter.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(initialColor(title == null ? "T" : title));
        letter.setBackground(circle);
        frame.addView(letter, new FrameLayout.LayoutParams(sizePx, sizePx));
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setClipToOutline(true);
        img.setOutlineProvider(OVAL);
        img.setVisibility(View.GONE);
        frame.addView(img, new FrameLayout.LayoutParams(sizePx, sizePx));
        if ("logo".equals(url)) {
            Bitmap bmp = LogoData.get(this);
            if (bmp != null) {
                img.setImageBitmap(bmp);
                img.setVisibility(View.VISIBLE);
                letter.setVisibility(View.GONE);
            }
        } else if (prefs.showAvatar && url != null && !url.isEmpty()) {
            loadImg(url, img);
        }
        return frame;
    }

    public ScrollView scroller(LinearLayout content) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(0);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setClipToPadding(false);
        sv.setVerticalScrollBarEnabled(prefs.scrollbar);
        sv.addView(content, new FrameLayout.LayoutParams(-1, -2));
        onScrollerCreated(sv);
        return sv;
    }

    /** Hook for the activity to track the active scroller. */
    protected void onScrollerCreated(ScrollView sv) {
    }

    // -------------------------------------------------------------- images

    public void loadImg(final String url, final ImageView target) {
        if (url == null || url.isEmpty()) {
            return;
        }
        try {
            Bitmap cached = imgCache.get(url);
            if (cached != null) {
                target.setImageBitmap(cached);
                target.setVisibility(View.VISIBLE);
                return;
            }
            target.setTag(url);
            pool.submit(new Runnable() {
                @Override
                public void run() {
                    final Bitmap bmp = download(url);
                    if (bmp == null) {
                        return;
                    }
                    imgCache.put(url, bmp);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                if (url.equals(target.getTag())) {
                                    target.setImageBitmap(bmp);
                                    target.setVisibility(View.VISIBLE);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** Downloads and downsizes an image; null on any failure. */
    public Bitmap download(String url) {
        HttpURLConnection c = null;
        try {
            c = Net.open(url);
            c.setConnectTimeout(12000);
            c.setReadTimeout(18000);
            if (c.getResponseCode() >= 400) {
                return null;
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            in.close();
            byte[] data = out.toByteArray();
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, probe);
            int sample = 1;
            while (Math.max(probe.outWidth, probe.outHeight) / sample > 1080) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** Re-renders the current screen. */
    public abstract void rebuild();
}
