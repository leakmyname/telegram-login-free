package com.tglight.direct;

import java.util.ArrayList;
import java.util.List;

/** A slice of channel messages, newest first. */
public class Page {
    public Channel channel;
    public final List<Msg> messages = new ArrayList<>();
    public boolean hasMore;
}
