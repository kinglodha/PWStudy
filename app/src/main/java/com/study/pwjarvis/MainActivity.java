package com.study.pwjarvis;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * PWStudy home: PDF-first navigation, recent saved PDFs, useful offline tools,
 * and persistent arrangement preferences. All actions link to working screens.
 */
public class MainActivity extends Activity {
    private static final int PICK_READER_PDF = 6401;
    private static final int PICK_TOOLS_PDF = 6402;
    private static final int PICK_VIDEO = 6403;
    private static final int BACKGROUND = 0xFF090D16;
    private static final int CARD = 0xFF1C2838;
    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout toolsAnchor;
    private boolean toolsFromTab;

    private int dp(float n) {
        return (int) (n * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LauncherIcons.migrateLegacyLaunch(this, getIntent());
        PdfQuickAccess.shortcuts(this);
        toolsFromTab = state != null && state.getBoolean("tools_screen", false);
    }

    @Override protected void onResume() {
        super.onResume();
        // Re-render preferences after returning from Settings or Customize Home.
        renderCurrent();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        LauncherIcons.migrateLegacyLaunch(this, intent);
        if(intent.getBooleanExtra("go_home",false)){toolsFromTab=false;renderHome();}
    }

    private void renderCurrent() { if (toolsFromTab) renderTools(); else renderHome(); }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("tools_screen", toolsFromTab);
        super.onSaveInstanceState(state);
    }

    @Override public void onBackPressed() {
        if (toolsFromTab) { toolsFromTab=false; renderHome(); } else super.onBackPressed();
    }

    private void renderHome() {
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackgroundColor(BACKGROUND);
        TweakControls.fitSafeArea(this, frame);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(17), dp(16), dp(17), dp(30));
        scroll.addView(content);
        frame.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        addHeader(content);
        addHero(content);
        if (HomePreferences.get(this, HomePreferences.RECENT, true)) addRecentPdfs(content);
        if (HomePreferences.get(this, HomePreferences.TOOLS, true))
            addCard(content, "⊞  Study tools", "Open the dedicated tools screen", false, this::showTools);
        addBottomNavigation(frame);

        setContentView(frame);
        AppAppearance.applyHomeBackground(this, content);

    }

    private void showTools() {
        toolsFromTab = true;
        renderTools();
    }

    private void renderTools() {
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackgroundColor(BACKGROUND);
        TweakControls.fitSafeArea(this, frame);
        ScrollView toolScroll = new ScrollView(this);
        toolScroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(12), dp(16), dp(18));
        TextView heading = text("‹   Study tools", 24, true, Color.WHITE);
        heading.setPadding(dp(8),dp(10),0,dp(10));
        heading.setContentDescription("Back to home");
        heading.setOnClickListener(v -> { toolsFromTab=false; renderHome(); });
        body.addView(heading);
        toolScroll.addView(body);
        frame.addView(toolScroll, new LinearLayout.LayoutParams(-1,0,1));
        AppAppearance.applyHomeBackground(this, body);
        addMoreTools(body);
        addBottomNavigation(frame);
        setContentView(frame);
    }

    private void addHeader(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView title = text("TWEAK", 26, true, Color.WHITE);
        row.addView(title, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView customize = text("⚙", 26, false, Color.WHITE);
        customize.setContentDescription("Customize Home");
        customize.setGravity(Gravity.CENTER);
        row.addView(customize, new LinearLayout.LayoutParams(dp(52), dp(52)));
        customize.setOnClickListener(v -> open(HomeCustomizationActivity.class));
        TextView settings = text("⋮", 27, true, Color.WHITE);
        settings.setContentDescription("Settings");
        settings.setGravity(Gravity.CENTER);
        row.addView(settings, new LinearLayout.LayoutParams(dp(40), dp(52)));
        settings.setOnClickListener(v -> open(SettingsActivity.class));
        parent.addView(row);
        TextView description = text("Your PDFs, lectures and study tools in one place", 13, false, 0xFFAFBDD1);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(-1, -2);
        dp.bottomMargin = dp(15);
        parent.addView(description, dp);
    }

    private void addHero(LinearLayout parent) {
        boolean telegram = HomePreferences.get(this, HomePreferences.TELEGRAM, true);
        boolean library = HomePreferences.get(this, HomePreferences.LIBRARY, true);
        addSection(parent, "STUDY SPACE", "Quick access to what you use most");
        addCard(parent, "📑  PDFs", "Browse, select, merge or use PDF tools", true,
                () -> open(PdfManagerActivity.class));
        addCard(parent, "＋  Open PDF", "Pick a PDF and start reading instantly", false,
                () -> choosePdf(PICK_READER_PDF));
        addCard(parent, "📁  File manager", "Browse internal storage and all documents", false,
                () -> open(FileManagerActivity.class));
        if (telegram) addCard(parent, "✈  Telegram channels", "Your study channels in Tweak", false,
                () -> open(TelegramViewerActivity.class));
        if (library) addCard(parent, "▣  Offline library", "Your saved videos and PDFs", false,
                () -> open(LibraryActivity.class));
    }

    private final java.util.concurrent.ExecutorService recentIo = java.util.concurrent.Executors.newSingleThreadExecutor();
    private int recentGeneration;

    private void addRecentPdfs(LinearLayout parent) {
        int maximum = HomePreferences.recentCount(this);
        if (maximum == 0) return;
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(text("RECENT PDF FILES", 16, true, Color.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        TextView switcher = text("", 14, true, Color.WHITE);
        switcher.setGravity(Gravity.CENTER);
        switcher.setBackground(TweakControls.surface(this, CARD, 0xFF334760, 12));
        switcher.setTextColor(ink(Color.WHITE, CARD));
        heading.addView(switcher, new LinearLayout.LayoutParams(dp(80), dp(44)));
        parent.addView(heading);
        TextView hint = text("Continue from your last reading page", 12, false, 0xFF9AACC4);
        hint.setPadding(0, 0, 0, dp(10));
        parent.addView(hint);
        LinearLayout shelf = new LinearLayout(this);
        shelf.setOrientation(LinearLayout.VERTICAL);
        parent.addView(shelf);
        ArrayList<PdfIndex.Item> files = new ArrayList<>();
        java.util.Set<String> history = new java.util.HashSet<>();
        boolean grid = HomePreferences.get(this, HomePreferences.RECENT_GRID, false);
        updateRecentSwitch(switcher, grid);
        switcher.setOnClickListener(v -> {
            boolean next = !HomePreferences.get(this, HomePreferences.RECENT_GRID, false);
            HomePreferences.set(this, HomePreferences.RECENT_GRID, next);
            updateRecentSwitch(switcher, next);
            if (!files.isEmpty()) renderShelf(shelf, files, history, next);
        });
        final int ticket = ++recentGeneration;
        recentIo.execute(() -> {
            ArrayList<PdfIndex.Item> loaded = new ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (String id : PdfRecentHistory.ids(this)) {
                if (loaded.size() >= maximum) break;
                if (!seen.add(PdfCovers.uri(id).toString())) continue;
                loaded.add(recentItem(id, PdfRecentHistory.name(this, id)));
            }
            int count = loaded.size();
            if (count < maximum) {
                for (File file : recentPdfs()) {
                    if (loaded.size() >= maximum) break;
                    if (seen.add(Uri.fromFile(file).toString()))
                        loaded.add(recentItem(file.getAbsolutePath(), file.getName()));
                }
            }
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || ticket != recentGeneration || toolsFromTab) return;
                files.addAll(loaded);
                for (int i = 0; i < count; i++) history.add(files.get(i).id);
                renderShelf(shelf, files, history, HomePreferences.get(this, HomePreferences.RECENT_GRID, false));
            });
        });
    }

    private PdfIndex.Item recentItem(String id, String name) {
        long bytes = 0, modified = 0;
        try {
            if (id.startsWith("/")) {
                File file = new File(id);
                bytes = file.length();
                modified = file.lastModified();
            } else {
                modified = PdfRecentHistory.time(this, id);
            }
        } catch (RuntimeException ignored) { }
        return new PdfIndex.Item(id, name, null, false, bytes, modified);
    }

    private void updateRecentSwitch(TextView button, boolean grid) {
        button.setText(grid ? "☷  List" : "⊞  Grid");
        button.setContentDescription(grid ? "Show recent PDFs in a list" : "Show recent PDFs in a grid");
    }

    private void renderShelf(LinearLayout shelf, List<PdfIndex.Item> files,
                             java.util.Set<String> history, boolean grid) {
        shelf.removeAllViews();
        if (files.isEmpty()) {
            addCard(shelf, "No saved PDFs yet", "Open a PDF to continue reading here", false,
                    () -> open(PdfManagerActivity.class));
            return;
        }
        int columns = grid ? (getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2) : 1;
        for (int i = 0; i < files.size(); i += columns) {
            LinearLayout row = new LinearLayout(this);
            row.setBaselineAligned(false);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = dp(9);
            shelf.addView(row, params);
            for (int j = 0; j < columns; j++) {
                LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -1, 1);
                if (j > 0) slot.leftMargin = dp(8);
                if (i + j >= files.size()) { row.addView(new View(this), slot); continue; }
                PdfIndex.Item item = files.get(i + j);
                String id = item.id;
                int page = PdfReaderSettings.lastPage(this, id) + 1;
                String detail = history.contains(id) ? "Page " + Math.max(1, page) : "Saved PDF";
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(grid ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setPadding(dp(8), dp(8), dp(4), dp(8));
                card.setBackground(TweakControls.surface(this, CARD, 0xFF334760, 14));
                android.widget.ImageView cover = new android.widget.ImageView(this);
                cover.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                cover.setImageResource(android.R.drawable.ic_menu_agenda);
                cover.setBackground(TweakControls.surface(this, 0xFF101929, Color.TRANSPARENT, 6));
                card.addView(cover, new LinearLayout.LayoutParams(grid ? -1 : dp(54), dp(grid ? 152 : 72)));
                PdfCovers.bind(cover, id, item.modified, item.size);
                LinearLayout info = new LinearLayout(this);
                info.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout words = new LinearLayout(this);
                words.setOrientation(LinearLayout.VERTICAL);
                words.setPadding(dp(grid ? 2 : 10), dp(grid ? 6 : 0), 0, 0);
                TextView name = text(item.name, grid ? 13 : 15, true, Color.WHITE);
                name.setMaxLines(2);
                name.setTextColor(ink(Color.WHITE, CARD));
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                words.addView(name);
                TextView status = text(detail, 12, false, 0xFFB8CEE9);
                status.setTextColor(ink(0xFFB8CEE9, CARD));
                words.addView(status);
                info.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
                TextView menu = text("⋮", 23, true, Color.WHITE);
                menu.setGravity(Gravity.CENTER);
                menu.setTextColor(ink(Color.WHITE, CARD));
                menu.setContentDescription("Options for " + item.name);
                menu.setOnClickListener(v -> recentOptions(item, history.contains(id)));
                info.addView(menu, new LinearLayout.LayoutParams(dp(40), dp(48)));
                card.addView(info, new LinearLayout.LayoutParams(grid ? -1 : 0, -2, grid ? 0 : 1));
                card.setOnClickListener(v -> {
                    Intent intent = new Intent(this, PdfActivity.class);
                    if (id.startsWith("/")) intent.putExtra("file_path", id);
                    else intent.setData(Uri.parse(id)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    openRecentPdf(intent, id);
                });
                card.setOnLongClickListener(v -> { selectRecent(item, false); return true; });
                row.addView(card, slot);
            }
        }
    }

    private void recentOptions(PdfIndex.Item item, boolean history) {
        String[] options = history
                ? new String[]{"Select for merge", "PDF tools", "Remove from Recent"}
                : new String[]{"Select for merge", "PDF tools"};
        new android.app.AlertDialog.Builder(this).setTitle(item.name).setItems(options, (d, n) -> {
            if (n < 2) selectRecent(item, n == 1);
            else { PdfRecentHistory.forget(this, item.id); renderHome(); }
        }).setNegativeButton("Cancel", null).show();
    }

    private void selectRecent(PdfIndex.Item item, boolean tools) {
        startActivity(new Intent(this, PdfManagerActivity.class)
                .putExtra("select_id", item.id).putExtra("select_name", item.name)
                .putExtra("open_tools", tools));
    }

    private void openRecentPdf(Intent intent, String id) {
        final int ticket = ++recentGeneration;
        recentIo.execute(() -> {
            try (ParcelFileDescriptor ignored = PdfCovers.open(this, id)) {
                runOnUiThread(() -> {
                    if (ticket != recentGeneration || isFinishing() || isDestroyed() || toolsFromTab) return;
                    try { startActivity(intent); }
                    catch (RuntimeException unavailable) { recentUnavailable(); }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (ticket == recentGeneration && !isDestroyed() && !isFinishing()) recentUnavailable();
                });
            }
        });
    }

    private void recentUnavailable() {
        Toast.makeText(this, "PDF unavailable. Open it again from your device.", Toast.LENGTH_LONG).show();
    }

    @Override protected void onDestroy() {
        recentGeneration++;
        recentIo.shutdownNow();
        super.onDestroy();
    }

    private List<File> recentPdfs() {
        List<File> recent = new ArrayList<>();
        File storage = getExternalFilesDir(null);
        if (storage == null) return recent;
        File base = new File(storage, "PWStudy");
        for (String folder : Arrays.asList("Physics", "Chemistry", "Biology", "Documents", "Videos")) {
            File[] files = new File(base, folder).listFiles();
            if (files == null) continue;
            for (File file : files) {
                if (file.isFile() && file.getName().toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                    recent.add(file);
                }
            }
        }
        java.util.Collections.sort(recent, (first, second) -> Long.compare(second.lastModified(), first.lastModified()));
        return recent;
    }

    private void addMoreTools(LinearLayout parent) {
        addSection(parent, "MORE TOOLS", "Reader, organizing and customization shortcuts");
        toolsAnchor = new LinearLayout(this);
        toolsAnchor.setOrientation(LinearLayout.VERTICAL);
        parent.addView(toolsAnchor);
        boolean grid = HomePreferences.get(this, HomePreferences.GRID, true);
        String[][] features = {
                {"⌕  Search PDF", "Find text inside a PDF"},
                {"★  Bookmarks & notes", "Save notes and return to pages"},
                {"▤  Extract pages", "Make a new PDF from selected pages"},
                {"⇄  Merge PDFs", "Combine files into a new PDF"},
                {"☷  PDF toolbar", "Reorder, hide and style reader controls"},
                {"◐  Reader settings", "Zoom, page fitting, theme and navigation"},
                {"🎨  Appearance", "Background image and accent colours"},
                {"⊞  Customize Home", "Change home cards, layout and shortcuts"},
                {"📂  Device PDFs", "Browse PDFs in phone folders"},
                {"▶  Video library", "Access saved lecture videos"},
                {"PDF organizer", "Offline filename review and duplicate audit"},
                {"Study planner", "Tasks, deadlines and revision checklist"},
                {"Flashcards", "Offline question-answer decks and spaced review"},
                {"Focus timer", "Focus sessions, breaks and local study history"},
                {"Offline OCR", "Open a scanned PDF to recognize English or Hindi text"},
                {"PDF folders", "Manage saved device folders and cover views"},
                {"📁  File manager", "Browse all file types and folders"}
        };
        Runnable[] actions = new Runnable[] {
                () -> choosePdf(PICK_TOOLS_PDF), () -> choosePdf(PICK_TOOLS_PDF),
                () -> choosePdf(PICK_TOOLS_PDF), () -> startActivity(new Intent(this, PdfManagerActivity.class).putExtra("select_pdfs", true)),
                () -> open(PdfToolbarEditorActivity.class), this::openReaderSettings,
                () -> open(CustomizationActivity.class), () -> open(HomeCustomizationActivity.class),
                () -> open(DeviceDocumentsActivity.class), () -> open(LibraryActivity.class),
                () -> open(PdfOrganizerActivity.class),
                () -> open(StudyPlannerActivity.class), () -> open(FlashcardsActivity.class),
                () -> open(FocusTimerActivity.class),
                () -> choosePdf(PICK_READER_PDF), () -> open(PdfManagerActivity.class),
                () -> open(FileManagerActivity.class)
        };
        if (features.length != actions.length) { parent.addView(text("Tool configuration unavailable",14,false,Color.WHITE)); return; }
        if (!grid) {
            for (int i = 0; i < features.length; i++) {
                addCard(toolsAnchor, features[i][0], features[i][1], false, actions[i]);
            }
        } else {
            for (int i = 0; i < features.length; i += 2) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
                rowParams.bottomMargin = dp(8);
                toolsAnchor.addView(row, rowParams);
                addGridCard(row, features[i][0], features[i][1], actions[i], false);
                if (i + 1 < features.length)
                    addGridCard(row, features[i + 1][0], features[i + 1][1], actions[i + 1], true);
            }
        }
        TextView hint = text("Search, notes and extraction open after choosing a PDF. For Merge, select PDFs or folders and review their order.", 12,
                false, 0xFF9EADC2);
        hint.setPadding(dp(6), dp(8), dp(6), dp(12));
        toolsAnchor.addView(hint);
    }

    private void addGridCard(LinearLayout parent, String title, String detail, Runnable action, boolean second) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (second) params.leftMargin = dp(8);
        LinearLayout card = card(title, detail, false, action);
        card.setMinimumHeight(dp(HomePreferences.get(this, HomePreferences.COMPACT, false) ? 83 : 110));
        parent.addView(card, params);
    }

    private void addCard(LinearLayout parent, String title, String detail, boolean prominent, Runnable action) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(9);
        parent.addView(card(title, detail, prominent, action), params);
    }

    private LinearLayout card(String title, String detail, boolean prominent, Runnable action) {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(Gravity.CENTER_VERTICAL);
        boolean compact = HomePreferences.get(this, HomePreferences.COMPACT, false);
        wrapper.setPadding(dp(14), dp(compact ? 10 : 14), dp(13), dp(compact ? 10 : 14));
        int accent = AppAppearance.accentColor(this);
        int fill = prominent ? accent : CARD;
        int edge = AdvancedColours.readableText(accent) == Color.WHITE ? Color.BLACK : Color.WHITE;
        int end = prominent ? androidx.core.graphics.ColorUtils.blendARGB(accent, edge, .18f) : 0xFF152132;
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{fill, end});
        background.setCornerRadius(dp(16));
        background.setStroke(dp(1), prominent ? accent : 0xFF334760);
        wrapper.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x337faeff),background,null));
        TextView name = text(title, compact ? 15 : 16, true, Color.WHITE);
        name.setTextColor(ink(Color.WHITE, fill));
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        wrapper.addView(name);
        if (HomePreferences.get(this, HomePreferences.DETAILS, true) && detail != null) {
            TextView subtitle = text(detail, 12, false, 0xFFD0D8E5);
            subtitle.setTextColor(ink(0xFFD0D8E5, fill));
            subtitle.setPadding(0, dp(4), 0, 0);
            subtitle.setMaxLines(3);
            wrapper.addView(subtitle);
        }
        wrapper.setContentDescription(title + ". " + detail);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);
        wrapper.setOnClickListener(v -> action.run());
        return wrapper;
    }

    private void addSection(LinearLayout parent, String label, String detail) {
        TextView heading = text(label, 16, true, Color.WHITE);
        LinearLayout.LayoutParams header = new LinearLayout.LayoutParams(-1, -2);
        header.topMargin = dp(12);
        parent.addView(heading, header);
        TextView secondary = text(detail, 12, false, 0xFF9AACC4);
        LinearLayout.LayoutParams sub = new LinearLayout.LayoutParams(-1, -2);
        sub.bottomMargin = dp(10);
        parent.addView(secondary, sub);
    }

    private int ink(int normal, int fill) {
        int chosen = AppAppearance.hasTextColour(this) ? AppAppearance.textColor(this) : normal;
        return AppAppearance.readableOn(chosen, fill);
    }

    private TextView text(String content, int size, boolean bold, int colour) {
        TextView label = new TextView(this);
        label.setText(content);
        label.setTextSize(size);
        label.setTextColor(ink(colour, AppAppearance.homeBackground(this)));
        label.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    private void addBottomNavigation(LinearLayout parent) {
        LinearLayout navigation = new LinearLayout(this);
        navigation.setOrientation(LinearLayout.HORIZONTAL);
        navigation.setBackgroundColor(0xFF1A202D);
        addTab(navigation, "⌂\nHome", () -> { toolsFromTab = false; renderHome(); });
        addTab(navigation, "▣\nPDFs", () -> open(PdfManagerActivity.class));
        addTab(navigation, "⊞\nTools", this::showTools);
        addTab(navigation, "▶\nVideo Player", this::chooseVideo);
        addTab(navigation, "⚙\nSettings", () -> open(SettingsActivity.class));
        parent.addView(navigation, new LinearLayout.LayoutParams(-1, dp(66)));
    }

    private void addTab(LinearLayout row, String title, Runnable action) {
        TextView tab = text(title, 12, false, Color.WHITE);
        tab.setGravity(Gravity.CENTER);
        tab.setContentDescription(title.replace("\n", " "));
        boolean active=toolsFromTab?title.endsWith("Tools"):title.endsWith("Home");
        int fill = active ? AppAppearance.accentColor(this) : 0xFF1A202D;
        tab.setTextColor(ink(Color.WHITE, fill));
        tab.setSelected(active);
        if (active) tab.setBackground(TweakControls.surface(this, fill, Color.TRANSPARENT, 14));
        row.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        tab.setOnClickListener(v -> action.run());
    }

    private void open(Class<?> screen) {
        try { startActivity(new Intent(this, screen)); }
        catch (RuntimeException e) { android.util.Log.e("TweakNavigation","Cannot open "+screen.getSimpleName(),e); Toast.makeText(this,"Unable to open this screen",Toast.LENGTH_LONG).show(); }
    }

    private void openReaderSettings() {
        startActivity(new Intent(this, SettingsActivity.class).putExtra("section", "pdf"));
    }

    private void chooseVideo() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.setType("video/*");
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(pick, PICK_VIDEO); }
        catch (RuntimeException e) {
            Toast.makeText(this, "No video file picker available", Toast.LENGTH_LONG).show();
        }
    }

    private void choosePdf(int request) {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.setType("application/pdf");
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(pick, request); }
        catch (Exception e) { Toast.makeText(this, "No PDF file picker available", Toast.LENGTH_LONG).show(); }
    }

    @Override @SuppressWarnings("deprecation")
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request != PICK_READER_PDF && request != PICK_TOOLS_PDF && request != PICK_VIDEO) return;
        Uri uri = data.getData();
        try {
            int grants = data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION;
            if (grants != 0) getContentResolver().takePersistableUriPermission(uri, grants);
        } catch (SecurityException ignored) {
            // The transient read grant still allows opening the selected document.
        }
        if (request == PICK_VIDEO) {
            Intent play = new Intent(this, PlayerActivity.class);
            play.setData(uri);
            play.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try { startActivity(play); }
            catch (RuntimeException e) {
                Toast.makeText(this, "Unable to open video player", Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (request == PICK_READER_PDF) {
            Intent read = new Intent(this, PdfActivity.class);
            read.setData(uri);
            read.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(read);
            return;
        }
        try (ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(uri, "r")) {
            if (fd == null) throw new IllegalStateException("Cannot read selected PDF");
            try (PdfRenderer renderer = new PdfRenderer(fd)) {
                int count = renderer.getPageCount();
                if (count == 0) throw new IllegalStateException("PDF contains no pages");
                Intent tools = new Intent(this, PdfStudyToolsActivity.class);
                tools.putExtra("document_id", uri.toString());
                tools.putExtra("page_index", 0);
                tools.putExtra("page_count", count);
                tools.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(tools);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Could not open PDF tools: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
