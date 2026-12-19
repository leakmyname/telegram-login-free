package com.tglight.direct;

/** Palette and background definitions, kept identical to the original app. */
public final class Theme {
    public static final int C_RED = 0xFFE5484D;

    public static final String[] BG_IDS = {"default", "aurora", "ocean", "sunset", "forest", "grid",
            "paper", "sakura", "bubbles", "clouds", "dots", "waves", "stars", "doodle", "neon", "space"};
    public static final String[] BG_NAMES = {"默认", "极光", "深海", "日落", "森林", "网格", "米白",
            "樱花", "气泡", "云彩", "圆点", "波光", "星空", "涂鸦", "霓虹", "太空"};
    public static final String[] ACCENT_NAMES = {"天蓝", "紫罗兰", "青碧", "落日橙", "玫红", "钢蓝"};

    /** Index 0 is the default pair; 1..5 select from {@link #ACCENTS}. */
    public static final int[][] ACCENTS = {
            {0xFF2AABEE, 0xFF1C7FD0},
            {0xFF7C5CFC, 0xFF5A3BE0},
            {0xFF22B8A8, 0xFF12897C},
            {0xFFE0834B, 0xFFC0632F},
            {0xFFE05B84, 0xFFC03A64},
            {0xFF4B9AD0, 0xFF2C74A8},
    };

    private Theme() {
    }

    public static int[] accentPair(int idx) {
        if (idx > 0 && idx < ACCENTS.length) {
            return ACCENTS[idx];
        }
        return null;
    }

    public static int[] avatarColors() {
        return new int[]{0xFF2AABEE, 0xFF5B8DEF, 0xFF9B6BF2, 0xFF22B8A8, 0xFFE0834B, 0xFFE05B84, 0xFF4B9AD0};
    }

    /** Gradient endpoints: {light0, light1, dark0, dark1}. */
    public static int[] bgGradient(String id) {
        if ("aurora".equals(id)) {
            return new int[]{0xFFEAF3FF, 0xFFD9E7FA, 0xFF12223C, 0xFF070B14};
        }
        if ("ocean".equals(id)) {
            return new int[]{0xFFE3F4FD, 0xFFCCE8F8, 0xFF0B2233, 0xFF04101A};
        }
        if ("sunset".equals(id)) {
            return new int[]{0xFFFFEDE2, 0xFFF9D6E2, 0xFF3A1E2E, 0xFF12080F};
        }
        if ("forest".equals(id)) {
            return new int[]{0xFFE7F6EF, 0xFFD1ECDF, 0xFF0F2A22, 0xFF06110D};
        }
        if ("grid".equals(id)) {
            return new int[]{0xFFF4F8FC, 0xFFE7EEF6, 0xFF0E1621, 0xFF0A1018};
        }
        if ("paper".equals(id)) {
            return new int[]{0xFFFAF5EA, 0xFFEFE5D4, 0xFF211D17, 0xFF12100D};
        }
        if ("sakura".equals(id)) {
            return new int[]{0xFFFDEEF4, 0xFFF6DBE6, 0xFF2B1822, 0xFF150A11};
        }
        if ("bubbles".equals(id)) {
            return new int[]{0xFFE6F5FF, 0xFFD2E9FB, 0xFF0D2233, 0xFF061019};
        }
        if ("clouds".equals(id)) {
            return new int[]{0xFFF7FAFF, 0xFFE6EEF9, 0xFF1A2433, 0xFF0B1119};
        }
        if ("dots".equals(id)) {
            return new int[]{0xFFF6F8FB, 0xFFEAEFF6, 0xFF121620, 0xFF0A0D14};
        }
        if ("waves".equals(id)) {
            return new int[]{0xFFE7F7FD, 0xFFD0EDF8, 0xFF0C2430, 0xFF051218};
        }
        if ("stars".equals(id)) {
            return new int[]{0xFFEDF1FF, 0xFFDDE4FA, 0xFF0B1224, 0xFF04060E};
        }
        if ("doodle".equals(id)) {
            return new int[]{0xFFFBF8F2, 0xFFF1EBE0, 0xFF161A1F, 0xFF0B0E12};
        }
        if ("neon".equals(id)) {
            return new int[]{0xFFF6ECFF, 0xFFEBDCFA, 0xFF241033, 0xFF0C0616};
        }
        if ("space".equals(id)) {
            return new int[]{0xFFECEFFF, 0xFFDADFF7, 0xFF101026, 0xFF07070F};
        }
        return null;
    }
}
