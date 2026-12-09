package com.study.pwjarvis;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

public final class AppAppearance {
    private AppAppearance() {}
    private static final String PREFS = "pwstudy_appearance";
    private static final String TEXT = "text_color";
    private static final String ACCENT = "accent_color";
    private static final String IMAGE = "background_uri";
    private static final String HOME_FILL = "home_fill", USE_IMAGE = "use_background_image";
    static final int DEFAULT_BACKGROUND = 0xFF05070C;
    public static final int DEFAULT_TEXT = Color.WHITE;
    public static final int DEFAULT_ACCENT = Color.rgb(35, 112, 210);
    // Older app versions and restored backups can contain incompatible preference
    // types. A malformed appearance value must not crash Settings or the home screen.
    // Keep the original value untouched so a future migration can recover it.
    private static int safeInt(Context c, String key, int fallback) {
        try {
            return c.getSharedPreferences(PREFS, 0).getInt(key, fallback);
        } catch (ClassCastException invalid) {
            android.util.Log.w("TweakAppearance", "Invalid colour preference: " + key, invalid);
            return fallback;
        }
    }

    private static String safeString(Context c, String key) {
        try {
            return c.getSharedPreferences(PREFS, 0).getString(key, null);
        } catch (ClassCastException invalid) {
            android.util.Log.w("TweakAppearance", "Invalid image preference: " + key, invalid);
            return null;
        }
    }

    private static boolean safeBoolean(Context c, String key, boolean fallback) {
        try {
            return c.getSharedPreferences(PREFS, 0).getBoolean(key, fallback);
        } catch (ClassCastException invalid) {
            android.util.Log.w("TweakAppearance", "Invalid appearance flag: " + key, invalid);
            return fallback;
        }
    }

    public static int textColor(Context c) { return safeInt(c, TEXT, DEFAULT_TEXT); }
    public static int accentColor(Context c) { return safeInt(c, ACCENT, DEFAULT_ACCENT); }
    public static String backgroundUri(Context c) { return safeString(c, IMAGE); }
    public static void setTextColor(Context c,int color) { c.getSharedPreferences(PREFS,0).edit().putInt(TEXT,color).apply(); }
    public static void setAccentColor(Context c,int color) { c.getSharedPreferences(PREFS,0).edit().putInt(ACCENT,color).apply(); }
    public static void setBackgroundUri(Context c,String uri) {
        android.content.SharedPreferences prefs = c.getSharedPreferences(PREFS, 0);
        String previous = safeString(c, IMAGE);
        if (!prefs.edit().putString(IMAGE, uri).putBoolean(USE_IMAGE, true).commit()) {
            throw new IllegalStateException("Unable to save wallpaper preference");
        }
        deleteReplacedPrivateWallpaper(c, previous, uri);
    }

    /**
     * Delete only files created by the private wallpaper importer, and only
     * after the preference no longer references them. Never delete gallery
     * documents, user files or an unchanged active wallpaper.
     */
    private static void deleteReplacedPrivateWallpaper(Context c, String previous, String current) {
        if (previous == null || previous.equals(current)) return;
        try {
            Uri uri = Uri.parse(previous);
            if (!"file".equals(uri.getScheme())) return;
            java.io.File candidate = new java.io.File(uri.getPath()).getCanonicalFile();
            java.io.File directory = c.getFilesDir().getCanonicalFile();
            String name = candidate.getName();
            if (!directory.equals(candidate.getParentFile())
                    || !name.matches("tweak_wallpaper_[0-9a-fA-F-]{36}\\.jpg")) return;
            if (candidate.exists() && !candidate.delete()) {
                android.util.Log.w("TweakAppearance", "Could not remove replaced private wallpaper");
            }
        } catch (Exception failure) {
            android.util.Log.w("TweakAppearance", "Unable to clean up replaced wallpaper", failure);
        }
    }
    static boolean usesWallpaper(Context c) {
        return backgroundUri(c) != null && safeBoolean(c, USE_IMAGE, true);
    }
    static int homeBackground(Context c) { return safeInt(c, HOME_FILL, DEFAULT_BACKGROUND); }
    static void setHomeBackground(Context c,int colour) {
        c.getSharedPreferences(PREFS,0).edit().putInt(HOME_FILL,colour).putBoolean(USE_IMAGE,false).apply();
    }
    static boolean hasTextColour(Context c) { return c.getSharedPreferences(PREFS,0).contains(TEXT); }
    static void reset(Context c) {
        android.content.SharedPreferences prefs = c.getSharedPreferences(PREFS, 0);
        String previous = safeString(c, IMAGE);
        if (prefs.edit().clear().commit()) deleteReplacedPrivateWallpaper(c, previous, null);
    }

    static int readableOn(int preferred, int background) {
        if (AdvancedColours.contrastRatio(preferred, background) >= 4.5) return preferred;
        int target = AdvancedColours.readableText(background);
        float low = 0f, high = 1f;
        for (int i = 0; i < 9; i++) {
            float mid = (low + high) / 2f;
            int candidate = androidx.core.graphics.ColorUtils.blendARGB(preferred, target, mid);
            if (AdvancedColours.contrastRatio(candidate, background) >= 4.5) high = mid;
            else low = mid;
        }
        return androidx.core.graphics.ColorUtils.blendARGB(preferred, target, high);
    }
    public static void clearBackground(Context c) {
        android.content.SharedPreferences prefs = c.getSharedPreferences(PREFS, 0);
        String previous = safeString(c, IMAGE);
        if (prefs.edit().remove(IMAGE).commit()) deleteReplacedPrivateWallpaper(c, previous, null);
    }

    public static void apply(Activity activity, View root) {
        applyBackground(activity, root, DEFAULT_BACKGROUND, true);
        applyText(root, textColor(activity), accentColor(activity), DEFAULT_BACKGROUND);
    }

    static void applyHomeBackground(Activity activity, View root) {
        applyBackground(activity, root, homeBackground(activity), usesWallpaper(activity));
    }

    private static void applyBackground(Activity activity, View root, int fill, boolean allowImage) {
        root.setBackgroundColor(fill);
        String saved = allowImage ? backgroundUri(activity) : null;
        if (saved != null) {
            try (java.io.InputStream in = activity.getContentResolver().openInputStream(Uri.parse(saved))) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeStream(in,null,bounds);
                if(bounds.outWidth>0 && bounds.outHeight>0){
                    BitmapFactory.Options options=new BitmapFactory.Options();
                    int max=Math.max(1080,Math.min(2400,Math.max(activity.getResources().getDisplayMetrics().widthPixels,activity.getResources().getDisplayMetrics().heightPixels)));
                    // Bound both dimensions and total decoded pixels. A very wide
                    // panorama can otherwise allocate a large bitmap despite sampling.
                    // Use long arithmetic to avoid overflow on malformed image bounds.
                    options.inSampleSize = 1;
                    final long maxPixels = 8_000_000L;
                    while ((long) Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > max
                            || ((long) bounds.outWidth * bounds.outHeight)
                                    / options.inSampleSize / options.inSampleSize > maxPixels) {
                        if (options.inSampleSize > (1 << 28)) break;
                        options.inSampleSize *= 2;
                    }
                    try(java.io.InputStream image=activity.getContentResolver().openInputStream(Uri.parse(saved))){
                        Bitmap bitmap=BitmapFactory.decodeStream(image,null,options);
                        if(bitmap!=null)root.setBackground(new BitmapDrawable(activity.getResources(),bitmap));
                    }
                }
            } catch (SecurityException denied) {
                // Keep the selected URI: access can be restored by the user or provider.
                // Clearing it here would silently discard a user's wallpaper preference.
                android.util.Log.w("TweakAppearance", "Wallpaper access unavailable; retaining selection", denied);
            } catch (Exception transientFailure) {
                // Do not erase the saved wallpaper for a temporary provider/I/O failure.
                // The solid fill remains usable and the URI can be retried next launch.
                android.util.Log.w("TweakAppearance", "Wallpaper temporarily unavailable", transientFailure);
            } catch (OutOfMemoryError tooLarge) {
                android.util.Log.w("TweakAppearance", "Wallpaper too large; using default background");
            }
        }
    }

    private static void applyText(View view, int text, int accent, int surface) {
        if (view.getBackground() instanceof android.graphics.drawable.ColorDrawable) {
            int fill = ((android.graphics.drawable.ColorDrawable) view.getBackground()).getColor();
            surface = androidx.core.graphics.ColorUtils.compositeColors(fill, surface);
        }
        if (view instanceof TextView) {
            ((TextView)view).setTextColor(readableOn(text, surface));
            if (view instanceof Button) {
                ((Button)view).setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent));
                ((Button)view).setTextColor(readableOn(text, accent));
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) applyText(group.getChildAt(i), text, accent, surface);
        }
    }
}
