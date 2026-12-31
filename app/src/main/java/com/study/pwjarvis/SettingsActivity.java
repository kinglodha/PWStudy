package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.EditText;
import android.text.TextWatcher;
import android.text.Editable;
import java.util.ArrayList;
import java.util.Locale;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import org.json.JSONObject;
import android.widget.Switch;
import android.widget.TextView;

/** App settings and reader settings, accessible from the home and PDF toolbar. */
public class SettingsActivity extends Activity {
    private final int background = Color.BLACK;
    private final int card = 0xFF141518;
    private static final int MUTED = 0xFFB9BDC5;
    private static final int BORDER = 0xFF303238;
    private static final int GOLD = 0xFFB79748;
    private static final int GOLD_BORDER = 0xFF55452C;
    private String section;
    private int selectedAccent() { try { return AppAppearance.accentColor(this); } catch (RuntimeException e) { return GOLD; } }
    private int safeAccent() { return AppAppearance.readableOn(selectedAccent(), background); }
    private TextView iconSummary;
    private android.widget.ImageView iconPreview;
    private final ArrayList<TextView> headings = new ArrayList<>();
    private final ArrayList<View> searchRows = new ArrayList<>();
    private static final int EXPORT_READER = 401, IMPORT_READER = 402, PICK_GALLERY_SHORTCUT = 403;
    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // External or restored intents can contain an incorrectly typed section extra.
        // Treat malformed navigation data as the dashboard, not an activity crash.
        try {
            section = getIntent() == null ? null : getIntent().getStringExtra("section");
        } catch (RuntimeException error) {
            android.util.Log.w("TweakSettings", "Invalid Settings section extra", error);
            section = null;
        }
        if (section == null || section.isEmpty() || !isKnownSection(section)) {
            if (section != null && !section.isEmpty()) {
                android.util.Log.w("TweakSettings", "Unknown Settings section; showing dashboard");
            }
            section = null;
            showDashboardSafely();
            return;
        }
        try { buildDetail(); } catch (RuntimeException e) {
            android.util.Log.e("TweakSettings", "Section failed: " + section, e);
            headings.clear(); searchRows.clear(); iconPreview = null; iconSummary = null;
            recoverAfterSectionFailure(e);
        }
    }

    private void recoverAfterSectionFailure(RuntimeException sectionError) {
        try {
            showSectionError(sectionError);
            return;
        } catch (RuntimeException recoveryError) {
            android.util.Log.e("TweakSettings", "Section error screen failed", recoveryError);
        }
        try {
            showDashboardSafely();
            return;
        } catch (RuntimeException dashboardError) {
            android.util.Log.e("TweakSettings", "Settings dashboard recovery failed", dashboardError);
        }
        try {
            // Keep construction and styling inside the final guard too: OEM UI
            // implementations can fail before setContentView is reached.
            TextView fallback = new TextView(this);
            fallback.setText("Settings could not load. Your saved preferences and files were not changed.");
            fallback.setTextColor(Color.WHITE);
            fallback.setBackgroundColor(background);
            fallback.setPadding(dp(20), dp(24), dp(20), dp(24));
            setContentView(fallback);
        } catch (RuntimeException fatalUiError) {
            android.util.Log.e("TweakSettings", "Minimal Settings recovery failed", fatalUiError);
            finish();
        }
    }

    private void showSectionError(RuntimeException error) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(20), dp(20), dp(20));
        panel.setBackgroundColor(background);
        panel.addView(title(sectionTitle(), 24, Color.WHITE));
        addText(panel, "This section could not initialize. Your saved preferences have not been reset.", 15, 0xFFADB8C8);
        addText(panel, "Diagnostic: " + error.getClass().getSimpleName(), 13, 0xFFADB8C8);
        Button retry = new Button(this); retry.setText("Retry"); retry.setOnClickListener(v -> recreate()); panel.addView(retry);
        Button back = new Button(this); back.setText("Back to settings");
        back.setOnClickListener(v -> returnToDashboard()); panel.addView(back);
        ScrollView scroll = new ScrollView(this); scroll.addView(panel); attachScreen(scroll);
    }

    private static boolean isKnownSection(String name) {
        return "appearance".equals(name) || "icon".equals(name)
                || "home".equals(name) || "pdf".equals(name)
                || "telegram".equals(name) || "storage".equals(name)
                || "backup".equals(name) || "video".equals(name);
    }

    private String sectionTitle() {
        if ("appearance".equals(section)) return "Appearance";
        if ("icon".equals(section)) return "App icon";
        if ("home".equals(section)) return "Home screen";
        if ("pdf".equals(section)) return "PDF viewer";
        if ("telegram".equals(section)) return "Telegram";
        if ("storage".equals(section)) return "Documents & storage";
        if ("backup".equals(section)) return "Backup & restore";
        if ("video".equals(section)) return "Video player";
        return "Settings";
    }

    private void attachScreen(View screen) {
        // Attach content before accessing the window inset controller.
        setContentView(screen);
        try {
            TweakControls.fitSafeArea(this, screen);
            androidx.core.view.ViewCompat.requestApplyInsets(screen);
        } catch (RuntimeException error) {
            android.util.Log.w("TweakSettings", "Window inset setup unavailable", error);
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(screen, null);
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), true);
        }
    }

    @Override public void onBackPressed() {
        // Keep Android's system Back consistent with the detail toolbar Back.
        // Dashboard Back retains the normal Activity exit behavior.
        if (section != null) {
            returnToDashboard();
        } else {
            super.onBackPressed();
        }
    }

    private void returnToDashboard() {
        // Detail screens may be launched directly from the reader or a notification.
        // Keep Back inside Settings instead of unexpectedly closing the activity.
        section = null;
        // Keep the launch intent in sync with the visible dashboard. Otherwise
        // rotation or process recreation can unexpectedly reopen the old section.
        if (getIntent() != null) getIntent().removeExtra("section");
        headings.clear();
        searchRows.clear();
        iconPreview = null;
        iconSummary = null;
        showDashboardSafely();
    }

    private void buildDetail() {
        headings.clear(); searchRows.clear(); iconPreview = null; iconSummary = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(background);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(14), dp(18), dp(32));
        scroll.addView(root);
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(background);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = new Button(this);
        back.setText("‹");
        back.setContentDescription("Go back");
        back.setAllCaps(false);
        back.setTextSize(26);
        back.setTextColor(Color.WHITE);
        back.setBackgroundColor(Color.TRANSPARENT);
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(52)));
        back.setOnClickListener(v -> returnToDashboard());
        TextView heading = title(sectionTitle(), 24, Color.WHITE);
        header.addView(heading, new LinearLayout.LayoutParams(0, dp(52), 1));
        screen.addView(header);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(16);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(0xFFADB8C8);
        search.setHint("Search settings…");
        search.setContentDescription("Search settings");
        search.setBackground(TweakControls.surface(this, card, BORDER, 16));
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        search.setMinHeight(dp(52));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, -2);
        searchParams.setMargins(dp(18), 0, dp(18), dp(6));
        screen.addView(search, searchParams);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        screen.setFocusableInTouchMode(true);
        screen.requestFocus();
        attachScreen(screen);
        if ("icon".equals(section)) {
            addHeading(root, "LAUNCHER ICON");
            iconPreview = new android.widget.ImageView(this);
            iconSummary = addIconChoice(root, "Change app icon", "app drawer launcher black hole minimal infinity",
                    iconPreview, this::chooseAppIcon);
            addText(root, "App drawer icons use packaged artwork. You can also create a separate home-screen shortcut using a photo.", 13, MUTED);
            addAction(root, "Create home shortcut from photo", "Choose one image without granting broad storage access", this::chooseGalleryShortcut);
        }
        if ("appearance".equals(section)) {
        addHeading(root, "THEMES & INTERFACE");
        addSwitch(root, "Light documents library", "Use light surfaces in Documents and its menus",
                safeBoolean("pdf_manager", "light_library", false),
                value -> getSharedPreferences("pdf_manager", MODE_PRIVATE).edit().putBoolean("light_library", value).apply());
        addAction(root, "Appearance & colours", "Colour wheel for text, accents and the Home background",
                () -> startActivity(new Intent(this, CustomizationActivity.class)));
        addAction(root, "120 named shades", "Choose and apply an accent colour directly",
                this::chooseNamedAccent);
        }
        if ("video".equals(section)) {
        addHeading(root, "VIDEO PLAYER");
        addText(root, "Playback resumes from the saved lecture position. These options change the existing player controls without resetting progress.", 13, MUTED);
        final float[] opacityValues = {.35f, .50f, .62f, .80f};
        float savedOpacity = safeFloat("tweak_player_controls_v1", "rotate_alpha", .62f);
        int opacityIndex = 2;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 0; i < opacityValues.length; i++) {
            float distance = Math.abs(savedOpacity - opacityValues[i]);
            if (distance < bestDistance) { bestDistance = distance; opacityIndex = i; }
        }
        addPicker(root, "Rotation button opacity",
                new String[]{"35% · Very transparent", "50% · Transparent", "62% · Balanced", "80% · More visible"},
                opacityIndex, which -> getSharedPreferences("tweak_player_controls_v1", MODE_PRIVATE)
                        .edit().putFloat("rotate_alpha", opacityValues[which]).apply());
        addAction(root, "Open saved videos", "Browse the offline video library and continue playback",
                () -> startActivity(new Intent(this, LibraryActivity.class)));
        }

        if ("telegram".equals(section)) {
        addHeading(root, "TELEGRAM");
        addSwitch(root, "Telegram AMOLED black mode", "Pure black native background and Telegram web theme (where supported)",
                safeBoolean("telegram_controls", "amoled", true),
                value -> getSharedPreferences("telegram_controls", MODE_PRIVATE).edit().putBoolean("amoled", value).apply());
        addPicker(root, "Telegram rotation button position", new String[]{"Bottom left", "Bottom right"},
                safeInt("telegram_controls", "rotation_position", 0),
                which -> getSharedPreferences("telegram_controls", MODE_PRIVATE).edit().putInt("rotation_position", which).apply());
        }
        if ("home".equals(section)) {
        addHeading(root, "HOME & STUDY");
        addAction(root, "Study presets", "Exam mode, Night owl and Battery saver reader defaults", this::showPresets);
        addAction(root, "Customize Home", "Show or hide cards, grid layout, recent PDFs and quick tools",
                () -> startActivity(new Intent(this, HomeCustomizationActivity.class)));
        }
        if ("storage".equals(section)) {
        addHeading(root, "FILES & STORAGE");
        addAction(root, "PDFs on this device", "Automatically discover shared storage PDFs",
                () -> startActivity(new Intent(this, PdfManagerActivity.class)));
        addAction(root, "Choose device folder", "Open the original device document browser",
                () -> startActivity(new Intent(this, DeviceDocumentsActivity.class)));
        addAction(root, "File manager", "Browse folders, open, rename, share and delete files",
                () -> startActivity(new Intent(this, FileManagerActivity.class)));
        addAction(root, "Offline library", "Manage saved PDFs and videos",
                () -> startActivity(new Intent(this, LibraryActivity.class)));

        }
        if ("pdf".equals(section)) {
        LinearLayout pdfSection = new LinearLayout(this);
        pdfSection.setOrientation(LinearLayout.VERTICAL);
        root.addView(pdfSection);
        addHeading(pdfSection, "PDF VIEWER");
        addSwitch(pdfSection, "Reading session timer", "Count active reading time in the reader toolbar",
                safeBoolean("pwstudy_pdf_settings", "session_timer", false),
                value -> getSharedPreferences("pwstudy_pdf_settings", MODE_PRIVATE).edit().putBoolean("session_timer", value).apply());
        addText(pdfSection, "In an open PDF, tap PDF Tools for offline search, bookmarks, notes, read-aloud, page extraction and merge.", 12, 0xFFADB8C8);
        addAction(pdfSection, "Open PDFs", "Pick a PDF to read and access its advanced tools",
                () -> startActivity(new Intent(this, DeviceDocumentsActivity.class)));
        addAction(pdfSection, "Customize every PDF button",
                "Drag to reorder; move between rows; change size, text, color or visibility",
                () -> startActivity(new Intent(this, PdfToolbarEditorActivity.class)));
        addText(pdfSection, "These preferences are saved and apply to PDFs opened from Telegram, the library or device.", 12, 0xFFADB8C8);

        addPicker(pdfSection, "Reading theme", new String[]{"Normal", "Sepia", "Night / inverted"},
                PdfReaderSettings.theme(this), which -> PdfReaderSettings.setTheme(this, which));
        addSwitch(pdfSection, "Fit page width", "Start pages at full screen width; pan vertically to read",
                PdfReaderSettings.fitWidth(this), value -> PdfReaderSettings.setFitWidth(this, value));
        addSwitch(pdfSection, "Remember last page", "Resume where you stopped reading a PDF",
                PdfReaderSettings.rememberPage(this), value -> PdfReaderSettings.setRememberPage(this, value));
        addSwitch(pdfSection, "Swipe to change pages", "Change page only when the PDF is not being panned",
                PdfReaderSettings.swipeNavigation(this), value -> PdfReaderSettings.setSwipeNavigation(this, value));
        addSwitch(pdfSection, "Tap edges to turn pages",
                "Tap the left quarter for the previous page or the right quarter for the next. Tap the middle to show or hide controls.",
                PdfReaderSettings.tapEdges(this), value -> PdfReaderSettings.setTapEdges(this, value));
        addSwitch(pdfSection, "Keep screen awake", "Prevent screen dimming while the viewer is open",
                PdfReaderSettings.keepAwake(this), value -> PdfReaderSettings.setKeepAwake(this, value));
        int delay = PdfReaderSettings.controlsDelay(this);
        addPicker(pdfSection, "Toolbar auto-hide",
                new String[]{"Never hide", "2 sec", "4 sec", "6 sec", "8 sec", "10 sec"},
                delay == 0 ? 0 : delay / 2,
                which -> PdfReaderSettings.setControlsDelay(this, which * 2));
        addAction(pdfSection, "Reset PDF preferences", "Restore original reading defaults", () ->
                new AlertDialog.Builder(this).setTitle("Reset PDF settings?")
                        .setMessage("Reader themes, controls and saved reading positions will be reset.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Reset", (dialog, which) ->
                                resetReaderSettingsSafely(true)).show());

        addAction(pdfSection, "Reset reader defaults (keep progress)", "Restore reader options without clearing saved pages",
                () -> new AlertDialog.Builder(this).setTitle("Reset reader defaults?")
                    .setMessage("Saved reading positions, files and toolbar layouts are kept.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Reset", (d, w) ->
                            resetReaderSettingsSafely(false)).show());
        }
        if ("backup".equals(section)) {
        addHeading(root, "BACKUP & RESTORE");
        addAction(root, "Export reader settings", "Save a local JSON backup of reading preferences", () -> chooseBackup(true));
        addAction(root, "Import reader settings", "Restore reader preferences from a JSON backup", () -> chooseBackup(false));
        addText(root, "Reader backups do not contain PDFs, account data, saved pages or toolbar layouts.", 12, 0xFFADB8C8);
        }
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                String query = normalizeSearchText(value.toString());
                String[] tokens = query.isEmpty() ? new String[0] : query.split(" ");
                for (View row : searchRows) {
                    String terms = normalizeSearchText(String.valueOf(row.getTag()));
                    boolean matches = true;
                    for (String token : tokens) if (!terms.contains(token)) { matches = false; break; }
                    row.setVisibility(matches ? View.VISIBLE : View.GONE);
                }
                scroll.scrollTo(0, 0);
            }
            public void afterTextChanged(Editable value) {}
        });
        screen.requestFocus();
    }
    private boolean safeBoolean(String store, String key, boolean fallback) {
        try {
            return getSharedPreferences(store, MODE_PRIVATE).getBoolean(key, fallback);
        } catch (RuntimeException error) {
            // Preferences are optional; a damaged or inaccessible store must not
            // prevent Settings from opening or hide the remaining controls.
            android.util.Log.w("TweakSettings", "Unable to read boolean setting: " + key, error);
            return fallback;
        }
    }
    private int safeInt(String store, String key, int fallback) {
        try {
            return getSharedPreferences(store, MODE_PRIVATE).getInt(key, fallback);
        } catch (RuntimeException error) {
            android.util.Log.w("TweakSettings", "Unable to read numeric setting: " + key, error);
            return fallback;
        }
    }
    private float safeFloat(String store, String key, float fallback) {
        try {
            float value = getSharedPreferences(store, MODE_PRIVATE).getFloat(key, fallback);
            return !Float.isNaN(value) && !Float.isInfinite(value)
                    ? Math.max(0f, Math.min(1f, value)) : fallback;
        } catch (RuntimeException error) {
            android.util.Log.w("TweakSettings", "Unable to read decimal setting: " + key, error);
            return fallback;
        }
    }
    private void openSection(String name) {
        startActivity(new Intent(this, SettingsActivity.class).putExtra("section", name));
    }
    private void showDashboardSafely() {
        try {
            showDashboard();
            return;
        } catch (RuntimeException dashboardError) {
            android.util.Log.e("TweakSettings", "Dashboard initialization failed", dashboardError);
        }
        try {
            LinearLayout fallback = new LinearLayout(this);
            fallback.setOrientation(LinearLayout.VERTICAL);
            fallback.setPadding(dp(16), dp(24), dp(16), dp(16));
            fallback.setBackgroundColor(background);
            TextView heading = title("TWEAK settings — safe mode", 22, Color.WHITE);
            fallback.addView(heading);
            String[] names = {"App icon", "Themes & interface", "Home", "PDF viewer",
                    "Telegram", "Documents & storage", "Backup & restore", "Back"};
            Runnable[] actions = {() -> openSection("icon"), () -> openSection("appearance"),
                    () -> openSection("home"), () -> openSection("pdf"), () -> openSection("telegram"),
                    () -> openSection("storage"), () -> openSection("backup"), this::finish};
            for (int i = 0; i < names.length; i++) {
                final Runnable action = actions[i];
                Button button = new Button(this);
                button.setAllCaps(false);
                button.setText(names[i]);
                button.setOnClickListener(v -> {
                    try { action.run(); }
                    catch (RuntimeException error) { notifyUser("This option could not open"); }
                });
                fallback.addView(button);
            }
            ScrollView scroll = new ScrollView(this);
            scroll.addView(fallback);
            // Keep system bars accessible in both the normal and recovery screens.
            attachScreen(scroll);
            return;
        } catch (RuntimeException fallbackError) {
            android.util.Log.e("TweakSettings", "Settings safe-mode dashboard failed", fallbackError);
        }
        try {
            TextView minimal = new TextView(this);
            minimal.setText("Settings could not load. Your saved preferences and files were not changed.");
            minimal.setTextColor(Color.WHITE);
            minimal.setBackgroundColor(background);
            minimal.setPadding(dp(20), dp(24), dp(20), dp(24));
            setContentView(minimal);
        } catch (RuntimeException fatalUiError) {
            android.util.Log.e("TweakSettings", "Minimal Settings recovery failed", fatalUiError);
            finish();
        }
    }
    private void showDashboard() {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(background);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(6), dp(16), dp(4));
        TextView back = title("‹", 30, Color.WHITE);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Back");
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(56)));
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.addView(title("Settings", 26, Color.WHITE));
        TextView subtitle = new TextView(this);
        subtitle.setText("TWEAK • Make it yours");
        subtitle.setTextSize(12);
        subtitle.setTextColor(MUTED);
        heading.addView(subtitle);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        screen.addView(header);
        LinearLayout searchArea = new LinearLayout(this);
        searchArea.setOrientation(LinearLayout.VERTICAL);
        searchArea.setPadding(dp(16),dp(8),dp(16),dp(8));
        screen.addView(searchArea);
        LinearLayout searchBox = new LinearLayout(this);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackground(TweakControls.surface(this,card,BORDER,18));
        TextView magnifier = title("⌕",24,safeAccent());
        magnifier.setGravity(Gravity.CENTER);
        searchBox.addView(magnifier,new LinearLayout.LayoutParams(dp(44),dp(52)));
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Search TWEAK settings");
        search.setContentDescription("Search TWEAK settings");
        search.setTextSize(15);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(MUTED);
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(0,dp(8),0,dp(8));
        searchBox.addView(search,new LinearLayout.LayoutParams(0,dp(52),1));
        TextView clear = title("×",24,MUTED);
        clear.setGravity(Gravity.CENTER);
        clear.setContentDescription("Clear search");
        clear.setFocusable(true);
        clear.setOnClickListener(v -> search.setText(""));
        searchBox.addView(clear,new LinearLayout.LayoutParams(dp(48),dp(52)));
        clear.setVisibility(View.GONE);
        searchArea.addView(searchBox,new LinearLayout.LayoutParams(-1,-2));
        android.widget.CheckBox deep = new android.widget.CheckBox(this);
        deep.setText("Deep search");
        deep.setTextColor(MUTED);
        deep.setChecked(true);
        deep.setButtonTintList(android.content.res.ColorStateList.valueOf(safeAccent()));
        searchArea.addView(deep);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16),0,dp(16),dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(body);
        screen.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.VERTICAL);
        body.addView(cards);
        final ArrayList<View> items = new ArrayList<>();
        final ArrayList<View> groups = new ArrayList<>();
        dashboardHeading(cards, groups, "Personalization");
        dashboardCard(cards,items,"◈","App icon","Choose the main launcher icon for TWEAK","app icon launcher black hole infinity",()->openSection("icon"));
        dashboardCard(cards,items,"▧","Themes & interface","Colours, text, background and app appearance","120 named shades accent colour wheel",()->openSection("appearance"));
        dashboardHeading(cards, groups, "Study tools");
        dashboardCard(cards,items,"⌂","Home","Customize your dashboard and study presets","recent pdf cards grid exam mode",()->openSection("home"));
        dashboardCard(cards,items,"▤","PDF viewer","Reading theme, page gestures, toolbar and reading progress","fit page width remember last page swipe tap edges to turn pages keep awake reset reader",()->openSection("pdf"));
        dashboardCard(cards,items,"▷","Video player","Playback controls, rotation shortcut and saved videos","offline videos playback rotation opacity",()->openSection("video"));
        dashboardCard(cards,items,"➤","Telegram","AMOLED black mode and rotation controls","telegram rotation landscape",()->openSection("telegram"));
        dashboardHeading(cards, groups, "Storage and maintenance");
        dashboardCard(cards,items,"▣","File manager","Browse, search, rename and share files","folders documents download internal storage",()->startActivity(new Intent(this,FileManagerActivity.class)));
        dashboardCard(cards,items,"▣","Documents & storage","Browse device files and offline library","file manager folders downloads pdf",()->openSection("storage"));
        dashboardCard(cards,items,"☁","Backup & restore","Export and import reader preferences","json backup restore export import",()->openSection("backup"));
        dashboardCard(cards,items,"⟳","Updates & about","Installed version · "+version(),"version build update",this::showAbout);
        TextView empty = title("No matching settings",16,MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(16),dp(40),dp(16),dp(40));
        body.addView(empty);
        empty.setVisibility(View.GONE);
        Runnable apply = () -> {
            String q = normalizeSearchText(search.getText().toString());
            clear.setVisibility(search.length() == 0 ? View.GONE : View.VISIBLE);
            for (View group : groups) group.setVisibility(q.isEmpty() ? View.VISIBLE : View.GONE);
            int matches = 0;
            for (View item : items) {
                String[] terms = (String[]) item.getTag();
                String haystack = normalizeSearchText(terms[0]+(deep.isChecked()?" "+terms[1]:""));
                boolean match = true;
                for (String token : q.split("\\s+")) if (!haystack.contains(token)) { match=false; break; }
                item.setVisibility(match?View.VISIBLE:View.GONE);
                if (match) matches++;
            }
            empty.setVisibility(matches == 0 ? View.VISIBLE : View.GONE);
            scroll.scrollTo(0,0);
        };
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int n,int f){}
            public void onTextChanged(CharSequence s,int a,int b,int n){apply.run();}
            public void afterTextChanged(Editable e){}
        });
        deep.setOnCheckedChangeListener((v,on)->apply.run());
        screen.setFocusableInTouchMode(true);
        attachScreen(screen);
        screen.requestFocus();
    }
    /** Normalize punctuation and spacing so equivalent Settings queries match consistently. */
    private static String normalizeSearchText(String value) {
        if (value == null || value.isEmpty()) return "";
        return value.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim()
                .replaceAll("\\s+", " ");
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(),0).versionName; } catch (Exception e) { return "Unknown"; }
    }
    private void showAbout() {
        TweakUpdate.show(this);
    }
    private void dashboardHeading(LinearLayout parent, ArrayList<View> groups, String name) {
        TextView label = title(name, 13, safeAccent());
        label.setPadding(dp(12), dp(24), dp(12), dp(6));
        parent.addView(label); groups.add(label);
    }
    private void dashboardCard(LinearLayout parent, ArrayList<View> items, String symbol, String name, String detail, String keywords, Runnable action) {
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(dp(12),dp(10),dp(12),dp(10));
        row.setMinimumHeight(dp(72));
        row.setBackground(TweakControls.surface(this,card,BORDER,16));
        row.setForeground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22FFFFFF),null,TweakControls.surface(this,Color.WHITE,Color.TRANSPARENT,16)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2);params.topMargin=dp(5);parent.addView(row,params);
        TextView icon = title(symbol,22,safeAccent()); icon.setGravity(Gravity.CENTER);
        icon.setBackground(TweakControls.surface(this,0xFF22252A,Color.TRANSPARENT,12));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(42),dp(42));ip.rightMargin=dp(12);row.addView(icon,ip);
        LinearLayout labels = new LinearLayout(this);labels.setOrientation(1);row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        labels.addView(title(name,16,Color.WHITE));
        TextView desc = new TextView(this);desc.setText(detail);desc.setTextSize(13);desc.setTextColor(0xFFBDBEC2);labels.addView(desc);
        TextView arrow = title("›", 24, 0xFFADB8C8); arrow.setPadding(dp(10),0,0,0); row.addView(arrow);
        row.setTag(new String[]{name+" "+detail,keywords});items.add(row);
        row.setContentDescription(name+", "+detail);row.setFocusable(true);row.setOnClickListener(v->{try{action.run();}catch(RuntimeException e){android.util.Log.e("TweakSettings",name,e);notifyUser("Unable to open "+name);}});
    }
    private TextView title(String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }
    private void addText(LinearLayout parent, String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(dp(5), dp(4), dp(5), dp(12));
        parent.addView(t);
    }
    private void addHeading(LinearLayout parent, String text) {
        TextView t = title(text, 13, safeAccent());
        headings.add(t);
        t.setPadding(dp(5), dp(18), 0, dp(8));
        parent.addView(t);
    }
    private LinearLayout row(LinearLayout parent) {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.HORIZONTAL);
        result.setGravity(Gravity.CENTER_VERTICAL);
        result.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(card);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1),BORDER);
        result.setMinimumHeight(dp(60));
        result.setBackground(bg);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(5);
        parent.addView(result, p);
        searchRows.add(result);
        return result;
    }
    private LinearLayout textColumn(LinearLayout row, String heading, String explanation) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        TextView name = title(heading, 15, Color.WHITE);
        column.addView(name);
        if (explanation != null) {
            TextView details = new TextView(this);
            details.setText(explanation);
            details.setTextSize(12);
            details.setTextColor(0xFFADB8C8);
            details.setPadding(0, dp(4), 0, 0);
            column.addView(details);
        }
        row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        return column;
    }
    private void addAction(LinearLayout parent, String heading, String detail, Runnable action) {
        LinearLayout r = row(parent);
        r.setTag(heading + " " + detail);
        textColumn(r, heading, detail);
        TextView chevron = title("›", 26, 0xFF91AACE);
        chevron.setPadding(dp(12), 0, 0, 0);
        r.addView(chevron);
        r.setOnClickListener(v -> { try { action.run(); } catch (RuntimeException e) { android.util.Log.e("TweakSettings", "Cannot open " + heading, e); notifyUser("Unable to open this option."); } });
        r.setContentDescription(heading + ", " + detail);
        r.setFocusable(true);
    }
    private interface OnToggle { void change(boolean v); }
    private void addSwitch(LinearLayout parent, String heading, String detail, boolean current, OnToggle action) {
        LinearLayout r = row(parent);
        r.setTag(heading + " " + detail);
        textColumn(r, heading, detail);
        Switch s = new Switch(this);
        s.setChecked(current);
        s.setMinHeight(dp(48));
        s.setContentDescription(heading);
        // A failed preference write should not close Settings or leave a false
        // visual indication that the change was saved.
        final boolean[] rollingBack = {false};
        s.setOnCheckedChangeListener((button, checked) -> {
            if (rollingBack[0]) return;
            try {
                action.change(checked);
            } catch (RuntimeException error) {
                android.util.Log.e("TweakSettings", "Unable to save " + heading, error);
                rollingBack[0] = true;
                try { s.setChecked(!checked); }
                finally { rollingBack[0] = false; }
                notifyUser("Could not save this setting");
            }
        });
        r.addView(s);
        r.setOnClickListener(v -> s.setChecked(!s.isChecked()));
    }
    private interface OnChoice { void choose(int position); }
    private static String pickerSearchTerms(String heading) {
        if ("Reading theme".equals(heading)) return " dark mode night eye comfort";
        if ("Toolbar auto-hide".equals(heading)) return " toolbar timeout hide";
        if ("Rotation button opacity".equals(heading)) return " transparency alpha";
        if ("Telegram rotation button position".equals(heading)) return " landscape rotate placement";
        return "";
    }

    private void addPicker(LinearLayout parent, String heading, String[] choices, int selected, OnChoice action) {
        // An empty or unavailable option source must not index choices[0] while
        // Settings is being assembled. Keep the rest of the screen usable.
        if (parent == null) return;
        if (choices == null || choices.length == 0 || action == null) {
            android.util.Log.w("TweakSettings", "Picker unavailable: " + heading);
            addText(parent, (heading == null || heading.isEmpty() ? "Setting" : heading)
                    + " is unavailable.", 13, MUTED);
            return;
        }
        LinearLayout r = row(parent);
        r.setTag(heading + " " + android.text.TextUtils.join(" ", choices)
            + pickerSearchTerms(heading));
        LinearLayout column = textColumn(r, heading, null);
        final int[] current = {Math.max(0, Math.min(selected, choices.length - 1))};
        TextView active = title(choices[current[0]], 14, 0xFFE2E8F0);
        active.setPadding(0, dp(5), 0, 0);
        column.addView(active);
        TextView chevron = title("⌄", 24, 0xFF8E9BAE);
        chevron.setPadding(dp(12), 0, dp(4), 0);
        r.addView(chevron);
        r.setContentDescription(heading + ": " + choices[current[0]]);
        r.setOnClickListener(v -> {
            try {
                new AlertDialog.Builder(this).setTitle(heading)
                    .setSingleChoiceItems(choices, current[0], (dialog, position) -> {
                        // Some OEM dialog implementations can report an invalid index.
                        // Never pass it to the preference writer or index the labels.
                        if (position < 0 || position >= choices.length) {
                            android.util.Log.w("TweakSettings", "Invalid picker index for " + heading + ": " + position);
                            notifyUser("This option is unavailable. Please choose another.");
                            return;
                        }
                        try {
                            // Do not show an unsaved value if a preference write fails.
                            action.choose(position);
                            current[0] = position;
                            active.setText(choices[position]);
                            r.setContentDescription(heading + ": " + choices[position]);
                            dialog.dismiss();
                        } catch (RuntimeException error) {
                            android.util.Log.e("TweakSettings", "Unable to save " + heading, error);
                            dialog.dismiss();
                            notifyUser("Could not save this setting");
                        }
                    }).setNegativeButton("Cancel", null).show();
            } catch (RuntimeException error) {
                android.util.Log.e("TweakSettings", "Unable to open picker: " + heading, error);
                notifyUser("Could not open this setting. Please try again.");
            }
        });
    }

    private TextView addIconChoice(LinearLayout parent, String heading, String keywords,
                                   android.widget.ImageView image, Runnable choose) {
        LinearLayout item = row(parent);
        item.setTag(heading + " " + keywords);
        if (image != null) {
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(38), dp(38));
            size.rightMargin = dp(12);
            item.addView(image, size);
        }
        TextView status = title("", 13, 0xFFBDC9D9);
        textColumn(item, heading, null).addView(status);
        item.addView(title("›", 26, 0xFF91AACE));
        item.setFocusable(true);
        item.setOnClickListener(v -> {
            try {
                choose.run();
            } catch (RuntimeException e) {
                android.util.Log.e("TweakSettings", heading, e);
                notifyUser("Unable to open the icon chooser.");
            }
        });
        return status;
    }

    @Override protected void onResume() {
        super.onResume();
        if (iconSummary != null && iconPreview != null) try { refreshIcon(); } catch (RuntimeException e) { android.util.Log.e("TweakSettings", "Icon preview failed", e); if (iconSummary != null) iconSummary.setText("Tap to change app icon"); }
        for (TextView heading : headings) heading.setTextColor(safeAccent());
    }

    private void refreshIcon() {
        String current = LauncherIcons.current(this);
        String name = LauncherIcons.ORIGINAL.equals(current) ? "Black hole"
                : LauncherIcons.MINIMAL.equals(current) ? "Minimal infinity" : "Previously selected icon";
        iconSummary.setText("App drawer · " + name);
        try {
            iconPreview.setImageDrawable(getPackageManager().getActivityIcon(
                    new android.content.ComponentName(this, current)));
        } catch (android.content.pm.PackageManager.NameNotFoundException unavailable) {
            iconPreview.setImageDrawable(null);
        }
    }

    private void chooseAppIcon() {
        // PackageManager queries can fail on OEM launchers or during package updates.
        // Keep Settings usable and let the user retry rather than crashing the screen.
        final String current;
        try {
            current = LauncherIcons.current(this);
        } catch (RuntimeException error) {
            android.util.Log.w("TweakSettings", "Unable to read current launcher icon", error);
            notifyUser("Could not load launcher icons. Please try again.");
            return;
        }
        int checked = LauncherIcons.ORIGINAL.equals(current) ? 0
                : LauncherIcons.MINIMAL.equals(current) ? 1 : -1;
        // Some OEM themes can throw while constructing or showing a dialog.
        // An icon preference must never make the whole Settings screen unusable.
        try {
            new AlertDialog.Builder(this).setTitle("Change app icon")
                    .setSingleChoiceItems(new String[]{"Black hole", "Minimal infinity"}, checked,
                            (dialog, index) -> {
                                if (index != 0 && index != 1) {
                                    android.util.Log.w("TweakSettings", "Invalid launcher icon index: " + index);
                                    notifyUser("This launcher icon is unavailable. Please choose another.");
                                    return;
                                }
                                dialog.dismiss();
                                changeLauncher(index == 0 ? LauncherIcons.ORIGINAL : LauncherIcons.MINIMAL);
                            })
                    .setNegativeButton("Cancel", null).show();
        } catch (RuntimeException dialogError) {
            android.util.Log.e("TweakSettings", "Unable to display launcher icon chooser", dialogError);
            notifyUser("Could not open the icon chooser. Please try again.");
        }
    }

    private void chooseGalleryShortcut() {
        // Prefer Android's system Photo Picker on Android 13+; it grants access
        // only to the selected image and does not require broad media permissions.
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            Intent photoPicker = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
            photoPicker.setType("image/*");
            photoPicker.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, 1);
            photoPicker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivityForResult(photoPicker, PICK_GALLERY_SHORTCUT);
                return;
            } catch (android.content.ActivityNotFoundException unavailable) {
                android.util.Log.i("TweakSettings", "System Photo Picker unavailable; using document picker");
            } catch (RuntimeException error) {
                android.util.Log.w("TweakSettings", "System Photo Picker failed; trying document picker", error);
            }
        }

        // SAF remains the compatibility path for older Android versions and
        // devices where the platform Photo Picker cannot be launched.
        Intent documentPicker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        documentPicker.addCategory(Intent.CATEGORY_OPENABLE);
        documentPicker.setType("image/*");
        documentPicker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(documentPicker, PICK_GALLERY_SHORTCUT);
        } catch (RuntimeException error) {
            android.util.Log.w("TweakSettings", "Gallery image picker unavailable", error);
            notifyUser("Could not open the image picker. Please try again.");
        }
    }

    private android.graphics.Bitmap readShortcutBitmap(android.net.Uri uri) throws java.io.IOException {
        android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new java.io.IOException("Image provider returned no stream");
            android.graphics.BitmapFactory.decodeStream(input, null, bounds);
        }
        long pixels = (long) bounds.outWidth * (long) bounds.outHeight;
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                || bounds.outWidth > 32768 || bounds.outHeight > 32768
                || pixels > 100000000L) {
            throw new java.io.IOException("Unsupported or oversized image");
        }
        int sample = 1;
        while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) {
            sample *= 2;
        }
        android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new java.io.IOException("Image provider returned no stream");
            android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(input, null, options);
            if (bitmap == null) throw new java.io.IOException("Unsupported image format");
            return bitmap;
        }
    }

    private void createGalleryShortcut(Intent data) {
        final android.net.Uri uri;
        try {
            android.net.Uri selected = data.getData();
            android.content.ClipData clips = data.getClipData();
            if (clips != null && clips.getItemCount() > 1) {
                notifyUser("Select only one image.");
                return;
            }
            if (selected != null && clips != null && clips.getItemCount() == 1
                    && clips.getItemAt(0) != null && clips.getItemAt(0).getUri() != null
                    && !selected.equals(clips.getItemAt(0).getUri())) {
                notifyUser("The image picker returned conflicting selections.");
                return;
            }
            if (selected == null && clips != null && clips.getItemCount() == 1
                    && clips.getItemAt(0) != null) selected = clips.getItemAt(0).getUri();
            uri = selected;
        } catch (RuntimeException error) {
            android.util.Log.w("TweakSettings", "Invalid gallery image result", error);
            notifyUser("The selected image could not be read.");
            return;
        }
        if (uri == null || !"content".equalsIgnoreCase(uri.getScheme()) || !isLocalPickerUri(uri)) {
            notifyUser("Choose one image from a local gallery or document provider.");
            return;
        }
        try {
            if (!androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
                notifyUser("This launcher does not support pinned home-screen shortcuts.");
                return;
            }
        } catch (RuntimeException launcherError) {
            android.util.Log.w("TweakSettings", "Unable to query launcher shortcut support", launcherError);
            notifyUser("Could not check home-screen shortcut support. Your app icon and files were not changed.");
            return;
        }
        final android.graphics.Bitmap bitmap;
        try {
            bitmap = readShortcutBitmap(uri);
        } catch (java.io.IOException unreadable) {
            // Providers can revoke access or fail while opening/decoding a selected URI.
            // Treat that as a recoverable picker error, not an Activity crash.
            android.util.Log.w("TweakSettings", "Gallery shortcut image could not be read", unreadable);
            notifyUser("The selected image could not be read. Choose another image.");
            return;
        } catch (RuntimeException providerFailure) {
            // OEM and document providers may throw SecurityException,
            // IllegalArgumentException or an unchecked failure while opening a URI.
            // A selected-image failure must never take down Settings.
            android.util.Log.w("TweakSettings", "Gallery shortcut provider failed", providerFailure);
            notifyUser("The image provider could not read this image. Choose another image.");
            return;
        } catch (OutOfMemoryError exhausted) {
            // A provider can change the image between bounds and pixel decoding,
            // or an OEM decoder can exceed its estimate. Never crash Settings.
            android.util.Log.e("TweakSettings", "Gallery shortcut image exceeded available memory", exhausted);
            notifyUser("This image is too large to use as a shortcut. Choose a smaller image.");
            return;
        }
        try {
            androidx.core.content.pm.ShortcutInfoCompat shortcut =
                new androidx.core.content.pm.ShortcutInfoCompat.Builder(this, "tweak-gallery-home-shortcut")
                    .setShortLabel("TWEAK")
                    .setLongLabel("Open TWEAK")
                    .setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(bitmap))
                    .setIntent(new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    .build();
            if (androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(this, shortcut, null)) {
                notifyUser("Shortcut request sent. Confirm it on your launcher if prompted.");
            } else {
                notifyUser("The launcher did not accept the shortcut request.");
            }
        } catch (Exception error) {
            android.util.Log.e("TweakSettings", "Could not create gallery shortcut", error);
            notifyUser("Could not create this shortcut. Your app icon and files were not changed.");
        } catch (OutOfMemoryError exhausted) {
            android.util.Log.e("TweakSettings", "Gallery shortcut request exceeded available memory", exhausted);
            notifyUser("Not enough memory to create this shortcut. Close other apps and try again.");
        } finally {
            // ShortcutManagerCompat has synchronously marshalled the shortcut request.
            // Release the decoded image on both accepted and rejected requests.
            if (!bitmap.isRecycled()) bitmap.recycle();
        }
    }

    private void changeLauncher(String alias) {
        try {
            LauncherIcons.select(this, alias);
            // The launcher change is already committed. A failed Settings refresh
            // must not be reported as a failed icon change.
            try {
                refreshIcon();
            } catch (RuntimeException refreshError) {
                android.util.Log.w("TweakSettings", "Launcher changed but Settings icon refresh failed", refreshError);
                notifyUser("App icon saved. Reopen Settings if the preview has not refreshed.");
                return;
            }
            notifyUser("App icon saved. Your launcher may take a moment to refresh.");
        } catch (RuntimeException error) {
            android.util.Log.e("TweakSettings", "Changing launcher icon " + alias, error);
            notifyUser("Could not change the app drawer icon. Try again.");
        }
    }

    private void chooseNamedAccent() {
        final NamedPalette palette;
        try {
            palette = new NamedPalette(this);
        } catch (RuntimeException unavailable) {
            notifyUser("Named shades unavailable. Use the colour wheel in Appearance & colours.");
            return;
        }
        // A broken OEM dialog implementation must not crash the entire Settings screen.
        try {
            new AlertDialog.Builder(this).setTitle("120 named shades")
                .setSingleChoiceItems(palette.names, palette.indexOf(selectedAccent()), (dialog, index) -> {
                    if (index < 0 || index >= palette.colours.length) {
                        android.util.Log.w("TweakSettings", "Invalid named-shade selection: " + index);
                        notifyUser("This shade is unavailable. Please choose another.");
                        return;
                    }
                    try {
                        AppAppearance.setAccentColor(this, palette.colours[index]);
                    } catch (RuntimeException error) {
                        android.util.Log.e("TweakSettings", "Unable to save named accent", error);
                        notifyUser("Could not save this shade. Please try again.");
                        return;
                    }
                    dialog.dismiss();
                    try {
                        recreate();
                    } catch (RuntimeException error) {
                        android.util.Log.e("TweakSettings", "Unable to refresh after shade change", error);
                        notifyUser("Shade saved. Reopen Settings to refresh its appearance.");
                    }
                }).setNegativeButton("Cancel", null).show();
        } catch (RuntimeException error) {
            android.util.Log.e("TweakSettings", "Named-shade picker could not open", error);
            notifyUser("Could not open named shades. Try the colour wheel in Appearance.");
        }
    }

    private void showPresets() {
        final String[] names = {"Exam mode", "Night owl", "Battery saver"};
        final String[] details = {
            "Normal theme, fit width, remember page, swipe navigation, keep awake, controls stay visible.",
            "Night/inverted theme, fit width, remember page, swipe navigation, normal screen timeout, 4 sec toolbar.",
            "Night/inverted theme, fit width, remember page, swipe navigation, normal screen timeout, 2 sec toolbar."
        };
        try {
            new AlertDialog.Builder(this).setTitle("Reader presets").setItems(names, (d, index) -> {
                if (index < 0 || index >= names.length) {
                    android.util.Log.w("TweakSettings", "Invalid reader preset index: " + index);
                    notifyUser("This reader preset is unavailable.");
                    return;
                }
                try {
                    new AlertDialog.Builder(this).setTitle("Apply " + names[index] + "?")
                        .setMessage(details[index] + "\n\nYour files, home layout and saved reading positions remain untouched. Battery savings depend on your display and device.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Apply", (dialog, which) -> {
                            try {
                                PdfReaderSettings.applyDefaults(this, index == 0 ? 0 : 2, true, true, true,
                                    index == 0, index == 0 ? 0 : index == 1 ? 4 : 2);
                            } catch (RuntimeException error) {
                                android.util.Log.e("TweakSettings", "Reader preset could not be applied", error);
                                notifyUser("Could not apply this reader preset. Your documents were not changed.");
                                return;
                            }
                            try {
                                recreate();
                            } catch (RuntimeException error) {
                                android.util.Log.e("TweakSettings", "Reader preset refresh failed", error);
                                notifyUser("Preset saved. Reopen Settings to refresh.");
                            }
                        }).show();
                } catch (RuntimeException dialogError) {
                    android.util.Log.e("TweakSettings", "Reader preset confirmation unavailable", dialogError);
                    notifyUser("Could not open the reader preset confirmation.");
                }
            }).setNegativeButton("Cancel", null).show();
        } catch (RuntimeException dialogError) {
            android.util.Log.e("TweakSettings", "Reader preset chooser unavailable", dialogError);
            notifyUser("Could not open reader presets. Please try again.");
        }
    }

    private void chooseBackup(boolean export) {
        Intent intent = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(export ? "application/json" : "*/*");
        if (export) intent.putExtra(Intent.EXTRA_TITLE, "tweak-reader-settings.json");
        try { startActivityForResult(intent, export ? EXPORT_READER : IMPORT_READER); }
        catch (RuntimeException e) {
            // OEM document providers may throw SecurityException or other runtime
            // failures while launching. Keep Settings usable if no picker works.
            android.util.Log.w("TweakSettings", "Document picker unavailable", e);
            notifyUser("Document picker unavailable.");
        }
    }

    private void resetReaderSettingsSafely(boolean clearReadingProgress) {
        try {
            if (clearReadingProgress) {
                PdfReaderSettings.reset(this);
            } else {
                PdfReaderSettings.resetDefaults(this);
            }
        } catch (RuntimeException error) {
            android.util.Log.e("TweakSettings", "Could not reset reader settings", error);
            notifyUser("Could not reset reader settings. Please try again.");
            return;
        }
        try {
            recreate();
        } catch (RuntimeException error) {
            android.util.Log.e("TweakSettings", "Could not refresh after reader reset", error);
            notifyUser("Reader settings saved. Reopen Settings to refresh.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == TweakUpdate.PICK) {
            // APK metadata inspection runs on a worker thread. If dispatch itself
            // is rejected (for example by a constrained OEM process), keep Settings
            // alive and report that the check did not start.
            try {
                TweakUpdate.inspect(this, data);
            } catch (RuntimeException dispatchFailure) {
                android.util.Log.e("TweakSettings", "Could not start APK inspection", dispatchFailure);
                notifyUser("Could not start APK inspection. Settings is still available.");
            }
            return;
        }
        if (request == PICK_GALLERY_SHORTCUT) { createGalleryShortcut(data); return; }
        // Backup providers can return malformed parcelables on some Android builds.
        // Resolve the URI once and keep the Settings screen alive on failure.
        if (request != EXPORT_READER && request != IMPORT_READER) return;
        final android.net.Uri backupUri;
        try {
            android.net.Uri selected = data.getData();
            // Reject ambiguous multi-file results even when getData() is populated.
            android.content.ClipData clips = data.getClipData();
            if (clips != null && clips.getItemCount() > 1) {
                notifyUser("Select only one backup document.");
                return;
            }
            // Do not accept conflicting single-item URIs from an OEM picker.
            if (selected != null && clips != null && clips.getItemCount() == 1
                    && clips.getItemAt(0) != null && clips.getItemAt(0).getUri() != null
                    && !selected.equals(clips.getItemAt(0).getUri())) {
                notifyUser("Select only one backup document.");
                return;
            }
            // Some document providers return the selected URI only in ClipData.
            if (selected == null && clips != null && clips.getItemCount() == 1
                    && clips.getItemAt(0) != null) {
                selected = clips.getItemAt(0).getUri();
            }
            backupUri = selected;
        }
        catch (RuntimeException error) {
            android.util.Log.w("TweakSettings", "Invalid backup document result", error);
            notifyUser("The document picker returned an unreadable file.");
            return;
        }
        if (backupUri == null) { notifyUser("No backup document selected."); return; }
        // Backup import/export uses the Storage Access Framework: accept only
        // provider-issued content URIs, never direct file paths for writes.
        if (!"content".equalsIgnoreCase(backupUri.getScheme())
                || !isLocalPickerUri(backupUri)) {
            notifyUser("Choose a local backup document.");
            return;
        }
        if (request == EXPORT_READER) {
            // Serialize before opening in truncate mode: a failed export must not
            // destroy an existing backup selected in the document picker.
            final byte[] payload;
            try {
                payload = PdfReaderSettings.exportDefaults(this).toString(2)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception error) {
                android.util.Log.e("TweakSettings", "Could not prepare reader backup", error);
                notifyUser("Could not prepare reader preferences. Existing backup was not opened.");
                return;
            }
            // Import rejects backups over 64 KiB. Reject oversized exports before
            // opening a potentially existing destination in truncate mode.
            if (payload.length > 65536) {
                notifyUser("Reader preferences backup is too large. Existing backup was not opened.");
                return;
            }
            try (OutputStream out = getContentResolver().openOutputStream(backupUri, "wt")) {
                if (out == null) throw new java.io.IOException("Cannot open destination");
                out.write(payload);
                out.flush();
            } catch (Exception e) {
                android.util.Log.e("TweakSettings", "Reader backup export failed", e);
                notifyUser("Could not export reader preferences.");
                return;
            }
            // Report success only after the provider stream closes successfully.
            notifyUser("Reader preferences exported.");
        } else if (request == IMPORT_READER) {
            try (InputStream in = getContentResolver().openInputStream(backupUri)) {
                if (in == null) throw new java.io.IOException("Cannot open backup");
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[2048];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (bytes.size() + n > 65536) throw new java.io.IOException("Backup is too large");
                    bytes.write(buffer, 0, n);
                }
                JSONObject settings = new JSONObject(bytes.toString("UTF-8"));
                PdfReaderSettings.validateDefaults(settings);
                new AlertDialog.Builder(this).setTitle("Restore reader preferences?")
                    .setMessage("Only the reader defaults will change. Files, saved pages and other settings are kept.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Restore", (d, w) -> {
                        try {
                            PdfReaderSettings.importDefaults(this, settings);
                        } catch (Exception e) {
                            android.util.Log.e("TweakSettings", "Reader backup restore failed", e);
                            notifyUser("Could not restore reader preferences.");
                            return;
                        }
                        notifyUser("Reader preferences restored.");
                        try {
                            recreate();
                        } catch (RuntimeException error) {
                            android.util.Log.e("TweakSettings", "Reader backup refresh failed", error);
                            notifyUser("Preferences restored. Reopen Settings to refresh.");
                        }
                    }).show();
            } catch (Exception e) { notifyUser("Invalid or unreadable reader backup. No settings changed."); }
        }
    }

    /** Never forward remote or opaque URI schemes returned by external pickers. */
    private boolean isLocalPickerUri(android.net.Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        if ("content".equalsIgnoreCase(scheme)) {
            return uri.getAuthority() != null && !uri.getAuthority().isEmpty();
        }
        if ("file".equalsIgnoreCase(scheme)) {
            String authority = uri.getAuthority();
            String path = uri.getPath();
            return (authority == null || authority.isEmpty()) && path != null && path.startsWith("/");
        }
        return false;
    }

    private void notifyUser(String message) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
    }
}