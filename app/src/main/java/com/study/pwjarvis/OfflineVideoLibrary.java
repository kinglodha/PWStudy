package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.database.Cursor;
import android.content.SharedPreferences;
import android.widget.Toast;
import android.widget.EditText;
import android.text.InputType;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;

/**
 * Small offline video library backed by Android DownloadManager.
 *
 * Only direct HTTPS media URLs are supported. The system download service
 * handles background transfers, retries, and download notifications.
 * Downloads are placed in app-owned external Movies storage: no broad storage
 * permissions or external Telegram session access are required.
 */
final class OfflineVideoLibrary {
    private static final String FOLDER = "PWStudy";
    private static final String DOWNLOAD_PREFS = "offline_video_downloads";
    private static final String DOWNLOAD_ID_PREFIX = "download_id:";
    private static final String LIBRARY_PREFS = "offline_video_library_ui";
    private static final String SORT_PREF = "sort_mode";
    private static final int SORT_NAME = 0;
    private static final int SORT_NEWEST = 1;
    private static final int SORT_LARGEST = 2;
    private static final int SORT_OLDEST = 3;
    private static final String[] EXTENSIONS = {".mp4", ".m4v", ".webm", ".mkv", ".mov"};

    private OfflineVideoLibrary() { }

    static void offerDownload(Activity activity, Uri source) {
        if (source == null || !"https".equalsIgnoreCase(source.getScheme())) {
            toast(activity, "Only direct HTTPS video downloads are supported");
            return;
        }
        String host = source.getHost();
        String authority = source.getEncodedAuthority();
        if (host == null || host.isEmpty() || authority == null || authority.contains("@")) {
            toast(activity, "Invalid download URL");
            return;
        }
        String name = filename(source);
        if (name == null) {
            toast(activity, "This link is not a supported direct video file");
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Save video for offline study?")
                .setMessage("Download " + name + " using Android Download Manager? " +
                        "Only save videos you are permitted to download. " +
                        "Protected streams and private channel media are not supported.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Download", (dialog, which) -> enqueue(activity, source, name))
                .show();
    }

    static void showSaved(Activity activity) {
        showSaved(activity, "");
    }

    /** Filter only verified completed files; never expose pending downloads. */
    private static void showSaved(Activity activity, String query) {
        File dir = directory(activity);
        if (dir == null) {
            toast(activity, "Offline video storage is unavailable");
            return;
        }
        File[] files = dir.listFiles(file -> file.isFile() && isVideo(file.getName())
                && isCompletedDownload(activity, file));
        if (files == null || files.length == 0) {
            new AlertDialog.Builder(activity)
                    .setTitle("Offline videos")
                    .setMessage("No completed videos yet. In-progress downloads are hidden until Android confirms completion.\n\n"
                            + downloadStatusSummary(activity))
                    .setNeutralButton("Android Downloads", (dialog, which) -> openSystemDownloads(activity))
                    .setNegativeButton("Close", null)
                    .setPositiveButton("Refresh", (dialog, which) -> showSaved(activity)).show();
            return;
        }
        sortSavedVideos(activity, files);
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        ArrayList<File> matches = new ArrayList<>();
        for (File file : files) {
            if (needle.isEmpty() || file.getName().toLowerCase(Locale.ROOT).contains(needle))
                matches.add(file);
        }
        if (matches.isEmpty()) {
            new AlertDialog.Builder(activity)
                    .setTitle("No matching offline videos")
                    .setMessage("No completed videos match: " + query)
                    .setNegativeButton("Close", null)
                    .setNeutralButton("Search again", (dialog, which) -> searchSavedVideos(activity))
                    .setPositiveButton("Show all", (dialog, which) -> showSaved(activity))
                    .show();
            return;
        }
        ArrayList<String> labels = new ArrayList<>();
        for (File file : matches) {
            long mb = Math.max(1L, (file.length() / 1048576L) + (file.length() % 1048576L == 0 ? 0 : 1));
            labels.add(file.getName() + "  •  " + mb + " MB");
        }
        long totalBytes = 0L;
        for (File file : matches) {
            long size = file.length();
            totalBytes = size > Long.MAX_VALUE - totalBytes ? Long.MAX_VALUE : totalBytes + size;
        }
        String totalSize = String.format(Locale.ROOT, "%.1f MB", totalBytes / 1048576.0);
        new AlertDialog.Builder(activity)
                .setTitle("Offline videos (" + matches.size() + ")")
                .setMessage("Completed videos • " + totalSize + " stored"
                        + (needle.isEmpty() ? "" : "\nSearch: " + query))
                .setItems(labels.toArray(new String[0]), (dialog, which) ->
                        showVideoActions(activity, matches.get(which)))
                .setNeutralButton("Find / Sort", (dialog, which) -> chooseLibraryAction(activity))
                .setNegativeButton("Close", null)
                .setPositiveButton("Download status", (dialog, which) -> showDownloadStatus(activity))
                .show();
    }


    /** Search is scoped to the completed, app-owned video list. */
    private static void searchSavedVideos(Activity activity) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("Video title");
        int padding = (int) (20 * activity.getResources().getDisplayMetrics().density);
        input.setPadding(padding, input.getPaddingTop(), padding, input.getPaddingBottom());
        new AlertDialog.Builder(activity)
                .setTitle("Find offline video")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Show all", (dialog, which) -> showSaved(activity))
                .setPositiveButton("Search", (dialog, which) ->
                        showSaved(activity, input.getText().toString()))
                .show();
    }

    private static void chooseLibraryAction(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("Offline library tools")
                .setItems(new String[]{"Find video by name", "Sort completed videos"},
                        (dialog, which) -> {
                            if (which == 0) searchSavedVideos(activity);
                            else chooseSavedVideoSort(activity);
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Sort only the completed files returned by the existing ownership and
     * DownloadManager checks. Changing the view never moves or renames files.
     * Stable filename tie-breakers make the order predictable after refresh.
     */
    private static void sortSavedVideos(Activity activity, File[] files) {
        int mode = activity.getSharedPreferences(LIBRARY_PREFS, Context.MODE_PRIVATE)
                .getInt(SORT_PREF, SORT_NAME);
        Comparator<File> byName = Comparator.comparing(
                File::getName, String.CASE_INSENSITIVE_ORDER);
        Comparator<File> comparator;
        switch (mode) {
            case SORT_NEWEST:
                comparator = Comparator.comparingLong(File::lastModified).reversed()
                        .thenComparing(byName);
                break;
            case SORT_LARGEST:
                comparator = Comparator.comparingLong(File::length).reversed()
                        .thenComparing(byName);
                break;
            case SORT_OLDEST:
                comparator = Comparator.comparingLong(File::lastModified)
                        .thenComparing(byName);
                break;
            case SORT_NAME:
            default:
                comparator = byName;
                break;
        }
        Arrays.sort(files, comparator);
    }

    private static void chooseSavedVideoSort(Activity activity) {
        final String[] options = {
                "Name (A–Z)", "Newest first", "Largest first", "Oldest first"
        };
        int selected = activity.getSharedPreferences(LIBRARY_PREFS, Context.MODE_PRIVATE)
                .getInt(SORT_PREF, SORT_NAME);
        if (selected < SORT_NAME || selected > SORT_OLDEST) selected = SORT_NAME;
        new AlertDialog.Builder(activity)
                .setTitle("Sort offline videos")
                .setSingleChoiceItems(options, selected, (dialog, which) -> {
                    activity.getSharedPreferences(LIBRARY_PREFS, Context.MODE_PRIVATE)
                            .edit().putInt(SORT_PREF, which).apply();
                    dialog.dismiss();
                    showSaved(activity);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Keep deletion inside app-owned storage, never arbitrary device files. */
    private static boolean isOwnedVideo(Context context, File file) {
        File root = directory(context);
        if (root == null || file == null || !isVideo(file.getName())) return false;
        try {
            return root.getCanonicalFile().equals(file.getCanonicalFile().getParentFile())
                    && file.isFile();
        } catch (java.io.IOException error) {
            return false;
        }
    }

    private static void showVideoActions(Activity activity, File file) {
        if (!isOwnedVideo(activity, file) || !isCompletedDownload(activity, file)) {
            toast(activity, "This video is no longer available");
            return;
        }
        String size = String.format(Locale.ROOT, "%.1f MB", file.length() / 1048576.0);
        new AlertDialog.Builder(activity)
                .setTitle(file.getName())
                .setMessage("Saved offline • " + size)
                .setItems(new String[]{"Play video", "Delete offline copy"}, (dialog, which) -> {
                    if (which == 0) {
                        // A download can disappear while its action dialog is open.
                        if (!isOwnedVideo(activity, file)
                                || !isCompletedDownload(activity, file)) {
                            toast(activity, "Video is no longer ready to play");
                            return;
                        }
                        Intent intent = new Intent(activity, PlayerActivity.class);
                        intent.setData(Uri.fromFile(file));
                        activity.startActivity(intent);
                    } else {
                        confirmDelete(activity, file);
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private static void confirmDelete(Activity activity, File file) {
        if (!isOwnedVideo(activity, file) || !isCompletedDownload(activity, file)) {
            toast(activity, "Only completed app-owned videos can be deleted");
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Delete offline video?")
                .setMessage(file.getName() + "\n\nOnly the downloaded copy is deleted.")
                .setNegativeButton("Keep video", null)
                .setPositiveButton("Delete copy", (dialog, which) -> deleteOwnedVideo(activity, file))
                .show();
    }

    private static void deleteOwnedVideo(Activity activity, File file) {
        if (!isOwnedVideo(activity, file) || !isCompletedDownload(activity, file)) {
            toast(activity, "File is missing, incomplete or outside PWStudy storage");
            return;
        }
        SharedPreferences prefs = activity.getSharedPreferences(
                DOWNLOAD_PREFS, Context.MODE_PRIVATE);
        String key = DOWNLOAD_ID_PREFIX + file.getName();
        long id;
        try {
            id = prefs.getLong(key, -1L);
        } catch (ClassCastException error) {
            id = -1L;
        }
        if (id > 0L) {
            DownloadManager manager = (DownloadManager) activity.getSystemService(
                    Context.DOWNLOAD_SERVICE);
            if (manager == null) {
                toast(activity, "Android Downloads unavailable; nothing deleted");
                return;
            }
            if (!isCompletedDownload(activity, file)) {
                toast(activity, "Video status changed; nothing deleted");
                return;
            }
            try {
                if (manager.remove(id) != 1) {
                    toast(activity, "Android Downloads could not remove this video");
                    return;
                }
            } catch (RuntimeException error) {
                toast(activity, "Android Downloads could not remove this video");
                return;
            }
        }
        // Recheck ownership after DownloadManager removal. A filesystem entry
        // may have changed while Android was processing the removal request.
        if (file.exists() && !isOwnedVideo(activity, file)) {
            toast(activity, "Destination changed; nothing else deleted");
            return;
        }
        if (file.exists() && !file.delete()) {
            toast(activity, "Unable to delete the offline file");
            return;
        }
        prefs.edit().remove(key).apply();
        toast(activity, "Offline copy deleted");
        showSaved(activity);
    }

    /** Show live system download progress without treating partial files as playable. */
    private static void showDownloadStatus(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("Offline lecture downloads")
                .setMessage(downloadStatusSummary(activity))
                .setNeutralButton("Manage transfers", (dialog, which) -> manageDownloads(activity))
                .setNegativeButton("Close", null)
                .setPositiveButton("Refresh", (dialog, which) -> showDownloadStatus(activity))
                .show();
    }

    /**
     * Manage recorded transfers without granting file-manager permissions.
     * A canceled transfer is removed from DownloadManager first, and only its
     * app-owned destination is removed. Other downloaded files are untouched.
     */
    private static void manageDownloads(Activity activity) {
        SharedPreferences prefs = activity.getSharedPreferences(
                DOWNLOAD_PREFS, Context.MODE_PRIVATE);
        DownloadManager manager = (DownloadManager) activity.getSystemService(
                Context.DOWNLOAD_SERVICE);
        if (manager == null) {
            toast(activity, "Android Download Manager is unavailable");
            return;
        }
        ArrayList<String> keys = new ArrayList<>();
        ArrayList<String> labels = new ArrayList<>();
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith(DOWNLOAD_ID_PREFIX)) continue;
            long id;
            try { id = prefs.getLong(key, -1L); }
            catch (ClassCastException invalid) { continue; }
            if (id <= 0L) continue;
            int status = -1;
            try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
                if (cursor != null && cursor.moveToFirst()) {
                    int column = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                    if (column >= 0) status = cursor.getInt(column);
                }
            } catch (RuntimeException ignored) { continue; }
            if (status == DownloadManager.STATUS_SUCCESSFUL) continue;
            keys.add(key);
            labels.add(key.substring(DOWNLOAD_ID_PREFIX.length()) + " • "
                    + (status < 0 ? "missing from Android Downloads" : downloadStateLabel(status)));
        }
        if (keys.isEmpty()) {
            toast(activity, "No pending or failed transfers to manage");
            return;
        }
        new AlertDialog.Builder(activity).setTitle("Manage unfinished downloads")
                .setItems(labels.toArray(new String[0]), (dialog, index) ->
                        confirmCancelDownload(activity, keys.get(index)))
                .setNegativeButton("Close", null).show();
    }

    private static void confirmCancelDownload(Activity activity, String key) {
        String name = key.substring(DOWNLOAD_ID_PREFIX.length());
        new AlertDialog.Builder(activity)
                .setTitle("Remove unfinished download?")
                .setMessage(name + "\n\nAndroid will stop this transfer. "
                        + "Only its app-owned incomplete copy will be removed.")
                .setNegativeButton("Keep", null)
                .setPositiveButton("Remove transfer", (dialog, which) ->
                        cancelDownload(activity, key))
                .show();
    }

    private static void cancelDownload(Activity activity, String key) {
        SharedPreferences prefs = activity.getSharedPreferences(
                DOWNLOAD_PREFS, Context.MODE_PRIVATE);
        if (!key.startsWith(DOWNLOAD_ID_PREFIX)) return;
        String name = key.substring(DOWNLOAD_ID_PREFIX.length());
        if (name.isEmpty() || !name.equals(new File(name).getName())
                || !isVideo(name)) {
            toast(activity, "Invalid saved download name");
            return;
        }
        long id;
        try { id = prefs.getLong(key, -1L); }
        catch (ClassCastException invalid) { return; }
        if (id <= 0L) return;
        DownloadManager manager = (DownloadManager) activity.getSystemService(
                Context.DOWNLOAD_SERVICE);
        if (manager == null) {
            toast(activity, "Android Download Manager is unavailable");
            return;
        }
        // Never infer an incomplete file from a missing DownloadManager record.
        // The system can prune history after a completed download.
        int status;
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
            if (cursor == null || !cursor.moveToFirst()) {
                toast(activity, "Transfer record unavailable; nothing deleted");
                return;
            }
            int statusColumn = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
            if (statusColumn < 0) {
                toast(activity, "Download status unavailable; nothing deleted");
                return;
            }
            status = cursor.getInt(statusColumn);
        } catch (RuntimeException error) {
            toast(activity, "Could not verify download state");
            return;
        }
        if (status != DownloadManager.STATUS_PENDING
                && status != DownloadManager.STATUS_RUNNING
                && status != DownloadManager.STATUS_PAUSED
                && status != DownloadManager.STATUS_FAILED) {
            toast(activity, "Only unfinished transfers can be canceled");
            return;
        }
        File dir = directory(activity);
        if (dir == null) {
            toast(activity, "Storage unavailable; transfer was not canceled");
            return;
        }
        File file = new File(dir, name);
        try {
            if (!dir.getCanonicalFile().equals(file.getCanonicalFile().getParentFile())) {
                toast(activity, "Unsafe download destination");
                return;
            }
        } catch (java.io.IOException error) {
            toast(activity, "Cannot verify download destination");
            return;
        }
        try {
            if (manager.remove(id) != 1) {
                toast(activity, "Transfer changed; no local file was removed");
                return;
            }
        } catch (RuntimeException error) {
            toast(activity, "Android could not stop this download");
            return;
        }
        if (file.isFile() && !file.delete()) {
            toast(activity, "Transfer stopped, but incomplete file could not be removed");
            return;
        }
        prefs.edit().remove(key).apply();
        toast(activity, "Unfinished transfer removed");
        showDownloadStatus(activity);
    }

    /** Delegate paused and failed transfers to Android's own download manager UI. */
    private static void openSystemDownloads(Activity activity) {
        try {
            Intent intent = new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS);
            activity.startActivity(intent);
        } catch (RuntimeException error) {
            toast(activity, "Android Downloads is unavailable on this device");
        }
    }

    private static void enqueue(Activity activity, Uri source, String name) {
        File dir = directory(activity);
        if (dir == null) {
            toast(activity, "Cannot access offline storage");
            return;
        }
        if (!dir.isDirectory() && !dir.mkdirs()) {
            toast(activity, "Cannot create offline video folder");
            return;
        }
        String uniqueName = availableFilename(activity, dir, name);
        try {
            DownloadManager manager =
                    (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager == null) throw new IllegalStateException("Download service unavailable");
            DownloadManager.Request request = new DownloadManager.Request(source);
            request.setTitle(uniqueName);
            request.setDescription("PWStudy offline lecture");
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(false);
            request.setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_MOVIES,
                    FOLDER + "/" + uniqueName);
            long downloadId = manager.enqueue(request);
            activity.getSharedPreferences(DOWNLOAD_PREFS, Context.MODE_PRIVATE).edit()
                    .putLong(DOWNLOAD_ID_PREFIX + uniqueName, downloadId).apply();
            toast(activity, "Download queued. The video appears after completion.");
        } catch (Exception error) {
            toast(activity, "Download could not start: " + error.getMessage());
        }
    }

    private static File directory(Context context) {
        File root = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        return root == null ? null : new File(root, FOLDER);
    }

    /**
     * DownloadManager may create a destination before transfer completes.
     * Never expose a partially downloaded lecture as a playable video.
     * Legacy PWStudy files have no download ID and remain visible.
     */
    private static boolean isCompletedDownload(Context context, File file) {
        SharedPreferences prefs = context.getSharedPreferences(DOWNLOAD_PREFS, Context.MODE_PRIVATE);
        String key = DOWNLOAD_ID_PREFIX + file.getName();
        if (!prefs.contains(key)) return isOwnedVideo(context, file) && file.length() > 0L;
        long id;
        try { id = prefs.getLong(key, -1L); }
        catch (ClassCastException invalid) { return false; }
        if (id <= 0L || !isOwnedVideo(context, file)) return false;
        DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager == null) return false;
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
            if (cursor == null || !cursor.moveToFirst()) return false;
            int column = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
            if (column < 0) return false;
            return cursor.getInt(column) == DownloadManager.STATUS_SUCCESSFUL
                    && file.length() > 0L;
        } catch (RuntimeException error) {
            return false;
        }
    }

    /**
     * Provide actionable DownloadManager status without exposing incomplete files
     * to the video player. Querying a missing ID is safe after the system prunes
     * its history; it is reported as unavailable instead of as a successful file.
     */
    private static String downloadStatusSummary(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(DOWNLOAD_PREFS, Context.MODE_PRIVATE);
        DownloadManager manager =
                (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        int queued = 0, running = 0, paused = 0, failed = 0, unavailable = 0;
        int completed = 0;
        StringBuilder details = new StringBuilder();
        int detailsShown = 0;
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith(DOWNLOAD_ID_PREFIX)) continue;
            long id;
            try {
                id = prefs.getLong(key, -1L);
            } catch (ClassCastException error) {
                unavailable++;
                continue;
            }
            if (id <= 0L || manager == null) {
                unavailable++;
                continue;
            }
            try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
                if (cursor == null || !cursor.moveToFirst()) {
                    unavailable++;
                    continue;
                }
                int column = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                if (column < 0) {
                    unavailable++;
                    continue;
                }
                int status = cursor.getInt(column);
                switch (status) {
                    case DownloadManager.STATUS_PENDING: queued++; break;
                    case DownloadManager.STATUS_RUNNING: running++; break;
                    case DownloadManager.STATUS_PAUSED: paused++; break;
                    case DownloadManager.STATUS_FAILED: failed++; break;
                    case DownloadManager.STATUS_SUCCESSFUL: completed++; break;
                    default: unavailable++;
                }
                // Bound the dialog for large lecture libraries; unknown totals are -1.
                if (detailsShown < 8 && status != DownloadManager.STATUS_SUCCESSFUL) {
                    String name = key.substring(DOWNLOAD_ID_PREFIX.length());
                    int receivedColumn = cursor.getColumnIndex(
                            DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                    int totalColumn = cursor.getColumnIndex(
                            DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                    long received = receivedColumn < 0 ? 0L : cursor.getLong(receivedColumn);
                    long total = totalColumn < 0 ? -1L : cursor.getLong(totalColumn);
                    details.append("\n").append(name).append(": ")
                            .append(downloadStateLabel(status));
                    if (total > 0L && received >= 0L) {
                        long percent = Math.min(100L, (long) (100.0 * received / total));
                        details.append(" (").append(percent).append("%)");
                    } else if (received > 0L) {
                        details.append(" (").append(received / 1048576L).append(" MB received)");
                    }
                    detailsShown++;
                }
            } catch (RuntimeException error) {
                unavailable++;
            }
        }
        if (queued + running + paused + failed + unavailable == 0)
            return completed > 0 ? completed + " completed download(s); no active transfers."
                    : "No pending downloads are recorded.";
        return "Download status: " + completed + " complete, " + queued + " queued, "
                + running + " downloading, " + paused + " paused, " + failed
                + " failed, " + unavailable + " unavailable."
                + details + (queued + running + paused + failed > detailsShown
                        ? "\nMore transfers are available in Android Downloads." : "")
                + "\nOpen Android Downloads to inspect or retry.";
    }

    private static String downloadStateLabel(int status) {
        switch (status) {
            case DownloadManager.STATUS_PENDING: return "queued";
            case DownloadManager.STATUS_RUNNING: return "downloading";
            case DownloadManager.STATUS_PAUSED: return "paused";
            case DownloadManager.STATUS_FAILED: return "failed";
            default: return "unavailable";
        }
    }

    private static String availableFilename(Context context, File directory, String name) {
        int dot = name.lastIndexOf('.');
        String stem = name.substring(0, dot);
        String ext = name.substring(dot);
        String candidate = name;
        SharedPreferences prefs = context.getSharedPreferences(DOWNLOAD_PREFS, Context.MODE_PRIVATE);
        for (int number = 2; new File(directory, candidate).exists()
                || prefs.contains(DOWNLOAD_ID_PREFIX + candidate); number++) {
            candidate = stem + " (" + number + ")" + ext;
        }
        return candidate;
    }

    private static String filename(Uri uri) {
        String path = uri.getPath();
        if (path == null) return null;
        String name = path.substring(path.lastIndexOf('/') + 1);
        // URI paths are decoded by Uri.getPath(). Reject names that would
        // otherwise become unsafe or ambiguous filesystem components.
        if (!isVideo(name)) return null;
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.equals(".") || name.equals("..") || name.startsWith(".")) return null;
        if (name.length() > 100) {
            int dot = name.lastIndexOf('.');
            name = name.substring(0, 90) + name.substring(dot);
        }
        return name.isEmpty() ? null : name;
    }

    private static boolean isVideo(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String extension : EXTENSIONS) if (lower.endsWith(extension)) return true;
        return false;
    }

    private static void toast(Context context, String text) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show();
    }
}
