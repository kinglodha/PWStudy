package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import androidx.core.view.WindowCompat;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class DeviceDocumentsActivity extends Activity {
    private static final int PICK_FOLDER=4102;
    private static final int PICK_PDF=4103;
    private DocumentFile rootFolder,currentFolder;
    private final List<DocumentFile> visible=new ArrayList<>();
    private final List<String> labels=new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private ListView list;
    private TextView location;
    private EditText search;
    private static final long RENAME_HOLD_MS = 4000L;
    private final Handler holdHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingRename;
    private float downX, downY;
    private int downPosition = -1;
    private boolean renameTriggered;
    private boolean flatMode;
    private int sortMode;
    private volatile int scanGeneration;
    private boolean scanning;
    private Button viewModeButton;
    private Button sortButton;
    private final java.util.concurrent.ExecutorService pdfScan =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final int MAX_SCAN_ITEMS = 12000;
    private static final int MAX_SCAN_DEPTH = 24;
    // Bound folder traversal independently of matching PDF count. A tree with
    // thousands of empty folders must not consume unbounded provider queries.
    private static final int MAX_SCAN_FOLDERS = 12000;
    private static final long SEARCH_DEBOUNCE_MS = 300L;
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final Runnable delayedSearch = this::refresh;

    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+0.5f);}

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), true);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12),dp(8),dp(12),dp(8));
        root.setBackgroundColor(Color.rgb(12,16,25));

        TextView title=new TextView(this);
        title.setText("PDFs  •  Device & Downloads");
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setTypeface(null,1);
        title.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(title,new LinearLayout.LayoutParams(-1,dp(44)));

        LinearLayout topActions=new LinearLayout(this);
        topActions.setOrientation(LinearLayout.HORIZONTAL);
        topActions.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        Button customize=new Button(this);
        customize.setText("Settings");
        customize.setAllCaps(false);
        customize.setOnClickListener(v->startActivity(new Intent(this,SettingsActivity.class).putExtra("section","pdf")));
        topActions.addView(customize,new LinearLayout.LayoutParams(0,dp(46),1));
        Button choose=new Button(this);
        choose.setText("PDF folder");
        choose.setAllCaps(false);
        LinearLayout.LayoutParams chooseParams=new LinearLayout.LayoutParams(0,dp(46),1);
        chooseParams.leftMargin=dp(8);
        topActions.addView(choose,chooseParams);
        choose.setOnClickListener(v->pickFolder());
        Button open=new Button(this);
        open.setText("Open PDF");
        open.setAllCaps(false);
        LinearLayout.LayoutParams openParams=new LinearLayout.LayoutParams(0,dp(46),1);
        openParams.leftMargin=dp(6);
        topActions.addView(open,openParams);
        open.setOnClickListener(v->pickPdf());
        LinearLayout.LayoutParams topActionsParams=new LinearLayout.LayoutParams(-1,dp(50));
        topActionsParams.bottomMargin=dp(4);
        root.addView(topActions,topActionsParams);

        location=new TextView(this); location.setTextColor(Color.LTGRAY);
        location.setPadding(dp(4),dp(8),dp(4),dp(8)); root.addView(location);

        search=new EditText(this); search.setSingleLine(true);
        search.setHint("Search PDF filenames"); search.setTextColor(Color.WHITE);
        search.setHintTextColor(Color.GRAY);
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int before,int count){
                // Avoid starting a full SAF tree traversal for every keystroke.
                // Invalidate an active scan immediately, then debounce the next one.
                scanGeneration++;
                searchHandler.removeCallbacks(delayedSearch);
                searchHandler.postDelayed(delayedSearch, SEARCH_DEBOUNCE_MS);
            }
            public void afterTextChanged(android.text.Editable e){}
        });
        root.addView(search,new LinearLayout.LayoutParams(-1,dp(48)));

        LinearLayout nav=new LinearLayout(this);
        Button up=new Button(this); up.setText("↑ Up"); up.setAllCaps(false);
        up.setOnClickListener(v->goUp());
        Button refresh=new Button(this); refresh.setText("Refresh"); refresh.setAllCaps(false);
        refresh.setOnClickListener(v->refresh());
        nav.addView(up,new LinearLayout.LayoutParams(0,dp(44),1));
        nav.addView(refresh,new LinearLayout.LayoutParams(0,dp(44),1));
        root.addView(nav);
        LinearLayout listingOptions = new LinearLayout(this);
        viewModeButton = new Button(this);
        viewModeButton.setAllCaps(false);
        viewModeButton.setOnClickListener(v -> {
            flatMode = !flatMode;
            getPreferences(MODE_PRIVATE).edit().putBoolean("flat_pdf_list", flatMode).apply();
            refresh();
        });
        sortButton = new Button(this);
        sortButton.setAllCaps(false);
        sortButton.setOnClickListener(v -> {
            String[] choices = {"Name (A–Z)", "Newest first", "Largest first"};
            new AlertDialog.Builder(this).setTitle("Sort PDFs")
                    .setSingleChoiceItems(choices, sortMode, (dialog, selected) -> {
                        sortMode = selected;
                        getPreferences(MODE_PRIVATE).edit().putInt("pdf_sort_mode", sortMode).apply();
                        dialog.dismiss();
                        refresh();
                    }).setNegativeButton("Cancel", null).show();
        });
        listingOptions.addView(viewModeButton, new LinearLayout.LayoutParams(0, dp(46), 1));
        listingOptions.addView(sortButton, new LinearLayout.LayoutParams(0, dp(46), 1));
        root.addView(listingOptions);
        flatMode = getPreferences(MODE_PRIVATE).getBoolean("flat_pdf_list", true);
        sortMode = getPreferences(MODE_PRIVATE).getInt("pdf_sort_mode", 0);

        list=new ListView(this);
        adapter=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,labels){
            @Override public android.view.View getView(int position,android.view.View convertView,android.view.ViewGroup parent){
                // Keep a dedicated, keyboard/screen-reader accessible actions button.
                // Android's default long-click fires after ~500ms, which would
                // otherwise conflict with the requested four-second rename hold.
                LinearLayout row;
                TextView filename;
                Button actions;
                if (convertView instanceof LinearLayout
                        && convertView.getTag() instanceof PdfRow) {
                    row = (LinearLayout) convertView;
                    PdfRow holder = (PdfRow) row.getTag();
                    filename = holder.filename;
                    actions = holder.actions;
                } else {
                    row = new LinearLayout(DeviceDocumentsActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    filename = new TextView(DeviceDocumentsActivity.this);
                    filename.setTextSize(15);
                    filename.setPadding(dp(12), dp(12), dp(4), dp(12));
                    filename.setMinHeight(dp(54));
                    filename.setGravity(Gravity.CENTER_VERTICAL);
                    row.addView(filename, new LinearLayout.LayoutParams(0, -2, 1));
                    actions = new Button(DeviceDocumentsActivity.this);
                    actions.setText("⋮");
                    actions.setAllCaps(false);
                    actions.setTextSize(20);
                    actions.setMinWidth(dp(48));
                    actions.setContentDescription("PDF actions");
                    row.addView(actions, new LinearLayout.LayoutParams(dp(56), dp(54)));
                    row.setTag(new PdfRow(filename, actions));
                }
                filename.setText(labels.get(position));
                filename.setTextColor(AppAppearance.textColor(DeviceDocumentsActivity.this));
                final DocumentFile document = visible.get(position);
                actions.setContentDescription("Actions for " + safeName(document));
                actions.setOnClickListener(v -> showDocumentActions(document));
                return row;
            }
        };
        list.setAdapter(adapter);
        root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        // Four-second hold to rename; short taps still open PDFs and folders.
        list.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    cancelPendingRename();
                    renameTriggered = false;
                    downX = event.getX();
                    downY = event.getY();
                    downPosition = list.pointToPosition((int) downX, (int) downY);
                    if (downPosition >= 0 && downPosition < visible.size()) {
                        final Uri target = visible.get(downPosition).getUri();
                        pendingRename = () -> {
                            for (DocumentFile candidate : visible) {
                                if (target.equals(candidate.getUri())) {
                                    renameTriggered = true;
                                    list.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                                    showRenameDialog(candidate);
                                    break;
                                }
                            }
                        };
                        holdHandler.postDelayed(pendingRename, RENAME_HOLD_MS);
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    int slop = ViewConfiguration.get(this).getScaledTouchSlop();
                    if (event.getPointerCount() != 1 ||
                            Math.abs(event.getX() - downX) > slop ||
                            Math.abs(event.getY() - downY) > slop) cancelPendingRename();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelPendingRename();
                    break;
            }
            // Preserve ListView's normal scrolling and click dispatch.
            return false;
        });
        list.setOnItemClickListener((p,v,pos,id)->{
            if (renameTriggered) { renameTriggered = false; return; }
            if(pos<0||pos>=visible.size())return;
            DocumentFile item=visible.get(pos);
            if(item.isDirectory()){currentFolder=item;refresh();} else openDocument(item);
        });
        setContentView(root);
        String saved=getPreferences(MODE_PRIVATE).getString("tree",null);
        if (saved != null) {
            try {
                Uri savedUri = Uri.parse(saved);
                boolean hasGrant = false;
                for (android.content.UriPermission grant :
                        getContentResolver().getPersistedUriPermissions()) {
                    if (grant.isReadPermission() && savedUri.equals(grant.getUri())) {
                        hasGrant = true;
                        break;
                    }
                }
                if (hasGrant) {
                    rootFolder = DocumentFile.fromTreeUri(this, savedUri);
                    currentFolder = rootFolder;
                } else {
                    // A revoked grant must never be reused after process restart.
                    getPreferences(MODE_PRIVATE).edit().remove("tree").apply();
                }
            } catch (RuntimeException invalidGrant) {
                getPreferences(MODE_PRIVATE).edit().remove("tree").apply();
                rootFolder = null;
                currentFolder = null;
            }
        }
        boolean readable = false;
        try {
            readable = rootFolder != null && rootFolder.canRead();
        } catch (RuntimeException revoked) {
            rootFolder = null;
            currentFolder = null;
        }
        if (!readable) {
            location.setText("Tap Open PDF to select a PDF from Downloads or any accessible folder. Use PDF folder to browse a chosen folder.");
        } else refresh();
    }

    @Override protected void onResume(){
        super.onResume();
        android.view.ViewGroup content=findViewById(android.R.id.content);
        if(content.getChildCount()>0)AppAppearance.apply(this,content.getChildAt(0));
    }

    private static final class PdfRow {
        final TextView filename;
        final Button actions;
        PdfRow(TextView filename, Button actions) {
            this.filename = filename;
            this.actions = actions;
        }
    }

    /**
     * Accessible alternative to holding the file for four seconds. Actions
     * operate on the exact document URI bound to this row, even after sorting.
     */
    private void showDocumentActions(DocumentFile document) {
        if (document == null) return;
        String[] options = document.isDirectory()
                ? new String[]{"Open folder", "Rename", "Share folder link", "Delete folder"}
                : new String[]{"Open PDF", "Rename", "Share PDF", "Delete PDF", "PDF details", "Preview first page"};
        new AlertDialog.Builder(this)
                .setTitle(safeName(document))
                .setItems(options, (dialog, selected) -> {
                    switch (selected) {
                        case 0:
                            if (document.isDirectory()) {
                                currentFolder = document;
                                refresh();
                            } else openDocument(document);
                            break;
                        case 1:
                            showRenameDialog(document);
                            break;
                        case 2:
                            shareDocument(document);
                            break;
                        case 3:
                            confirmDelete(document);
                            break;
                        case 4:
                            if (!document.isDirectory()) showPdfDetails(document);
                            break;
                        case 5:
                            if (!document.isDirectory()) showPdfPreview(document);
                            break;
                        default:
                            break;
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    /**
     * Render a bounded first-page preview using a SAF URI. Work stays off the UI
     * thread because providers can block while opening and parsing documents.
     * The preview is deliberately not cached: no persistent copies of private
     * study material are written to disk.
     */
    private void showPdfPreview(DocumentFile document) {
        final Uri uri = document.getUri();
        final String name = safeName(document);
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("PDF preview")
                .setMessage("Rendering first page of " + name + "…")
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .create();
        // Cancellation must survive the worker queue: dismissing a loading
        // dialog must never reopen a preview after the user has left it.
        final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        progress.setOnDismissListener(dialog -> cancelled.set(true));
        progress.show();
        try {
            pdfScan.execute(() -> {
                if (cancelled.get() || Thread.currentThread().isInterrupted()) return;
                android.graphics.Bitmap preview = null;
                String failure = null;
                try (android.os.ParcelFileDescriptor descriptor =
                             getContentResolver().openFileDescriptor(uri, "r")) {
                    if (descriptor == null) {
                        failure = "Storage provider did not return a readable document";
                    } else {
                        try (android.graphics.pdf.PdfRenderer reader =
                                     new android.graphics.pdf.PdfRenderer(descriptor)) {
                            if (reader.getPageCount() < 1) {
                                failure = "This PDF has no pages";
                            } else {
                                try (android.graphics.pdf.PdfRenderer.Page first = reader.openPage(0)) {
                                    final int sourceWidth = first.getWidth();
                                    final int sourceHeight = first.getHeight();
                                    if (sourceWidth <= 0 || sourceHeight <= 0) {
                                        failure = "Invalid PDF page dimensions";
                                    } else {
                                        // Limit both dimensions and total pixels to avoid OOM.
                                        final double ratio = Math.min(1.0,
                                                Math.min(512.0 / sourceWidth, 720.0 / sourceHeight));
                                        final int width = Math.max(1, (int) Math.round(sourceWidth * ratio));
                                        final int height = Math.max(1, (int) Math.round(sourceHeight * ratio));
                                        preview = android.graphics.Bitmap.createBitmap(width, height,
                                                android.graphics.Bitmap.Config.RGB_565);
                                        preview.eraseColor(android.graphics.Color.WHITE);
                                        android.graphics.Matrix matrix = new android.graphics.Matrix();
                                        matrix.setScale((float) width / sourceWidth,
                                                (float) height / sourceHeight);
                                        first.render(preview, null, matrix,
                                                android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                                    }
                                }
                            }
                        }
                    }
                } catch (java.io.IOException | SecurityException
                         | IllegalArgumentException | IllegalStateException ex) {
                    failure = ex.getMessage() == null ? "Cannot preview this PDF" : ex.getMessage();
                } catch (OutOfMemoryError oom) {
                    failure = "Not enough memory to render this page";
                } catch (RuntimeException ex) {
                    failure = "PDF preview failed";
                }
                // A failed render can still leave a large allocated bitmap.
                // Release it instead of retaining it in the queued callback.
                if (failure != null && preview != null) {
                    preview.recycle();
                    preview = null;
                }
                final android.graphics.Bitmap result = preview;
                final String error = failure;
                runOnUiThread(() -> {
                    if (cancelled.get() || isFinishing() || isDestroyed()
                            || !progress.isShowing()) {
                        if (result != null) result.recycle();
                        return;
                    }
                    // This dismissal is intentional: only the loading dialog
                    // is cancelled, and the result is already on the UI thread.
                    progress.dismiss();
                    if (result == null) {
                        new AlertDialog.Builder(this).setTitle("Preview unavailable")
                                .setMessage(error == null ? "Could not render first page" : error)
                                .setPositiveButton("OK", null).show();
                        return;
                    }
                    android.widget.ImageView view = new android.widget.ImageView(this);
                    view.setImageBitmap(result);
                    view.setAdjustViewBounds(true);
                    view.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                    view.setContentDescription("First-page preview of " + name);
                    int padding = dp(12);
                    view.setPadding(padding, padding, padding, padding);
                    android.widget.ScrollView scroll = new android.widget.ScrollView(this);
                    scroll.addView(view);
                    new AlertDialog.Builder(this).setTitle(name)
                            .setView(scroll)
                            .setPositiveButton("Open PDF", (dialog, which) -> openDocument(document))
                            .setNegativeButton("Close", null)
                            .setOnDismissListener(dialog -> {
                                view.setImageDrawable(null);
                                result.recycle();
                            }).show();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ex) {
            progress.dismiss();
            Toast.makeText(this, "PDF preview is unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Read PDF metadata through the SAF content URI, not a filesystem path.
     * PdfRenderer may parse large files, so never open it on the UI thread.
     * All native descriptors are closed even when the provider rejects access.
     */
    private void showPdfDetails(DocumentFile document) {
        final Uri uri = document.getUri();
        final String name = safeName(document);
        final long bytes = document.length();
        final long modified = document.lastModified();
        final AlertDialog waiting = new AlertDialog.Builder(this)
                .setTitle("PDF details")
                .setMessage("Reading " + name + "…")
                .setNegativeButton("Close", null)
                .create();
        waiting.show();
        try {
            pdfScan.execute(() -> {
                String pages = "Unavailable";
                String failure = null;
                try (android.os.ParcelFileDescriptor fd =
                             getContentResolver().openFileDescriptor(uri, "r")) {
                    if (fd == null) {
                        failure = "Storage provider returned no file descriptor";
                    } else {
                        try (android.graphics.pdf.PdfRenderer reader =
                                     new android.graphics.pdf.PdfRenderer(fd)) {
                            pages = String.valueOf(reader.getPageCount());
                        }
                    }
                } catch (java.io.IOException | SecurityException
                         | IllegalArgumentException | IllegalStateException ex) {
                    failure = ex.getMessage();
                } catch (OutOfMemoryError memory) {
                    failure = "Not enough memory to inspect this PDF";
                }
                final String result = "Name: " + name
                        + "\nSize: " + size(bytes)
                        + "\nPages: " + pages
                        + "\nModified: " + (modified > 0
                        ? new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",
                                java.util.Locale.getDefault()).format(
                                new java.util.Date(modified)) : "Unknown")
                        + (failure == null ? "" : "\nDetails unavailable: " + failure);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && waiting.isShowing())
                        waiting.setMessage(result);
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException closed) {
            waiting.setMessage("PDF details unavailable while closing");
        }
    }

    private void shareDocument(DocumentFile document) {
        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            if (document.isDirectory()) {
                // Directory URIs cannot be opened as regular file streams.
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, document.getUri().toString());
            } else {
                share.setType("application/pdf");
                share.putExtra(Intent.EXTRA_STREAM, document.getUri());
                share.setClipData(android.content.ClipData.newUri(
                        getContentResolver(), safeName(document), document.getUri()));
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            startActivity(Intent.createChooser(share, "Share document"));
        } catch (RuntimeException failure) {
            Toast.makeText(this, "Sharing unavailable: " + failure.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void confirmDelete(DocumentFile document) {
        if (!document.canWrite()) {
            Toast.makeText(this, "Storage provider does not allow deletion",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Delete " + safeName(document) + "?")
                .setMessage(document.isDirectory()
                        ? "This may permanently delete the folder and its contents. Continue?"
                        : "This may permanently delete the PDF. This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    try {
                        if (document.delete()) {
                            Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(this, "Deletion refused by storage provider",
                                    Toast.LENGTH_LONG).show();
                        }
                    } catch (RuntimeException failure) {
                        Toast.makeText(this, "Delete failed: " + failure.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                    refresh();
                }).show();
    }

    private void cancelPendingRename() {
        if (pendingRename != null) holdHandler.removeCallbacks(pendingRename);
        pendingRename = null;
    }

    /** Reject names that SAF providers may interpret as paths or invalid metadata. */
    private static boolean isValidDocumentName(String name) {
        if (name == null || name.isEmpty() || ".".equals(name) || "..".equals(name)
                || name.contains("/") || name.contains("\\")) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isISOControl(c)) return false;
        }
        return true;
    }

    private void showRenameDialog(DocumentFile doc) {
        if (!doc.canWrite()) {
            Toast.makeText(this, "This folder does not allow renaming", Toast.LENGTH_LONG).show();
            return;
        }
        final String oldName = doc.getName() == null ? "" : doc.getName();
        final EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setText(oldName);
        int dot = oldName.lastIndexOf('.');
        field.setSelection(0, dot > 0 && !doc.isDirectory() ? dot : oldName.length());
        LinearLayout holder = new LinearLayout(this);
        holder.setPadding(dp(20), dp(8), dp(20), 0);
        holder.addView(field, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this)
                .setTitle("Rename " + (doc.isDirectory() ? "folder" : "PDF"))
                .setView(holder)
                .setNegativeButton("Cancel", (dialog, which) -> {})
                .setPositiveButton("Rename", (dialog, which) -> {
                    String name = field.getText().toString().trim();
                    if (!isValidDocumentName(name)) {
                        Toast.makeText(this, "Enter a valid filename without control characters or path separators",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!doc.isDirectory() && oldName.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")
                            && !name.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) name += ".pdf";
                    // Avoid unnecessary provider mutations, especially for
                    // read-only cloud-backed documents with stale write flags.
                    if (oldName.equals(name)) {
                        Toast.makeText(this, "Filename unchanged", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try {
                        if (!doc.renameTo(name)) Toast.makeText(this, "Rename was refused by storage provider", Toast.LENGTH_LONG).show();
                        else Toast.makeText(this, "Renamed", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Rename failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    refresh();
                }).show();
    }

    @Override protected void onDestroy() {
        cancelPendingRename();
        searchHandler.removeCallbacks(delayedSearch);
        scanGeneration++;
        pdfScan.shutdownNow();
        super.onDestroy();
    }

    private void pickPdf(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/pdf");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent,PICK_PDF);
    }

    private void pickFolder(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent,PICK_FOLDER);
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK_PDF&&result==RESULT_OK&&data!=null&&data.getData()!=null){
            Uri pdf=data.getData();
            try{
                int flags=data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION;
                if(flags!=0)getContentResolver().takePersistableUriPermission(pdf,flags);
            }catch(SecurityException ignored){}
            Intent read=new Intent(this,PdfActivity.class);
            read.setData(pdf);
            read.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(read);
        }
        if(request==PICK_FOLDER&&result==RESULT_OK&&data!=null){
            Uri uri=data.getData();
            // Some document providers grant read-only access. Persist only
            // granted modes and continue with the live grant if persistence
            // is unsupported; listing must not require write permission.
            int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if ((flags & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
                Toast.makeText(this, "Folder read access was not granted", Toast.LENGTH_LONG).show();
                return;
            }
            boolean persisted = false;
            try {
                getContentResolver().takePersistableUriPermission(uri, flags);
                persisted = true;
            } catch (SecurityException | IllegalArgumentException unsupported) {
                // The current activity can still use the transient URI grant.
            }
            try {
                DocumentFile selected = DocumentFile.fromTreeUri(this, uri);
                if (selected == null) throw new IllegalArgumentException("Unsupported folder URI");
                rootFolder = selected;
                currentFolder = selected;
                if (persisted) getPreferences(MODE_PRIVATE).edit()
                        .putString("tree", uri.toString()).apply();
                else getPreferences(MODE_PRIVATE).edit().remove("tree").apply();
                refresh();
                if (!persisted) Toast.makeText(this,
                        "Folder access is temporary; choose it again after reopening the app",
                        Toast.LENGTH_LONG).show();
            } catch (RuntimeException e) {
                Toast.makeText(this, "Folder access failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void goUp(){
        if(currentFolder==null||rootFolder==null||currentFolder.getUri().equals(rootFolder.getUri()))return;
        DocumentFile parent=currentFolder.getParentFile();
        if(parent!=null){currentFolder=parent;refresh();}
    }

    /**
     * Device-wide listing is scoped to a folder granted by Android's document
     * picker. No storage-wide permission or hidden file-system access is used.
     * All provider enumeration runs off the UI thread, with stale results
     * discarded if the user changes folder or search while scanning.
     */
    private void refresh(){
        if (list == null) return;
        viewModeButton.setText(flatMode ? "PDFs: All subfolders" : "PDFs: This folder");
        sortButton.setText(new String[]{"Sort: Name", "Sort: Newest", "Sort: Largest"}[
                Math.max(0, Math.min(2, sortMode))]);
        searchHandler.removeCallbacks(delayedSearch);
        final int generation = ++scanGeneration;
        visible.clear();
        labels.clear();
        adapter.notifyDataSetChanged();
        if (currentFolder == null) {
            location.setText("Choose a PDF folder to list accessible files");
            return;
        }
        final DocumentFile selected = currentFolder;
        final boolean recursive = flatMode;
        final int ordering = sortMode;
        final String query = search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        scanning = true;
        location.setText("Scanning PDFs in " + safeName(selected) + "…");
        try {
            pdfScan.execute(() -> {
            final ArrayList<DocumentFile> found = new ArrayList<>();
            final ArrayList<String> display = new ArrayList<>();
            final java.util.HashSet<String> visited = new java.util.HashSet<>();
            boolean truncated = false;
            int inaccessibleFolders = 0;
            int scannedFolders = 0;
            String error = null;
            try {
                java.util.ArrayDeque<ScanFolder> pending = new java.util.ArrayDeque<>();
                pending.add(new ScanFolder(selected, 0));
                while (!pending.isEmpty() && found.size() < MAX_SCAN_ITEMS
                        && generation == scanGeneration && !Thread.currentThread().isInterrupted()) {
                    ScanFolder current = pending.removeFirst();
                    if (current.depth > MAX_SCAN_DEPTH) { truncated = true; continue; }
                    if (!visited.add(current.folder.getUri().toString())) continue;
                    if (++scannedFolders > MAX_SCAN_FOLDERS) { truncated = true; break; }
                    DocumentFile[] entries;
                    try {
                        entries = current.folder.listFiles();
                        if (entries == null) {
                            inaccessibleFolders++;
                            continue;
                        }
                    } catch (RuntimeException denied) {
                        // A revoked or inaccessible subfolder should not hide
                        // readable PDFs already found elsewhere in the tree.
                        inaccessibleFolders++;
                        continue;
                    }
                    for (DocumentFile entry : entries) {
                        if (generation != scanGeneration || Thread.currentThread().isInterrupted()) break;
                        if (entry.isDirectory()) {
                            if (recursive) {
                                if (current.depth < MAX_SCAN_DEPTH &&
                                        pending.size() + scannedFolders < MAX_SCAN_FOLDERS)
                                    pending.addLast(new ScanFolder(entry, current.depth + 1));
                                else truncated = true;
                            } else if (matches(entry, query)) found.add(entry);
                        } else if (isPdf(entry) && matches(entry, query)) {
                            found.add(entry);
                        }
                        if (found.size() >= MAX_SCAN_ITEMS) {
                            truncated = true;
                            break;
                        }
                    }
                }
                found.sort((a, b) -> {
                    if (!recursive && a.isDirectory() != b.isDirectory())
                        return a.isDirectory() ? -1 : 1;
                    if (ordering == 1) {
                        int result = Long.compare(b.lastModified(), a.lastModified());
                        if (result != 0) return result;
                    } else if (ordering == 2) {
                        int result = Long.compare(b.length(), a.length());
                        if (result != 0) return result;
                    }
                    return safeName(a).compareToIgnoreCase(safeName(b));
                });
                for (DocumentFile item : found) {
                    display.add((item.isDirectory() ? "📁  " : "📄  ")
                            + safeName(item)
                            + (item.isDirectory() ? "/" : "   •   " + size(item.length())));
                }
            } catch (SecurityException | IllegalArgumentException failure) {
                error = failure.getMessage();
            } catch (RuntimeException failure) {
                error = failure.getMessage();
            }
            final boolean incomplete = truncated;
            final int inaccessibleCount = inaccessibleFolders;
            final String failureMessage = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || generation != scanGeneration) return;
                scanning = false;
                visible.clear();
                visible.addAll(found);
                labels.clear();
                labels.addAll(display);
                adapter.notifyDataSetChanged();
                String status = flatMode ? "All PDFs under " : "PDFs in ";
                status += safeName(selected) + " • " + found.size() + " entries";
                if (incomplete) status += " • scan limit reached";
                if (inaccessibleCount > 0) status += " • " + inaccessibleCount + " folders inaccessible";
                if (failureMessage != null) status += " • Some files unavailable";
                location.setText(status);
            });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // An activity being destroyed must not enqueue more provider work.
            scanning = false;
        }
    }

    private static final class ScanFolder {
        final DocumentFile folder;
        final int depth;
        ScanFolder(DocumentFile folder, int depth) {
            this.folder = folder;
            this.depth = depth;
        }
    }

    private static boolean isPdf(DocumentFile file) {
        String name = file.getName();
        return !file.isDirectory() && (("application/pdf".equalsIgnoreCase(file.getType()))
                || (name != null && name.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")));
    }

    private static boolean matches(DocumentFile file, String query) {
        return query.isEmpty() || safeName(file).toLowerCase(java.util.Locale.ROOT).contains(query);
    }

    private static String safeName(DocumentFile file) {
        String name = file.getName();
        return name == null || name.isEmpty() ? "Unnamed document" : name;
    }

    private String size(long n){
        if(n<1024)return n+" B";
        if(n<1024*1024)return String.format(java.util.Locale.US,"%.1f KB",n/1024d);
        return String.format(java.util.Locale.US,"%.1f MB",n/(1024d*1024d));
    }

    private void openDocument(DocumentFile doc) {
        String name = doc.getName() == null ? "document" : doc.getName();
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        try {
            // Some SAF providers expose valid PDFs without a .pdf filename.
            // Use the same MIME-aware detection as the PDF listing so tapping
            // an item always opens it in the in-app reader.
            boolean pdfDocument = isPdf(doc);
            if (pdfDocument || lower.endsWith(".mp4") ||
                    lower.endsWith(".mkv") || lower.endsWith(".webm") ||
                    lower.endsWith(".mov") || lower.endsWith(".m4v") ||
                    lower.endsWith(".mp3")) {
                // SAF content:// URIs already have a persistent read grant from
                // ACTION_OPEN_DOCUMENT_TREE; copying large files on the UI
                // thread used to make taps appear broken or freeze the app.
                Intent intent = pdfDocument
                        ? new Intent(this, PdfActivity.class)
                        : new Intent(this, PlayerActivity.class);
                intent.setData(doc.getUri());
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(intent);
            } else {
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(doc.getUri(),
                        getContentResolver().getType(doc.getUri()));
                view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(view, "Open document"));
            }
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open file: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onBackPressed(){
        if(currentFolder!=null&&rootFolder!=null&&!currentFolder.getUri().equals(rootFolder.getUri())){goUp();return;}
        super.onBackPressed();
    }
}