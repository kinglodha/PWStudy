package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Environment;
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

/** Separate, permission-scoped browser. Existing PDF and video libraries are untouched. */
public final class FileManagerActivity extends Activity {
    private static final int PICK_TREE = 6101, PICK_FILE = 6102;
    private static final String TREE = "file_manager_tree";
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ArrayList<DocumentFile> folders = new ArrayList<>();
    private final ArrayList<Entry> entries = new ArrayList<>(), visible = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private TextView status;
    private EditText search;
    private volatile int generation;
    private int sort;
    private boolean busy, allDocuments, automaticRoot, waitingForAccess;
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
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.BLACK);
        page.setPadding(dp(12), dp(8), dp(12), dp(8));
        TweakControls.fitSafeArea(this, page);
        TextView title = new TextView(this);
        title.setText("File manager"); title.setTextSize(24); title.setTextColor(Color.WHITE);
        page.addView(title);
        LinearLayout tools = new LinearLayout(this);
        button(tools, "Back", this::onBackPressed);
        button(tools, "Storage", this::openStorage);
        button(tools, "Choose folder", this::chooseTree);
        button(tools, "Open file", this::chooseFile);
        page.addView(tools);
        LinearLayout actions = new LinearLayout(this);
        button(actions, "New folder", () -> editName(null));
        button(actions, "Sort", this::chooseSort);
        button(actions, "Refresh", this::refresh);
        page.addView(actions);
        LinearLayout views = new LinearLayout(this);
        button(views, "All folders", this::openStorage);
        button(views, "All documents", this::showAllDocuments);
        page.addView(views);
        status = new TextView(this);
        status.setTextColor(Color.LTGRAY); status.setPadding(0, dp(8), 0, dp(8));
        page.addView(status);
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
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1) {
            @Override public View getView(int p, View v, android.view.ViewGroup parent) {
                TextView row = (TextView) super.getView(p,v,parent);
                row.setTextColor(Color.WHITE); row.setMinHeight(dp(54)); return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p,v,index,id) -> {
            if (busy || index >= visible.size()) return;
            Entry e = visible.get(index);
            if (e.directory) { allDocuments = false; folders.add(e.doc); search.setText(""); refresh(); }
            else open(e.doc.getUri(), e.mime, e.name);
        });
        list.setOnItemLongClickListener((p,v,index,id) -> {
            if (!busy && index < visible.size()) showActions(visible.get(index));
            return true;
        });
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(page);
        try { sort = getPreferences(MODE_PRIVATE).getInt("sort", 0); } catch (ClassCastException ignored) { sort = 0; }
        sort = Math.max(0, Math.min(2, sort));
        if (hasStorageAccess()) { openAutomaticRoot(); return; }
        String saved = null;
        try { saved = getPreferences(MODE_PRIVATE).getString(TREE, null); } catch (ClassCastException ignored) {}
        if (saved != null) {
            Uri uri = Uri.parse(saved);
            for (android.content.UriPermission permission : getContentResolver().getPersistedUriPermissions()) {
                if (permission.isReadPermission() && uri.equals(permission.getUri())) {
                    setRoot(uri); return;
                }
            }
            getPreferences(MODE_PRIVATE).edit().remove(TREE).apply();
        }
        refresh();
    }

    private int dp(int v) { return TweakControls.dp(this, v); }
    private void button(LinearLayout row, String name, Runnable action) {
        Button b = new Button(this); b.setText(name); b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        row.addView(b,new LinearLayout.LayoutParams(0, -2, 1));
    }
    private void message(String text) { Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }
    private DocumentFile current() { return folders.isEmpty()?null:folders.get(folders.size()-1); }

    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }
    private void openAutomaticRoot() {
        automaticRoot = true; allDocuments = false;
        folders.clear(); folders.add(DocumentFile.fromFile(Environment.getExternalStorageDirectory()));
        search.setText(""); refresh();
    }
    private void openStorage() {
        if (hasStorageAccess()) { openAutomaticRoot(); return; }
        new AlertDialog.Builder(this).setTitle("Show internal storage")
            .setMessage("Allow storage access once to browse all accessible shared files and folders. Tweak does not upload your files. Android protects other apps' private files. You can also choose a single folder instead.")
            .setPositiveButton("Allow access", (d,n) -> requestStorageAccess())
            .setNeutralButton("Choose folder", (d,n) -> chooseTree()).setNegativeButton("Cancel", null).show();
    }
    private void requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            waitingForAccess = true;
            try { startActivityForResult(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())), STORAGE_ACCESS); }
            catch (RuntimeException e) {
                try { startActivityForResult(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION), STORAGE_ACCESS); }
                catch (RuntimeException unavailable) { waitingForAccess = false; message("Storage permission screen unavailable; choose a folder instead."); }
            }
        } else {
            ArrayList<String> permissions = new ArrayList<>();
            permissions.add(android.Manifest.permission.READ_EXTERNAL_STORAGE);
            if (Build.VERSION.SDK_INT <= 28) permissions.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
            requestPermissions(permissions.toArray(new String[0]), LEGACY_ACCESS);
        }
    }
    @Override protected void onResume() {
        super.onResume();
        if (waitingForAccess) { waitingForAccess = false; if (hasStorageAccess()) openAutomaticRoot(); }
        else if (automaticRoot && !hasStorageAccess()) { automaticRoot = false; allDocuments = false; folders.clear(); refresh(); }
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == LEGACY_ACCESS && hasStorageAccess()) openAutomaticRoot();
    }
    private void showAllDocuments() {
        if (!hasStorageAccess()) { openStorage(); return; }
        automaticRoot = true; allDocuments = true;
        folders.clear(); folders.add(DocumentFile.fromFile(Environment.getExternalStorageDirectory()));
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
    private void chooseTree() {
        if (busy) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try { startActivityForResult(i,PICK_TREE); }
        catch (RuntimeException e) { message("Folder picker unavailable"); }
    }
    private void chooseFile() {
        if (busy) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(i,PICK_FILE); }
        catch (RuntimeException e) { message("File picker unavailable"); }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request == STORAGE_ACCESS) { waitingForAccess = false; if (hasStorageAccess()) openAutomaticRoot(); else message("Storage access not granted. You can still choose a folder."); return; }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == PICK_TREE) {
            int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            try {
                getContentResolver().takePersistableUriPermission(uri,flags);
                getPreferences(MODE_PRIVATE).edit().putString(TREE,uri.toString()).apply();
            } catch (RuntimeException ignored) { message("Folder access may expire after restart"); }
            setRoot(uri);
        } else if (request == PICK_FILE) {
            String mime = getContentResolver().getType(uri);
            open(uri,mime,"");
        }
    }
    private void setRoot(Uri uri) {
        try {
            DocumentFile root = DocumentFile.fromTreeUri(this,uri);
            if (root == null) throw new IllegalArgumentException();
            automaticRoot = false; allDocuments = false;
            folders.clear(); folders.add(root); search.setText(""); refresh();
        } catch (RuntimeException e) { message("Cannot access selected folder"); }
    }
    private void refresh() {
        final int ticket = ++generation;
        final DocumentFile folder = current();
        final boolean scanAll = allDocuments;
        entries.clear(); showEntries();
        if (folder == null) { busy = false; status.setText("Tap Storage to allow one-time access to all shared folders, or Choose folder for limited access."); return; }
        busy = true; status.setText("Loading folder…");
        io.execute(() -> {
            ArrayList<Entry> result = new ArrayList<>();
            String label = "", error = null;
            try {
                if (!folder.canRead()) throw new SecurityException();
                label = scanAll ? "All documents" : folder.getName();
                if (scanAll) {
                    ArrayDeque<File> queue = new ArrayDeque<>();
                    queue.add(Environment.getExternalStorageDirectory());
                    int visited = 0, unreadable = 0;
                    while (!queue.isEmpty() && result.size() < MAX_DOCUMENTS && visited < MAX_VISITED && ticket == generation && !Thread.currentThread().isInterrupted()) {
                        File next = queue.removeFirst(); visited++;
                        if (isProtected(next)) continue;
                        if (next.isDirectory()) {
                            File[] children = next.listFiles();
                            if (children == null) { unreadable++; continue; }
                            for (File child : children) { if (queue.size() + visited >= MAX_VISITED) { unreadable++; break; } queue.addLast(child); }
                        } else if (next.isFile() && documentName(next.getName())) {
                            result.add(new Entry(DocumentFile.fromFile(next)));
                        }
                    }
                    if (!queue.isEmpty()) label += " (scan limit reached)";
                    if (unreadable > 0) label += " (some folders inaccessible or limited)";
                } else {
                    for (DocumentFile d : folder.listFiles()) {
                        if (ticket != generation || Thread.currentThread().isInterrupted()) break;
                        try { if ("file".equals(d.getUri().getScheme()) && isProtected(new File(d.getUri().getPath()))) continue; result.add(new Entry(d)); }
                        catch (RuntimeException ignored) {}
                    }
                }
            } catch (RuntimeException e) { error = "Folder unavailable. Select it again."; }
            final String name = label, failure = error;
            runOnUiThread(() -> {
                if (ticket != generation || isFinishing() || isDestroyed()) return;
                busy = false; entries.clear(); entries.addAll(result);
                status.setText((failure != null ? failure : name)+"  •  "+entries.size()+" items");
                showEntries();
            });
        });
    }
    private void showEntries() {
        if (adapter == null) return;
        String term = search.getText().toString().toLowerCase(Locale.ROOT);
        visible.clear();
        for (Entry e : entries) if (e.name.toLowerCase(Locale.ROOT).contains(term)) visible.add(e);
        visible.sort((a,b) -> {
            if (a.directory != b.directory) return a.directory ? -1 : 1;
            int cmp = sort == 1 ? Long.compare(b.modified,a.modified)
                : sort == 2 ? Long.compare(b.size,a.size) : 0;
            return cmp != 0 ? cmp : a.name.compareToIgnoreCase(b.name);
        });
        adapter.setNotifyOnChange(false);
        adapter.clear();
        for (Entry e : visible) adapter.add((e.directory ? "📁  " : "▤  ")+e.name+
                (e.directory ? "" : "\n"+android.text.format.Formatter.formatFileSize(this,e.size))+
                (allDocuments && "file".equals(e.doc.getUri().getScheme()) ? "  •  "+new File(e.doc.getUri().getPath()).getParent() : ""));
        adapter.notifyDataSetChanged();
    }
    private void chooseSort() {
        new AlertDialog.Builder(this).setTitle("Sort files")
            .setSingleChoiceItems(new String[]{"Name","Newest","Largest"},sort,(d,n) -> {
                sort=n; getPreferences(MODE_PRIVATE).edit().putInt("sort",n).apply(); d.dismiss(); showEntries();
            }).setNegativeButton("Cancel",null).show();
    }
    private void open(Uri uri,String mime,String name) {
        if (mime == null) mime = "";
        String lower = name.toLowerCase(Locale.ROOT);
        try {
            boolean local = "file".equals(uri.getScheme());
            Intent i;
            if ("application/pdf".equals(mime) || lower.endsWith(".pdf")) i = new Intent(this,PdfActivity.class);
            else if (mime.startsWith("video/") || lower.endsWith(".mp4") || lower.endsWith(".mkv")) i = new Intent(this,PlayerActivity.class);
            else {
                Uri safe = shareUri(uri);
                i = new Intent(Intent.ACTION_VIEW).setDataAndType(safe,mime.isEmpty()?"application/octet-stream":mime);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i.setClipData(ClipData.newUri(getContentResolver(),"File",safe));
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
            new String[]{"Rename","Details","Delete","Share"};
        new AlertDialog.Builder(this).setTitle(e.name).setItems(options,(d,n) -> {
            if (n == 0) editName(e);
            else if (n == 1) new AlertDialog.Builder(this).setTitle(e.name)
                .setMessage(e.directory?"Folder":(e.mime==null?"File":e.mime)+"\nSize: "+
                    android.text.format.Formatter.formatFileSize(this,e.size))
                .setPositiveButton("OK",null).show();
            else if (n == 2) new AlertDialog.Builder(this).setTitle("Delete "+e.name+"?")
                .setMessage(e.directory?"This may permanently delete the folder and its contents.":"This may permanently delete the file.")
                .setNegativeButton("Cancel",null).setPositiveButton("Delete",(a,b)->modify(()->e.doc.delete())).show();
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
    private void editName(Entry e) {
        DocumentFile folder = current();
        if (folder == null || busy) { message("Select a folder first"); return; }
        if (e != null && protectedMutation(e.doc)) {
            message("Protected files cannot be renamed"); return;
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
            modify(() -> e==null ? folder.createDirectory(value)!=null : e.doc.renameTo(value));
        }));
        dialog.show();
    }
    private interface Operation { boolean run(); }
    private void modify(Operation operation) {
        if (busy) return;
        busy = true; status.setText("Updating files…");
        io.execute(() -> {
            boolean success;
            try { success = operation.run(); } catch (RuntimeException error) { success=false; }
            final boolean ok = success;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                message(ok?"Done":"Operation failed or storage is read-only"); refresh();
            });
        });
    }
    @Override public void onBackPressed() {
        if (allDocuments) { openAutomaticRoot(); return; }
        if (busy) { generation++; busy = false; }
        if (folders.size()>1) { folders.remove(folders.size()-1); search.setText(""); refresh(); }
        else super.onBackPressed();
    }
    @Override protected void onDestroy() { generation++; io.shutdownNow(); super.onDestroy(); }
}
