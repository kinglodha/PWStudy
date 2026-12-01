package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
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
    private int generation, sort;
    private boolean busy;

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
        button(tools, "Choose folder", this::chooseTree);
        button(tools, "Open file", this::chooseFile);
        page.addView(tools);
        LinearLayout actions = new LinearLayout(this);
        button(actions, "New folder", () -> editName(null));
        button(actions, "Sort", this::chooseSort);
        button(actions, "Refresh", this::refresh);
        page.addView(actions);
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
            if (e.directory) { folders.add(e.doc); search.setText(""); refresh(); }
            else open(e.doc.getUri(), e.mime, e.name);
        });
        list.setOnItemLongClickListener((p,v,index,id) -> {
            if (!busy && index < visible.size()) showActions(visible.get(index));
            return true;
        });
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(page);
        sort = getPreferences(MODE_PRIVATE).getInt("sort", 0);
        String saved = getPreferences(MODE_PRIVATE).getString(TREE, null);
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
            folders.clear(); folders.add(root); search.setText(""); refresh();
        } catch (RuntimeException e) { message("Cannot access selected folder"); }
    }
    private void refresh() {
        final int ticket = ++generation;
        final DocumentFile folder = current();
        entries.clear(); showEntries();
        if (folder == null) { busy = false; status.setText("Choose a device folder to browse files."); return; }
        busy = true; status.setText("Loading folder…");
        io.execute(() -> {
            ArrayList<Entry> result = new ArrayList<>();
            String label = "", error = null;
            try {
                if (!folder.canRead()) throw new SecurityException();
                label = folder.getName();
                for (DocumentFile d : folder.listFiles()) result.add(new Entry(d));
            } catch (RuntimeException e) { error = "Folder unavailable. Select it again."; }
            final String name = label, failure = error;
            runOnUiThread(() -> {
                if (ticket != generation || isFinishing() || isDestroyed()) return;
                busy = false; entries.clear(); entries.addAll(result);
                status.setText(failure != null ? failure : name+"  •  "+entries.size()+" items");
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
        adapter.clear();
        for (Entry e : visible) adapter.add((e.directory ? "📁  " : "▤  ")+e.name+
                (e.directory ? "" : "\n"+android.text.format.Formatter.formatFileSize(this,e.size)));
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
        Intent i;
        if ("application/pdf".equals(mime) || lower.endsWith(".pdf"))
            i = new Intent(this,PdfActivity.class).setData(uri);
        else if (mime.startsWith("video/") || lower.endsWith(".mp4") || lower.endsWith(".mkv"))
            i = new Intent(this,PlayerActivity.class).setData(uri);
        else i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime.isEmpty()?"application/octet-stream":mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newUri(getContentResolver(),"File",uri));
        try { startActivity(i); } catch (RuntimeException e) { message("No compatible viewer available"); }
    }
    private void showActions(Entry e) {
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
                Intent share = new Intent(Intent.ACTION_SEND).setType(e.mime==null?"application/octet-stream":e.mime)
                    .putExtra(Intent.EXTRA_STREAM,e.doc.getUri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                share.setClipData(ClipData.newUri(getContentResolver(),e.name,e.doc.getUri()));
                try { startActivity(Intent.createChooser(share,"Share file")); }
                catch (RuntimeException error) { message("Cannot share this file"); }
            }
        }).setNegativeButton("Cancel",null).show();
    }
    private void editName(Entry e) {
        DocumentFile folder = current();
        if (folder == null || busy) { message("Select a folder first"); return; }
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
        if (busy) return;
        if (folders.size()>1) { folders.remove(folders.size()-1); search.setText(""); refresh(); }
        else super.onBackPressed();
    }
    @Override protected void onDestroy() { generation++; io.shutdownNow(); super.onDestroy(); }
}
