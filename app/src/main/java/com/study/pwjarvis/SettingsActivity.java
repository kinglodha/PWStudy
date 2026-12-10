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
    private NamedPalette palette;
    private TextView iconSummary;
    private android.widget.ImageView iconPreview;
    private final ArrayList<TextView> headings = new ArrayList<>();
    private static final int NAMED_ICON = 404, NAMED_ACCENT = 405;
    private final ArrayList<View> searchRows = new ArrayList<>();
    private static final int EXPORT_READER = 401, IMPORT_READER = 402, IMPORT_ICON = 403;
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
        if (section == null || section.isEmpty()) { showDashboardSafely(); return; }
        try { buildDetail(); } catch (RuntimeException e) {
            android.util.Log.e("TweakSettings", "Section failed: " + section, e);
            headings.clear(); searchRows.clear(); iconPreview = null; iconSummary = null;
            showSectionError(e);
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
        Button back = new Button(this); back.setText("Back to settings"); back.setOnClickListener(v -> finish()); panel.addView(back);
        ScrollView scroll = new ScrollView(this); scroll.addView(panel); attachScreen(scroll);
    }

    private String sectionTitle() {
        if ("appearance".equals(section)) return "Appearance";
        if ("icon".equals(section)) return "App icon";
        if ("home".equals(section)) return "Home screen";
        if ("pdf".equals(section)) return "PDF viewer";
        if ("telegram".equals(section)) return "Telegram";
        if ("storage".equals(section)) return "Documents & storage";
        if ("backup".equals(section)) return "Backup & restore";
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

    private void buildDetail() {
        headings.clear(); searchRows.clear(); iconPreview = null; iconSummary = null;
        if ("appearance".equals(section) || "icon".equals(section)) try { palette = new NamedPalette(this); }
        catch (RuntimeException e) { android.util.Log.e("TweakSettings", "Colour palette unavailable", e); }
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
        back.setOnClickListener(v -> finish());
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
            iconSummary = addIconChoice(root, "Change app icon", "app drawer original infinity named colour wheel",
                    iconPreview, this::chooseAppIcon);
        }
        if ("appearance".equals(section)) {
        addHeading(root, "THEMES & INTERFACE");
        addAction(root, "Appearance & colours", "Named colour wheel, text, accent and Home background",
                () -> startActivity(new Intent(this, CustomizationActivity.class)));
        addAction(root, "120 named shades", "Choose and apply an accent colour directly",
                () -> startActivityForResult(ColourWheelActivity.picker(this, "Accent colour", selectedAccent(), false), NAMED_ACCENT));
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
                        .setPositiveButton("Reset", (dialog, which) -> {
                            PdfReaderSettings.reset(this);
                            recreate();
                        }).show());

        addAction(pdfSection, "Reset reader defaults (keep progress)", "Restore reader options without clearing saved pages",
                () -> new AlertDialog.Builder(this).setTitle("Reset reader defaults?")
                    .setMessage("Saved reading positions, files and toolbar layouts are kept.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Reset", (d, w) -> { PdfReaderSettings.resetDefaults(this); recreate(); }).show());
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
                String[] tokens = value.toString().trim().toLowerCase(Locale.ROOT).split("\\s+");
                for (View row : searchRows) {
                    String terms = String.valueOf(row.getTag()).toLowerCase(Locale.ROOT);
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
    private void openSection(String name) {
        startActivity(new Intent(this, SettingsActivity.class).putExtra("section", name));
    }
    private void showDashboardSafely() {
        try { showDashboard(); }
        catch (RuntimeException e) {
            android.util.Log.e("TweakSettings", "Dashboard initialization failed", e);
            LinearLayout fallback=new LinearLayout(this);fallback.setOrientation(1);fallback.setPadding(dp(16),dp(24),dp(16),dp(16));
            fallback.setBackgroundColor(background);
            TextView title=title("TWEAK settings — safe mode",22,Color.WHITE);fallback.addView(title);
            String[] names={"App icon","Home-screen photo shortcut","Themes & interface","Home","PDF viewer","Telegram","Documents & storage","Backup & restore","Back"};
            Runnable[] actions={()->openSection("icon"),this::pickShortcutPhoto,()->openSection("appearance"),()->openSection("home"),()->openSection("pdf"),()->openSection("telegram"),()->openSection("storage"),()->openSection("backup"),this::finish};
            for(int i=0;i<names.length;i++){final Runnable action=actions[i];Button b=new Button(this);b.setAllCaps(false);b.setText(names[i]);b.setOnClickListener(v->{try{action.run();}catch(RuntimeException error){notifyUser("This option could not open");}});fallback.addView(b);}
            ScrollView scroll=new ScrollView(this);scroll.addView(fallback);
            // Keep status/navigation bars accessible even when dashboard recovery is shown.
            attachScreen(scroll);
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
        dashboardCard(cards,items,"◈","App icon","Choose the main launcher icon for TWEAK","custom app icon launcher infinity colour",()->openSection("icon"));
        dashboardCard(cards,items,"▧","Home-screen photo shortcut","Add a separate shortcut with a gallery photo","gallery photo files device shortcut",this::pickShortcutPhoto);
        dashboardCard(cards,items,"▧","Themes & interface","Colours, text, background and app appearance","120 named shades accent colour wheel",()->openSection("appearance"));
        dashboardHeading(cards, groups, "Study tools");
        dashboardCard(cards,items,"⌂","Home","Customize your dashboard and study presets","recent pdf cards grid exam mode",()->openSection("home"));
        dashboardCard(cards,items,"▤","PDF viewer","Reading theme, page gestures, toolbar and reading progress","fit page width remember last page swipe tap edges to turn pages keep awake reset reader",()->openSection("pdf"));
        dashboardCard(cards,items,"▷","Video player","Open your saved videos and playback screen","offline videos library player",()->startActivity(new Intent(this,LibraryActivity.class)));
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
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            clear.setVisibility(search.length() == 0 ? View.GONE : View.VISIBLE);
            for (View group : groups) group.setVisibility(q.isEmpty() ? View.VISIBLE : View.GONE);
            int matches = 0;
            for (View item : items) {
                String[] terms = (String[]) item.getTag();
                String haystack = (terms[0]+(deep.isChecked()?" "+terms[1]:"")).toLowerCase(Locale.ROOT);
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
    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(),0).versionName; } catch (Exception e) { return "Unknown"; }
    }
    private void showAbout() {
        new AlertDialog.Builder(this).setTitle("About TWEAK").setMessage("Installed version: "+version()+"\n\nLocal study tools. Project: kinglodha/PWStudy.").setPositiveButton("OK",null).show();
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
    private void addPicker(LinearLayout parent, String heading, String[] choices, int selected, OnChoice action) {
        LinearLayout r = row(parent);
        r.setTag(heading + " " + android.text.TextUtils.join(" ", choices)
            + ("Reading theme".equals(heading) ? " dark mode night eye comfort" : " toolbar timeout hide"));
        LinearLayout column = textColumn(r, heading, null);
        final int[] current = {Math.max(0, Math.min(selected, choices.length - 1))};
        TextView active = title(choices[current[0]], 14, 0xFFE2E8F0);
        active.setPadding(0, dp(5), 0, 0);
        column.addView(active);
        TextView chevron = title("⌄", 24, 0xFF8E9BAE);
        chevron.setPadding(dp(12), 0, dp(4), 0);
        r.addView(chevron);
        r.setContentDescription(heading + ": " + choices[current[0]]);
        r.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(heading)
            .setSingleChoiceItems(choices, current[0], (dialog, position) -> {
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
            }).setNegativeButton("Cancel", null).show());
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

    /** A partially generated palette must never crash Settings or the icon picker. */
    /** Retry palette loading when Settings was recreated or an earlier load failed. */
    private boolean ensureNamedPalette() {
        if (hasCompleteLauncherPalette()) return true;
        try {
            palette = new NamedPalette(this);
            return hasCompleteLauncherPalette();
        } catch (RuntimeException error) {
            android.util.Log.w("TweakSettings", "Named palette could not be loaded", error);
            palette = null;
            return false;
        }
    }

    private boolean hasCompleteLauncherPalette() {
        if (palette == null || palette.names == null || palette.colours == null
                || palette.icons == null || palette.names.length != 120
                || palette.colours.length != 120 || palette.icons.length != 120) return false;
        // Resource generation can succeed with a missing name or drawable entry.
        // Treat that as an incomplete palette rather than crashing while filtering
        // names or rendering the selected icon preview.
        for (int i = 0; i < 120; i++) {
            if (palette.names[i] == null || palette.names[i].trim().isEmpty()
                    || palette.icons[i] == 0) return false;
        }
        return true;
    }

    private void refreshIcon() {
        String current = LauncherIcons.current(this);
        int shade = hasCompleteLauncherPalette() ? LauncherIcons.shadeIndex(current, palette) : -1;
        boolean minimal = LauncherIcons.MINIMAL.equals(current);
        if (iconSummary == null || iconPreview == null) return;
        String name = shade >= 0 ? palette.names[shade] : minimal ? "Minimal infinity" : "Original Tweak";
        iconSummary.setText("App drawer · " + name);
        iconPreview.setImageResource(shade >= 0 ? palette.icons[shade] : minimal ? R.drawable.tweak_icon_minimal_infinity : R.mipmap.ic_launcher);
    }

    private void chooseAppIcon() {
        String current = LauncherIcons.current(this);
        int shade = ensureNamedPalette() ? LauncherIcons.shadeIndex(current, palette) : -1;
        String named = shade >= 0 ? "Named icon · " + palette.names[shade] : "Choose from 120 named icons";
        // A failed palette load must not offer a picker that cannot open.
        // Keep the original and minimal aliases available without altering preferences.
        boolean namedAvailable = hasCompleteLauncherPalette();
        String[] choices = namedAvailable
                ? new String[]{"Original Tweak", "Minimal infinity", named}
                : new String[]{"Original Tweak", "Minimal infinity"};
        int checked = namedAvailable && shade >= 0 ? 2 : LauncherIcons.MINIMAL.equals(current) ? 1 : 0;
        new AlertDialog.Builder(this).setTitle("Change app icon").setSingleChoiceItems(choices, checked, (dialog, which) -> {
            dialog.dismiss();
            if (which == 2) {
                chooseNamedLauncherShade(shade);
            } else changeLauncher(which == 0 ? LauncherIcons.ORIGINAL : LauncherIcons.MINIMAL);
        }).setNegativeButton("Cancel", null).show();
    }

    /** Icon choices are launcher aliases, not an app-customization colour wheel. */
    private void chooseNamedLauncherShade(int currentShade) {
        if (!ensureNamedPalette()) {
            notifyUser("The 120 named launcher icons are unavailable.");
            return;
        }
        // Search the 120 icons without changing the order of their stable palette IDs.
        final String[] labels = palette.names.clone();
        final int[] colours = palette.colours.clone();
        final ArrayList<Integer> visible = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) visible.add(i);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Search icon names");
        search.setContentDescription("Search 120 launcher icons");
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        content.addView(search);
        android.widget.ListView list = new android.widget.ListView(this);
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                this, android.R.layout.simple_list_item_single_choice, new ArrayList<>(java.util.Arrays.asList(labels)));
        list.setAdapter(adapter);
        list.setChoiceMode(android.widget.ListView.CHOICE_MODE_SINGLE);
        if (currentShade >= 0) list.setItemChecked(currentShade, true);
        content.addView(list, new LinearLayout.LayoutParams(-1, dp(360)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Choose main app icon · 120 shades")
                .setView(content)
                .setNegativeButton("Cancel", null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= visible.size()) return;
            int paletteIndex = visible.get(position);
            dialog.dismiss();
            changeLauncher(LauncherIcons.named(colours[paletteIndex]));
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String query = s.toString().trim().toLowerCase(Locale.ROOT);
                visible.clear();
                adapter.clear();
                for (int i = 0; i < labels.length; i++) {
                    if (labels[i].toLowerCase(Locale.ROOT).contains(query)) {
                        visible.add(i);
                        adapter.add(labels[i]);
                    }
                }
                adapter.notifyDataSetChanged();
                int selected = visible.indexOf(currentShade);
                list.clearChoices();
                if (selected >= 0) list.setItemChecked(selected, true);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        dialog.show();
    }

    private void changeLauncher(String alias) {
        try {
            LauncherIcons.select(this, alias);
            refreshIcon();
            notifyUser("App drawer icon changed.");
        } catch (RuntimeException e) {
            android.util.Log.e("TweakSettings", "Changing launcher icon " + alias, e);
            notifyUser("Could not change the app drawer icon. Try again.");
            return;
        }
        try {
            PhotoShortcutDialog.followLauncher(this, alias);
        } catch (RuntimeException e) {
            android.util.Log.w("TweakSettings", "Could not relink the existing photo shortcut", e);
        }
    }

    private void pickShortcutPhoto() {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            notifyUser("Photo shortcuts require Android 8 or later.");
            return;
        }
        if (!PhotoShortcutDialog.canUseShortcut(this)) {
            notifyUser("Your home app does not support pinning a photo shortcut.");
            return;
        }
        new AlertDialog.Builder(this).setTitle("Choose a shortcut photo")
                .setItems(new String[]{"Gallery", "Browse files"}, (d, which) -> openIconPicker(which == 0))
                .setNegativeButton("Cancel", null).show();
    }

    private void openIconPicker(boolean gallery) {
        // Some Android 13–15 builds do not expose a system photo picker.
        // Try the gallery contract, then the standard image picker, then SAF.
        String[] actions = gallery
                ? (android.os.Build.VERSION.SDK_INT >= 33
                    ? new String[]{android.provider.MediaStore.ACTION_PICK_IMAGES,
                        Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT}
                    : new String[]{Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT})
                : new String[]{Intent.ACTION_OPEN_DOCUMENT};
        for (String action : actions) {
            Intent pick = new Intent(action).setType("image/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (Intent.ACTION_OPEN_DOCUMENT.equals(action)) {
                pick.addCategory(Intent.CATEGORY_OPENABLE);
            }
            try {
                startActivityForResult(pick, IMPORT_ICON);
                return;
            } catch (RuntimeException e) {
                // Some OEM picker implementations throw other runtime failures during launch.
                // Keep trying SAF instead of crashing the Settings screen.
                // Continue to a document picker rather than crashing Settings.
                android.util.Log.w("TweakSettings", "Image picker unavailable: " + action, e);
            }
        }
        notifyUser("No image picker is available.");
    }

    private void showPresets() {
        String[] names = {"Exam mode", "Night owl", "Battery saver"};
        String[] details = {
            "Normal theme, fit width, remember page, swipe navigation, keep awake, controls stay visible.",
            "Night/inverted theme, fit width, remember page, swipe navigation, normal screen timeout, 4 sec toolbar.",
            "Night/inverted theme, fit width, remember page, swipe navigation, normal screen timeout, 2 sec toolbar."
        };
        new AlertDialog.Builder(this).setTitle("Reader presets").setItems(names, (d, i) ->
            new AlertDialog.Builder(this).setTitle("Apply " + names[i] + "?")
                .setMessage(details[i] + "\n\nYour files, home layout and saved reading positions remain untouched. Battery savings depend on your display and device.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (dialog, which) -> {
                    PdfReaderSettings.applyDefaults(this, i == 0 ? 0 : 2, true, true, true,
                        i == 0, i == 0 ? 0 : i == 1 ? 4 : 2);
                    recreate();
                }).show()).setNegativeButton("Cancel", null).show();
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

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == NAMED_ACCENT || request == NAMED_ICON) {
            // Activity results can be restored or supplied by external components.
            // Reject missing, incorrectly typed or unknown shades without changing
            // an existing launcher icon or accent preference.
            final int colour;
            try {
                if (!data.hasExtra(ColourWheelActivity.COLOUR)) {
                    notifyUser("No colour was selected.");
                    return;
                }
                colour = data.getIntExtra(ColourWheelActivity.COLOUR, Color.TRANSPARENT);
            } catch (RuntimeException error) {
                android.util.Log.w("TweakSettings", "Invalid colour picker result", error);
                notifyUser("Could not read the selected colour.");
                return;
            }
            // Android can recreate Settings while the colour picker is open.
            // Rebuild the palette before validating a legitimate picker result.
            if (palette == null) {
                try {
                    palette = new NamedPalette(this);
                } catch (RuntimeException error) {
                    android.util.Log.w("TweakSettings", "Unable to restore colour palette", error);
                    notifyUser("Colour palette unavailable. Try again.");
                    return;
                }
            }
            if (palette.indexOf(colour) < 0) {
                notifyUser("Selected colour is not in the 120-shade palette.");
                return;
            }
            if (request == NAMED_ICON) {
                changeLauncher(LauncherIcons.named(colour));
            } else {
                try {
                    AppAppearance.setAccentColor(this, colour);
                    notifyUser("Accent colour saved");
                    recreate();
                } catch (RuntimeException error) {
                    android.util.Log.e("TweakSettings", "Unable to save selected accent", error);
                    notifyUser("Could not save the accent colour.");
                }
            }
            return;
        }
        if (request == IMPORT_ICON) {
            android.net.Uri image;
            try {
                image = data.getData();
                // Some OEM pickers return a ClipData item instead of data.getData().
                // Malformed result parcelables must not crash Settings before the
                // photo shortcut's existing error handling gets a chance to run.
                android.content.ClipData clips = data.getClipData();
                // Never silently select the first photo from an ambiguous picker result.
                if (clips != null && clips.getItemCount() > 1) {
                    notifyUser("Select only one shortcut photo.");
                    return;
                }
                // A primary URI and a different ClipData URI are ambiguous too.
                if (image != null && clips != null && clips.getItemCount() == 1
                        && clips.getItemAt(0) != null && clips.getItemAt(0).getUri() != null
                        && !image.equals(clips.getItemAt(0).getUri())) {
                    notifyUser("Select only one shortcut photo.");
                    return;
                }
                if (image == null && clips != null && clips.getItemCount() == 1
                        && clips.getItemAt(0) != null) {
                    image = clips.getItemAt(0).getUri();
                }
            } catch (RuntimeException e) {
                android.util.Log.w("TweakSettings", "Image picker returned invalid data", e);
                notifyUser("The image picker returned an unreadable photo. Try Browse files.");
                return;
            }
            if (image != null && !isLocalPickerUri(image)) {
                notifyUser("Choose a local photo from your device.");
                return;
            }
            if (image == null) {
                notifyUser("The picker did not return a photo.");
            } else {
                try {
                    PhotoShortcutDialog.forImage(image).show(getFragmentManager(), "photo-shortcut");
                } catch (SecurityException e) {
                    android.util.Log.w("TweakSettings", "Selected image access denied", e);
                    notifyUser("Cannot read that photo. Choose another image or use Browse files.");
                } catch (RuntimeException e) {
                    android.util.Log.e("TweakSettings", "Photo shortcut could not open", e);
                    notifyUser("Could not prepare the photo shortcut.");
                }
            }
            return;
        }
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
            try (OutputStream out = getContentResolver().openOutputStream(backupUri, "wt")) {
                if (out == null) throw new java.io.IOException("Cannot open destination");
                out.write(PdfReaderSettings.exportDefaults(this).toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
                notifyUser("Reader preferences exported.");
            } catch (Exception e) { notifyUser("Could not export reader preferences."); }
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
                            notifyUser("Reader preferences restored.");
                            recreate();
                        } catch (Exception e) { notifyUser("Invalid reader backup."); }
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
