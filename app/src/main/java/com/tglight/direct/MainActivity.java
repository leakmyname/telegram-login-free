package com.tglight.direct;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.Proxy;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends BaseActivity {
    static final int PAGE_SIZE = 50;
    static final int REQ_BG = 1001;
    static final int SPLASH_MS = 5000;

    /** Lets other entry points (deep links, tests) skip the splash screen. */
    public static boolean skipSplash;

    // navigation
    String screen = "chat";
    String lastScreen = "";
    FrameLayout root;
    ScrollView curScroller;

    // search state
    int sState;
    Channel sCh;
    ArrayList<Msg> sMsgs = new ArrayList<>();
    String sErr = "";
    String query = "";
    EditText searchBox;
    LinearLayout resultBox;

    // channel state
    Channel cur;
    String curUser = "";
    ArrayList<Msg> msgs = new ArrayList<>();
    boolean chLoading;
    boolean moreLoading;
    long olderId;
    boolean curLocal;

    // library state
    LocalStore store;
    ArrayList<Channel> libChans = new ArrayList<>();
    boolean libLoaded;
    boolean libLoading;
    boolean libSyncing;

    // downloads
    final ArrayList<Dl> dls = new ArrayList<>();
    long lastDlPost;

    String lastCrash;
    View splashView;
    boolean splashOver;

    /** Deep link waiting for the first frame, e.g. https://t.me/Enkelte_notif/819. */
    String pendingLink;
    /** Post id to scroll to once the channel is open. */
    long focusId;
    /** Suppresses auto-load while the app is scrolling to a focused post. */
    boolean focusHold;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        installCrashHandler();
        density = getResources().getDisplayMetrics().density;
        prefs = new Prefs(this);
        store = new LocalStore(this);
        resetImageCache(prefs.cacheIdx == 0 ? 24 : prefs.cacheIdx == 1 ? 48 : 96);
        applyColors();
        try {
            getWindow().setBackgroundDrawable(new ColorDrawable(C_BG));
        } catch (Throwable ignored) {
        }
        root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);
        setContentView(root);
        if (prefs.startScreenIdx == 1) {
            screen = "mine";
        } else if (prefs.startScreenIdx == 2) {
            screen = "settings";
        }
        applySecure();
        syncNetConfig();
        rebuild();
        if (prefs.splashOn && !skipSplash) {
            showSplash();
        }
        if (lastCrash != null) {
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    showCrashDialog(lastCrash);
                }
            }, 600L);
        }
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        Uri data = intent.getData();
        if (data == null) {
            return;
        }
        String link = data.toString();
        intent.setData(null);
        if (TgParser.isPrivateLink(link)) {
            toast("这是私密链接，需要登录 Telegram 才能查看");
            return;
        }
        String[] ref = TgParser.parseInput(link);
        if (ref == null) {
            toast("这个链接不是公开频道");
            return;
        }
        openLink(ref[0], ref[1]);
    }

    /** Runs once the first frame has been laid out, so deep links can open a channel. */
    private void flushPendingLink() {
        if (pendingLink == null) {
            return;
        }
        if (root == null || root.getWidth() == 0) {
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    flushPendingLink();
                }
            }, 120L);
            return;
        }
        String link = pendingLink;
        pendingLink = null;
        String[] parts = link.split("/");
        openLink(parts[0], parts.length > 1 ? parts[1] : "");
    }

    /** Opens a channel, optionally scrolled to one post. */
    public void openLink(final String user, final String msgId) {
        long parsed;
        try {
            parsed = msgId == null || msgId.isEmpty() ? 0 : Long.parseLong(msgId);
        } catch (Throwable ignored) {
            parsed = 0;
        }
        final long id = parsed;
        if (root == null || root.getWidth() == 0) {
            pendingLink = user + "/" + id;
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    flushPendingLink();
                }
            }, 150L);
            return;
        }
        focusId = id;
        if (store.has(user)) {
            openLibChannel(user);
        } else {
            openChannel(user, null, null);
        }
    }

    // ------------------------------------------------------------ lifecycle

    void applySecure() {
        try {
            if (prefs.secureScreen) {
                getWindow().addFlags(0x00002000);
            } else {
                getWindow().clearFlags(0x00002000);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Pushes proxy and timeout settings to the network layer. */
    void syncNetConfig() {
        Net.configure(activeProxy(), prefs.timeoutSec);
    }

    @Override
    public void onBackPressed() {
        if (prefs.backToTop && "chat".equals(screen) && curScroller != null
                && curScroller.getScrollY() > dp(80)) {
            curScroller.smoothScrollTo(0, 0);
        } else if ("downloads".equals(screen) || "personalize".equals(screen)) {
            screen = "settings";
            rebuild();
        } else if ("channel".equals(screen)) {
            screen = "chat";
            rebuild();
        } else if ("chat".equals(screen)) {
            super.onBackPressed();
        } else {
            screen = "chat";
            rebuild();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_BG || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        try {
            InputStream in = getContentResolver().openInputStream(data.getData());
            if (in == null) {
                toast("读取图片失败");
                return;
            }
            File file = new File(getFilesDir(), "bg_custom.jpg");
            FileOutputStream out = new FileOutputStream(file);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.close();
            in.close();
            prefs.bgImg = file.getAbsolutePath();
            prefs.sp.edit().putString("bgimg", prefs.bgImg).apply();
            toast("背景已更新");
            rebuild();
        } catch (Throwable th) {
            toast("设置背景失败：" + th.getMessage());
        }
    }

    // ---------------------------------------------------------------- crash

    void installCrashHandler() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable th) {
                try {
                    StringWriter sw = new StringWriter();
                    th.printStackTrace(new PrintWriter(sw));
                    FileOutputStream out = new FileOutputStream(new File(getFilesDir(), "last_crash.txt"));
                    out.write(("[" + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                            .format(new Date()) + "]\n" + sw).getBytes("UTF-8"));
                    out.close();
                } catch (Throwable ignored) {
                }
                if (prev != null) {
                    prev.uncaughtException(thread, th);
                }
            }
        });
        try {
            File file = new File(getFilesDir(), "last_crash.txt");
            if (file.exists() && file.length() > 0) {
                byte[] buf = new byte[(int) Math.min(file.length(), 200000)];
                java.io.FileInputStream in = new java.io.FileInputStream(file);
                int read = in.read(buf);
                in.close();
                lastCrash = new String(buf, 0, Math.max(0, read), "UTF-8");
                file.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    void showCrashDialog(final String log) {
        try {
            TextView tv = tv(log, 10f, prefs.dark ? 0xFFE8EEF4 : 0xFF17202A, false);
            tv.setTypeface(android.graphics.Typeface.MONOSPACE);
            tv.setPadding(dp(16), dp(12), dp(16), dp(12));
            ScrollView sv = new ScrollView(this);
            sv.addView(tv);
            new AlertDialog.Builder(this).setTitle("上次运行出现了异常").setView(sv)
                    .setPositiveButton("复制日志", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            try {
                                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                                        .setPrimaryClip(ClipData.newPlainText("crash", log));
                                toast("已复制，可直接发给开发者");
                            } catch (Throwable ignored) {
                            }
                        }
                    })
                    .setNegativeButton("关闭", null).show();
        } catch (Throwable ignored) {
        }
    }

    // --------------------------------------------------------------- render

    @Override
    protected void onScrollerCreated(ScrollView sv) {
        curScroller = sv;
    }

    @Override
    public void rebuild() {
        try {
            rebuildInner();
        } catch (Throwable th) {
            showFallback(th);
        }
    }

    private void rebuildInner() {
        applyColors();
        if (!"channel".equals(screen)) {
            focusId = 0;
            focusHold = false;
        }
        try {
            getWindow().setStatusBarColor(C_BG);
            getWindow().setNavigationBarColor(C_DOCK);
            if (Build.VERSION.SDK_INT >= 23) {
                View decor = getWindow().getDecorView();
                int flags = decor.getSystemUiVisibility();
                decor.setSystemUiVisibility(prefs.dark ? flags & ~0x2000 : flags | 0x2000);
            }
        } catch (Throwable ignored) {
        }
        hideKeyboard();
        final int scrollY = (focusId <= 0 && !lastScreen.isEmpty() && lastScreen.equals(screen) && curScroller != null)
                ? curScroller.getScrollY() : -1;
        final boolean animate = prefs.pageAnim && !lastScreen.isEmpty() && !lastScreen.equals(screen);
        Bitmap snapshot = null;
        curScroller = null;
        if (animate && root.getWidth() > 0 && root.getHeight() > 0) {
            try {
                int w = Math.max(1, root.getWidth() / 2);
                int h = Math.max(1, root.getHeight() / 2);
                snapshot = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(snapshot);
                c.scale(w / (float) root.getWidth(), h / (float) root.getHeight());
                root.draw(c);
            } catch (Throwable ignored) {
                snapshot = null;
            }
        }

        final LinearLayout page = vbox();
        page.setBackgroundColor(0);
        View content;
        if ("channel".equals(screen)) {
            try {
                content = buildChannel();
            } catch (Throwable th) {
                content = channelErrorCard(th);
            }
        } else if ("mine".equals(screen)) {
            content = buildMine();
        } else if ("settings".equals(screen)) {
            content = buildSettings();
        } else if ("personalize".equals(screen)) {
            try {
                content = buildPersonalize();
            } catch (Throwable th) {
                content = channelErrorCard(th);
            }
        } else if ("downloads".equals(screen)) {
            try {
                content = buildDownloads();
            } catch (Throwable th) {
                content = channelErrorCard(th);
            }
        } else {
            content = buildChat();
        }
        page.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        page.addView(buildDock(), new LinearLayout.LayoutParams(-1, dp(84)));

        root.removeAllViews();
        root.setBackgroundColor(C_BG);
        root.addView(backgroundLayer(), new FrameLayout.LayoutParams(-1, -1));
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        if (snapshot != null) {
            final ImageView fade = new ImageView(this);
            fade.setImageBitmap(snapshot);
            fade.setScaleType(ImageView.ScaleType.FIT_XY);
            root.addView(fade, new FrameLayout.LayoutParams(-1, -1));
            fade.animate().alpha(0f).setDuration(Math.max(120, animDur() - 80))
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                root.removeView(fade);
                            } catch (Throwable ignored) {
                            }
                        }
                    }).start();
        } else if (animate) {
            page.setAlpha(0f);
            page.setTranslationY(dp(12));
            page.animate().alpha(1f).translationY(0f).setDuration(animDur())
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
        reattachSplash();
        lastScreen = screen;
        if (scrollY > 0) {
            page.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (curScroller != null) {
                            curScroller.scrollTo(0, scrollY);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
        if (pendingLink != null) {
            flushPendingLink();
        }
    }

    void showFallback(final Throwable th) {
        try {
            root.removeAllViews();
            LinearLayout l = vbox();
            l.setBackgroundColor(prefs.dark ? 0xFF0E1621 : 0xFFF1F4F7);
            l.setPadding(dp(24), dp(60), dp(24), dp(24));
            l.addView(tv("界面加载异常", 18f, prefs.dark ? 0xFFFFFFFF : 0xFF17202A, true));
            StringWriter sw = new StringWriter();
            th.printStackTrace(new PrintWriter(sw));
            TextView detail = tv(sw.toString(), 10f, prefs.dark ? 0xFF9FB1C1 : 0xFF5A6B7A, false);
            detail.setTypeface(android.graphics.Typeface.MONOSPACE);
            detail.setPadding(0, dp(12), 0, 0);
            l.addView(detail);
            TextView retry = tv("重新加载", 14f, 0xFFFFFFFF, true);
            retry.setGravity(Gravity.CENTER);
            retry.setBackground(bg(0xFF2AABEE, 12f));
            retry.setPadding(dp(20), dp(12), dp(20), dp(12));
            retry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    rebuild();
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.topMargin = dp(20);
            l.addView(retry, p);
            root.addView(l, new FrameLayout.LayoutParams(-1, -1));
        } catch (Throwable ignored) {
        }
    }

    View channelErrorCard(final Throwable th) {
        LinearLayout l = vbox();
        l.setPadding(dp(18), dp(24), dp(18), dp(18));
        TextView back = tv("‹ 返回", 14f, C_ACCENT, true);
        back.setPadding(0, dp(4), 0, dp(14));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                screen = "chat";
                rebuild();
            }
        });
        l.addView(back);
        LinearLayout card = card();
        card.addView(tv("这个频道加载不了", 16f, C_TEXT, true));
        TextView hint = tv("频道内容里有本应用暂时解析不了的格式。可以直接重试，或返回换一个频道。",
                12.5f, C_SUB, false);
        hint.setPadding(0, dp(8), 0, 0);
        card.addView(hint);
        TextView err = tv(String.valueOf(th), 10.5f, C_HINT, false);
        err.setPadding(0, dp(8), 0, 0);
        card.addView(err);
        TextView retry = pillButton("重新加载", C_ACCENT, 0xFFFFFFFF);
        retry.setBackground(grad(C_ACCENT, C_ACCENT2, 11f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.topMargin = dp(12);
        retry.setLayoutParams(p);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (curLocal) {
                    openLibChannel(curUser);
                } else {
                    openChannel(curUser, null, null);
                }
            }
        });
        card.addView(retry);
        l.addView(card);
        return scroller(l);
    }

    View backgroundLayer() {
        FrameLayout frame = new FrameLayout(this);
        boolean custom = prefs.bgImg != null && !prefs.bgImg.isEmpty() && new File(prefs.bgImg).exists();
        if (custom) {
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap bmp = decodeBg(prefs.bgImg);
            if (bmp != null) {
                img.setImageBitmap(bmp);
            }
            frame.addView(img, new FrameLayout.LayoutParams(-1, -1));
        } else if (!"default".equals(prefs.bgId)) {
            frame.setBackground(new Backgrounds.BgArt(this, prefs.bgId));
        } else if (glassOn()) {
            frame.setBackground(new Backgrounds.GlassBackdrop(this));
        } else {
            frame.setBackgroundColor(C_BG);
        }
        int dim = bgDim();
        if (dim > 0 && (custom || !"default".equals(prefs.bgId))) {
            View v = new View(this);
            v.setBackgroundColor(wa(prefs.dark ? 0xFF0A0E14 : 0xFFFFFFFF, dim));
            frame.addView(v, new FrameLayout.LayoutParams(-1, -1));
        }
        return frame;
    }

    int bgDim() {
        switch (prefs.bgDimIdx) {
            case 0:
                return 0;
            case 1:
                return 70;
            case 2:
                return 140;
            default:
                return 191;
        }
    }

    Bitmap decodeBg(String path) {
        try {
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, probe);
            int sample = 1;
            int limit = Math.max(getResources().getDisplayMetrics().widthPixels, 720) * 2;
            while (Math.max(1, probe.outWidth) / sample > limit) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(path, opts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ----------------------------------------------------------------- dock

    View buildDock() {
        FrameLayout frame = new FrameLayout(this);
        frame.setPadding(dp(16), dp(prefs.dockFloat ? 8 : 4), dp(16), dp(prefs.dockFloat ? 14 : 6));
        frame.setClipToPadding(false);
        LinearLayout dock = hbox();
        dock.setPadding(dp(8), dp(7), dp(8), dp(7));
        dock.setBackground(new Backgrounds.GlassPanel(this, 28f, prefs.liquidGlass));
        String[] labels = {"聊天", "我的", "设置"};
        int[] icons = {0, 1, 2};
        final String[] targets = {"chat", "mine", "settings"};
        for (int i = 0; i < 3; i++) {
            final String target = targets[i];
            boolean on = target.equals(screen)
                    || ("chat".equals(target) && "channel".equals(screen))
                    || ("settings".equals(target) && ("downloads".equals(screen) || "personalize".equals(screen)));
            LinearLayout item = vbox();
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(6), 0, dp(5));
            int tint = on ? C_ACCENT : prefs.dark ? 0xFFB9C8D6 : 0xFF4A5E70;
            if (on) {
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{wa(C_ACCENT, prefs.dark ? 58 : 46), wa(C_ACCENT, prefs.dark ? 24 : 20)});
                g.setCornerRadius(dp(cr(18f)));
                g.setStroke(dp(1), wa(C_ACCENT, prefs.dark ? 102 : 85));
                item.setBackground(g);
            }
            item.addView(new Glyph(this, icons[i], tint), new LinearLayout.LayoutParams(dp(22), dp(22)));
            if (prefs.dockLabels) {
                TextView label = tv(labels[i], 10f, tint, on);
                label.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = dp(3);
                item.addView(label, lp);
            }
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!target.equals(screen)) {
                        screen = target;
                        rebuild();
                    }
                }
            });
            LinearLayout.LayoutParams p = lp(0, -2, 1f);
            p.leftMargin = dp(3);
            p.rightMargin = dp(3);
            dock.addView(item, p);
        }
        frame.addView(dock, new FrameLayout.LayoutParams(-1, dp(64), Gravity.BOTTOM));
        return frame;
    }

    // --------------------------------------------------------------- splash

    void showSplash() {
        try {
            splashOver = false;
            SplashView view = new SplashView();
            splashView = view;
            root.addView(view, new FrameLayout.LayoutParams(-1, -1));
            view.begin();
        } catch (Throwable ignored) {
        }
    }

    void reattachSplash() {
        try {
            if (splashOver || splashView == null || splashView.getParent() == root) {
                return;
            }
            if (splashView.getParent() instanceof ViewGroup) {
                ((ViewGroup) splashView.getParent()).removeView(splashView);
            }
            root.addView(splashView, new FrameLayout.LayoutParams(-1, -1));
        } catch (Throwable ignored) {
        }
    }

    // -------------------------------------------------------------- helpers

    void copy(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("tg", TgParser.strip(text)));
            }
            toast("已复制消息文本");
        } catch (Throwable ignored) {
        }
    }

    void openInBrowser(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable ignored) {
            toast("没有可用浏览器");
        }
    }

    String tg(String path) {
        return "https://" + prefs.host + "/" + path;
    }

    boolean onMobileData() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) {
                return false;
            }
            NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.getType() == ConnectivityManager.TYPE_MOBILE;
        } catch (Throwable ignored) {
            return false;
        }
    }

    Proxy activeProxy() {
        try {
            if (prefs.proxyOn && !prefs.proxies.isEmpty()) {
                return parseProxy(prefs.proxies.get(0));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    boolean isMtproto(String s) {
        if (s == null) {
            return false;
        }
        String lower = s.trim().toLowerCase();
        return lower.contains("t.me/proxy") || lower.startsWith("tg://proxy") || lower.contains("/proxy?server=");
    }

    String mtLabel(String s) {
        try {
            String server = TgParser.pick(s, "server=([^&]+)");
            String port = TgParser.pick(s, "port=([0-9]+)");
            if (server != null) {
                return "MTProto · " + server + (port == null ? "" : ":" + port);
            }
        } catch (Throwable ignored) {
        }
        return "MTProto 代理";
    }

    Proxy parseProxy(String s) {
        if (s == null) {
            return null;
        }
        try {
            String v = s.trim();
            if (v.isEmpty()) {
                return null;
            }
            String scheme = "http";
            int sep = v.indexOf("://");
            if (sep > 0) {
                scheme = v.substring(0, sep).toLowerCase();
                v = v.substring(sep + 3);
            }
            int slash = v.indexOf('/');
            if (slash >= 0) {
                v = v.substring(0, slash);
            }
            int q = v.indexOf('?');
            if (q >= 0) {
                v = v.substring(0, q);
            }
            int at = v.lastIndexOf('@');
            if (at >= 0) {
                v = v.substring(at + 1);
            }
            int colon = v.lastIndexOf(':');
            if (colon <= 0) {
                return null;
            }
            String host = v.substring(0, colon).trim();
            int port = Integer.parseInt(v.substring(colon + 1).trim());
            if (!host.isEmpty() && port > 0 && port <= 65535) {
                return new Proxy(scheme.startsWith("socks") ? Proxy.Type.SOCKS : Proxy.Type.HTTP,
                        new java.net.InetSocketAddress(host, port));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    boolean testProxy(Proxy p) {
        String[] urls = {"https://t.me/s/telegram", "https://www.gstatic.com/generate_204"};
        for (String url : urls) {
            java.net.HttpURLConnection c = null;
            try {
                c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection(p);
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", Net.UA);
                c.setRequestProperty("Accept-Encoding", "identity");
                int code = c.getResponseCode();
                if (code > 0 && code < 400) {
                    return true;
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) {
                    try {
                        c.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return false;
    }

    String fmtSize(long v) {
        if (v < 1024) {
            return v + " B";
        }
        if (v < 1048576) {
            return String.format(Locale.US, "%.1f KB", v / 1024.0);
        }
        if (v < 1073741824L) {
            return String.format(Locale.US, "%.1f MB", v / 1048576.0);
        }
        return String.format(Locale.US, "%.2f GB", v / 1073741824.0);
    }

    String fileKind(File f) {
        String n = f.getName().toLowerCase();
        if (n.endsWith(".apk")) {
            return "安装包";
        }
        if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".gif")) {
            return "图片";
        }
        if (n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".mov")) {
            return "视频";
        }
        if (n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".ogg")) {
            return "音频";
        }
        if (n.endsWith(".pdf")) {
            return "PDF";
        }
        if (n.endsWith(".zip") || n.endsWith(".rar") || n.endsWith(".7z")) {
            return "压缩包";
        }
        return "文件";
    }

    boolean isApk(File f) {
        return f.getName().toLowerCase().endsWith(".apk");
    }

    File dlDir() {
        File dir;
        try {
            dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        } catch (Throwable ignored) {
            dir = null;
        }
        if (dir == null) {
            dir = new File(getFilesDir(), "Download");
        }
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    String uniqueName(String name) {
        String n = name == null || name.trim().isEmpty() ? "tg_file" : name.trim();
        n = n.replace('/', '_').replace('\\', '_').trim();
        if (!new File(dlDir(), n).exists()) {
            return n;
        }
        int dot = n.lastIndexOf('.');
        String base = dot > 0 ? n.substring(0, dot) : n;
        String ext = dot > 0 ? n.substring(dot) : "";
        return base + "-" + (System.currentTimeMillis() % 100000) + ext;
    }

    ArrayList<File> dlFiles() {
        ArrayList<File> out = new ArrayList<>();
        File[] files = dlDir().listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile()) {
                    out.add(f);
                }
            }
        }
        try {
            File pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            File[] more = pub == null ? null : pub.listFiles();
            if (more != null) {
                for (File f : more) {
                    if (f.isFile() && f.getName().toLowerCase().endsWith(".apk") && !out.contains(f)) {
                        out.add(f);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        java.util.Collections.sort(out, new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        return out;
    }

    // ------------------------------------------------------------ home page

    View buildChat() {
        LinearLayout page = vbox();
        page.setPadding(dp(18), dp(18), dp(18), dp(14));

        LinearLayout header = hbox();
        FrameLayout logoBox = new FrameLayout(this);
        logoBox.setBackground(grad(C_ACCENT, C_ACCENT2, 15f));
        ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        logo.setClipToOutline(true);
        logo.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(15));
            }
        });
        Bitmap logoBmp = LogoData.get(this);
        if (logoBmp != null) {
            logo.setImageBitmap(logoBmp);
        }
        logoBox.addView(logo, new FrameLayout.LayoutParams(dp(44), dp(44)));
        if (prefs.showLogo) {
            header.addView(logoBox, new LinearLayout.LayoutParams(dp(44), dp(44)));
        }
        LinearLayout titles = vbox();
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(tv("聊天", 22f, C_TEXT, true));
        titles.addView(tv("免登录浏览 Telegram 公开频道", 11.5f, C_SUB, false));
        header.addView(titles, lp(0, -2, 1f));
        TextView chip = tv("免登录", 10.5f, C_ACCENT, true);
        chip.setPadding(dp(9), dp(5), dp(9), dp(5));
        chip.setBackground(strokeBg(wa(C_ACCENT, prefs.dark ? 26 : 20), 9f, wa(C_ACCENT, 51)));
        if (prefs.showChip) {
            header.addView(chip);
        }
        page.addView(header);

        LinearLayout searchRow = hbox();
        searchRow.setBackground(panel(16f));
        searchRow.setPadding(dp(13), 0, dp(5), 0);
        searchRow.addView(glyph(3, C_HINT, 18));
        EditText box = new EditText(this);
        searchBox = box;
        box.setText(query);
        box.setSingleLine(true);
        box.setHint("输入频道用户名或链接，例如 @durov");
        box.setHintTextColor(C_HINT);
        box.setTextColor(C_TEXT);
        box.setBackgroundColor(0);
        box.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14.5f);
        box.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        box.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        box.setPadding(dp(10), 0, dp(6), 0);
        box.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == 3 || actionId == 6 || actionId == 2) {
                    doSearch(v.getText().toString());
                    return true;
                }
                return false;
            }
        });
        box.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString();
            }
        });
        searchRow.addView(box, lp(0, dp(50), 1f));
        TextView clear = tv("✕", 12f, C_HINT, false);
        clear.setPadding(dp(8), dp(8), dp(8), dp(8));
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (searchBox != null) {
                    searchBox.setText("");
                }
                query = "";
                if (sState != 0) {
                    sState = 0;
                    sCh = null;
                    sMsgs = new ArrayList<>();
                    refreshChatResult();
                }
            }
        });
        searchRow.addView(clear);
        TextView go = tv("搜索", 13f, 0xFFFFFFFF, true);
        go.setGravity(Gravity.CENTER);
        go.setBackground(grad(C_ACCENT, C_ACCENT2, 12f));
        go.setPadding(dp(16), 0, dp(16), 0);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSearch(searchBox == null ? "" : searchBox.getText().toString());
            }
        });
        searchRow.addView(go, lp(-2, dp(40)));
        page.addView(searchRow, lpTop(16));

        LinearLayout results = vbox();
        resultBox = results;
        page.addView(results, lp(-1, -2));

        final ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(0);
        sv.setClipToPadding(false);
        sv.addView(page, new FrameLayout.LayoutParams(-1, -2));
        if (prefs.dblTop) {
            final GestureDetector gd = new GestureDetector(this,
                    new GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onDoubleTap(MotionEvent e) {
                            sv.smoothScrollTo(0, 0);
                            return true;
                        }
                    });
            sv.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    gd.onTouchEvent(e);
                    return false;
                }
            });
        }
        curScroller = sv;
        loadLibraryAsync();
        refreshChatResult();
        return sv;
    }

    void refreshChatResult() {
        if (resultBox == null) {
            return;
        }
        resultBox.removeAllViews();
        try {
            renderChatResult();
        } catch (Throwable ignored) {
            resultBox.addView(tv("结果渲染失败，请重试", 13f, C_SUB, false));
        }
    }

    void renderChatResult() {
        if (sState == 1) {
            LinearLayout card = card();
            card.setLayoutParams(lpTop(18));
            LinearLayout row = hbox();
            View dot = new View(this);
            dot.setBackground(bg(C_ACCENT, 4f));
            row.addView(dot, lp(dp(8), dp(8)));
            TextView t = tv("正在解析频道…", 14f, C_TEXT, false);
            t.setPadding(dp(10), 0, 0, 0);
            row.addView(t);
            card.addView(row);
            card.addView(tv("正在读取 t.me 公开预览页，请稍候", 11.5f, C_SUB, false));
            resultBox.addView(card);
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (sState == 1) {
                        sState = 3;
                        sErr = "连接 " + prefs.host + " 超时或无法访问。\n\n"
                                + "· 检查手机网络是否可以打开 Telegram 网页\n"
                                + "· 国内网络通常需要代理/VPN\n"
                                + "· 也可在「设置 › 访问域名」填写可用镜像后重试";
                        refreshChatResult();
                    }
                }
            }, 25000L);
            return;
        }
        if (sState == 3) {
            LinearLayout card = card();
            card.setLayoutParams(lpTop(18));
            LinearLayout row = hbox();
            row.addView(glyph(6, 0xFFE05B5B, 16));
            TextView t = tv("没有找到结果", 15f, C_TEXT, true);
            t.setPadding(dp(8), 0, 0, 0);
            row.addView(t);
            card.addView(row);
            TextView msg = tv(sErr, 12.5f, C_SUB, false);
            msg.setPadding(0, dp(8), 0, 0);
            msg.setLineSpacing(dp(4), 1f);
            card.addView(msg);
            TextView retry = pillButton("重试", C_ACCENT, 0xFFFFFFFF);
            retry.setBackground(grad(C_ACCENT, C_ACCENT2, 11f));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.topMargin = dp(12);
            retry.setLayoutParams(p);
            retry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    doSearch(query);
                }
            });
            card.addView(retry);
            resultBox.addView(card);
            return;
        }
        if (sState == 2 && sCh != null) {
            LinearLayout card = card();
            card.setLayoutParams(lpTop(18));
            LinearLayout row = hbox();
            row.addView(avatar(sCh.avatar, sCh.title, dp(50)));
            LinearLayout texts = vbox();
            texts.setPadding(dp(12), 0, 0, 0);
            texts.addView(tv(sCh.title, 16f, C_TEXT, true));
            TextView sub = tv("@" + sCh.user + (sCh.subs.isEmpty() ? "" : "  ·  " + sCh.subs),
                    11.5f, C_SUB, false);
            sub.setPadding(0, dp(4), 0, 0);
            texts.addView(sub);
            row.addView(texts, lp(0, -2, 1f));
            card.addView(row);
            if (!sCh.desc.isEmpty()) {
                TextView desc = tv(sCh.desc, 12.5f, C_SUB, false);
                desc.setPadding(0, dp(11), 0, 0);
                desc.setLineSpacing(dp(4), 1f);
                card.addView(desc);
            }
            TextView enter = pillButton("进入频道查看消息", C_ACCENT, 0xFFFFFFFF);
            enter.setBackground(grad(C_ACCENT, C_ACCENT2, 11f));
            LinearLayout.LayoutParams ep = lp(-1, -2);
            ep.topMargin = dp(14);
            enter.setLayoutParams(ep);
            card.addView(enter);
            final Channel channel = sCh;
            final ArrayList<Msg> loaded = sMsgs;
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openChannel(channel.user, channel, loaded);
                }
            });
            resultBox.addView(card);
            TextView count = tv("已载入 " + loaded.size() + " 条公开消息 · 点击卡片进入", 11f, C_HINT, false);
            count.setPadding(dp(4), dp(9), 0, 0);
            resultBox.addView(count);
            return;
        }

        // idle state: library, quick links, favourites, recents, history
        if (!libChans.isEmpty()) {
            resultBox.addView(sectionTitle("我的频道库"));
            for (Channel ch : libChans) {
                resultBox.addView(libRow(ch));
            }
        }
        if (prefs.showPinned) {
            resultBox.addView(sectionTitle("置顶频道"));
        }
        LinearLayout pinned = hbox();
        pinned.setBackground(strokeBg(wa(C_ACCENT, 51), 18f, wa(C_ACCENT, 102)));
        pinned.setPadding(dp(13), dp(13), dp(13), dp(13));
        pinned.addView(avatar("logo", "TelegramFG频道", dp(48)));
        LinearLayout pinnedTexts = vbox();
        pinnedTexts.setPadding(dp(12), 0, 0, 0);
        pinnedTexts.addView(tv("TelegramFG频道", 15.5f, C_TEXT, true));
        pinnedTexts.addView(tv("@TelegramFG · 客户端专属", 11.5f, C_SUB, false));
        pinned.addView(pinnedTexts, lp(0, -2, 1f));
        TextView pin = tv("置顶", 9.5f, C_ACCENT, true);
        pin.setPadding(dp(8), dp(3), dp(8), dp(3));
        pin.setBackground(strokeBg(wa(C_ACCENT, 26), 8f, wa(C_ACCENT, 85)));
        pinned.addView(pin);
        pinned.addView(glyph(9, C_HINT, 14), lp(dp(14), dp(14)));
        pinned.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSearch("TelegramFG");
            }
        });
        if (prefs.showPinned) {
            resultBox.addView(pinned);
        }
        if (prefs.showHot) {
            resultBox.addView(sectionTitle("热门直达"));
        }
        LinearLayout hot = hbox();
        String[] hotNames = {"@telegram", "@durov", "@tg"};
        for (int i = 0; i < hotNames.length; i++) {
            final String name = hotNames[i];
            TextView chip = tv(name, 12.5f, C_TEXT, false);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(strokeBg(C_CARD, 12f, C_LINE));
            chip.setPadding(dp(6), dp(9), dp(6), dp(9));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    doSearch(name);
                }
            });
            LinearLayout.LayoutParams p = lp(0, -2, 1f);
            p.rightMargin = i < 2 ? dp(8) : 0;
            hot.addView(chip, p);
        }
        if (prefs.showHot) {
            resultBox.addView(hot);
        }
        if (prefs.showFavs && !prefs.favs.isEmpty()) {
            resultBox.addView(sectionTitle("我的收藏"));
            for (Channel ch : prefs.favs) {
                resultBox.addView(channelRow(ch));
            }
        }
        if (prefs.showRecents && !prefs.recents.isEmpty()) {
            resultBox.addView(sectionTitle("最近访问"));
            for (Channel ch : prefs.recents) {
                resultBox.addView(channelRow(ch));
            }
        }
        if (prefs.showHist && prefs.historyOn && !prefs.hist.isEmpty()) {
            resultBox.addView(sectionTitle("搜索历史"));
            LinearLayout box = vbox();
            int n = Math.min(prefs.hist.size(), 5);
            for (int i = 0; i < n; i++) {
                final String name = prefs.hist.get(i);
                LinearLayout row = hbox();
                row.setBackground(strokeBg(C_CARD, 13f, C_LINE));
                row.setPadding(dp(13), dp(11), dp(13), dp(11));
                row.addView(glyph(3, C_HINT, 14));
                TextView t = tv("@" + name, 13f, C_TEXT, false);
                t.setPadding(dp(10), 0, 0, 0);
                row.addView(t, lp(0, -2, 1f));
                row.addView(glyph(9, C_HINT, 14));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        doSearch(name);
                    }
                });
                LinearLayout.LayoutParams p = lp(-1, -2);
                p.bottomMargin = dp(8);
                row.setLayoutParams(p);
                box.addView(row);
            }
            resultBox.addView(box);
        }
        if (prefs.showIntro && prefs.recents.isEmpty() && prefs.hist.isEmpty()) {
            LinearLayout intro = vbox();
            intro.setBackground(grad(prefs.dark ? 0xFF17212B : 0xFFE9F3FC,
                    prefs.dark ? 0xFF14202B : 0xFFF4F9FE, 18f));
            intro.setPadding(dp(16), dp(16), dp(16), dp(16));
            intro.setLayoutParams(lpTop(18));
            intro.addView(tv("直接用 @用户名 打开公开频道", 14.5f, C_TEXT, true));
            TextView body = tv("在上面的搜索框输入频道用户名，例如 @TG、@telegram，回车即可解析并浏览该频道的公开消息。"
                    + "也可以直接粘贴 https://t.me/频道/消息 的链接。全程无需注册或登录。", 12.5f, C_SUB, false);
            body.setPadding(0, dp(8), 0, 0);
            body.setLineSpacing(dp(4), 1f);
            intro.addView(body);
            TextView libHint = tv("把常看的频道加入「我的频道库」，消息会缓存在本机，离线也能翻。",
                    11.5f, C_HINT, false);
            libHint.setPadding(0, dp(8), 0, 0);
            libHint.setLineSpacing(dp(3), 1f);
            intro.addView(libHint);
            resultBox.addView(intro);
        }
    }

    /** Row used for a channel kept in the local library. */
    View libRow(final Channel ch) {
        LinearLayout row = hbox();
        row.setBackground(panel(16f));
        row.setPadding(dp(13), dp(11), dp(13), dp(11));
        row.setLayoutParams(lpTop(8));
        row.addView(avatar(ch.avatar, ch.title, dp(42)));
        LinearLayout texts = vbox();
        texts.setPadding(dp(12), 0, 0, 0);
        texts.addView(tv(ch.title, 15f, C_TEXT, true));
        texts.addView(tv("@" + ch.user + (ch.subs.isEmpty() ? "" : " · " + ch.subs), 11f, C_SUB, false));
        row.addView(texts, lp(0, -2, 1f));
        TextView tag = tv("本机", 9.5f, C_ACCENT, true);
        tag.setPadding(dp(7), dp(3), dp(7), dp(3));
        tag.setBackground(strokeBg(wa(C_ACCENT, 26), 8f, wa(C_ACCENT, 85)));
        row.addView(tag);
        row.addView(glyph(9, C_HINT, 14), lp(dp(14), dp(14)));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openLibChannel(ch.user);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                confirmRemoveLib(ch);
                return true;
            }
        });
        return row;
    }

    /** Row used for a favourite or recently visited channel. */
    View channelRow(final Channel ch) {
        LinearLayout row = hbox();
        row.setBackground(panel(16f));
        row.setPadding(dp(12), dp(11), dp(12), dp(11));
        row.addView(avatar(ch.avatar, ch.title, dp(42)));
        LinearLayout texts = vbox();
        texts.setPadding(dp(12), 0, 0, 0);
        texts.addView(tv(ch.title, 14.5f, C_TEXT, true));
        TextView sub = tv("@" + ch.user + (ch.subs.isEmpty() ? "" : "  ·  " + ch.subs), 11.5f, C_SUB, false);
        sub.setPadding(0, dp(3), 0, 0);
        texts.addView(sub);
        row.addView(texts, lp(0, -2, 1f));
        row.addView(glyph(9, C_HINT, 18));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openChannel(ch.user, ch, null);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                removeFromLists(ch);
                return true;
            }
        });
        LinearLayout.LayoutParams p = lp(-1, -2);
        p.bottomMargin = dp(8);
        row.setLayoutParams(p);
        return row;
    }

    void removeFromLists(final Channel ch) {
        try {
            new AlertDialog.Builder(this)
                    .setTitle("@" + ch.user)
                    .setMessage("要从「收藏 / 最近访问」里移除这个频道吗？\n（不会影响 Telegram 上的频道本身）")
                    .setPositiveButton("移除", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            for (int i = prefs.recents.size() - 1; i >= 0; i--) {
                                if (ch.user.equals(prefs.recents.get(i).user)) {
                                    prefs.recents.remove(i);
                                }
                            }
                            for (int i = prefs.favs.size() - 1; i >= 0; i--) {
                                if (ch.user.equals(prefs.favs.get(i).user)) {
                                    prefs.favs.remove(i);
                                }
                            }
                            if (cur != null && ch.user.equals(cur.user)) {
                                cur = null;
                            }
                            prefs.saveLists();
                            toast("已移除 @" + ch.user);
                            rebuild();
                        }
                    })
                    .setNegativeButton("取消", null).show();
        } catch (Throwable ignored) {
        }
    }

    void confirmRemoveLib(final Channel ch) {
        try {
            new AlertDialog.Builder(this)
                    .setTitle("移出频道库")
                    .setMessage("把 @" + ch.user + " 从本机频道库移除？\n（缓存的消息会一并清掉，频道本身不受影响）")
                    .setPositiveButton("移除", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            store.remove(ch.user, null);
                            libChans = new ArrayList<>();
                            libLoaded = false;
                            toast("已移除 @" + ch.user);
                            rebuild();
                        }
                    })
                    .setNegativeButton("取消", null).show();
        } catch (Throwable ignored) {
        }
    }

    // -------------------------------------------------------------- search

    /** Handles a channel name, a link or a private link. */
    void doSearch(String input) {
        String raw = input == null ? "" : input.trim();
        if (raw.isEmpty()) {
            toast("请输入频道用户名，例如 @TG");
            return;
        }
        if (TgParser.isPrivateLink(raw)) {
            toast("这是私密频道，需要登录 Telegram 才能查看");
            return;
        }
        String[] ref = TgParser.parseInput(raw);
        if (ref == null) {
            toast("没看懂这个频道名，试试 @durov 或 t.me/durov");
            return;
        }
        final String user = ref[0];
        final String msgId = ref[1];
        if (prefs.autoAt && raw.indexOf('@') < 0 && raw.indexOf('/') < 0
                && !raw.contains("://") && !raw.startsWith("t.me")) {
            // plain names are accepted as-is
        }
        query = "@" + user;
        if (searchBox != null) {
            searchBox.setText(query);
        }
        hideKeyboard();
        sState = 1;
        sCh = null;
        sMsgs = new ArrayList<>();
        sErr = "";
        refreshChatResult();
        pool.submit(new Runnable() {
            @Override
            public void run() {
                String feed = fetchFeed(user);
                Channel channel = TgParser.parseChannel(user, feed, feed != null ? feed : null);
                final TgParser.Feed parsed = TgParser.parseMessages(user, feed);
                final Channel result = channel;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (result == null) {
                            sState = 3;
                            sErr = feed == null
                                    ? "网络未能访问 " + prefs.host + "。请确认手机网络可以打开 Telegram 网页"
                                    + "（国内需自备代理），也可以到「设置 › 访问域名」填写可用镜像后重试。"
                                    : "没有找到 @" + user + "。请检查用户名拼写，本应用只能打开公开频道。";
                        } else {
                            sState = 2;
                            sCh = result;
                            sMsgs = new ArrayList<>(parsed.messages);
                            addRecent(result);
                            if (prefs.historyOn) {
                                prefs.hist.remove(user);
                                prefs.hist.add(0, user);
                                while (prefs.hist.size() > Math.max(5, prefs.histMax)) {
                                    prefs.hist.remove(prefs.hist.size() - 1);
                                }
                                prefs.saveLists();
                            }
                        }
                        if ("chat".equals(screen)) {
                            refreshChatResult();
                        }
                    }
                });
            }
        });
    }

    /** Loads the public preview feed of a channel, trying a few fallbacks. */
    String fetchFeed(String user) {
        int tries = prefs.retryIdx == 0 ? 1 : prefs.retryIdx == 1 ? 2 : 3;
        for (int i = 0; i < tries; i++) {
            String body = Net.get(tg("s/" + user));
            if (body != null) {
                return body;
            }
            String alt = Net.get("https://" + ("t.me".equals(prefs.host) ? "telegram.me" : "t.me") + "/s/" + user);
            if (alt != null) {
                return alt;
            }
            if (!prefs.apiBase.isEmpty()) {
                String relayed = Net.get(prefs.apiBase + "/api/tg?path=" + Uri.encode("s/" + user));
                if (relayed != null) {
                    return relayed;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------- channel page

    void openChannel(final String user, Channel known, ArrayList<Msg> preloaded) {
        curLocal = false;
        curUser = user;
        cur = known;
        screen = "channel";
        if (preloaded != null) {
            msgs = preloaded;
            chLoading = false;
            olderId = computeOlderId(preloaded);
            if (cur != null) {
                addRecent(cur);
            }
            rebuild();
            return;
        }
        msgs = new ArrayList<>();
        chLoading = true;
        olderId = 0;
        rebuild();
        pool.submit(new Runnable() {
            @Override
            public void run() {
                final String feed = fetchFeed(curUser);
                final Channel channel = TgParser.parseChannel(curUser, feed, feed);
                final TgParser.Feed parsed = TgParser.parseMessages(curUser, feed);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!"channel".equals(screen) || !curUser.equals(user)) {
                            return;
                        }
                        chLoading = false;
                        if (channel != null) {
                            cur = channel;
                            addRecent(channel);
                        }
                        msgs = new ArrayList<>(parsed.messages);
                        olderId = parsed.oldestId;
                        rebuild();
                    }
                });
            }
        });
    }

    /** Opens a channel from the local library, showing cached data first. */
    void openLibChannel(final String user) {
        curLocal = true;
        curUser = user;
        screen = "channel";
        final Page cached = store.page(user, PAGE_SIZE, 0);
        cur = cached.channel;
        msgs = new ArrayList<>(cached.messages);
        chLoading = msgs.isEmpty();
        olderId = 0;
        rebuild();
        pool.submit(new Runnable() {
            @Override
            public void run() {
                final String feed = fetchFeed(user);
                final Channel channel = TgParser.parseChannel(user, feed, feed);
                final TgParser.Feed parsed = TgParser.parseMessages(user, feed);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!"channel".equals(screen) || !curUser.equals(user)) {
                            return;
                        }
                        chLoading = false;
                        if (channel != null) {
                            cur = channel;
                            store.save(channel, parsed.messages);
                            addRecent(channel);
                        }
                        if (!parsed.messages.isEmpty()) {
                            msgs = new ArrayList<>(parsed.messages);
                            olderId = parsed.oldestId;
                        }
                        rebuild();
                    }
                });
            }
        });
    }

    long computeOlderId(List<Msg> list) {
        long oldest = 0;
        for (Msg m : list) {
            if (m.id > 0 && (oldest == 0 || m.id < oldest)) {
                oldest = m.id;
            }
        }
        return oldest;
    }

    /** Loads older messages, either from the feed or from the local library. */
    void loadMore() {
        if (moreLoading || olderId <= 0) {
            return;
        }
        final long before = olderId;
        final String user = curUser;
        moreLoading = true;
        rebuild();
        pool.submit(new Runnable() {
            @Override
            public void run() {
                final ArrayList<Msg> older = new ArrayList<>();
                if (curLocal) {
                    Page page = store.page(user, PAGE_SIZE, before);
                    older.addAll(page.messages);
                } else {
                    String body = Net.get(tg("s/" + user + "?before=" + before));
                    if (body != null) {
                        TgParser.Feed olderFeed = TgParser.parseMessages(user, body);
                        older.addAll(olderFeed.messages);
                        if (olderFeed.oldestId > 0) {
                            olderId = olderFeed.oldestId;
                        }
                    }
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        moreLoading = false;
                        if (!"channel".equals(screen) || !curUser.equals(user)) {
                            return;
                        }
                        if (older.isEmpty()) {
                            toast("没有更早的公开消息了");
                            olderId = 0;
                        } else {
                            msgs.addAll(older);
                        }
                        rebuild();
                    }
                });
            }
        });
    }

    boolean isFav(String user) {
        for (Channel c : prefs.favs) {
            if (c.user.equalsIgnoreCase(user)) {
                return true;
            }
        }
        return false;
    }

    void toggleFav(Channel ch) {
        if (ch == null) {
            return;
        }
        for (int i = 0; i < prefs.favs.size(); i++) {
            if (prefs.favs.get(i).user.equalsIgnoreCase(ch.user)) {
                prefs.favs.remove(i);
                prefs.saveLists();
                toast("已取消收藏");
                rebuild();
                return;
            }
        }
        prefs.favs.add(0, ch);
        prefs.saveLists();
        toast("已收藏到「我的」");
        rebuild();
    }

    void addRecent(Channel ch) {
        if (ch == null) {
            return;
        }
        for (int i = 0; i < prefs.recents.size(); i++) {
            if (prefs.recents.get(i).user.equalsIgnoreCase(ch.user)) {
                prefs.recents.remove(i);
            }
        }
        prefs.recents.add(0, ch);
        while (prefs.recents.size() > 10) {
            prefs.recents.remove(prefs.recents.size() - 1);
        }
        prefs.saveLists();
    }

    View buildChannel() {
        LinearLayout page = vbox();
        page.setPadding(dp(18), dp(14), dp(18), dp(18));

        LinearLayout bar = hbox();
        FrameLayout backBox = new FrameLayout(this);
        backBox.setBackground(bgOrGlass(C_CARD, 12f));
        backBox.addView(glyph(7, C_TEXT, 20), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        backBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                screen = "chat";
                rebuild();
            }
        });
        bar.addView(backBox, lp(dp(38), dp(38)));
        TextView barTitle = tv("频道", 15f, C_TEXT, true);
        barTitle.setPadding(dp(12), 0, 0, 0);
        bar.addView(barTitle, lp(0, -2, 1f));
        boolean fav = cur != null && isFav(cur.user);
        FrameLayout starBox = new FrameLayout(this);
        starBox.setBackground(bgOrGlass(C_CARD, 12f));
        Glyph star = new Glyph(this, 8, fav ? 0xFFFFC64B : C_SUB);
        star.filled = fav;
        starBox.addView(star, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        starBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cur == null) {
                    toast("频道加载完成后才能收藏");
                    return;
                }
                toggleFav(cur);
            }
        });
        LinearLayout.LayoutParams sp = lp(dp(38), dp(38));
        sp.leftMargin = dp(8);
        bar.addView(starBox, sp);
        page.addView(bar);

        if (cur != null) {
            LinearLayout head = vbox();
            head.setBackground(grad(C_ACCENT, C_ACCENT2, 22f));
            head.setPadding(dp(16), dp(16), dp(16), dp(14));
            head.setLayoutParams(lpTop(14));
            LinearLayout top = hbox();
            top.addView(avatar(cur.avatar, cur.title, dp(56)));
            LinearLayout texts = vbox();
            texts.setPadding(dp(13), 0, 0, 0);
            TextView title = tv(TgParser.nz(cur.title), 17.5f, 0xFFFFFFFF, true);
            title.setMaxLines(2);
            texts.addView(title);
            TextView user = tv("@" + cur.user, 11.5f, 0xE6FFFFFF, false);
            user.setPadding(0, dp(4), 0, 0);
            texts.addView(user);
            if (prefs.showSubs && !TgParser.nz(cur.subs).isEmpty()) {
                TextView subs = tv(cur.subs, 10.5f, 0xFFFFFFFF, true);
                subs.setPadding(dp(8), dp(3), dp(8), dp(3));
                subs.setBackground(strokeBg(0x2EFFFFFF, 8f, 0x4DFFFFFF));
                LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(-2, -2);
                sp2.topMargin = dp(6);
                subs.setLayoutParams(sp2);
                texts.addView(subs);
            }
            top.addView(texts, lp(0, -2, 1f));
            head.addView(top);
            if (!TgParser.nz(cur.desc).isEmpty()) {
                TextView desc = tv(cur.desc, 11.5f, 0xE6FFFFFF, false);
                desc.setPadding(0, dp(12), 0, 0);
                desc.setLineSpacing(dp(3), 1f);
                desc.setMaxLines(4);
                head.addView(desc);
            }
            LinearLayout actions = hbox();
            actions.setPadding(0, dp(13), 0, 0);
            TextView refresh = tv("刷新", 11.5f, 0xFFFFFFFF, true);
            refresh.setGravity(Gravity.CENTER);
            refresh.setBackground(bg(0x33FFFFFF, 10f));
            refresh.setPadding(dp(6), dp(8), dp(6), dp(8));
            refresh.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cur == null) {
                        return;
                    }
                    if (curLocal) {
                        toast("正在刷新…");
                        openLibChannel(curUser);
                    } else {
                        openChannel(curUser, cur, null);
                    }
                }
            });
            LinearLayout.LayoutParams ap = lp(0, -2, 1f);
            ap.rightMargin = dp(9);
            actions.addView(refresh, ap);
            TextView favBtn = tv(isFav(cur.user) ? "已收藏" : "收藏", 11.5f, 0xFFFFFFFF, true);
            favBtn.setGravity(Gravity.CENTER);
            favBtn.setBackground(bg(0x33FFFFFF, 10f));
            favBtn.setPadding(dp(6), dp(8), dp(6), dp(8));
            favBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleFav(cur);
                }
            });
            LinearLayout.LayoutParams ap2 = lp(0, -2, 1f);
            ap2.rightMargin = dp(9);
            actions.addView(favBtn, ap2);
            TextView libBtn = tv(curLocal ? "移除频道库" : "加入频道库", 11.5f, 0xFFFFFFFF, true);
            libBtn.setGravity(Gravity.CENTER);
            libBtn.setBackground(bg(0x33FFFFFF, 10f));
            libBtn.setPadding(dp(6), dp(8), dp(6), dp(8));
            libBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleLibrary(cur);
                }
            });
            actions.addView(libBtn, lp(0, -2, 1f));
            head.addView(actions);
            page.addView(head);
        } else {
            TextView only = tv("@" + curUser, 16f, C_TEXT, true);
            only.setPadding(0, dp(18), 0, 0);
            page.addView(only);
        }

        if (chLoading) {
            LinearLayout card = card();
            card.setLayoutParams(lpTop(14));
            card.addView(tv("正在加载频道消息…", 14f, C_TEXT, false));
            card.addView(tv("读取 t.me 公开预览页", 11.5f, C_SUB, false));
            page.addView(card);
        } else if (cur == null) {
            LinearLayout card = card();
            card.setLayoutParams(lpTop(14));
            card.addView(tv("无法加载该频道", 15f, C_TEXT, true));
            TextView hint = tv("请检查网络是否能访问 " + prefs.host + "，或该频道未开放网页预览。",
                    12.5f, C_SUB, false);
            hint.setPadding(0, dp(7), 0, 0);
            card.addView(hint);
            TextView retry = pillButton("重新加载", C_ACCENT, 0xFFFFFFFF);
            retry.setBackground(grad(C_ACCENT, C_ACCENT2, 11f));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.topMargin = dp(12);
            retry.setLayoutParams(p);
            retry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openChannel(curUser, null, null);
                }
            });
            card.addView(retry);
            page.addView(card);
        } else if (msgs.isEmpty()) {
            LinearLayout card = card();
            card.setLayoutParams(lpTop(14));
            card.addView(tv("该频道暂无公开消息", 15f, C_TEXT, true));
            TextView hint = tv("部分频道关闭了网页预览，这类频道只能登录后查看。", 12.5f, C_SUB, false);
            hint.setPadding(0, dp(7), 0, 0);
            card.addView(hint);
            page.addView(card);
        } else {
            if (prefs.showCount) {
                TextView count = tv("共 " + msgs.size() + " 条消息 · " + (prefs.orderNewFirst ? "由新到旧" : "由旧到新"),
                        11f, C_HINT, false);
                count.setPadding(dp(3), dp(16), 0, dp(2));
                page.addView(count);
            }
            List<Msg> ordered = new ArrayList<>(msgs);
            if (!prefs.orderNewFirst) {
                java.util.Collections.reverse(ordered);
            }
            for (Msg m : ordered) {
                try {
                    page.addView(messageCard(m));
                } catch (Throwable ignored) {
                }
            }
            if (olderId > 0) {
                TextView more = tv(moreLoading ? "正在载入更早的消息…" : "载入更早消息  ›", 13f, C_ACCENT, true);
                more.setGravity(Gravity.CENTER);
                more.setBackground(strokeBg(C_CARD, 15f, C_LINE));
                more.setPadding(0, dp(14), 0, dp(14));
                LinearLayout.LayoutParams p = lp(-1, -2);
                p.topMargin = dp(10);
                more.setLayoutParams(p);
                if (!moreLoading) {
                    more.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            loadMore();
                        }
                    });
                }
                page.addView(more);
            }
        }

        ScrollView sv = scroller(page);
        if (prefs.autoMore && Build.VERSION.SDK_INT >= 23) {
            sv.setOnScrollChangeListener(new View.OnScrollChangeListener() {
                @Override
                public void onScrollChange(View v, int x, int y, int ox, int oy) {
                    // Only react to the user scrolling down; layout changes during a
                    // rebuild keep y == oy and must not chain another load.
                    int contentHeight = 0;
                    if (v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0) {
                        contentHeight = ((ViewGroup) v).getChildAt(0).getHeight();
                    }
                    if (y > oy && !focusHold && olderId > 0 && !moreLoading
                            && contentHeight > 0
                            && v.getHeight() + y >= contentHeight - dp(240)) {
                        loadMore();
                    }
                }
            });
        }
        if (focusId > 0) {
            final long target = focusId;
            focusHold = true;
            focusToPost(sv, target);
        }
        return sv;
    }

    /**
     * Scrolls to the requested post. The post may not exist in the current
     * batch, so older pages are loaded until it shows up.
     */
    void focusToPost(final ScrollView sv, final long target) {
        if (focusId != target || sv != curScroller) {
            focusHold = false;
            return;
        }
        sv.post(new Runnable() {
            @Override
            public void run() {
                if (focusId != target) {
                    focusHold = false;
                    return;
                }
                if (scrollToMessage(sv, target)) {
                    focusId = 0;
                    focusHold = false;
                    return;
                }
                if (olderId > 0 && !moreLoading) {
                    // The post is older than what is loaded; fetch one more page.
                    loadMore();
                }
                sv.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        focusToPost(sv, target);
                    }
                }, 400L);
            }
        });
    }

    /** Scrolls to the given post; false when it is not rendered yet. */
    boolean scrollToMessage(ScrollView sv, long id) {
        try {
            LinearLayout page = (LinearLayout) sv.getChildAt(0);
            for (int i = 0; i < page.getChildCount(); i++) {
                View child = page.getChildAt(i);
                if (child.getTag() instanceof Long && ((Long) child.getTag()).longValue() == id) {
                    if (child.getTop() <= 0 && child.getBottom() <= 0) {
                        return false;
                    }
                    sv.scrollTo(0, Math.max(0, child.getTop() - dp(12)));
                    child.animate().alpha(0.4f).setDuration(160)
                            .withEndAction(new Runnable() {
                                @Override
                                public void run() {
                                    child.setAlpha(1f);
                                }
                            }).start();
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Adds the channel to the local library or removes it again. */
    void toggleLibrary(final Channel ch) {
        if (ch == null) {
            return;
        }
        if (store.has(ch.user)) {
            store.remove(ch.user, null);
            libChans = new ArrayList<>();
            libLoaded = false;
            toast("已从频道库移除");
            rebuild();
            return;
        }
        toast("正在缓存 @" + ch.user + " …");
        final String user = ch.user;
        pool.submit(new Runnable() {
            @Override
            public void run() {
                String feed = fetchFeed(user);
                Channel channel = TgParser.parseChannel(user, feed, feed);
                TgParser.Feed parsed = TgParser.parseMessages(user, feed);
                if (channel == null) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            toast("缓存失败，频道读不到");
                        }
                    });
                    return;
                }
                store.save(channel, parsed.messages);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        libChans = new ArrayList<>();
                        libLoaded = false;
                        toast("已加入频道库，消息缓存在本机");
                        rebuild();
                    }
                });
            }
        });
    }

    // --------------------------------------------------------- message card

    View messageCard(final Msg msg) {
        LinearLayout card = vbox();
        card.setBackground(panel(18f));
        card.setPadding(dp(prefs.compactRows ? 12 : 15), dp(prefs.compactRows ? 10 : 13),
                dp(prefs.compactRows ? 12 : 15), dp(prefs.compactRows ? 10 : 13));
        int gap = prefs.msgGapIdx == 0 ? 6 : prefs.msgGapIdx == 1 ? 10 : 16;
        LinearLayout.LayoutParams cp = lp(-1, -2);
        cp.topMargin = dp(gap);
        card.setLayoutParams(cp);
        if (msg.id > 0) {
            card.setTag(msg.id);
        }

        LinearLayout meta = hbox();
        View dot = new View(this);
        dot.setBackground(bg(C_ACCENT, 3f));
        meta.addView(dot, lp(dp(6), dp(6)));
        if (prefs.showTime) {
            TextView date = tv(TgParser.fmtDate(msg.date, prefs.time24), 10.5f, C_SUB, false);
            date.setPadding(dp(7), 0, 0, 0);
            meta.addView(date, lp(0, -2, 1f));
        } else {
            meta.addView(new View(this), lp(0, 1, 1f));
        }
        if (prefs.showViews && !msg.views.isEmpty()) {
            meta.addView(glyph(4, C_HINT, 13));
            meta.addView(tv(" " + msg.views, 10.5f, C_HINT, false));
        }
        card.addView(meta);

        final String imageUrl = !msg.photo.isEmpty() ? msg.photo : msg.videoThumb;
        if (!imageUrl.isEmpty() && !prefs.autoImg) {
            FrameLayout hidden = new FrameLayout(this);
            hidden.setBackground(bgOrGlass(C_CARD2, cr(12f)));
            TextView label = tv("图片已隐藏（省流模式）", 11.5f, C_HINT, false);
            label.setGravity(Gravity.CENTER);
            hidden.addView(label, new FrameLayout.LayoutParams(-1, dp(56)));
            hidden.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.sp.edit().putBoolean("autoImg", true).apply();
                    prefs.load();
                    rebuild();
                }
            });
            LinearLayout.LayoutParams p = lp(-1, -2);
            p.topMargin = dp(10);
            card.addView(hidden, p);
        }
        if (!imageUrl.isEmpty() && prefs.autoImg) {
            FrameLayout box = new FrameLayout(this);
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackgroundColor(C_CARD2);
            image.setClipToOutline(true);
            image.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(14));
                }
            });
            box.addView(image, new FrameLayout.LayoutParams(-1, -1));
            loadImg(imageUrl, image);
            if (msg.video) {
                FrameLayout play = new FrameLayout(this);
                play.setBackground(bg(0x99000000, 27f));
                play.addView(glyph(12, 0xFFFFFFFF, 18), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
                box.addView(play, new FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER));
            }
            TextView hint = tv(msg.video ? "点击播放" : "查看大图", 10f, 0xFFFFFFFF, true);
            hint.setGravity(Gravity.CENTER);
            hint.setBackground(bg(0x99000000, 10f));
            hint.setPadding(dp(8), dp(4), dp(8), dp(4));
            FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            hp.rightMargin = dp(9);
            hp.bottomMargin = dp(9);
            box.addView(hint, hp);
            int h = prefs.imgHeightIdx == 0 ? 150 : prefs.imgHeightIdx == 1 ? 196 : 260;
            LinearLayout.LayoutParams bp = lp(-1, dp(h));
            bp.topMargin = dp(10);
            card.addView(box, bp);
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (msg.video) {
                        playVideo(msg);
                    } else if (prefs.imgTapFull) {
                        showImageDialog(msg.photo);
                    }
                }
            });
        } else if (msg.video) {
            FrameLayout box = new FrameLayout(this);
            box.setBackground(grad(0xFF1B3A5C, 0xFF12283C, 16f));
            box.addView(glyph(12, 0xFFFFFFFF, 34), new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
            TextView label = tv("点开播放视频", 10.5f, 0xFFBBD9F0, false);
            label.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
            lp.topMargin = dp(64);
            box.addView(label, lp);
            LinearLayout.LayoutParams bp = lp(-1, dp(150));
            bp.topMargin = dp(10);
            card.addView(box, bp);
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    playVideo(msg);
                }
            });
        }

        if (!msg.docName.isEmpty()) {
            LinearLayout row = hbox();
            row.setBackground(bgOrGlass(C_CARD2, 14f));
            row.setPadding(dp(12), dp(11), dp(12), dp(11));
            FrameLayout iconBox = new FrameLayout(this);
            iconBox.setBackground(bg(wa(C_ACCENT, 34), 11f));
            iconBox.addView(glyph(11, C_ACCENT, 18), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
            row.addView(iconBox, lp(dp(38), dp(38)));
            LinearLayout texts = vbox();
            texts.setPadding(dp(10), 0, 0, 0);
            TextView name = tv(msg.docName, 13f, C_TEXT, true);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            texts.addView(name);
            texts.addView(tv(msg.docSize.isEmpty() ? "点击获取下载链接" : msg.docSize + " · 点击查看",
                    10.5f, C_SUB, false));
            row.addView(texts, lp(0, -2, 1f));
            row.addView(glyph(9, C_ACCENT, 15), lp(dp(15), dp(15)));
            LinearLayout.LayoutParams p = lp(-1, -2);
            p.topMargin = dp(10);
            card.addView(row, p);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    fileDialog(msg);
                }
            });
        }

        if (!msg.text.isEmpty()) {
            TextView body = new TextView(this);
            if (msg.sp == null) {
                msg.sp = fromHtml(msg.text);
            }
            body.setText(msg.sp);
            body.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                    prefs.fontSize == 0 ? 13.5f : prefs.fontSize == 1 ? 15f : 17f);
            body.setTextColor(C_TEXT);
            body.setLineSpacing(dp(4.5f), 1f);
            body.setMovementMethod(LinkMovementMethod.getInstance());
            body.setLinkTextColor(C_ACCENT);
            LinearLayout.LayoutParams p = lp(-1, -2);
            p.topMargin = dp(8);
            card.addView(body, p);
            body.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    copyMsg(msg);
                    return true;
                }
            });
            if (prefs.tapCopy) {
                body.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        copyMsg(msg);
                    }
                });
            }
        }

        LinearLayout foot = hbox();
        foot.setPadding(0, dp(10), 0, 0);
        if (!curLocal) {
            TextView view = tv("在 Telegram 中查看", 11f, C_ACCENT, false);
            if (prefs.msgOpenWeb) {
                foot.addView(view);
            }
            foot.addView(glyph(9, C_ACCENT, 12), lp(dp(12), dp(12)));
            foot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openInBrowser(tg(TgParser.nz(msg.single).isEmpty() ? curUser : msg.single));
                }
            });
        } else {
            foot.addView(tv("本机频道库 · 已缓存", 10.5f, C_HINT, false));
        }
        card.addView(foot);
        return card;
    }

    void copyMsg(Msg msg) {
        if (prefs.copySource) {
            copy(TgParser.strip(msg.text) + "\n\n—— "
                    + (cur == null || TgParser.nz(cur.title).isEmpty() ? "@" + curUser : cur.title)
                    + "\n" + (msg.single.isEmpty() ? tg(curUser) : "https://t.me/" + msg.single));
        } else {
            copy(msg.text);
        }
    }

    // ------------------------------------------------------------- dialogs

    void showImageDialog(final String url) {
        try {
            final android.app.Dialog dialog = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            FrameLayout frame = new FrameLayout(this);
            frame.setBackgroundColor(0xFF000000);
            final ZoomView zoom = new ZoomView(this);
            frame.addView(zoom, new FrameLayout.LayoutParams(-1, -1));
            final TextView loading = tv("正在加载图片…", 13f, 0xFF9FB1C1, false);
            loading.setGravity(Gravity.CENTER);
            frame.addView(loading, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
            FrameLayout closeBox = new FrameLayout(this);
            closeBox.setBackground(bg(0x66000000, 19f));
            closeBox.addView(glyph(6, 0xFFFFFFFF, 17), new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER));
            FrameLayout.LayoutParams cpl = new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.TOP | Gravity.END);
            cpl.rightMargin = dp(14);
            cpl.topMargin = dp(22);
            frame.addView(closeBox, cpl);
            closeBox.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                }
            });
            TextView save = tv("保存图片", 12f, 0xFFFFFFFF, true);
            save.setGravity(Gravity.CENTER);
            save.setBackground(bg(0xCC000000, 18f));
            save.setPadding(dp(18), dp(9), dp(18), dp(9));
            FrameLayout.LayoutParams spl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            spl.bottomMargin = dp(34);
            frame.addView(save, spl);
            save.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    saveUrl(url, "tg_" + System.currentTimeMillis() + guessExt(url));
                }
            });
            dialog.setContentView(frame);
            dialog.show();
            pool.submit(new Runnable() {
                @Override
                public void run() {
                    Bitmap bmp = imgCache.get(url);
                    if (bmp == null) {
                        bmp = download(url);
                        if (bmp != null) {
                            imgCache.put(url, bmp);
                        }
                    }
                    final Bitmap result = bmp;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (result != null) {
                                zoom.setBitmap(result);
                                loading.setVisibility(View.GONE);
                            } else {
                                loading.setText("图片加载失败");
                            }
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            toast("无法打开图片");
        }
    }

    String guessExt(String url) {
        try {
            int q = url.indexOf('?');
            if (q > 0) {
                url = url.substring(0, q);
            }
            int dot = url.lastIndexOf('.');
            return (dot <= 0 || url.length() - dot > 6) ? ".jpg" : url.substring(dot);
        } catch (Throwable ignored) {
            return ".jpg";
        }
    }

    void playVideo(final Msg msg) {
        if (msg.videoUrl != null && !msg.videoUrl.isEmpty()) {
            showVideoDialog(msg.videoUrl);
            return;
        }
        toast("正在解析视频地址…");
        pool.submit(new Runnable() {
            @Override
            public void run() {
                final String url = resolveMediaUrl(msg.single, true);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (url == null || url.isEmpty()) {
                            toast("该视频没有公开直链，可在 Telegram 中播放");
                        } else {
                            showVideoDialog(url);
                        }
                    }
                });
            }
        });
    }

    void showVideoDialog(final String url) {
        try {
            final android.app.Dialog dialog = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            FrameLayout frame = new FrameLayout(this);
            frame.setBackgroundColor(0xFF000000);
            final android.widget.VideoView video = new android.widget.VideoView(this);
            android.widget.MediaController controller = new android.widget.MediaController(this);
            controller.setAnchorView(video);
            video.setMediaController(controller);
            frame.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            final TextView state = tv("正在加载视频…", 13f, 0xFF9FB1C1, false);
            state.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
            slp.bottomMargin = dp(90);
            frame.addView(state, slp);
            FrameLayout closeBox = new FrameLayout(this);
            closeBox.setBackground(bg(0x66000000, 19f));
            closeBox.addView(glyph(6, 0xFFFFFFFF, 17), new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER));
            FrameLayout.LayoutParams cpl = new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.TOP | Gravity.END);
            cpl.rightMargin = dp(14);
            cpl.topMargin = dp(22);
            frame.addView(closeBox, cpl);
            closeBox.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                }
            });
            video.setOnPreparedListener(new android.media.MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(android.media.MediaPlayer mp) {
                    state.setVisibility(View.GONE);
                    mp.setLooping(false);
                    video.start();
                }
            });
            video.setOnErrorListener(new android.media.MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(android.media.MediaPlayer mp, int what, int extra) {
                    return fallbackToDownload(url, video, state);
                }
            });
            // Some devices never report an error: they just sit in the preparing
            // state. Give direct playback a few seconds, then download instead.
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (video.isPlaying() || state.getVisibility() == View.GONE) {
                        return;
                    }
                    fallbackToDownload(url, video, state);
                }
            }, 6000L);
            video.setVideoURI(Uri.parse(url));
            dialog.setContentView(frame);
            dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override
                public void onDismiss(DialogInterface d) {
                    try {
                        video.stopPlayback();
                    } catch (Throwable ignored) {
                    }
                }
            });
            dialog.show();
            TextView browser = tv("用浏览器打开", 12f, 0xFFFFFFFF, true);
            browser.setGravity(Gravity.CENTER);
            browser.setBackground(bg(0xCC000000, 18f));
            browser.setPadding(dp(18), dp(9), dp(18), dp(9));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            blp.bottomMargin = dp(30);
            frame.addView(browser, blp);
            browser.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openInBrowser(url);
                }
            });
        } catch (Throwable ignored) {
            toast("无法播放该视频");
        }
    }

    /** Finds a direct video or file link inside a post's embed page. */
    String resolveMediaUrl(String single, boolean video) {
        if (single == null || single.isEmpty()) {
            return null;
        }
        try {
            String html = Net.get(tg(single + "?embed=1&mode=tme"));
            if (html == null) {
                html = Net.get(tg(single + "?embed=1"));
            }
            if (html == null) {
                html = Net.get(tg(single));
            }
            if (html == null && !prefs.apiBase.isEmpty()) {
                html = Net.get(prefs.apiBase + "/api/tg?path=" + Uri.encode(single + "?embed=1"));
            }
            return TgParser.mediaUrl(html, video);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Downloads a video through the app's HTTP stack, then plays it from disk. */
    void playByDownload(final String url, final android.widget.VideoView video, final TextView state) {
        final File cache = new File(getCacheDir(), "vid_" + Math.abs(url.hashCode()) + ".mp4");
        if (cache.exists() && cache.length() > 1024) {
            startLocalVideo(cache, video, state);
            return;
        }
        pool.submit(new Runnable() {
            @Override
            public void run() {
                java.net.HttpURLConnection c = null;
                FileOutputStream out = null;
                try {
                    c = Net.connect(url, 15000, 30000);
                    if (c.getResponseCode() >= 400) {
                        throw new java.io.IOException("服务器返回 HTTP " + c.getResponseCode());
                    }
                    InputStream in = c.getInputStream();
                    out = new FileOutputStream(cache);
                    byte[] buf = new byte[32768];
                    long total = 0;
                    long last = 0;
                    while (true) {
                        int n = in.read(buf);
                        if (n <= 0) {
                            break;
                        }
                        out.write(buf, 0, n);
                        total += n;
                        long now = System.currentTimeMillis();
                        if (now - last > 500) {
                            last = now;
                            final long done = total;
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    state.setText("正在下载视频… " + fmtSize(done));
                                }
                            });
                        }
                    }
                    out.flush();
                    out.close();
                    out = null;
                    in.close();
                    if (total <= 0) {
                        throw new java.io.IOException("服务器返回 0 字节");
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            startLocalVideo(cache, video, state);
                        }
                    });
                } catch (final Throwable th) {
                    if (out != null) {
                        try {
                            out.close();
                        } catch (Throwable ignored) {
                        }
                    }
                    try {
                        cache.delete();
                    } catch (Throwable ignored) {
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            state.setVisibility(View.VISIBLE);
                            state.setText("这个视频解不了\n（可能是需要登录的私有内容）");
                        }
                    });
                } finally {
                    if (c != null) {
                        try {
                            c.disconnect();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        });
    }

    /**
     * Direct playback failed (no decoder, or no route through the proxy).
     * Downloads the file with the app's own HTTP stack and plays it locally.
     */
    boolean fallbackToDownload(String url, android.widget.VideoView video, TextView state) {
        if ("error".equals(state.getTag())) {
            state.setVisibility(View.VISIBLE);
            state.setText("这个视频播放不了\n（可能是需要登录的私有内容）");
            return true;
        }
        state.setTag("error");
        state.setVisibility(View.VISIBLE);
        state.setText("直连播放失败，正在下载到本地播放…");
        try {
            video.stopPlayback();
        } catch (Throwable ignored) {
        }
        playByDownload(url, video, state);
        return true;
    }

    void startLocalVideo(File file, final android.widget.VideoView video, final TextView state) {
        try {
            state.setText("正在打开本地视频…");
            video.setVideoPath(file.getAbsolutePath());
            video.setOnPreparedListener(new android.media.MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(android.media.MediaPlayer mp) {
                    state.setVisibility(View.GONE);
                    mp.setLooping(false);
                    video.start();
                }
            });
            video.setOnErrorListener(new android.media.MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(android.media.MediaPlayer mp, int what, int extra) {
                    state.setVisibility(View.VISIBLE);
                    state.setText("本地播放失败：当前系统缺少视频解码器");
                    return true;
                }
            });
            video.requestFocus();
            video.start();
        } catch (Throwable th) {
            state.setText("本地播放失败：" + th);
        }
    }

    void fileDialog(final Msg msg) {
        try {
            LinearLayout body = vbox();
            body.setPadding(dp(20), dp(16), dp(20), dp(6));
            LinearLayout top = hbox();
            FrameLayout iconBox = new FrameLayout(this);
            iconBox.setBackground(bg(wa(C_ACCENT, 34), 12f));
            iconBox.addView(glyph(11, C_ACCENT, 20), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
            top.addView(iconBox, lp(dp(44), dp(44)));
            TextView name = tv(msg.docName, 14.5f, C_TEXT, true);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            LinearLayout.LayoutParams np = lp(0, -2, 1f);
            np.leftMargin = dp(12);
            top.addView(name, np);
            body.addView(top);
            final TextView state = tv("", 10.5f, C_SUB, false);
            state.setPadding(0, dp(10), 0, dp(2));
            String prefix = msg.docSize.isEmpty() ? "" : msg.docSize + " · ";
            state.setText(prefix + "公开预览页一般不直接给出文件直链，可先点「解析直链」尝试提取。");
            state.setLineSpacing(dp(3), 1f);
            body.addView(state);
            LinearLayout buttons = hbox();
            buttons.setPadding(0, dp(14), 0, dp(6));
            final TextView parse = pillButton("解析直链", C_ACCENT, 0xFFFFFFFF);
            TextView copyLink = pillButton("复制消息链接", wa(C_ACCENT, 34), C_ACCENT);
            buttons.addView(parse, lp(0, -2, 1f));
            LinearLayout.LayoutParams cp = lp(0, -2, 1f);
            cp.leftMargin = dp(10);
            buttons.addView(copyLink, cp);
            body.addView(buttons);
            new AlertDialog.Builder(this).setTitle("文件").setView(body)
                    .setPositiveButton("关闭", null).show();
            copyLink.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String link = "https://t.me/" + msg.single;
                    try {
                        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                                .setPrimaryClip(ClipData.newPlainText("tg", link));
                        toast("已复制：" + link);
                    } catch (Throwable ignored) {
                    }
                }
            });
            parse.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (msg.docUrl != null && !msg.docUrl.isEmpty()) {
                        saveUrl(msg.docUrl, msg.docName.isEmpty() ? "tg_file" : msg.docName);
                        return;
                    }
                    state.setText("正在解析直链…");
                    parse.setEnabled(false);
                    pool.submit(new Runnable() {
                        @Override
                        public void run() {
                            final String url = resolveMediaUrl(msg.single, false);
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    parse.setEnabled(true);
                                    if (url != null && !url.isEmpty()) {
                                        msg.docUrl = url;
                                        state.setText("已获取直链，开始下载：\n" + url);
                                        saveUrl(url, msg.docName.isEmpty() ? "tg_file" : msg.docName);
                                        parse.setText("重新下载");
                                    } else {
                                        state.setText("没有解析到公开直链（Telegram 的文件需登录后才能下载）。\n"
                                                + "可复制消息链接，在 Telegram 里打开该消息后另存。");
                                    }
                                }
                            });
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            toast("打开失败");
        }
    }

    // ----------------------------------------------------------- downloads

    void saveUrl(String url, String name) {
        if (prefs.wifiOnly && onMobileData()) {
            toast("已开启「仅 WiFi 下载」，当前是移动数据");
            return;
        }
        try {
            String fileName = uniqueName(name);
            final Dl dl = new Dl();
            dl.name = fileName;
            dl.url = url;
            dl.file = new File(dlDir(), fileName);
            dls.add(dl);
            toast("开始下载：" + fileName);
            if ("downloads".equals(screen)) {
                rebuild();
            }
            pool.submit(new Runnable() {
                @Override
                public void run() {
                    runDownload(dl);
                }
            });
        } catch (Throwable th) {
            toast("下载启动失败：" + th.getMessage());
        }
    }

    void runDownload(final Dl dl) {
        pool.submit(new Runnable() {
            @Override
            public void run() {
                java.net.HttpURLConnection c = null;
                FileOutputStream out = null;
                try {
                    if (dl.cancel) {
                        throw new IllegalStateException("已取消");
                    }
                    c = Net.connect(dl.url, 15000, 30000);
                    int code = c.getResponseCode();
                    if (code >= 400) {
                        throw new java.io.IOException("服务器返回 HTTP " + code);
                    }
                    dl.total = c.getContentLength();
                    InputStream in = c.getInputStream();
                    out = new FileOutputStream(dl.file);
                    byte[] buf = new byte[16384];
                    long total = 0;
                    long lastPost = 0;
                    while (true) {
                        int n = in.read(buf);
                        if (n <= 0) {
                            out.flush();
                            out.close();
                            out = null;
                            in.close();
                            if (total <= 0) {
                                throw new java.io.IOException("服务器返回 0 字节（这个链接可能已失效或需要登录）");
                            }
                            dl.done = total;
                            dl.state = "done";
                            finishDownload(dl, null);
                            return;
                        }
                        if (dl.cancel) {
                            throw new IllegalStateException("已取消");
                        }
                        out.write(buf, 0, n);
                        total += n;
                        dl.done = total;
                        long now = System.currentTimeMillis();
                        if (now - lastPost > 600) {
                            postDownloadProgress();
                            lastPost = now;
                        }
                    }
                } catch (Throwable th) {
                    dl.state = "error";
                    dl.err = th.getMessage() != null ? th.getMessage() : String.valueOf(th);
                    if (out != null) {
                        try {
                            out.close();
                        } catch (Throwable ignored) {
                        }
                    }
                    if (dl.file != null) {
                        try {
                            dl.file.delete();
                        } catch (Throwable ignored) {
                        }
                    }
                    finishDownload(dl, dl.err);
                } finally {
                    if (c != null) {
                        try {
                            c.disconnect();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        });
    }

    void postDownloadProgress() {
        ui.post(new Runnable() {
            @Override
            public void run() {
                long now = System.currentTimeMillis();
                if ("downloads".equals(screen) && now - lastDlPost > 700) {
                    lastDlPost = now;
                    rebuild();
                }
            }
        });
    }

    void finishDownload(final Dl dl, final String err) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if ("downloads".equals(screen)) {
                    rebuild();
                    return;
                }
                if (err == null) {
                    toast("下载完成：" + dl.name + "（设置 → 下载中心）");
                    if (prefs.autoInstall && dl.file != null && isApk(dl.file)) {
                        installApk(dl.file);
                    }
                } else {
                    toast("下载失败：" + err);
                }
            }
        });
    }

    void cancelDownload(Dl dl) {
        dl.cancel = true;
        dl.state = "error";
        dl.err = "已取消";
        try {
            if (dl.file != null) {
                dl.file.delete();
            }
        } catch (Throwable ignored) {
        }
        rebuild();
    }

    void installApk(File file) {
        if (file == null || !file.exists() || file.length() == 0) {
            toast("文件不存在或为空，请重新下载");
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                new AlertDialog.Builder(this)
                        .setTitle("需要允许安装应用")
                        .setMessage("系统默认不允许本应用安装 APK。请在接下来的设置里打开「允许来自此来源的应用」，"
                                + "然后回来再点一次安装。")
                        .setPositiveButton("去设置", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                try {
                                    startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                                            Uri.parse("package:" + getPackageName())));
                                } catch (Throwable ignored) {
                                    toast("请手动到系统设置里允许安装未知应用");
                                }
                            }
                        })
                        .setNegativeButton("取消", null).show();
                return;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW);
            Uri uri;
            if (Build.VERSION.SDK_INT >= 24) {
                uri = MiniProvider.uriFor(file);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                uri = Uri.fromFile(file);
            }
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable th) {
            toast("打不开安装器：" + th.getMessage());
        }
    }

    void openAnyFile(File file) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            Uri uri;
            if (Build.VERSION.SDK_INT >= 24) {
                uri = MiniProvider.uriFor(file);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                uri = Uri.fromFile(file);
            }
            intent.setDataAndType(uri, getContentResolver().getType(uri));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable ignored) {
            toast("没有能打开这个文件的应用");
        }
    }

    void confirmDeleteFile(final File file) {
        try {
            new AlertDialog.Builder(this)
                    .setTitle("删除文件")
                    .setMessage("确定删除「" + file.getName() + "」吗？删除后不可恢复。")
                    .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            if (!file.delete()) {
                                toast("删除失败（可能是系统下载目录里的文件）");
                                return;
                            }
                            toast("已删除");
                            rebuild();
                        }
                    })
                    .setNegativeButton("取消", null).show();
        } catch (Throwable ignored) {
            toast("操作失败");
        }
    }

    View buildDownloads() {
        LinearLayout page = vbox();
        page.setPadding(dp(18), dp(18), dp(18), dp(18));
        TextView back = tv("‹ 设置", 13f, C_ACCENT, true);
        back.setPadding(0, 0, 0, dp(10));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                screen = "settings";
                rebuild();
            }
        });
        page.addView(back);
        page.addView(tv("下载中心", 22f, C_TEXT, true));
        ArrayList<File> files = dlFiles();
        TextView sub = tv(files.isEmpty()
                ? "本应用下载的文件都会出现在这里，点一下即可安装或打开"
                : "共 " + files.size() + " 个文件 · 点一下安装/打开 · 长按删除", 11.5f, C_SUB, false);
        sub.setPadding(0, dp(3), 0, 0);
        page.addView(sub);

        LinearLayout tools = hbox();
        tools.setPadding(0, dp(14), 0, 0);
        TextView refresh = pillButton("刷新列表", wa(C_ACCENT, 34), C_ACCENT);
        refresh.setBackground(bgOrGlass(wa(C_ACCENT, 34), 12f));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rebuild();
            }
        });
        tools.addView(refresh);
        TextView clear = pillButton("清空下载", wa(Theme.C_RED, 34), Theme.C_RED);
        clear.setBackground(bgOrGlass(wa(Theme.C_RED, 34), 12f));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.leftMargin = dp(8);
        clear.setLayoutParams(cp);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dlFiles().isEmpty()) {
                    toast("还没有下载过文件");
                    return;
                }
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("清空下载")
                        .setMessage("会删除下载中心里本应用保存的所有文件，确定吗？")
                        .setPositiveButton("全部删除", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                int n = 0;
                                for (File f : dlFiles()) {
                                    if (f.delete()) {
                                        n++;
                                    }
                                }
                                toast("已删除 " + n + " 个文件");
                                rebuild();
                            }
                        })
                        .setNegativeButton("取消", null).show();
            }
        });
        tools.addView(clear, cp);
        page.addView(tools);

        ArrayList<Dl> active = new ArrayList<>();
        for (Dl d : dls) {
            if (!"done".equals(d.state)) {
                active.add(d);
            }
        }
        if (!active.isEmpty()) {
            page.addView(sectionTitle("正在下载"));
            LinearLayout box = groupCard();
            for (int i = 0; i < active.size(); i++) {
                if (i > 0) {
                    box.addView(divider());
                }
                box.addView(downloadRow(active.get(i)));
            }
            page.addView(box);
        }
        if (files.isEmpty()) {
            page.addView(sectionTitle("暂无下载"));
            LinearLayout card = card();
            card.addView(tv("还没有文件", 15f, C_TEXT, true));
            TextView hint = tv("在频道里点开文件消息，选「下载」，完成后回到这里就能安装或查看。"
                    + "APK 安装包会直接显示「安装」。", 12f, C_SUB, false);
            hint.setPadding(0, dp(8), 0, 0);
            hint.setLineSpacing(dp(3), 1f);
            card.addView(hint);
            page.addView(card);
        } else {
            page.addView(sectionTitle("已下载"));
            LinearLayout box = groupCard();
            for (int i = 0; i < files.size(); i++) {
                if (i > 0) {
                    box.addView(divider());
                }
                box.addView(fileRow(files.get(i)));
            }
            page.addView(box);
        }
        page.addView(sectionTitle("说明"));
        LinearLayout note = card();
        TextView text = tv("文件保存在应用专属目录，卸载应用会一起清除。"
                + "系统下载目录里已有的 APK 也会一并显示（仅安卓 9 及以下可能读取不完全）。", 11.5f, C_HINT, false);
        text.setLineSpacing(dp(3), 1f);
        note.addView(text);
        page.addView(note);
        return scroller(page);
    }

    View downloadRow(final Dl dl) {
        LinearLayout row = vbox();
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout top = hbox();
        top.addView(tv(dl.name, 13f, C_TEXT, false), lp(0, -2, 1f));
        boolean failed = "error".equals(dl.state);
        String size;
        if (failed) {
            size = "失败";
        } else if (dl.total > 0) {
            size = Math.min(100, (int) (dl.done * 100 / dl.total)) + "%";
        } else {
            size = fmtSize(dl.done);
        }
        TextView pct = tv(size, 11.5f, failed ? Theme.C_RED : C_ACCENT, true);
        pct.setPadding(dp(8), 0, dp(8), 0);
        top.addView(pct);
        TextView cancel = tv(failed ? "移除" : "取消", 11.5f, C_HINT, false);
        cancel.setPadding(dp(6), dp(3), dp(6), dp(3));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!"error".equals(dl.state)) {
                    cancelDownload(dl);
                } else {
                    dls.remove(dl);
                    rebuild();
                }
            }
        });
        top.addView(cancel);
        row.addView(top);
        if (failed) {
            TextView err = tv(TgParser.nz(dl.err), 10.5f, C_HINT, false);
            err.setPadding(0, dp(6), 0, 0);
            err.setLineSpacing(dp(2), 1f);
            row.addView(err);
        } else {
            android.widget.ProgressBar bar = new android.widget.ProgressBar(this, null, 16842872);
            bar.setMax(1000);
            bar.setProgress(dl.total > 0 ? (int) (dl.done * 1000 / dl.total) : 0);
            if (dl.total <= 0) {
                bar.setIndeterminate(true);
            }
            LinearLayout.LayoutParams bp = lp(-1, dp(4));
            bp.topMargin = dp(9);
            row.addView(bar, bp);
            TextView detail = tv(fmtSize(dl.done) + (dl.total > 0 ? " / " + fmtSize(dl.total) : "") + " · 正在写入",
                    10.5f, C_HINT, false);
            detail.setPadding(0, dp(6), 0, 0);
            row.addView(detail);
        }
        return row;
    }

    View fileRow(final File file) {
        LinearLayout row = hbox();
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        boolean apk = isApk(file);
        TextView badge = tv(apk ? "APK" : fileKind(file).substring(0, 1), 10.5f, 0xFFFFFFFF, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(grad(apk ? C_ACCENT : C_ACCENT2, wa(apk ? C_ACCENT2 : C_ACCENT, 204), 10f));
        row.addView(badge, lp(dp(38), dp(38)));
        LinearLayout texts = vbox();
        LinearLayout.LayoutParams tp = lp(0, -2, 1f);
        tp.leftMargin = dp(11);
        tp.rightMargin = dp(8);
        texts.addView(tv(file.getName(), 13f, C_TEXT, false));
        texts.addView(tv(fileKind(file) + " · " + fmtSize(file.length()) + " · "
                + new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(file.lastModified())),
                10.5f, C_HINT, false));
        row.addView(texts, tp);
        TextView action = tv(apk ? "安装" : "打开", 12f, apk ? 0xFFFFFFFF : C_ACCENT, true);
        action.setGravity(Gravity.CENTER);
        action.setBackground(apk ? grad(C_ACCENT, C_ACCENT2, 10f) : bgOrGlass(wa(C_ACCENT, 34), 10f));
        action.setPadding(dp(13), dp(8), dp(13), dp(8));
        action.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isApk(file)) {
                    installApk(file);
                } else {
                    openAnyFile(file);
                }
            }
        });
        row.addView(action);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isApk(file)) {
                    installApk(file);
                } else {
                    openAnyFile(file);
                }
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                confirmDeleteFile(file);
                return true;
            }
        });
        return row;
    }

    // ------------------------------------------------------------ my page

    View buildMine() {
        LinearLayout page = vbox();
        page.setPadding(dp(18), dp(18), dp(18), dp(18));
        LinearLayout profile = vbox();
        profile.setBackground(grad(C_ACCENT, C_ACCENT2, 22f));
        profile.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout row = hbox();
        row.addView(avatar(null, prefs.nick, dp(62)));
        LinearLayout texts = vbox();
        texts.setPadding(dp(14), 0, 0, 0);
        texts.addView(tv(prefs.nick, 18.5f, 0xFFFFFFFF, true));
        TextView sub = tv("本地账户 · 无需登录", 11.5f, 0xD9FFFFFF, false);
        sub.setPadding(0, dp(4), 0, 0);
        texts.addView(sub);
        row.addView(texts, lp(0, -2, 1f));
        TextView edit = tv("编辑", 11.5f, 0xFFFFFFFF, true);
        edit.setGravity(Gravity.CENTER);
        edit.setBackground(bg(0x33FFFFFF, 10f));
        edit.setPadding(dp(13), dp(8), dp(13), dp(8));
        edit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editNick();
            }
        });
        row.addView(edit);
        profile.addView(row);
        page.addView(profile);

        LinearLayout stats = hbox();
        stats.setLayoutParams(lpTop(12));
        addStat(stats, String.valueOf(prefs.favs.size()), "收藏频道");
        addStat(stats, String.valueOf(prefs.recents.size()), "最近访问");
        addStat(stats, prefs.historyOn ? String.valueOf(prefs.hist.size()) : "—", "搜索记录");
        page.addView(stats);

        page.addView(sectionTitle("个性化"));
        LinearLayout box = groupCard();
        box.addView(actionRow("我的资料", "昵称：" + prefs.nick, new Runnable() {
            @Override
            public void run() {
                editNick();
            }
        }));
        box.addView(divider());
        box.addView(actionRow("聊天与显示设置", "主题、字号、头像、阅读量", new Runnable() {
            @Override
            public void run() {
                screen = "settings";
                rebuild();
            }
        }));
        box.addView(divider());
        box.addView(actionRow("我的频道库", libChans.isEmpty() ? "暂无，进入频道点「加入频道库」"
                : "共 " + libChans.size() + " 个 · 消息缓存在本机", new Runnable() {
            @Override
            public void run() {
                toast(libChans.isEmpty() ? "还没有加入任何频道" : "在首页「我的频道库」里可以看到");
            }
        }));
        box.addView(divider());
        box.addView(actionRow("下载中心", dlFiles().isEmpty() ? "暂无下载" : "共 " + dlFiles().size() + " 个文件",
                new Runnable() {
                    @Override
                    public void run() {
                        screen = "downloads";
                        rebuild();
                    }
                }));
        page.addView(box);

        if (!prefs.favs.isEmpty()) {
            page.addView(sectionTitle("收藏频道"));
            for (Channel ch : prefs.favs) {
                page.addView(channelRow(ch));
            }
        }
        if (!prefs.recents.isEmpty()) {
            page.addView(sectionTitle("最近访问"));
            for (int i = 0; i < Math.min(prefs.recents.size(), 6); i++) {
                page.addView(channelRow(prefs.recents.get(i)));
            }
        }
        TextView version = tv("Telegram - Login-free 1.6 · 仅浏览公开频道，不存储账号信息", 10.5f, C_HINT, false);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, dp(28), 0, dp(6));
        page.addView(version);
        return scroller(page);
    }

    void addStat(LinearLayout parent, String value, String label) {
        LinearLayout box = vbox();
        box.setGravity(Gravity.CENTER);
        box.setBackground(strokeBg(C_CARD, 16f, C_LINE));
        box.setPadding(0, dp(13), 0, dp(13));
        TextView v = tv(value, 18f, C_ACCENT, true);
        v.setGravity(Gravity.CENTER);
        box.addView(v);
        TextView l = tv(label, 10.5f, C_SUB, false);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, dp(4), 0, 0);
        box.addView(l);
        LinearLayout.LayoutParams p = lp(0, -2, 1f);
        if (parent.getChildCount() < 2) {
            p.rightMargin = dp(9);
        }
        parent.addView(box, p);
    }

    void editNick() {
        try {
            final EditText box = new EditText(this);
            box.setText(prefs.nick);
            box.setSingleLine(true);
            box.setTextColor(C_TEXT);
            box.setHintTextColor(C_HINT);
            box.setPadding(dp(20), dp(12), dp(20), dp(12));
            new AlertDialog.Builder(this).setTitle("修改昵称").setView(box)
                    .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            String name = box.getText().toString().trim();
                            if (!name.isEmpty()) {
                                prefs.nick = name;
                                prefs.sp.edit().putString("nick", name).apply();
                                rebuild();
                            }
                        }
                    })
                    .setNegativeButton("取消", null).show();
        } catch (Throwable ignored) {
            toast("打开失败");
        }
    }

    // ---------------------------------------------------------- settings

    View buildSettings() {
        LinearLayout page = vbox();
        page.setPadding(dp(18), dp(18), dp(18), dp(18));
        page.addView(tv("设置", 22f, C_TEXT, true));
        TextView sub = tv("外观、阅读、隐私与网络偏好", 11.5f, C_SUB, false);
        sub.setPadding(0, dp(3), 0, 0);
        page.addView(sub);

        page.addView(sectionTitle("个性化"));
        LinearLayout g0 = groupCard();
        g0.addView(actionRow("个性化设置", bgLabel() + " · 圆角" + crLabel() + " · 强调色" + accentLabel(),
                new Runnable() {
                    @Override
                    public void run() {
                        screen = "personalize";
                        rebuild();
                    }
                }));
        page.addView(g0);

        page.addView(sectionTitle("外观"));
        LinearLayout g1 = groupCard();
        g1.addView(boolRow("深色模式", "夜间主题，护眼省电", prefs.dark, "dark", null));
        g1.addView(divider());
        LinearLayout fontBox = vbox();
        fontBox.setPadding(dp(12), dp(12), dp(12), dp(13));
        fontBox.addView(tv("消息字号", 14.5f, C_TEXT, false));
        LinearLayout fontRow = hbox();
        fontRow.setPadding(0, dp(10), 0, 0);
        String[] fontNames = {"小", "中", "大"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            boolean on = prefs.fontSize == i;
            TextView t = tv(fontNames[i], 12.5f, on ? 0xFFFFFFFF : C_SUB, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(on ? grad(C_ACCENT, C_ACCENT2, 10f) : bgOrGlass(C_CARD2, 10f));
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.sp.edit().putInt("font", idx).apply();
                    prefs.load();
                    rebuild();
                }
            });
            LinearLayout.LayoutParams p = lp(0, dp(36), 1f);
            p.rightMargin = i < 2 ? dp(8) : 0;
            fontRow.addView(t, p);
        }
        fontBox.addView(fontRow);
        g1.addView(fontBox);
        page.addView(g1);

        page.addView(sectionTitle("交互与动画"));
        LinearLayout g2 = groupCard();
        g2.addView(boolRow("页面过渡动画", "切换页面时淡入上浮", prefs.pageAnim, "pageAnim", null));
        g2.addView(divider());
        g2.addView(segRow("动画时长", new String[]{"舒缓", "标准", "干脆"}, prefs.animSpeedIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("animSpeed", i).apply();
                prefs.load();
                rebuild();
            }
        }));
        g2.addView(divider());
        g2.addView(boolRow("双击页面回到顶部", "在页面上双击，列表立刻回顶", prefs.dblTop, "dblTop", null));
        g2.addView(divider());
        g2.addView(segRow("启动后打开", new String[]{"聊天", "我的", "设置"}, prefs.startScreenIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("startScreen", i).apply();
                prefs.load();
                toast("下次启动进入：" + (i == 0 ? "聊天" : i == 1 ? "我的" : "设置"));
                rebuild();
            }
        }));
        page.addView(g2);

        page.addView(sectionTitle("列表与卡片"));
        LinearLayout g3 = groupCard();
        g3.addView(boolRow("卡片投影", "关闭后卡片变纯平，更省性能", prefs.cardShadow, "cardShadow", null));
        g3.addView(divider());
        g3.addView(boolRow("显示分隔线", "卡片内各行之间的细分隔线", prefs.showDividers, "dividers", null));
        g3.addView(divider());
        g3.addView(boolRow("紧凑列表", "缩小行距，一屏能看更多", prefs.compactRows, "compact", null));
        g3.addView(divider());
        g3.addView(boolRow("显示消息时间", "每条消息左上角的时间", prefs.showTime, "showTime", null));
        g3.addView(divider());
        g3.addView(boolRow("显示订阅数", "频道页头部的订阅人数", prefs.showSubs, "showSubs", null));
        g3.addView(divider());
        g3.addView(boolRow("消息由新到旧", "关闭则按时间从旧到新排列", prefs.orderNewFirst, "orderNewFirst", null));
        page.addView(g3);

        page.addView(sectionTitle("内容加载"));
        LinearLayout g4 = groupCard();
        g4.addView(boolRow("自动加载图片", "关闭后图片显示为「已隐藏」占位，省流量", prefs.autoImg, "autoImg", null));
        g4.addView(divider());
        int histIdx = prefs.histMax >= 100 ? 2 : prefs.histMax >= PAGE_SIZE ? 1 : 0;
        g4.addView(segRow("搜索历史上限", new String[]{"20 条", "50 条", "100 条"}, histIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("histMax", i == 0 ? 20 : i == 1 ? PAGE_SIZE : 100).apply();
                prefs.load();
                toast("历史上限：" + prefs.histMax + " 条");
                rebuild();
            }
        }));
        page.addView(g4);

        page.addView(sectionTitle("界面细节"));
        LinearLayout g5 = groupCard();
        g5.addView(boolRow("Dock 显示文字", "关闭后只留图标，更简洁", prefs.dockLabels, "dockLabels", null));
        g5.addView(divider());
        g5.addView(boolRow("Dock 悬浮", "关闭后贴到底边", prefs.dockFloat, "dockFloat", null));
        g5.addView(divider());
        g5.addView(boolRow("顶栏应用图标", "聊天页左上角的 App 图标", prefs.showLogo, "showLogo", null));
        g5.addView(divider());
        g5.addView(boolRow("「免登录」角标", "右上角的小胶囊标签", prefs.showChip, "showChip", null));
        g5.addView(divider());
        g5.addView(boolRow("频道消息统计", "「共 N 条消息」那行", prefs.showCount, "showCount", null));
        g5.addView(divider());
        g5.addView(segRow("消息间距", new String[]{"紧凑", "标准", "宽松"}, prefs.msgGapIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("msgGap", i).apply();
                prefs.load();
                rebuild();
            }
        }));
        g5.addView(divider());
        g5.addView(segRow("图片高度", new String[]{"矮", "标准", "高"}, prefs.imgHeightIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("imgHeight", i).apply();
                prefs.load();
                rebuild();
            }
        }));
        page.addView(g5);

        page.addView(sectionTitle("阅读与行为"));
        LinearLayout g6 = groupCard();
        g6.addView(boolRow("点图片看大图", "关闭后点图片不再弹出大图", prefs.imgTapFull, "imgTapFull", null));
        g6.addView(divider());
        g6.addView(boolRow("首页显示收藏", "收藏过的频道出现在主页", prefs.showFavs, "showFavs", null));
        g6.addView(divider());
        g6.addView(boolRow("首页显示最近访问", "最近打开过的频道", prefs.showRecents, "showRecents", null));
        g6.addView(divider());
        g6.addView(boolRow("首页显示搜索历史", "搜过的频道名", prefs.showHist, "showHist", null));
        g6.addView(divider());
        g6.addView(boolRow("滚到底自动加载", "频道页滑到底自动载入更早消息", prefs.autoMore, "autoMore", null));
        g6.addView(divider());
        g6.addView(boolRow("返回键先回顶部", "列表不在顶部时，返回键先回到顶上", prefs.backToTop, "backToTop", null));
        g6.addView(divider());
        g6.addView(boolRow("显示滚动条", "长列表右侧的滚动指示条", prefs.scrollbar, "scrollbar", null));
        g6.addView(divider());
        g6.addView(boolRow("「在 Telegram 中查看」", "每条消息底部那个跳转链接", prefs.msgOpenWeb, "msgOpenWeb", null));
        g6.addView(divider());
        g6.addView(boolRow("复制时附带来源", "复制消息文本时带上频道与链接", prefs.copySource, "copySource", null));
        g6.addView(divider());
        g6.addView(boolRow("24 小时制", "关闭后时间显示为 03:20 PM", prefs.time24, "time24", null));
        page.addView(g6);

        page.addView(sectionTitle("网络细节"));
        LinearLayout g7 = groupCard();
        g7.addView(segRow("失败重试次数", new String[]{"1 次", "2 次", "3 次"}, prefs.retryIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("retry", i).apply();
                prefs.load();
                toast("重试次数：" + (i + 1));
                rebuild();
            }
        }));
        g7.addView(divider());
        g7.addView(segRow("图片缓存上限", new String[]{"24 MB", "48 MB", "96 MB"}, prefs.cacheIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("cacheMB", i).apply();
                prefs.load();
                resetImageCache(i == 0 ? 24 : i == 1 ? 48 : 96);
                toast("缓存上限已改为 " + (i == 0 ? 24 : i == 1 ? 48 : 96) + " MB");
                rebuild();
            }
        }));
        page.addView(g7);

        page.addView(sectionTitle("隐私与安全"));
        LinearLayout g8 = groupCard();
        g8.addView(boolRow("防截屏 / 防录屏", "开启后系统截屏会变黑", prefs.secureScreen, "secure", new Runnable() {
            @Override
            public void run() {
                prefs.load();
                applySecure();
                rebuild();
            }
        }));
        page.addView(g8);

        page.addView(sectionTitle("网络与下载"));
        LinearLayout g9 = groupCard();
        g9.addView(boolRow("仅 WiFi 下载", "移动数据下不启动下载", prefs.wifiOnly, "wifiOnly", null));
        g9.addView(divider());
        g9.addView(boolRow("下载完自动弹出安装", "APK 下载完成后直接调安装器", prefs.autoInstall, "autoInstall", null));
        g9.addView(divider());
        g9.addView(boolRow("启动加载动画", "打开应用时的 5 秒作者动画", prefs.splashOn, "splashOn", null));
        g9.addView(divider());
        int tIdx = prefs.timeoutSec <= 8 ? 0 : prefs.timeoutSec <= 12 ? 1 : 2;
        g9.addView(segRow("连接超时", new String[]{"8 秒", "12 秒", "20 秒"}, tIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("timeout", i == 0 ? 8 : i == 1 ? 12 : 20).apply();
                prefs.load();
                syncNetConfig();
                toast("超时设为 " + prefs.timeoutSec + " 秒");
                rebuild();
            }
        }));
        g9.addView(divider());
        g9.addView(segRow("Dock 玻璃厚度", new String[]{"通透", "适中", "厚实"}, prefs.dockGlassIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("dockGlass", i).apply();
                prefs.load();
                rebuild();
            }
        }));
        page.addView(g9);

        page.addView(sectionTitle("聊天"));
        LinearLayout g10 = groupCard();
        g10.addView(boolRow("显示频道头像", "关闭后只显示文字首字母", prefs.showAvatar, "avatar", null));
        g10.addView(divider());
        g10.addView(boolRow("显示消息阅读量", "在消息卡片右上角显示浏览数", prefs.showViews, "views", null));
        g10.addView(divider());
        g10.addView(boolRow("轻点复制消息", "点击消息正文即复制文本", prefs.tapCopy, "tapcopy", null));
        page.addView(g10);

        page.addView(sectionTitle("搜索与隐私"));
        LinearLayout g11 = groupCard();
        g11.addView(boolRow("记录搜索历史", "关闭后不再保存搜索过的频道", prefs.historyOn, "history", null));
        g11.addView(divider());
        g11.addView(actionRow("清除搜索历史", prefs.hist.isEmpty() ? "暂无记录" : "共 " + prefs.hist.size() + " 条",
                new Runnable() {
                    @Override
                    public void run() {
                        prefs.hist.clear();
                        prefs.saveLists();
                        toast("已清除搜索历史");
                        rebuild();
                    }
                }));
        g11.addView(divider());
        g11.addView(actionRow("清除图片缓存", "释放头像与配图占用", new Runnable() {
            @Override
            public void run() {
                imgCache.evictAll();
                toast("缓存已清除");
            }
        }));
        page.addView(g11);

        page.addView(sectionTitle("下载"));
        LinearLayout g12 = groupCard();
        int n = dlFiles().size();
        g12.addView(actionRow("下载中心", n == 0 ? "暂无下载 · 下载的安装包在这里安装"
                : "共 " + n + " 个文件 · 可安装 APK", new Runnable() {
            @Override
            public void run() {
                screen = "downloads";
                rebuild();
            }
        }));
        g12.addView(divider());
        g12.addView(actionRow("保存位置", "应用专属 Download 目录", new Runnable() {
            @Override
            public void run() {
                toast(dlDir().getAbsolutePath());
            }
        }));
        page.addView(g12);

        page.addView(sectionTitle("网络与关于"));
        LinearLayout g13 = groupCard();
        g13.addView(actionRow("自建频道服务器", prefs.apiBase.isEmpty()
                ? "未设置 · 频道库已内置在应用里" : prefs.apiBase, new Runnable() {
            @Override
            public void run() {
                editApiBase();
            }
        }));
        g13.addView(divider());
        g13.addView(actionRow("访问域名", prefs.host + (prefs.host.equals("t.me") ? "（默认）" : "（自定义）"),
                new Runnable() {
                    @Override
                    public void run() {
                        editHost();
                    }
                }));
        g13.addView(divider());
        g13.addView(actionRow("原理说明", "读取 t.me 公开预览，不登录、不上传数据", new Runnable() {
            @Override
            public void run() {
                try {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("关于 Telegram - Login-free")
                            .setMessage("本应用通过读取 Telegram 的公开网页预览（t.me/s/频道名）展示公开频道内容，"
                                    + "因此不需要账号登录。\n\n"
                                    + "• 不支持私聊、群组发言、登录态内容\n"
                                    + "• 昵称、收藏与设置只保存在本机\n"
                                    + "• 「我的频道库」把常看频道缓存在本机，离线也能翻\n"
                                    + "• 若网络无法访问 t.me，可在「访问域名」填写可用镜像\n"
                                    + "• 版本 1.6")
                            .setPositiveButton("知道了", null).show();
                } catch (Throwable ignored) {
                    toast("打开失败");
                }
            }
        }));
        page.addView(g13);

        page.addView(sectionTitle("视觉效果"));
        LinearLayout g14 = groupCard();
        g14.addView(boolRow("液态玻璃", "iOS 26 风格：半透明 + 折射高光 + 背景色晕", prefs.liquidGlass, "lg", null));
        g14.addView(divider());
        g14.addView(boolRow("毛玻璃", "卡片磨砂半透明，像透过玻璃看背景", prefs.frosted, "frost", null));
        g14.addView(divider());
        TextView note = tv("两者可单独开启；同时开启时按液态玻璃渲染。开启后卡片更通透，深色/浅色主题都已适配。",
                10.5f, C_HINT, false);
        note.setPadding(dp(12), dp(11), dp(12), dp(12));
        note.setLineSpacing(dp(2.5f), 1f);
        g14.addView(note);
        page.addView(g14);

        page.addView(sectionTitle("代理"));
        page.addView(buildProxyCard());

        page.addView(sectionTitle("贡献榜"));
        LinearLayout g16 = groupCard();
        LinearLayout thanks = hbox();
        thanks.setPadding(dp(12), dp(13), dp(12), dp(13));
        TextView rank = tv("1", 12.5f, 0xFFFFFFFF, true);
        rank.setGravity(Gravity.CENTER);
        rank.setBackground(bg(0xFFF2AF5C, 9f));
        thanks.addView(rank, lp(dp(26), dp(26)));
        LinearLayout who = vbox();
        who.setPadding(dp(11), 0, 0, 0);
        who.addView(tv("残念「雨落」", 14.5f, C_TEXT, true));
        who.addView(tv("思路贡献者", 11f, C_SUB, false));
        thanks.addView(who, lp(0, -2, 1f));
        g16.addView(thanks);
        g16.addView(divider());
        TextView thx = tv("感谢为本应用提供思路与建议的人。", 10.5f, C_HINT, false);
        thx.setPadding(dp(12), dp(11), dp(12), dp(12));
        g16.addView(thx);
        page.addView(g16);

        TextView footer = tv("Telegram - Login-free 1.6", 10.5f, C_HINT, false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(26), 0, dp(6));
        page.addView(footer);
        return scroller(page);
    }

    View buildProxyCard() {
        LinearLayout box = groupCard();
        String summary;
        if (prefs.proxies.isEmpty()) {
            summary = "尚未添加代理，当前为直连";
        } else if (prefs.proxyOn) {
            summary = "当前代理：" + shortUrl(prefs.proxies.get(0));
        } else {
            summary = "已添加 " + prefs.proxies.size() + " 个，未启用";
        }
        box.addView(boolRow("使用代理", summary, prefs.proxyOn, "proxyOn", new Runnable() {
            @Override
            public void run() {
                prefs.load();
                if (!prefs.proxyOn && !prefs.proxies.isEmpty() && isMtproto(prefs.proxies.get(0))) {
                    prefs.sp.edit().putBoolean("proxyOn", false).apply();
                    prefs.load();
                    toast("当前选中的是 MTProto 代理，网页请求用不了，请添加 http / socks5 代理");
                    rebuild();
                    return;
                }
                syncNetConfig();
                rebuild();
            }
        }));
        box.addView(divider());
        LinearLayout inputRow = hbox();
        inputRow.setPadding(dp(12), dp(11), dp(12), dp(11));
        final EditText proxyInput = new EditText(this);
        proxyInput.setHint("粘贴代理链接，如 http://127.0.0.1:7890");
        proxyInput.setSingleLine(true);
        proxyInput.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f);
        proxyInput.setTextColor(C_TEXT);
        proxyInput.setHintTextColor(C_HINT);
        proxyInput.setBackground(bgOrGlass(C_CARD2, 12f));
        proxyInput.setPadding(dp(12), dp(9), dp(12), dp(9));
        inputRow.addView(proxyInput, lp(0, -2, 1f));
        final TextView request = tv("请求", 12.5f, 0xFFFFFFFF, true);
        request.setGravity(Gravity.CENTER);
        request.setBackground(grad(C_ACCENT, C_ACCENT2, 12f));
        request.setPadding(dp(16), dp(11), dp(16), dp(11));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
        rp.leftMargin = dp(8);
        inputRow.addView(request, rp);
        box.addView(inputRow);
        final TextView proxyState = tv("支持 http:// 、https:// 、socks5:// 代理；t.me/proxy 的 MTProto 链接本应用用不了"
                + "（需 Telegram 内置协议）。", 10.5f, C_HINT, false);
        proxyState.setPadding(dp(12), 0, dp(12), dp(12));
        proxyState.setLineSpacing(dp(2.5f), 1f);
        box.addView(proxyState);
        request.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String raw = proxyInput.getText().toString().trim();
                if (raw.isEmpty()) {
                    toast("请先粘贴代理链接");
                    return;
                }
                if (isMtproto(raw)) {
                    if (!prefs.proxies.contains(raw)) {
                        prefs.proxies.add(raw);
                    }
                    prefs.saveProxies();
                    proxyState.setText("已保存这个 MTProto 代理（默认关闭）。它只对 Telegram 客户端有效，"
                            + "本应用的网页请求需要 http / https / socks5 代理。");
                    rebuild();
                    return;
                }
                final Proxy p = parseProxy(raw);
                if (p == null) {
                    proxyState.setText("链接格式不对，示例：http://127.0.0.1:7890 或 socks5://1.2.3.4:1080");
                    return;
                }
                request.setEnabled(false);
                request.setText("请求中");
                proxyState.setText("正在通过代理请求，请稍候…");
                pool.submit(new Runnable() {
                    @Override
                    public void run() {
                        final boolean ok = testProxy(p);
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                request.setEnabled(true);
                                request.setText("请求");
                                if (ok) {
                                    prefs.proxies.remove(raw);
                                    prefs.proxies.add(0, raw);
                                    prefs.proxyOn = true;
                                    prefs.saveProxies();
                                    syncNetConfig();
                                    toast("代理已添加并启用");
                                    rebuild();
                                } else {
                                    proxyState.setText("代理不可用（连接超时或被拒绝），请检查地址和端口是否正确。");
                                }
                            }
                        });
                    }
                });
            }
        });
        for (int i = 0; i < prefs.proxies.size(); i++) {
            final int idx = i;
            final String entry = prefs.proxies.get(i);
            box.addView(divider());
            LinearLayout row = hbox();
            row.setPadding(dp(12), dp(11), dp(12), dp(11));
            LinearLayout texts = vbox();
            boolean current = prefs.proxyOn && idx == 0;
            boolean mt = isMtproto(entry);
            texts.addView(tv(mt ? mtLabel(entry) : entry, 13f, mt ? C_SUB : current ? C_ACCENT : C_TEXT,
                    current && !mt));
            String stateText;
            if (mt) {
                stateText = "仅 Telegram 客户端可用 · 网页请求走不了" + (idx == 0 ? "（当前选中）" : "");
            } else if (current) {
                stateText = "正在使用";
            } else if (idx == 0) {
                stateText = "已就绪（未启用）";
            } else {
                stateText = "点一下设为当前代理";
            }
            texts.addView(tv(stateText, 10.5f, C_HINT, false));
            row.addView(texts, lp(0, -2, 1f));
            TextView del = tv("删除", 11.5f, 0xFFE0575B, false);
            del.setPadding(dp(10), dp(4), dp(2), dp(4));
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        prefs.proxies.remove(idx);
                        if (prefs.proxies.isEmpty()) {
                            prefs.proxyOn = false;
                        }
                        prefs.saveProxies();
                        syncNetConfig();
                        toast("已删除该代理");
                        rebuild();
                    } catch (Throwable ignored) {
                    }
                }
            });
            row.addView(del);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (isMtproto(entry)) {
                        toast("这是 MTProto 代理，网页请求用不了；请在 Telegram 里用它，或添加 http / socks5 代理");
                        return;
                    }
                    if (idx != 0) {
                        prefs.proxies.remove(entry);
                        prefs.proxies.add(0, entry);
                    }
                    prefs.proxyOn = true;
                    prefs.saveProxies();
                    syncNetConfig();
                    toast("已切换代理");
                    rebuild();
                }
            });
            box.addView(row);
        }
        return box;
    }

    String shortUrl(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 54 ? s.substring(0, 54) + "…" : s;
    }

    String bgLabel() {
        if (prefs.bgImg != null && !prefs.bgImg.isEmpty()) {
            return "自定义图片";
        }
        for (int i = 0; i < Theme.BG_IDS.length; i++) {
            if (Theme.BG_IDS[i].equals(prefs.bgId)) {
                return Theme.BG_NAMES[i];
            }
        }
        return "默认";
    }

    String crLabel() {
        float f = prefs.crScale;
        return f < 0.75f ? "小" : f < 1.2f ? "标准" : f < 1.55f ? "大" : "超大";
    }

    String accentLabel() {
        int i = prefs.accentIdx;
        return i <= 0 ? Theme.ACCENT_NAMES[0] : Theme.ACCENT_NAMES[Math.min(i, Theme.ACCENT_NAMES.length - 1)];
    }

    void editHost() {
        try {
            final EditText box = new EditText(this);
            box.setText(prefs.host);
            box.setSingleLine(true);
            box.setTextColor(C_TEXT);
            box.setHintTextColor(C_HINT);
            box.setPadding(dp(20), dp(12), dp(20), dp(12));
            new AlertDialog.Builder(this)
                    .setTitle("访问域名")
                    .setMessage("默认 t.me。若网络打不开 Telegram 网页，可填写可用镜像域名（无需 https://）。")
                    .setView(box)
                    .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            String host = box.getText().toString().trim()
                                    .replace("https://", "").replace("http://", "");
                            if (host.endsWith("/")) {
                                host = host.substring(0, host.length() - 1);
                            }
                            if (host.isEmpty()) {
                                host = "t.me";
                            }
                            prefs.host = host;
                            prefs.sp.edit().putString("host", host).apply();
                            toast("已切换域名：" + host);
                            rebuild();
                        }
                    })
                    .setNegativeButton("取消", null).show();
        } catch (Throwable ignored) {
            toast("打开失败");
        }
    }

    /** Optional self-hosted server, kept for people who already run tgchan_server.py. */
    void editApiBase() {
        try {
            final EditText box = new EditText(this);
            box.setText(prefs.apiBase);
            box.setSingleLine(true);
            box.setHint("http://192.168.1.10:8899");
            box.setTextColor(C_TEXT);
            box.setHintTextColor(C_HINT);
            box.setPadding(dp(20), dp(12), dp(20), dp(12));
            new AlertDialog.Builder(this)
                    .setTitle("自建频道服务器（可选）")
                    .setMessage("频道库已经内置在应用里，一般不用填这里。\n"
                            + "如果你自己部署了 tgchan_server.py，填地址后可以作为抓取 t.me 页面的备用通道。")
                    .setView(box)
                    .setPositiveButton("保存并测试", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            String base = box.getText().toString().trim();
                            while (base.endsWith("/")) {
                                base = base.substring(0, base.length() - 1);
                            }
                            if (!base.isEmpty() && !base.startsWith("http")) {
                                base = "http://" + base;
                            }
                            prefs.apiBase = base;
                            prefs.sp.edit().putString("api", base).apply();
                            if (base.isEmpty()) {
                                toast("已清除自建服务器");
                                rebuild();
                                return;
                            }
                            toast("正在连接…");
                            final String target = base;
                            pool.submit(new Runnable() {
                                @Override
                                public void run() {
                                    final boolean ok = new RemoteSource(target).ping();
                                    ui.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            toast(ok ? "连接成功：可以作为备用通道" : "连不上服务器，请检查地址与网络");
                                            rebuild();
                                        }
                                    });
                                }
                            });
                        }
                    })
                    .setNeutralButton("清除", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            prefs.apiBase = "";
                            prefs.sp.edit().putString("api", "").apply();
                            toast("已清除自建服务器");
                            rebuild();
                        }
                    })
                    .setNegativeButton("取消", null).show();
        } catch (Throwable ignored) {
            toast("打开失败");
        }
    }

    // -------------------------------------------------------- library load

    void loadLibraryAsync() {
        if (libLoading) {
            return;
        }
        libLoading = true;
        pool.submit(new Runnable() {
            @Override
            public void run() {
                final ArrayList<Channel> loaded = new ArrayList<>(store.channels(null));
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        libLoading = false;
                        libLoaded = true;
                        boolean changed = loaded.size() != libChans.size();
                        libChans = loaded;
                        if (changed && "chat".equals(screen) && sState == 0) {
                            refreshChatResult();
                        }
                    }
                });
            }
        });
    }

    // --------------------------------------------------------- personalize

    View buildPersonalize() {
        LinearLayout page = vbox();
        page.setPadding(dp(18), dp(18), dp(18), dp(18));
        TextView back = tv("‹ 设置", 13f, C_ACCENT, true);
        back.setPadding(0, 0, 0, dp(10));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                screen = "settings";
                rebuild();
            }
        });
        page.addView(back);
        page.addView(tv("个性化设置", 22f, C_TEXT, true));
        TextView sub = tv("背景、圆角、强调色、首页布局，全部只保存在本机", 11.5f, C_SUB, false);
        sub.setPadding(0, dp(3), 0, 0);
        page.addView(sub);

        page.addView(sectionTitle("官方背景"));
        LinearLayout bgBox = groupCard();
        LinearLayout grid = vbox();
        grid.setPadding(dp(6), dp(12), dp(6), dp(6));
        int cols = 4;
        int rows = (Theme.BG_IDS.length + cols - 1) / cols;
        for (int r = 0; r < rows; r++) {
            LinearLayout line = hbox();
            if (r > 0) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = dp(12);
                line.setLayoutParams(lp);
            }
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                if (idx >= Theme.BG_IDS.length) {
                    line.addView(new View(this), lp(0, 1, 1f));
                } else {
                    line.addView(bgSwatch(Theme.BG_IDS[idx], Theme.BG_NAMES[idx]), lp(0, -2, 1f));
                }
            }
            grid.addView(line);
        }
        bgBox.addView(grid);
        bgBox.addView(divider());
        boolean custom = prefs.bgImg != null && !prefs.bgImg.isEmpty();
        bgBox.addView(actionRow("自定义背景", custom ? "已启用自定义图片 · 点此更换" : "从相册选一张图作为聊天页背景",
                new Runnable() {
                    @Override
                    public void run() {
                        pickBgImage();
                    }
                }));
        if (custom) {
            bgBox.addView(divider());
            bgBox.addView(actionRow("清除自定义背景", "回到官方背景", new Runnable() {
                @Override
                public void run() {
                    prefs.bgImg = "";
                    prefs.sp.edit().putString("bgimg", "").apply();
                    toast("已清除自定义背景");
                    rebuild();
                }
            }));
        }
        page.addView(bgBox);

        page.addView(sectionTitle("背景遮罩"));
        LinearLayout dimBox = groupCard();
        LinearLayout dimInner = vbox();
        dimInner.setPadding(dp(12), dp(12), dp(12), dp(13));
        dimInner.addView(tv("内容太花可以调深一点", 13.5f, C_TEXT, false));
        dimInner.addView(segmented(new String[]{"无", "轻", "中", "深"}, prefs.bgDimIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.sp.edit().putInt("bgdim", i).apply();
                prefs.load();
                rebuild();
            }
        }));
        dimBox.addView(dimInner);
        page.addView(dimBox);

        page.addView(sectionTitle("圆角"));
        LinearLayout crBox = groupCard();
        LinearLayout crInner = vbox();
        crInner.setPadding(dp(12), dp(12), dp(12), dp(13));
        crInner.addView(tv("卡片与按钮的圆角大小", 13.5f, C_TEXT, false));
        int crIdx = prefs.crScale < 0.75f ? 0 : prefs.crScale < 1.2f ? 1 : prefs.crScale < 1.55f ? 2 : 3;
        final float[] crVals = {0.45f, 1.0f, 1.35f, 1.75f};
        crInner.addView(segmented(new String[]{"小", "标准", "大", "超大"}, crIdx, new Seg() {
            @Override
            public void pick(int i) {
                prefs.crScale = crVals[i];
                prefs.sp.edit().putFloat("crscale", prefs.crScale).apply();
                rebuild();
            }
        }));
        crBox.addView(crInner);
        page.addView(crBox);

        page.addView(sectionTitle("强调色"));
        LinearLayout accBox = groupCard();
        LinearLayout accRow = hbox();
        accRow.setPadding(dp(10), dp(14), dp(10), dp(8));
        for (int i = 0; i < Theme.ACCENTS.length; i++) {
            final int idx = i;
            LinearLayout cell = vbox();
            cell.setGravity(Gravity.CENTER);
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColors(new int[]{Theme.ACCENTS[i][0], Theme.ACCENTS[i][1]});
            dot.setBackground(g);
            cell.addView(dot, lp(dp(36), dp(36)));
            boolean on = prefs.accentIdx == i;
            TextView name = tv(Theme.ACCENT_NAMES[i], 10f, on ? C_ACCENT : C_HINT, on);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, dp(5), 0, 0);
            cell.addView(name);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.accentIdx = idx;
                    prefs.sp.edit().putInt("accent", idx).apply();
                    rebuild();
                }
            });
            accRow.addView(cell, lp(0, -2, 1f));
        }
        accBox.addView(accRow);
        page.addView(accBox);

        page.addView(sectionTitle("首页布局"));
        LinearLayout homeBox = groupCard();
        homeBox.addView(boolRow("置顶频道", "主页顶部显示 TelegramFG 频道", prefs.showPinned, "showPinned", null));
        homeBox.addView(divider());
        homeBox.addView(boolRow("热门直达", "显示 @telegram / @durov / @tg 快捷入口", prefs.showHot, "showHot", null));
        homeBox.addView(divider());
        homeBox.addView(boolRow("新手提示卡", "搜索框下方那张说明卡", prefs.showIntro, "showIntro", null));
        page.addView(homeBox);

        TextView reset = pillButton("恢复默认个性化", wa(Theme.C_RED, 34), Theme.C_RED);
        reset.setBackground(bgOrGlass(wa(Theme.C_RED, 34), 12f));
        reset.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, dp(44));
        rp.topMargin = dp(22);
        reset.setLayoutParams(rp);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.crScale = 1f;
                prefs.bgId = "default";
                prefs.bgImg = "";
                prefs.bgDimIdx = 1;
                prefs.accentIdx = 0;
                prefs.showIntro = true;
                prefs.showHot = true;
                prefs.showPinned = true;
                prefs.sp.edit().putFloat("crscale", 1f).putString("bgid", "default")
                        .putString("bgimg", "").putInt("bgdim", 1).putInt("accent", 0)
                        .putBoolean("showPinned", true).putBoolean("showHot", true)
                        .putBoolean("showIntro", true).apply();
                toast("已恢复默认个性化");
                rebuild();
            }
        });
        page.addView(reset);
        return scroller(page);
    }

    View bgSwatch(final String id, String label) {
        LinearLayout cell = vbox();
        cell.setGravity(Gravity.CENTER);
        boolean on = (prefs.bgImg == null || prefs.bgImg.isEmpty()) && id.equals(prefs.bgId);
        FrameLayout frame = new FrameLayout(this);
        View swatch = new View(this);
        swatch.setBackground(new Backgrounds.Swatch(this, id, on));
        frame.addView(swatch, new FrameLayout.LayoutParams(dp(60), dp(60)));
        cell.addView(frame, new LinearLayout.LayoutParams(dp(62), dp(62)));
        TextView name = tv(label, 10.5f, on ? C_ACCENT : C_HINT, on);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(5), 0, 0);
        cell.addView(name);
        cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.bgId = id;
                prefs.bgImg = "";
                prefs.sp.edit().putString("bgid", id).putString("bgimg", "").apply();
                toast("背景已切换：" + bgLabel());
                rebuild();
            }
        });
        return cell;
    }

    void pickBgImage() {
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(intent, "选择背景图片"), REQ_BG);
        } catch (Throwable th) {
            toast("打开相册失败：" + th.getMessage());
        }
    }

    // ------------------------------------------------------------- zoom view

    /** Pinch-zoomable image used by the full-screen viewer. */
    public class ZoomView extends View {
        float base = 1f;
        Bitmap bmp;
        float dx;
        float dy;
        float user = 1f;
        final android.view.GestureDetector gd;
        final android.view.ScaleGestureDetector sgd;
        final android.graphics.Paint pt = new android.graphics.Paint(3);

        public ZoomView(android.content.Context ctx) {
            super(ctx);
            sgd = new android.view.ScaleGestureDetector(ctx,
                    new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(android.view.ScaleGestureDetector d) {
                            user = Math.max(1f, Math.min(7f, user * d.getScaleFactor()));
                            clamp();
                            invalidate();
                            return true;
                        }
                    });
            gd = new android.view.GestureDetector(ctx, new android.view.GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDown(MotionEvent e) {
                    return true;
                }

                @Override
                public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx0, float dy0) {
                    dx -= dx0;
                    dy -= dy0;
                    clamp();
                    invalidate();
                    return true;
                }

                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    user = user > 1.2f ? 1f : 2.8f;
                    if (user == 1f) {
                        dx = 0;
                        dy = 0;
                    }
                    clamp();
                    invalidate();
                    return true;
                }
            });
        }

        void setBitmap(Bitmap b) {
            bmp = b;
            user = 1f;
            dx = 0;
            dy = 0;
            fit();
            invalidate();
        }

        void fit() {
            if (bmp == null || getWidth() == 0 || getHeight() == 0) {
                return;
            }
            base = Math.min(getWidth() / (float) bmp.getWidth(), getHeight() / (float) bmp.getHeight());
            if (base <= 0) {
                base = 1f;
            }
            clamp();
        }

        void clamp() {
            if (bmp == null) {
                return;
            }
            float w = bmp.getWidth() * base * user;
            float h = bmp.getHeight() * base * user;
            float mx = Math.max(0, (w - getWidth()) / 2f);
            float my = Math.max(0, (h - getHeight()) / 2f);
            dx = Math.max(-mx, Math.min(mx, dx));
            dy = Math.max(-my, Math.min(my, dy));
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            fit();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (bmp == null) {
                return;
            }
            if (base <= 0.01f) {
                fit();
            }
            canvas.save();
            canvas.translate(getWidth() / 2f + dx, getHeight() / 2f + dy);
            canvas.scale(base * user, base * user);
            canvas.translate(-bmp.getWidth() / 2f, -bmp.getHeight() / 2f);
            canvas.drawBitmap(bmp, 0, 0, pt);
            canvas.restore();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            try {
                sgd.onTouchEvent(e);
                gd.onTouchEvent(e);
            } catch (Throwable ignored) {
            }
            return true;
        }
    }

    // ------------------------------------------------------------ splash view

    /** The five second opening animation; tap to skip. */
    public class SplashView extends View {
        float t;
        long t0;
        boolean closing;
        Bitmap icon;
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (closing) {
                    return;
                }
                try {
                    float f = (SystemClock_uptime() - t0) / (float) SPLASH_MS;
                    if (f > 1f) {
                        f = 1f;
                    }
                    t = f;
                    invalidate();
                    if (t >= 1f) {
                        finish(false);
                    } else {
                        ui.postDelayed(this, 16L);
                    }
                } catch (Throwable ignored) {
                    finish(false);
                }
            }
        };

        public SplashView() {
            super(MainActivity.this);
            setClickable(true);
            try {
                icon = LogoData.get(MainActivity.this);
            } catch (Throwable ignored) {
            }
        }

        void begin() {
            t0 = SystemClock_uptime();
            ui.post(tick);
        }

        long SystemClock_uptime() {
            return android.os.SystemClock.uptimeMillis();
        }

        void finish(boolean fast) {
            if (closing) {
                return;
            }
            closing = true;
            try {
                animate().alpha(0f).translationY(-dp(12)).setDuration(fast ? 200 : 340)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                splashOver = true;
                                splashView = null;
                                try {
                                    if (SplashView.this.getParent() != null) {
                                        ((ViewGroup) SplashView.this.getParent()).removeView(SplashView.this);
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                        }).start();
            } catch (Throwable ignored) {
                splashOver = true;
                splashView = null;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                finish(true);
            }
            return true;
        }

        float clamp01(float v) {
            return v < 0 ? 0 : v > 1 ? 1 : v;
        }

        int fade(float from, float span) {
            return (int) (clamp01((t - from) / span) * 255f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            float cx = w / 2f;
            float cy = h * 0.43f;
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setShader(new android.graphics.LinearGradient(0, 0, w * 0.35f, h,
                    prefs.dark ? 0xFF10314F : 0xFFF7FBFF,
                    prefs.dark ? 0xFF05090F : 0xFFE4EEF8,
                    android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, p);
            p.setShader(null);

            float glowR = dp(150) * (((float) Math.sin(t * Math.PI * 4) * 0.05f) + 1f);
            p.setShader(new android.graphics.RadialGradient(cx, cy, glowR,
                    new int[]{wa(C_ACCENT, prefs.dark ? 85 : 51), 0}, null,
                    android.graphics.Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, glowR, p);
            p.setShader(null);

            float ring = dp(74);
            android.graphics.RectF ringRect = new android.graphics.RectF(cx - ring, cy - ring, cx + ring, cy + ring);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(dp(3));
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setColor(prefs.dark ? 0x25000000 : 0x22103050);
            canvas.drawCircle(cx, cy, ring, p);
            float progress = 1f - (1f - t) * (1f - t);
            p.setColor(0xFF34B2F0);
            if (progress > 0.002f) {
                canvas.drawArc(ringRect, -90f, progress * 360f, false, p);
            }
            double ang = Math.toRadians(t * 360 - 90);
            float px = (float) (cx + Math.cos(ang) * ring);
            float py = (float) (cy + Math.sin(ang) * ring);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0x5599E0FF);
            canvas.drawCircle(px, py, dp(10), p);
            p.setColor(0xFFBFEBFF);
            canvas.drawCircle(px, py, dp(4), p);

            float appear = clamp01(t / 0.14f);
            float side = dp(94) * (appear * 0.12f + 0.88f)
                    * (((float) Math.sin(t * Math.PI * 6) * 0.025f) + 1f);
            float half = side / 2f;
            android.graphics.RectF iconRect = new android.graphics.RectF(cx - half, cy - half, cx + half, cy + half);
            int alpha = (int) (appear * 255);
            if (icon != null) {
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setAlpha(alpha);
                android.graphics.Path clip = new android.graphics.Path();
                clip.addRoundRect(iconRect, side * 0.26f, side * 0.26f, android.graphics.Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clip);
                canvas.drawBitmap(icon, null, iconRect, p);
                canvas.restore();
                p.setAlpha(255);
            } else {
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(0xFF2AABEE);
                p.setAlpha(alpha);
                canvas.drawRoundRect(iconRect, side * 0.26f, side * 0.26f, p);
                p.setAlpha(255);
            }

            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            p.setTextSize(dp(26));
            p.setColor(prefs.dark ? 0xFFFFFFFF : 0xFF0F1720);
            p.setAlpha(fade(0.12f, 0.16f));
            canvas.drawText("Telegram", cx, cy + dp(118), p);
            p.setTypeface(android.graphics.Typeface.DEFAULT);
            p.setTextSize(dp(11.5f));
            p.setColor(prefs.dark ? 0xFF8B9EAF : 0xFF5B7F7C);
            p.setAlpha(fade(0.2f, 0.16f));
            canvas.drawText("免登录 · 公开频道浏览", cx, cy + dp(142), p);
            int badge = fade(0.3f, 0.18f);
            if (badge > 4) {
                p.setTextSize(dp(13));
                p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                float tw = p.measureText("作者：FGandluc") + dp(34);
                float bh = dp(32);
                android.graphics.RectF br = new android.graphics.RectF(cx - tw / 2f, cy + dp(162), cx + tw / 2f, cy + dp(162) + bh);
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(prefs.dark ? wa(C_ACCENT, 26) : 0x142ABEE);
                canvas.drawRoundRect(br, bh / 2f, bh / 2f, p);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(dp(1));
                p.setColor(prefs.dark ? 0x402ABEEE : wa(C_ACCENT, 51));
                canvas.drawRoundRect(br, bh / 2f, bh / 2f, p);
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                p.setColor(0xFF4FB6F5);
                p.setAlpha(badge);
                canvas.drawText("作者：FGandluc", cx, br.centerY() + dp(4.6f), p);
            }
            p.setAlpha(255);
            float barW = dp(156);
            float barH = dp(4);
            float bx = cx - barW / 2f;
            float by = h - dp(100);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(prefs.dark ? 0x23000000 : 0x1A103050);
            canvas.drawRoundRect(new android.graphics.RectF(bx, by, bx + barW, by + barH), barH / 2f, barH / 2f, p);
            float fill = Math.max(barH, barW * progress);
            p.setColor(0xFF34B2F0);
            canvas.drawRoundRect(new android.graphics.RectF(bx, by, bx + fill, by + barH), barH / 2f, barH / 2f, p);
            p.setTextSize(dp(10.5f));
            p.setTypeface(android.graphics.Typeface.DEFAULT);
            p.setColor(prefs.dark ? 0xFF7C93A8 : 0xFF63788A);
            p.setAlpha(fade(0.06f, 0.1f));
            canvas.drawText("正在加载界面…", cx, by - dp(16), p);
            p.setAlpha(fade(0.45f, 0.2f));
            canvas.drawText("轻点跳过", cx, by + dp(30), p);
            p.setAlpha(255);
        }
    }
}
