package com.tglight.direct;

import java.io.File;

/** State of one running download. */
public class Dl {
    public File file;
    public String name = "";
    public String url = "";
    /** wait | run | done | error */
    public String state = "wait";
    public String err = "";
    public long total = -1;
    public long done;
    public boolean cancel;
}
