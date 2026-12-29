package com.radiokaki;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The main colours of a cover, for the glow around it. */
final class Shades {
    static final int COUNT = 4;
    private static final int BINS = 24;
    /** The app's light blue and purple, as in {@code Ui.CYAN} and {@code Ui.VIOLET}. */
    private static final int[] PLAIN = {0xFF22D3EE, 0xFF8B5CF6, 0xFF22D3EE, 0xFF8B5CF6};

    private Shades() {}

    /**
     * Picks up to four distinct strong hues from ARGB pixels of the cover scaled to 32 by 32,
     * and returns {@link #COUNT} bright colours of them. For a cover without colour, such as a
     * black one, the app's own.
     */
    static int[] of(int[] pixels) {
        final double[] weight = new double[BINS];
        double[] x = new double[BINS], y = new double[BINS];
        for (int c : pixels) {
            float r = (c >> 16 & 255) / 255f, g = (c >> 8 & 255) / 255f, b = (c & 255) / 255f;
            float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
            float d = max - min, l = (max + min) / 2;
            if (d == 0) continue;
            float s = d / (1 - Math.abs(2 * l - 1));
            float h = 60 * (max == r ? (g - b) / d + 6 : max == g ? (b - r) / d + 2 : (r - g) / d + 4);
            h %= 360;
            double w = s * s * (1 - Math.abs(l - .5f) * 1.6) * (c >>> 24) / 255;
            if (w <= .02) continue;
            int bin = (int) (h / (360 / BINS)) % BINS;
            weight[bin] += w;
            x[bin] += w * Math.cos(Math.toRadians(h));
            y[bin] += w * Math.sin(Math.toRadians(h));
        }

        Integer[] order = new Integer[BINS];
        for (int i = 0; i < BINS; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> Double.compare(weight[b], weight[a]));
        List<Float> hues = new ArrayList<>();
        for (int bin : order) {
            if (weight[bin] <= 8 || hues.size() == COUNT) break;
            float h = (float) (Math.toDegrees(Math.atan2(y[bin], x[bin])) + 360) % 360;
            boolean distinct = true;
            for (float other : hues) {
                distinct &= Math.abs((h - other + 540) % 360 - 180) > 28;
            }
            if (distinct) hues.add(h);
        }
        if (hues.isEmpty()) return PLAIN.clone();

        float first = hues.get(0);
        float[] ring;
        if (hues.size() == 1) {
            ring = new float[] {first, first + 28, first, first - 28};
        } else if (hues.size() == 2) {
            ring = new float[] {first, hues.get(1), first + 20, hues.get(1) - 20};
        } else {
            ring = new float[] {first, hues.get(1), hues.get(2), hues.get(hues.size() == 3 ? 1 : 3)};
        }
        int[] colors = new int[COUNT];
        for (int i = 0; i < COUNT; i++) colors[i] = hsl(ring[i], .9f, i % 2 == 0 ? .55f : .66f);
        return colors;
    }

    /** An opaque colour from a hue in degrees, saturation and lightness. */
    static int hsl(float h, float s, float l) {
        float a = s * Math.min(l, 1 - l);
        int color = 0xFF000000;
        int[] at = {0, 8, 4};  // Red, green, blue
        for (int i = 0; i < 3; i++) {
            float k = (at[i] + (h + 360) / 30) % 12;
            float v = l - a * Math.max(-1, Math.min(1, Math.min(k - 3, 9 - k)));
            color |= Math.round(v * 255) << (16 - 8 * i);
        }
        return color;
    }
}
