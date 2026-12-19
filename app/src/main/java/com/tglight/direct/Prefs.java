package com.tglight.direct;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Typed access to the settings store shared by all screens. */
public class Prefs {
    public static final String NAME = "tg_direct";

    public final SharedPreferences sp;

    // appearance
    public boolean dark = true;
    public boolean showAvatar = true;
    public boolean showViews = true;
    public boolean historyOn = true;
    public boolean tapCopy;
    public int fontSize = 1;
    public String nick = "TG 游客";
    public String host = "t.me";
    public boolean liquidGlass;
    public boolean frosted;
    public float crScale = 1f;
    public String bgId = "default";
    public String bgImg = "";
    public int bgDimIdx = 1;
    public int accentIdx;
    public boolean showPinned = true;
    public boolean showHot = true;
    public boolean showIntro = true;
    public boolean pageAnim = true;
    public boolean dblTop = true;
    public boolean cardShadow = true;
    public boolean showDividers = true;
    public boolean compactRows;
    public boolean autoImg = true;
    public boolean showTime = true;
    public boolean showSubs = true;
    public boolean secureScreen;
    public boolean autoAt = true;
    public boolean wifiOnly;
    public boolean autoInstall = true;
    public boolean splashOn = true;
    public int animSpeedIdx = 1;
    public int dockGlassIdx = 1;
    public int histMax = 20;
    public int timeoutSec = 12;
    public int startScreenIdx;
    public boolean orderNewFirst = true;
    public boolean dockLabels = true;
    public boolean dockFloat = true;
    public boolean showLogo = true;
    public boolean showChip = true;
    public boolean showCount = true;
    public boolean imgTapFull = true;
    public boolean showRecents = true;
    public boolean showHist = true;
    public boolean showFavs = true;
    public boolean scrollbar;
    public boolean autoMore = true;
    public boolean backToTop = true;
    public boolean msgOpenWeb = true;
    public boolean copySource;
    public boolean time24 = true;
    public int msgGapIdx = 1;
    public int imgHeightIdx = 1;
    public int retryIdx = 1;
    public int cacheIdx = 1;

    // network
    public boolean proxyOn;
    public final ArrayList<String> proxies = new ArrayList<>();
    public String apiBase = "";

    // content
    public final ArrayList<Channel> favs = new ArrayList<>();
    public final ArrayList<Channel> recents = new ArrayList<>();
    public final ArrayList<String> hist = new ArrayList<>();

    public Prefs(Context ctx) {
        sp = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        load();
    }

    /** Re-reads every value from disk. */
    public void load() {
        dark = sp.getBoolean("dark", true);
        showAvatar = sp.getBoolean("avatar", true);
        showViews = sp.getBoolean("views", true);
        historyOn = sp.getBoolean("history", true);
        tapCopy = sp.getBoolean("tapcopy", false);
        fontSize = sp.getInt("font", 1);
        nick = sp.getString("nick", "TG 游客");
        String h = sp.getString("host", "t.me");
        host = h == null || h.trim().isEmpty() ? "t.me" : h;
        favs.clear();
        favs.addAll(readChannels("favs"));
        recents.clear();
        recents.addAll(readChannels("recents"));
        hist.clear();
        hist.addAll(readStrings("hist"));
        proxyOn = sp.getBoolean("proxyOn", false);
        String api = sp.getString("api", "");
        apiBase = api == null ? "" : trimSlash(api);
        liquidGlass = sp.getBoolean("lg", false);
        frosted = sp.getBoolean("frost", false);
        proxies.clear();
        proxies.addAll(readStrings("proxies"));
        crScale = sp.getFloat("crscale", 1f);
        bgId = sp.getString("bgid", "default");
        bgImg = sp.getString("bgimg", "");
        bgDimIdx = sp.getInt("bgdim", 1);
        accentIdx = sp.getInt("accent", 0);
        showPinned = sp.getBoolean("showPinned", true);
        showHot = sp.getBoolean("showHot", true);
        showIntro = sp.getBoolean("showIntro", true);
        pageAnim = sp.getBoolean("pageAnim", true);
        dblTop = sp.getBoolean("dblTop", true);
        cardShadow = sp.getBoolean("cardShadow", true);
        showDividers = sp.getBoolean("dividers", true);
        compactRows = sp.getBoolean("compact", false);
        autoImg = sp.getBoolean("autoImg", true);
        showTime = sp.getBoolean("showTime", true);
        showSubs = sp.getBoolean("showSubs", true);
        secureScreen = sp.getBoolean("secure", false);
        autoAt = sp.getBoolean("autoAt", true);
        wifiOnly = sp.getBoolean("wifiOnly", false);
        autoInstall = sp.getBoolean("autoInstall", true);
        splashOn = sp.getBoolean("splashOn", true);
        animSpeedIdx = sp.getInt("animSpeed", 1);
        dockGlassIdx = sp.getInt("dockGlass", 1);
        histMax = sp.getInt("histMax", 20);
        timeoutSec = sp.getInt("timeout", 12);
        startScreenIdx = sp.getInt("startScreen", 0);
        orderNewFirst = sp.getBoolean("orderNewFirst", true);
        dockLabels = sp.getBoolean("dockLabels", true);
        dockFloat = sp.getBoolean("dockFloat", true);
        showLogo = sp.getBoolean("showLogo", true);
        showChip = sp.getBoolean("showChip", true);
        showCount = sp.getBoolean("showCount", true);
        imgTapFull = sp.getBoolean("imgTapFull", true);
        showRecents = sp.getBoolean("showRecents", true);
        showHist = sp.getBoolean("showHist", true);
        showFavs = sp.getBoolean("showFavs", true);
        scrollbar = sp.getBoolean("scrollbar", false);
        autoMore = sp.getBoolean("autoMore", true);
        backToTop = sp.getBoolean("backToTop", true);
        msgOpenWeb = sp.getBoolean("msgOpenWeb", true);
        copySource = sp.getBoolean("copySource", false);
        time24 = sp.getBoolean("time24", true);
        msgGapIdx = sp.getInt("msgGap", 1);
        imgHeightIdx = sp.getInt("imgHeight", 1);
        retryIdx = sp.getInt("retry", 1);
        cacheIdx = sp.getInt("cacheMB", 1);
        if (!sp.getBoolean("proxySeeded", false)) {
            if (proxies.isEmpty()) {
                proxies.add("https://t.me/proxy?server=85.93.2.12&port=443&secret=ee7ac48a82952157b430d7e833a3fa81");
            }
            sp.edit().putBoolean("proxySeeded", true).apply();
        }
    }

    private static String trimSlash(String s) {
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    private List<Channel> readChannels(String key) {
        List<Channel> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(key, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Channel c = new Channel();
                c.user = o.optString("u");
                c.title = o.optString("t");
                c.desc = o.optString("d");
                c.subs = o.optString("s");
                c.avatar = o.optString("avatar", o.optString("a", ""));
                out.add(c);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private List<String> readStrings(String key) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(key, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                out.add(arr.getString(i));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Persists the channel and history lists. */
    public void saveLists() {
        try {
            JSONArray a = new JSONArray();
            for (Channel c : favs) {
                a.put(channelJson(c));
            }
            JSONArray b = new JSONArray();
            for (Channel c : recents) {
                b.put(channelJson(c));
            }
            JSONArray c2 = new JSONArray();
            for (String s : hist) {
                c2.put(s);
            }
            sp.edit().putString("favs", a.toString())
                    .putString("recents", b.toString())
                    .putString("hist", c2.toString())
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    private JSONObject channelJson(Channel c) {
        JSONObject o = new JSONObject();
        try {
            o.put("u", c.user);
            o.put("t", c.title);
            o.put("d", c.desc);
            o.put("s", c.subs);
            o.put("a", c.avatar);
        } catch (Throwable ignored) {
        }
        return o;
    }

    public void saveProxies() {
        try {
            JSONArray a = new JSONArray();
            for (String s : proxies) {
                a.put(s);
            }
            sp.edit().putString("proxies", a.toString()).putBoolean("proxyOn", proxyOn).apply();
        } catch (Throwable ignored) {
        }
    }
}
