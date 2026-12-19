package com.tglight.direct;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parsers for the public t.me web preview (channel pages, /s/ feeds and single
 * post embeds). Deliberately free of Android dependencies so it can be tested
 * on a desktop JVM.
 */
public final class TgParser {

    private TgParser() {
    }

    /** Result of parsing one feed page. */
    public static final class Feed {
        /** Newest first. */
        public final List<Msg> messages = new ArrayList<>();
        /** Smallest post id on the page, 0 when the page has no numbered posts. */
        public long oldestId;
    }

    // ---------------------------------------------------------------- input

    /**
     * Splits what the user typed or what arrived as a link into
     * {username, messageId}. The id is "" when the input has none.
     * Returns null when the input is not a usable public channel reference.
     */
    public static String[] parseInput(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        while (s.startsWith("@")) {
            s = s.substring(1);
        }
        String path = s;
        int scheme = s.indexOf("://");
        if (scheme >= 0) {
            String rest = s.substring(scheme + 3);
            int slash = rest.indexOf('/');
            path = slash < 0 ? "" : rest.substring(slash + 1);
        } else if (s.regionMatches(true, 0, "t.me/", 0, 5)) {
            path = s.substring(5);
        } else if (s.regionMatches(true, 0, "telegram.me/", 0, 12)) {
            path = s.substring(12);
        }
        int cut = path.indexOf('?');
        if (cut >= 0) {
            path = path.substring(0, cut);
        }
        cut = path.indexOf('#');
        if (cut >= 0) {
            path = path.substring(0, cut);
        }
        String[] seg = path.split("/");
        int i = 0;
        if (seg.length > 0 && seg[0].equalsIgnoreCase("s")) {
            i = 1;
        }
        if (seg.length <= i) {
            return null;
        }
        String user = seg[i].replace(" ", "");
        if (!user.matches("[A-Za-z0-9_]{3,40}")) {
            return null;
        }
        String id = "";
        if (seg.length > i + 1 && seg[i + 1].matches("[0-9]{1,12}")) {
            id = seg[i + 1];
        }
        return new String[]{user, id};
    }

    /** True for t.me/c/... links, which are private and need a real login. */
    public static boolean isPrivateLink(String raw) {
        return raw != null && (raw.contains("/c/") || raw.startsWith("c/"));
    }

    // ------------------------------------------------------------- helpers

    public static String pick(String src, String regex) {
        if (src == null) {
            return null;
        }
        try {
            Matcher m = Pattern.compile(regex, Pattern.DOTALL).matcher(src);
            if (m.find()) {
                String g = m.group(1);
                return g == null ? null : g.trim();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static String nz(String s) {
        return s == null ? "" : s;
    }

    public static String unescape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&apos;", "'")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ").trim();
    }

    /** Turns message HTML into plain text, keeping line breaks. */
    public static String strip(String s) {
        if (s == null) {
            return "";
        }
        return unescape(s.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]+>", ""));
    }

    public static String fixMediaUrl(String s) {
        if (s == null) {
            return "";
        }
        String u = s.replace("&amp;", "&").replace("\\/", "/").trim();
        if (u.startsWith("//")) {
            u = "https:" + u;
        }
        return u.startsWith("http://") ? "https://" + u.substring(7) : u;
    }

    /** True when the link points at a file rather than at a t.me page. */
    public static boolean isDirectFileUrl(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        try {
            String host = new java.net.URI(url).getHost();
            if (host == null) {
                return false;
            }
            host = host.toLowerCase();
            return !host.equals("t.me") && !host.endsWith(".t.me")
                    && !host.equals("telegram.me") && !host.endsWith(".telegram.me");
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String trCounter(String type) {
        if (type == null) {
            return "";
        }
        return type.contains("subscriber") ? "订阅者"
                : type.contains("member") ? "成员"
                : type.contains("online") ? "在线"
                : type.contains("post") ? "条消息"
                : type;
    }

    /** Formats an ISO timestamp from t.me for display. */
    public static String fmtDate(String iso, boolean time24) {
        if (iso == null || iso.isEmpty()) {
            return "";
        }
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = in.parse(iso.length() > 19 ? iso.substring(0, 19) : iso);
            return new SimpleDateFormat(time24 ? "MM-dd HH:mm" : "MM-dd hh:mm a", Locale.CHINA).format(d);
        } catch (Throwable ignored) {
            return iso.length() > 16 ? iso.substring(5, 16).replace("T", " ") : iso;
        }
    }

    // ------------------------------------------------------------- channel

    /**
     * Builds channel info. {@code feed} is the /s/ page, {@code page} the plain
     * channel page (used for the Open Graph tags). Either may be null.
     */
    public static Channel parseChannel(String user, String feed, String page) {
        try {
            if (feed == null && page == null) {
                return null;
            }
            String ogTitle = page != null ? pick(page, "og:title\" content=\"([^\"]*)\"") : null;
            String ogImage = page != null ? pick(page, "og:image\" content=\"([^\"]*)\"") : null;
            String ogDesc = page != null ? pick(page, "og:description\" content=\"([^\"]*)\"") : null;

            String title = null;
            if (feed != null) {
                title = pick(feed, "tgme_channel_info_header_title[^>]*>\\s*<span[^>]*>(.*?)</span>");
                if (title == null) {
                    title = pick(feed, "class=\"tgme_page_title\"[^>]*>\\s*<span[^>]*>(.*?)</span>");
                }
                if (title == null) {
                    title = pick(feed, "class=\"tgme_channel_info_header_title\">([^<]+)<");
                }
                if (title != null) {
                    title = strip(title).trim();
                }
            }
            String docTitle = page != null ? pick(page, "<title>([^<]*)</title>") : null;
            if (docTitle != null) {
                docTitle = unescape(docTitle).replace(" - Telegram", "")
                        .replace(" – Telegram", "").trim();
            }
            if (title == null || title.isEmpty()) {
                if (ogTitle != null && !ogTitle.isEmpty() && !ogTitle.startsWith("Telegram: Contact")) {
                    title = ogTitle;
                } else if (docTitle != null && !docTitle.isEmpty()
                        && !docTitle.startsWith("Telegram: Contact")
                        && !docTitle.equalsIgnoreCase("Telegram")) {
                    title = docTitle;
                } else {
                    return null;
                }
            }

            Channel c = new Channel();
            c.user = user;
            c.title = unescape(title);

            String avatar = ogImage;
            if (feed != null) {
                if (avatar == null) {
                    avatar = pick(feed, "tgme_page_photo_image[^>]*?background-image:url\\('([^']+)'\\)");
                }
                if (avatar == null) {
                    avatar = pick(feed, "tgme_page_photo_image[^>]*>\\s*<img[^>]*src=\"([^\"]+)\"");
                }
                if (avatar == null) {
                    avatar = pick(feed, "tgme_widget_message_user_photo[^>]*>\\s*<img[^>]*src=\"([^\"]+)\"");
                }
            }
            c.avatar = avatar == null ? "" : fixMediaUrl(avatar);

            if (feed != null) {
                Matcher m = Pattern.compile(
                        "class=\"counter_value\">([^<]*)<[^>]*>\\s*<span class=\"counter_type\">([^<]*)<")
                        .matcher(feed);
                String firstVal = null;
                String firstType = null;
                while (m.find()) {
                    String v = m.group(1).replace('\u00a0', ' ');
                    String t = m.group(2).trim();
                    if (firstVal == null) {
                        firstVal = v;
                        firstType = t;
                    }
                    if (t.contains("subscriber") || t.contains("member")) {
                        c.subs = v + " " + trCounter(t);
                        break;
                    }
                }
                if (c.subs.isEmpty() && firstVal != null) {
                    c.subs = firstVal + " " + trCounter(firstType);
                }
            }
            if (c.subs.isEmpty() && page != null) {
                String extra = pick(page, "tgme_page_extra\">([^<]+)<");
                if (extra != null) {
                    c.subs = unescape(extra).replace("subscribers", "订阅者")
                            .replace("members", "成员").replace("online", "在线");
                }
            }
            if (c.subs.isEmpty() && ogDesc != null) {
                String n = pick(ogDesc, "([0-9][0-9\\s.,]*)\\s*subscribers");
                if (n != null) {
                    c.subs = n.trim() + " 订阅者";
                }
            }

            String desc = feed != null
                    ? pick(feed, "tgme_channel_info_description[^>]*>(.*?)</div>") : null;
            if (desc != null) {
                desc = strip(desc);
            }
            if ((desc == null || desc.isEmpty()) && page != null) {
                desc = pick(page, "tgme_page_description[^>]*>(.*?)</div>");
                if (desc != null) {
                    desc = strip(desc);
                }
            }
            if ((desc == null || desc.isEmpty()) && ogDesc != null && !ogDesc.contains("subscriber")) {
                desc = unescape(ogDesc);
            }
            if (desc == null) {
                desc = "";
            }
            if (desc.length() > 240) {
                desc = desc.substring(0, 240) + "…";
            }
            c.desc = desc;
            return c;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------ messages

    /** Parses every post found in a feed page or a single post embed. */
    public static Feed parseMessages(String user, String html) {
        Feed out = new Feed();
        if (html == null) {
            return out;
        }
        try {
            String sep = html.contains("data-post=\"") ? "data-post=\"" : "tgme_widget_message_wrap";
            int from = html.indexOf(sep);
            while (from >= 0) {
                int to = html.indexOf(sep, from + sep.length());
                String chunk = html.substring(from, to < 0 ? html.length() : to);
                Msg m = parseOne(user, chunk);
                if (m != null) {
                    out.messages.add(m);
                    if (m.id > 0 && (out.oldestId == 0 || m.id < out.oldestId)) {
                        out.oldestId = m.id;
                    }
                }
                from = to;
            }
            Collections.sort(out.messages, new Comparator<Msg>() {
                @Override
                public int compare(Msg a, Msg b) {
                    return Long.compare(b.id, a.id);
                }
            });
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static Msg parseOne(String user, String chunk) {
        Msg m = new Msg();

        int t = chunk.indexOf("tgme_widget_message_text");
        if (t >= 0) {
            int gt = chunk.indexOf('>', t);
            int end = chunk.length();
            if (gt >= 0) {
                int footer = chunk.indexOf("tgme_widget_message_footer", gt);
                // The text div closes before the reaction row and the footer. The
                // embed page of a single post shows reactions with a different
                // class, so stop at whichever boundary comes first.
                int[] marks = {footer,
                        chunk.indexOf("tgme_widget_message_reactions", gt),
                        chunk.indexOf("tgme_reaction", gt)};
                for (int mark : marks) {
                    if (mark > gt && mark < end) {
                        int lt = chunk.lastIndexOf('<', mark);
                        end = lt > gt ? lt : mark;
                    }
                }
                if (end > gt) {
                    String txt = chunk.substring(gt + 1, end).trim();
                    while (txt.endsWith("</div>")) {
                        txt = txt.substring(0, txt.length() - 6).trim();
                    }
                    m.text = txt;
                }
            }
        }

        m.date = nz(pick(chunk, "datetime=\"([^\"]+)\""));
        m.views = nz(pick(chunk, "tgme_widget_message_views\"[^>]*>([^<]+)<"));

        int p = chunk.indexOf("tgme_widget_message_photo_wrap");
        if (p >= 0) {
            String seg = chunk.substring(p, Math.min(chunk.length(), p + 1600));
            String url = pick(seg, "background-image:url\\('([^']+)'\\)");
            if (url == null) {
                url = pick(seg, "src=\"(https?://[^\"]+)\"");
            }
            m.photo = url == null ? "" : fixMediaUrl(url);
        }

        if (chunk.contains("tgme_widget_message_video_player") || chunk.contains("tgme_widget_message_video_wrap")) {
            m.video = true;
            String v = pick(chunk, "<video[^>]+src=\"([^\"]+)\"");
            if (v == null) {
                v = pick(chunk, "src=\"(https?://[^\"]+\\.mp4[^\"]*)\"");
            }
            m.videoUrl = v == null ? "" : fixMediaUrl(unescape(v));
            String th = pick(chunk, "tgme_widget_message_video_thumb[^>]*background-image:url\\('([^']+)'\\)");
            if (th == null) {
                th = pick(chunk, "tgme_widget_message_video_thumb[^>]*src=\"([^\"]+)\"");
            }
            m.videoThumb = th == null ? "" : fixMediaUrl(th);
        }

        int d = chunk.indexOf("tgme_widget_message_document");
        if (d >= 0) {
            String seg = chunk.substring(d, Math.min(chunk.length(), d + 1200));
            String name = pick(seg, "document_title[^>]*>([^<]+)<");
            if (name == null) {
                name = pick(seg, "document_wrap[^>]*>\\s*([^<]+)<");
            }
            m.docName = name == null ? "" : unescape(name).trim();
            String size = pick(seg, "document_extra[^>]*>([^<]+)<");
            m.docSize = size == null ? "" : unescape(size).trim();
            String href = pick(seg, "document_wrap[^>]*href=\"(https?://[^\"]+)\"");
            if (href != null) {
                String u = unescape(href);
                // The public preview only links back to the post itself; that is not a file.
                if (isDirectFileUrl(u)) {
                    m.docUrl = u;
                }
            }
        }

        String id = pick(chunk, "data-post=\"[^/\"]*/([0-9]+)\"");
        if (id != null) {
            try {
                m.id = Long.parseLong(id);
                m.single = user + "/" + m.id;
            } catch (Throwable ignored) {
            }
        }

        if (m.text.isEmpty() && m.photo.isEmpty() && !m.video && m.docName.isEmpty()) {
            return null;
        }
        return m;
    }

    // --------------------------------------------------------------- media

    /** Extracts a video or file link from an embedded post page. */
    public static String mediaUrl(String html, boolean video) {
        if (html == null) {
            return null;
        }
        if (video) {
            String u = pick(html, "<video[^>]+src=\"([^\"]+)\"");
            if (u == null) {
                u = pick(html, "<source[^>]+src=\"([^\"]+)\"");
            }
            if (u == null) {
                u = pick(html, "\"mp4\"\\s*:\\s*\"([^\"]+)\"");
            }
            if (u == null) {
                u = pick(html, "(https?:\\/\\/[^\"'<>\\s]+?\\.mp4[^\"'<>\\s]*)");
            }
            if (u == null) {
                u = pick(html, "(//[^\"'<>\\s]+?\\.mp4[^\"'<>\\s]*)");
            }
            if (u == null) {
                return null;
            }
            String fixed = fixMediaUrl(unescape(u));
            return fixed.isEmpty() ? null : fixed;
        }
        String u = pick(html, "(https?://[^\"'<>\\s]+\\.(?:pdf|zip|rar|7z|apk|docx?|xlsx?|pptx?|txt|epub|csv|mp3|m4a|mp4))");
        return u == null ? null : unescape(u);
    }
}
