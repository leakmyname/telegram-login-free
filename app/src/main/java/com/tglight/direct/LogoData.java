package com.tglight.direct;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/** Lazily decoded launcher artwork used by the splash screen and brand avatars. */
public final class LogoData {
    private static Bitmap cache;

    private LogoData() {
    }

    public static Bitmap get(Context context) {
        if (cache != null) {
            return cache;
        }
        try {
            cache = BitmapFactory.decodeResource(context.getResources(), R.mipmap.ic_launcher);
        } catch (Throwable ignored) {
            cache = null;
        }
        return cache;
    }
}
