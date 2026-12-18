package com.study.pwjarvis;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.*;
import java.util.*;
import com.study.pwjarvis.PdfIndex.Item;

/** Opt-in, local, rebuildable index. Query results are filtered against the current file versions. */
final class PdfTextIndex implements Closeable {
    private final SQLiteDatabase db;
    private final Context app;
    private static File path(Context c) { return new File(c.getCacheDir(),"pdf-text-v2.db"); }
    PdfTextIndex(Context c) {
        app=c.getApplicationContext();
        PDFBoxResourceLoader.init(app);
        db=SQLiteDatabase.openOrCreateDatabase(path(app),null);
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS pages USING fts4(doc,body,notindexed=doc,tokenize=unicode61)");
        db.execSQL("CREATE TABLE IF NOT EXISTS finished(id TEXT PRIMARY KEY,version TEXT)");
    }
    @Override public void close() { db.close(); }
    static void clear(Context c) { SQLiteDatabase.deleteDatabase(path(c)); }
    static Set<String> search(Context c,String term) {
        Set<String> matches=new HashSet<>();
        if(!path(c).isFile()) return matches;
        String phrase=term.replaceAll("[^\\p{L}\\p{M}\\p{N}]+"," ").trim();
        if(phrase.isEmpty() || phrase.length()>256) return matches;
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(path(c).getPath(),null,SQLiteDatabase.OPEN_READONLY);
            Cursor rows=db.rawQuery("SELECT DISTINCT doc FROM pages WHERE body MATCH ?",
                    new String[]{"\""+phrase+"\""})) {
            while(rows.moveToNext() && !Thread.currentThread().isInterrupted()) matches.add(rows.getString(0));
        } catch(RuntimeException unavailable) { /* Name, folder and tag searches stay available. */ }
        return matches;
    }
    boolean add(Item f) {
        if(f.size==0 || Thread.currentThread().isInterrupted()) return false;
        String version=PdfCatalog.version(f);
        try (Cursor old=db.rawQuery("SELECT version FROM finished WHERE id=?",new String[]{f.id})) {
            if(old.moveToFirst() && version.equals(old.getString(0)) && f.modified>0 && f.size>0) return true;
        }
        // Store one page at a time. An interrupted document is retried from scratch.
        try(InputStream stream=app.getContentResolver().openInputStream(PdfCovers.uri(f.id));
            PDDocument document=PDDocument.load(stream,MemoryUsageSetting.setupTempFileOnly().setTempDir(app.getCacheDir()))) {
            if(!document.getCurrentAccessPermission().canExtractContent()) return false;
            PDFTextStripper stripper=new PDFTextStripper();
            db.execSQL("DELETE FROM pages WHERE doc IN (SELECT version FROM finished WHERE id=?) OR doc=?",
                    new Object[]{f.id,version});
            db.execSQL("DELETE FROM finished WHERE id=?",new Object[]{f.id});
            for(int n=1;n<=document.getNumberOfPages();n++) {
                if(Thread.currentThread().isInterrupted()) return false;
                if(app.getCacheDir().getUsableSpace()<64L*1024*1024) return false;
                stripper.setStartPage(n); stripper.setEndPage(n);
                String text=stripper.getText(document);
                if(!text.trim().isEmpty()) db.execSQL("INSERT INTO pages(doc,body) VALUES(?,?)",new Object[]{version,text});
            }
            db.execSQL("INSERT OR REPLACE INTO finished(id,version) VALUES(?,?)",new Object[]{f.id,version});
            return true;
        } catch(Exception | OutOfMemoryError unavailable) { return false; }
    }
}
