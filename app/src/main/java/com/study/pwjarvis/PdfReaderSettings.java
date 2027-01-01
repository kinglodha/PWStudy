package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Shared, persistent reader defaults. App and PDF screens use the same settings. */
public final class PdfReaderSettings {
    private PdfReaderSettings() {}
    private static final String FILE = "pwstudy_pdf_settings";
    private static final String TAP_EDGES = "tap_edges_to_turn_pages";
    private static SharedPreferences p(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
    private static int safeInt(SharedPreferences preferences, String key, int fallback) {
        try {
            return preferences.getInt(key, fallback);
        } catch (RuntimeException error) {
            // A damaged or temporarily unavailable preference store must not
            // prevent the reader or Settings from opening with safe defaults.
            android.util.Log.w("TweakPdfSettings", "Unable to read integer preference: " + key, error);
            return fallback;
        }
    }
    private static boolean safeBoolean(SharedPreferences preferences, String key, boolean fallback) {
        try {
            return preferences.getBoolean(key, fallback);
        } catch (RuntimeException error) {
            android.util.Log.w("TweakPdfSettings", "Unable to read boolean preference: " + key, error);
            return fallback;
        }
    }
    public static int theme(Context c) {
        return Math.max(0, Math.min(2, safeInt(p(c), "theme", 0)));
    }
    public static void setTheme(Context c, int value) {
        p(c).edit().putInt("theme", Math.max(0, Math.min(2, value))).apply();
    }
    public static boolean fitWidth(Context c) { return safeBoolean(p(c), "fit_width", false); }
    public static void setFitWidth(Context c, boolean v) { p(c).edit().putBoolean("fit_width", v).apply(); }
    public static boolean keepAwake(Context c) { return safeBoolean(p(c), "keep_awake", false); }
    public static void setKeepAwake(Context c, boolean v) { p(c).edit().putBoolean("keep_awake", v).apply(); }
    public static boolean swipeNavigation(Context c) { return safeBoolean(p(c), "swipe_navigation", true); }
    public static void setSwipeNavigation(Context c, boolean v) { p(c).edit().putBoolean("swipe_navigation", v).apply(); }
    public static boolean tapEdges(Context c) { return safeBoolean(p(c), TAP_EDGES, false); }
    public static void setTapEdges(Context c, boolean enabled) {
        p(c).edit().putBoolean(TAP_EDGES, enabled).apply();
    }
    public static boolean rememberPage(Context c) { return safeBoolean(p(c), "remember_page", true); }
    public static void setRememberPage(Context c, boolean v) { p(c).edit().putBoolean("remember_page", v).apply(); }
    /** 0 disables automatic toolbar hiding. */
    public static int controlsDelay(Context c) {
        int value = safeInt(p(c), "controls_delay", 4);
        return validDelay(value) ? value : 4;
    }
    public static void setControlsDelay(Context c, int seconds) {
        p(c).edit().putInt("controls_delay", validDelay(seconds) ? seconds : 4).apply();
    }
    private static boolean validDelay(int value) {
        return value >= 0 && value <= 10 && value % 2 == 0;
    }
    private static SharedPreferences.Editor editDefaults(Context c, int theme, boolean fit, boolean remember,
            boolean swipe, boolean awake, int delay) {
        if (theme < 0 || theme > 2 || !validDelay(delay))
            throw new IllegalArgumentException("Invalid reader defaults");
        return p(c).edit().putInt("theme", theme).putBoolean("fit_width", fit)
            .putBoolean("remember_page", remember).putBoolean("swipe_navigation", swipe)
            .putBoolean("keep_awake", awake).putInt("controls_delay", delay);
    }
    public static void applyDefaults(Context c, int theme, boolean fit, boolean remember,
            boolean swipe, boolean awake, int delay) {
        editDefaults(c, theme, fit, remember, swipe, awake, delay).apply();
    }
    public static void resetDefaults(Context c) {
        editDefaults(c, 0, false, true, true, false, 4).remove(TAP_EDGES).apply();
    }
    public static org.json.JSONObject exportDefaults(Context c) throws org.json.JSONException {
        return new org.json.JSONObject().put("format", "tweak-reader-settings")
            .put("version", 1).put("theme", theme(c)).put("fit_width", fitWidth(c))
            .put("remember_page", rememberPage(c)).put("swipe_navigation", swipeNavigation(c))
            .put("keep_awake", keepAwake(c)).put("controls_delay", controlsDelay(c))
            .put(TAP_EDGES, tapEdges(c));
    }
    public static void validateDefaults(org.json.JSONObject data) throws org.json.JSONException {
        if (!"tweak-reader-settings".equals(data.get("format"))
            || !Integer.valueOf(1).equals(data.get("version")))
            throw new org.json.JSONException("Unsupported backup format");
        Object theme = data.get("theme"), delay = data.get("controls_delay");
        if (!(theme instanceof Integer) || (Integer)theme < 0 || (Integer)theme > 2
            || !(delay instanceof Integer) || !validDelay((Integer)delay))
            throw new org.json.JSONException("Invalid reader values");
        for (String key : new String[]{"fit_width", "remember_page", "swipe_navigation", "keep_awake"})
            if (!(data.get(key) instanceof Boolean)) throw new org.json.JSONException("Invalid toggle: " + key);
        if (data.has(TAP_EDGES) && !(data.get(TAP_EDGES) instanceof Boolean))
            throw new org.json.JSONException("Invalid toggle: " + TAP_EDGES);
    }
    public static void importDefaults(Context c, org.json.JSONObject data) throws org.json.JSONException {
        validateDefaults(data);
        editDefaults(c, data.getInt("theme"), data.getBoolean("fit_width"),
            data.getBoolean("remember_page"), data.getBoolean("swipe_navigation"),
            data.getBoolean("keep_awake"), data.getInt("controls_delay"))
            .putBoolean(TAP_EDGES, data.optBoolean(TAP_EDGES, false)).apply();
    }
    /**
     * Stable per-document key. String.hashCode() alone can collide for different
     * documents (for example, "Aa" and "BB"). A SHA-256 identity prevents one
     * lecture's saved position from replacing another document's progress.
     */
    private static String pageKey(String document) {
        if (document == null || document.isEmpty())
            throw new IllegalArgumentException("Missing PDF identity");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(document.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder("last_page_v2_");
            for (byte value : digest) {
                int unsigned = value & 255;
                result.append(Character.forDigit(unsigned >>> 4, 16));
                result.append(Character.forDigit(unsigned & 15, 16));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossibleOnAndroid) {
            throw new IllegalStateException("SHA-256 unavailable", impossibleOnAndroid);
        }
    }

    private static String legacyPageKey(String document) {
        return "last_page_" + Integer.toHexString(document.hashCode());
    }

    /** Read the new identity first, then migrate an older reader's saved page. */
    public static int lastPage(Context c, String document) {
        if (document == null || document.isEmpty()) return 0;
        try {
            SharedPreferences preferences = p(c);
            String modern = pageKey(document);
            if (preferences.contains(modern)) {
                try {
                    return Math.max(0, preferences.getInt(modern, 0));
                } catch (ClassCastException malformedModern) {
                    // A corrupted modern value must not hide valid legacy progress.
                    android.util.Log.w("TweakPdfProgress",
                            "Recovering malformed modern saved page", malformedModern);
                }
            }
            String legacy = legacyPageKey(document);
            if (!preferences.contains(legacy)) return 0;
            int page;
            try {
                page = Math.max(0, preferences.getInt(legacy, 0));
            } catch (ClassCastException malformedLegacy) {
                // Preserve the malformed entry for diagnosis; never overwrite it
                // with a fabricated zero-page migration.
                android.util.Log.w("TweakPdfProgress",
                        "Skipping malformed legacy saved page", malformedLegacy);
                return 0;
            }
            // Retain the legacy key so another document with a colliding old hash
            // can still migrate its own previous position on first access.
            preferences.edit().putInt(modern, page).apply();
            return page;
        } catch (RuntimeException error) {
            // Reading progress is optional. Never crash the reader when Android
            // cannot access the preferences store; keep its contents untouched.
            android.util.Log.w("TweakPdfProgress", "Unable to read saved page", error);
            return 0;
        }
    }

    public static void savePage(Context c, String document, int index) {
        if (document == null || document.isEmpty()) return;
        try {
            if (rememberPage(c))
                p(c).edit().putInt(pageKey(document), Math.max(0, index)).apply();
        } catch (RuntimeException error) {
            // Progress persistence is best-effort; a storage failure must not
            // close a document or interrupt page navigation.
            android.util.Log.w("TweakPdfProgress", "Unable to save page", error);
        }
    }

    /**
     * Move only when the destination has no existing progress. A failed rename
     * must not invoke this method; a successful rename must not overwrite an
     * independently opened document's saved position.
     */
    public static void movePage(Context c, String oldId, String newId) {
        if (oldId == null || oldId.isEmpty() || newId == null || newId.isEmpty()
                || oldId.equals(newId)) return;
        try {
            SharedPreferences preferences = p(c);
            String source = pageKey(oldId);
            String destination = pageKey(newId);
            if (preferences.contains(destination)) return;
            if (!preferences.contains(source) && !preferences.contains(legacyPageKey(oldId)))
                return;
            // Read the source directly: lastPage() intentionally returns zero on
            // read errors, which must not overwrite a destination with false progress.
            // Do not turn malformed stored progress into page zero and then
            // delete the original key. Preserve both records for recovery.
            String legacySource = legacyPageKey(oldId);
            int page;
            try {
                if (preferences.contains(source)) {
                    try {
                        page = preferences.getInt(source, 0);
                    } catch (ClassCastException malformedModern) {
                        // Match lastPage(): a damaged modern entry must not hide
                        // a valid legacy position during a successful rename.
                        android.util.Log.w("TweakPdfProgress",
                                "Recovering legacy page during migration", malformedModern);
                        if (!preferences.contains(legacySource)) return;
                        page = preferences.getInt(legacySource, 0);
                    }
                } else {
                    page = preferences.getInt(legacySource, 0);
                }
            } catch (ClassCastException malformedLegacy) {
                // Preserve both entries rather than inventing page zero.
                android.util.Log.w("TweakPdfProgress",
                        "Skipping migration of malformed saved page", malformedLegacy);
                return;
            }
            // Persist the destination and source removal in one synchronous transaction.
            // An asynchronous apply() can lose the migration if the process exits
            // immediately after a rename; a failed commit must not be called durable.
            if (!preferences.edit().putInt(destination, Math.max(0, page))
                    .remove(source).commit()) {
                android.util.Log.w("TweakPdfProgress",
                        "Saved-page migration was not persisted");
            }
        } catch (RuntimeException error) {
            // A failed metadata migration must not interrupt a successful file rename.
            android.util.Log.w("TweakPdfProgress", "Unable to migrate saved page", error);
        }
    }

    public static void flushPage(Context c, String document, int index) {
        if (document == null || document.isEmpty()) return;
        try {
            if (rememberPage(c) && !p(c).edit()
                    .putInt(pageKey(document), Math.max(0, index)).commit())
                android.util.Log.w("TweakPdfProgress", "Page flush was not persisted");
        } catch (RuntimeException error) {
            // Called during reader shutdown; do not crash Activity teardown.
            android.util.Log.w("TweakPdfProgress", "Unable to flush page", error);
        }
    }

    /** Explicitly discard progress for a single PDF without resetting themes. */
    public static boolean forgetPage(Context c, String document) {
        if (document == null || document.isEmpty()) return false;
        try {
            SharedPreferences preferences = p(c);
            // Do not report success when persistent storage rejects the removal.
            // A failed preferences operation must not crash the reader or Settings.
            return preferences.edit().remove(pageKey(document))
                    .remove(legacyPageKey(document)).remove("viewport:"+PdfCovers.digest(document)).commit();
        } catch (RuntimeException error) {
            android.util.Log.w("TweakPdfProgress", "Unable to forget saved page", error);
            return false;
        }
    }

    public static void reset(Context c) { p(c).edit().clear().apply(); }
}
