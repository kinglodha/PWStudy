package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.content.pm.PackageManager;
import java.io.File;
import java.io.IOException;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.*;
import androidx.documentfile.provider.DocumentFile;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Separate, permission-scoped browser. Existing PDF and video libraries are untouched. */
public final class FileManagerActivity extends Activity {
    private static final int PICK_TREE = 6101, PICK_FILE = 6102, COPY_DESTINATION = 6105;
    private Uri pendingCopySource;
    private boolean copying;
    // Activity recreation must not allow another file mutation while the old copy finishes.
    private static final AtomicBoolean ACTIVE_COPY = new AtomicBoolean(false);
    // Cancellation is shared across Activity recreation while the copy worker survives.
    private static final AtomicBoolean CANCEL_COPY = new AtomicBoolean(false);
    // Keep file mutations serialized across rotation and Activity recreation.
    private static final AtomicBoolean ACTIVE_MUTATION = new AtomicBoolean(false);
    private static final String TREE = "file_manager_tree";
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ArrayList<DocumentFile> folders = new ArrayList<>();
    private final ArrayList<Entry> entries = new ArrayList<>(), visible = new ArrayList<>();
    // Retain URI-to-ID assignments for this adapter lifetime and resolve the rare
    // 64-bit hash collision so ListView's stable-ID contract remains unique.
    private final Map<String, Long> stableIds = new HashMap<>();
    private final Map<Long, String> stableIdOwners = new HashMap<>();
    private BaseAdapter adapter;
    private boolean imagesOnly;
    private static final int DELETE_IMAGE = 6106;
    private TextView status;
    private Button cancelCopyButton;
    private EditText search;
    private volatile int generation;
    private int sort;
    private boolean busy, allDocuments, automaticRoot, pendingDocuments;
    private static final int STORAGE_ACCESS = 6103, LEGACY_ACCESS = 6104;
    private static final int MAX_DOCUMENTS = 5000, MAX_VISITED = 100000;
    private static final Set<String> DOCUMENT_TYPES = new HashSet<>(Arrays.asList("pdf","doc","docx","xls","xlsx","ppt","pptx","txt","rtf","odt","ods","odp","csv","epub","md","html","htm","xml","json","log","tex","djvu","xps"));

    private static final class Entry {
        final DocumentFile doc;
        final String name, mime;
        final boolean directory;
        final long size, modified;
        Entry(DocumentFile d) {
            doc = d; String n = d.getName(); name = n == null ? "Unnamed" : n;
            directory = d.isDirectory(); mime = d.getType();
            size = d.length(); modified = d.lastModified();
        }
        Entry(DocumentFile doc, String name, String mime, long size, long modified) {
            this.doc = doc; this.name = name; this.mime = mime;
            this.directory = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
            this.size = size; this.modified = modified;
        }
    }

    private static final class ChildBatch {
        final ArrayList<File> files;
        final boolean truncated;
        ChildBatch(ArrayList<File> files, boolean truncated) {
            this.files = files;
            this.truncated = truncated;
        }
    }

    /**
     * Read at most limit+1 directory entries. API 26+ uses a closable streaming
     * directory iterator; API 23-25 retain the bounded-result listFiles fallback.
     */
    private interface ScanCancellation {
        boolean isCancelled();
    }

    private static ChildBatch readChildrenBounded(File directory, int limit) {
        return readChildrenBounded(directory, limit,
                () -> Thread.currentThread().isInterrupted());
    }

    private static ChildBatch readChildrenBounded(
            File directory, int limit, ScanCancellation cancellation) {
        if (cancellation == null || cancellation.isCancelled()) return null;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                return Api26DirectoryReader.read(directory, limit, cancellation);
            } catch (IOException | SecurityException error) {
                return null;
            }
        }
        File[] all = directory.listFiles();
        if (all == null || cancellation.isCancelled()) return null;
        int count = Math.min(all.length, Math.max(0, limit));
        ArrayList<File> files = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            if (cancellation.isCancelled()) return null;
            files.add(all[i]);
        }
        return new ChildBatch(files, all.length > count);
    }

    // Isolated so API 23-25 never need to load java.nio.file types.
    private static final class Api26DirectoryReader {
        static ChildBatch read(
                File directory, int limit, ScanCancellation cancellation) throws IOException {
            ArrayList<File> files = new ArrayList<>(Math.min(Math.max(0, limit), 256));
            boolean truncated = false;
            try (java.nio.file.DirectoryStream<java.nio.file.Path> stream =
                         java.nio.file.Files.newDirectoryStream(directory.toPath())) {
                Iterator<java.nio.file.Path> iterator = stream.iterator();
                while (true) {
                    if (cancellation.isCancelled()) {
                        throw new java.io.InterruptedIOException("Directory scan cancelled");
                    }
                    if (!iterator.hasNext()) break;
                    java.nio.file.Path path = iterator.next();
                    if (files.size() >= limit) {
                        truncated = true;
                        break;
                    }
                    files.add(path.toFile());
                }
            } catch (java.nio.file.DirectoryIteratorException error) {
                // DirectoryStream iteration reports mid-scan I/O failures as an
                // unchecked exception. Normalize it so the caller fails closed
                // through the existing IOException path instead of crashing UI work.
                Throwable cause = error.getCause();
                if (cause instanceof IOException) throw (IOException) cause;
                throw new IOException("Unable to enumerate directory", error);
            }
            return new ChildBatch(files, truncated);
        }
    }

    // ListView row identity must follow the document, not its transient sorted
    // position. This keeps selection and recycled-row state attached to the same
    // SAF document when a search or refresh changes the visible ordering.
    private long stableItemId(Uri uri) {
        String value = uri == null ? "" : uri.toString();
        Long assigned = stableIds.get(value);
        if (assigned != null) return assigned;
        long candidate = 0xcbf29ce484222325L;
        for (int i = 0; i < value.length(); i++) {
            candidate ^= value.charAt(i);
            candidate *= 0x100000001b3L;
        }
        if (candidate == -1L) candidate = Long.MIN_VALUE;
        String owner = stableIdOwners.get(candidate);
        // Hashes are not unique identifiers. Probe deterministically until this
        // URI owns an unused ID; skip ListView's INVALID_ROW_ID sentinel (-1).
        while (candidate == -1L || (owner != null && !owner.equals(value))) {
            candidate++;
            if (candidate == -1L) candidate++;
            owner = stableIdOwners.get(candidate);
        }
        stableIds.put(value, candidate);
        stableIdOwners.put(candidate, value);
        return candidate;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.BLACK);
        page.setPadding(dp(12), dp(8), dp(12), dp(8));
        page.setFocusableInTouchMode(true);
        TextView title = new TextView(this);
        title.setText("File manager"); title.setTextSize(24); title.setTextColor(Color.WHITE);
        page.addView(title);
        LinearLayout tools = new LinearLayout(this);
        button(tools, "Back", R.drawable.ic_files_back, this::onBackPressed);
        button(tools, "Choose folder", R.drawable.ic_files_choose_folder, () -> chooseTree(false));
        button(tools, "Open file", R.drawable.ic_files_open_file, this::chooseFile);
        page.addView(tools);
        LinearLayout actions = new LinearLayout(this);
        button(actions, "New folder", R.drawable.ic_files_new_folder, () -> editName(null));
        button(actions, "Sort", R.drawable.ic_files_sort, this::chooseSort);
        button(actions, "Refresh", R.drawable.ic_files_refresh, this::refresh);
        page.addView(actions);
        LinearLayout views = new LinearLayout(this);
        button(views, "All folders", R.drawable.ic_files_all_folders, () -> openStorage(false));
        button(views, "All documents", R.drawable.ic_files_all_documents, () -> showFiles(false));
        button(views, "Images", android.R.drawable.ic_menu_gallery, () -> showFiles(true));
        page.addView(views);
        status = new TextView(this);
        status.setTextColor(Color.LTGRAY); status.setPadding(0, dp(8), 0, dp(8));
        page.addView(status);
        cancelCopyButton = new Button(this);
        cancelCopyButton.setText("Cancel file copy");
        cancelCopyButton.setVisibility(View.GONE);
        cancelCopyButton.setOnClickListener(v -> {
            if (ACTIVE_COPY.get()) {
                CANCEL_COPY.set(true);
                cancelCopyButton.setEnabled(false);
                status.setText("Cancelling copy…");
            }
        });
        page.addView(cancelCopyButton);
        search = new EditText(this); search.setSingleLine(true);
        search.setTextColor(Color.WHITE); search.setHintTextColor(Color.GRAY);
        search.setHint("Search this folder");
        page.addView(search);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int a,int c,int f) {}
            public void onTextChanged(CharSequence s,int a,int b,int c) { showEntries(); }
            public void afterTextChanged(Editable e) {}
        });
        ListView list = new ListView(this);
        adapter = new BaseAdapter() {
            public int getCount() { return visible.size(); }
            public Entry getItem(int position) { return visible.get(position); }
            public boolean hasStableIds() { return true; }
            public long getItemId(int position) {
                return stableItemId(getItem(position).doc.getUri());
            }
            @Override public View getView(int position, View old, android.view.ViewGroup parent) {
                Entry e = getItem(position);
                boolean image = !e.directory && isImage(e.name, e.mime);
                LinearLayout row = new LinearLayout(FileManagerActivity.this);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(62));
                row.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                TextView title = new TextView(FileManagerActivity.this);
                title.setTextColor(Color.WHITE);
                title.setTextSize(15);
                title.setPadding(dp(6), dp(8), dp(6), dp(8));
                String location = allDocuments && "file".equals(e.doc.getUri().getScheme())
                        ? "  ·  " + new File(e.doc.getUri().getPath()).getParent() : "";
                String detail = e.directory ? "" : "\n" + android.text.format.Formatter
                        .formatFileSize(FileManagerActivity.this, e.size) + location;
                title.setText((e.directory ? "📁  " : image ? "▧  " : "▤  ") + e.name + detail);
                row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
                TextView action = new TextView(FileManagerActivity.this);
                action.setText(image ? "Delete" : "⋮");
                action.setTextSize(image ? 14 : 24);
                action.setGravity(android.view.Gravity.CENTER);
                action.setTextColor(image ? 0xffff9f9f : Color.WHITE);
                action.setContentDescription((image ? "Delete image " : "Options for ") + e.name);
                action.setOnClickListener(v -> {
                    if (busy || copying || ACTIVE_COPY.get() || ACTIVE_MUTATION.get()) return;
                    if (image) confirmDelete(e); else showActions(e);
                });
                row.addView(action, new LinearLayout.LayoutParams(dp(image ? 72 : 48), dp(50)));
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p,v,index,id) -> {
            if (busy || copying || ACTIVE_MUTATION.get() || index >= visible.size()) return;
            Entry e = visible.get(index);
            if (e.directory) { allDocuments = false; folders.add(e.doc); search.setText(""); refresh(); }
            else open(e.doc.getUri(), e.mime, e.name);
        });
        list.setOnItemLongClickListener((p,v,index,id) -> {
            if (!busy && !copying && !ACTIVE_MUTATION.get() && index < visible.size()) showActions(visible.get(index));
            return true;
        });
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(page);
        TweakControls.fitSafeArea(this, page);
        try { sort = getPreferences(MODE_PRIVATE).getInt("sort", 0); } catch (ClassCastException ignored) { sort = 0; }
        sort = Math.max(0, Math.min(2, sort));
        pendingDocuments = state != null && state.getBoolean("pending_documents");
        if (state != null) {
            String pending = state.getString("pending_copy_source");
            if (pending != null) pendingCopySource = Uri.parse(pending);
        }
        boolean documents = state != null && state.getBoolean("documents");
        imagesOnly = state != null && state.getBoolean("images_only");
        boolean storageGranted = hasStorageAccess();
        if (storageGranted && (state == null || state.getBoolean("automatic"))) { openAutomaticRoot(documents); return; }
        if (restoreFolder(documents)) return;
        if (storageGranted) { openAutomaticRoot(documents); return; }
        refresh();
        if (state == null) openStorage(false);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("pending_documents", pendingDocuments);
        out.putBoolean("documents", allDocuments);
        out.putBoolean("images_only", imagesOnly);
        out.putBoolean("automatic", automaticRoot);
        if (pendingCopySource != null) out.putString("pending_copy_source", pendingCopySource.toString());
    }

    private boolean restoreFolder(boolean documents) {
        try {
            String saved = getPreferences(MODE_PRIVATE).getString(TREE, null);
            if (saved == null) return false;
            Uri uri = Uri.parse(saved);
            for (UriPermission permission : getContentResolver().getPersistedUriPermissions()) {
                if (permission.isReadPermission() && uri.equals(permission.getUri())) {
                    // A temporarily offline document provider must not erase the
                    // saved folder choice while its persisted grant still exists.
                    return setRoot(uri, documents);
                }
            }
            // No persisted read grant remains: this saved URI cannot be restored.
            getPreferences(MODE_PRIVATE).edit().remove(TREE).apply();
        } catch (RuntimeException e) {
            // Permission enumeration can fail transiently. Keep the saved URI
            // so the user can retry after the provider becomes available.
            android.util.Log.w("TweakFiles", "Cannot restore the selected folder", e);
        }
        return false;
    }
    private int dp(int v) { return TweakControls.dp(this, v); }
    private void button(LinearLayout row, String name, int icon, Runnable action) {
        Button button = new Button(this);
        button.setText(name);
        button.setAllCaps(false);
        button.setSingleLine(false);
        button.setMinHeight(dp(48));
        button.setPaddingRelative(dp(8), dp(8), dp(8), dp(8));
        button.setCompoundDrawablePadding(dp(4));
        if (getResources().getConfiguration().screenWidthDp < 480) {
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(0, icon, 0, 0);
        } else {
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        }
        button.setCompoundDrawableTintList(button.getTextColors());
        button.setOnClickListener(v -> {
            // Keep navigation and storage pickers from changing the active folder
            // while a destination stream is being written.
            if (copying || ACTIVE_COPY.get() || ACTIVE_MUTATION.get()) { message("Wait for the file operation to finish"); return; }
            action.run();
        });
        row.addView(button, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
    }
    private void message(String text) { Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }
    private DocumentFile current() { return folders.isEmpty()?null:folders.get(folders.size()-1); }

    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        if (Build.VERSION.SDK_INT == 29 && !Environment.isExternalStorageLegacy()) return false;
        return checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }
    private void openAutomaticRoot(boolean documents) {
        File root = Environment.getExternalStorageDirectory();
        // Some devices expose the shared volume through a symlink such as /sdcard.
        try { root = root.getCanonicalFile(); }
        catch (IOException | SecurityException e) { message("Internal storage unavailable. Choose a folder to browse."); return; }
        automaticRoot = true; allDocuments = documents;
        folders.clear(); folders.add(DocumentFile.fromFile(root));
        search.setText(""); refresh();
    }
    private void openStorage(boolean documents) {
        if (hasStorageAccess()) { openAutomaticRoot(documents); return; }
        if (Build.VERSION.SDK_INT == 29 && !Environment.isExternalStorageLegacy()) { chooseTree(documents); return; }
        // Prefer a user-selected SAF grant. All-files access remains an explicit
        // opt-in for users who need automatic discovery across shared storage.
        new AlertDialog.Builder(this).setTitle("Browse your files")
            .setMessage("Choose a study folder to browse its documents and subfolders without broad storage permission. Automatic discovery across shared storage requires separate all-files access.")
            .setPositiveButton("Choose folder", (d,n) -> chooseTree(documents))
            .setNeutralButton("All-files access", (d,n) -> {
                pendingDocuments = documents;
                requestStorageAccess();
            })
            .setNegativeButton("Cancel", null).show();
    }
    private void requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try { startActivityForResult(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())), STORAGE_ACCESS); }
            catch (RuntimeException e) {
                try { startActivityForResult(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION), STORAGE_ACCESS); }
                catch (RuntimeException unavailable) { chooseTree(pendingDocuments); }
            }
        } else {
            ArrayList<String> permissions = new ArrayList<>();
            permissions.add(android.Manifest.permission.READ_EXTERNAL_STORAGE);
            if (Build.VERSION.SDK_INT <= 28) permissions.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
            requestPermissions(permissions.toArray(new String[0]), LEGACY_ACCESS);
        }
    }
    // A previous Activity may still own the copy worker after rotation.
    // Refresh the recreated screen only after that worker releases its lock.
    private final Runnable resumeAfterCopy = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed()) return;
            if (ACTIVE_COPY.get()) {
                cancelCopyButton.setVisibility(View.VISIBLE);
                cancelCopyButton.setEnabled(!CANCEL_COPY.get());
                status.postDelayed(this, 250);
            } else if (!copying) {
                cancelCopyButton.setVisibility(View.GONE);
                refresh();
            }
        }
    };
    // A mutation worker can outlive its Activity during rotation. The new
    // Activity must refresh after it finishes instead of showing stale entries.
    private final Runnable resumeAfterMutation = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed()) return;
            if (ACTIVE_MUTATION.get()) {
                status.postDelayed(this, 250);
            } else if (!copying && !ACTIVE_COPY.get()) {
                refresh();
            }
        }
    };
    @Override protected void onResume() {
        super.onResume();
        if (ACTIVE_MUTATION.get()) {
            status.setText("Finishing file operation…");
            status.removeCallbacks(resumeAfterMutation);
            status.postDelayed(resumeAfterMutation, 250);
        }
        if (ACTIVE_COPY.get()) {
            cancelCopyButton.setVisibility(View.VISIBLE);
            cancelCopyButton.setEnabled(!CANCEL_COPY.get());
        }
        if (ACTIVE_COPY.get() && !copying) {
            status.setText("Finishing document copy…");
            status.removeCallbacks(resumeAfterCopy);
            // Copy and mutation completion observers are independent. Cancelling
            // the mutation observer here can leave a rotated screen stale.
            status.postDelayed(resumeAfterCopy, 250);
        }
        if (current() == null && hasStorageAccess()) {
            openAutomaticRoot(pendingDocuments);
        } else if (automaticRoot && !hasStorageAccess()) {
            automaticRoot = false;
            if (restoreFolder(allDocuments)) return;
            allDocuments = false; folders.clear(); refresh();
        }
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == LEGACY_ACCESS) finishStorageRequest();
    }
    private void finishStorageRequest() {
        boolean documents = pendingDocuments;
        pendingDocuments = false;
        if (hasStorageAccess()) openAutomaticRoot(documents);
        else if (!restoreFolder(documents)) {
            message("Choose a folder to browse its files.");
            chooseTree(documents);
        }
    }
    private static boolean isImage(String name, String mime) {
        if (mime != null && mime.startsWith("image/")) return true;
        if (name == null) return false;
        int dot = name.lastIndexOf('.');
        if (dot < 0) return false;
        switch (name.substring(dot + 1).toLowerCase(Locale.ROOT)) {
            case "jpg": case "jpeg": case "png": case "gif": case "webp":
            case "bmp": case "heic": case "heif": case "avif": case "dng": return true;
            default: return false;
        }
    }
    private void showFiles(boolean images) {
        imagesOnly = images;
        if (folders.isEmpty()) { openStorage(true); return; }
        allDocuments = true;
        search.setText(""); refresh();
    }
    private boolean isProtected(File f) {
        try {
            String root = Environment.getExternalStorageDirectory().getCanonicalPath();
            String path = f.getCanonicalPath();
            if (!path.equals(root) && !path.startsWith(root + File.separator)) return true;
            if (!path.equals(f.getAbsolutePath()) && !path.equals(root)) return true;
            for (String blocked : new String[]{"Android/data", "Android/obb"}) {
                String prefix = root + File.separator + blocked;
                if (path.equals(prefix) || path.startsWith(prefix + File.separator)) return true;
            }
            return false;
        } catch (IOException | SecurityException e) { return true; }
    }
    /** Never mutate Android-managed directories through broad storage access. */
    private boolean protectedMutation(DocumentFile document) {
        if (document == null) return true;
        Uri uri = document.getUri();
        if (!"file".equals(uri.getScheme())) return false; // SAF provider enforces its grant.
        String path = uri.getPath();
        if (path == null) return true;
        try {
            File target = new File(path);
            String root = Environment.getExternalStorageDirectory().getCanonicalPath();
            String canonical = target.getCanonicalPath();
            String android = root + File.separator + "Android";
            return isProtected(target) || canonical.equals(root)
                    || canonical.equals(android) || canonical.startsWith(android + File.separator);
        } catch (IOException | SecurityException error) { return true; }
    }

    private boolean documentName(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 && DOCUMENT_TYPES.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }
    private void chooseTree(boolean documents) {
        pendingDocuments = documents;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try { startActivityForResult(i,PICK_TREE); }
        catch (RuntimeException e) { pendingDocuments = false; message("Folder picker unavailable"); }
    }
    private void chooseFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try { startActivityForResult(i,PICK_FILE); }
        catch (RuntimeException e) { message("File picker unavailable"); }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request == STORAGE_ACCESS) { finishStorageRequest(); return; }
        if (request == DELETE_IMAGE) {
            if (result == RESULT_OK) refresh();
            else message("Image deletion cancelled");
            return;
        }
        boolean documents = pendingDocuments;
        if (request == PICK_TREE) pendingDocuments = false;
        if (request == COPY_DESTINATION) {
            Uri source = pendingCopySource;
            pendingCopySource = null;
            if (result == RESULT_OK && data != null && data.getData() != null && source != null) {
                copyToDestination(source, data.getData());
            }
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == PICK_TREE) {
            // Persist the grant before starting the asynchronous directory scan.
            // Some providers revoke the transient picker grant as the Activity
            // resumes; a scan started before persistence can then fail.
            int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            boolean persisted = false;
            if ((flags & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
                try {
                    // Retain read access independently so a refused write grant cannot break browsing.
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    persisted = true;
                } catch (RuntimeException error) {
                    android.util.Log.w("TweakFiles", "Folder read permission could not be persisted", error);
                }
            }
            if (persisted && (flags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0) {
                try {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (RuntimeException denied) {
                    message("Write access is temporary. Re-select this folder if deletion is denied.");
                }
            }
            if (!setRoot(uri, documents)) return;
            if (persisted) {
                getPreferences(MODE_PRIVATE).edit().putString(TREE, uri.toString()).apply();
            } else {
                // Do not replace a previously working saved folder with a URI
                // that will become inaccessible after process restart.
                message("Folder access is temporary; choose it again after restart");
            }
        } else if (request == PICK_FILE) {
            openPickedFile(uri);
        }
    }
    private boolean setRoot(Uri uri, boolean documents) {
        try {
            DocumentFile root = DocumentFile.fromTreeUri(this,uri);
            if (root == null || !root.exists() || !root.isDirectory() || !root.canRead()) {
                throw new SecurityException("Selected folder is not readable");
            }
            automaticRoot = false; allDocuments = documents;
            folders.clear(); folders.add(root); search.setText(""); refresh();
            return true;
        } catch (RuntimeException e) { message("Cannot access selected folder"); return false; }
    }
    private void refresh() {
        // A scan must never clear the transfer lock while a copy is writing.
        // Otherwise a second operation can race with the active destination stream.
        if (copying || ACTIVE_COPY.get()) return;
        final int ticket = ++generation;
        final boolean scanAll = allDocuments;
        final boolean images = scanAll && imagesOnly;
        final DocumentFile folder = scanAll && !folders.isEmpty() ? folders.get(0) : current();
        final boolean local = automaticRoot;
        final boolean atStorageRoot = local && folders.size() == 1;
        search.setHint(images ? "Search images" : scanAll ? "Search documents" : "Search this folder");
        entries.clear(); showEntries();
        if (folder == null) { busy = false; status.setText("Tap All folders for internal storage, or Choose folder to browse a study folder."); return; }
        busy = true; status.setText(images ? "Finding images…" : scanAll ? "Finding documents…" : "Loading folder…");
        try {
            io.execute(() -> {
            ArrayList<Entry> result = new ArrayList<>();
            String label = "", error = null;
            try {
                if (!folder.canRead()) throw new SecurityException();
                String folderName = folder.getName();
                label = images ? (local ? "Images" : "Images in " + folderName) : scanAll ? (local ? "All documents" : "Documents in " + folderName)
                        : atStorageRoot ? "Internal storage" : folderName;
                if (!local) {
                    label += listGrantedFolder(folder, scanAll, images, ticket, result);
                } else if (scanAll) {
                    ArrayDeque<File> queue = new ArrayDeque<>();
                    Set<String> visitedDirectories = new HashSet<>();
                    queue.add(new File(folder.getUri().getPath()));
                    int visited = 0, unreadable = 0;
                    boolean scanLimitReached = false;
                    while (!queue.isEmpty() && result.size() < MAX_DOCUMENTS && visited < MAX_VISITED && ticket == generation && !Thread.currentThread().isInterrupted()) {
                        File next = queue.removeFirst(); visited++;
                        boolean directory = next.isDirectory();
                        if (!directory && !(images ? isImage(next.getName(), null) : documentName(next.getName()))) continue;
                        if (isProtected(next)) continue;
                        if (directory) {
                            // Canonical paths collapse symlink aliases. Without this guard,
                            // a directory symlink can send recursive discovery back to an
                            // ancestor and consume the scan budget repeatedly.
                            String canonical;
                            try { canonical = next.getCanonicalPath(); }
                            catch (IOException inaccessible) { unreadable++; continue; }
                            if (!visitedDirectories.add(canonical)) continue;
                            int remaining = MAX_VISITED - visited - queue.size();
                            ChildBatch children = readChildrenBounded(next, Math.max(0, remaining),
                                    () -> ticket != generation || Thread.currentThread().isInterrupted());
                            if (children == null) { unreadable++; continue; }
                            queue.addAll(children.files);
                            if (children.truncated) { unreadable++; scanLimitReached = true; break; }
                        } else if (next.isFile()) {
                            result.add(new Entry(DocumentFile.fromFile(next)));
                        }
                    }
                    if (scanLimitReached || !queue.isEmpty()) label += " (scan limit reached)";
                    if (unreadable > 0) label += " (some folders inaccessible or limited)";
                } else {
                    ChildBatch children = readChildrenBounded(new File(folder.getUri().getPath()),
                            Math.min(MAX_VISITED, MAX_DOCUMENTS),
                            () -> ticket != generation || Thread.currentThread().isInterrupted());
                    if (children == null) throw new SecurityException("Cannot list storage folder");
                    for (File child : children.files) {
                        if (ticket != generation || Thread.currentThread().isInterrupted()) break;
                        try { if (!isProtected(child)) result.add(new Entry(DocumentFile.fromFile(child))); }
                        catch (RuntimeException ignored) {}
                    }
                    if (children.truncated) label += " (scan limit reached)";
                }
            } catch (RuntimeException e) { error = "Folder unavailable. Select it again."; }
            final String name = label, failure = error;
            runOnUiThread(() -> {
                if (ticket != generation || isFinishing() || isDestroyed()) return;
                busy = false; entries.clear(); entries.addAll(result);
                status.setText(failure != null ? failure : name+"  •  "+entries.size()+" items");
                showEntries();
            });
        });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            // The activity's executor may be shut down during rotation or teardown.
            // Do not strand the new activity in a permanent Loading state.
            if (ticket == generation && !isFinishing() && !isDestroyed()) {
                busy = false;
                status.setText("Folder scan interrupted. Tap Refresh to retry.");
                showEntries();
            }
        }
    }

    // Read the child metadata in one provider query per directory. Querying each
    // DocumentFile for name, type, size and date separately stalls large study folders.
    private String listGrantedFolder(DocumentFile folder, boolean recursive, boolean images, int ticket, List<Entry> result) {
        Uri tree = folder.getUri();
        String rootId = DocumentsContract.getDocumentId(tree);
        if (rootId == null || rootId.isEmpty()) {
            throw new IllegalArgumentException("Selected folder has no document identifier");
        }
        ArrayDeque<String> pending = new ArrayDeque<>();
        // Track every provider document ID, not only directories. A faulty SAF
        // provider can repeat a file row; duplicate ListView IDs violate the
        // stable-row contract and can attach recycled state to the wrong item.
        Set<String> seen = new HashSet<>();
        pending.add(rootId);
        seen.add(rootId);
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, OpenableColumns.DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        int visited = 0;
        boolean partial = false, limitReached = false;
        while (!pending.isEmpty() && !limitReached && ticket == generation && !Thread.currentThread().isInterrupted()) {
            String parent = pending.removeFirst();
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent);
            try (Cursor rows = getContentResolver().query(children, columns, null, null, null)) {
                if (rows == null) throw new IllegalStateException("Provider did not list folder");
                while (ticket == generation && !Thread.currentThread().isInterrupted() && rows.moveToNext()) {
                    // Bound ordinary folder listings as well as recursive discovery.
                    // A single provider directory can contain more entries than the
                    // recursive scan budget and otherwise exhaust memory on refresh.
                    if (++visited > MAX_VISITED || result.size() >= MAX_DOCUMENTS) {
                        limitReached = true;
                        break;
                    }
                    String id = rows.getString(0), name = rows.getString(1), mime = rows.getString(2);
                    // Reject null, empty and repeated IDs before creating a row.
                    // The same ID must never appear twice in one scan, whether
                    // the provider duplicated a file or a directory entry.
                    if (id == null || id.isEmpty() || !seen.add(id)) continue;
                    if (name == null) name = "Unnamed";
                    if (recursive && DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        pending.addLast(id);
                        continue;
                    }
                    if (recursive && (images ? !isImage(name, mime) : !documentName(name) && !"application/pdf".equals(mime))) continue;
                    Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    result.add(new Entry(DocumentFile.fromSingleUri(this, uri), name, mime, rows.getLong(3), rows.getLong(4)));
                }
                Bundle extras = rows.getExtras();
                if (extras != null && extras.getBoolean(DocumentsContract.EXTRA_LOADING)) partial = true;
            } catch (RuntimeException unavailable) {
                if (parent.equals(rootId)) throw unavailable;
                partial = true;
            }
        }
        return limitReached ? " (scan limit reached)" :
                partial ? " (some folders unavailable, tap Refresh to retry)" : "";
    }

    private void openPickedFile(Uri uri) {
        try {
            io.execute(() -> {
            String name = "", mime = null;
            try (Cursor row = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (row != null && row.moveToFirst() && !row.isNull(0)) name = row.getString(0);
            } catch (RuntimeException ignored) { /* The MIME type may still identify this file. */ }
            try { mime = getContentResolver().getType(uri); }
            catch (RuntimeException ignored) { /* Fall back to the display name. */ }
            final String displayName = name, type = mime;
            Entry image = null;
            if (isImage(name, mime) && "content".equals(uri.getScheme())) {
                try {
                    DocumentFile doc = DocumentFile.fromSingleUri(this, uri);
                    if (doc != null && !doc.isDirectory() && doc.getName() != null) image = new Entry(doc);
                } catch (RuntimeException unavailable) { /* The system viewer may still open it. */ }
            }
            final Entry picked = image;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (picked == null) open(uri, type, displayName);
                else new AlertDialog.Builder(this).setTitle(picked.name)
                        .setItems(new String[]{"View image", "Delete image"}, (dialog, n) -> {
                            if (n == 0) open(uri, type, displayName); else confirmDelete(picked);
                        }).setNegativeButton("Cancel", null).show();
            });
        });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            if (!isFinishing() && !isDestroyed()) {
                message("File opening interrupted. Please choose the file again.");
            }
        }
    }
    private void showEntries() {
        if (adapter == null) return;
        String term = search.getText().toString().toLowerCase(Locale.ROOT);
        visible.clear();
        for (Entry e : entries) if (e.name.toLowerCase(Locale.ROOT).contains(term)) visible.add(e);
        Collections.sort(visible, (a,b) -> {
            if (a.directory != b.directory) return a.directory ? -1 : 1;
            int cmp = sort == 1 ? Long.compare(b.modified,a.modified)
                : sort == 2 ? Long.compare(b.size,a.size) : 0;
            if (cmp != 0) return cmp;
            // Keep equal display names in a deterministic order across refreshes.
            // Different folders can contain the same name; position-based row IDs
            // should not appear to jump between otherwise identical sort results.
            int folded = a.name.compareToIgnoreCase(b.name);
            if (folded != 0) return folded;
            int exact = a.name.compareTo(b.name);
            if (exact != 0) return exact;
            return String.valueOf(a.doc.getUri()).compareTo(String.valueOf(b.doc.getUri()));
        });
        adapter.notifyDataSetChanged();
    }
    private void chooseSort() {
        new AlertDialog.Builder(this).setTitle("Sort files")
            .setSingleChoiceItems(new String[]{"Name","Newest","Largest"},sort,(d,n) -> {
                sort=n; getPreferences(MODE_PRIVATE).edit().putInt("sort",n).apply(); d.dismiss(); showEntries();
            }).setNegativeButton("Cancel",null).show();
    }
    private void open(Uri uri,String mime,String name) {
        // Some document providers return no DISPLAY_NAME. MIME-only PDFs and        // videos must still open instead of failing with a null-name exception.
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (mime == null || mime.isEmpty() || "application/octet-stream".equals(mime)) {
            int dot = lower.lastIndexOf('.');
            if (dot >= 0) mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(lower.substring(dot + 1));
        }
        if (mime == null) mime = "";
        try {
            boolean local = "file".equals(uri.getScheme());
            Intent i;
            if ("application/pdf".equals(mime) || lower.endsWith(".pdf")) {
                if(local && isProtected(new File(uri.getPath()))) throw new SecurityException();
                PdfViewerLauncher.open(this,uri.toString(),-1);
                return;
            }
            else if (mime.startsWith("video/") || lower.endsWith(".mp4") || lower.endsWith(".mkv")) i = new Intent(this,PlayerActivity.class);
            else {
                Uri safe = shareUri(uri);
                i = new Intent(Intent.ACTION_VIEW).setDataAndType(safe,mime.isEmpty()?"application/octet-stream":mime);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i.setClipData(ClipData.newRawUri("File",safe));
                startActivity(i); return;
            }
            if (local) { File file = new File(uri.getPath()); if (!file.canRead() || isProtected(file)) throw new SecurityException(); i.putExtra("file_path",file.getAbsolutePath()); }
            else i.setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (RuntimeException e) { message("File unavailable or no compatible viewer"); }
    }
    private Uri shareUri(Uri uri) {
        if (!"file".equals(uri.getScheme())) return uri;
        File f = new File(uri.getPath());
        if (isProtected(f) || !f.isFile() || !f.canRead()) throw new SecurityException("File unavailable");
        return androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".provider",f);
    }
    private void showActions(Entry e) {
        if (protectedMutation(e.doc)) {
            message("Android-managed or protected files cannot be changed here");
            return;
        }
        String[] options = e.directory ? new String[]{"Rename","Details","Delete"} :
            new String[]{"Rename","Details","Delete","Share","Copy to…"};
        new AlertDialog.Builder(this).setTitle(e.name).setItems(options,(d,n) -> {
            if (n == 0) editName(e);
            else if (n == 1) new AlertDialog.Builder(this).setTitle(e.name)
                .setMessage(e.directory?"Folder":(e.mime==null?"File":e.mime)+"\nSize: "+
                    android.text.format.Formatter.formatFileSize(this,e.size))
                .setPositiveButton("OK",null).show();
            else if (n == 2) confirmDelete(e);
            else if (n == 4) { chooseCopyDestination(e); }
            else {
                try {
                    Uri safe = shareUri(e.doc.getUri());
                    Intent share = new Intent(Intent.ACTION_SEND).setType(e.mime==null?"application/octet-stream":e.mime)
                        .putExtra(Intent.EXTRA_STREAM,safe).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    share.setClipData(ClipData.newUri(getContentResolver(),e.name,safe));
                    startActivity(Intent.createChooser(share,"Share file"));
                } catch (RuntimeException error) { message("Cannot share this file"); }
            }
        }).setNegativeButton("Cancel",null).show();
    }
    /** Destructive folder removal requires a second, name-matching confirmation. */
    private void confirmDelete(Entry entry) {
        if (entry.directory) {
            EditText confirmation = new EditText(this);
            confirmation.setSingleLine(true);
            confirmation.setHint("Type folder name to confirm");
            // Keep the destructive action unavailable until the complete name
            // matches. A mistyped confirmation must never dismiss the dialog.
            AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Permanently delete folder?")
                .setMessage("This deletes the folder and everything inside it. Type the exact folder name to continue: " + entry.name)
                .setView(confirmation)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", null)
                .create();
            dialog.setOnShowListener(ignored -> {
                android.widget.Button delete = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                delete.setEnabled(false);
                confirmation.addTextChangedListener(new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                        delete.setEnabled(entry.name.contentEquals(s));
                    }
                    @Override public void afterTextChanged(android.text.Editable s) { }
                });
                delete.setOnClickListener(view -> {
                    if (!entry.name.equals(confirmation.getText().toString())) return;
                    dialog.dismiss();
                    deleteEntry(entry);
                });
            });
            dialog.show();
        } else {
            String location = "file".equals(entry.doc.getUri().getScheme())
                    ? entry.doc.getUri().getPath() : entry.name;
            new AlertDialog.Builder(this).setTitle(isImage(entry.name, entry.mime) ? "Delete image?" : "Delete file?")
                .setMessage(location + "\n\nThis may permanently delete the file.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    if (isImage(entry.name, entry.mime)) deleteImage(entry);
                    else deleteEntry(entry);
                }).show();
        }
    }

    /** A selected file may only have read access. Use Android's item-specific
     * consent for a matching MediaStore image, never a guessed media row. */
    private void deleteImage(Entry image) {
        if (busy || copying || ACTIVE_COPY.get() || ACTIVE_MUTATION.get()) return;
        Uri uri = image.doc.getUri();
        if (protectedMutation(image.doc)) {
            message("Android-managed location. Choose this image with Open file to request access.");
            return;
        }
        if ("file".equals(uri.getScheme()) || Build.VERSION.SDK_INT < 30) {
            deleteEntry(image);
            return;
        }
        io.execute(() -> {
            boolean direct = false;
            android.app.PendingIntent consent = null;
            try {
                if (!image.directory && image.name.equals(image.doc.getName()) && !image.doc.isDirectory()) {
                    direct = DocumentsContract.isDocumentUri(this, uri) && image.doc.canWrite();
                    if (!direct) {
                        Uri media = android.provider.MediaStore.AUTHORITY.equals(uri.getAuthority())
                                ? uri : Build.VERSION.SDK_INT >= 31 ? android.provider.MediaStore.getMediaUri(this, uri) : null;
                        if (media != null && android.provider.MediaStore.AUTHORITY.equals(media.getAuthority())
                                && android.content.ContentUris.parseId(media) >= 0) {
                            try (Cursor row = getContentResolver().query(media, new String[]{
                                    OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE,
                                    android.provider.MediaStore.MediaColumns.MIME_TYPE}, null, null, null)) {
                                if (row != null && row.getCount() == 1 && row.moveToFirst()
                                        && image.name.equals(row.getString(0))
                                        && (image.size <= 0 || image.size == row.getLong(1))
                                        && row.getString(2) != null && row.getString(2).startsWith("image/")) {
                                    consent = android.provider.MediaStore.createDeleteRequest(getContentResolver(),
                                            Collections.singletonList(media));
                                }
                            }
                        }
                    }
                }
            } catch (RuntimeException denied) { /* Fall through to the folder permission instructions. */ }
            final boolean canDelete = direct;
            final android.app.PendingIntent request = consent;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || busy || copying || ACTIVE_COPY.get() || ACTIVE_MUTATION.get()) return;
                if (canDelete) { deleteEntry(image); return; }
                if (request != null) {
                    try {
                        startIntentSenderForResult(request.getIntentSender(), DELETE_IMAGE, null, 0, 0, 0);
                        return;
                    } catch (Exception ignored) { }
                }
                message("Image is read-only. Use Choose folder and grant write access to its folder.");
            });
        });
    }

    private void deleteEntry(Entry entry) {
        // Recheck inside the serialized worker, not only when the menu opened.
        modify(() -> {
            // A confirmation applies to the exact entry the user reviewed.
            // If a provider or another app renamed it while the dialog was open,
            // do not delete the now-different document.
            if (protectedMutation(entry.doc) || !entry.doc.exists()
                    || !entry.name.equals(entry.doc.getName())
                    || entry.directory != entry.doc.isDirectory()) return false;
            Uri uri = entry.doc.getUri();
            if ("file".equals(uri.getScheme())) {
                String path = uri.getPath();
                if (path == null) return false;
                File target = new File(path);
                // A recursive delete must not traverse a symbolic link into a
                // protected or unrelated directory. Preflight the whole tree
                // before deleting anything, so unsafe descendants fail closed.
                if (!safeDeletionTree(target)) return false;
            }
            if (!entry.directory && isImage(entry.name, entry.mime)) {
                if ((entry.size > 0 && entry.doc.length() != entry.size)
                        || (entry.modified > 0 && entry.doc.lastModified() != entry.modified)) return false;
            }
            boolean removed = entry.doc.delete();
            if (removed && !entry.directory && "file".equals(uri.getScheme()) && isImage(entry.name, entry.mime)) {
                try {
                    android.media.MediaScannerConnection.scanFile(getApplicationContext(),
                            new String[]{uri.getPath()}, null, null);
                } catch (RuntimeException ignored) { /* Deletion succeeded even if media refresh failed. */ }
            }
            return removed;
        });
    }

    /** Validate every descendant before AndroidX recursively deletes a local folder. */
    private boolean safeDeletionTree(File root) {
        ArrayDeque<File> pending = new ArrayDeque<>();
        pending.add(root);
        int visited = 0;
        while (!pending.isEmpty()) {
            if (++visited > MAX_VISITED) return false;
            File item = pending.removeFirst();
            if (isProtected(item) || protectedMutation(DocumentFile.fromFile(item))) return false;
            try {
                if (!item.getCanonicalPath().equals(item.getAbsolutePath())) return false;
            } catch (IOException | SecurityException error) {
                return false;
            }
            if (item.isDirectory()) {
                // Preflight deletion must obey the same bounded streaming policy as
                // discovery. Never allocate an unbounded child array before the
                // destructive operation; any truncated or unreadable tree fails closed.
                int remaining = MAX_VISITED - visited - pending.size();
                if (remaining < 0) return false;
                ChildBatch children = readChildrenBounded(item, remaining);
                if (children == null || children.truncated) return false;
                pending.addAll(children.files);
            } else if (!item.isFile()) {
                return false;
            }
        }
        return true;
    }

    /** Copy through a user-selected destination; never overwrite the source document. */
    private void chooseCopyDestination(Entry e) {
        if (busy || copying || ACTIVE_COPY.get() || ACTIVE_MUTATION.get() || e.directory) return;
        try {
            Uri source = shareUri(e.doc.getUri());
            Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(e.mime == null || e.mime.isEmpty() ? "application/octet-stream" : e.mime)
                    .putExtra(Intent.EXTRA_TITLE, e.name);
            pendingCopySource = source;
            startActivityForResult(create, COPY_DESTINATION);
        } catch (RuntimeException error) {
            pendingCopySource = null;
            message("Cannot choose a copy destination");
        }
    }

    /**
     * A provider may expose the same document through a direct document URI
     * and a tree-document URI. Compare provider document IDs before opening
     * the destination: opening an alias for writing could truncate the source.
     */
    private boolean sameDocument(Uri source, Uri destination) {
        if (source.equals(destination)) return true;
        // Different file: URI spellings (including "..") may identify the
        // same local file. Never truncate the source through a path alias.
        if ("file".equals(source.getScheme()) && "file".equals(destination.getScheme())) {
            try {
                String sourcePath = source.getPath();
                String destinationPath = destination.getPath();
                return sourcePath == null || destinationPath == null
                        || new File(sourcePath).getCanonicalFile()
                            .equals(new File(destinationPath).getCanonicalFile());
            } catch (IOException | RuntimeException unsafePath) {
                return true; // Fail closed on unresolvable local aliases.
            }
        }
        if (!"content".equals(source.getScheme()) || !"content".equals(destination.getScheme())
                || !java.util.Objects.equals(source.getAuthority(), destination.getAuthority())) {
            return false;
        }
        try {
            // Tree roots can identify the same file as a document URI, but
            // isDocumentUri() alone does not recognize every tree-root form.
            String sourceId = DocumentsContract.isDocumentUri(this, source)
                    ? DocumentsContract.getDocumentId(source)
                    : DocumentsContract.isTreeUri(source)
                        ? DocumentsContract.getTreeDocumentId(source) : null;
            String destinationId = DocumentsContract.isDocumentUri(this, destination)
                    ? DocumentsContract.getDocumentId(destination)
                    : DocumentsContract.isTreeUri(destination)
                        ? DocumentsContract.getTreeDocumentId(destination) : null;
            // Unknown aliases from the same provider must not be assumed safe:
            // opening an existing destination with "w" may truncate the source.
            return sourceId == null || destinationId == null
                    || sourceId.equals(destinationId);
        } catch (RuntimeException malformed) {
            return true; // Fail closed rather than risk truncating an alias.
        }
    }

    /** Run provider I/O on the copy worker, never on the Activity UI thread. */
    private void verifyEmptyCopyDestination(Uri destination) throws IOException {
        // A provider may return an existing document even for ACTION_CREATE_DOCUMENT.
        // Unknown or unreadable contents must never be opened with truncating mode.
        try (Cursor existing = getContentResolver().query(destination,
                new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (existing != null && existing.moveToFirst() && !existing.isNull(0)
                    && existing.getLong(0) > 0) {
                throw new IOException("Destination already contains data");
            }
        } catch (RuntimeException unavailable) {
            android.util.Log.w("TweakFiles", "Destination size unavailable before copy", unavailable);
        }
        try (java.io.InputStream probe = getContentResolver().openInputStream(destination)) {
            if (probe == null || probe.read() != -1) {
                throw new IOException("Destination is not verifiably empty");
            }
        } catch (RuntimeException unavailable) {
            throw new IOException("Cannot inspect copy destination", unavailable);
        }
    }

    private java.io.InputStream openRequiredCopySource(Uri source) throws IOException {
        // Java evaluates try-with-resources initializers left to right.
        // Refuse to open the destination in truncating mode when the source
        // provider cannot supply a readable stream.
        java.io.InputStream input = getContentResolver().openInputStream(source);
        if (input == null) throw new IOException("Source document stream unavailable");
        return input;
    }

    private java.io.OutputStream openCopyDestinationUnlessCancelled(Uri destination) throws IOException {
        // A slow SAF provider may block while opening the source stream. Recheck
        // cancellation before opening the destination in truncating write mode.
        if (Thread.currentThread().isInterrupted() || CANCEL_COPY.get()) {
            throw new IOException("Copy cancelled before opening destination");
        }
        return getContentResolver().openOutputStream(destination, "w");
    }

    private void copyToDestination(Uri source, Uri destination) {
        // ACTION_CREATE_DOCUMENT may already have created an empty destination.
        // Never delete it when the provider returned the source itself.
        if (sameDocument(source, destination)) {
            message("Source and destination are the same; source preserved");
            return;
        }
        if (ACTIVE_MUTATION.get() || !ACTIVE_COPY.compareAndSet(false, true)) {
            // The document picker may return an existing provider document.
            // Never delete a URI merely because this Activity could not start
            // a copy: its contents and ownership are not ours to assume.
            message("Another file operation is running. Copy was not started; destination preserved.");
            return;
        }
        // Returning from the system document picker may trigger an asynchronous
        // folder refresh. Invalidate that scan rather than abandoning the copy
        // after the destination document has already been created.
        ++generation;
        CANCEL_COPY.set(false);
        busy = true;
        copying = true;
        cancelCopyButton.setVisibility(View.VISIBLE);
        cancelCopyButton.setEnabled(true);
        status.setText("Copying file…");
        try {
            io.execute(() -> {
            boolean success = false;
            boolean transferComplete = false;
            boolean contentVerified = false;
            try {
                verifyEmptyCopyDestination(destination);
                if (CANCEL_COPY.get()) throw new IOException("Copy cancelled before opening destination");
                // Read source metadata before opening a truncating destination stream.
                // A provider may expose source and destination through different URI
                // forms; avoid querying source metadata after the write has begun.
                long expectedBytes = -1;
                try (Cursor metadata = getContentResolver().query(source,
                        new String[]{OpenableColumns.SIZE}, null, null, null)) {
                    if (metadata != null && metadata.moveToFirst() && !metadata.isNull(0)) {
                        expectedBytes = metadata.getLong(0);
                    }
                } catch (RuntimeException unavailable) {
                    android.util.Log.d("TweakFiles", "Source size unavailable");
                }
                final long totalBytes = expectedBytes;
                // Probe the source before opening a potentially truncating destination.
                // Buffering supplies mark/reset for providers that do not support it.
                java.security.MessageDigest writtenDigest;
                long copiedBytes = 0;
                try (java.io.BufferedInputStream input = new java.io.BufferedInputStream(openRequiredCopySource(source))) {
                input.mark(1);
                int firstByte = input.read();
                input.reset();
                if (firstByte == -1 && totalBytes > 0) {
                    throw new IOException("Source ended before copy could start");
                }
                try (java.io.OutputStream output = openCopyDestinationUnlessCancelled(destination)) {
                if (output == null) throw new IOException("Destination document stream unavailable");
                byte[] buffer = new byte[64 * 1024];
                int count;
                long lastReportedBytes = 0;
                int consecutiveEmptyReads = 0;
                try {
                    writtenDigest = java.security.MessageDigest.getInstance("SHA-256");
                } catch (java.security.NoSuchAlgorithmException unavailable) {
                    throw new IOException("SHA-256 unavailable", unavailable);
                }
                while ((count = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted() || CANCEL_COPY.get()) throw new IOException("Copy cancelled or interrupted");
                    // A broken document provider may repeatedly return zero without
                    // making progress. Fail instead of holding the copy lock forever.
                    if (count == 0) {
                        if (++consecutiveEmptyReads >= 32) {
                            throw new IOException("Source provider stalled during copy");
                        }
                        continue;
                    }
                    consecutiveEmptyReads = 0;
                    // Reject an overlong provider stream before writing excess
                    // bytes into the user's newly selected destination.
                    if (totalBytes >= 0 && count > totalBytes - copiedBytes) {
                        throw new IOException("Source delivered more bytes than advertised");
                    }
                    output.write(buffer, 0, count);
                    writtenDigest.update(buffer, 0, count);
                    copiedBytes += count;
                    // Update at most once per MiB. Avoid flooding the main thread
                    // during large offline-video and PDF transfers.
                    if (copiedBytes - lastReportedBytes >= 1024L * 1024L) {
                        lastReportedBytes = copiedBytes;
                        final long progress = copiedBytes;
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed() && copying) {
                                String amount = (progress / (1024L * 1024L)) + " MiB";
                                if (totalBytes > 0) {
                                    // Only report 100% after the destination is flushed.
                                    long percent = Math.min(99, (progress / (double) totalBytes * 100) < 0
                                            ? 0 : (long) (progress / (double) totalBytes * 100));
                                    status.setText("Copying… " + percent + "% (" + amount + ")");
                                } else {
                                    status.setText("Copying… " + amount);
                                }
                            }
                        });
                    }
                }
                if (CANCEL_COPY.get()) throw new IOException("Copy cancelled");
                // A provider can close a truncated source stream without throwing.
                // Do not report success or retain an incomplete destination when
                // the provider advertised a reliable, positive byte count.
                if (totalBytes >= 0 && copiedBytes != totalBytes) {
                    throw new IOException("Source size changed or copy was incomplete: "
                            + copiedBytes + " of " + totalBytes + " bytes");
                }
                // A cancellation can arrive while the final write or flush blocks.
                // Do not report success or retain a partial destination in that case.
                if (Thread.currentThread().isInterrupted() || CANCEL_COPY.get()) {
                    throw new IOException("Copy cancelled before final flush");
                }
                output.flush();
                if (Thread.currentThread().isInterrupted() || CANCEL_COPY.get()) {
                    throw new IOException("Copy cancelled during final flush");
                }
                transferComplete = true;
                }
                // Opening a readback stream is optional for write-only SAF providers.
                // Once a stream is returned, however, any read error or digest mismatch
                // is a real verification failure and must not be reported as a verified copy.
                java.io.InputStream verificationStream = null;
                try {
                    verificationStream = getContentResolver().openInputStream(destination);
                } catch (IOException | RuntimeException unavailable) {
                    android.util.Log.w("TweakFiles", "Destination readback unavailable; copy not content-verified", unavailable);
                }
                if (verificationStream != null) {
                    try (java.io.InputStream verify = verificationStream) {
                        java.security.MessageDigest persistedDigest;
                        try {
                            persistedDigest = java.security.MessageDigest.getInstance("SHA-256");
                        } catch (java.security.NoSuchAlgorithmException unavailable) {
                            throw new IOException("SHA-256 unavailable", unavailable);
                        }
                        byte[] verifyBuffer = new byte[64 * 1024];
                        long verifiedBytes = 0;
                        int read;
                        int emptyReads = 0;
                        while ((read = verify.read(verifyBuffer)) != -1) {
                            if (CANCEL_COPY.get() || Thread.currentThread().isInterrupted())
                                throw new IOException("Copy cancelled during verification");
                            if (read == 0) {
                                if (++emptyReads >= 32) throw new IOException("Destination provider stalled");
                                continue;
                            }
                            emptyReads = 0;
                            if (read > copiedBytes - verifiedBytes)
                                throw new IOException("Destination readback exceeds copied byte count");
                            verifiedBytes += read;
                            if (totalBytes >= 0 && verifiedBytes > totalBytes)
                                throw new IOException("Destination exceeds expected size");
                            persistedDigest.update(verifyBuffer, 0, read);
                        }
                        if (verifiedBytes != copiedBytes ||
                                !java.security.MessageDigest.isEqual(writtenDigest.digest(), persistedDigest.digest()))
                            throw new IOException("Destination content differs after copy");
                        contentVerified = true;
                    }
                } else {
                    android.util.Log.w("TweakFiles", "Destination readback unsupported; copy not content-verified");
                }
                // Some SAF providers acknowledge writes but persist fewer bytes.
                // Compare metadata after the output stream closes; never delete a
                // destination automatically, even if this integrity check fails.
                if (totalBytes >= 0) {
                    try (Cursor persisted = getContentResolver().query(destination,
                            new String[]{OpenableColumns.SIZE}, null, null, null)) {
                        if (persisted != null && persisted.moveToFirst() && !persisted.isNull(0)
                                && persisted.getLong(0) != totalBytes) {
                            throw new IOException("Destination size differs after copy");
                        }
                    } catch (RuntimeException unavailable) {
                        // Providers may reject metadata queries with different runtime
                        // exceptions. Size is optional; a successful content readback
                        // remains verified, while a mismatch above remains fatal.
                        android.util.Log.w("TweakFiles", "Destination size metadata unavailable", unavailable);
                    }
                }
                }
            } catch (IOException | RuntimeException error) {
                android.util.Log.w("TweakFiles", "Copy failed", error);
                transferComplete = false;
            }
            // Stream close may complete after cancellation was requested.
            // Recheck before publishing success or retaining the destination.
            success = transferComplete && !CANCEL_COPY.get()
                    && !Thread.currentThread().isInterrupted();
            if (!success) {
                // ACTION_CREATE_DOCUMENT does not prove this URI was newly created:
                // some providers may return an existing document. Never delete a
                // user-selected URI automatically, even after a partial transfer.
                // The user can inspect and explicitly remove an incomplete copy.
                android.util.Log.w("TweakFiles", "Copy incomplete; destination retained for user review");
            }
            ACTIVE_COPY.set(false);
            final boolean copied = success;
            final boolean verified = contentVerified;
            final boolean cancelled = CANCEL_COPY.get();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                copying = false;
                busy = false;
                cancelCopyButton.setVisibility(View.GONE);
                message(copied ? (verified ? "Copy saved and SHA-256 verified"
                        : "Copy saved; destination could not be content-verified") : cancelled
                        ? "Copy cancelled; check destination for an incomplete file"
                        : "Copy failed; check destination for an incomplete file");
                refresh();
            });
            });
        } catch (java.util.concurrent.RejectedExecutionException unavailable) {
            // The picker returned a destination but no transfer started.
            // Do not assume it is ours to delete; preserve the user's document.
            ACTIVE_COPY.set(false);
            copying = false;
            busy = false;
            cancelCopyButton.setVisibility(View.GONE);
            message("Copy could not start; check destination before retrying");
            refresh();
        }
    }

    private void editName(Entry e) {
        DocumentFile folder = current();
        if (folder == null || busy || ACTIVE_COPY.get() || ACTIVE_MUTATION.get()) { message("Select a folder after the current operation finishes"); return; }
        if (e != null && protectedMutation(e.doc)) {
            message("Protected files cannot be renamed"); return;
        }
        // Recursive SAF results do not expose a trustworthy parent DocumentFile.
        // Keep those protected until a parent-aware provider query is available.
        // Local files have a real parent path, so validate collisions there.
        if (e != null && allDocuments && !"file".equals(e.doc.getUri().getScheme())) {
            message("Open the containing folder before renaming this document");
            return;
        }
        EditText name = new EditText(this); name.setSingleLine(true);
        if (e != null) { name.setText(e.name); name.selectAll(); }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(e==null?"New folder":"Rename")
            .setView(name).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty() || value.equals(".") || value.equals("..") || value.contains("/") || value.contains("\\")) {
                name.setError("Enter a valid name"); return;
            }
            dialog.dismiss();
            modify(() -> {
                Uri uri = e == null ? folder.getUri() : e.doc.getUri();
                if (e == null) {
                    // DocumentFile resolves the correct child-document URI for SAF tree roots.
                    // Creating directly against a tree URI fails on strict document providers.
                    if (folder.findFile(value) != null) return false;
                    if ("file".equals(uri.getScheme())) {
                        File target = new File(uri.getPath(), value);
                        if (target.exists() || protectedMutation(DocumentFile.fromFile(target))) return false;
                    }
                    return folder.createDirectory(value) != null;
                }
                // Revalidate the selected document inside the mutation worker.
                // A stale list entry must not rename a protected or replaced file.
                if (protectedMutation(e.doc) || !e.doc.exists()
                        || !e.name.equals(e.doc.getName())) return false;
                // Do not silently replace an existing sibling on providers that
                // permit duplicate names or interpret rename as replacement.
                if (value.equals(e.name)) return true;
                if ("content".equals(uri.getScheme())) {
                    // The current folder is the actual parent outside recursive view.
                    if (folder.findFile(value) != null) return false;
                    Uri renamed = DocumentsContract.renameDocument(getContentResolver(), uri, value);
                    if (renamed == null) return false;
                    updateRenamedPdfHistory(uri, renamed, e.name, value);
                    return true;
                }
                if (!"file".equals(uri.getScheme()) || uri.getPath() == null) return false;
                File source = new File(uri.getPath());
                File parent = source.getParentFile();
                if (parent == null || isProtected(parent) || !source.exists()) return false;
                // Never use the selected scan root for a descendant's collision check.
                File target = new File(parent, value);
                if (target.exists() || protectedMutation(DocumentFile.fromFile(target))) return false;
                if (!e.doc.renameTo(value)) return false;
                updateRenamedPdfHistory(uri, Uri.fromFile(target), e.name, value);
                return true;
            });
        }));
        dialog.show();
    }
    /**
     * Keep Recent PDFs references aligned with a successful file-manager rename.
     * Only history metadata is touched; no document is opened or removed here.
     * Older builds recorded both absolute paths and file URIs, so migrate both.
     */
    private void updateRenamedPdfHistory(Uri oldUri, Uri newUri, String oldName, String newName) {
        if (oldName == null || !oldName.toLowerCase(Locale.ROOT).endsWith(".pdf")) return;
        try {
            PdfRecentHistory.rename(this, oldUri.toString(), newUri.toString(), newName);
            if ("file".equals(oldUri.getScheme()) && "file".equals(newUri.getScheme())
                    && oldUri.getPath() != null && newUri.getPath() != null) {
                PdfRecentHistory.rename(this, oldUri.getPath(), newUri.getPath(), newName);
            }
        } catch (RuntimeException error) {
            android.util.Log.w("TweakFiles", "PDF renamed but recent history could not be updated", error);
        }
    }

    private interface Operation { boolean run() throws IOException; }
    private void modify(Operation operation) {
        if (busy || copying || ACTIVE_COPY.get() || !ACTIVE_MUTATION.compareAndSet(false, true)) return;
        busy = true; status.setText("Updating files…");
        try {
            io.execute(() -> {
                boolean success;
                try { success = operation.run(); }
                catch (IOException | RuntimeException error) { success = false; }
                final boolean ok = success;
                ACTIVE_MUTATION.set(false);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    message(ok ? "Done" : "File changed or write denied. Use Choose folder to renew access.");
                    refresh();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException unavailable) {
            // A destroyed Activity may reject work after a dialog callback.
            // Never leave the file manager stuck in its busy state.
            ACTIVE_MUTATION.set(false);
            busy = false;
            status.setText("Operation could not start");
            message("File operation could not start; reopen the folder and retry");
        }
    }
    @Override public void onBackPressed() {
        // Do not navigate away or start a competing operation during a document copy.
        // The source stream and destination cleanup must finish first.
        if (copying || ACTIVE_COPY.get() || ACTIVE_MUTATION.get()) { message("Wait for the file operation to finish"); return; }
        if (allDocuments) { allDocuments = false; search.setText(""); refresh(); return; }
        if (busy) { generation++; busy = false; }
        if (folders.size()>1) { folders.remove(folders.size()-1); search.setText(""); refresh(); }
        else super.onBackPressed();
    }
    @Override protected void onDestroy() {
        // Remove both delayed observers so the destroyed Activity is not kept
        // alive by a pending callback after rotation or navigation.
        status.removeCallbacks(resumeAfterCopy);
        status.removeCallbacks(resumeAfterMutation);
        generation++;
        // Rotation must not interrupt an in-progress rename, delete or folder
        // creation either. Only ordinary directory scans are safe to cancel.
        if (copying || ACTIVE_MUTATION.get()) io.shutdown();
        else io.shutdownNow();
        super.onDestroy();
    }
}
