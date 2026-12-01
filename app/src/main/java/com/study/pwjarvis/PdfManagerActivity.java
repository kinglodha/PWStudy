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
import java.util.*;
import java.util.concurrent.*;

/** Additive device-PDF browser. Never changes the existing home or video player. */
public class PdfManagerActivity extends Activity {
    private static final int PICK_TREE=6211, PICK_PDF=6212, STORAGE_ACCESS=6213, LEGACY_ACCESS=6214;
    private boolean automaticStorage;
    private String folderFilter;
    private final Map<String,String> automaticFolders=new LinkedHashMap<>();
    private final ExecutorService coverIo=Executors.newFixedThreadPool(2);
    private final Map<String,FileInfo> metadata=new HashMap<>();
    private final Map<String,ArrayList<java.lang.ref.WeakReference<ImageView>>> pendingCovers=new HashMap<>();
    private final Set<String> failedCovers=new HashSet<>();
    private static final class FileInfo {
        final String name,parent; final boolean directory; final long size,modified;
        FileInfo(String name,String parent,boolean directory,long size,long modified){
            this.name=name;this.parent=parent;this.directory=directory;this.size=size;this.modified=modified;
        }
    }
    private String documentKey(DocumentFile f){
        Uri uri=f.getUri();return "file".equals(uri.getScheme())?uri.getPath():uri.toString();
    }
    private FileInfo info(DocumentFile f){return metadata.get(documentKey(f));}
    private String nameOf(DocumentFile f){FileInfo m=info(f);return m==null?"PDF storage":m.name;}
    private boolean folderOf(DocumentFile f){FileInfo m=info(f);return m!=null&&m.directory;}
    private long sizeOf(DocumentFile f){FileInfo m=info(f);return m==null?0:m.size;}
    private long modifiedOf(DocumentFile f){FileInfo m=info(f);return m==null?0:m.modified;}
    private final ArrayList<DocumentFile> all=new ArrayList<>(), shown=new ArrayList<>();
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Map<String,Bitmap> thumbs=new LinkedHashMap<String,Bitmap>(64,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,Bitmap> e){return size()>48;}
    };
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
    private DocumentFile tree, currentFolder;
    private final Map<String,String> folderCovers=new HashMap<>();
    private final Set<String> hiddenPaths=new HashSet<>();
    private volatile boolean closed;
    private volatile int scanGeneration;
    private String mode="All PDFs", layout="Book Cover", order="Name A-Z";
    private boolean showHidden=false, showCovers=true, hideRead=false, folderPreview=true;
    private final Set<String> favorites=new HashSet<>(), read=new HashSet<>(), recent=new HashSet<>();
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private android.content.SharedPreferences prefs(){return getSharedPreferences("pdf_manager",MODE_PRIVATE);}
    private Set<String> stored(String key){if("recent".equals(key))return new HashSet<>(PdfRecentHistory.ids(this));try{return new HashSet<>(prefs().getStringSet(key,Collections.emptySet()));}catch(ClassCastException e){return new HashSet<>();}}
    private boolean safeBoolean(String key,boolean fallback){try{return prefs().getBoolean(key,fallback);}catch(ClassCastException e){return fallback;}}
    private String safeString(String key,String fallback){try{String value=prefs().getString(key,fallback);return value==null?fallback:value;}catch(ClassCastException e){return fallback;}}
    private void save(String key,Set<String> set){prefs().edit().putStringSet(key,new HashSet<>(set)).apply();}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        // Android 15 enforces edge-to-edge for target SDK 35. Own the insets explicitly.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        getWindow().setStatusBarColor(0xff39489e);getWindow().setNavigationBarColor(0xff39489e);
        shortcuts=new PdfFolderShortcuts(this);
        favorites.addAll(stored("favorites"));read.addAll(stored("read"));recent.addAll(stored("recent"));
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
        LinearLayout tabs=new LinearLayout(this);bottomTabs=tabs;
        String[] icons={"⌂","▤","▣","◷","♥","★"};
        String[] names={"Home","Library","Folder","Recent","Favorites","Bookmarks"};
        for(int k=0;k<names.length;k++){
            String tab=names[k];TextView t=tool(icons[k]+"\n"+tab,tab,()->{if(tab.equals("Home")){goHome();return;}mode=tab;folderFilter=null;if(tab.equals("Folder"))currentFolder=tree;renderFolderStrip();refresh();});
            t.setTextSize(11);t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);tabLabels.add(t);tabs.addView(t,new LinearLayout.LayoutParams(0,dp(56),1));
        }
        search=new EditText(this);search.setSingleLine(true);search.setHint("Search all PDFs");
        search.setTextColor(-1);search.setHintTextColor(0xffaaaaaa);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int before,int count){refresh();}
            public void afterTextChanged(Editable e){}
        });
        root.addView(search,new LinearLayout.LayoutParams(-1,dp(48)));
        status=new TextView(this);status.setTextColor(-1);status.setPadding(dp(8),dp(8),0,dp(8));root.addView(status);
        grid=new GridView(this);grid.setVerticalSpacing(dp(8));grid.setHorizontalSpacing(dp(6));
        adapter=new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int p){return shown.get(p);}
            public long getItemId(int p){return p;}
            public View getView(int p,View old,android.view.ViewGroup parent){
                DocumentFile f=shown.get(p);
                boolean rowLayout=layout.equals("List")||layout.equals("Condensed");
                LinearLayout cell=new LinearLayout(PdfManagerActivity.this);cell.setOrientation(rowLayout?0:1);cell.setGravity(Gravity.CENTER_VERTICAL);
                cell.setPadding(dp(6),dp(6),dp(6),dp(6));
                android.graphics.drawable.GradientDrawable background=new android.graphics.drawable.GradientDrawable();
                background.setColor(light?0xffffffff:0xff3e3e42);background.setCornerRadius(dp(rowLayout?12:2));cell.setBackground(background);
                String document=documentKey(f);
                int progress=PdfReadingProgress.percent(PdfManagerActivity.this,document);
                if(showCovers && !layout.equals("Condensed") && (!folderOf(f)||folderPreview)){
                    ImageView image=new ImageView(PdfManagerActivity.this);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    image.setBackgroundColor(light?0xffedf0f4:0xff424b55);
                    cell.addView(image,new LinearLayout.LayoutParams(rowLayout?dp(50):-1,dp(layout.equals("Book Cover")?170:layout.equals("Grid")?130:66)));
                    String key=folderOf(f)?folderCovers.get(documentKey(f)):f.getUri().toString();Bitmap cached;
                    synchronized(thumbs){cached=thumbs.get(key);}
                    if(cached!=null)image.setImageBitmap(cached);
                    else {image.setImageResource(folderOf(f)?android.R.drawable.ic_menu_agenda:android.R.drawable.ic_menu_gallery);if(key!=null)loadCover(key,image);}
                }
                LinearLayout details=new LinearLayout(PdfManagerActivity.this);details.setOrientation(1);details.setPadding(dp(5),0,0,0);
                cell.addView(details,new LinearLayout.LayoutParams(rowLayout?0:-1,-2,rowLayout?1:0));
                TextView name=new TextView(PdfManagerActivity.this);
                name.setText(nameOf(f));name.setTextColor(foreground());name.setTextSize(layout.equals("Condensed")?13:14);name.setTypeface(null,Typeface.BOLD);
                name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);details.addView(name);
                TextView meta=new TextView(PdfManagerActivity.this);
                String state=mode.equals("Recent")?"Page "+(PdfReaderSettings.lastPage(PdfManagerActivity.this,document)+1):read.contains(document)?"Completed":progress>=100?"Last page":progress>0?progress+"%":"PDF";
                String size=android.text.format.Formatter.formatShortFileSize(PdfManagerActivity.this,sizeOf(f));
                meta.setText(folderOf(f)?"Folder":state+(sizeOf(f)>0?" · "+size:"")+(rowLayout?" · "+dateLabel(f):"")+(rowLayout&&automaticStorage&&info(f)!=null&&info(f).parent!=null?" · "+new java.io.File(info(f).parent).getName():""));
                meta.setTextSize(11);meta.setTextColor(secondary());LinearLayout actionsRow=new LinearLayout(PdfManagerActivity.this);actionsRow.setGravity(Gravity.CENTER_VERTICAL);
                if(rowLayout){details.addView(meta);if(progress>0&&!folderOf(f)){ProgressBar indicator=new ProgressBar(PdfManagerActivity.this,null,android.R.attr.progressBarStyleHorizontal);indicator.setMax(100);indicator.setProgress(progress);details.addView(indicator,new LinearLayout.LayoutParams(-1,dp(5)));}}else actionsRow.addView(meta,new LinearLayout.LayoutParams(0,dp(34),1));
                if(!folderOf(f)){TextView heart=new TextView(PdfManagerActivity.this);heart.setText(favorites.contains(documentKey(f))?"♥":"♡");heart.setTextSize(22);heart.setTextColor(favorites.contains(document)?0xffef8b25:foreground());heart.setGravity(Gravity.CENTER);actionsRow.addView(heart,new LinearLayout.LayoutParams(dp(32),dp(34)));heart.setOnClickListener(v->{String id=documentKey(f);if(!favorites.add(id))favorites.remove(id);save("favorites",favorites);refresh();});}
                TextView menu=new TextView(PdfManagerActivity.this);menu.setText("⋮");menu.setTextSize(22);menu.setTextColor(foreground());menu.setGravity(Gravity.CENTER);actionsRow.addView(menu,new LinearLayout.LayoutParams(dp(32),dp(34)));menu.setOnClickListener(v->actions(f));if(rowLayout)cell.addView(actionsRow);else details.addView(actionsRow);
                cell.setOnClickListener(v->open(f));
                final Handler handler=new Handler(Looper.getMainLooper());
                final boolean[] fired={false}, moved={false};
                final float[] origin={0,0};
                Runnable action=()->{if(!closed&&!folderOf(f)){fired[0]=true;cell.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);rename(f);}};
                cell.setOnTouchListener((v,event)->{
                    switch(event.getActionMasked()){
                        case MotionEvent.ACTION_DOWN: fired[0]=false;moved[0]=false;origin[0]=event.getX();origin[1]=event.getY();handler.postDelayed(action,4000);return true;
                        case MotionEvent.ACTION_MOVE:
                            int slop=ViewConfiguration.get(PdfManagerActivity.this).getScaledTouchSlop();
                            if(Math.abs(event.getX()-origin[0])>slop||Math.abs(event.getY()-origin[1])>slop){moved[0]=true;handler.removeCallbacks(action);}return true;
                        case MotionEvent.ACTION_POINTER_DOWN:case MotionEvent.ACTION_CANCEL:moved[0]=true;handler.removeCallbacks(action);return true;
                        case MotionEvent.ACTION_UP:handler.removeCallbacks(action);if(!fired[0]&&!moved[0])v.performClick();return true;
                    }return true;
                });
                cell.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){}public void onViewDetachedFromWindow(View v){handler.removeCallbacks(action);}});
                return cell;
            }
        };
        grid.setAdapter(adapter);root.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        root.addView(tabs);
        setContentView(root);applyLibraryTheme();setLayout();
        androidx.core.view.ViewCompat.requestApplyInsets(root);
        String saved=shortcuts.active();
        if(hasStorageAccess()) useAutomaticStorage();
        else if(saved!=null)selectFolder(saved);else {renderFolderStrip();status.setText("Tap All to grant storage access once and discover every PDF folder.");}
    }
    private boolean hasStorageAccess(){
        if(Build.VERSION.SDK_INT>=30)return Environment.isExternalStorageManager();
        return checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    private void requestStorage(){
        if(hasStorageAccess()){useAutomaticStorage();return;}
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
        tree=DocumentFile.fromFile(Environment.getExternalStorageDirectory());currentFolder=tree;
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
    private void addFolderChip(String name,boolean active,Runnable action){
        Button chip=button(name,action);TweakControls.button(chip,light,active);chip.setSingleLine();chip.setMaxWidth(dp(180));chip.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,dp(40));params.setMargins(dp(3),0,dp(3),0);folderStrip.addView(chip,params);
    }
    private Button button(String label,Runnable run){Button b=new Button(this);b.setText(label);TweakControls.button(b,light,false);b.setOnClickListener(v->run.run());return b;}
    private void goHome(){
        startActivity(new Intent(this,MainActivity.class).putExtra("go_home",true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
    private void renderFolderStrip(){
        if(folderStrip==null)return;
        folderStrip.removeAllViews();
        addFolderChip("All",automaticStorage&&folderFilter==null,()->{if(automaticStorage){folderFilter=null;mode="All PDFs";renderFolderStrip();refresh();}else requestStorage();});
        if(automaticStorage){
            ArrayList<Map.Entry<String,String>> tabs=new ArrayList<>(automaticFolders.entrySet());
            tabs.sort((a,b)->a.getValue().compareToIgnoreCase(b.getValue()));
            for(Map.Entry<String,String> item:tabs){String key=item.getKey();addFolderChip(item.getValue(),key.equals(folderFilter),()->{folderFilter=key;mode="All PDFs";filter="All files";renderFolderStrip();refresh();});}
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
        Button manage=button("Manage",this::manageFolders);folderStrip.addView(manage,new LinearLayout.LayoutParams(-2,dp(40)));
    }
    private void selectFolder(String uri){
        if(closed)return;
        try{
            DocumentFile selected=DocumentFile.fromTreeUri(this,Uri.parse(uri));
            if(selected==null)throw new IllegalArgumentException("Invalid storage folder");
            automaticStorage=false;folderFilter=null;automaticFolders.clear();
            shortcuts.activate(uri);tree=selected;currentFolder=tree;mode="All PDFs";filter="All files";
            scanGeneration++;scanning=true;all.clear();metadata.clear();folderCovers.clear();hiddenPaths.clear();
            search.setText("");renderFolderStrip();refresh();scan();
        }catch(Exception e){Toast.makeText(this,"Unable to access folder; add it again",Toast.LENGTH_LONG).show();}
    }
    private void manageFolders(){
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
                    if(active){
                        String next=shortcuts.active();
                        if(next!=null)selectFolder(next);
                        else {scanGeneration++;scanning=false;tree=null;currentFolder=null;all.clear();metadata.clear();refresh();}
                    }
                }).show();
        }).setNegativeButton("Close",null).show();
    }
    private void pickPdf(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(i,PICK_PDF);}catch(Exception e){Toast.makeText(this,"PDF picker unavailable",Toast.LENGTH_LONG).show();}
    }
    private void chooseTree(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(i,PICK_TREE);}catch(Exception e){Toast.makeText(this,"Storage picker unavailable",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==STORAGE_ACCESS){if(hasStorageAccess())useAutomaticStorage();else Toast.makeText(this,"Storage access not granted; you can choose a folder instead.",Toast.LENGTH_LONG).show();return;}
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
    private void scan(){
        if(closed)return;
        if(tree==null){refresh();return;}
        final int generation=++scanGeneration;scanning=true;
        status.setText("Scanning PDFs…");
        DocumentFile root=tree;
        final boolean auto=automaticStorage;
        io.execute(()->{
            ArrayList<DocumentFile> found=new ArrayList<>();
            ArrayDeque<DocumentFile> queue=new ArrayDeque<>();queue.add(root);
            HashSet<String> visited=new HashSet<>(), hidden=new HashSet<>();
            HashMap<String,String> previews=new HashMap<>(), parents=new HashMap<>();
            HashMap<String,FileInfo> discovered=new HashMap<>();
            Map<String,String> pdfFolders=new LinkedHashMap<>();
            int errors=0;
            try{discovered.put(documentKey(root),new FileInfo(root.getName()==null?"PDF storage":root.getName(),null,true,0,0));if(!root.canRead())errors++;}catch(Exception e){errors++;}
            while(!queue.isEmpty()&&visited.size()<20000&&found.size()<30000&&!closed&&generation==scanGeneration){
                DocumentFile dir=queue.removeFirst();
                if(!permittedLocal(dir)||!visited.add(documentKey(dir)))continue;
                try{for(DocumentFile child:dir.listFiles()){
                    if(closed||generation!=scanGeneration||found.size()>=30000)break;
                    if(!permittedLocal(child))continue;
                    String name=child.getName();
                    if(name==null)continue;
                    String id=documentKey(child),parent=documentKey(dir);
                    if(name.startsWith(".")||hidden.contains(parent))hidden.add(id);
                    boolean directory=child.isDirectory();
                    if(directory||name.toLowerCase(Locale.ROOT).endsWith(".pdf"))discovered.put(id,new FileInfo(name,parent,directory,directory?0:child.length(),child.lastModified()));
                    if(directory){queue.add(child);found.add(child);parents.put(id,parent);}
                    else if(name.toLowerCase(Locale.ROOT).endsWith(".pdf")){
                        found.add(child);
                        if(!hidden.contains(id)){String ancestor=parent;while(ancestor!=null){
                            if(!previews.containsKey(ancestor))previews.put(ancestor,child.getUri().toString());
                            FileInfo folder=discovered.get(ancestor);if(auto&&folder!=null&&!ancestor.equals(documentKey(root)))pdfFolders.put(ancestor,folder.name);
                            ancestor=parents.get(ancestor);
                        }}
                    }
                }}catch(Exception ignored){errors++;}
            }
            final int failed=errors;final boolean limited=!queue.isEmpty()||found.size()>=30000;
            runOnUiThread(()->{if(closed||generation!=scanGeneration)return;scanning=false;all.clear();all.addAll(found);metadata.clear();metadata.putAll(discovered);folderCovers.clear();folderCovers.putAll(previews);automaticFolders.clear();if(auto)automaticFolders.putAll(pdfFolders);renderFolderStrip();hiddenPaths.clear();hiddenPaths.addAll(hidden);failedCovers.clear();synchronized(thumbs){thumbs.clear();}refresh();if(failed>0||limited)status.append(" • Partial scan; check folder access or scan a smaller folder");});
        });
    }
    private void refresh(){
        if(grid==null)return;
        shown.clear();String q=search.getText().toString().toLowerCase(Locale.ROOT);
        recent.clear();recent.addAll(PdfRecentHistory.ids(this));
        List<DocumentFile> candidates=new ArrayList<>(all);
        if(mode.equals("Recent")){
            Set<String> known=new HashSet<>();for(DocumentFile f:all)known.add(documentKey(f));
            for(String id:PdfRecentHistory.ids(this)){
                if(!known.add(id))continue;
                try{
                    Uri uri=Uri.parse(id);
                    DocumentFile doc="content".equals(uri.getScheme())?DocumentFile.fromSingleUri(this,uri):id.startsWith("/")?DocumentFile.fromFile(new java.io.File(id)):null;
                    if(doc==null)continue;
                    metadata.put(id,new FileInfo(PdfRecentHistory.name(this,id),null,false,0,PdfRecentHistory.time(this,id)));
                    candidates.add(doc);
                }catch(Exception ignored){}
            }
        }
        for(DocumentFile f:candidates){
            String id=documentKey(f),name=nameOf(f);
            if(!showHidden&&(name.startsWith(".")||hiddenPaths.contains(id)))continue;
            if(automaticStorage&&folderFilter!=null&&(mode.equals("All PDFs")||mode.equals("Library"))){if(!id.startsWith(folderFilter+java.io.File.separator))continue;}
            if(mode.equals("Folder")){
                FileInfo m=info(f);
                DocumentFile wanted=currentFolder==null?tree:currentFolder;
                if(m==null||wanted==null||!documentKey(wanted).equals(m.parent))continue;
            }else if(folderOf(f))continue;
            if(!mode.equals("Recent")&&hideRead&&read.contains(id))continue;
            if(!mode.equals("Recent")&&!folderOf(f)){int progress=PdfReadingProgress.percent(this,id);if(filter.equals("Unread")&&(read.contains(id)||progress>0))continue;if(filter.equals("In progress")&&(read.contains(id)||progress<=0))continue;if(filter.equals("Completed")&&!read.contains(id))continue;}
            if(!name.toLowerCase(Locale.ROOT).contains(q))continue;
            if(mode.equals("Favorites")&&!favorites.contains(id))continue;
            if(mode.equals("Recent")&&!recent.contains(id)&&PdfRecentHistory.time(this,id)==0)continue;
            if(mode.equals("Bookmarks")&&PdfStudyStorage.bookmarks(this,id).isEmpty())continue;
            shown.add(f);
        }
        Collections.sort(shown,(a,b)->{
            if(folderOf(a)!=folderOf(b))return folderOf(a)?-1:1;
            if(mode.equals("Recent"))return Long.compare(PdfRecentHistory.time(this,documentKey(b)),PdfRecentHistory.time(this,documentKey(a)));
            if(order.equals("Newest"))return Long.compare(modifiedOf(b),modifiedOf(a));
            if(order.equals("Oldest"))return Long.compare(modifiedOf(a),modifiedOf(b));
            if(order.equals("Largest"))return Long.compare(sizeOf(b),sizeOf(a));
            String an=nameOf(a),bn=nameOf(b);
            return order.equals("Name Z-A")?bn.compareToIgnoreCase(an):an.compareToIgnoreCase(bn);
        });
        status.setText(scanning&&!mode.equals("Recent")?"Scanning PDFs…":tree==null&&!mode.equals("Recent")?"Tap All for automatic storage access":(mode.equals("Folder")&&currentFolder!=null?nameOf(currentFolder):mode)+" • "+shown.size()+" items • "+layout);
        for(TextView t:tabLabels){boolean active=t.getContentDescription().toString().equals(mode)||(mode.equals("All PDFs")&&t.getContentDescription().toString().equals("Library"));t.setTextColor(active?(light?0xffe64b40:0xffffffff):(light?0xff737986:0xffb9c4f2));}
        adapter.notifyDataSetChanged();
    }
    private void setLayout(){grid.setNumColumns(layout.equals("Book Cover")?3:layout.equals("Grid")?2:1);}
    private void options(){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);panel.setPadding(dp(18),dp(8),dp(18),dp(8));
        String[] names={"Folder preview","Show hidden","Show covers for added storage","Hide read books"};
        String[] keys={"folder_preview","hidden","covers","hide_read"};
        boolean[] values={folderPreview,showHidden,showCovers,hideRead};
        for(int i=0;i<names.length;i++){final int index=i;CheckBox c=new CheckBox(this);c.setText(names[i]);c.setChecked(values[i]);panel.addView(c);c.setOnCheckedChangeListener((v,on)->{prefs().edit().putBoolean(keys[index],on).apply();if(index==0)folderPreview=on;if(index==1)showHidden=on;if(index==2)showCovers=on;if(index==3)hideRead=on;refresh();});}
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("PDF display options").setView(panel).setNegativeButton("Close",null).create();
        for(String name:new String[]{"List","Condensed","Grid","Book Cover"})panel.addView(button((name.equals(layout)?"✓  ":"")+name,()->{layout=name;prefs().edit().putString("layout",layout).apply();setLayout();refresh();dialog.dismiss();}));
        panel.addView(button(light?"Use dark library":"Use light library",()->{light=!light;prefs().edit().putBoolean("light_library",light).apply();applyLibraryTheme();refresh();dialog.dismiss();}));
        panel.addView(button("Open PDF from device",()->{dialog.dismiss();pickPdf();}));
        panel.addView(button("Manage saved folders",()->{dialog.dismiss();manageFolders();}));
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
        status.setTextColor(foreground());search.setTextColor(foreground());search.setHintTextColor(secondary());
        for(int i=0;i<filterBar.getChildCount();i++)if(filterBar.getChildAt(i) instanceof Button)TweakControls.button((Button)filterBar.getChildAt(i),light,false);
        renderFolderStrip();
    }
    private String dateLabel(DocumentFile f){
        long time=modifiedOf(f);if(time<=0)return "Unknown date";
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
    private void sharePdf(DocumentFile f){
        try{Uri uri=f.getUri();if("file".equals(uri.getScheme())){if(!permittedLocal(f))throw new SecurityException();uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".provider",new java.io.File(uri.getPath()));}
            Intent send=new Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM,uri);send.setClipData(ClipData.newRawUri("PDF",uri));send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(send,"Share PDF"));}catch(Exception e){Toast.makeText(this,"Sharing unavailable",Toast.LENGTH_SHORT).show();}
    }
    private void actions(DocumentFile f){
        if(folderOf(f)){open(f);return;}
        String id=documentKey(f);
        new AlertDialog.Builder(this).setTitle(nameOf(f)).setItems(new String[]{"Preview / Open","Rename PDF",
            favorites.contains(id)?"Remove favorite":"Add favorite",read.contains(id)?"Mark unread":"Mark read",
            "File information","Share PDF"},(d,w)->{
            if(w==0)open(f);if(w==1)rename(f);
            if(w==2){if(!favorites.add(id))favorites.remove(id);save("favorites",favorites);refresh();}
            if(w==3){if(!read.add(id))read.remove(id);save("read",read);refresh();}
            if(w==4)new AlertDialog.Builder(this).setMessage(nameOf(f)+"\n"+android.text.format.Formatter.formatFileSize(this,sizeOf(f))+"\n"+id).setPositiveButton("OK",null).show();
            if(w==5)sharePdf(f);
        }).show();
    }
    private void rename(DocumentFile f){
        EditText input=new EditText(this);String old=nameOf(f);final String previousId=documentKey(f);
        input.setText(old.toLowerCase(Locale.ROOT).endsWith(".pdf")?old.substring(0,old.length()-4):old);
        new AlertDialog.Builder(this).setTitle("Rename PDF").setView(input).setNegativeButton("Cancel",null)
            .setPositiveButton("Rename",(d,w)->{
                String name=input.getText().toString().trim();
                if(name.isEmpty()||name.contains("/")||name.contains("\\")||name.equals(".")||name.equals("..")){
                    Toast.makeText(this,"Invalid file name",Toast.LENGTH_LONG).show();return;
                }
                String newName=name.toLowerCase(Locale.ROOT).endsWith(".pdf")?name:name+".pdf";
                io.execute(()->{
                    boolean ok=false;try{ok=f.renameTo(newName);}catch(Exception ignored){}
                    final boolean success=ok;
                    runOnUiThread(()->{if(closed)return;Toast.makeText(this,success?"Renamed":"Rename denied by storage provider",Toast.LENGTH_LONG).show();if(success){String newId=documentKey(f);if(previousId.equals(newId)&&recent.contains(previousId))PdfRecentHistory.record(this,newId,newName);if(!previousId.equals(newId)){migrateSet(favorites,"favorites",previousId,newId);migrateSet(read,"read",previousId,newId);PdfRecentHistory.rename(this,previousId,newId,newName);PdfReadingProgress.move(this,previousId,newId);PdfReaderSettings.movePage(this,previousId,newId);}scan();}});
                });
            }).show();
    }
    private void migrateSet(Set<String> set,String key,String oldId,String newId){if(set.remove(oldId)){set.add(newId);save(key,set);}}
    private void open(DocumentFile f){
        if(folderOf(f)){currentFolder=f;mode="Folder";search.setText("");refresh();return;}
        if(mode.equals("Bookmarks")){List<Integer> pages=PdfStudyStorage.bookmarks(this,documentKey(f));if(!pages.isEmpty()){String[] labels=new String[pages.size()];for(int j=0;j<pages.size();j++)labels[j]="Page "+(pages.get(j)+1);new AlertDialog.Builder(this).setTitle(nameOf(f)).setItems(labels,(d,n)->launch(f,pages.get(n))).show();return;}}
        launch(f,-1);
    }
    private void launch(DocumentFile f,int page){
        Intent i=new Intent(this,PdfActivity.class);
        if("file".equals(f.getUri().getScheme()))i.putExtra("file_path",documentKey(f));
        else i.setData(f.getUri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if(page>=0)i.putExtra("initial_page",page);
        try{
            if(!f.canRead())throw new java.io.IOException("File unavailable");
            startActivity(i);
        }catch(Exception e){android.util.Log.w("TweakRecent","PDF unavailable",e);Toast.makeText(this,"PDF unavailable. Open it again from your device.",Toast.LENGTH_LONG).show();}
    }
    private void loadCover(String key,ImageView view){
        if(closed||failedCovers.contains(key))return;
        view.setTag(key);
        ArrayList<java.lang.ref.WeakReference<ImageView>> waiting=pendingCovers.get(key);
        if(waiting!=null){waiting.add(new java.lang.ref.WeakReference<>(view));return;}
        waiting=new ArrayList<>();waiting.add(new java.lang.ref.WeakReference<>(view));pendingCovers.put(key,waiting);
        coverIo.execute(()->{
            Bitmap bitmap=null;
            try(ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(Uri.parse(key),"r")){
                if(fd!=null)try(PdfRenderer renderer=new PdfRenderer(fd)){
                    if(renderer.getPageCount()>0)try(PdfRenderer.Page page=renderer.openPage(0)){
                        float scale=Math.min(240f/page.getWidth(),360f/page.getHeight());int width=Math.max(1,Math.round(page.getWidth()*scale)),height=Math.max(1,Math.round(page.getHeight()*scale));
                        bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                        bitmap.eraseColor(Color.WHITE);page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    }
                }
            }catch(Exception ignored){}
            final Bitmap ready=bitmap;
            runOnUiThread(()->{ArrayList<java.lang.ref.WeakReference<ImageView>> targets=pendingCovers.remove(key);if(closed)return;if(ready==null){failedCovers.add(key);return;}synchronized(thumbs){thumbs.put(key,ready);}if(targets!=null)for(java.lang.ref.WeakReference<ImageView> ref:targets){ImageView target=ref.get();if(target!=null&&key.equals(target.getTag()))target.setImageBitmap(ready);}});
        });
    }
    @Override protected void onResume(){super.onResume();if(grid!=null){if(automaticStorage&&!hasStorageAccess()){automaticStorage=false;folderFilter=null;tree=null;currentFolder=null;scanGeneration++;scanning=false;all.clear();metadata.clear();automaticFolders.clear();renderFolderStrip();}refresh();}}
    @Override public void onBackPressed(){if(folderFilter!=null){folderFilter=null;mode="All PDFs";renderFolderStrip();refresh();return;}if(mode.equals("Folder")&&currentFolder!=null&&tree!=null&&!currentFolder.getUri().equals(tree.getUri())){currentFolder=currentFolder.getParentFile();refresh();}else if(!mode.equals("Library")&&!mode.equals("All PDFs")){mode="Library";refresh();}else super.onBackPressed();}
    @Override protected void onDestroy(){closed=true;scanGeneration++;io.shutdownNow();coverIo.shutdownNow();pendingCovers.clear();super.onDestroy();}
}
