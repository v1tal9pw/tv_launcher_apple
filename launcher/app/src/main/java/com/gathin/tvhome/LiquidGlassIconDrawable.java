package com.gathin.tvhome;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Circular iOS 26 / tvOS 26 Liquid Glass icon orb for Control Center tiles.
 * Renders a translucent tinted or vibrant glass lens with a convex top-left specular
 * sheen, inner tinted refraction, and a luminous diagonal specular rim.
 * All shaders are rebuilt only on size, style, or focus changes (zero per-frame allocations).
 */
final class LiquidGlassIconDrawable extends Drawable {
    enum Style {
        /** Translucent colored Liquid Glass lens (default for feature/action tiles). */
        TINTED_GLASS,
        /** Vibrant luminous glass orb (active state for Wi-Fi, Bluetooth, Sleep Timer). */
        ACTIVE_GLASS,
        /** Smoky frosted neutral Liquid Glass orb (inactive toggle state). */
        NEUTRAL_GLASS
    }

    private final float unit;
    private int tintColor;
    private Style style;
    private boolean focused;
    private int alpha = 255;

    private float cx;
    private float cy;
    private float radius;
    private int baseAlpha;
    private boolean drawInnerGlow;

    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    LiquidGlassIconDrawable(int tintColor, Style style, float unit) {
        this.tintColor = tintColor;
        this.style = style != null ? style : Style.TINTED_GLASS;
        this.unit = Math.max(0.5f, unit);
        innerGlowPaint.setStyle(Paint.Style.STROKE);
        innerGlowPaint.setStrokeWidth(1.8f * this.unit);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(1.1f * this.unit);
    }

    Style getStyle() {
        return style;
    }

    void setStyle(Style next) {
        Style resolved = next != null ? next : Style.TINTED_GLASS;
        if (resolved == style) return;
        style = resolved;
        rebuildShaders();
        invalidateSelf();
    }

    void setTintColor(int nextTint) {
        if (nextTint == tintColor) return;
        tintColor = nextTint;
        rebuildShaders();
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        rebuildShaders();
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean nextFocused = false;
        if (state != null) {
            for (int s : state) {
                if (s == android.R.attr.state_focused) {
                    nextFocused = true;
                    break;
                }
            }
        }
        if (nextFocused == focused) return false;
        focused = nextFocused;
        rebuildShaders();
        invalidateSelf();
        return true;
    }

    private void rebuildShaders() {
        Rect b = getBounds();
        float w = b.width();
        float h = b.height();
        if (w <= 0f || h <= 0f) {
            radius = 0f;
            return;
        }
        cx = b.left + w * 0.5f;
        cy = b.top + h * 0.5f;
        radius = Math.max(1f, Math.min(w, h) * 0.5f - 0.75f * unit);
        float left = cx - radius;
        float top = cy - radius;
        float right = cx + radius;
        float bottom = cy + radius;

        if (style == Style.ACTIVE_GLASS) {
            baseAlpha = 0;
            drawInnerGlow = true;
            fillPaint.setShader(new LinearGradient(
                    left, top, right, bottom,
                    new int[]{
                            withAlpha(mixWithWhite(tintColor, 0.22f), 0xF5),
                            withAlpha(tintColor, 0xEC),
                            withAlpha(darken(tintColor, 0.18f), 0xF8)
                    },
                    new float[]{0f, 0.48f, 1f},
                    Shader.TileMode.CLAMP));
            sheenPaint.setShader(new RadialGradient(
                    cx - radius * 0.30f, cy - radius * 0.36f, radius * 1.05f,
                    new int[]{focused ? 0x6AFFFFFF : 0x54FFFFFF, 0x18FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP));
            innerGlowPaint.setShader(new LinearGradient(
                    left, top, right, bottom,
                    new int[]{0x42FFFFFF, 0x12FFFFFF, withAlpha(mixWithWhite(tintColor, 0.45f), 0x52)},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            rimPaint.setShader(new LinearGradient(
                    left, top, right, bottom,
                    new int[]{
                            focused ? 0xFFFFFFFF : 0xF2FFFFFF,
                            withAlpha(mixWithWhite(tintColor, 0.65f), focused ? 0x72 : 0x52),
                            withAlpha(mixWithWhite(tintColor, 0.55f), focused ? 0x5E : 0x42),
                            focused ? 0xDEFFFFFF : 0xBAFFFFFF
                    },
                    new float[]{0f, 0.35f, 0.68f, 1f},
                    Shader.TileMode.CLAMP));
        } else if (style == Style.NEUTRAL_GLASS) {
            baseAlpha = 0x24;
            drawInnerGlow = false;
            basePaint.setColor(0xFF0E1420);
            fillPaint.setShader(new LinearGradient(
                    left, top, right, bottom,
                    new int[]{0x3AE6EEFF, 0x16B8C6DC, 0x28D0DCF0},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP));
            sheenPaint.setShader(new RadialGradient(
                    cx - radius * 0.30f, cy - radius * 0.34f, radius * 1.05f,
                    new int[]{focused ? 0x54FFFFFF : 0x3CFFFFFF, 0x10FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP));
            innerGlowPaint.setShader(null);
            rimPaint.setShader(new LinearGradient(
                    left, top, right, bottom,
                    new int[]{
                            focused ? 0xFFFFFFFF : 0xE6FFFFFF,
                            focused ? 0x50FFFFFF : 0x32FFFFFF,
                            focused ? 0x42FFFFFF : 0x26FFFFFF,
                            focused ? 0xD2FFFFFF : 0xA6FFFFFF
                    },
                    new float[]{0f, 0.34f, 0.68f, 1f},
                    Shader.TileMode.CLAMP));
        } else {
            // TINTED_GLASS: translucent jewel-like colored glass with luminous specular rim.
            baseAlpha = 0x46;
            drawInnerGlow = true;
            basePaint.setColor(0xFF101622);
            fillPaint.setShader(new LinearGradient(
                    left, top, right, bottom,
                    new int[]{
                            withAlpha(mixWithWhite(tintColor, 0.26f), 0xC4),
                            withAlpha(tintColor, 0x86),
                            withAlpha(darken(tintColor, 0.22f), 0xB8)
                    },
                    new float[]{0f, 0.50f, 1f},
                    Shader.TileMode.CLAMP));
            sheenPaint.setShader(new RadialGradient(
                    cx - radius * 0.30f, cy - radius * 0.34f, radius * 1.05f,
                    new int[]{focused ? 0x62FFFFFF : 0x4CFFFFFF, 0x18FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP));
            innerGlowPaint.setShader(new LinearGradient(
                    left, top, right, bottom,
                    new int[]{
                            withAlpha(mixWithWhite(tintColor, 0.52f), 0x48),
                            withAlpha(tintColor, 0x24),
                            withAlpha(mixWithWhite(tintColor, 0.38f), 0x64)
                    },
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            rimPaint.setShader(new LinearGradient(
                    left, top, right, bottom,
                    new int[]{
                            focused ? 0xFFFFFFFF : 0xEBFFFFFF,
                            withAlpha(mixWithWhite(tintColor, 0.55f), focused ? 0x6C : 0x48),
                            withAlpha(mixWithWhite(tintColor, 0.45f), focused ? 0x56 : 0x36),
                            focused ? 0xD4FFFFFF : 0xADFFFFFF
                    },
                    new float[]{0f, 0.34f, 0.68f, 1f},
                    Shader.TileMode.CLAMP));
        }
    }

    @Override
    public void draw(Canvas canvas) {
        if (radius <= 0f) return;
        if (baseAlpha > 0) {
            basePaint.setAlpha(baseAlpha * alpha / 255);
            canvas.drawCircle(cx, cy, radius, basePaint);
        }
        fillPaint.setAlpha(alpha);
        canvas.drawCircle(cx, cy, radius, fillPaint);

        sheenPaint.setAlpha(alpha);
        canvas.drawCircle(cx, cy, radius, sheenPaint);

        if (drawInnerGlow) {
            float innerRadius = Math.max(0.5f, radius - 1.35f * unit);
            innerGlowPaint.setAlpha(alpha);
            canvas.drawCircle(cx, cy, innerRadius, innerGlowPaint);
        }

        rimPaint.setAlpha(alpha);
        canvas.drawCircle(cx, cy, radius, rimPaint);
    }

    @Override
    public void setAlpha(int alpha) {
        int clamped = Math.max(0, Math.min(255, alpha));
        if (this.alpha == clamped) return;
        this.alpha = clamped;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        sheenPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    static int withAlpha(int argb, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    static int mixWithWhite(int argb, float amount) {
        float t = Math.max(0f, Math.min(1f, amount));
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        int nr = Math.round(r + (255 - r) * t);
        int ng = Math.round(g + (255 - g) * t);
        int nb = Math.round(b + (255 - b) * t);
        return (a << 24) | (nr << 16) | (ng << 8) | nb;
    }

    static int darken(int argb, float amount) {
        float keep = 1f - Math.max(0f, Math.min(1f, amount));
        int a = (argb >>> 24) & 0xFF;
        int r = Math.round(((argb >>> 16) & 0xFF) * keep);
        int g = Math.round(((argb >>> 8) & 0xFF) * keep);
        int b = Math.round((argb & 0xFF) * keep);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
