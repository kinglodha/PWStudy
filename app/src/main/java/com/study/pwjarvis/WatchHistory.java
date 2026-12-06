package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/** App-private, bounded list of videos actually played by the native player. */
final class WatchHistory {
    private static final String PREFS = "native_watch_history";
    private static final String LIST = "items";
    private static final int LIMIT = 150;
    private WatchHistory() {}

    private static SharedPreferences prefs(Activity a) {
        return a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
    }

    private static JSONArray read(Activity a) {
        try { return new JSONArray(prefs(a).getString(LIST, "[]")); }
        catch (Exception ignored) { return new JSONArray(); }
    }

    private static String key(Uri uri) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(uri.toString().getBytes(StandardCharsets.UTF_8));
        StringBuilder out = new StringBuilder();
        for (byte b : digest) out.append(String.format(Locale.US, "%02x", b & 255));
        return out.toString();
    }

    static void record(Activity a, Uri uri, long position, long duration, boolean completed) {
        if (uri == null) return;
        String scheme = uri.getScheme();
        if (!"content".equals(scheme) && !"file".equals(scheme) && !"https".equals(scheme)) return;
        try {
            String id = key(uri);
            boolean remote = "https".equals(scheme);
            // Do not persist signed query strings, user information, or fragments.
            boolean replayable = !remote || (uri.getEncodedQuery() == null
                    && uri.getEncodedUserInfo() == null && uri.getEncodedFragment() == null);
            String title = remote ? uri.getHost() : uri.getLastPathSegment();
            if (title == null || title.isEmpty()) title = "Video";
            if (title.length() > 140) title = title.substring(0, 140);
            JSONObject item = new JSONObject();
            item.put("id", id);
            item.put("title", title);
            item.put("uri", replayable ? uri.toString() : "");
            item.put("position", Math.max(0, position));
            item.put("duration", Math.max(0, duration));
            item.put("completed", completed);
            item.put("updated", System.currentTimeMillis());
            String type = a.getIntent().getStringExtra("media_type");
            if (type != null && type.length() < 100) item.put("type", type);
            JSONArray old = read(a), next = new JSONArray();
            next.put(item);
            for (int i = 0; i < old.length() && next.length() < LIMIT; i++) {
                JSONObject row = old.optJSONObject(i);
                if (row != null && !id.equals(row.optString("id"))) next.put(row);
            }
            prefs(a).edit().putString(LIST, next.toString()).apply();
        } catch (Exception ignored) {}
    }

    private static String time(long ms) {
        long seconds = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d:%02d", seconds / 3600,
                (seconds / 60) % 60, seconds % 60);
    }

    static void show(Activity a) {
        JSONArray rows = read(a);
        if (rows.length() == 0) {
            new AlertDialog.Builder(a).setTitle("Watch history")
                    .setMessage("Videos you play in the native player will appear here.")
                    .setPositiveButton("Close", null).show();
            return;
        }
        String[] labels = new String[rows.length()];
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) { labels[i] = "Unavailable"; continue; }
            String progress = row.optBoolean("completed") ? "Completed" : time(row.optLong("position"));
            long duration = row.optLong("duration");
            if (duration > 0 && !row.optBoolean("completed")) progress += " / " + time(duration);
            labels[i] = row.optString("title", "Video") + "\n" + progress + " · "
                    + android.text.format.DateUtils.getRelativeTimeSpanString(row.optLong("updated"));
        }
        new AlertDialog.Builder(a).setTitle("Watch history")
                .setItems(labels, (d, i) -> {
                    JSONObject row = rows.optJSONObject(i);
                    if (row != null) actions(a, row);
                }).setNegativeButton("Close", null)
                .setNeutralButton("Clear history", (d, w) -> new AlertDialog.Builder(a)
                        .setTitle("Clear watch history?")
                        .setMessage("Removes the list, not your video files.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Clear", (dd, ww) -> prefs(a).edit().remove(LIST).apply())
                        .show()).show();
    }

    private static void actions(Activity a, JSONObject row) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(a)
                .setTitle(row.optString("title", "Video"))
                .setNegativeButton("Remove", (d, w) -> {
                    JSONArray old = read(a), next = new JSONArray();
                    for (int i = 0; i < old.length(); i++) {
                        JSONObject entry = old.optJSONObject(i);
                        if (entry != null && !row.optString("id").equals(entry.optString("id"))) next.put(entry);
                    }
                    prefs(a).edit().putString(LIST, next.toString()).apply();
                    show(a);
                }).setNeutralButton("Close", null);
        if (row.optString("uri").isEmpty()) {
            dialog.setMessage("This stream uses a temporary address. Reopen it from its source.");
        } else {
            dialog.setPositiveButton(row.optBoolean("completed") ? "Watch again" : "Continue", (d, w) -> {
                Uri uri = Uri.parse(row.optString("uri"));
                Intent intent = new Intent(a, PlayerActivity.class).setData(uri);
                if ("content".equals(uri.getScheme())) intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (row.has("type")) intent.putExtra("media_type", row.optString("type"));
                try { a.startActivity(intent); }
                catch (RuntimeException e) {
                    Toast.makeText(a, "Video unavailable. Reopen its original source.", Toast.LENGTH_LONG).show();
                }
            });
        }
        dialog.show();
    }
}
