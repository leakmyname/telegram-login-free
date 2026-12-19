package com.tglight.direct;

import android.text.Spanned;

/** One post of a channel. */
public class Msg {
    /** Cached rich text of {@link #text}; never persisted. */
    public transient Spanned sp;
    public String text = "";
    public String date = "";
    public String views = "";
    public String photo = "";
    public boolean video;
    public String videoUrl = "";
    public String videoThumb = "";
    public String docName = "";
    public String docSize = "";
    public String docUrl = "";
    /** "channel/123" form used to build t.me links. */
    public String single = "";
    public long id;
}
