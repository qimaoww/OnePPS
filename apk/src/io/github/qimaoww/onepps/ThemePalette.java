package io.github.qimaoww.onepps;

import android.graphics.Color;

public final class ThemePalette {
    public final boolean dark;
    public final int page;
    public final int card;
    public final int cardStroke;
    public final int inset;
    public final int insetStroke;
    public final int line;
    public final int ink;
    public final int muted;
    public final int blue;
    public final int blueStart;
    public final int blueEnd;
    public final int blueRim;
    public final int cyan;
    public final int accent;
    public final int tint;
    public final int tintStroke;
    public final int green;
    public final int greenBg;
    public final int amber;
    public final int amberBg;
    public final int amberRimSoft;
    public final int amberStart;
    public final int amberEnd;
    public final int amberRim;
    public final int turbo;
    public final int turboStart;
    public final int turboEnd;
    public final int turboRim;
    public final int danger;
    public final int dangerBg;
    public final int dangerRim;
    public final int swOff;
    public final int swOffStroke;
    public final int logBg;

    // Deep obsidian-cobalt hero instrument tokens (constant across dark & light)
    public final int meter0 = Color.parseColor("#081436");
    public final int meter1 = Color.parseColor("#12349C");
    public final int meter2 = Color.parseColor("#1D5CF2");
    public final int meter3 = Color.parseColor("#2785FF");
    public final int meterRim = Color.parseColor("#5C74C6FF");
    public final int meterMint = Color.parseColor("#7CFFE0");
    public final int meterCyan = Color.parseColor("#5CE8FF");
    public final int meterSubtle = Color.parseColor("#D8E8FF");

    private ThemePalette(
            boolean dark, int page, int card, int cardStroke,
            int inset, int insetStroke, int line,
            int ink, int muted,
            int blue, int blueStart, int blueEnd, int blueRim,
            int cyan, int accent, int tint, int tintStroke,
            int green, int greenBg,
            int amber, int amberBg, int amberRimSoft, int amberStart, int amberEnd, int amberRim,
            int turbo, int turboStart, int turboEnd, int turboRim,
            int danger, int dangerBg, int dangerRim,
            int swOff, int swOffStroke, int logBg
    ) {
        this.dark = dark;
        this.page = page;
        this.card = card;
        this.cardStroke = cardStroke;
        this.inset = inset;
        this.insetStroke = insetStroke;
        this.line = line;
        this.ink = ink;
        this.muted = muted;
        this.blue = blue;
        this.blueStart = blueStart;
        this.blueEnd = blueEnd;
        this.blueRim = blueRim;
        this.cyan = cyan;
        this.accent = accent;
        this.tint = tint;
        this.tintStroke = tintStroke;
        this.green = green;
        this.greenBg = greenBg;
        this.amber = amber;
        this.amberBg = amberBg;
        this.amberRimSoft = amberRimSoft;
        this.amberStart = amberStart;
        this.amberEnd = amberEnd;
        this.amberRim = amberRim;
        this.turbo = turbo;
        this.turboStart = turboStart;
        this.turboEnd = turboEnd;
        this.turboRim = turboRim;
        this.danger = danger;
        this.dangerBg = dangerBg;
        this.dangerRim = dangerRim;
        this.swOff = swOff;
        this.swOffStroke = swOffStroke;
        this.logBg = logBg;
    }

    public static ThemePalette of(boolean dark) {
        if (dark) {
            return new ThemePalette(
                    true,
                    Color.parseColor("#090D16"), // page
                    Color.parseColor("#111725"), // card
                    Color.parseColor("#1E2A42"), // cardStroke
                    Color.parseColor("#192236"), // inset
                    Color.parseColor("#25334F"), // insetStroke
                    Color.parseColor("#1D2840"), // line
                    Color.parseColor("#F2F6FF"), // ink
                    Color.parseColor("#8D9EBD"), // muted
                    Color.parseColor("#2460FF"), // blue
                    Color.parseColor("#1D52F0"), // blueStart
                    Color.parseColor("#3584FF"), // blueEnd
                    Color.parseColor("#6BAEFF"), // blueRim
                    Color.parseColor("#4CE0FF"), // cyan
                    Color.parseColor("#7EB5FF"), // accent
                    Color.parseColor("#172544"), // tint
                    Color.parseColor("#274073"), // tintStroke
                    Color.parseColor("#5CF2C8"), // green
                    Color.parseColor("#102826"), // greenBg
                    Color.parseColor("#F5A623"), // amber
                    Color.parseColor("#2A2112"), // amberBg
                    Color.parseColor("#5C431C"), // amberRimSoft
                    Color.parseColor("#C97608"), // amberStart
                    Color.parseColor("#F5A92A"), // amberEnd
                    Color.parseColor("#FFD17A"), // amberRim
                    Color.parseColor("#FF5E42"), // turbo
                    Color.parseColor("#D43B22"), // turboStart
                    Color.parseColor("#FF6947"), // turboEnd
                    Color.parseColor("#FFA18A"), // turboRim
                    Color.parseColor("#FF8D85"), // danger
                    Color.parseColor("#2C1820"), // dangerBg
                    Color.parseColor("#5E2B36"), // dangerRim
                    Color.parseColor("#1E283D"), // swOff
                    Color.parseColor("#314161"), // swOffStroke
                    Color.parseColor("#0B101B")  // logBg
            );
        }
        return new ThemePalette(
                false,
                Color.parseColor("#EDF1F8"), // page
                Color.parseColor("#FFFFFF"), // card
                Color.parseColor("#D8E2F0"), // cardStroke
                Color.parseColor("#F1F5FB"), // inset
                Color.parseColor("#DCE5F2"), // insetStroke
                Color.parseColor("#E3EAF4"), // line
                Color.parseColor("#10192B"), // ink
                Color.parseColor("#61718D"), // muted
                Color.parseColor("#1E56F2"), // blue
                Color.parseColor("#1A4EE8"), // blueStart
                Color.parseColor("#2F7BFF"), // blueEnd
                Color.parseColor("#78B4FF"), // blueRim
                Color.parseColor("#0098C7"), // cyan
                Color.parseColor("#1B50DC"), // accent
                Color.parseColor("#EAF1FF"), // tint
                Color.parseColor("#C8DCFF"), // tintStroke
                Color.parseColor("#0E7F5B"), // green
                Color.parseColor("#E4F7F0"), // greenBg
                Color.parseColor("#C87604"), // amber
                Color.parseColor("#FEF5E4"), // amberBg
                Color.parseColor("#F3D299"), // amberRimSoft
                Color.parseColor("#C97506"), // amberStart
                Color.parseColor("#EC9A1C"), // amberEnd
                Color.parseColor("#FFC96B"), // amberRim
                Color.parseColor("#DC3F26"), // turbo
                Color.parseColor("#CC341D"), // turboStart
                Color.parseColor("#F25A3C"), // turboEnd
                Color.parseColor("#FF9D87"), // turboRim
                Color.parseColor("#C4322B"), // danger
                Color.parseColor("#FDECEB"), // dangerBg
                Color.parseColor("#F5C2BE"), // dangerRim
                Color.parseColor("#DCE4F0"), // swOff
                Color.parseColor("#C3D0E3"), // swOffStroke
                Color.parseColor("#F4F7FC")  // logBg
        );
    }
}
