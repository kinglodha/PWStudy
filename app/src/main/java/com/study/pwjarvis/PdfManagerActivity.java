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

/** Additive device-PDF browser. Never changes the existing home or video player. */
public class PdfManagerActivity extends Activity {
    private static final int PICK_TREE=6211, PICK_PDF=6212, STORAGE_ACCESS=6213, LEGACY_ACCESS=6214;
    private boolean automaticStorage;
    private String folderFilter;
    private static final int SAVE_MERGE = 6215, STUDY_TOOLS = 6216;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService actionsIo = Executors.newSingleThreadExecutor();
    private final ArrayList<Item> shown = new ArrayList<>();
    private PdfIndex index;
    private PdfSelection selection = new PdfSelection(id -> PdfMerge.identity(PdfCovers.uri(id)));
    private final Set<String> excludedFolders = new HashSet<>();
    private boolean includeApps;
    private LinearLayout selectionBar;
    private Button select, mergeButton, toolsButton;
    private String toolsId;
    private static final class Session {
        final PdfSelection selection;
        boolean merging;
        java.lang.ref.WeakReference<PdfManagerActivity> owner;
        Session(PdfSelection selection) { this.selection = selection; }
    }
    private Session session;
    private final Runnable searchChanged = this::refresh;
    private GridView grid;
    private LinearLayout screen, header, bottomTabs, filterBar, folderStrip;
    private PdfFolderShortcuts shortcuts;
    private boolean scanning;
    private boolean light;
    private String filter="All files";
    private final ArrayList<TextView> tabLabels=new ArrayList<>();
    private BaseAdapter adapter;
    private EditText search;
    private TextView status;
    private DocumentFile tree;
    private String currentFolder;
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
        super.onCreate(b);
        // Android 15 enforces edge-to-edge for target SDK 35. Own the insets explicitly.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        getWindow().setStatusBarColor(0xff39489e);getWindow().setNavigationBarColor(0xff39489e);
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
        layout=safeString("layout","List");order=safeString("sort","Newest");light=safeBoolean("light_library",false);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(6),dp(6),dp(6),0);screen=root;
        // Keep title and sorting controls below network, clock and display cutout.
        // Also reserve navigation-bar space below the six library tabs.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsetsIgnoringVisibility(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() |
                androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            androidx.core.graphics.Insets keyboard=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());
            view.setPadding(safe.left+dp(6),safe.top+dp(6),safe.right+dp(6),Math.max(safe.bottom,keyboard.bottom));
            return androidx.core.view.WindowInsetsCompat.CONSUMED;
        });
        header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=new TextView(this);title.setText("Documents");title.setTextSize(24);title.setTypeface(null,Typeface.BOLD);title.setTag("title");
        header.addView(title,new LinearLayout.LayoutParams(0,dp(52),1));
        header.addView(tool("⌂","Home",this::goHome),new LinearLayout.LayoutParams(dp(38),dp(48)));
        header.addView(tool("⇅","Sort PDFs",this::sortDialog),new LinearLayout.LayoutParams(dp(38),dp(48)));
        header.addView(tool("⟳","Refresh library",this::scan),new LinearLayout.LayoutParams(dp(38),dp(48)));
        header.addView(tool("⊞","Display settings",this::options),new LinearLayout.LayoutParams(dp(38),dp(48)));
        root.addView(header);
        HorizontalScrollView foldersScroll=new HorizontalScrollView(this);foldersScroll.setHorizontalScrollBarEnabled(false);
        folderStrip=new LinearLayout(this);folderStrip.setGravity(Gravity.CENTER_VERTICAL);
        foldersScroll.addView(folderStrip);root.addView(foldersScroll,new LinearLayout.LayoutParams(-1,dp(48)));
        filterBar=new LinearLayout(this);
        filterBar.addView(button("Recent",()->{mode="Recent";refresh();}),new LinearLayout.LayoutParams(0,dp(44),1));
        filterBar.addView(button("♥ Favorites",()->{mode="Favorites";refresh();}),new LinearLayout.LayoutParams(0,dp(44),1));
        filterBar.addView(button("All files ▾",this::filters),new LinearLayout.LayoutParams(0,dp(44),1));
        filterBar.addView(tool("☷","List or cover grid",()->{layout=layout.equals("List")?"Book Cover":"List";prefs().edit().putString("layout",layout).apply();setLayout();refresh();}),new LinearLayout.LayoutParams(dp(42),dp(44)));
        root.addView(filterBar);
        selectionBar = new LinearLayout(this);
        selectionBar.setVisibility(View.GONE);
        selectionBar.addView(button("All shown", this::toggleShown), new LinearLayout.LayoutParams(0, dp(46), 1));
        selectionBar.addView(button("Folders", this::pickFolders), new LinearLayout.LayoutParams(0, dp(46), 1));
        toolsButton = button("PDF tools", this::selectionTools);
        selectionBar.addView(toolsButton, new LinearLayout.LayoutParams(0, dp(46), 1));
        mergeButton = button("Merge", this::reviewMerge);
        selectionBar.addView(mergeButton, new LinearLayout.LayoutParams(0, dp(46), 1));
        root.addView(selectionBar);
        LinearLayout tabs=new LinearLayout(this);bottomTabs=tabs;
        String[] icons={"⌂","▤","▣","◷","♥","★"};
        String[] names={"Home","Library","Folder","Recent","Favorites","Bookmarks"};
        for(int k=0;k<names.length;k++){
            String tab=names[k];TextView t=tool(icons[k]+"\n"+tab,tab,()->{if(tab.equals("Home")){goHome();return;}mode=tab;folderFilter=null;if(tab.equals("Folder"))currentFolder=index==null?null:index.root;renderFolderStrip();refresh();});
            t.setTextSize(11);t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);tabLabels.add(t);tabs.addView(t,new LinearLayout.LayoutParams(0,dp(56),1));
        }
        search=new EditText(this);search.setSingleLine(true);search.setHint("Search all PDFs");
        search.setTextColor(-1);search.setHintTextColor(0xffaaaaaa);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int before,int count){search.removeCallbacks(searchChanged);search.postDelayed(searchChanged,120);}
            public void afterTextChanged(Editable e){}
        });
        root.addView(search,new LinearLayout.LayoutParams(-1,dp(48)));
        LinearLayout summary = new LinearLayout(this);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        status = new TextView(this);
        status.setPadding(dp(8), dp(4), dp(4), dp(4));
        status.setMaxLines(2);
        status.setEllipsize(TextUtils.TruncateAt.END);
        summary.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        select = button("Select", () -> {
            if (selection.active) selection.clear();
            else selection.active = true;
            updateSelection();
        });
        summary.addView(select, new LinearLayout.LayoutParams(-2, dp(42)));
        root.addView(summary);
        grid=new GridView(this);grid.setVerticalSpacing(dp(8));grid.setHorizontalSpacing(dp(6));
        adapter=new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int p){return shown.get(p);}
            public long getItemId(int p){return p;}
            public View getView(int p,View old,android.view.ViewGroup parent){
                Item f=shown.get(p);
                boolean rowLayout=layout.equals("List")||layout.equals("Condensed");
                LinearLayout cell=new LinearLayout(PdfManagerActivity.this);cell.setOrientation(rowLayout?0:1);cell.setGravity(Gravity.CENTER_VERTICAL);
                cell.setPadding(dp(6),dp(6),dp(6),dp(6));
                android.graphics.drawable.GradientDrawable background=new android.graphics.drawable.GradientDrawable();
                boolean picked = selection.active && selection.contains(f.id);
                if (selection.active && f.directory) picked = allPicked(index.contents(f.id));
                if (picked) background.setStroke(dp(2), 0xff579aff);
                background.setColor(picked ? (light ? 0xffdce8ff : 0xff244779) : (light?0xffffffff:0xff3e3e42));background.setCornerRadius(dp(rowLayout?12:2));cell.setBackground(background);
                String document=f.id;
                int progress=f.directory ? 0 : PdfReadingProgress.percent(PdfManagerActivity.this,document);
                if (selection.active && rowLayout) {
                    TextView mark = tool(picked ? "☑" : "☐", "Toggle " + f.name, () -> toggleItem(f));
                    mark.setTextColor(foreground());
                    cell.addView(mark, new LinearLayout.LayoutParams(dp(36), dp(48)));
                }
                if(showCovers && !layout.equals("Condensed") && (!f.directory||folderPreview)){
                    ImageView image=new ImageView(PdfManagerActivity.this);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    image.setBackgroundColor(light?0xffedf0f4:0xff424b55);
                    cell.addView(image,new LinearLayout.LayoutParams(rowLayout?dp(50):-1,dp(layout.equals("Book Cover")?170:layout.equals("Grid")?130:66)));
                    image.setImageResource(f.directory ? android.R.drawable.ic_menu_agenda : android.R.drawable.ic_menu_gallery);
                    Item cover = f.directory ? index.items.get(index.covers.get(f.id)) : f;
                    if (cover != null) PdfCovers.bind(image, cover.id, cover.modified, cover.size);
                }
                LinearLayout details=new LinearLayout(PdfManagerActivity.this);details.setOrientation(1);details.setPadding(dp(5),0,0,0);
                cell.addView(details,new LinearLayout.LayoutParams(rowLayout?0:-1,-2,rowLayout?1:0));
                TextView name=new TextView(PdfManagerActivity.this);
                name.setText((selection.active && !rowLayout ? (picked ? "☑  " : "☐  ") : "") + f.name);name.setTextColor(foreground());name.setTextSize(layout.equals("Condensed")?13:14);name.setTypeface(null,Typeface.BOLD);
                name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);details.addView(name);
                TextView meta=new TextView(PdfManagerActivity.this);
                String state=mode.equals("Recent")?"Page "+(PdfReaderSettings.lastPage(PdfManagerActivity.this,document)+1):read.contains(document)?"Completed":progress>=100?"Last page":progress>0?progress+"%":"PDF";
                String size=android.text.format.Formatter.formatShortFileSize(PdfManagerActivity.this,f.size);
                meta.setText(f.directory?"Folder":state+(f.size>0?" · "+size:"")+(rowLayout?" · "+dateLabel(f):"")+(rowLayout&&automaticStorage&&f.parent!=null?" · "+new java.io.File(f.parent).getName():""));
                meta.setTextSize(11);meta.setTextColor(secondary());LinearLayout actionsRow=new LinearLayout(PdfManagerActivity.this);actionsRow.setGravity(Gravity.CENTER_VERTICAL);
                if(rowLayout){details.addView(meta);if(progress>0&&!f.directory){ProgressBar indicator=new ProgressBar(PdfManagerActivity.this,null,android.R.attr.progressBarStyleHorizontal);indicator.setMax(100);indicator.setProgress(progress);details.addView(indicator,new LinearLayout.LayoutParams(-1,dp(5)));}}else actionsRow.addView(meta,new LinearLayout.LayoutParams(0,dp(34),1));
                if(!selection.active && !f.directory){TextView heart=new TextView(PdfManagerActivity.this);heart.setText(favorites.contains(f.id)?"♥":"♡");heart.setTextSize(22);heart.setTextColor(favorites.contains(document)?0xffef8b25:foreground());heart.setGravity(Gravity.CENTER);actionsRow.addView(heart,new LinearLayout.LayoutParams(dp(32),dp(34)));heart.setOnClickListener(v->{String id=f.id;if(!favorites.add(id))favorites.remove(id);save("favorites",favorites);refresh();});}
                if (!selection.active) {
                    TextView menu = tool("⋮", "Options for " + f.name, () -> actions(f));
                    menu.setTextColor(foreground());
                    actionsRow.addView(menu, new LinearLayout.LayoutParams(dp(36), dp(44)));
                }
                if (rowLayout) cell.addView(actionsRow); else details.addView(actionsRow);
                cell.setSelected(picked);
                cell.setOnClickListener(v -> { if (selection.active) toggleItem(f); else open(f); });
                cell.setOnLongClickListener(v -> { toggleItem(f); return true; });
                return cell;
            }
        };
        grid.setAdapter(adapter);root.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        root.addView(tabs);
        setContentView(root);applyLibraryTheme();setLayout();
        androidx.core.view.ViewCompat.requestApplyInsets(root);
        String saved=shortcuts.active();
        if (b != null && b.getBoolean("using_shortcut") && saved != null) selectFolder(saved);
        else if(hasStorageAccess()) useAutomaticStorage();
        else if(saved!=null)selectFolder(saved);else {renderFolderStrip();status.setText("Tap All to grant storage access once and discover every PDF folder.");}
        if (b == null && getIntent().getBooleanExtra("open_tools", false) && selection.size() == 1) {
            openTools(selection.files().get(0));
        }
    }
    @Override public Object onRetainNonConfigurationInstance() { return session; }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("using_shortcut", !automaticStorage && tree != null);
        out.putString("tools_id", toolsId);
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
    private Button addFolderChip(String name,boolean active,Runnable action){
        Button chip=button(name,action);TweakControls.button(chip,light,active);chip.setSingleLine();chip.setMaxWidth(dp(180));chip.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,dp(40));params.setMargins(dp(3),0,dp(3),0);folderStrip.addView(chip,params);return chip;
    }
    private Button button(String label,Runnable run){Button b=new Button(this);b.setText(label);TweakControls.button(b,light,false);b.setOnClickListener(v->run.run());return b;}
    private void goHome(){
        startActivity(new Intent(this,MainActivity.class).putExtra("go_home",true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
    private void renderFolderStrip(){
        if(folderStrip==null)return;
        folderStrip.removeAllViews();
        if (selection.active) addFolderChip("+ PDFs", false, this::pickPdf);
        addFolderChip("All",automaticStorage&&folderFilter==null,()->{if(automaticStorage){folderFilter=null;mode="All PDFs";renderFolderStrip();refresh();}else requestStorage();});
        if (automaticStorage && index != null) {
            Button manage = button("Folders", this::manageFolders);
            folderStrip.addView(manage, new LinearLayout.LayoutParams(-2, dp(40)));
            ArrayList<Map.Entry<String,String>> tabs = new ArrayList<>(index.automaticFolders.entrySet());
            Collections.sort(tabs, (a,b) -> a.getValue().compareToIgnoreCase(b.getValue()));
            if (tabs.size() > 20) {
                addFolderChip("Browse all (" + tabs.size() + ")", false, () -> {
                    String[] paths = new String[tabs.size()];
                    for (int i = 0; i < paths.length; i++) paths[i] = relative(tabs.get(i).getKey());
                    new AlertDialog.Builder(this).setTitle("PDF folders").setItems(paths, (d, n) ->
                            filterByFolder(tabs.get(n).getKey())).setNegativeButton("Cancel", null).show();
                });
            }
            int count = 0;
            for (Map.Entry<String,String> item : tabs) {
                String key = item.getKey();
                if (count++ >= 20 && !key.equals(folderFilter)) continue;
                Button chip = addFolderChip(item.getValue(), key.equals(folderFilter), () -> filterByFolder(key));
                chip.setOnLongClickListener(v -> { folderOptions(key); return true; });
            }
        }
        String selected=shortcuts.active();
        for(String uri:shortcuts.all()){
            Button chip=button(shortcuts.label(uri),()->selectFolder(uri));
            TweakControls.button(chip,light,!automaticStorage&&uri.equals(selected));
            chip.setMaxWidth(dp(170));chip.setSingleLine();chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setOnLongClickListener(v->{manageFolders();return true;});
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,dp(40));params.setMargins(dp(3),0,dp(3),0);
            folderStrip.addView(chip,params);
        }
        Button add=button("+ Folder",this::chooseTree);folderStrip.addView(add,new LinearLayout.LayoutParams(-2,dp(40)));
        if (!automaticStorage || index == null) folderStrip.addView(button("Manage",this::manageFolders), new LinearLayout.LayoutParams(-2, dp(40)));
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
    private void manageFolders() {
        if (!automaticStorage) { manageShortcuts(); return; }
        String[] actions = {"Select folders for PDF tools", "Hide or restore folders", "Add a folder", "Manage saved shortcuts"};
        new AlertDialog.Builder(this).setTitle("PDF folders").setItems(actions, (dialog, n) -> {
            if (n == 0) pickFolders();
            if (n == 1) chooseHiddenFolders();
            if (n == 2) chooseTree();
            if (n == 3) manageShortcuts();
        }).setNegativeButton("Close", null).show();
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
            try{startActivity(new Intent(this,PdfActivity.class).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Exception e){Toast.makeText(this,"Unable to open PDF",Toast.LENGTH_LONG).show();}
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

    private void scan() {
        if (closed) return;
        if (tree == null) { refresh(); return; }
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
                    index = null;
                    refresh();
                    message("Cannot list this folder. Check access or choose it again.");
                });
            }
        });
    }

    private void publish(PdfIndex result, boolean complete) {
        index = result;
        scanning = !complete;
        if (currentFolder == null || (complete && !result.items.containsKey(currentFolder))) currentFolder = result.root;
        if (complete && folderFilter != null && !result.automaticFolders.containsKey(folderFilter)) folderFilter = null;
        if (complete) renderFolderStrip();
        refresh();
    }

    private void refresh() {
        if (grid == null) return;
        shown.clear();
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        boolean folders = mode.equals("Folder"), history = mode.equals("Recent");
        if (history) {
            // ids() is already sorted by timestamp. Avoid scanning all files and repeatedly
            // copying the complete preferences map from inside a sort comparator.
            for (String id : recent) {
                Item file = index == null ? null : index.items.get(id);
                if (file == null) file = new Item(id, PdfRecentHistory.name(this, id), null, false, 0, 0);
                if (!file.directory && file.name.toLowerCase(Locale.ROOT).contains(q)) shown.add(file);
            }
        } else if (index != null) {
            boolean filtered = folderFilter != null && (mode.equals("All PDFs") || mode.equals("Library"));
            for (Item file : index.items.values()) {
                if (file.parent == null) continue;
                if (folders) {
                    if (!file.parent.equals(currentFolder) || (file.directory && !index.covers.containsKey(file.id))) continue;
                } else if (file.directory) continue;
                if (filtered && !index.under(file, folderFilter)) continue;
                if (!q.isEmpty() && !file.name.toLowerCase(Locale.ROOT).contains(q)) continue;
                if (hideRead && read.contains(file.id)) continue;
                if (mode.equals("Favorites") && !favorites.contains(file.id)) continue;
                if (mode.equals("Bookmarks") && PdfStudyStorage.bookmarks(this, file.id).isEmpty()) continue;
                if (!file.directory && !filter.equals("All files")) {
                    boolean done = read.contains(file.id);
                    if (filter.equals("Completed")) { if (!done) continue; }
                    else {
                        int progress = PdfReadingProgress.percent(this, file.id);
                        if (done || (filter.equals("Unread") ? progress > 0 : progress <= 0)) continue;
                    }
                }
                shown.add(file);
            }
            Collections.sort(shown, (a, b) -> {
                if (a.directory != b.directory) return a.directory ? -1 : 1;
                int cmp = 0;
                if (order.equals("Newest")) cmp = Long.compare(b.modified, a.modified);
                if (order.equals("Oldest")) cmp = Long.compare(a.modified, b.modified);
                if (order.equals("Largest")) cmp = Long.compare(b.size, a.size);
                if (cmp != 0) return cmp;
                return order.equals("Name Z-A") ? b.name.compareToIgnoreCase(a.name) : a.name.compareToIgnoreCase(b.name);
            });
        }
        for (TextView t : tabLabels) {
            String tab = t.getContentDescription().toString();
            boolean active = tab.equals(mode) || (mode.equals("All PDFs") && tab.equals("Library"));
            t.setTextColor(active ? (light ? 0xffe64b40 : Color.WHITE) : (light ? 0xff737986 : 0xffb9c4f2));
        }
        updateSelection();
    }

    private void updateSelection() {
        boolean active = selection.active;
        if (active != (selectionBar.getVisibility() == View.VISIBLE)) {
            renderFolderStrip();
            ((HorizontalScrollView) folderStrip.getParent()).scrollTo(0, 0);
        }
        select.setText(active ? "Cancel" : "Select");
        select.setEnabled(!session.merging);
        selectionBar.setVisibility(active ? View.VISIBLE : View.GONE);
        filterBar.setVisibility(active ? View.GONE : View.VISIBLE);
        mergeButton.setEnabled(selection.size() > 1 && !session.merging);
        toolsButton.setEnabled(selection.size() > 0 && !session.merging);
        mergeButton.setAlpha(mergeButton.isEnabled() ? 1f : .5f);
        toolsButton.setAlpha(toolsButton.isEnabled() ? 1f : .5f);
        Item folder = index == null ? null : index.items.get(currentFolder);
        String title = mode.equals("Folder") && folder != null ? folder.name : mode;
        String label = active ? selection.size() + " selected · Tap PDFs or Folders"
                : title + " · " + shown.size() + " items · " + layout;
        if (tree == null && !mode.equals("Recent") && !active) label = "Tap All or + Folder to load PDFs";
        else if (scanning) label += " · Scanning…";
        else if (index != null && index.incomplete) label += " · Partial scan";
        status.setText(session.merging ? "Merging PDFs…" : label);
        adapter.notifyDataSetChanged();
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
                ? new String[]{"Open folder", "Select PDFs including subfolders", "Hide from library"}
                : new String[]{"Open folder", "Select PDFs including subfolders"};
        new AlertDialog.Builder(this).setTitle(folder.name).setItems(labels, (d, n) -> {
            if (n == 0) open(folder);
            if (n == 1) toggleItem(folder);
            if (n == 2) {
                excludedFolders.add(key);
                applyExclusions();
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

    private boolean allPicked(List<Item> files) {
        if (files.isEmpty()) return false;
        for (Item file : files) if (!selection.contains(file.id)) return false;
        return true;
    }

    private void toggleItem(Item item) {
        if (session.merging) return;
        if (item.directory && !readyForFolders()) return;
        selection.toggle(item.directory ? index.contents(item.id) : Collections.singletonList(item));
        updateSelection();
    }

    private void toggleShown() {
        if (session.merging || shown.isEmpty()) return;
        if (scanning && !mode.equals("Recent")) { message("Wait for all results or select individual PDFs."); return; }
        List<Item> files = new ArrayList<>();
        for (Item item : shown) {
            if (item.directory) files.addAll(index.contents(item.id));
            else files.add(item);
        }
        selection.toggle(files);
        updateSelection();
    }

    private void setLayout(){grid.setNumColumns(layout.equals("Book Cover")?3:layout.equals("Grid")?2:1);}
    private void options(){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);panel.setPadding(dp(18),dp(8),dp(18),dp(8));
        String[] names={"Folder preview","Show hidden","Show covers for added storage","Hide read books"};
        String[] keys={"folder_preview","hidden","covers","hide_read"};
        boolean[] values={folderPreview,showHidden,showCovers,hideRead};
        for(int i=0;i<names.length;i++){final int index=i;CheckBox c=new CheckBox(this);c.setText(names[i]);c.setChecked(values[i]);panel.addView(c);c.setOnCheckedChangeListener((v,on)->{prefs().edit().putBoolean(keys[index],on).apply();if(index==0)folderPreview=on;if(index==1){showHidden=on;scan();}if(index==2)showCovers=on;if(index==3)hideRead=on;refresh();});}
        if (automaticStorage) {
            CheckBox apps = new CheckBox(this);
            apps.setText("Include app and cache folders");
            apps.setChecked(includeApps);
            apps.setOnCheckedChangeListener((v,on) -> {
                includeApps = on;
                prefs().edit().putBoolean("include_apps", on).apply();
                scan();
            });
            panel.addView(apps);
        }
        ScrollView optionsScroll = new ScrollView(this);
        optionsScroll.addView(panel);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("PDF display options").setView(optionsScroll).setNegativeButton("Close",null).create();
        for(String name:new String[]{"List","Condensed","Grid","Book Cover"})panel.addView(button((name.equals(layout)?"✓  ":"")+name,()->{layout=name;prefs().edit().putString("layout",layout).apply();setLayout();refresh();dialog.dismiss();}));
        panel.addView(button(light?"Use dark library":"Use light library",()->{light=!light;prefs().edit().putBoolean("light_library",light).apply();applyLibraryTheme();refresh();dialog.dismiss();}));
        panel.addView(button("Open PDF from device",()->{dialog.dismiss();pickPdf();}));
        panel.addView(button("Manage folders",()->{dialog.dismiss();manageFolders();}));
        panel.addView(button("Offline PDF organizer",()->{dialog.dismiss();startActivity(new Intent(this,PdfOrganizerActivity.class));}));
        panel.addView(button("Rescan",()->{dialog.dismiss();scan();}));dialog.show();
    }
    private int foreground(){return light?0xff20232b:0xffeeeeee;}
    private int secondary(){return light?0xff676d79:0xffa9c9d8;}
    private TextView tool(String text,String description,Runnable run){
        TextView t=new TextView(this);t.setText(text);t.setTextSize(20);t.setGravity(Gravity.CENTER);t.setContentDescription(description);t.setOnClickListener(v->run.run());t.setFocusable(true);return t;
    }
    private void applyLibraryTheme(){
        int bar=light?0xfff5f6fa:0xff39489e;
        screen.setBackgroundColor(light?0xfff1f3f7:0xff18191d);
        header.setBackgroundColor(bar);bottomTabs.setBackgroundColor(bar);filterBar.setBackgroundColor(bar);
        getWindow().setStatusBarColor(bar);getWindow().setNavigationBarColor(bar);
        androidx.core.view.WindowInsetsControllerCompat bars=androidx.core.view.WindowCompat.getInsetsController(getWindow(),screen);
        bars.setAppearanceLightStatusBars(light);
        bars.setAppearanceLightNavigationBars(light);
        for(int i=0;i<header.getChildCount();i++)if(header.getChildAt(i) instanceof TextView)((TextView)header.getChildAt(i)).setTextColor(light?foreground():Color.WHITE);
        for(int i=0;i<filterBar.getChildCount();i++)if(filterBar.getChildAt(i) instanceof TextView && !(filterBar.getChildAt(i) instanceof Button))((TextView)filterBar.getChildAt(i)).setTextColor(light?foreground():Color.WHITE);
        selectionBar.setBackgroundColor(bar);
        for (int i = 0; i < selectionBar.getChildCount(); i++)
            TweakControls.button((Button) selectionBar.getChildAt(i), light, i == 3);
        TweakControls.button(select, light, true);
        status.setTextColor(foreground());search.setTextColor(foreground());search.setHintTextColor(secondary());
        for(int i=0;i<filterBar.getChildCount();i++)if(filterBar.getChildAt(i) instanceof Button)TweakControls.button((Button)filterBar.getChildAt(i),light,false);
        renderFolderStrip();
    }
    private String dateLabel(Item f){
        long time=f.modified;if(time<=0)return "Unknown date";
        java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyyMMdd",Locale.ROOT);
        String value=day.format(new Date(time));java.util.Calendar today=java.util.Calendar.getInstance();
        if(value.equals(day.format(today.getTime())))return "Today";today.add(java.util.Calendar.DATE,-1);
        if(value.equals(day.format(today.getTime())))return "Yesterday";
        return new java.text.SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(new Date(time));
    }
    private void filters(){
        String[] values={"All files","Unread","In progress","Completed"};
        new AlertDialog.Builder(this).setTitle("Filter PDFs").setSingleChoiceItems(values,Arrays.asList(values).indexOf(filter),(d,i)->{filter=values[i];mode="Library";refresh();d.dismiss();}).setNegativeButton("Cancel",null).show();
    }
    private void sortDialog(){
        String[] choices={"Name A-Z","Name Z-A","Newest","Oldest","Largest"};
        new AlertDialog.Builder(this).setTitle("Sort PDFs").setItems(choices,(d,w)->{
            order=choices[w];prefs().edit().putString("sort",order).apply();refresh();
        }).show();
    }
    private void selectionTools() {
        List<Item> files = selection.files();
        if (files.isEmpty()) return;
        String[] options = {"Search, notes or extract pages", "Add to favorites", "Mark read", "Mark unread"};
        new AlertDialog.Builder(this).setTitle(files.size() + " PDFs selected").setItems(options, (d, which) -> {
            if (which == 0) {
                if (files.size() == 1) { openTools(files.get(0)); return; }
                String[] names = new String[files.size()];
                for (int n = 0; n < names.length; n++) names[n] = files.get(n).name;
                new AlertDialog.Builder(this).setTitle("Choose a PDF for study tools")
                        .setItems(names, (dialog, n) -> openTools(files.get(n)))
                        .setNegativeButton("Cancel", null).show();
                return;
            }
            for (Item file : files) {
                if (which == 1) favorites.add(file.id);
                else if (which == 2) read.add(file.id);
                else read.remove(file.id);
            }
            if (which == 1) save("favorites", favorites); else save("read", read);
            selection.clear();
            refresh();
        }).setNegativeButton("Cancel", null).show();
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
        if (session.merging || selection.size() < 2) return;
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
                for (int direction : new int[]{-1, 1}) {
                    int next = n + direction;
                    TextView move = tool(direction == -1 ? "↑" : "↓",
                            (direction == -1 ? "Move up " : "Move down ") + item.name, () -> {
                        Collections.swap(order, n, next);
                        notifyDataSetChanged();
                        list.smoothScrollToPosition(next);
                    });
                    move.setVisibility(next < 0 || next >= order.size() ? View.INVISIBLE : View.VISIBLE);
                    row.addView(move, new LinearLayout.LayoutParams(dp(44), dp(48)));
                }
                TextView remove = tool("×", "Remove " + item.name, () -> {
                    if (order.size() <= 2) { message("Keep at least two PDFs"); return; }
                    order.remove(n);
                    notifyDataSetChanged();
                });
                row.addView(remove, new LinearLayout.LayoutParams(dp(44), dp(48)));
                return row;
            }
        };
        list.setAdapter(rows);
        new AlertDialog.Builder(this).setTitle("Review merge order").setView(list)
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

    private void sharePdf(Item f) {
        try {
            Uri uri = PdfCovers.uri(f.id);
            if ("file".equals(uri.getScheme())) {
                File file = new File(uri.getPath());
                if (!permittedLocal(DocumentFile.fromFile(file))) throw new SecurityException();
                uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".provider", file);
            }
            Intent send = new Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(ClipData.newRawUri("PDF", uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Share PDF"));
        } catch (Exception unavailable) { message("Sharing unavailable"); }
    }

    private void actions(Item f) {
        if (f.directory) { folderOptions(f.id); return; }
        String[] labels = {"Open", "Select for merge", "PDF tools", "Rename PDF",
                favorites.contains(f.id) ? "Remove favorite" : "Add favorite",
                read.contains(f.id) ? "Mark unread" : "Mark read", "File information", "Share PDF",
                mode.equals("Recent") ? "Remove from Recent" : "Hide this PDF's folder"};
        if (!mode.equals("Recent") && (!automaticStorage || index == null || index.root.equals(f.parent)))
            labels = Arrays.copyOf(labels, 8);
        new AlertDialog.Builder(this).setTitle(f.name).setItems(labels, (d, n) -> {
            switch (n) {
                case 0: open(f); break;
                case 1: toggleItem(f); break;
                case 2: openTools(f); break;
                case 3: rename(f); break;
                case 4:
                    if (!favorites.add(f.id)) favorites.remove(f.id);
                    save("favorites", favorites); refresh(); break;
                case 5:
                    if (!read.add(f.id)) read.remove(f.id);
                    save("read", read); refresh(); break;
                case 6:
                    new AlertDialog.Builder(this).setMessage(f.name + "\n"
                            + android.text.format.Formatter.formatFileSize(this, f.size) + "\n" + f.id)
                            .setPositiveButton("OK", null).show(); break;
                case 7: sharePdf(f); break;
                case 8:
                    if (mode.equals("Recent")) {
                        PdfRecentHistory.forget(this, f.id); recent.remove(f.id); refresh();
                    } else { excludedFolders.add(f.parent); applyExclusions(); }
                    break;
            }
        }).show();
    }

    private void rename(Item file) {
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
                            String newId;
                            if ("file".equals(uri.getScheme())) {
                                File source = new File(uri.getPath());
                                File target = new File(source.getParentFile(), newName);
                                if (!source.isFile() || !source.getName().equals(file.name)
                                        || !permittedLocal(DocumentFile.fromFile(source)) || target.exists()
                                        || !source.renameTo(target)) throw new java.io.IOException();
                                newId = target.getAbsolutePath();
                            } else {
                                Uri renamed = DocumentsContract.renameDocument(getContentResolver(), uri, newName);
                                if (renamed == null) throw new java.io.IOException();
                                newId = renamed.toString();
                            }
                            PdfRecentHistory.rename(this, file.id, newId, newName);
                            PdfReadingProgress.move(this, file.id, newId);
                            PdfReaderSettings.movePage(this, file.id, newId);
                            runOnUiThread(() -> {
                                if (closed) return;
                                if (!file.id.equals(newId)) {
                                    migrateSet(favorites, "favorites", file.id, newId);
                                    migrateSet(read, "read", file.id, newId);
                                }
                                readRecents();
                                message("Renamed");
                                scan();
                            });
                        } catch (Exception failed) {
                            runOnUiThread(() -> { if (!closed) message("Rename failed. Check permission and file name."); });
                        }
                    });
                }).show();
    }

    private void migrateSet(Set<String> set, String key, String oldId, String newId) {
        if (set.remove(oldId)) { set.add(newId); save(key, set); }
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
        if (mode.equals("Bookmarks")) {
            List<Integer> pages = PdfStudyStorage.bookmarks(this, f.id);
            if (!pages.isEmpty()) {
                String[] labels = new String[pages.size()];
                for (int j = 0; j < pages.size(); j++) labels[j] = "Page " + (pages.get(j) + 1);
                new AlertDialog.Builder(this).setTitle(f.name)
                        .setItems(labels, (d, n) -> launch(f, pages.get(n))).show();
                return;
            }
        }
        launch(f, -1);
    }

    private void launch(Item f, int page) {
        Intent intent = new Intent(this, PdfActivity.class);
        Uri uri = PdfCovers.uri(f.id);
        if ("file".equals(uri.getScheme())) intent.putExtra("file_path", uri.getPath());
        else intent.setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (page >= 0) intent.putExtra("initial_page", page);
        try { startActivity(intent); }
        catch (RuntimeException failure) { message("PDF unavailable. Open it again from your device."); }
    }

    private void readRecents() {
        recent.clear();
        recent.addAll(PdfRecentHistory.ids(this));
    }

    @Override protected void onResume() {
        super.onResume();
        if (grid == null) return;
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
        }
        readRecents();
        refresh();
    }

    @Override public void onBackPressed() {
        if (session.merging) { message("Finishing merge…"); return; }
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
        if (search != null) search.removeCallbacks(searchChanged);
        io.shutdownNow();
        actionsIo.shutdown();
        super.onDestroy();
    }
}
