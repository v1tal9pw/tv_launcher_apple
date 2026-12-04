package com.gathin.tvhome;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class LiquidGlassIconTest {

    @Test
    public void withAlphaReplacesAlphaChannelAndClamps() {
        assertEquals(0x80112233, LiquidGlassIconDrawable.withAlpha(0xFF112233, 0x80));
        assertEquals(0x00112233, LiquidGlassIconDrawable.withAlpha(0xFF112233, -10));
        assertEquals(0xFF112233, LiquidGlassIconDrawable.withAlpha(0x00112233, 300));
    }

    @Test
    public void mixWithWhiteMovesRgbTowardWhiteKeepingAlpha() {
        assertEquals(0x80000000, LiquidGlassIconDrawable.mixWithWhite(0x80000000, 0f));
        assertEquals(0x80FFFFFF, LiquidGlassIconDrawable.mixWithWhite(0x80000000, 1f));
        assertEquals(0xFF808080, LiquidGlassIconDrawable.mixWithWhite(0xFF000000, 0.5f));
    }

    @Test
    public void darkenScalesRgbDownKeepingAlpha() {
        assertEquals(0xAA64C8FF, LiquidGlassIconDrawable.darken(0xAA64C8FF, 0f));
        assertEquals(0xAA000000, LiquidGlassIconDrawable.darken(0xAA64C8FF, 1f));
        assertEquals(0xFF326480, LiquidGlassIconDrawable.darken(0xFF64C8FF, 0.5f));
    }
}
