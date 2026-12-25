package com.study.pwjarvis;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.documentfile.provider.DocumentFile;
import com.study.pwjarvis.PdfIndex.Item;
import java.io.File;
import android.provider.DocumentsContract;
import java.util.*;
import java.util.concurrent.*;
import static com.study.pwjarvis.DocumentUi.*;
import com.google.android.material.snackbar.Snackbar;

/** Additive device-PDF browser. Never changes the existing home or video player. */
public class PdfManagerActivity extends Activity {
    private PdfCopyPanel copies;
    private static final int RESTORE_COPY=835;
    private String trashId;
    private static final int PICK_TREE=6211, PICK_PDF=6212, STORAGE_ACCESS=6213, LEGACY_ACCESS=6214;
    private boolean automaticStorage;
    private String folderFilter;
    private static final int SAVE_MERGE = 6215, STUDY_TOOLS = 6216;
    private final PdfScanScope io = new PdfScanScope();
    private final ExecutorService actionsIo = Executors.newSingleThreadExecutor();
    private final ArrayList<Item> shown = new ArrayList<>();
    private PdfIndex index;
    private PdfSelection selection = new PdfSelection(id -> PdfMerge.identity(PdfCovers.uri(id)));
    private final Set<String> excludedFolders = new HashSet<>();
    private boolean includeApps;
    private String toolsId;
    private static final class Session {
        final PdfSelection selection;
        boolean merging, busy, move, organize;
        List<Item> pending;
        java.lang.ref.WeakReference<PdfManagerActivity> owner;
        Session(PdfSelection selection) { this.selection = selection; }
    }
    private Session session;
    private PdfFolderShortcuts shortcuts;
    private volatile boolean scanning;
    private boolean light;
    private String filter="All files";
    private final ArrayList<TextView> tabLabels=new ArrayList<>();
    private EditText search;
    private DocumentFile tree;
    private String currentFolder,pinnedFolder;
    private LinearLayout goalRow;
    private TextView goalText;
    private volatile boolean closed;
    private volatile int scanGeneration;
    private String mode="All PDFs", layout="Book Cover", order="Name A-Z";
    private boolean showHidden=false, showCovers=true, hideRead=false, folderPreview=true;
    private final Set<String> favorites=new HashSet<>(), read=new HashSet<>(), recent=new LinkedHashSet<>();
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private android.content.SharedPreferences prefs(){return getSharedPreferences("pdf_manager",MODE_PRIVATE);}
    private Set<String> stored(String key){try{return new HashSet<>(prefs().getStringSet(key,Collections.emptySet()));}catch(ClassCastException e){return new HashSet<>();}}
    private boolean safeBoolean(String key,boolean fallback){try{return prefs().getBoolean(key,fallback);}catch(ClassCastException e){return fallback;}}
    private String safeString(String key,String fallback){try{String value=prefs().getString(key,fallback);return value==null?fallback:value;}catch(ClassCastException e){return fallback;}}
    private void save(String key,Set<String> set){prefs().edit().putStringSet(key,new HashSet<>(set)).apply();}
    @Override public void onCreate(Bundle b){
        light=safeBoolean("light_library",false);
        setTheme(light?R.style.DocumentsLight:R.style.DocumentsDark);
        super.onCreate(b);
        copies=new PdfCopyPanel(this,actionsIo,b);
        if(b!=null) trashId=b.getString("restore_trash");
        Context app=getApplicationContext();
        actionsIo.execute(()->PdfTrash.list(app));
        shortcuts=new PdfFolderShortcuts(this);
        favorites.addAll(stored("favorites"));read.addAll(stored("read"));
        excludedFolders.addAll(stored("excluded_folders"));
        includeApps = safeBoolean("include_apps",false);
        Object previous = getLastNonConfigurationInstance();
        if (previous instanceof Session) {
            session = (Session) previous;
            selection = session.selection;
        }
        else if (b == null) {
            selection.active = getIntent().getBooleanExtra("select_pdfs", false);
            String seed = getIntent().getStringExtra("select_id");
            if (seed != null) {
                String label = getIntent().getStringExtra("select_name");
                selection.toggle(Collections.singletonList(new Item(seed, label == null ? "PDF" : label,
                        null, false, 0, 0)));
            }
        }
        if (session == null) session = new Session(selection);
        session.owner = new java.lang.ref.WeakReference<>(this);
        if (b != null) toolsId = b.getString("tools_id");
        showHidden=safeBoolean("hidden",false);showCovers=safeBoolean("covers",true);
        hideRead=safeBoolean("hide_read",false);folderPreview=safeBoolean("folder_preview",true);
        pinnedFolder=b==null?getIntent().getStringExtra("folder_shortcut"):b.getString("folder_shortcut");
        initScreen();
        String saved=shortcuts.active();
        String source=getIntent().getStringExtra("shortcut_root");
        if (pinnedFolder!=null && source!=null && shortcuts.all().contains(source)) selectFolder(source);
        else if (b != null && b.getBoolean("using_shortcut") && saved != null) selectFolder(saved);
        else if(hasStorageAccess()) useAutomaticStorage();
        else if(saved!=null) selectFolder(saved);
        if(b!=null) {
            mode=b.getString("mode","Library"); filter=b.getString("filter","All files");
            subject=b.getString("subject","All");
            currentFolder=b.getString("currentFolder"); folderFilter=b.getString("folderFilter");
            search.setText(b.getString("search","")); renderFolderStrip();
        }
        if(b==null) {
            String mode=getIntent().getStringExtra("library_mode");
            if("Recent".equals(mode) || "Favorites".equals(mode)) navigate(mode);
            if("Scan".equals(mode) && !scanning) screen.post(this::rescan);
            if("Search".equals(mode)) search.post(()->{
                search.requestFocus();
                ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                        .showSoftInput(search,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });
        }
        if (b == null && getIntent().getBooleanExtra("open_tools", false) && selection.size() == 1) {
            openTools(selection.files().get(0));
        }
    }
    @Override public Object onRetainNonConfigurationInstance() { return session; }
    @Override protected void onSaveInstanceState(Bundle out) {
        if(copies!=null) copies.saveState(out);
        out.putString("restore_trash",trashId);
        out.putString("folder_shortcut",pinnedFolder);
        super.onSaveInstanceState(out);
        out.putBoolean("using_shortcut", !automaticStorage && tree != null);
        out.putString("tools_id", toolsId);
        out.putString("mode",mode);out.putString("filter",filter);out.putString("subject",subject);
        out.putString("currentFolder",currentFolder);out.putString("folderFilter",folderFilter);
        out.putString("search",search.getText().toString());
    }

    private boolean hasStorageAccess(){
        if(Build.VERSION.SDK_INT>=30)return Environment.isExternalStorageManager();
        if(Build.VERSION.SDK_INT==29 && !Environment.isExternalStorageLegacy())return false;
        return checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    private void requestStorage(){
        if(hasStorageAccess()){useAutomaticStorage();return;}
        if (Build.VERSION.SDK_INT == 29 && !Environment.isExternalStorageLegacy()) { chooseTree(); return; }
        new AlertDialog.Builder(this).setTitle("Automatically show PDF folders")
            .setMessage("Grant shared storage access once. Your existing subject folders and PDFs will appear automatically. Private app folders remain restricted.")
            .setPositiveButton("Allow access",(d,w)->{
                if(Build.VERSION.SDK_INT>=30){
                    try{startActivityForResult(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+getPackageName())),STORAGE_ACCESS);}
                    catch(RuntimeException e){try{startActivityForResult(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),STORAGE_ACCESS);}catch(RuntimeException unavailable){chooseTree();}}
                }else requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE},LEGACY_ACCESS);
            }).setNeutralButton("Choose folder",(d,w)->chooseTree()).setNegativeButton("Cancel",null).show();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){super.onRequestPermissionsResult(request,permissions,results);if(request==LEGACY_ACCESS&&hasStorageAccess())useAutomaticStorage();}
    private void useAutomaticStorage(){
        automaticStorage=true;folderFilter=null;mode="All PDFs";filter="All files";
        tree=DocumentFile.fromFile(Environment.getExternalStorageDirectory());currentFolder=null;index=null;
        renderFolderStrip();scan();
    }
    private boolean permittedLocal(DocumentFile doc){
        if(!"file".equals(doc.getUri().getScheme()))return true;
        try{java.io.File file=new java.io.File(doc.getUri().getPath());String root=Environment.getExternalStorageDirectory().getCanonicalPath(),path=file.getCanonicalPath();
            if(!path.equals(root)&&!path.startsWith(root+java.io.File.separator))return false;
            if(!path.equals(file.getAbsolutePath())&&!path.equals(root))return false;
            for(String blocked:new String[]{"Android/data","Android/obb"}){String prefix=root+java.io.File.separator+blocked;if(path.equals(prefix)||path.startsWith(prefix+java.io.File.separator))return false;}
            return true;
        }catch(Exception e){return false;}
    }
    private void goHome(){
        if(session.busy || session.merging) {message("Finishing file operation…");return;}
        startActivity(new Intent(this,MainActivity.class).putExtra("go_home",true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    private static final int DESTINATION=6217;
    private DocumentUi u;
    private DocumentList grid;
    private PdfCards cards;
    private LinearLayout screen, header, selectionBar, batchBar, bottomTabs, folderStrip, resumeStrip, historyStrip;
    private HorizontalScrollView categories, resumeScroll, historyScroll, batchScroll;
    private TextView status, sortLabel, countLabel, scanLabel, indexLabel, select, mergeButton, toolsButton;
    private CheckBox selectAll;
    private ImageView clear;
    private ProgressBar loading;
    private final Set<String> pinned=new HashSet<>(), unread=new HashSet<>();
    private final Map<String,Integer> pageCounts=new HashMap<>();
    private final Map<String,Long> opened=new HashMap<>();
    private final List<String> queries=new ArrayList<>();
    private String subject="All",scope;
    private String[] tabIcons={LIBRARY,FOLDER,RECENT,HEART,BOOKMARK};
    private boolean ascending, compactHeight, userScan, lostGrant, searchActive, indexText;
    private int desiredColumns, resultVersion;
    private String scanStatus="Scanning folders…";
    private final ExecutorService results=Executors.newSingleThreadExecutor();
    private final ExecutorService indexing=Executors.newSingleThreadExecutor();
    private Future<?> queryWork, indexWork;
    private volatile int indexGeneration;
    private final Runnable debounce=this::refresh;
    private final Runnable saveQuery=this::saveQuery;

    private int safeInt(String key,int fallback) {
        try { return prefs().getInt(key,fallback); } catch(ClassCastException ex) { return fallback; }
    }

    private void initScreen() {
        u=new DocumentUi(this,light);
        compactHeight=getResources().getConfiguration().screenHeightDp<480;
        pinned.addAll(stored("pinned"));
        unread.addAll(stored("unread"));
        order=safeString("sort","Name");
        ascending=safeBoolean("ascending",order.equals("Name")||order.equals("Name A-Z")||order.equals("Oldest"));
        if(order.startsWith("Name ")) order="Name";
        if(order.equals("Newest")||order.equals("Oldest")) order="Modified";
        if(order.equals("Largest")) order="File size";
        if(!Arrays.asList(PdfCatalog.ORDERS).contains(order)) order="Name";
        indexText=safeBoolean("search_text",false);
        try {
            org.json.JSONArray saved=new org.json.JSONArray(safeString("queries","[]"));
            for(int i=0;i<Math.min(saved.length(),6);i++) queries.add(saved.getString(i));
        } catch(Exception ignored) {}
        screen=u.column();
        screen.setBackgroundColor(u.bg);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(screen,(view,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsetsIgnoringVisibility(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars() |
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            androidx.core.graphics.Insets ime=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());
            view.setPadding(safe.left+dp(8),safe.top+dp(4),safe.right+dp(8),Math.max(safe.bottom,ime.bottom));
            boolean typing=ime.bottom>safe.bottom;
            if(typing!=searchActive) { searchActive=typing; visibility(); }
            return androidx.core.view.WindowInsetsCompat.CONSUMED;
        });
        header=u.row();
        header.addView(u.iconButton(HOME,"Home",this::goHome),dp(48),dp(48));
        TextView title=u.fittedLabel("Documents",14,21,u.text);
        header.addView(title,new LinearLayout.LayoutParams(0,dp(48),1));
        title.setGravity(Gravity.CENTER_VERTICAL);
        select=u.label("Select",14,u.accent);
        select.setTypeface(MEDIUM);
        select.setGravity(Gravity.CENTER);
        select.setBackground(u.touch(0));
        select.setOnClickListener(v->{ selection.active=true; updateSelection(); });
        header.addView(select,dp(58),dp(48));
        header.addView(u.iconButton(REFRESH,"Rescan PDF folders",this::rescan),dp(48),dp(48));
        header.addView(u.iconButton(SETTINGS,"PDF display options",this::options),dp(48),dp(48));
        screen.addView(header);
        goalRow=u.row();
        goalRow.setBackground(u.shape(u.panel,14,0));
        goalText=u.action("Daily pages",BOOKMARK,u.accent,this::chooseGoal);
        goalRow.addView(goalText,u.flex());
        goalRow.addView(u.iconButton(CLOSE,"Turn off daily reading goal",()->{
            PdfDailyGoal.set(this,0);
            visibility();
        }),dp(48),dp(48));
        screen.addView(goalRow);
        selectionBar=u.row();
        selectionBar.addView(u.iconButton(CLOSE,"Cancel selection",()->{
            if(!session.merging) { selection.clear(); updateSelection(); }
        }),dp(48),dp(48));
        countLabel=u.label("",16,u.text);
        countLabel.setTypeface(MEDIUM);
        countLabel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        selectionBar.addView(countLabel,u.flex());
        selectAll=new CheckBox(this);
        selectAll.setText("All");
        selectAll.setTextColor(u.accent);
        selectAll.setOnClickListener(v->toggleShown());
        selectionBar.addView(selectAll,dp(80),dp(48));
        screen.addView(selectionBar);
        batchBar=u.row();
        mergeButton=u.action("Merge",MERGE,u.accent,this::reviewMerge);
        toolsButton=u.action("Tools",TOOLS,u.text,this::selectionTools);
        batchBar.addView(mergeButton);
        batchBar.addView(toolsButton);
        batchBar.addView(u.action("Folders",FOLDER,u.text,this::pickFolders));
        batchBar.addView(u.action("Add PDFs",PLUS,u.text,this::pickPdf));
        batchScroll=u.scroll(batchBar);
        screen.addView(batchScroll);
        loading=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        loading.setIndeterminate(true);
        loading.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(u.accent));
        screen.addView(loading,FILL,dp(3));
        scanLabel=u.label("",12,u.muted);
        scanLabel.setPadding(dp(12),dp(2),0,dp(3));
        screen.addView(scanLabel);
        indexLabel=u.label("",12,u.muted);
        indexLabel.setPadding(dp(12),dp(2),0,dp(3));
        indexLabel.setVisibility(View.GONE);
        screen.addView(indexLabel);
        LinearLayout box=u.row();
        box.setBackground(u.shape(u.panel,16,0));
        ImageView magnifier=u.iconButton(SEARCH,"Search PDFs",()->{
            search.requestFocus();
            ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(search,0);
        });
        box.addView(magnifier,dp(48),dp(48));
        search=new EditText(this);
        search.setSingleLine(true); search.setBackground(null); search.setPadding(0,0,0,0);
        search.setHint("Search all PDFs"); search.setTextSize(16);
        search.setTextColor(u.text); search.setHintTextColor(u.muted);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v,action,event)->{ saveQuery(); closeInput(); refresh(); return true; });
        search.setOnFocusChangeListener((v,focus)->showQueries());
        search.setOnClickListener(v->showQueries());
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int before,int count){
                clear.setVisibility(s.length()>0?View.VISIBLE:View.GONE);
                search.removeCallbacks(debounce);
                search.removeCallbacks(saveQuery);
                search.postDelayed(debounce,160);
                if(s.length()>1) search.postDelayed(saveQuery,1300);
                showQueries();
            }
            public void afterTextChanged(Editable e){}
        });
        box.addView(search,new LinearLayout.LayoutParams(0,dp(48),1));
        clear=u.iconButton(CLOSE,"Clear search",()->search.setText(""));
        clear.setVisibility(View.GONE);
        box.addView(clear,dp(48),dp(48));
        box.addView(u.iconButton(SORT,"Sort and filter PDFs",this::sortDialog),dp(48),dp(48));
        screen.addView(box);
        historyStrip=u.row(); historyScroll=u.scroll(historyStrip);
        historyScroll.setVisibility(View.GONE); screen.addView(historyScroll);
        folderStrip=u.row(); categories=u.scroll(folderStrip);
        screen.addView(categories);
        LinearLayout summary=u.row();
        status=u.label("",13,u.muted);
        status.setPadding(dp(8),0,0,0); status.setMaxLines(2);
        status.setEllipsize(TextUtils.TruncateAt.END);
        summary.addView(status,u.flex());
        sortLabel=u.label("",13,u.accent);
        sortLabel.setPadding(dp(10),0,dp(10),0);
        sortLabel.setGravity(Gravity.CENTER); sortLabel.setBackground(u.touch(0));
        sortLabel.setOnClickListener(v->sortDialog());
        summary.addView(sortLabel,WRAP,dp(48));
        screen.addView(summary);
        resumeStrip=u.row(); resumeScroll=u.scroll(resumeStrip); screen.addView(resumeScroll);
        cards=new PdfCards(u,new PdfCards.Events(){
            public void open(Item f) { saveQuery(); PdfManagerActivity.this.open(f); }
            public void select(Item f) { toggleItem(f); }
            public void longSelect(Item f) {
                if(!session.merging) {
                    grid.startRange(f,selection.contains(f.id));
                    toggleItem(f);
                }
            }
            public void actions(Item f) { PdfManagerActivity.this.actions(f); }
            public void favorite(Item f) { toggleFavorite(f); }
            public void pages(Item f,int count) { pageCounts.put(PdfCatalog.version(f),count); }
            public Item cover(Item f) { return f.directory ? index==null?null:index.items.get(index.covers.get(f.id)) : f; }
        });
        grid=new DocumentList(u,cards,new DocumentList.Listener(){
            public void scroll(boolean collapsed) { visibility(); }
            public void range(List<Item> files,boolean remove) {
                if(!session.merging) { selection.range(files,remove); updateSelection(); }
            }
            public String bubble(PdfCatalog.Row row) {
                String order=currentSort();
                if(order.equals("Name") && !row.file.name.isEmpty())
                    return row.file.name.substring(0,row.file.name.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT);
                if(order.equals("File size")) return formatSize(row.file.size);
                if(order.equals("Page count")) return row.pages>0?row.pages+"p":"–";
                long time=order.equals("Last opened")?row.opened:order.equals("Date added")?row.added:row.file.modified;
                return time>0?android.text.format.DateFormat.format("dd MMM yyyy",time).toString():"–";
            }
        },this::rescan);
        screen.addView(grid,new LinearLayout.LayoutParams(FILL,0,1));
        bottomTabs=u.row();
        bottomTabs.setBackground(u.shape(u.panel,16,0));
        String[] names={"Library","Folder","Recent","Favorites","Bookmarks"};
        for(int i=0;i<names.length;i++) {
            String tab=names[i];
            TextView label=u.fittedLabel(tab.equals("Folder")?"Folders":tab,10,13,u.muted);
            label.setGravity(Gravity.CENTER);
            label.setContentDescription(tab);
            label.setCompoundDrawablePadding(dp(3));
            label.setOnClickListener(v->{
                if(tab.equals("Folder") && tree==null) manageFolders();
                else navigate(tab);
            });
            label.setFocusable(true);
            tabLabels.add(label);
            LinearLayout.LayoutParams slot=new LinearLayout.LayoutParams(0,dp(56),1);
            slot.setMargins(0,dp(4),0,dp(4));
            bottomTabs.addView(label,slot);
        }
        screen.addView(bottomTabs);
        screen.setFocusableInTouchMode(true);
        screen.requestFocus();
        renderFolderStrip();
        visibility();
        setContentView(screen);
        // On API 35 PhoneWindow cannot supply the controller until its decor exists.
        androidx.core.view.WindowInsetsControllerCompat bars=androidx.core.view.WindowCompat.getInsetsController(getWindow(),screen);
        bars.setAppearanceLightStatusBars(light);
        bars.setAppearanceLightNavigationBars(light);
        androidx.core.view.ViewCompat.requestApplyInsets(screen);
    }
    private void chooseGoal() {
        String[] labels={"Turn off","5 pages","10 pages","20 pages","30 pages","50 pages","100 pages"};
        int[] targets={0,5,10,20,30,50,100};
        new AlertDialog.Builder(this).setTitle("Distinct pages opened per day")
            .setItems(labels,(d,i)->{PdfDailyGoal.set(this,targets[i]);visibility();})
            .setNegativeButton("Cancel",null).show();
    }
    private void chooseTabs() {
        String[] choices={"All five tabs","Hide Folders","Hide Recent","Hide Favorites","Hide Bookmarks"};
        int selected=safeInt("omit_tab",0);
        new AlertDialog.Builder(this).setTitle("Customize bottom bar")
            .setSingleChoiceItems(choices,selected,(dialog,i)->{
                prefs().edit().putInt("omit_tab",i).apply();
                dialog.dismiss();
                refresh();
            }).setNegativeButton("Cancel",null).show();
    }
    private void navigate(String tab) {
        if(session.merging) return;
        closeInput();
        grid.setCollapsed(false);
        mode=tab; folderFilter=null; subject="All"; filter="All files";
        if(tab.equals("Folder")) currentFolder=index==null?null:index.root;
        search.setText("");
        renderFolderStrip();
        refresh();
        grid.list.scrollToPosition(0);
    }
    private void closeInput() {
        ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(search.getWindowToken(),0);
        screen.requestFocus();
    }
    private void visibility() {
        if(grid==null) return;
        boolean active=selection.active, up=!grid.collapsed && !searchActive;
        if(!active) grid.finishRange();
        ((View)status.getParent()).setVisibility((searchActive || (active&&compactHeight))?View.GONE:View.VISIBLE);
        header.setVisibility(!active && up?View.VISIBLE:View.GONE);
        selectionBar.setVisibility(active?View.VISIBLE:View.GONE);
        batchScroll.setVisibility(active && !searchActive?View.VISIBLE:View.GONE);
        categories.setVisibility(!active && up?View.VISIBLE:View.GONE);
        bottomTabs.setVisibility(searchActive || (compactHeight && active)?View.GONE:View.VISIBLE);
        boolean browsing=mode.equals("All PDFs") || mode.equals("Library");
        int target=PdfDailyGoal.goal(this);
        boolean showGoal=target>0 && up && !active && browsing && !compactHeight && search.length()==0;
        goalRow.setVisibility(showGoal?View.VISIBLE:View.GONE);
        if(showGoal) {
            int pages=PdfDailyGoal.count(this);
            goalText.setText((pages>=target?"Goal reached · ":"Today · ")+Math.min(target,pages)+" / "+target+" pages");
        }
        boolean resume=up && tree!=null && !lostGrant && !compactHeight && !active && browsing && subject.equals("All") && folderFilter==null
                && filter.equals("All files") && search.length()==0 && resumeStrip.getChildCount()>1;
        resumeScroll.setVisibility(resume?View.VISIBLE:View.GONE);
        grid.selecting=active;
        grid.swipe.setEnabled(!session.merging && !active);
        if(!scanning) grid.swipe.setRefreshing(false);
        loading.setVisibility(scanning?View.VISIBLE:View.GONE);
        scanLabel.setVisibility(scanning?View.VISIBLE:View.GONE);
        if(scanning) scanLabel.setText(scanStatus);
    }
    private void saveQuery() {
        String q=search.getText().toString().trim();
        if(q.isEmpty() || q.length()>150) return;
        queries.remove(q); queries.add(0,q);
        while(queries.size()>6) queries.remove(6);
        prefs().edit().putString("queries",new org.json.JSONArray(queries).toString()).apply();
    }
    private void showQueries() {
        if(historyScroll==null) return;
        historyStrip.removeAllViews();
        boolean show=search.hasFocus()&&search.length()==0&&!queries.isEmpty();
        historyScroll.setVisibility(show?View.VISIBLE:View.GONE);
        if(!show) return;
        for(String value:queries) historyStrip.addView(u.action(value,RECENT,u.text,()->{
            search.setText(value); search.setSelection(value.length()); closeInput();
        }));
        historyStrip.addView(u.action("Clear history",DELETE,u.amber,()->{
            queries.clear(); prefs().edit().remove("queries").apply(); showQueries();
        }));
    }
    private void resumeCards() {
        resumeStrip.removeAllViews();
        if(compactHeight) return;
        TextView heading=u.label("Continue\nreading",14,u.text);
        heading.setTypeface(MEDIUM);heading.setPadding(dp(8),0,dp(12),0);
        resumeStrip.addView(heading);
        for(String id:recent) {
            if(read.contains(id)||unread.contains(id)||excluded(id)) continue;
            Item f=recentItem(id);
            LinearLayout card=u.row();
            card.setBackground(u.touch(u.panel));
            card.setPadding(dp(6),dp(6),dp(8),dp(6));
            PdfCards.Thumbnail cover=new PdfCards.Thumbnail(u);
            if(showCovers) {
                cover.bind(f,false,0,n->{});
                card.addView(cover,dp(42),dp(54));
            }
            LinearLayout body=u.column();body.setPadding(dp(8),0,0,0);
            TextView label=u.label(f.name,13,u.text);
            label.setMaxLines(2); label.setEllipsize(TextUtils.TruncateAt.END); label.setTypeface(MEDIUM);
            body.addView(label);
            body.addView(u.label("Page "+(PdfReaderSettings.lastPage(this,id)+1),12,u.accent));
            card.addView(body,u.flex());
            card.setOnClickListener(v->launch(f,-1));
            card.setOnLongClickListener(v->{toggleItem(f);return true;});
            LinearLayout.LayoutParams slot=new LinearLayout.LayoutParams(dp(188),dp(70));
            slot.setMargins(0,dp(4),dp(8),dp(4));
            resumeStrip.addView(card,slot);
            if(resumeStrip.getChildCount()>6) break;
        }
    }
    private boolean excluded(String id) {
        for(String key:excludedFolders) if(id.startsWith(key+"/")) return true;
        return false;
    }
    private Item recentItem(String id) {
        Item found=index==null?null:index.items.get(id);
        return found!=null?found:new Item(id,PdfRecentHistory.name(this,id),null,false,-1,0);
    }
    private Button addFolderChip(String label,boolean active,Runnable run) {
        Button chip=new Button(this);
        chip.setAllCaps(false); chip.setText(label); chip.setTextSize(14);
        chip.setTypeface(active?MEDIUM:Typeface.SANS_SERIF);
        chip.setTextColor(active?u.accent:u.muted); chip.setSelected(active);
        chip.setMinWidth(dp(48)); chip.setMinHeight(dp(48));
        chip.setSingleLine(); chip.setPadding(dp(14),0,dp(14),0);
        chip.setBackground(new android.graphics.drawable.InsetDrawable(u.touch(active?u.active:0),0,dp(6),0,dp(6)));
        chip.setOnClickListener(v->run.run());
        folderStrip.addView(chip,WRAP,dp(48));
        return chip;
    }
    private void renderFolderStrip() {
        if(folderStrip==null) return;
        folderStrip.removeAllViews();
        for(String label:PdfCatalog.SUBJECTS) addFolderChip(label,label.equals(subject),()->{
            subject=label; renderFolderStrip(); refresh(); grid.list.scrollToPosition(0);
        });
    }
    private void manageFolders() {
        DocumentUi.Sheet sheet=u.new Sheet("Folders");
        sheet.add("Browse folders",FOLDER,()->navigate("Folder"));
        sheet.add("All device PDFs",LIBRARY,this::requestStorage);
        sheet.add("Add a folder",PLUS,this::chooseTree);
        sheet.add("Select folders for PDF tools",SELECT,this::pickFolders);
        if(automaticStorage) sheet.add("Hide or restore folders",HIDE,this::chooseHiddenFolders);
        if(!shortcuts.all().isEmpty()) {
            sheet.add("Remove saved folder",DELETE,u.amber,this::manageShortcuts);
            sheet.divider();
            for(String uri:shortcuts.all()) sheet.add(shortcuts.label(uri),FOLDER,()->selectFolder(uri));
        }
        if(index!=null && !index.automaticFolders.isEmpty()) {
            sheet.divider();
            sheet.add("Filter by folder ("+index.automaticFolders.size()+")",SEARCH,()->{
                List<String> keys=new ArrayList<>(index.automaticFolders.keySet());
                Collections.sort(keys,String.CASE_INSENSITIVE_ORDER);
                String[] labels=new String[keys.size()];
                for(int i=0;i<labels.length;i++) labels[i]=automaticStorage?relative(keys.get(i)):index.automaticFolders.get(keys.get(i));
                new AlertDialog.Builder(this).setTitle("Folder and subfolders")
                        .setItems(labels,(d,n)->filterByFolder(keys.get(n))).show();
            });
        }
        sheet.show();
    }
    private void filterByFolder(String key) {
        folderFilter = key;
        mode = "All PDFs";
        filter = "All files";
        search.setText("");
        renderFolderStrip();
        refresh();
    }

    private void selectFolder(String uri){
        if(closed)return;
        try{
            DocumentFile selected=DocumentFile.fromTreeUri(this,Uri.parse(uri));
            if(selected==null)throw new IllegalArgumentException("Invalid storage folder");
            automaticStorage=false;folderFilter=null;index=null;
            shortcuts.activate(uri);tree=selected;currentFolder=null;mode="All PDFs";filter="All files";
            scanGeneration++;scanning=true;index=null;
            search.setText("");renderFolderStrip();refresh();scan();
        }catch(Exception e){Toast.makeText(this,"Unable to access folder; add it again",Toast.LENGTH_LONG).show();}
    }
    private void manageShortcuts(){
        List<String> roots=shortcuts.all();
        if(roots.isEmpty()){chooseTree();return;}
        String[] labels=new String[roots.size()];
        for(int i=0;i<roots.size();i++)labels[i]=shortcuts.label(roots.get(i));
        new AlertDialog.Builder(this).setTitle("Remove a folder shortcut").setItems(labels,(d,i)->{
            String uri=roots.get(i);
            new AlertDialog.Builder(this).setTitle("Remove "+labels[i]+"?")
                .setMessage("Only the shortcut is removed. Your PDFs remain untouched.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(a,b)->{
                    boolean active=uri.equals(shortcuts.active());shortcuts.remove(uri);renderFolderStrip();
                    if(active && !automaticStorage){
                        String next=shortcuts.active();
                        if(next!=null)selectFolder(next);
                        else {scanGeneration++;scanning=false;tree=null;currentFolder=null;index=null;refresh();}
                    }
                }).show();
        }).setNegativeButton("Close",null).show();
    }
    private void pickPdf(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, selection.active);
        try{startActivityForResult(i,PICK_PDF);}catch(Exception e){Toast.makeText(this,"PDF picker unavailable",Toast.LENGTH_LONG).show();}
    }
    private void chooseTree(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(i,PICK_TREE);}catch(Exception e){Toast.makeText(this,"Storage picker unavailable",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(copies.result(request,result,data)) return;
        if(request==RESTORE_COPY) {
            String id=trashId; trashId=null;
            if(id!=null && result==RESULT_OK && data!=null && data.getData()!=null) restoreTrash(id,data.getData());
            return;
        }
        if(request==DESTINATION) {
            if(result==RESULT_OK && data!=null && data.getData()!=null) pickedDestination(data);
            else session.pending=null;
            return;
        }
        if (request == SAVE_MERGE) {
            if (result == RESULT_OK && data != null && data.getData() != null) {
                if (selection.size() >= 2) merge(data.getData());
                else message("Selection expired. Select your PDFs again.");
            }
            return;
        }
        if (request == STUDY_TOOLS) {
            if (result == RESULT_OK && data != null && data.hasExtra("go_to_page") && toolsId != null)
                launch(new Item(toolsId, "PDF", null, false, 0, 0), data.getIntExtra("go_to_page", 0));
            toolsId = null;
            return;
        }
        if(request==STORAGE_ACCESS){if(hasStorageAccess())useAutomaticStorage();else Toast.makeText(this,"Storage access not granted; you can choose a folder instead.",Toast.LENGTH_LONG).show();return;}
        if (result == RESULT_OK && data != null && request == PICK_PDF && selection.active) {
            addPickedPdfs(data);
            return;
        }
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(request==PICK_PDF){
            Uri uri=data.getData();
            try{getContentResolver().takePersistableUriPermission(uri,data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
            PdfViewerLauncher.open(this,uri.toString(),-1);
            return;
        }
        if(request!=PICK_TREE)return;
        Uri uri=data.getData();
        try{
            int flags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            getContentResolver().takePersistableUriPermission(uri,flags);
            selectFolder(uri.toString());
        }catch(Exception e){Toast.makeText(this,"Storage access failed: "+e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void addPickedPdfs(Intent data) {
        Set<Uri> uris = new LinkedHashSet<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        } else uris.add(data.getData());
        int flags = data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION;
        actionsIo.execute(() -> {
            List<Item> added = new ArrayList<>();
            for (Uri uri : uris) {
                if (uri == null || !"content".equals(uri.getScheme())) continue;
                try {
                    if (flags != 0) getContentResolver().takePersistableUriPermission(uri, flags);
                } catch (RuntimeException temporary) { /* A transient grant also works for this merge. */ }
                try {
                    DocumentFile doc = DocumentFile.fromSingleUri(this, uri);
                    String name = doc == null ? null : doc.getName();
                    if (name != null && (PdfIndex.pdf(name) || "application/pdf".equals(doc.getType())))
                        added.add(new Item(uri.toString(), name, null, false, doc.length(), doc.lastModified()));
                } catch (RuntimeException ignored) { }
            }
            runOnUiThread(() -> {
                if (closed || !selection.active || session.merging) return;
                List<Item> files = selection.files();
                files.addAll(added);
                selection.replace(files);
                if (added.size() != uris.size()) message("Some selected files are unavailable or not PDFs");
                updateSelection();
            });
        });
    }

    private long scanStarted, scanMillis;
    private void scan() {
        if (closed) return;
        if (tree == null) { scanning=false;refresh();return; }
        stopIndex();
        lostGrant=false;
        scanStarted = SystemClock.elapsedRealtime();
        scanStatus="Scanning folders…";
        priorIds=index!=null&&!scanning?index.items.keySet():null;
        final int generation = ++scanGeneration;
        scanning = true;
        updateSelection();
        final boolean auto = automaticStorage, hidden = showHidden, apps = includeApps;
        final Set<String> excluded = new HashSet<>(excludedFolders);
        final Uri root = tree.getUri();
        final String label = auto ? "Internal storage" : shortcuts.label(root.toString());
        io.execute(() -> {
            PdfIndex.Listener listener = new PdfIndex.Listener() {
                public boolean cancelled() {
                    return closed || generation != scanGeneration || Thread.currentThread().isInterrupted();
                }

                public void partial(PdfIndex snapshot) {
                    runOnUiThread(() -> {
                        if (!closed && generation == scanGeneration && scanning) publish(snapshot, false);
                    });
                }
            };
            if (listener.cancelled()) return;
            try {
                PdfIndex found = auto
                        ? PdfIndex.local(new File(root.getPath()), hidden, apps, excluded, listener)
                        : GrantedPdfScanner.scan(getContentResolver(), root, label, hidden, listener);
                runOnUiThread(() -> {
                    if (!closed && generation == scanGeneration) publish(found, true);
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    if (closed || generation != scanGeneration) return;
                    scanning = false;
                    index = null; lostGrant=true;userScan=false;
                    refresh();
                    message("Cannot list this folder. Check access or choose it again.");
                });
            }
        });
    }


    private void rescan() {
        if(tree==null || lostGrant) {
            grid.swipe.setRefreshing(false);
            if(lostGrant&&!automaticStorage) chooseTree(); else requestStorage();
            return;
        }
        userScan=true;
        scan();
    }
    private void publish(PdfIndex result,boolean complete) {
        scanStatus="Scanning · "+result.fileCount+" PDFs · "+result.visitedFolders+" / "+result.folderCount+" known folders";
        if(!complete && priorIds!=null) {
            scanLabel.setText(scanStatus);
            return; // Keep the previous list stable during manual refresh.
        }
        index=result;
        scanning=!complete;
        if(pinnedFolder!=null) {
            Item requested=result.items.get(pinnedFolder);
            if(requested!=null && requested.directory && !excluded(pinnedFolder)) {
                currentFolder=pinnedFolder; mode="Folder"; folderFilter=null;
                pinnedFolder=null;
            } else if(complete) {
                pinnedFolder=null;
                message("Folder unavailable. Check access and scan exclusions.");
            }
        }
        if(currentFolder==null || (complete && !result.items.containsKey(currentFolder))) currentFolder=result.root;
        if(complete && folderFilter!=null && !result.items.containsKey(folderFilter)) folderFilter=null;
        if(complete) {
            scanMillis = SystemClock.elapsedRealtime() - scanStarted;
            lostGrant=result.incomplete && result.fileCount==0;
            if(lostGrant) { PdfCovers.clearMemory(); selection.clear(); }
            if(userScan) {
                int count=0;
                for(Item item:result.items.values()) if(!item.directory && (priorIds==null||!priorIds.contains(item.id))) count++;
                snack("+"+count+" new PDFs · "+result.fileCount+" found"+(result.incomplete?" · Partial scan":""));
            }
            priorIds=null;
            userScan=false;
            resumeCards();
            startIndex();
        }
        refresh();
    }
    private Set<String> priorIds;
    private String scopeKey() {
        if(folderFilter!=null) return folderFilter;
        if(mode.equals("Folder") && currentFolder!=null) return currentFolder;
        return !automaticStorage && tree!=null ? tree.getUri().toString() : "";
    }
    private String layoutKey(String key) { return scope==null||scope.isEmpty()?key:key+":"+scope; }
    private void setLayout() {
        String key=scopeKey();
        if(!key.equals(scope)) {
            scope=key;
            layout=PdfCatalog.layout(safeString(layoutKey("layout"),safeString("layout","List")));
            desiredColumns=safeInt(layoutKey("columns"),safeInt("columns",0));
        }
        int width=Math.max(80,getResources().getConfiguration().screenWidthDp-16);
        int columns=PdfCatalog.columns(layout,desiredColumns,width);
        if(grid.layout.getSpanCount()!=columns) grid.layout.setSpanCount(columns);
        cards.configure(layout,showCovers,folderPreview,selection.active,hideRead,width/columns);
    }
    private void updateSelection() { refresh(); }
    private String formatSize(long bytes) {
        return bytes<0?"Size unknown":android.text.format.Formatter.formatShortFileSize(this,bytes);
    }
    private void selectionSummary() {
        boolean active=selection.active, available=!session.merging&&!session.busy;
        select.setEnabled(available);
        if(!active) return;
        long total=0; int unknown=0;
        for(Item file:selection.files()) {
            Item current=index==null?null:index.items.get(file.id);
            long bytes=current!=null?current.size:file.size;
            if(bytes<0 || (bytes==0 && current==null)) unknown++; else total+=bytes;
        }
        countLabel.setText(session.merging?"Merging PDFs…":selection.size()+" selected · "+formatSize(total)
                +(unknown>0?" + "+unknown+" unknown":""));
        mergeButton.setEnabled(selection.size()>1 && available);
        toolsButton.setEnabled(selection.size()>0 && available);
        mergeButton.setAlpha(mergeButton.isEnabled()?1:.46f);
        toolsButton.setAlpha(toolsButton.isEnabled()?1:.46f);
        selectAll.setEnabled(available && !shown.isEmpty() && (!scanning||mode.equals("Recent")));
        boolean all=!shown.isEmpty();
        for(Item item:shown) {
            if(item.directory ? !selectedParents.contains(item.id):!selection.contains(item.id)) { all=false;break; }
        }
        selectAll.setChecked(all);
        selectAll.setContentDescription(all?"Deselect all shown":"Select all shown");
    }
    private Set<String> selectedParents=Collections.emptySet();
    private void refresh() {
        if(grid==null || closed) return;
        visibility(); setLayout(); selectionSummary();
        int omit=safeInt("omit_tab",0);
        for(int n=0;n<tabLabels.size();n++) {
            TextView label=tabLabels.get(n);
            label.setVisibility(n>0 && n==omit?View.GONE:View.VISIBLE);
            boolean active=label.getContentDescription().equals(mode)||(mode.equals("All PDFs")&&n==0);
            int color=active?u.accent:u.muted;
            label.setTextColor(color);
            label.setBackground(u.touch(active?u.active:0));
            label.setSelected(active);
            label.setCompoundDrawablesRelativeWithIntrinsicBounds(null,u.icon(tabIcons[n],color,21),null,null);
        }
        String sort=currentSort();
        boolean up=currentAscending();
        sortLabel.setText(sort+(up?" ↑":" ↓"));
        boolean folders=mode.equals("Folder"), history=mode.equals("Recent");
        boolean stars=mode.equals("Favorites"), marked=mode.equals("Bookmarks");
        final int version=++resultVersion;
        final PdfIndex snapshot=index;
        final String parent=currentFolder, within=folderFilter, category=subject, state=filter;
        final PdfCatalog.Query query=new PdfCatalog.Query(search.getText().toString());
        final boolean hide=hideRead, fullText=indexText && !query.term.isEmpty();
        final boolean settled=!scanning;
        final Set<String> done=new HashSet<>(read), liked=new HashSet<>(favorites),
                fixed=new HashSet<>(pinned), reset=new HashSet<>(unread);
        final PdfSelection checked=new PdfSelection(id->PdfMerge.identity(PdfCovers.uri(id)));
        checked.replace(selection.files());
        final Map<String,Integer> pages=new HashMap<>(pageCounts);
        final Map<String,Long> times=new HashMap<>(opened);
        final List<Item> extras=new ArrayList<>();
        if(history||marked||stars) {
            Set<String> special=new LinkedHashSet<>(recent);
            if(stars) special.addAll(liked);
            for(String id:special) if(!excluded(id) && (history||snapshot==null||!snapshot.items.containsKey(id)))
                extras.add(recentItem(id));
        }
        if(queryWork!=null) queryWork.cancel(true);
        queryWork=results.submit(()->{
            try {
                Map<String,?> meta=prefs().getAll();
                Map<String,?> firstSeen=getSharedPreferences("pdf_first_seen",MODE_PRIVATE).getAll();
                SharedPreferences.Editor update=getSharedPreferences("pdf_first_seen",MODE_PRIVATE).edit();
                boolean baseline=firstSeen.isEmpty();
                long now=System.currentTimeMillis();
                Set<String> textHits=fullText?PdfTextIndex.search(this,query.term):Collections.emptySet();
                ArrayList<PdfCatalog.Row> rows=new ArrayList<>();
                List<Item> sources=new ArrayList<>(extras);
                if(!history && snapshot!=null) sources.addAll(snapshot.items.values());
                Set<String> allFolders=new HashSet<>();
                if(folders && checked.size()>0 && snapshot!=null) {
                    allFolders.addAll(snapshot.covers.keySet());
                    for(Item item:snapshot.items.values()) {
                        if(item.directory || checked.contains(item.id)) continue;
                        for(String p=item.parent;p!=null && allFolders.remove(p);) {
                            Item ancestor=snapshot.items.get(p);
                            p=ancestor==null?null:ancestor.parent;
                        }
                    }
                }
                boolean changed=false;
                for(Item f:sources) {
                    if(Thread.currentThread().isInterrupted()) return;
                    if(f.directory && (f.parent==null||!folders||snapshot==null||!snapshot.covers.containsKey(f.id))) continue;
                    Object stamp=firstSeen.get(f.id);
                    long when=stamp instanceof Long?(Long)stamp:
                            (baseline || f.parent==null ? Math.max(0,Math.min(now,f.modified)):now);
                    if(!f.directory && stamp==null && f.parent!=null && settled) {
                        update.putLong(f.id,when); changed=true;
                    }
                    if(folders && !Objects.equals(parent,f.parent)) continue;
                    if(within!=null && (snapshot==null || !snapshot.under(f,within))) continue;
                    if(stars && !liked.contains(f.id)) continue;
                    if(state.equals("Annotated") && !f.directory && !PdfInk.annotated(this,f.id)) continue;
                    if(marked && bookmarks(f.id).isEmpty()) continue;
                    String path=PdfCatalog.path(snapshot,f);
                    String subj=PdfNameRules.subject(f.name,path);
                    String tag=meta.get("tag:"+f.id) instanceof String?(String)meta.get("tag:"+f.id):PdfCatalog.suggestedTag(f.name);
                    int color=meta.get("tag_color:"+f.id) instanceof Integer?(Integer)meta.get("tag_color:"+f.id):
                            Arrays.asList(PdfCatalog.TAGS).indexOf(tag);
                    int progress=f.directory||reset.contains(f.id)?0:PdfReadingProgress.percent(this,f.id);
                    Integer count=pages.get(PdfCatalog.version(f));
                    Long time=times.get(f.id);
                    PdfCatalog.Row row=new PdfCatalog.Row(f,path,subj,tag,tagColor(color),progress,
                            count==null?0:count,when,time==null?0:time,done.contains(f.id),fixed.contains(f.id),
                            liked.contains(f.id),f.directory?allFolders.contains(f.id):checked.contains(f.id),
                            when>0 && now-when>=0 && now-when<PdfCatalog.DAY);
                    if(!f.directory && (!row.in(category)||!row.matchesState(state,hide))) continue;
                    if(query.matches(row,Collections.emptySet()) || textHits.contains(PdfCatalog.version(f))) rows.add(row);
                }
                if(changed && !Thread.currentThread().isInterrupted()) update.apply();
                Collections.sort(rows,PdfCatalog.comparator(sort,up));
                runOnUiThread(()->{
                    if(closed || version!=resultVersion) return;
                    cards.submitList(rows,()->{
                        if(closed || version!=resultVersion) return;
                        shown.clear();
                        for(PdfCatalog.Row row:rows) shown.add(row.file);
                        selectedParents=allFolders;
                        selectionSummary();
                        renderSummary();
                        grid.updateHandle();
                    });
                });
            } catch(RuntimeException e) {
                runOnUiThread(()->{ if(!closed && version==resultVersion) message("Could not filter this library. Try a rescan."); });
            }
        });
    }
    private void renderSummary() {
        Item folder=index==null?null:index.items.get(folderFilter!=null?folderFilter:currentFolder);
        String title=(mode.equals("Folder")||folderFilter!=null)&&folder!=null?folder.name:
                mode.equals("Library")?"All PDFs":mode;
        if(!filter.equals("All files")) title=filter;
        if(!subject.equals("All")) title=subject;
        status.setText(title+" · "+shown.size()+(index!=null&&index.incomplete?" · Partial scan":""));
        boolean canManage=mode.equals("Folder");
        status.setClickable(canManage);
        status.setFocusable(canManage);
        status.setTextColor(canManage?u.accent:u.muted);
        if(canManage) {
            status.append("  ▾");
            status.setContentDescription(status.getText()+" · Manage folders");
            status.setOnClickListener(v->manageFolders());
            status.setGravity(Gravity.CENTER_VERTICAL);
            status.setMinHeight(dp(48));
        } else {status.setOnClickListener(null); status.setClickable(false); status.setContentDescription(null);}
        boolean access=(tree==null||lostGrant) && !mode.equals("Recent");
        boolean restricted=!subject.equals("All")||search.length()>0||hideRead||!filter.equals("All files")||folderFilter!=null;
        String reason=access?"Choose a folder or grant PDF access":restricted?"No PDFs match your filters":
                mode.equals("Bookmarks")?"Bookmark a page to find it here":mode.equals("Favorites")?
                        "Tap the heart on a PDF to save it here":mode.equals("Recent")?"Recently opened PDFs will appear here":"No PDFs in this folder";
        grid.empty(shown.isEmpty() && !scanning,access,reason,access?"Grant access":
                restricted?"Clear filters":"Browse library",()->{
            if(access) { if(lostGrant&&!automaticStorage) chooseTree(); else requestStorage(); }
            else if(restricted) clearFilters(); else navigate("Library");
        });
    }
    private void clearFilters() {
        filter="All files"; subject="All"; folderFilter=null; search.setText("");
        if(hideRead) { hideRead=false; prefs().edit().putBoolean("hide_read",false).apply(); }
        closeInput(); renderFolderStrip(); refresh();
    }
    private void snack(String msg) { Snackbar.make(screen,msg,Snackbar.LENGTH_SHORT).show(); }
    private void undo(String msg,Runnable restore) {
        Snackbar.make(screen,msg,6500).setAction("Undo",v->restore.run()).show();
    }
    private void toggleFavorite(Item file) {
        grid.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if(!favorites.add(file.id)) favorites.remove(file.id);
        save("favorites",favorites); refresh();
    }
    private void hideFolder(String key) {
        if(key==null||index==null||index.root.equals(key)||!automaticStorage||session.merging) return;
        excludedFolders.add(key); applyExclusions();
        undo("Folder hidden",()->{ excludedFolders.remove(key); applyExclusions(); });
    }
    private void mark(List<Item> files,boolean complete) {
        Set<String> old=new HashSet<>(read),wasUnread=new HashSet<>(unread);
        for(Item item:files) {
            if(complete) { read.add(item.id); unread.remove(item.id); }
            else { read.remove(item.id); unread.add(item.id); }
        }
        save("read",read);save("unread",unread);
        selection.clear();resumeCards();refresh();
        undo(files.size()+(complete?" marked read":" marked unread"),()->{
            for(Item item:files) {
                if(old.contains(item.id)) read.add(item.id); else read.remove(item.id);
                if(wasUnread.contains(item.id)) unread.add(item.id); else unread.remove(item.id);
            }
            save("read",read);save("unread",unread);resumeCards();refresh();
        });
    }

    private void stopIndex() {
        indexGeneration++;
        if(indexWork!=null) indexWork.cancel(true);
        indexLabel.setVisibility(View.GONE);
    }
    private void startIndex() {
        stopIndex();
        if(!indexText && safeBoolean("text_cache_used",false)) {
            indexing.execute(()->{
                try { PdfTextIndex.clear(this); prefs().edit().remove("text_cache_used").apply(); }
                catch(RuntimeException ignored) {}
            });
        }
        if(index==null || scanning || closed) return;
        boolean count=currentSort().equals("Page count") || order.equals("Page count") || safeString("recent_sort","").equals("Page count");
        boolean text=indexText;
        if(!count&&!text) return;
        if(text) prefs().edit().putBoolean("text_cache_used",true).apply();
        PdfIndex source=index;
        int ticket=indexGeneration;
        Set<String> existing=new HashSet<>(pageCounts.keySet());
        indexLabel.setVisibility(View.VISIBLE);
        indexLabel.setText("Preparing offline PDF metadata…");
        indexWork=indexing.submit(()->{
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            int done=0, failed=0;
            Map<String,Integer> counts=new HashMap<>();
            try(PdfTextIndex db=text?new PdfTextIndex(this):null) {
                for(Item file:source.items.values()) {
                    if(closed||ticket!=indexGeneration||Thread.currentThread().isInterrupted()) return;
                    if(file.directory) continue;
                    if(count && !existing.contains(PdfCatalog.version(file))) {
                        counts.put(PdfCatalog.version(file),PdfCovers.count(this,file.id));
                    }
                    if(db!=null && !db.add(file)) failed++;
                    done++;
                    if(done==1 || done%16==0 || done==source.fileCount) {
                        int progress=done;
                        Map<String,Integer> batch=new HashMap<>(counts);
                        counts.clear();
                        runOnUiThread(()->{
                            if(closed||ticket!=indexGeneration) return;
                            pageCounts.putAll(batch);
                            indexLabel.setText((text?"Indexing text":"Counting pages")+" · "+progress+" / "+source.fileCount);
                            if(search.length()>0||count) refresh();
                        });
                    }
                }
            } catch(RuntimeException unavailable) { failed++; }
            int skipped=failed;
            runOnUiThread(()->{
                if(closed || ticket!=indexGeneration) return;
                indexLabel.setVisibility(View.GONE);
                if(skipped>0) snack("Some PDFs could not be indexed");
                refresh();
            });
        });
    }
    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private String relative(String path) {
        String prefix = index == null ? "" : index.root + File.separator;
        return path.startsWith(prefix) ? path.substring(prefix.length()) : path;
    }

    private void folderOptions(String key) {
        Item folder = index == null ? null : index.items.get(key);
        if (folder == null) return;
        String[] labels = automaticStorage
                ? new String[]{"Open folder", "Select PDFs including subfolders", "Pin folder to home screen", "Hide from library"}
                : new String[]{"Open folder", "Select PDFs including subfolders", "Pin folder to home screen"};
        long bytes=0;
        int count=0;
        for(Item child:index.items.values()) if(!child.directory && index.under(child,key)) {
            count++; bytes+=Math.max(0,child.size);
        }
        new AlertDialog.Builder(this).setTitle(folder.name+" · "+count+" PDFs · "+formatSize(bytes)).setItems(labels, (d, n) -> {
            if (n == 0) open(folder);
            if (n == 1) toggleItem(folder);
            if (n == 2) shortcut(folder);
            if (n == 3) {
                hideFolder(key);
            }
        }).setNegativeButton("Cancel", null).show();
    }

    private void chooseHiddenFolders() {
        if (index == null && excludedFolders.isEmpty()) { message("Wait for PDF folders to load"); return; }
        Set<String> keys = new TreeSet<>(excludedFolders);
        if (index != null) keys.addAll(index.automaticFolders.keySet());
        List<String> paths = new ArrayList<>(keys);
        String[] labels = new String[paths.size()];
        boolean[] checked = new boolean[paths.size()];
        for (int n = 0; n < paths.size(); n++) {
            labels[n] = relative(paths.get(n));
            checked[n] = excludedFolders.contains(paths.get(n));
        }
        new AlertDialog.Builder(this).setTitle("Hide checked folders · files stay on device")
                .setMultiChoiceItems(labels, checked, (dialog, n, value) -> checked[n] = value)
                .setPositiveButton("Apply", (d, w) -> {
                    excludedFolders.clear();
                    for (int n = 0; n < paths.size(); n++) if (checked[n]) excludedFolders.add(paths.get(n));
                    applyExclusions();
                }).setNeutralButton("Restore all", (d, w) -> {
                    excludedFolders.clear();
                    applyExclusions();
                }).setNegativeButton("Cancel", null).show();
    }

    private void applyExclusions() {
        if (session.merging) return;
        save("excluded_folders", excludedFolders);
        selection.clear();
        folderFilter = null;
        currentFolder = null;
        index = null;
        renderFolderStrip();
        refresh();
        scan();
    }

    private boolean readyForFolders() {
        if (scanning) { message("Wait for the scan to finish before selecting entire folders."); return false; }
        if (index == null || index.fileCount == 0) { message("Open a PDF folder first."); return false; }
        return true;
    }

    private void pickFolders() {
        if (!readyForFolders() || session.merging) return;
        PdfIndex snapshot = index;
        ArrayList<String> roots = new ArrayList<>();
        ArrayList<String> labels = new ArrayList<>();
        for (Item item : snapshot.items.values()) {
            if (!item.directory || !snapshot.covers.containsKey(item.id)) continue;
            if (item.id.equals(snapshot.root) && automaticStorage) continue;
            if (!snapshot.automaticFolders.containsKey(item.id) && !item.id.equals(snapshot.root)) continue;
            roots.add(item.id);
            labels.add(automaticStorage ? relative(item.id) : item.name);
        }
        if (roots.isEmpty()) { message("Use All shown for PDFs in this location."); return; }
        LinkedHashSet<String> chosen = new LinkedHashSet<>();
        new AlertDialog.Builder(this).setTitle("Add folders including subfolders")
                .setMultiChoiceItems(labels.toArray(new String[0]), null, (d, n, checked) -> {
                    if (checked) chosen.add(roots.get(n)); else chosen.remove(roots.get(n));
                }).setPositiveButton("Add PDFs", (d, n) -> {
                    if (snapshot != index || chosen.isEmpty()) return;
                    List<Item> files = selection.files();
                    for (String folder : chosen) files.addAll(snapshot.contents(folder));
                    selection.replace(files);
                    updateSelection();
                }).setNegativeButton("Cancel", null).show();
    }

    private void toggleItem(Item item) {
        if (session.merging || session.busy) return;
        grid.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (item.directory && !readyForFolders()) return;
        selection.toggle(item.directory ? index.contents(item.id) : Collections.singletonList(item));
        updateSelection();
    }

    private void toggleShown() {
        if (session.merging || shown.isEmpty()) return;
        if (scanning && !mode.equals("Recent")) { message("Wait for all results or select individual PDFs."); return; }
        grid.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        List<Item> files = new ArrayList<>();
        for (Item item : shown) {
            if (item.directory && index==null) return;
            if (item.directory) files.addAll(index.contents(item.id));
            else files.add(item);
        }
        selection.toggle(files);
        updateSelection();
    }

    private TextView tool(String text,String description,Runnable run){
        TextView t=new TextView(this);t.setText(text);t.setTextColor(u.text);t.setTextSize(20);t.setGravity(Gravity.CENTER);t.setContentDescription(description);t.setOnClickListener(v->run.run());t.setFocusable(true);return t;
    }
    private String dateLabel(Item f){
        long time=f.modified;if(time<=0)return "Unknown date";
        java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyyMMdd",Locale.ROOT);
        String value=day.format(new Date(time));java.util.Calendar today=java.util.Calendar.getInstance();
        if(value.equals(day.format(today.getTime())))return "Today";today.add(java.util.Calendar.DATE,-1);
        if(value.equals(day.format(today.getTime())))return "Yesterday";
        return new java.text.SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(new Date(time));
    }

    private void options() {
        DocumentUi.Sheet sheet=u.new Sheet("PDF display options");
        LinearLayout panel=sheet.content;
        LinearLayout modes=u.row();
        String[] vectors={LIST,COMPACT,GRID,COVER};
        TextView sample=u.label("",14,u.accent);
        sample.setGravity(Gravity.CENTER); sample.setPadding(0,dp(6),0,dp(6));
        LinearLayout preview=u.row();
        preview.setGravity(Gravity.CENTER);
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        SeekBar slider=new SeekBar(this);
        slider.setMax(2); slider.setContentDescription("Grid columns, two to four");
        Runnable redraw=()->{
            int columns=grid.layout.getSpanCount();
            boolean multi=layout.equals("Grid")||layout.equals("Book Cover");
            sample.setText(layout+(multi?" · "+columns+" columns":""));
            preview.removeAllViews();
            int cells=multi?columns:1;
            for(int i=0;i<cells;i++) {
                LinearLayout tile=multi?u.column():u.row();
                tile.setGravity(Gravity.CENTER);
                tile.setBackground(u.shape(u.raised,8,0));
                if(!layout.equals("Condensed")&&showCovers) {
                    ImageView page=new ImageView(this);
                    page.setImageDrawable(u.icon(FILE,u.accent,20));
                    tile.addView(page,dp(26),dp(24));
                }
                tile.addView(u.label(multi?"PDF":"  Biology notes · 32 pages",12,u.text));
                LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(layout.equals("Condensed")?28:
                        layout.equals("Book Cover")?60:48),1);
                p.setMargins(dp(4),0,dp(4),0); preview.addView(tile,p);
            }
            for(int i=0;i<modes.getChildCount();i++) {
                boolean selected=layout.equals(PdfCatalog.LAYOUTS[i]);
                ImageView icon=(ImageView)modes.getChildAt(i);
                icon.setSelected(selected);
                icon.setBackground(u.touch(selected?u.active:0));
                icon.setImageDrawable(u.icon(vectors[i],selected?u.accent:u.muted,24));
            }
            slider.setVisibility(multi?View.VISIBLE:View.GONE);
            if(multi) slider.setProgress(Math.max(0,columns-2));
        };
        for(int i=0;i<vectors.length;i++) {
            String name=PdfCatalog.LAYOUTS[i];
            ImageView icon=u.iconButton(vectors[i],name,()->{
                layout=name;
                prefs().edit().putString(layoutKey("layout"),layout).apply();
                transition();refresh(); redraw.run();
            });
            modes.addView(icon,new LinearLayout.LayoutParams(0,dp(48),1));
        }
        modes.setBackground(u.shape(u.bg,12,0));
        panel.addView(modes);
        panel.addView(sample); panel.addView(preview);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
            public void onProgressChanged(SeekBar bar,int value,boolean user) {
                if(!user) return;
                desiredColumns=value+2;
                prefs().edit().putInt(layoutKey("columns"),desiredColumns).apply();
                transition(); refresh(); redraw.run();
            }
        });
        panel.addView(slider,FILL,dp(48));
        redraw.run();
        sheet.divider();
        String[] names={"Folder preview","Show hidden files","Show covers","Hide read books","Include app and cache folders","Search inside PDFs offline"};
        String[] keys={"folder_preview","hidden","covers","hide_read","include_apps","search_text"};
        boolean[] values={folderPreview,showHidden,showCovers,hideRead,includeApps,indexText};
        for(int i=0;i<names.length;i++) {
            if(i==4&&!automaticStorage) continue;
            int n=i;
            panel.addView(u.toggle(names[i],values[i],(v,on)->{
                prefs().edit().putBoolean(keys[n],on).apply();
                if(n==0) folderPreview=on;
                if(n==1) showHidden=on;
                if(n==2) showCovers=on;
                if(n==3) { hideRead=on; if(on&&filter.equals("Completed")) filter="All files"; }
                if(n==4) includeApps=on;
                if(n==5) { indexText=on; startIndex(); }
                if(n==1||n==4) scan();
                resumeCards();refresh();redraw.run();
            }));
        }
        TextView note=u.label("Indexes selectable text on this device while Documents is open. Turn off to clear the text index.",12,u.muted);
        note.setPadding(dp(12),0,dp(12),dp(4));panel.addView(note);
        sheet.divider();
        sheet.add("Images to PDF",FILE,copies::images);
        sheet.add("Unlock a PDF with its owner password",TOOLS,copies::unlock);
        sheet.add("Recycle bin · 30 days",DELETE,this::showTrash);
        sheet.add("Storage and scan info",INFO,this::storageInfo);
        sheet.add("Daily reading goal",BOOKMARK,this::chooseGoal);
        sheet.add("Customize bottom bar",SETTINGS,this::chooseTabs);
        int omit=safeInt("omit_tab",0);
        if(omit>0 && omit<tabLabels.size()) {
            String name=tabLabels.get(omit).getContentDescription().toString();
            sheet.add("Open "+name,tabIcons[omit],()->tabLabels.get(omit).performClick());
        }
        sheet.add("Open PDF from device",OPEN,this::pickPdf);
        sheet.add("Manage folders",FOLDER,this::manageFolders);
        sheet.add("Offline PDF organizer",TOOLS,this::organizer);
        sheet.divider();
        sheet.add("Reset to defaults",REFRESH,u.accent,()->{
            prefs().edit().remove("omit_tab").apply();
            PdfDailyGoal.set(this,0);
            layout="List"; desiredColumns=0; folderPreview=showCovers=true;
            includeApps=showHidden=hideRead=indexText=false; filter="All files";
            order="Name"; ascending=true;
            prefs().edit().putString(layoutKey("layout"),layout).putInt(layoutKey("columns"),0)
                    .putBoolean("folder_preview",true).putBoolean("covers",true)
                    .putBoolean("hidden",false).putBoolean("include_apps",false)
                    .putBoolean("hide_read",false).putBoolean("search_text",false)
                    .putString("sort",order).putBoolean("ascending",true)
                    .remove("recent_sort").remove("recent_up").apply();
            startIndex(); resumeCards(); refresh();scan();
        });
        sheet.show();
    }
    private void storageInfo() {
        Context app=getApplicationContext();
        actionsIo.execute(()->{
            long bytes=PdfCovers.diskSize(app);
            runOnUiThread(()->{
                if(closed || isFinishing()) return;
                String info=index==null?"No active index":index.fileCount+" PDFs · "+index.folderCount+" folders";
                info+="\n"+(scanning?"Scanning…":"Last scan  "+scanMillis+" ms");
                info+=String.format(Locale.getDefault(),"\nThumbnails  %.2f MB (%,d bytes)",bytes/1048576.0,bytes);
                info+="\n"+PdfDiagnostics.latest(app);
                new AlertDialog.Builder(this).setTitle("Storage and scan info").setMessage(info)
                    .setPositiveButton("Close",null).setNeutralButton("Clear thumbnail cache",(d,n)->
                        actionsIo.execute(()->{
                            long left=PdfCovers.clean(app);
                            runOnUiThread(()->{if(!closed) snack(left==0?"Thumbnail cache cleared":"Some thumbnails remain in use");});
                        })).show();
            });
        });
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_RUNNING_LOW) PdfCovers.clearMemory();
    }

    private void transition() {
        if(Build.VERSION.SDK_INT>=26 && !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        grid.list.animate().cancel();
        grid.list.setAlpha(.35f);
        grid.list.animate().alpha(1f).setDuration(210).start();
    }
    private String sortFolder() {
        return folderFilter != null ? folderFilter : mode.equals("Folder") ? currentFolder : null;
    }

    private String currentSort() {
        if (mode.equals("Recent")) return safeString("recent_sort","Last opened");
        return sortFolder() == null ? order : safeString("sort:"+sortFolder(),order);
    }

    private boolean currentAscending() {
        if (mode.equals("Recent")) return safeBoolean("recent_up",false);
        return sortFolder() == null ? ascending : safeBoolean("up:"+sortFolder(),ascending);
    }

    private void sortDialog() {
        DocumentUi.Sheet sheet=u.new Sheet("Sort and filter");
        boolean history=mode.equals("Recent");
        String current=currentSort();
        String folder=history?null:sortFolder();
        boolean up=currentAscending();
        for(String option:PdfCatalog.ORDERS) {
            boolean selected=current.equals(option);
            sheet.add(option+(selected?(up?"  ↑":"  ↓"):""),selected?SELECT:SORT,selected?u.accent:u.text,()->{
                boolean next=selected?!up:option.equals("Name");
                if(history) prefs().edit().putString("recent_sort",option).putBoolean("recent_up",next).apply();
                else if(folder!=null) prefs().edit().putString("sort:"+folder,option)
                        .putBoolean("up:"+folder,next).apply();
                else {
                    order=option; ascending=next;
                    prefs().edit().putString("sort",order).putBoolean("ascending",ascending).apply();
                }
                refresh();startIndex();
                grid.list.scrollToPosition(0);
            });
        }
        if(folder!=null) sheet.add("Use library order",REFRESH,()->{
            prefs().edit().remove("sort:"+folder).remove("up:"+folder).apply();
            refresh(); startIndex();
        });
        TextView note=u.label("Tap the active sort to reverse its direction.",13,u.muted);
        note.setPadding(dp(12),dp(4),dp(12),dp(4));sheet.content.addView(note);
        sheet.divider();
        for(String value:PdfCatalog.FILTERS) sheet.add(value,value.equals(filter)?SELECT:UNSELECT,
                ()->{filter=value;refresh();});
        sheet.show();
    }
    private void selectionTools() {
        List<Item> files=selection.files();
        if(files.isEmpty()||session.busy||session.merging) return;
        for(int i=0;index!=null && i<files.size();i++) {
            Item scanned=index.items.get(files.get(i).id);
            if(scanned!=null && !scanned.directory) files.set(i,scanned);
        }
        DocumentUi.Sheet sheet=u.new Sheet(files.size()+" selected");
        sheet.add("Search, notes or extract pages",TOOLS,()->{
            if(files.size()==1) { openTools(files.get(0)); return; }
            String[] names=new String[files.size()];
            for(int i=0;i<names.length;i++) names[i]=files.get(i).name;
            new AlertDialog.Builder(this).setTitle("Choose a PDF for study tools")
                    .setItems(names,(d,n)->openTools(files.get(n))).show();
        });
        if(files.size()==2) sheet.add("Pair these PDFs",LINK,()->pair(files.get(0),files.get(1)));
        sheet.add("Add to favorites",HEART,()->{
            for(Item f:files) favorites.add(f.id);
            save("favorites",favorites); selection.clear(); refresh();
        });
        sheet.add("Mark read",SELECT,()->mark(files,true));
        sheet.add("Mark unread",UNSELECT,()->mark(files,false));
        sheet.add("Share PDFs",SHARE,()->share(files,false));
        sheet.add("Copy to folder",COPY,()->destination(files,false,false));
        sheet.add("Move to folder",MOVE,()->destination(files,true,false));
        sheet.divider();
        sheet.add("Delete selected PDFs",DELETE,u.danger,()->confirmDelete(files));
        sheet.show();
    }
    private void share(List<Item> files,boolean external) {
        List<Item> requested=new ArrayList<>(files);
        Context app=getApplicationContext();
        actionsIo.execute(()->{
            try {
                for(Item item:requested) {
                    if(Thread.currentThread().isInterrupted()) return;
                    try(java.io.InputStream stream=app.getContentResolver().openInputStream(PdfCovers.uri(item.id))) {
                        if(stream==null || stream.read()<0) throw new java.io.IOException();
                    }
                }
                runOnUiThread(()->{if(!closed && !isFinishing()) sendReadable(requested,external);});
            } catch(Exception error) {
                runOnUiThread(()->{if(!closed) message("A selected PDF is missing, empty or inaccessible.");});
            }
        });
    }
    private void sendReadable(List<Item> files,boolean external) {
        if(files.isEmpty()) return;
        try {
            ArrayList<Uri> uris=new ArrayList<>();
            for(Item f:files) {
                Uri uri=PdfCovers.uri(f.id);
                if(uri==null) throw new SecurityException();
                if("file".equals(uri.getScheme())) {
                    File file=new File(uri.getPath());
                    if(!permittedLocal(DocumentFile.fromFile(file))) throw new SecurityException();
                    uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".provider",file);
                }
                if(!"content".equals(uri.getScheme())) throw new SecurityException();
                uris.add(uri);
            }
            Intent send=new Intent();
            if(external) send.setAction(Intent.ACTION_VIEW).setDataAndType(uris.get(0),"application/pdf");
            else if(uris.size()==1) send.setAction(Intent.ACTION_SEND).setType("application/pdf")
                    .putExtra(Intent.EXTRA_STREAM,uris.get(0));
            else send.setAction(Intent.ACTION_SEND_MULTIPLE).setType("application/pdf")
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris);
            ClipData clip=ClipData.newRawUri("PDF",uris.get(0));
            for(int i=1;i<uris.size();i++) clip.addItem(new ClipData.Item(uris.get(i)));
            send.setClipData(clip);send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser=Intent.createChooser(send,external?"Open PDF with":"Share PDFs");
            if(external && Build.VERSION.SDK_INT>=24)
                chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,new ComponentName[]{new ComponentName(this,ExternalPdfActivity.class)});
            startActivity(chooser);
        } catch(RuntimeException unavailable) { message("Unable to share. Check access or select fewer PDFs."); }
    }
    private void actions(Item f) {
        if(session.busy || session.merging) {message("Finishing file operation…");return;}
        if(f.directory) { folderOptions(f.id);return; }
        DocumentUi.Sheet sheet=u.new Sheet("PDF actions");
        LinearLayout row=u.row();
        PdfCards.Thumbnail cover=new PdfCards.Thumbnail(u);
        row.addView(cover,dp(72),dp(96));
        LinearLayout info=u.column(); info.setPadding(dp(12),0,dp(8),0);
        TextView name=u.label(f.name,16,u.text); name.setTypeface(MEDIUM); info.addView(name);
        String path=PdfCatalog.path(index,f);
        info.addView(u.label(formatSize(f.size)+"\n"+(path.isEmpty()?f.id:path),13,u.muted));
        int percent=read.contains(f.id)?100:unread.contains(f.id)?0:PdfReadingProgress.percent(this,f.id);
        TextView position=u.label(percent+"% read",13,u.accent);
        position.setPadding(0,dp(6),0,dp(4)); info.addView(position);
        info.addView(u.progress(percent),FILL,dp(4));
        row.addView(info,u.flex());
        cover.bind(f,false,0,count->{
            if(count>0) position.setText("Page "+Math.min(count,1+PdfReaderSettings.lastPage(this,f.id))+" of "+count+" · "+percent+"%");
            else position.setText("Preview unavailable · "+percent+"%");
        });
        sheet.content.addView(row);sheet.divider();
        List<Item> one=Collections.singletonList(f);
        sheet.add("Open",FILE,()->open(f));
        Item indexed=index==null?null:index.items.get(f.id);
        Item parent=indexed==null?null:index.items.get(indexed.parent);
        if(parent!=null && parent.directory) sheet.add("Open containing folder",FOLDER,()->{
            filter="All files"; subject="All"; open(parent); startIndex();
        });
        sheet.add("Open with another app",OPEN,()->share(one,true));
        sheet.add("Create a PDF copy",COPY,()->copies.show(f.id));
        sheet.add("Select for merge",MERGE,()->toggleItem(f));
        sheet.add("PDF tools",TOOLS,()->openTools(f));
        sheet.add(pinned.contains(f.id)?"Unpin":"Pin to top",PIN,()->{
            if(!pinned.add(f.id)) pinned.remove(f.id);save("pinned",pinned);refresh();
        });
        sheet.add(favorites.contains(f.id)?"Remove favorite":"Add favorite",HEART,()->toggleFavorite(f));
        sheet.add(read.contains(f.id)?"Mark unread":"Mark read",SELECT,()->mark(one,!read.contains(f.id)));
        sheet.add("Study tag",TAG,()->editTag(f));
        String related=safeString("pair:"+f.id,"");
        if(!related.isEmpty()) {
            sheet.add("Open paired PDF",LINK,()->launch(recentItem(related),-1));
            sheet.add("Unpair PDFs",CLOSE,()->{unlink(f.id);snack("PDFs unpaired");});
        } else sheet.add("Pair with another PDF",LINK,()->{toggleItem(f);snack("Select one more PDF, then tap Tools");});
        sheet.add("Share PDF",SHARE,()->share(one,false));
        sheet.add("Rename PDF",EDIT,()->rename(f));
        sheet.add("Copy to folder",COPY,()->destination(one,false,false));
        sheet.add("Move to folder",MOVE,()->destination(one,true,false));
        sheet.add("Add PDF to home screen",HOME,()->shortcut(f));
        sheet.add("File information",INFO,()->new AlertDialog.Builder(this).setTitle(f.name)
                .setMessage(formatSize(f.size)+"\n"+dateLabel(f)+"\n"+f.id).setPositiveButton("Close",null).show());
        sheet.divider();
        if(mode.equals("Recent")) sheet.add("Remove from Recent",RECENT,u.amber,()->{
            PdfRecentHistory.forget(this,f.id);readRecents();resumeCards();refresh();
        });
        if(automaticStorage && index!=null && f.parent!=null && !index.root.equals(f.parent))
            sheet.add("Hide this PDF’s folder",HIDE,u.amber,()->hideFolder(f.parent));
        sheet.add("Delete PDF",DELETE,u.danger,()->confirmDelete(one));
        sheet.show();
    }
    private int tagColor(int n) {
        int[] palette=light?new int[]{0xff075dae,0xff8b4000,0xff04724f,0xff6a34ae}:
                new int[]{0xff90c5ff,0xffffbc78,0xff6fe2bd,0xffd3acff};
        return n>=0&&n<4?palette[n]:u.accent;
    }
    private void editTag(Item file) {
        DocumentUi.Sheet sheet=u.new Sheet("Study tag");
        for(int i=0;i<4;i++) {
            int n=i;
            sheet.add(PdfCatalog.TAGS[n],TAG,tagColor(n),()->setTag(file,PdfCatalog.TAGS[n],n));
        }
        sheet.add("Custom tag",EDIT,()->{
            EditText input=new EditText(this); input.setHint("Tag name"); input.setSingleLine();
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(36)});
            int[] color={0};
            new AlertDialog.Builder(this).setTitle("Choose a tag colour").setView(input)
                    .setSingleChoiceItems(new String[]{"Blue","Orange","Green","Purple"},0,(d,n)->color[0]=n)
                    .setPositiveButton("Save",(d,n)->setTag(file,input.getText().toString().trim(),color[0]))
                    .setNegativeButton("Cancel",null).show();
        });
        sheet.add("Remove tag",CLOSE,()->setTag(file,"",0));sheet.show();
    }
    private void setTag(Item file,String name,int color) {
        prefs().edit().putString("tag:"+file.id,name).putInt("tag_color:"+file.id,color).apply();refresh();
    }
    private void unlink(String id) {
        String old=safeString("pair:"+id,"");
        SharedPreferences.Editor e=prefs().edit().remove("pair:"+id);
        if(!old.isEmpty() && safeString("pair:"+old,"").equals(id)) e.remove("pair:"+old);
        e.apply();
    }
    private void pair(Item a,Item b) {
        unlink(a.id);unlink(b.id);
        prefs().edit().putString("pair:"+a.id,b.id).putString("pair:"+b.id,a.id).apply();
        selection.clear();refresh();snack("PDFs paired · open either file’s menu to switch");
    }
    private void shortcut(Item f) {
        if(Build.VERSION.SDK_INT<26) {message("PDF shortcuts need Android 8 or newer");return;}
        try {
            android.content.pm.ShortcutManager manager=getSystemService(android.content.pm.ShortcutManager.class);
            if(manager==null || !manager.isRequestPinShortcutSupported()) {message("Launcher does not support pinned shortcuts");return;}
            Intent target;
            if(f.directory) {
                target=PdfQuickAccess.library(this,"Folder").putExtra("folder_shortcut",f.id);
                if(!automaticStorage && tree!=null) target.putExtra("shortcut_root",tree.getUri().toString());
            } else target=PdfViewerLauncher.intent(this,f.id,-1);
            android.content.pm.ShortcutInfo shortcut=new android.content.pm.ShortcutInfo.Builder(this,"pdf-"+PdfCovers.digest(f.id))
                    .setShortLabel(f.name).setLongLabel(f.name)
                    .setIcon(android.graphics.drawable.Icon.createWithResource(this,R.mipmap.ic_launcher))
                    .setIntent(target).build();
            if(!manager.requestPinShortcut(shortcut,null)) message("Shortcut request unavailable");
        } catch(RuntimeException e) { message("Could not request PDF shortcut"); }
    }
    private Map<Integer,String> bookmarks(String id) {
        TreeMap<Integer,String> pages=new TreeMap<>();
        for(Integer page:PdfStudyStorage.bookmarks(this,id)) pages.put(page,"Page "+(page+1));
        try {
            for(PdfBookmarks.Entry entry:PdfBookmarks.list(this,id))
                pages.put(entry.page,"Page "+(entry.page+1)+" · "+entry.title);
        } catch(RuntimeException ignored) {}
        return pages;
    }

    private void showTrash() {
        Context app=getApplicationContext();
        actionsIo.execute(()->{
            List<PdfTrash.Record> records=PdfTrash.list(app);
            runOnUiThread(()->{
                if(closed || isFinishing()) return;
                if(records.isEmpty()) {message("Recycle bin is empty");return;}
                ArrayAdapter<PdfTrash.Record> adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,records);
                new AlertDialog.Builder(this).setTitle("Restore a copy · kept 30 days")
                        .setAdapter(adapter,(d,n)->{
                            PdfTrash.Record record=records.get(n);
                            trashId=record.key;
                            try {
                                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf")
                                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,record.name),RESTORE_COPY);
                            } catch(RuntimeException unavailable) { trashId=null; message("No file picker available"); }
                        }).setNegativeButton("Close",null).show();
            });
        });
    }

    private void restoreTrash(String id,Uri dest) {
        Context app=getApplicationContext();
        actionsIo.execute(()->{
            try {
                PdfTrash.restore(app,id,dest);
                runOnUiThread(()->{ if(!closed) {message("Restored and verified the PDF");scan();} });
            } catch(Exception | OutOfMemoryError failure) {
                runOnUiThread(()->{if(!closed) message("Cannot restore. Choose a new empty PDF with enough free space.");});
            }
        });
    }

    private void confirmDelete(List<Item> items) {
        if(session.merging || session.busy || items.isEmpty()) return;
        List<Item> files=new ArrayList<>(items);
        String first=files.size()==1?files.get(0).name:files.size()+" selected PDFs";
        new AlertDialog.Builder(this).setTitle("Move "+first+" to the recycle bin?")
                .setMessage("After 8 seconds, verified copies are kept privately for 30 days and originals are removed. Uninstalling the app clears the bin.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Move to bin",(dialog,n)->{
                    Snackbar bar=Snackbar.make(screen,"Move to bin · "+files.size()+" PDF(s) in 8 seconds",8000);
                    bar.setAction("Undo",v->snack("Deletion cancelled"));
                    bar.addCallback(new Snackbar.Callback(){
                        @Override public void onDismissed(Snackbar b,int event) {
                            // Rotation, leaving the screen and replacing a snackbar cancel the pending operation.
                            if(event==DISMISS_EVENT_TIMEOUT && !closed && hasWindowFocus() && !isFinishing())
                                runFiles(files,null,false,false);
                        }
                    });
                    bar.show();
                }).show();
    }
    private void destination(List<Item> files,boolean move,boolean organize) {
        if(session.busy||session.merging||files.isEmpty()) return;
        session.pending=new ArrayList<>(files); session.move=move; session.organize=organize;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                |Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent,DESTINATION); }
        catch(RuntimeException e) {session.pending=null; message("No folder picker available");}
    }
    private void pickedDestination(Intent data) {
        List<Item> files=session.pending;
        session.pending=null;
        if(files==null) {message("Select the PDFs again");return;}
        Uri uri=data.getData();
        boolean move=session.move, organize=session.organize;
        try {
            int flags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            getContentResolver().takePersistableUriPermission(uri,flags);
            DocumentFile folder=DocumentFile.fromTreeUri(this,uri);
            if(folder==null) throw new IllegalArgumentException();
            String action=move?"Move":"Copy";
            String detail=move?"Originals are removed only after verifying each copy. ":"";
            new AlertDialog.Builder(this).setTitle(action+" "+files.size()+" PDF(s) to "+shortcuts.label(uri.toString())+"?")
                    .setMessage(detail+"Existing file names are skipped."+(organize?" Subject folders will be created here.":""))
                    .setPositiveButton(action,(d,n)->runFiles(files,folder,move,organize))
                    .setNegativeButton("Cancel",null).show();
        } catch(RuntimeException ex) { message("Choose a writable folder with persistent access."); }
    }
    private void runFiles(List<Item> files,DocumentFile target,boolean move,boolean organize) {
        if(session.merging || session.busy) {message("A file operation is in progress");return;}
        Session job=session;
        job.busy=true; selectionSummary();
        stopIndex();
        PdfIndex source=index;
        String action=target==null?"moved to recycle bin":move?"moved":"copied";
        snack("Processing "+files.size()+" PDF(s)…");
        PdfFileOps ops=new PdfFileOps(this);
        actionsIo.execute(()->{
            Map<Item,String> success=new LinkedHashMap<>();
            Map<String,Boolean> metadataMoved=new HashMap<>();
            int metadataFailures=0;
            Map<String,DocumentFile> folders=new HashMap<>();
            for(Item file:files) {
                try {
                    if(target==null) {
                        PdfTrash.trash(getApplicationContext(),file,ops);
                        success.put(file,null);
                        PdfRecentHistory.forget(this,file.id);
                        continue;
                    }
                    DocumentFile to=target;
                    if(organize) {
                        String category=PdfNameRules.subject(file.name,PdfCatalog.path(source,file));
                        if(!Arrays.asList("Biology","Physics","Chemistry").contains(category)) continue;
                        if(!folders.containsKey(category)) {
                            DocumentFile child=target.findFile(category);
                            if(child==null) child=target.createDirectory(category);
                            folders.put(category,child);
                        }
                        to=folders.get(category);
                    }
                    String newId=ops.transfer(file,to,move);
                    success.put(file,newId);
                    if(move) {
                        boolean complete=moveMetadata(file,newId,file.name);
                        metadataMoved.put(file.id,complete);
                        if(!complete) metadataFailures++;
                    }
                } catch(Exception denied) { /* Keep remaining originals and count each failure. */ }
            }
            PdfCovers.clearMemory();
            final int metadataFailureCount = metadataFailures;
            runOnUiThread(()->{
                job.busy=false;
                PdfManagerActivity owner=job.owner.get();
                int skipped=files.size()-success.size();
                String report=success.size()+" "+action
                        +(skipped>0?" · "+skipped+" skipped or failed. Check access and destination.":"")
                        +(metadataFailureCount>0?" · "+metadataFailureCount+" moved file(s) have incomplete reading-data migration; old library associations were retained.":"");
                if(owner==null || owner.closed) {Toast.makeText(getApplicationContext(),report,Toast.LENGTH_LONG).show();return;}
                for(Map.Entry<Item,String> entry:success.entrySet()) {
                    String oldId=entry.getKey().id;
                    if(target==null) owner.updateIds(oldId,null);
                    else if(move && Boolean.TRUE.equals(metadataMoved.get(oldId)))
                        owner.updateIds(oldId,entry.getValue());
                }
                owner.selection.clear(); owner.readRecents(); owner.resumeCards();owner.refresh();owner.scan();
                owner.message(report);
            });
        });
    }
    private boolean migrateMetadataStep(String label, Runnable migration) {
        try {
            migration.run();
            return true;
        } catch (RuntimeException unavailable) {
            android.util.Log.w("PdfManager", "Could not migrate " + label, unavailable);
            return false;
        }
    }

    private boolean moveMetadata(Item file,String newId,String name) {
        boolean complete = true;
        complete &= migrateMetadataStep("reading options", () -> {
            if (!PdfReadingOptions.moved(this,file.id,newId)) {
                throw new IllegalStateException("Reading-option migration was incomplete");
            }
        });
        complete &= migrateMetadataStep("annotations", () -> {
            if (!PdfInk.move(this,file.id,newId)) {
                throw new IllegalStateException("Annotation migration was incomplete");
            }
        });
        complete &= migrateMetadataStep("recent history",
                () -> PdfRecentHistory.rename(this,file.id,newId,name));
        complete &= migrateMetadataStep("reading progress",
                () -> PdfReadingProgress.move(this,file.id,newId));
        complete &= migrateMetadataStep("reader page settings",
                () -> PdfReaderSettings.movePage(this,file.id,newId));
        complete &= migrateMetadataStep("viewport", () -> {
            if (!PdfViewport.move(this,file.id,newId)) {
                throw new IllegalStateException("Viewport migration was incomplete");
            }
        });
        complete &= migrateMetadataStep("study data", () -> {
            if (!PdfStudyStorage.move(this,file.id,newId)) {
                throw new IllegalStateException("Study-data migration was incomplete");
            }
        });
        complete &= migrateMetadataStep("bookmarks", () -> {
            if (!PdfBookmarks.move(this,file.id,newId)) {
                throw new IllegalStateException("Bookmark migration was incomplete");
            }
        });
        return complete;
    }
    private void updateIds(String oldId,String newId) {
        if(oldId.equals(newId)) return;
        migrateSet(favorites,"favorites",oldId,newId); migrateSet(pinned,"pinned",oldId,newId);
        migrateSet(read,"read",oldId,newId); migrateSet(unread,"unread",oldId,newId);
        String other=safeString("pair:"+oldId,"");
        unlink(oldId);
        SharedPreferences.Editor e=prefs().edit();
        if(newId!=null) {
            if(!other.isEmpty()) e.putString("pair:"+newId,other).putString("pair:"+other,newId);
            if(prefs().contains("tag:"+oldId)) e.putString("tag:"+newId,safeString("tag:"+oldId,""))
                    .putInt("tag_color:"+newId,safeInt("tag_color:"+oldId,0));
        }
        e.remove("tag:"+oldId).remove("tag_color:"+oldId).apply();
    }
    private void organizer() {
        DocumentUi.Sheet sheet=u.new Sheet("Offline PDF organizer");
        sheet.add("Organize Downloads by subject",FOLDER,this::organizeDownloads);
        sheet.add("Review identical PDFs",COPY,this::duplicates);
        sheet.add("Folder audit and CSV export",FILE,()->startActivity(new Intent(this,PdfOrganizerActivity.class)));
        sheet.show();
    }
    private void organizeDownloads() {
        if(!readyForFolders()) return;
        List<Item> files=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        for(Item file:index.items.values()) {
            if(file.directory) continue;
            String path=PdfCatalog.path(index,file);
            if(!PdfCatalog.downloadRoot(path)) continue;
            String suggested=PdfNameRules.subject(file.name,path);
            if(suggested.equals("Needs review")) continue;
            files.add(file); labels.add(suggested+" / "+file.name);
        }
        if(files.isEmpty()) { message("No unambiguous subject matches in Download. Other files stay in place."); return; }
        boolean[] chosen=new boolean[files.size()]; Arrays.fill(chosen,true);
        new AlertDialog.Builder(this).setTitle("Review moves from Downloads")
                .setMultiChoiceItems(labels.toArray(new String[0]),chosen,(d,n,on)->chosen[n]=on)
                .setPositiveButton("Choose destination",(d,n)->{
                    List<Item> batch=new ArrayList<>();
                    for(int i=0;i<chosen.length;i++) if(chosen[i]) batch.add(files.get(i));
                    if(!batch.isEmpty()) destination(batch,true,true);
                }).setNegativeButton("Cancel",null).show();
    }
    private void duplicates() {
        if(!readyForFolders() || session.busy || session.merging) return;
        PdfIndex source=index;
        snack("Comparing equal-sized PDFs by SHA-256…");
        actionsIo.execute(()->{
            try {
                List<List<Item>> groups=new PdfFileOps(this).duplicates(source);
                runOnUiThread(()->{
                    if(closed || source!=index) return;
                    if(groups.isEmpty()) { snack("No identical PDFs found among readable files");return; }
                    String[] labels=new String[groups.size()];
                    for(int n=0;n<groups.size();n++) labels[n]=groups.get(n).size()+" copies · "+groups.get(n).get(0).name;
                    new AlertDialog.Builder(this).setTitle("Identical PDFs").setItems(labels,(d,n)->{
                        List<Item> group=groups.get(n);
                        String[] names=new String[group.size()];
                        for(int i=0;i<names.length;i++) names[i]=group.get(i).name+"\n"+PdfCatalog.path(source,group.get(i));
                        boolean[] selected=new boolean[names.length];
                        new AlertDialog.Builder(this).setTitle("Select copies to delete")
                                .setMultiChoiceItems(names,selected,(a,i,on)->selected[i]=on)
                                .setPositiveButton("Review deletion",(a,i)->{
                                    List<Item> remove=new ArrayList<>();
                                    for(int k=0;k<selected.length;k++) if(selected[k]) remove.add(group.get(k));
                                    if(remove.size()==group.size()) message("Keep at least one copy");
                                    else if(!remove.isEmpty()) confirmDelete(remove);
                                }).setNegativeButton("Cancel",null).show();
                    }).show();
                });
            } catch(Exception error) { runOnUiThread(()->{if(!closed) message("Could not check all duplicates");}); }
        });
    }
    private void openTools(Item file) {
        if (closed || file.directory) return;
        actionsIo.execute(() -> {
            try (ParcelFileDescriptor fd = PdfCovers.open(this, file.id);
                 PdfRenderer renderer = new PdfRenderer(fd)) {
                int count = renderer.getPageCount();
                if (count <= 0) throw new java.io.IOException("No pages");
                int page = Math.min(count - 1, PdfReaderSettings.lastPage(this, file.id));
                runOnUiThread(() -> {
                    if (closed || isFinishing()) return;
                    toolsId = file.id;
                    Intent tools = new Intent(this, PdfStudyToolsActivity.class)
                            .putExtra("document_id", file.id).putExtra("page_index", page)
                            .putExtra("page_count", count);
                    try { startActivityForResult(tools, STUDY_TOOLS); }
                    catch (RuntimeException failure) { message("Could not open PDF tools"); }
                });
            } catch (Exception unavailable) {
                runOnUiThread(() -> { if (!closed) message("Cannot read this PDF. Check access or password."); });
            }
        });
    }

    private void reviewMerge() {
        if (session.busy || session.merging || selection.size() < 2) return;
        List<Item> order = selection.files();
        ListView list = new ListView(this);
        BaseAdapter rows = new BaseAdapter() {
            public int getCount() { return order.size(); }
            public Object getItem(int n) { return order.get(n); }
            public long getItemId(int n) { return n; }
            public View getView(int n, View old, ViewGroup parent) {
                LinearLayout row = new LinearLayout(PdfManagerActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                TextView name = new TextView(PdfManagerActivity.this);
                Item item = order.get(n);
                String location = item.parent == null || !item.parent.startsWith("/") ? "" : "\n" + relative(item.parent);
                name.setText((n + 1) + ". " + item.name + location);
                name.setPadding(dp(14), dp(8), dp(4), dp(8));
                name.setMaxLines(4);
                name.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                name.setOnLongClickListener(view -> {
                    View.DragShadowBuilder shadow = new View.DragShadowBuilder(view);
                    if (Build.VERSION.SDK_INT >= 24) return view.startDragAndDrop(null,shadow,item,0);
                    return view.startDrag(null,shadow,item,0);
                });
                row.setOnDragListener((view,event) -> {
                    if (!(event.getLocalState() instanceof Item)) return false;
                    switch (event.getAction()) {
                        case DragEvent.ACTION_DRAG_ENTERED: view.setBackgroundColor(u.active); break;
                        case DragEvent.ACTION_DRAG_EXITED:
                        case DragEvent.ACTION_DRAG_ENDED: view.setBackgroundColor(Color.TRANSPARENT); break;
                        case DragEvent.ACTION_DROP:
                            int from = order.indexOf(event.getLocalState()), to = order.indexOf(item);
                            if (from < 0 || to < 0) return false;
                            order.add(to,order.remove(from));
                            notifyDataSetChanged();
                            break;
                    }
                    return true;
                });
                for (int direction : new int[]{-1, 1}) {
                    int next = n + direction;
                    TextView move = tool(direction == -1 ? "↑" : "↓",
                            (direction == -1 ? "Move up " : "Move down ") + item.name, () -> {
                        Collections.swap(order, n, next);
                        notifyDataSetChanged();
                        list.smoothScrollToPosition(next);
                    });
                    move.setVisibility(next < 0 || next >= order.size() ? View.INVISIBLE : View.VISIBLE);
                    row.addView(move, new LinearLayout.LayoutParams(dp(48), dp(48)));
                }
                TextView remove = tool("×", "Remove " + item.name, () -> {
                    if (order.size() <= 2) { message("Keep at least two PDFs"); return; }
                    order.remove(n);
                    notifyDataSetChanged();
                });
                row.addView(remove, new LinearLayout.LayoutParams(dp(48), dp(48)));
                return row;
            }
        };
        list.setAdapter(rows);
        new AlertDialog.Builder(this).setTitle("Merge order · hold a name to drag").setView(list)
                .setNegativeButton("Cancel", null).setPositiveButton("Save as…", (dialog, which) -> {
                    selection.replace(order);
                    updateSelection();
                    Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf")
                            .putExtra(Intent.EXTRA_TITLE, "Merged_" + System.currentTimeMillis() + ".pdf");
                    try { startActivityForResult(save, SAVE_MERGE); }
                    catch (RuntimeException failure) { message("No file picker available"); }
                }).show();
    }

    private void merge(Uri destination) {
        List<Item> sources = selection.files();
        Session job = session;
        job.merging = true;
        updateSelection();
        Context app = getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        actionsIo.execute(() -> {
            String error = null;
            try { PdfMerge.write(app, sources, destination); }
            catch (Exception | OutOfMemoryError failure) {
                error = failure.getMessage() == null ? "Check PDF access and free space" : failure.getMessage();
            }
            final String failure = error;
            main.post(() -> {
                Toast.makeText(app, failure == null ? "New PDF saved" : "Merge failed: " + failure,
                        Toast.LENGTH_LONG).show();
                job.merging = false;
                if (failure == null) job.selection.clear();
                PdfManagerActivity owner = job.owner.get();
                if (owner == null || owner.closed) return;
                if (failure == null) owner.scan();
                owner.updateSelection();
            });
        });
    }

    private void rename(Item file) {
        if (file == null || file.id == null || file.id.isEmpty()
                || file.name == null || !PdfIndex.pdf(file.name)) {
            message("Select a valid PDF");
            return;
        }
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(PdfIndex.pdf(file.name) ? file.name.substring(0, file.name.length() - 4) : file.name);
        new AlertDialog.Builder(this).setTitle("Rename PDF").setView(input).setNegativeButton("Cancel", null)
                .setPositiveButton("Rename", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty() || name.contains("/") || name.contains("\\") || name.equals(".") || name.equals("..")) {
                        message("Invalid file name"); return;
                    }
                    String newName = PdfIndex.pdf(name) ? name : name + ".pdf";
                    actionsIo.execute(() -> {
                        try {
                            Uri uri = PdfCovers.uri(file.id);
                            if (uri == null) throw new java.io.IOException("Missing document");
                            String newId;
                            if ("file".equals(uri.getScheme())) {
                                File source = new File(uri.getPath());
                                File target = new File(source.getParentFile(), newName);
                                if (!source.isFile() || !source.getName().equals(file.name)
                                        || !permittedLocal(DocumentFile.fromFile(source)) || target.exists()
                                        || !source.renameTo(target)) throw new java.io.IOException();
                                newId = target.getAbsolutePath();
                            } else if ("content".equals(uri.getScheme())
                                    && DocumentsContract.isDocumentUri(this, uri)) {
                                Uri renamed = DocumentsContract.renameDocument(getContentResolver(), uri, newName);
                                if (renamed == null) throw new java.io.IOException();
                                newId = renamed.toString();
                            } else {
                                throw new java.io.IOException("Unsupported document URI");
                            }
                            boolean metadataComplete = moveMetadata(file,newId,newName);
                            runOnUiThread(() -> {
                                if (closed) return;
                                if (metadataComplete) {
                                    updateIds(file.id,newId);
                                }
                                readRecents(); resumeCards(); refresh();
                                message(metadataComplete ? "Renamed" :
                                        "Renamed; some reading data could not be moved. Previous library metadata was retained.");
                                scan();
                            });
                        } catch (Exception failed) {
                            runOnUiThread(() -> { if (!closed) message("Rename failed. Check permission and file name."); });
                        }
                    });
                }).show();
    }

    private void migrateSet(Set<String> set, String key, String oldId, String newId) {
        if (set.remove(oldId)) { if(newId!=null) set.add(newId); save(key, set); }
    }

    private void open(Item f) {
        if (f.directory) {
            currentFolder = f.id;
            folderFilter = null;
            mode = "Folder";
            search.setText("");
            refresh();
            return;
        }
        if(mode.equals("Bookmarks")) {
            Map<Integer,String> saved=bookmarks(f.id);
            if(!saved.isEmpty()) {
                List<Integer> pages=new ArrayList<>(saved.keySet());
                new AlertDialog.Builder(this).setTitle(f.name).setItems(saved.values().toArray(new String[0]),
                        (d,n)->launch(f,pages.get(n))).show();
                return;
            }
        }
        launch(f, -1);
    }

    private void launch(Item f, int page) {
        closeInput();
        PdfViewerLauncher.open(this,f.id,page);
    }

    private void readRecents() {
        recent.clear();
        recent.addAll(PdfRecentHistory.ids(this));
        opened.clear();
        Map<String,?> data=prefs().getAll();
        for(String id:recent) if(data.get("recent:"+id) instanceof Number)
            opened.put(id,((Number)data.get("recent:"+id)).longValue());
    }

    @Override protected void onPause() { PdfQuickAccess.update(this); super.onPause(); }

    @Override protected void onResume() {
        super.onResume();
        if (grid == null) return;
        if(safeBoolean("light_library",false)!=light) {recreate();return;}
        unread.clear();unread.addAll(stored("unread"));
        if (automaticStorage && !hasStorageAccess()) {
            automaticStorage = false;
            folderFilter = null;
            tree = null;
            currentFolder = null;
            scanGeneration++;
            scanning = false;
            index = null;
            selection.clear();
            renderFolderStrip();
            stopIndex(); PdfCovers.clearMemory();
        } else if(tree!=null&&!automaticStorage&&!scanning) {
            boolean stillGranted=false;
            try { for(UriPermission grant:getContentResolver().getPersistedUriPermissions()) {
                if(grant.isReadPermission() && grant.getUri().getPathSegments().contains("tree")
                        && Objects.equals(grant.getUri().getAuthority(),tree.getUri().getAuthority())
                        && Objects.equals(DocumentsContract.getTreeDocumentId(grant.getUri()),
                                DocumentsContract.getTreeDocumentId(tree.getUri()))) stillGranted=true;
            } } catch(RuntimeException unavailable) { stillGranted=false; }
            if(!stillGranted) {
                stopIndex(); scanGeneration++; lostGrant=true; selection.clear();index=null; PdfCovers.clearMemory();
            }
        }
        readRecents();
        resumeCards();
        refresh();
    }

    @Override public void onBackPressed() {
        if (session.merging || session.busy) { message("Finishing file operation…"); return; }
        if(search.hasFocus()||search.length()>0) {search.setText("");closeInput();return;}
        if (selection.active) { selection.clear(); updateSelection(); return; }
        if (folderFilter != null) {
            folderFilter = null; mode = "All PDFs"; renderFolderStrip(); refresh(); return;
        }
        if (mode.equals("Folder") && index != null && currentFolder != null && !currentFolder.equals(index.root)) {
            Item folder = index.items.get(currentFolder);
            currentFolder = folder == null ? index.root : folder.parent;
            refresh();
        } else if (!mode.equals("Library") && !mode.equals("All PDFs")) { mode = "Library"; refresh(); }
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        closed = true;
        scanGeneration++;
        if(search!=null) {search.removeCallbacks(debounce);search.removeCallbacks(saveQuery);}
        indexGeneration++; results.shutdownNow(); indexing.shutdownNow();
        io.close();
        actionsIo.shutdown();
        super.onDestroy();
    }
}
