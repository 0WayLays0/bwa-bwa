package com.waylays.incursion.client;

import net.minecraft.client.gui.GuiGraphics;

/** The film's black bands at the top and bottom of the screen. */
public final class Cinema {
    private Cinema() {}

    /** The bands, {@code f} (0 to 1) of their full height (a tenth of the screen each). */
    public static void bars(GuiGraphics g, int w, int h, float f) {
        if (f <= 0) {
            return;
        }
        float t = Math.min(1, f);
        float ease = t * t * (3 - 2 * t);
        int band = (int) (h * .1f * ease);
        if (band <= 0) {
            return;
        }
        g.fill(0, 0, w, band, 0xF0000000);
        g.fill(0, h - band, w, h, 0xF0000000);
    }

    /** How far down from the top the bands reach at {@code f}. */
    public static int band(int h, float f) {
        float t = Math.max(0, Math.min(1, f));
        return (int) (h * .1f * t * t * (3 - 2 * t));
    }
}
