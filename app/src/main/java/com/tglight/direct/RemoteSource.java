package com.tglight.direct;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Compatibility with the optional self-hosted server (tgchan_server.py) that
 * the original app could point at. Kept so users who already run one keep
 * working; the built-in {@link LocalStore} is used when no address is set.
 */
public class RemoteSource implements ChannelSource {
    private final String base;

    public RemoteSource(String base) {
        String b = base == null ? "" : base.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        this.base = b;
    }

    public String base() {
        return base;
    }

    private String url(String path) {
        return base.isEmpty() ? null : base + path;
    }

    @Override
    public String label() {
        return "自建服务器 " + base;
    }

    @Override
    public boolean ping() {
        String body = Net.get(url("/api/ping"), 6000, 8000);
        return body != null && body.contains("\"ok\"");
    }

    @Override
    public List<Channel> channels(String query) {
        List<Channel> out = new ArrayList<>();
        String body = Net.get(url("/api/channels")
                + (query == null || query.isEmpty() ? "" : "?q=" + Uri.encode(query)));
        if (body == null) {
            return out;
        }
        try {
            JSONArray arr = new JSONObject(body).optJSONArray("items");
            if (arr == null) {
                return out;
            }
            for (int i = 0; i < arr.length(); i++) {
                out.add(fromJson(arr.getJSONObject(i)));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private Channel fromJson(JSONObject o) {
        Channel ch = new Channel();
        ch.user = o.optString("u");
        ch.title = o.optString("t");
        ch.desc = o.optString("d");
        ch.subs = o.optString("s");
        ch.avatar = o.optString("avatar", o.optString("a", ""));
        return ch;
    }

    @Override
    public Page page(String user, int limit, long before) {
        Page p = new Page();
        String q = "/api/channel/" + Uri.encode(user) + "?limit=" + limit
                + (before > 0 ? "&before=" + before : "");
        String body = Net.get(url(q));
        if (body == null) {
            return p;
        }
        try {
            JSONObject o = new JSONObject(body);
            if (!o.optBoolean("ok")) {
                return p;
            }
            p.channel = fromJson(o.optJSONObject("channel") == null ? new JSONObject() : o.getJSONObject("channel"));
            JSONArray arr = o.optJSONArray("messages");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject mo = arr.getJSONObject(i);
                    Msg m = new Msg();
                    m.id = mo.optLong("id");
                    m.text = mo.optString("text");
                    m.date = mo.optString("date");
                    m.views = mo.optString("views");
                    m.photo = mo.optString("photo");
                    m.video = mo.optBoolean("video");
                    m.docName = mo.optString("docName");
                    m.docSize = mo.optString("docSize");
                    m.single = user + "/" + m.id;
                    p.messages.add(m);
                }
            }
            p.hasMore = p.messages.size() >= limit;
        } catch (Throwable ignored) {
        }
        return p;
    }

    @Override
    public boolean remove(String user, String token) {
        String r = Net.delete(url("/api/admin/channel/" + Uri.encode(user)), token);
        return r != null && r.startsWith("200");
    }

    @Override
    public String fetchTg(String path) {
        return Net.get(url("/api/tg?path=" + Uri.encode(path)));
    }
}
