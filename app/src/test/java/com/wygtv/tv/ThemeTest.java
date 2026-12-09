package com.wygtv.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class ThemeTest {
    @Test public void everyThemeHasAPaletteAndUnknownFallsBackToMidnight() {
        for (String k : Theme.KEYS) { Theme.apply(k); assertEquals(k, Theme.key); assertNotEquals(0, Theme.PANEL); }
        Theme.apply("nonsense");
        assertEquals("midnight", Theme.key);
        assertEquals(Theme.DEFAULT, Theme.KEYS[0]);
        assertFalse(Theme.steampunk());
        assertEquals(Theme.KEYS.length, Theme.LABELS.length);
    }
    @Test public void removedThemesMoveToMidnight() {
        for (String gone : new String[]{"blue", "royal", "green", "daylight"}) {
            for (String k : Theme.KEYS) assertNotEquals(gone, k);
            assertEquals("midnight", Theme.migrate(gone));
        }
        assertEquals("midnight", Theme.migrate(null));
        assertEquals("midnight", Theme.migrate(""));
        assertEquals("midnight", Theme.migrate("nonsense"));
        assertEquals("cyan", Theme.migrate("cyan"));
        assertEquals("gold", Theme.migrate("gold"));
    }
    @Test public void everyThemeHasBronzeOrGoldTrim() {
        for (String k : Theme.KEYS) {
            Theme.apply(k);
            int r = (Theme.STROKE >> 16) & 0xff, g = (Theme.STROKE >> 8) & 0xff, b = Theme.STROKE & 0xff;
            assertTrue(k, r > g && g > b);
        }
        Theme.apply(Theme.DEFAULT);
    }
    @Test public void glassIsSeeThrough() {
        Theme.glass = false;
        int solid = Theme.surface(false)[0] >>> 24;
        assertEquals(0xff112233, Theme.pane(0xff112233));
        Theme.glass = true;
        assertTrue((Theme.surface(false)[0] >>> 24) < solid);
        assertTrue((Theme.pane(0xff112233) >>> 24) < 0xff);
        Theme.glass = false;
    }
    @Test public void alphaAndMix() {
        assertEquals(0x80123456, Theme.alpha(0xff123456, 0x80));
        assertEquals(0xff000000, Theme.mix(0xff000000, 0xffffffff, 0f));
        assertEquals(0xff808080, Theme.mix(0xff000000, 0xffffffff, 0.5f));
    }
    /** WCAG relative luminance contrast ratio of two colours. */
    private static double contrast(int a, int b) {
        double la = lum(a), lb = lum(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }
    private static double lum(int c) {
        double[] v = new double[3];
        for (int i = 0; i < 3; i++) { double x = ((c >> (16 - 8 * i)) & 0xff) / 255.0; v[i] = x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4); }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }
    @Test public void easyToReadThemesMeetContrast() {
        for (String k : new String[]{"contrast", "midnight", "amber"}) {
            Theme.apply(k);
            assertEquals(k, Theme.key);
            int row = Theme.mix(Theme.PANEL, Theme.BG, 0.55f), focus = Theme.mix(Theme.FOCUS, 0xffffffff, 0.10f);
            // Guide and lists: 7:1 (WCAG AAA) for main text, on every surface it sits on.
            for (int bg : new int[]{Theme.PANEL, row, Theme.BG, Theme.SCREEN, Theme.AIRING, Theme.FOCUS, focus}) assertTrue(k, contrast(Theme.TEXT, bg) >= 7);
            assertTrue(k, contrast(Theme.INK, Theme.TILE_A) >= 7 && contrast(Theme.INK, Theme.TILE_B) >= 7);
            // Secondary, hint (disabled), accent and heading text: at least AA (4.5:1).
            for (int fg : new int[]{Theme.MUTED, Theme.HINT, Theme.ACCENT, Theme.HEADER}) for (int bg : new int[]{Theme.PANEL, row}) assertTrue(k, contrast(fg, bg) >= 4.5);
            // The focus edge stands out from the screen, the plates and the focused fill (3:1, WCAG non-text).
            for (int bg : new int[]{Theme.SCREEN, Theme.PANEL, Theme.FOCUS}) assertTrue(k, contrast(Theme.STROKE_FOCUS, bg) >= 3);
        }
        Theme.apply(Theme.DEFAULT);
        assertEquals(0xffffffff, Theme.bright());
    }
}
