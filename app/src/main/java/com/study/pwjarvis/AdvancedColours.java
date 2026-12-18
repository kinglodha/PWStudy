package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import java.util.Locale;

/**
 * Shared, non-destructive colour preferences for Home, PDF, Player and Telegram.
 * This class deliberately does not alter existing layouts or reader bitmaps.
 */
public final class AdvancedColours {
    private AdvancedColours() {}
    private static final String STORE = "tweak_advanced_colours_v1";
    public static final String HOME_BACKGROUND = "home_background";
    public static final String HOME_ACCENT = "home_accent";
    public static final String PDF_BACKGROUND = "pdf_background";
    public static final String PDF_TOOLBAR = "pdf_toolbar";
    public static final String PDF_BUTTON = "pdf_button";
    public static final String PDF_ACCENT = "pdf_accent";
    public static final String PLAYER_BACKGROUND = "player_background";
    public static final String PLAYER_ACCENT = "player_accent";
    public static final String TELEGRAM_BACKGROUND = "telegram_background";
    public static final int HUE_SECTORS = 24;
    public static final int SHADE_RINGS = 5;
    public static final int AMOLED_BLACK = Color.BLACK;

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    public static boolean isSupported(String key) {
        return HOME_BACKGROUND.equals(key) || HOME_ACCENT.equals(key)
            || PDF_BACKGROUND.equals(key) || PDF_TOOLBAR.equals(key)
            || PDF_BUTTON.equals(key) || PDF_ACCENT.equals(key)
            || PLAYER_BACKGROUND.equals(key) || PLAYER_ACCENT.equals(key)
            || TELEGRAM_BACKGROUND.equals(key);
    }

    public static int defaultFor(String key) {
        if (!isSupported(key)) throw new IllegalArgumentException("Unknown colour slot");
        if (HOME_BACKGROUND.equals(key) || PDF_BACKGROUND.equals(key)
                || PLAYER_BACKGROUND.equals(key) || TELEGRAM_BACKGROUND.equals(key))
            return AMOLED_BLACK;
        if (PDF_TOOLBAR.equals(key)) return 0xFF111827;
        if (PDF_BUTTON.equals(key)) return 0xFF263244;
        return 0xFF2370D2;
    }

    public static int get(Context context, String key) {
        // Restored backups or older releases may store a colour slot as a String.
        // Never let a malformed preference crash Settings, PDF or the player.
        int fallback = defaultFor(key);
        try {
            return prefs(context).getInt(key, fallback);
        } catch (ClassCastException legacyType) {
            // Some older backups serialized colours as hex strings rather than ints.
            // Recover valid values without rewriting the backup or other preferences.
            try {
                Object stored = prefs(context).getAll().get(key);
                if (stored instanceof String) {
                    String hex = ((String) stored).trim();
                    if (hex.matches("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")) {
                        return parseHex(hex);
                    }
                }
            } catch (RuntimeException readError) {
                android.util.Log.w("TweakColours", "Could not recover legacy colour for " + key, readError);
            }
            android.util.Log.w("TweakColours", "Invalid legacy colour for " + key, legacyType);
            return fallback;
        } catch (RuntimeException error) {
            // Unavailable storage and OEM read failures must not crash readers.
            // Preserve the original value for a future migration or retry.
            android.util.Log.w("TweakColours", "Could not read saved colour for " + key, error);
            return fallback;
        }
    }

    public static void save(Context context, String key, int colour) {
        if (!isSupported(key)) throw new IllegalArgumentException("Unknown colour slot");
        prefs(context).edit().putInt(key, colour).apply();
    }

    public static void reset(Context context, String key) {
        if (!isSupported(key)) throw new IllegalArgumentException("Unknown colour slot");
        prefs(context).edit().remove(key).apply();
    }

    // Stable names for all 24 hue sectors and five shade rings (120 unique shades).
    // Keep these indices stable: saved palette selections must not change meaning.
    private static final String[] HUE_NAMES = {
        "Red", "Vermilion", "Orange", "Amber", "Gold", "Lime",
        "Chartreuse", "Leaf", "Green", "Jade", "Turquoise", "Aqua",
        "Cyan", "Azure", "Blue", "Indigo", "Violet", "Purple",
        "Magenta", "Orchid", "Rose", "Crimson", "Ruby", "Scarlet"
    };
    private static final String[] SHADE_NAMES = {
        "Deep", "Dark", "Balanced", "Light", "Pastel"
    };

    private static void checkPalettePosition(int sector, int ring) {
        if (sector < 0 || sector >= HUE_SECTORS || ring < 0 || ring >= SHADE_RINGS)
            throw new IllegalArgumentException("Palette position out of bounds");
    }

    /** Human-readable, unique and stable name for each of the 120 palette swatches. */
    public static String paletteName(int sector, int ring) {
        checkPalettePosition(sector, ring);
        return SHADE_NAMES[ring] + " " + HUE_NAMES[sector];
    }

    /** Resolve a shade name to its stable swatch index, or -1 if unknown. */
    public static int paletteIndex(String name) {
        if (name == null) return -1;
        for (int sector = 0; sector < HUE_SECTORS; sector++) {
            for (int ring = 0; ring < SHADE_RINGS; ring++) {
                if (paletteName(sector, ring).equalsIgnoreCase(name.trim()))
                    return sector * SHADE_RINGS + ring;
            }
        }
        return -1;
    }

    public static int paletteColour(int sector, int ring) {
        checkPalettePosition(sector, ring);
        float hue = sector * (360f / HUE_SECTORS);
        float[] saturation = {0.86f, 0.78f, 0.70f, 0.56f, 0.32f};
        float[] value = {0.28f, 0.46f, 0.66f, 0.84f, 0.98f};
        return Color.HSVToColor(new float[]{hue, saturation[ring], value[ring]});
    }

    public static int fromHsv(float hue, float saturation, float value, int alpha) {
        if (!Float.isFinite(hue) || !Float.isFinite(saturation) || !Float.isFinite(value))
            throw new IllegalArgumentException("Non-finite HSV value");
        float wrappedHue = ((hue % 360f) + 360f) % 360f;
        int opaque = Color.HSVToColor(new float[]{wrappedHue, clamp(saturation), clamp(value)});
        return (opaque & 0x00FFFFFF) | (clampByte(alpha) << 24);
    }

    public static int fromRgb(int red, int green, int blue, int alpha) {
        return Color.argb(clampByte(alpha), clampByte(red), clampByte(green), clampByte(blue));
    }

    private static float clamp(float n) { return Math.max(0f, Math.min(1f, n)); }
    private static int clampByte(int n) { return Math.max(0, Math.min(255, n)); }

    /** Accepts #RRGGBB and #AARRGGBB; rejects malformed values. */
    public static int parseHex(String value) {
        if (value == null || !value.matches("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?"))
            throw new IllegalArgumentException("Use #RRGGBB or #RRGGBBAA");
        String hex = value.substring(1);
        if (hex.length() == 6) return Color.parseColor(value);
        int rgb = (int) Long.parseLong(hex.substring(0, 6), 16);
        int alpha = Integer.parseInt(hex.substring(6), 16);
        return (alpha << 24) | rgb;
    }

    public static String toHex(int colour, boolean includeAlpha) {
        if (includeAlpha)
            return String.format(Locale.ROOT, "#%02X%02X%02X%02X",
                    Color.red(colour), Color.green(colour), Color.blue(colour), Color.alpha(colour));
        return String.format(Locale.ROOT, "#%02X%02X%02X",
                Color.red(colour), Color.green(colour), Color.blue(colour));
    }

    /** WCAG relative luminance, with translucent foreground composited first. */
    public static double contrastRatio(int foreground, int background) {
        int blended = composite(foreground, background);
        double a = luminance(blended);
        double b = luminance(background);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static int composite(int foreground, int background) {
        double alpha = Color.alpha(foreground) / 255.0;
        return Color.rgb(
            (int) Math.round(Color.red(foreground) * alpha + Color.red(background) * (1 - alpha)),
            (int) Math.round(Color.green(foreground) * alpha + Color.green(background) * (1 - alpha)),
            (int) Math.round(Color.blue(foreground) * alpha + Color.blue(background) * (1 - alpha)));
    }

    private static double luminance(int colour) {
        return 0.2126 * channel(Color.red(colour))
             + 0.7152 * channel(Color.green(colour))
             + 0.0722 * channel(Color.blue(colour));
    }

    private static double channel(int byteValue) {
        double c = byteValue / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    public static int readableText(int background) {
        return contrastRatio(Color.WHITE, background) >= contrastRatio(Color.BLACK, background)
                ? Color.WHITE : Color.BLACK;
    }
}
