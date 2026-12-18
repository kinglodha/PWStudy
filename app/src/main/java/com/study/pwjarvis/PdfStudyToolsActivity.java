package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Local study tools. Search and speech work for PDFs that contain selectable text.
 * Notes/bookmarks stay in PWStudy; source PDFs are never overwritten.
 */
public class PdfStudyToolsActivity extends Activity {
    private PdfCopyPanel copies;
    private static final int EXPORT_DESTINATION = 810;
    private static final int MERGE_SOURCE = 811;
    private static final int MERGE_DESTINATION = 812;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private String documentId;
    private int currentPage;
    private int pageCount;
    private TextView status;
    private LinearLayout results;
    private Button bookmarkButton;
    private Uri secondDocument;
    private String selection;
    private final PdfTextReader textReader=new PdfTextReader(this);
    private volatile int searchVersion;
    private String lastQuery="";
    private int[] resultPages;
    private String[] resultText;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        copies=new PdfCopyPanel(this,io,state);
        documentId = getIntent().getStringExtra("document_id");
        currentPage = getIntent().getIntExtra("page_index", 0);
        pageCount = getIntent().getIntExtra("page_count", 0);
        if (documentId == null || pageCount <= 0) {
            Toast.makeText(this, "Open a PDF first", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (state != null) {
            selection = state.getString("selection");
            secondDocument = state.getParcelable("second");
        }
        PDFBoxResourceLoader.init(getApplicationContext());
        ScrollView scroller = new ScrollView(this);
        scroller.setFillViewport(true);
        scroller.setBackgroundColor(0xFF0C1423);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(32));
        scroller.addView(root);
        TextView header = text("‹  Advanced PDF Study Tools", 22, Color.WHITE, true);
        header.setOnClickListener(v -> finish());
        root.addView(header);
        TextView summary = text("Page " + (currentPage + 1) + " of " + pageCount
                + "  •  Offline document tools", 13, 0xFFB4C2D8, false);
        summary.setPadding(0, dp(8), 0, dp(16));
        root.addView(summary);
        status = text("Your original PDF is kept unchanged. Notes and bookmarks save inside PWStudy.", 13,
                0xFFB9C9DE, false);
        status.setPadding(dp(4), dp(10), dp(4), dp(14));
        root.addView(status);
        addSection(root, "READ & FIND");
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText query = new EditText(this);
        query.setHint("Find words in this PDF");
        query.setSingleLine(true);
        query.setTextColor(Color.WHITE);
        query.setHintTextColor(0xFF97A9C1);
        searchRow.addView(query, new LinearLayout.LayoutParams(0, dp(52), 1));
        Button find = button("Search");
        searchRow.addView(find);
        root.addView(searchRow);
        find.setOnClickListener(v -> searchPdf(query.getText().toString()));
        if(getIntent().getBooleanExtra("focus_query",false)) {
            query.requestFocus();
            getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        addButton(root, "Text reflow and selection", ()->readPage(false));
        addButton(root, "Read current page aloud", ()->readPage(true));
        addSection(root, "STUDY ORGANIZER");
        bookmarkButton = addButton(root, "", this::toggleBookmark);
        updateBookmarkLabel();
        addButton(root, "View saved bookmarks", this::openBookmarks);
        addButton(root, "Write / edit notes for this page", this::editNote);
        addSection(root, "EDIT A COPY");
        addButton(root,"Compress, flatten, watermark or protect",()->copies.show(documentId));
        if(android.os.Build.VERSION.SDK_INT>=29)
            addButton(root,"Save selected pages as PNG or JPG",()->copies.gallery(documentId,currentPage,pageCount));
        addButton(root, "Extract, reorder, rotate or omit pages", this::askPageRange);
        addButton(root, "Combine with another PDF (save a new file)", this::pickMergeSource);
        addSection(root, "SEARCH RESULTS");
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        root.addView(results);
        TextView hint = text("Searching selectable PDF text works offline. For scanned image-only PDFs, use Offline OCR in the PDF reader toolbar.", 12, 0xFF9FB1CA, false);
        hint.setPadding(0, dp(14), 0, 0);
        root.addView(hint);
        setContentView(scroller);
    }

    private TextView text(String content, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(content);
        t.setTextColor(color);
        t.setTextSize(size);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }
    private Button button(String title) {
        Button b = new Button(this);
        b.setText(title);
        b.setMinimumHeight(dp(48));
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(Color.WHITE);
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xFF1D3655);
        background.setCornerRadius(dp(11));
        b.setBackground(background);
        return b;
    }
    private Button addButton(LinearLayout row, String title, Runnable onClick) {
        Button b = button(title);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(7);
        row.addView(b, params);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }
    private void addSection(LinearLayout parent, String label) {
        TextView heading = text(label, 15, 0xFF81B9F5, true);
        heading.setPadding(0, dp(16), 0, dp(9));
        parent.addView(heading);
    }
    private void updateStatus(String message) {
        if (isFinishing() || isDestroyed()) return;
        runOnUiThread(() -> { if (!isFinishing() && status != null) status.setText(message); });
    }
    private void updateBookmarkLabel() {
        bookmarkButton.setText(PdfStudyStorage.isBookmarked(this, documentId, currentPage)
                ? "★ Remove bookmark from page " + (currentPage + 1)
                : "☆ Bookmark page " + (currentPage + 1));
    }
    private void toggleBookmark() {
        PdfStudyStorage.toggleBookmark(this, documentId, currentPage);
        updateBookmarkLabel();
        updateStatus("Bookmark updated for page " + (currentPage + 1) + ".");
    }
    private void openBookmarks() {
        List<Integer> pages = PdfStudyStorage.bookmarks(this, documentId);
        if (pages.isEmpty()) {
            updateStatus("No bookmarks yet. Bookmark a page first.");
            return;
        }
        String[] names = new String[pages.size()];
        for (int i = 0; i < pages.size(); i++) {
            int p = pages.get(i);
            String note = PdfStudyStorage.pageNote(this, documentId, p);
            names[i] = "Page " + (p + 1) + (note.isEmpty() ? "" : "  •  " + note.replace('\n', ' ').substring(0, Math.min(note.length(), 32)));
        }
        new AlertDialog.Builder(this).setTitle("Bookmarks")
                .setItems(names, (dialog, which) -> jumpToPage(pages.get(which)))
                .setNegativeButton("Close", null).show();
    }
    private void editNote() {
        EditText input = new EditText(this);
        input.setMinLines(4);
        input.setMaxLines(9);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setText(PdfStudyStorage.pageNote(this, documentId, currentPage));
        int pad = dp(14);
        input.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this).setTitle("Notes • page " + (currentPage + 1))
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Delete note", (d, w) -> {
                    PdfStudyStorage.saveNote(this, documentId, currentPage, "");
                    updateStatus("Note removed.");
                })
                .setPositiveButton("Save", (d, w) -> {
                    PdfStudyStorage.saveNote(this, documentId, currentPage, input.getText().toString());
                    updateStatus("Page note saved inside PWStudy.");
                }).show();
    }
    private void jumpToPage(int zeroBased) {
        setResult(RESULT_OK,new Intent().putExtra("go_to_page",zeroBased));
        finish();
    }
    private InputStream openDocument(String id) throws Exception {
        Uri parsed = Uri.parse(id);
        if ("content".equalsIgnoreCase(parsed.getScheme()))
            return getContentResolver().openInputStream(parsed);
        if ("file".equalsIgnoreCase(parsed.getScheme()))
            return new FileInputStream(new File(parsed.getPath()));
        return new FileInputStream(new File(id));
    }
    private void asyncRead(Runnable task) {
        io.execute(task);
    }
    private void searchPdf(String input) {
        final String query = input.trim();
        if (query.isEmpty()) {
            updateStatus("Enter text to search.");
            return;
        }
        if(query.length()>200) { updateStatus("Search up to 200 characters at a time.");return; }
        int version=++searchVersion;
        lastQuery=query; resultPages=null;
        results.removeAllViews();
        updateStatus("Searching document…");
        asyncRead(() -> {
            List<Integer> pages = new ArrayList<>();
            List<String> previews = new ArrayList<>();
            try (InputStream in = openDocument(documentId);
                 PDDocument pdf = PDDocument.load(in, MemoryUsageSetting.setupTempFileOnly())) {
                PDFTextStripper stripper = new PDFTextStripper();
                if(!pdf.getCurrentAccessPermission().canExtractContent()) throw new IOException("Text extraction is restricted");
                java.util.regex.Pattern needle=java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(query),
                        java.util.regex.Pattern.CASE_INSENSITIVE|java.util.regex.Pattern.UNICODE_CASE);
                for (int i = 0; i < pdf.getNumberOfPages(); i++) {
                    if (Thread.currentThread().isInterrupted() || version!=searchVersion) return;
                    stripper.setStartPage(i + 1);
                    stripper.setEndPage(i + 1);
                    String pageText = stripper.getText(pdf);
                    java.util.regex.Matcher matcher=needle.matcher(pageText);
                    while (matcher.find() && pages.size()<100) {
                        int where=matcher.start();
                        pages.add(i);
                        int start = Math.max(0, where - 37);
                        int end = Math.min(pageText.length(), where + query.length() + 52);
                        previews.add(pageText.substring(start, end).replace('\n', ' ').replace('\r', ' '));
                    }
                    if (i % 25 == 0) updateStatus("Searching page " + (i + 1) + " / " + pdf.getNumberOfPages());
                    if (pages.size() >= 100) break;
                }
                runOnUiThread(() -> { if(version==searchVersion) showSearchResults(pages, previews, query); });
            } catch (Exception | OutOfMemoryError e) {
                updateStatus("Search failed: " + e.getMessage());
            }
        });
    }
    private void showSearchResults(List<Integer> pages, List<String> previews, String query) {
        if (isFinishing() || isDestroyed()) return;
        results.removeAllViews();
        updateStatus(pages.isEmpty() ? "No matching selectable text for: " + query
                : pages.size() + " matches for: " + query
                + (pages.size() >= 100 ? " (first 100 shown)" : ""));
        resultPages=new int[pages.size()];
        resultText=previews.toArray(new String[0]);
        for(int i=0;i<pages.size();i++) {
            final int match=i;
            int target=pages.get(i);
            resultPages[i]=target;
            Button row=addButton(results,"",()->{
                setResult(RESULT_OK,new Intent().putExtra("go_to_page",target)
                        .putExtra("matches",resultPages).putExtra("snippets",resultText)
                        .putExtra("match_index",match).putExtra("query",lastQuery));
                finish();
            });
            row.setText(PdfTextReader.hits("Page "+(target+1)+" · "+previews.get(i),query));
        }
        if(!pages.isEmpty()) results.post(()->results.requestRectangleOnScreen(
                new android.graphics.Rect(0,0,results.getWidth(),dp(110)),true));
    }

    private void readPage(boolean speak) {
        updateStatus("Extracting page text…");
        asyncRead(()->{
            MemoryUsageSetting memory=MemoryUsageSetting.setupTempFileOnly().setTempDir(getCacheDir());
            try(InputStream in=openDocument(documentId);PDDocument pdf=PDDocument.load(in,memory)) {
                if(!pdf.getCurrentAccessPermission().canExtractContent()) throw new IOException("Text extraction is restricted");
                PDFTextStripper stripper=new PDFTextStripper();
                stripper.setStartPage(currentPage+1);
                stripper.setEndPage(currentPage+1);
                String text=stripper.getText(pdf).trim();
                runOnUiThread(()->{
                    updateStatus("Page "+(currentPage+1)+" · "+text.length()+" characters");
                    textReader.show(text,currentPage,lastQuery,speak);
                });
            } catch(Exception | OutOfMemoryError error) {
                updateStatus("Page text unavailable. Check access or try OCR.");
            }
        });
    }

    private void askPageRange() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText((currentPage + 1) + "-" + (currentPage + 1));
        input.setHint("1-10, 15, 22-30");
        input.selectAll();
        new AlertDialog.Builder(this).setTitle("Extract pages (1–" + pageCount + ")")
                .setMessage("List pages in the order you want. Leave pages out to remove them from the copy. For example, 3-1, 5@90, 7-9@180 reverses the first three and rotates the others clockwise. The original stays unchanged.")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Choose save location", (d, w) -> {
                    try {
                        String plan = input.getText().toString();
                        PdfPagePlan.parse(plan, pageCount);
                        selection = plan;
                        createDestination(EXPORT_DESTINATION, "TWEAK-pages.pdf");
                    } catch (IllegalArgumentException e) {
                        updateStatus("Use pages 1–" + pageCount + " and rotations 0, 90, 180 or 270.");
                    }
                }).show();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("selection", selection);
        out.putParcelable("second", secondDocument);
        if(copies!=null) copies.saveState(out);
        super.onSaveInstanceState(out);
    }
    private void pickMergeSource() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("application/pdf");
        startActivityForResult(pick, MERGE_SOURCE);
    }
    private void createDestination(int code, String filename) {
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.setType("application/pdf");
        save.putExtra(Intent.EXTRA_TITLE, filename);
        try { startActivityForResult(save, code); }
        catch (RuntimeException e) { updateStatus("No document picker available."); }
    }
    @Override @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if(copies.result(requestCode,resultCode,data)) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == MERGE_SOURCE) {
            secondDocument = uri;
            createDestination(MERGE_DESTINATION, "PWStudy-combined.pdf");
        } else if (requestCode == EXPORT_DESTINATION) {
            exportRange(uri);
        } else if (requestCode == MERGE_DESTINATION && secondDocument != null) {
            mergePdf(uri, secondDocument);
        }
    }
    private void exportRange(Uri destination) {
        final String requested = selection;
        updateStatus("Preparing a new PDF…");
        asyncRead(() -> {
            File temp = null;
            try {
                List<PdfPagePlan> plan = PdfPagePlan.parse(requested, pageCount);
                if (PdfMerge.identity(PdfCovers.uri(documentId)).equals(PdfMerge.identity(destination)))
                    throw new IOException("Select a new file");
                PdfMerge.checkSpace(this, PdfMerge.size(this, documentId, 0));
                temp = File.createTempFile("extract-", ".pdf", getCacheDir());
                MemoryUsageSetting memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(getCacheDir());
                try (InputStream stream = openDocument(documentId);
                     PDDocument source = PDDocument.load(stream, memory);
                     PDDocument copy = new PDDocument(memory)) {
                    if (!source.getCurrentAccessPermission().canAssembleDocument())
                        throw new IOException("This file restricts page assembly");
                    if (source.getNumberOfPages() != pageCount) throw new IOException("Reopen the changed PDF");
                    for (PdfPagePlan item : plan) {
                        if (Thread.currentThread().isInterrupted()) return;
                        PDPage original = source.getPage(item.index);
                        PDPage page = copy.importPage(original);
                        page.setResources(original.getResources());
                        page.setRotation((original.getRotation() + item.degrees) % 360);
                    }
                    copy.save(temp);
                }
                try (PDDocument check = PDDocument.load(temp, memory)) {
                    if (check.getNumberOfPages() != plan.size()) throw new IOException("Incomplete result");
                }
                PdfMerge.publish(this, temp, destination);
                updateStatus("Verified a new copy with " + plan.size() + " pages.");
            } catch (Exception | OutOfMemoryError failure) {
                updateStatus("Could not verify the copy. " + failure.getMessage());
            } finally { if (temp != null) temp.delete(); }
        });
    }

    private void mergePdf(Uri destination, Uri second) {
        updateStatus("Merging PDFs…");
        asyncRead(() -> {
            try {
                List<PdfIndex.Item> sources = new ArrayList<>();
                sources.add(new PdfIndex.Item(documentId, "First PDF", null, false, -1, 0));
                sources.add(new PdfIndex.Item(second.toString(), "Second PDF", null, false, -1, 0));
                PdfMerge.write(this, sources, destination);
                updateStatus("Verified a new combined PDF. Originals are unchanged.");
            } catch (Exception | OutOfMemoryError failure) {
                updateStatus("Could not verify the merged PDF. " + failure.getMessage());
            }
        });
    }
    @Override protected void onStop() { textReader.stop(); super.onStop(); }
    @Override protected void onDestroy() {
        io.shutdownNow();
        textReader.close();
        super.onDestroy();
    }
}
