package io.github.qimaoww.onepps.ui.theme;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;

public final class ThemePalette {
    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    private static final String PREF_UI = "onepps_ui_cfg";
    private static final String KEY_THEME_MODE = "theme_mode";

    public final boolean dark;
    public final int page;
    public final int card;
    public final int inset;
    public final int line;
    public final int ink;
    public final int muted;
    public final int blue;
    public final int accent;
    public final int tint;
    public final int green;
    public final int greenBg;
    public final int amber;
    public final int danger;
    public final int dangerBg;
    public final int swOff;
    public final int logBg;

    // WebUI-aligned 3-tier Charge Boost surfaces & accents
    public final int boostBg;
    public final int boostStroke;
    public final int boostInk;
    public final int boostSwitch;
    public final int turboBg;
    public final int turboStroke;
    public final int turboInk;
    public final int turboAccent;
    public final int boostTrack;

    // WebUI-aligned Hero Meter cobalt gradient tokens (constant across light & dark)
    public final int meter0 = Color.parseColor("#102563");
    public final int meter1 = Color.parseColor("#1A49D6");
    public final int meter2 = Color.parseColor("#3987FF");
    public final int meterMint = Color.parseColor("#A4FFDA");
    public final int meterCyan = Color.parseColor("#5CE8FF");
    public final int meterSubtle = Color.parseColor("#DCEAFF");
    public final int meterHairline = Color.parseColor("#36FFFFFF");

    private ThemePalette(
            boolean dark, int page, int card, int inset, int line,
            int ink, int muted, int blue, int accent, int tint,
            int green, int greenBg, int amber, int danger, int dangerBg, int swOff, int logBg,
            int boostBg, int boostStroke, int boostInk, int boostSwitch,
            int turboBg, int turboStroke, int turboInk, int turboAccent,
            int boostTrack
    ) {
        this.dark = dark;
        this.page = page;
        this.card = card;
        this.inset = inset;
        this.line = line;
        this.ink = ink;
        this.muted = muted;
        this.blue = blue;
        this.accent = accent;
        this.tint = tint;
        this.green = green;
        this.greenBg = greenBg;
        this.amber = amber;
        this.danger = danger;
        this.dangerBg = dangerBg;
        this.swOff = swOff;
        this.logBg = logBg;
        this.boostBg = boostBg;
        this.boostStroke = boostStroke;
        this.boostInk = boostInk;
        this.boostSwitch = boostSwitch;
        this.turboBg = turboBg;
        this.turboStroke = turboStroke;
        this.turboInk = turboInk;
        this.turboAccent = turboAccent;
        this.boostTrack = boostTrack;
    }

    public static int getThemeMode(Context ctx) {
        if (ctx == null) return THEME_SYSTEM;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF_UI, Context.MODE_PRIVATE);
        int m = sp.getInt(KEY_THEME_MODE, THEME_SYSTEM);
        return (m == THEME_LIGHT || m == THEME_DARK) ? m : THEME_SYSTEM;
    }

    public static void setThemeMode(Context ctx, int mode) {
        if (ctx == null) return;
        int clamped = (mode == THEME_LIGHT || mode == THEME_DARK) ? mode : THEME_SYSTEM;
        ctx.getApplicationContext().getSharedPreferences(PREF_UI, Context.MODE_PRIVATE)
                .edit().putInt(KEY_THEME_MODE, clamped).apply();
    }

    public static boolean resolveDark(Context ctx) {
        int m = getThemeMode(ctx);
        if (m == THEME_LIGHT) return false;
        if (m == THEME_DARK) return true;
        if (ctx == null) return false;
        int ui = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return ui == Configuration.UI_MODE_NIGHT_YES;
    }

    public static ThemePalette of(boolean dark) {
        if (dark) {
            return new ThemePalette(
                    true,
                    Color.parseColor("#0E121B"), // page
                    Color.parseColor("#191F2B"), // card
                    Color.parseColor("#242D3E"), // inset
                    Color.parseColor("#303948"), // line
                    Color.parseColor("#F3F6FF"), // ink
                    Color.parseColor("#AFBCD3"), // muted
                    Color.parseColor("#245CF3"), // blue
                    Color.parseColor("#97B7FF"), // accent
                    Color.parseColor("#202F50"), // tint
                    Color.parseColor("#87E9BC"), // green
                    Color.parseColor("#163329"), // greenBg
                    Color.parseColor("#FFD27D"), // amber
                    Color.parseColor("#FFADA6"), // danger
                    Color.parseColor("#3A2229"), // dangerBg
                    Color.parseColor("#53617B"), // swOff
                    Color.parseColor("#242D3E"), // logBg
                    Color.parseColor("#25221A"), // boostBg
                    Color.parseColor("#6B5224"), // boostStroke
                    Color.parseColor("#FFE09E"), // boostInk
                    Color.parseColor("#E8A230"), // boostSwitch
                    Color.parseColor("#2E1D1C"), // turboBg
                    Color.parseColor("#7C3B32"), // turboStroke
                    Color.parseColor("#FFB6AA"), // turboInk
                    Color.parseColor("#F05D44"), // turboAccent
                    Color.parseColor("#1E2534")  // boostTrack
            );
        }
        return new ThemePalette(
                false,
                Color.parseColor("#F2F4F8"), // page
                Color.parseColor("#FFFFFF"), // card
                Color.parseColor("#F1F4F9"), // inset
                Color.parseColor("#E5E9F1"), // line
                Color.parseColor("#161E30"), // ink
                Color.parseColor("#606D83"), // muted
                Color.parseColor("#245CF3"), // blue
                Color.parseColor("#2054D7"), // accent
                Color.parseColor("#EAF1FF"), // tint
                Color.parseColor("#13744E"), // green
                Color.parseColor("#E6F6EE"), // greenBg
                Color.parseColor("#94641F"), // amber
                Color.parseColor("#B13831"), // danger
                Color.parseColor("#FFEDE9"), // dangerBg
                Color.parseColor("#BFC9DA"), // swOff
                Color.parseColor("#F1F4F9"), // logBg
                Color.parseColor("#FFF8EB"), // boostBg
                Color.parseColor("#F2CF8D"), // boostStroke
                Color.parseColor("#7C4A03"), // boostInk
                Color.parseColor("#D9820B"), // boostSwitch
                Color.parseColor("#FFF1EE"), // turboBg
                Color.parseColor("#F3B2A5"), // turboStroke
                Color.parseColor("#9C2516"), // turboInk
                Color.parseColor("#D93F28"), // turboAccent
                Color.parseColor("#F8FAFC")  // boostTrack
        );
    }
}
