package com.tglight.direct;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;

/** Small HTTP helpers. Every call honours the proxy configured by the user. */
public final class Net {
    public static final String UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36"
            + " (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private static volatile Proxy proxy;
    private static volatile int timeoutSec = 12;

    private Net() {
    }

    public static void configure(Proxy p, int timeoutSeconds) {
        proxy = p;
        timeoutSec = Math.max(3, timeoutSeconds);
    }

    public static Proxy proxy() {
        return proxy;
    }

    public static HttpURLConnection open(String url) throws IOException {
        URL u = new URL(url);
        HttpURLConnection c = (HttpURLConnection) (proxy == null ? u.openConnection() : u.openConnection(proxy));
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept-Encoding", "identity");
        return c;
    }

    /** GET with the user-configured timeout. Returns null on any failure or HTTP >= 400. */
    public static String get(String url) {
        int t = timeoutSec * 1000;
        return get(url, t, t + 6000);
    }

    public static String get(String url, int connectMs, int readMs) {
        if (url == null) {
            return null;
        }
        HttpURLConnection c = null;
        try {
            c = open(url);
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
            c.setRequestProperty("Connection", "close");
            if (c.getResponseCode() >= 400) {
                return null;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
            }
            r.close();
            String s = sb.toString();
            return s.isEmpty() ? null : s;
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

    /** DELETE returning "status|body", or null when the request could not be sent. */
    public static String delete(String url, String token) {
        if (url == null) {
            return null;
        }
        HttpURLConnection c = null;
        try {
            c = open(url);
            c.setRequestMethod("DELETE");
            c.setConnectTimeout(12000);
            c.setReadTimeout(15000);
            if (token != null && !token.isEmpty()) {
                c.setRequestProperty("X-Admin-Token", token);
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (in != null) {
                BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
                r.close();
            }
            return code + "|" + sb;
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

    /**
     * Opens a connection for streaming, following redirects by hand so the caller
     * sees the final response. The caller owns the returned connection.
     */
    public static HttpURLConnection connect(String url, int connectMs, int readMs) throws IOException {
        String cur = url;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection c = open(cur);
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Referer", "https://t.me/");
            c.setRequestProperty("Accept", "*/*");
            int code = c.getResponseCode();
            if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308) {
                return c;
            }
            String loc = c.getHeaderField("Location");
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
            if (loc == null) {
                throw new IOException("跳转地址丢失");
            }
            if (loc.startsWith("/")) {
                URL u = new URL(cur);
                cur = u.getProtocol() + "://" + u.getHost() + loc;
            } else {
                cur = loc;
            }
        }
        throw new IOException("无法连接服务器");
    }

    /** Reads a whole response body. */
    public static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }
}
