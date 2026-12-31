package com.study.pwjarvis;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import androidx.core.content.FileProvider;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Uses only a synthetic PDF on a clean CI emulator with an isolated development package. */
public final class PdfSmoke extends Instrumentation {
    private boolean seed;
    private boolean canCloseLauncher;
    private Context app;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        seed="seed".equals(args.getString("phase"));
        canCloseLauncher="true".equals(args.getString("disposableEmulator"))
                && "ranchu".equals(android.os.Build.HARDWARE);
        start();
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
    @Override public void onStart() {
        Bundle report=new Bundle();
        try {
            app=getTargetContext();
            check(app.getPackageName().equals("com.study.tweek.dev"),"Test package isolation");
            File directory=new File(app.getCacheDir(),"shared-pages");
            directory.mkdirs();
            File file=new File(directory,"sample.pdf");
            SharedPreferences state=app.getSharedPreferences("smoke",0);
            int code=app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionCode;
            if(seed) {
                PdfDocument pdf=new PdfDocument();
                try(FileOutputStream out=new FileOutputStream(file)) {
                    Paint ink=new Paint();
                    ink.setTextSize(20);
                    for(int n=1;n<=4;n++) {
                        PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(400,600,n).create());
                        page.getCanvas().drawText("Physics notes "+n,60,140,ink);
                        pdf.finishPage(page);
                    }
                    pdf.writeTo(out);
                } finally { pdf.close(); }
                PdfInk.Mark ink=new PdfInk.Mark(PdfInk.LINE,Color.RED,.05f);
                ink.points.add(new android.graphics.PointF(.2f,.5f));
                ink.points.add(new android.graphics.PointF(.8f,.5f));
                PdfInk.save(app,file.getPath(),2,java.util.Collections.singletonList(ink));
                check(PdfBookmarks.save(app,file.getPath(),2,"Review",2),"Save bookmark");
                PdfReaderSettings.setRememberPage(app,true);
                PdfReaderSettings.setTheme(app,1);
                Activity before=launch(new Intent(app,PdfActivity.class).putExtra("file_path",file.getPath())
                        .putExtra("initial_page",2));
                waitForPage(before,"3/4");
                close(before);
                for(int n=0;n<100 && !before.isDestroyed();n++) SystemClock.sleep(50);
                check(before.isDestroyed(),"Reader lifecycle did not finish");
                check(PdfReaderSettings.lastPage(app,file.getPath())==2 && PdfReaderSettings.theme(app)==1,
                        "Reader did not save settings before upgrade");
                check(state.edit().putInt("version",code).commit(),"Seed failed");
            } else {
                int before=state.getInt("version",-1);
                check(before>0 && before<code,"Version did not increase");
                android.content.pm.PackageInfo installed=app.getPackageManager().getPackageInfo(app.getPackageName(),
                        android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
                android.content.pm.PackageInfo test=app.getPackageManager().getPackageArchiveInfo(
                        app.getApplicationInfo().sourceDir,android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
                check(test!=null && TweakUpdate.compare(installed,test).contains("Same build"),"Same version check");
                test.setLongVersionCode(before);
                check(TweakUpdate.compare(test,installed).contains("version is newer"),"Forward version check");
                check(TweakUpdate.compare(installed,test).contains("Older build"),"Downgrade check");
                test.packageName="com.study.tweek.preview";
                check(TweakUpdate.compare(installed,test).contains("Different package"),"Preview check");
                check(file.isFile() && PdfBookmarks.contains(app,file.getPath(),2),"Bookmark lost");
                check(PdfBookmarks.list(app,file.getPath()).get(0).label==2,"Label lost");
                check(PdfReaderSettings.theme(app)==1,"Theme lost, observed "+PdfReaderSettings.theme(app));
                check(PdfReaderSettings.lastPage(app,file.getPath())==2,
                        "Position lost, observed "+PdfReaderSettings.lastPage(app,file.getPath()));
                check(PdfInk.read(app,file.getPath(),2).size()==1 && PdfInk.read(app,file.getPath(),1).isEmpty(),
                        "Markup lost or moved");
                check(PdfInk.summary(app,file.getPath(),4).get(0).page==2,"Wrong page in summary");
                Bitmap probe=Bitmap.createBitmap(200,200,Bitmap.Config.ARGB_8888);
                probe.eraseColor(Color.WHITE);
                PdfInk.overlay(app,file.getPath(),2,probe);
                check(probe.getPixel(100,100)==Color.RED && probe.getPixel(10,10)==Color.WHITE,
                        "Markup did not render at the saved position");
                probe.recycle();
                Intent path=PdfViewerLauncher.intent(app,file.getPath(),-1);
                check("content".equals(path.getScheme()),"FileProvider URI required");
                check(file.getPath().equals(path.getStringExtra(PdfViewerLauncher.LOCAL_ID)),"Lost saved identity");
                try {
                    PdfViewerLauncher.intent(app,"https://example.invalid/document.pdf",0);
                    throw new AssertionError("Remote URI accepted");
                } catch(IllegalArgumentException expected) { }
                Activity reader=launch(path);
                waitForPage(reader,"3/4");
                waitForAppWindow(reader);
                sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
                waitForPage(reader,"4/4");
                screenshot("page",null);
                close(reader);
                Uri uri=FileProvider.getUriForFile(app,app.getPackageName()+".provider",file);
                Activity granted=launch(PdfViewerLauncher.intent(app,uri.toString(),1));
                waitForPage(granted,"2/4");
                close(granted);
                SharedPreferences libraryPrefs=app.getSharedPreferences("pdf_manager",0);
                boolean preview=libraryPrefs.getBoolean("folder_preview",true);
                for(boolean light:new boolean[]{false,true}) {
                    libraryPrefs.edit().putBoolean("light_library",light).commit();
                    Activity library=launch(new Intent(app,PdfManagerActivity.class));
                    String theme=light?"light":"dark";
                    screenshot(theme,light);
                    checkLabelFits(library,"Documents");
                    checkLabelFits(library,"Bookmarks");
                    runOnMainSync(()->{
                        View button=find(library.getWindow().getDecorView(),"PDF display options");
                        if(button!=null) button.performClick();
                    });
                    screenshot(theme+"-sheet",light);
                    check(!library.hasWindowFocus(),"Sheet missing");
                    togglePreview(libraryPrefs,preview);
                    preview=!preview;
                    sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                    close(library);
                }
                testRecentHistory(file);
                testConcurrentRecentHistoryRecords();
                testLauncherAliasSwitch();
                testRecentHistoryReadFailure(file);
                testSettingsRecovery();
                testViewportPersistence();
                testVideoSettings();
                testCopies(directory,file);
                testRecovery(directory,file);
                testContents(directory,file);
                PdfDailyGoal.set(app,10);
                PdfDailyGoal.opened(app,file.getPath(),0);
                PdfDailyGoal.opened(app,file.getPath(),0);
                PdfDailyGoal.opened(app,file.getPath(),1);
                check(PdfDailyGoal.count(app)==2,"Repeated page counted twice");
                PdfDailyGoal.set(app,0);
                check(PdfDailyGoal.count(app)==0,"Goal history not cleared");
            }
            report.putString("stream","PDF_SMOKE_OK "+code+"\n");
            finish(Activity.RESULT_OK,report);
        } catch(Throwable error) {
            try { screenshot("failure",null); } catch(Throwable ignored) { }
            report.putString("stream",android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED,report);
        }
    }
    // Require the app's window before sending keys, capturing UI or changing a switch.
    // A sheet has its own window, so only the reader needs an Activity focus check.
    private AccessibilityNodeInfo waitForAppWindow(Activity reader) {
        boolean[] focused={false};
        long deadline=SystemClock.elapsedRealtime()+10000;
        do {
            AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
            if(root!=null && app.getPackageName().equals(String.valueOf(root.getPackageName()))) {
                if(reader==null) return root;
                runOnMainSync(()->focused[0]=reader.hasWindowFocus());
                if(focused[0]) return root;
            } else if(canCloseLauncher && closeStalledLauncher(root)) {
                canCloseLauncher=false;
            }
            SystemClock.sleep(200);
        } while(SystemClock.elapsedRealtime()<deadline);
        throw new AssertionError(reader==null?"App window not active":"Reader did not gain window focus");
    }
    // Wait reopens the same system prompt over subsequent screens. Only close
    // the stalled Pixel Launcher on the disposable emulator, never an app ANR.
    private boolean closeStalledLauncher(AccessibilityNodeInfo root) {
        if(root==null || !"android".equals(String.valueOf(root.getPackageName()))) return false;
        for(AccessibilityNodeInfo title:root.findAccessibilityNodeInfosByText("Pixel Launcher")) {
            String text=String.valueOf(title.getText()).replace('\u2019','\'');
            if(!"Pixel Launcher isn't responding".equals(text)) continue;
            for(AccessibilityNodeInfo button:root.findAccessibilityNodeInfosByText("Close app")) {
                if("Close app".equals(String.valueOf(button.getText())) && button.isEnabled()
                        && button.isClickable() && button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    android.util.Log.w("PDF_CHECK","Closed stalled Pixel Launcher on the test emulator");
                    return true;
                }
            }
        }
        return false;
    }
    private void checkLabelFits(Activity library,String text) {
        boolean[] fits={false};
        runOnMainSync(()->{
            View v=find(library.getWindow().getDecorView(),text);
            if(!(v instanceof TextView) || !v.isShown()) return;
            TextView label=(TextView)v;
            android.text.Layout layout=label.getLayout();
            int width=label.getWidth()-label.getCompoundPaddingLeft()-label.getCompoundPaddingRight();
            fits[0]=layout!=null && layout.getLineCount()==1 && layout.getEllipsisCount(0)==0
                    && layout.getLineWidth(0)<=width;
        });
        check(fits[0],"Missing or clipped library label: "+text);
    }
    // Check the actual bottom sheet, including saved state after switching themes.
    private void togglePreview(SharedPreferences prefs,boolean expected) {
        AccessibilityNodeInfo root=waitForAppWindow(null);
        for(AccessibilityNodeInfo option:root.findAccessibilityNodeInfosByText("Folder preview")) {
            if(!option.isCheckable()) continue;
            check(option.isChecked()==expected,"Folder preview state was not restored");
            check(option.performAction(AccessibilityNodeInfo.ACTION_CLICK),"Folder preview click failed");
            waitForIdleSync();
            check(prefs.contains("folder_preview") && prefs.getBoolean("folder_preview",expected)!=expected,
                    "Folder preview change was not saved");
            return;
        }
        throw new AssertionError("No checkable Folder preview option");
    }
    private Uri empty(File folder,String name) throws Exception {
        File file=new File(folder,name+".pdf");
        check(file.createNewFile(),"Destination must be new");
        return FileProvider.getUriForFile(app,app.getPackageName()+".provider",file);
    }

    private void testRecentHistory(File original) {
        SharedPreferences history=app.getSharedPreferences("smoke_recent",Context.MODE_PRIVATE);
        Context isolated=new android.content.ContextWrapper(app) {
            @Override public SharedPreferences getSharedPreferences(String name,int mode) {
                return history;
            }
        };
        String folder=original.getParent();
        String uri=Uri.fromFile(original.getParentFile()).toString();
        String encodedDirectory=uri+"%252F?view=1";
        String provider=FileProvider.getUriForFile(app,app.getPackageName()+".provider",original).toString();
        String contentDirectory="content://"+app.getPackageName()+".provider/document/folder%252F?view=1";
        String contentNestedDirectory="content://"+app.getPackageName()+".provider/document/folder%25252F?view=1";
        StringBuilder oversizedBuilder = new StringBuilder("content://"+app.getPackageName()+".provider/document/");
        for (int i = 0; i < 8193; i++) oversizedBuilder.append('x');
        String oversizedId = oversizedBuilder.toString();
        String path=original.getPath();
        String invalidHighSurrogate=folder+"/bad"+new String(new char[]{(char) 0xD800})+".pdf";
        String invalidLowSurrogate=folder+"/bad"+new String(new char[]{(char) 0xDC00})+".pdf";
        String[] invalid={"/",folder+"/",folder+"%252F","file:///",uri+"/?view=1",
                uri+"%2f#section",encodedDirectory,uri+"%2525252F#section",
                "file://remote/notes.pdf",folder+"/%2500.pdf",
                contentDirectory,contentNestedDirectory,
                "content://"+app.getPackageName()+".provider/document/?view=1", oversizedId,
                invalidHighSurrogate,invalidLowSurrogate};
        String queried=Uri.fromFile(original)+"?return=/";
        String contentQueried=provider+"?return=/";
        String supplementary=path+"/note-"+new String(Character.toChars(0x1F4D8))+".pdf";
        java.util.Set<String> valid=new java.util.HashSet<>(java.util.Arrays.asList(
                path,queried,provider,contentQueried,supplementary));
        history.edit().clear().apply();
        for(String id:valid) PdfRecentHistory.record(isolated,id,"Notes");
        check(PdfRecentHistory.ids(isolated).contains(supplementary),
                "Valid supplementary Recent PDF identifier was rejected");
        check(!PdfRecentHistory.ids(isolated).contains(invalidHighSurrogate)
                        && !PdfRecentHistory.ids(isolated).contains(invalidLowSurrogate),
                "Recent PDF identifier retained an isolated UTF-16 surrogate");
        PdfRecentHistory.record(isolated,path,"  Notes" + (char) 0 + "\n\t  ");
        check("Notes".equals(history.getString("recent_name:"+path,null)),
                "Recent PDF display name retained provider control characters");
        StringBuilder oversizedName = new StringBuilder();
        for (int i = 0; i < 700; i++) oversizedName.append('x');
        PdfRecentHistory.record(isolated,path,oversizedName.toString());
        String storedName = history.getString("recent_name:"+path,null);
        check(storedName != null && storedName.length() == 512,
                "Recent PDF display name was not bounded");
        String malformedName = new String(new char[]{'A', (char) 0xD800, 'B', (char) 0xDC00, 'C'});
        PdfRecentHistory.record(isolated,path,malformedName);
        check("ABC".equals(history.getString("recent_name:"+path,null)),
                "Recent PDF display name retained isolated UTF-16 surrogates");
        history.edit().putString("recent_name:"+path,"Legacy" + (char) 0 + "\nTitle").commit();
        check("LegacyTitle".equals(PdfRecentHistory.name(isolated,path)),
                "Unsafe legacy display name was not sanitized on read");
        for(String id:invalid) PdfRecentHistory.record(isolated,id,"Bad entry");
        PdfRecentHistory.rename(isolated,path,encodedDirectory,"Bad rename");
        check(valid.equals(history.getStringSet("recent",null)),"Invalid write or valid PDF lost");
        check(!PdfRecentHistory.ids(isolated).contains(oversizedId), "Oversized Recent PDF identifier was accepted");
        check(PdfViewport.load(isolated, oversizedId, 0) == null, "Oversized viewport identifier was read");
        PdfViewport.move(isolated, path, oversizedId);
        check(PdfRecentHistory.ids(isolated).contains(path), "Oversized viewport destination changed Recent PDF history");
        // Legacy entries must be filtered on read without rewriting either history set.
        java.util.Set<String> legacy=new java.util.HashSet<>(java.util.Arrays.asList(invalid));
        history.edit().putStringSet("recent_recovery",legacy).apply();
        check(valid.equals(new java.util.HashSet<>(PdfRecentHistory.ids(isolated))),"Recent history filter");
        check(legacy.equals(history.getStringSet("recent_recovery",null)),"Recovery history rewritten");
        check(original.isFile(),"History changed the PDF");

        // A malformed legacy normal preference must not be replaced with an
        // empty set. New opens and renames are recorded in the recovery set.
        history.edit().putString("recent","legacy-damaged").remove("recent_recovery").apply();
        PdfRecentHistory.record(isolated,path,"Recovered Notes");
        check("legacy-damaged".equals(history.getString("recent",null)),
                "Recording replaced malformed normal history");
        java.util.Set<String> recovered=history.getStringSet("recent_recovery",null);
        check(recovered!=null && recovered.contains(path),
                "New PDF was not preserved in recovery history");
        check(PdfRecentHistory.ids(isolated).contains(path),
                "Recovered PDF was not visible in Recent PDFs");

        String recoveredUri="content://"+app.getPackageName()+".provider/document/recovered%253Anotes.pdf";
        PdfRecentHistory.rename(isolated,path,recoveredUri,"Recovered notes");
        check("legacy-damaged".equals(history.getString("recent",null)),
                "Renaming replaced malformed normal history");
        recovered=history.getStringSet("recent_recovery",null);
        check(recovered!=null && !recovered.contains(path) && recovered.contains(recoveredUri),
                "Rename did not preserve the recovery entry");
        check(PdfRecentHistory.ids(isolated).contains(recoveredUri),
                "Renamed recovery PDF was not visible");
        String cleanedNameUri="content://"+app.getPackageName()+".provider/document/cleaned-name.pdf";
        PdfRecentHistory.rename(isolated,recoveredUri,cleanedNameUri,"  Clean" + (char) 0 + "\nTitle  ");
        check("CleanTitle".equals(PdfRecentHistory.name(isolated,cleanedNameUri)),
                "Renamed Recent PDF title retained provider control characters");
        check(original.isFile(),"History recovery changed the source PDF");

        // A malformed recovery preference must remain untouched while a valid
        // normal history set continues to accept opens and rename callbacks.
        String malformedRecovery="legacy-recovery-damaged";
        history.edit().putStringSet("recent",new java.util.HashSet<>(java.util.Collections.singleton(path)))
                .putString("recent_recovery",malformedRecovery).commit();
        String secondUri="content://"+app.getPackageName()+".provider/document/second-notes.pdf";
        PdfRecentHistory.record(isolated,secondUri,"Second notes");
        check(malformedRecovery.equals(history.getString("recent_recovery",null)),
                "Recording replaced malformed recovery history");
        check(history.getStringSet("recent",null).contains(secondUri),
                "Valid normal history rejected a new PDF beside malformed recovery data");
        String renamedUri="content://"+app.getPackageName()+".provider/document/renamed-original.pdf";
        PdfRecentHistory.rename(isolated,path,renamedUri,"Renamed original");
        check(malformedRecovery.equals(history.getString("recent_recovery",null)),
                "Renaming replaced malformed recovery history");
        java.util.Set<String> afterMalformedRecovery=history.getStringSet("recent",null);
        check(afterMalformedRecovery!=null && !afterMalformedRecovery.contains(path)
                        && afterMalformedRecovery.contains(renamedUri)
                        && afterMalformedRecovery.contains(secondUri),
                "Rename lost valid normal history beside malformed recovery data");
        check(original.isFile(),"Malformed recovery handling changed the source PDF");

        // Forget removes history metadata only. Even when the URI is present in
        // both legacy sets, the underlying PDF must remain untouched.
        java.util.Set<String> duplicate= new java.util.HashSet<>(java.util.Collections.singleton(path));
        history.edit().putStringSet("recent",duplicate).putStringSet("recent_recovery",duplicate)
                .putLong("recent:"+path,123L).putString("recent_name:"+path,"Original notes").commit();
        PdfRecentHistory.forget(isolated,path);
        check(!history.getStringSet("recent",java.util.Collections.emptySet()).contains(path),
                "Forget retained the normal history entry");
        check(!history.getStringSet("recent_recovery",java.util.Collections.emptySet()).contains(path),
                "Forget retained the recovery history entry");
        check(!history.contains("recent:"+path) && !history.contains("recent_name:"+path),
                "Forget retained stale PDF metadata");
        check(original.isFile(),"Forget deleted the user's PDF file");

        // A delayed rename callback from the reader must not resurrect an item
        // after the user has explicitly forgotten it.
        String lateUri="content://"+app.getPackageName()+".provider/document/late-rename.pdf";
        PdfRecentHistory.rename(isolated,path,lateUri,"Late callback");
        check(!PdfRecentHistory.ids(isolated).contains(path)
                        && !PdfRecentHistory.ids(isolated).contains(lateUri),
                "Late rename callback resurrected a forgotten PDF");
        check(!history.contains("recent:"+lateUri) && !history.contains("recent_name:"+lateUri),
                "Late rename callback recreated forgotten metadata");
        check(original.isFile(),"Late rename callback changed the source PDF");
    }


    // Concurrent PDF opens must not overwrite one another's Recent history entries.
    private void testConcurrentRecentHistoryRecords() throws Exception {
        final int writers = 12;
        SharedPreferences history = app.getSharedPreferences(
                "smoke_recent_concurrent", Context.MODE_PRIVATE);
        history.edit().clear().commit();
        Context isolated = new android.content.ContextWrapper(app) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return history;
            }
        };
        CountDownLatch ready = new CountDownLatch(writers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread[] threads = new Thread[writers];
        java.util.Set<String> expected = new java.util.HashSet<>();
        for (int i = 0; i < writers; i++) {
            final String id = "content://" + app.getPackageName()
                    + ".provider/document/concurrent-" + i + ".pdf";
            expected.add(id);
            threads[i] = new Thread(() -> {
                ready.countDown();
                try {
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("Concurrent Recent PDF start timed out");
                    }
                    PdfRecentHistory.record(isolated, id, "Concurrent " + id);
                } catch (Throwable error) {
                    failure.compareAndSet(null, error);
                }
            }, "recent-pdf-writer-" + i);
            threads[i].start();
        }
        check(ready.await(5, TimeUnit.SECONDS), "Recent PDF writers did not become ready");
        start.countDown();
        for (Thread thread : threads) {
            thread.join(5000L);
            check(!thread.isAlive(), "Recent PDF writer did not finish");
        }
        if (failure.get() != null) {
            throw new AssertionError("Concurrent Recent PDF recording failed", failure.get());
        }
        java.util.Set<String> actual = history.getStringSet("recent", java.util.Collections.emptySet());
        check(expected.equals(actual), "Concurrent PDF opens lost Recent history entries");
        check(expected.equals(new java.util.HashSet<>(PdfRecentHistory.ids(isolated))),
                "Concurrent PDF opens were not all visible in Recent PDFs");
    }


    // Exercise Android's real PackageManager launcher-alias switch on the isolated Dev package.
    // Restore the initial alias even when an assertion fails so later smoke checks keep a valid launcher.
    private void testLauncherAliasSwitch() {
        String original = LauncherIcons.current(app);
        check(LauncherIcons.ORIGINAL.equals(original) || LauncherIcons.MINIMAL.equals(original),
                "Current launcher alias is not recognized: " + original);
        try {
            LauncherIcons.select(app, LauncherIcons.MINIMAL);
            check(LauncherIcons.MINIMAL.equals(LauncherIcons.current(app)),
                    "Android did not report the minimal launcher alias after selection");
            LauncherIcons.select(app, LauncherIcons.ORIGINAL);
            check(LauncherIcons.ORIGINAL.equals(LauncherIcons.current(app)),
                    "Android did not restore the default launcher alias");
            boolean unknownAliasRejected = false;
            try {
                LauncherIcons.select(app, "com.study.pwjarvis.TweakUnknownLauncher");
            } catch (IllegalArgumentException expected) {
                unknownAliasRejected = true;
            }
            check(unknownAliasRejected, "Unknown launcher alias was accepted");
            check(LauncherIcons.ORIGINAL.equals(LauncherIcons.current(app)),
                    "Rejected launcher alias changed the active icon");
        } finally {
            LauncherIcons.select(app, original);
        }
    }

    private void testRecentHistoryReadFailure(File original) {
        Context unavailable = new android.content.ContextWrapper(app) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                throw new IllegalStateException("simulated Recent PDF preference failure");
            }
        };
        String path = original.getAbsolutePath();
        check(PdfRecentHistory.ids(unavailable).isEmpty(),
                "Unreadable Recent PDF preferences did not fail closed");
        check(PdfRecentHistory.time(unavailable, path) == 0L,
                "Unreadable Recent PDF timestamp did not use its safe default");
        check("PDF".equals(PdfRecentHistory.name(unavailable, path)),
                "Unreadable Recent PDF display name did not use its safe default");
        PdfRecentHistory.record(unavailable, path, "Unavailable history");
        PdfRecentHistory.rename(unavailable, path,
                "content://com.study.tweek.dev.provider/document/unavailable-rename.pdf",
                "Unavailable rename");
        PdfRecentHistory.forget(unavailable, path);
        check(original.isFile(),
                "Unavailable Recent PDF preferences changed the user's source file");
    }

    private void testSettingsRecovery() {
        // A wrong-typed Intent extra must fall back to the dashboard instead of
        // crashing SettingsActivity. This runs only in the isolated CI package.
        Activity malformed=launch(new Intent(app,SettingsActivity.class).putExtra("section",7));
        waitForPage(malformed,"Settings");
        check(find(malformed.getWindow().getDecorView(),"Search TWEAK settings")!=null,
                "Malformed Settings intent did not recover to dashboard");
        close(malformed);

        // An unknown but correctly typed section must also recover to the dashboard.
        Activity unknown=launch(new Intent(app,SettingsActivity.class).putExtra("section","unsupported-section"));
        waitForPage(unknown,"Settings");
        check(find(unknown.getWindow().getDecorView(),"Search TWEAK settings")!=null,
                "Unknown Settings section did not recover to dashboard");
        close(unknown);

        // System Back from a valid detail section must return to the dashboard,
        // not finish SettingsActivity or reopen the stale section after recreation.
        Activity detail=launch(new Intent(app,SettingsActivity.class).putExtra("section","pdf"));
        waitForPage(detail,"PDF viewer");
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        waitForPage(detail,"Settings");
        check(find(detail.getWindow().getDecorView(),"Search TWEAK settings")!=null,
                "Settings Back navigation did not restore dashboard");
        check(!detail.getIntent().hasExtra("section"),
                "Settings detail intent retained stale section after Back");

        // Recreate the Activity as Android does after configuration/process UI
        // recreation. The cleared launch intent must keep the dashboard visible.
        runOnMainSync(detail::recreate);
        waitForIdleSync();
        check(detail.isDestroyed(),"Settings Activity was not destroyed for recreation");
        AccessibilityNodeInfo recreatedRoot=null;
        long deadline=SystemClock.elapsedRealtime()+10000;
        do {
            AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
            if(root!=null && app.getPackageName().equals(String.valueOf(root.getPackageName()))) {
                java.util.List<AccessibilityNodeInfo> dashboard=
                        root.findAccessibilityNodeInfosByText("Search TWEAK settings");
                java.util.List<AccessibilityNodeInfo> heading=
                        root.findAccessibilityNodeInfosByText("Settings");
                if(!dashboard.isEmpty() && !heading.isEmpty()) {
                    recreatedRoot=root;
                    break;
                }
            }
            SystemClock.sleep(100);
        } while(SystemClock.elapsedRealtime()<deadline);
        check(recreatedRoot!=null,
                "Settings recreation did not restore the dashboard without a stale detail section");
    }

    private void testVideoSettings() {
        SharedPreferences controls = app.getSharedPreferences("tweak_player_controls_v1", Context.MODE_PRIVATE);
        Application application = (Application) app.getApplicationContext();
        final Activity[] resumed = {null};
        Application.ActivityLifecycleCallbacks lifecycle = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) {}
            @Override public void onActivityStarted(Activity activity) {}
            @Override public void onActivityResumed(Activity activity) {
                if (activity instanceof SettingsActivity) resumed[0] = activity;
            }
            @Override public void onActivityPaused(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) {}
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
            @Override public void onActivityDestroyed(Activity activity) {
                if (resumed[0] == activity) resumed[0] = null;
            }
        };
        application.registerActivityLifecycleCallbacks(lifecycle);
        try {
            controls.edit().remove("rotate_alpha").commit();
            android.util.Log.i("PDF_CHECK", "Video settings: navigate from dashboard");
            waitForAccessibilityText("Search TWEAK settings", 15000L);
            clickAccessibilityNode("Video player", 10000L);
            waitForAccessibilityText("62% · Balanced", 15000L);
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            check(root != null && app.getPackageName().equals(String.valueOf(root.getPackageName())),
                    "Video Settings window is not active");
            boolean opened = false;
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(
                    "Rotation button opacity: 62% · Balanced")) {
                if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    opened = true;
                    break;
                }
            }
            check(opened, "Could not open video opacity picker");
            waitForAccessibilityText("80% · More visible", 10000L);
            root = getUiAutomation().getRootInActiveWindow();
            boolean selected = false;
            if (root != null && app.getPackageName().equals(String.valueOf(root.getPackageName()))) {
                for (AccessibilityNodeInfo option : root.findAccessibilityNodeInfosByText("80% · More visible")) {
                    if (option.isClickable() && option.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        selected = true;
                        break;
                    }
                }
            }
            check(selected, "Could not select the 80 percent opacity option");
            long deadline = SystemClock.elapsedRealtime() + 3000L;
            while (Math.abs(controls.getFloat("rotate_alpha", -1f) - .80f) >= .001f
                    && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50L);
            check(Math.abs(controls.getFloat("rotate_alpha", -1f) - .80f) < .001f,
                    "Video opacity selection was not persisted");
            android.util.Log.i("PDF_CHECK", "Video settings: preference persisted");

            Activity settings = waitForResumedActivity(resumed, 5000L);
            check(settings != null, "Video Settings Activity was not resumed");
            runOnMainSync(settings::recreate);
            waitForAccessibilityText("80% · More visible", 15000L);
            waitForResumedActivity(resumed, 5000L);
            check(Math.abs(controls.getFloat("rotate_alpha", -1f) - .80f) < .001f,
                    "Video opacity was lost after Activity recreation");
            android.util.Log.i("PDF_CHECK", "Video settings: Activity recreation verified");
        } finally {
            application.unregisterActivityLifecycleCallbacks(lifecycle);
            // Reset only the isolated Dev test package's preference.
            controls.edit().remove("rotate_alpha").commit();
        }
    }

    private Activity waitForResumedActivity(Activity[] resumed, long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            Activity activity = resumed[0];
            if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) return activity;
            SystemClock.sleep(50L);
        }
        return null;
    }

    private void clickAccessibilityNode(String expected, long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        do {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root != null) {
                boolean inApp = app.getPackageName().equals(String.valueOf(root.getPackageName()));
                if (inApp) {
                    java.util.List<AccessibilityNodeInfo> matches =
                            root.findAccessibilityNodeInfosByText(expected);
                    boolean clicked = false;
                    for (AccessibilityNodeInfo node : matches) {
                        if (!node.isVisibleToUser()) {
                            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
                        } else if (!clicked && node.isClickable()) {
                            clicked = node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                        }
                        node.recycle();
                    }
                    root.recycle();
                    if (clicked) return;
                } else {
                    root.recycle();
                }
            }
            SystemClock.sleep(100L);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("Timed out clicking accessibility node: " + expected);
    }

    private void waitForAccessibilityText(String expected, long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        do {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root != null) {
                boolean inApp = app.getPackageName().equals(String.valueOf(root.getPackageName()));
                java.util.List<AccessibilityNodeInfo> matches =
                        inApp ? root.findAccessibilityNodeInfosByText(expected)
                                : java.util.Collections.emptyList();
                boolean found = !matches.isEmpty();
                for (AccessibilityNodeInfo node : matches) node.recycle();
                root.recycle();
                if (found) return;
            }
            SystemClock.sleep(100L);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("Timed out waiting for accessibility text: " + expected);
    }

    private void testViewportPersistence() throws Exception {
        final String id="content://com.study.tweek.ci/document/ci-viewport-malformed-state.pdf";
        final int page=2;
        android.content.SharedPreferences prefs=app.getSharedPreferences("pwstudy_pdf_settings",Context.MODE_PRIVATE);
        String key="viewport:"+PdfCovers.digest(id);
        boolean remember=PdfReaderSettings.rememberPage(app);
        try {
            PdfReaderSettings.setRememberPage(app,true);
            Bundle good=new Bundle();
            good.putFloat("pdf_viewport_zoom",2.5f);
            good.putFloat("pdf_center_x",0.25f);
            good.putFloat("pdf_center_y",0.75f);
            good.putInt("pdf_rotation",90);
            good.putBoolean("pdf_fit_width",true);
            PdfViewport.save(app,id,page,good);
            Bundle saved=PdfViewport.load(app,id,page);
            check(saved!=null && saved.getFloat("pdf_viewport_zoom")==2.5f
                    && saved.getFloat("pdf_center_x")==0.25f
                    && saved.getFloat("pdf_center_y")==0.75f
                    && saved.getInt("pdf_rotation")==90 && saved.getBoolean("pdf_fit_width"),
                    "Valid viewport was not persisted");
            Bundle malformedType=new Bundle();
            malformedType.putString("pdf_viewport_zoom","not-a-float");
            malformedType.putFloat("pdf_center_x",0.25f);
            malformedType.putFloat("pdf_center_y",0.75f);
            malformedType.putInt("pdf_rotation",90);
            malformedType.putBoolean("pdf_fit_width",true);
            PdfViewport.save(app,id,page,malformedType);
            Bundle after=PdfViewport.load(app,id,page);
            check(after!=null && after.getFloat("pdf_viewport_zoom")==2.5f
                    && after.getFloat("pdf_center_x")==0.25f
                    && after.getFloat("pdf_center_y")==0.75f
                    && after.getInt("pdf_rotation")==90,
                    "Wrong-typed Bundle overwrote the last known-good viewport");
            Bundle incomplete=new Bundle(good);
            incomplete.remove("pdf_center_y");
            PdfViewport.save(app,id,page,incomplete);
            after=PdfViewport.load(app,id,page);
            check(after!=null && after.getFloat("pdf_viewport_zoom")==2.5f,
                    "Incomplete Bundle overwrote the last known-good viewport");
            Bundle invalidZoom=new Bundle(good);
            invalidZoom.putFloat("pdf_viewport_zoom",65f);
            PdfViewport.save(app,id,page,invalidZoom);
            after=PdfViewport.load(app,id,page);
            check(after!=null && after.getFloat("pdf_viewport_zoom")==2.5f,
                    "Out-of-range zoom overwrote the last known-good viewport");
            Bundle invalidRotation=new Bundle(good);
            invalidRotation.putInt("pdf_rotation",45);
            PdfViewport.save(app,id,page,invalidRotation);
            after=PdfViewport.load(app,id,page);
            check(after!=null && after.getInt("pdf_rotation")==90,
                    "Invalid rotation overwrote the last known-good viewport");
            String validJson=prefs.getString(key,null);
            prefs.edit().putString(key,"{\"note\":\"escaped \\\"page\\\":9\",\"page\":2,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)!=null,
                    "Escaped key-like text inside a JSON string hid the real page number");
            prefs.edit().putString(key,"{\"note\":{\"page\":9,\"rotation\":180},\"page\":2,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)!=null,
                    "Nested JSON properties were mistaken for top-level viewport fields");
            prefs.edit().putString(key,"{\"p\\u0061ge\":2,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)!=null,
                    "Escaped JSON property name was not decoded");
            prefs.edit().putString(key,"{\"page\":2,\"p\\u0061ge\":2,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Duplicate decoded top-level page property was accepted");
            prefs.edit().putString(key,"{\"page\":2,\"rotation\":90,\"rot\\u0061tion\":180,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Duplicate decoded top-level rotation property was accepted");
            StringBuilder deeplyNested=new StringBuilder("0");
            for(int depth=0;depth<65;depth++) deeplyNested.insert(0,"{\"n\":").append('}');
            prefs.edit().putString(key,"{\"note\":"+deeplyNested+",\"page\":2,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Overly deep saved viewport JSON was parsed");
            StringBuilder boundaryNested=new StringBuilder("0");
            for(int depth=0;depth<64;depth++) boundaryNested.insert(0,"{\"n\":").append('}');
            prefs.edit().putString(key,"{\"note\":"+boundaryNested+",\"page\":2,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)!=null,
                    "Valid viewport at the maximum supported nesting depth was rejected");
            StringBuilder mixedNested=new StringBuilder("0");
            for(int depth=0;depth<64;depth++) {
                mixedNested.insert(0,depth%2==0?"[":"{\"n\":");
                mixedNested.append(depth%2==0?"]":"}");
            }
            prefs.edit().putString(key,"{\"note\":"+mixedNested+",\"page\":2,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)!=null,
                    "Valid mixed object/array nesting at the supported depth was rejected");
            prefs.edit().putString(key,"{\"note\":\"brackets ] } { [ and escaped \\\" quote\",\"page\":2,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check("2".equals(PdfJsonNumberToken.findTopLevelNumber(
                    prefs.getString(key,null),"page")),
                    "Brackets or escaped quotes inside strings corrupted token scanning");
            boolean mismatchedRejected=false;
            try {
                PdfJsonNumberToken.findTopLevelNumber(
                        "{\"note\":[{\"n\":0]],\"page\":2,\"rotation\":90}", "page");
            } catch (Exception expected) { mismatchedRejected=true; }
            check(mismatchedRejected,
                    "Mismatched JSON object/array delimiters passed structural preflight");
            StringBuilder oversized=new StringBuilder("{\"note\":\"");
            for(int size=0;size<4200;size++) oversized.append('x');
            oversized.append("\",\"page\":2,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}");
            prefs.edit().putString(key,oversized.toString()).commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Oversized saved viewport JSON was parsed");

            prefs.edit().putString(key,"{\"page\":2.5,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Fractional page number was accepted as an integer");
            prefs.edit().putString(key,"{\"page\":2,\"rotation\":90.5,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Fractional rotation was accepted as a right angle");
            prefs.edit().putString(key,"{\"page\":2.0000000000000001,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Precision-loss fractional page was rounded to an integer");
            prefs.edit().putString(key,"{\"page\":2,\"rotation\":90.000000000000001,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Precision-loss fractional rotation was rounded to an integer");
            prefs.edit().putString(key,"{\"page\":2147483648,\"rotation\":90,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Out-of-range page integer was accepted");
            prefs.edit().putString(key,"{\"page\":2,\"rotation\":2147483648,\"fit\":true,\"zoom\":2.5,\"x\":0.25,\"y\":0.75}").commit();
            check(PdfViewport.load(app,id,page)==null,
                    "Out-of-range rotation integer was accepted");
            prefs.edit().putString(key,validJson).commit();
        } finally {
            prefs.edit().remove(key).commit();
            PdfReaderSettings.setRememberPage(app,remember);
        }
    }

    private void testCopies(File folder,File original) throws Exception {
        String id=original.getPath();
        long bytes=original.length();
        Uri flat=empty(folder,"flat");
        check(PdfCopyTools.estimate(app,id,PdfCopyTools.LOW)>0,"Missing estimate");
        check(PdfCopyTools.convert(app,id,PdfCopyTools.FLATTEN,"",flat)==4,"Flattened page count");
        Uri locked=empty(folder,"locked");
        String pass=java.util.UUID.randomUUID().toString();
        PdfCopyTools.protect(app,id,locked,pass,false);
        Uri unlocked=empty(folder,"unlocked");
        PdfCopyTools.protect(app,locked.toString(),unlocked,pass,true);
        check(PdfCovers.count(app,unlocked.toString())==4,"Password round trip");
        for(boolean png:new boolean[]{true,false}) {
            java.util.List<Uri> pages=PdfGallery.export(app,id,"4,2",png);
            try {
                check(pages.size()==2,"Image count");
                for(Uri image:pages) check((png?"image/png":"image/jpeg").equals(app.getContentResolver().getType(image)),"Image type");
            } finally {
                for(Uri image:pages) app.getContentResolver().delete(image,null,null);
            }
        }
        check(original.length()==bytes,"Changed source");
    }
    private void testContents(File folder,File original) throws Exception {
        check(PdfContents.safeUrl("javascript:alert(1)")==null && PdfContents.safeUrl("file:///private")==null &&
                PdfContents.safeUrl("https://host@example.org")==null &&
                "https://example.org/a".equals(PdfContents.safeUrl("https://example.org/a")),"URL validation");
        File source=new File(folder,"outline.pdf");
        try(PDDocument doc=PDDocument.load(original)) {
            PDDocumentOutline outline=new PDDocumentOutline();
            doc.getDocumentCatalog().setDocumentOutline(outline);
            PDOutlineItem chapter=new PDOutlineItem();
            chapter.setTitle("Physics"); chapter.setDestination(doc.getPage(1)); outline.addLast(chapter);
            PDOutlineItem topic=new PDOutlineItem();
            topic.setTitle("Optics");topic.setDestination(doc.getPage(3));chapter.addLast(topic);
            doc.save(source);
        }
        java.util.List<PdfContents.Entry> contents=PdfContents.read(app,source.getAbsolutePath());
        check(contents.size()==1 && contents.get(0).index==1 && contents.get(0).children.get(0).index==3,
                "Nested table of contents");
    }
    private void testRecovery(File folder,File original) throws Exception {
        // A FileProvider grants read access but is not a deletable DocumentsProvider.
        // An unsuccessful delete must preserve BOTH the original and the recovery copy.
        Uri source=FileProvider.getUriForFile(app,app.getPackageName()+".provider",original);
        PdfIndex.Item entry=new PdfIndex.Item(source.toString(),original.getName(),"root",false,original.length(),0);
        PdfFileOps ops=new PdfFileOps(app);
        try {
            PdfTrash.trash(app,entry,ops);
            throw new AssertionError("Deletion through FileProvider was allowed");
        } catch(java.io.IOException denied) {
            check(original.isFile(),"Delete failure lost the source");
        }
        java.util.List<PdfTrash.Record> records=PdfTrash.list(app);
        check(records.size()==1 && records.get(0).file.length()==original.length(),"Missing recovery data");
        String key=records.get(0).key;
        try {
            PdfTrash.restore(app,key,source);
            throw new AssertionError("Nonempty destination overwritten");
        } catch(java.io.IOException expected) {
            check(PdfTrash.list(app).size()==1,"Failed restore removed recovery data");
        }
        Uri dest=empty(folder,"restored");
        PdfTrash.restore(app,key,dest);
        check(PdfTrash.list(app).isEmpty() && PdfCovers.count(app,dest.toString())==4,"Restore failed");
        PdfIndex index=new PdfIndex("root","Test");
        index.add(entry);
        index.add(new PdfIndex.Item(dest.toString(),"restored.pdf","root",false,original.length(),0));
        check(ops.duplicates(index).size()==1,"Duplicate check failed");
    }
    private Activity launch(Intent intent) {
        android.util.Log.i("PDF_CHECK","Launching "+intent.getComponent().getClassName());
        Activity a=startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        check(!a.isFinishing(),"Failed to open "+intent.getComponent());
        return a;
    }
    private Activity launchWithoutIdle(Intent intent) {
        String target = intent.getComponent().getClassName();
        android.util.Log.i("PDF_CHECK", "Launching through instrumentation without a global idle wait: " + target);
        // ActivityMonitor only observes starts routed through Instrumentation.
        // Context.startActivity bypasses it, so use the Instrumentation API directly.
        Activity activity = startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        check(activity != null, "Activity launch returned no instance: " + target);
        check(!activity.isFinishing(), "Failed to open " + target);
        return activity;
    }
    private void close(Activity a) {
        runOnMainSync(a::finish);
        waitForIdleSync();
    }
    private View find(View v,String text) {
        if(text.contentEquals(v.getContentDescription()==null?"":v.getContentDescription())
                || v instanceof TextView && text.contentEquals(((TextView)v).getText())) return v;
        if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) {
                View hit=find(group.getChildAt(i),text);
                if(hit!=null) return hit;
            }
        }
        return null;
    }
    private void waitForPage(Activity a,String text) {
        boolean[] found={false};
        for(int n=0;n<100;n++) {
            runOnMainSync(()->found[0]=find(a.getWindow().getDecorView(),text)!=null);
            if(found[0]) return;
            SystemClock.sleep(100);
        }
        throw new AssertionError("Page not rendered "+text);
    }
    private void screenshot(String name,Boolean light) throws Exception {
        android.util.Log.i("PDF_CHECK","Screenshot "+name);
        waitForIdleSync();
        SystemClock.sleep(800);
        if(!"failure".equals(name)) waitForAppWindow(null);
        Bitmap shot=getUiAutomation().takeScreenshot();
        check(shot!=null,"No screenshot");
        try(FileOutputStream out=app.openFileOutput(name+".png",Context.MODE_PRIVATE)) {
            check(shot.compress(Bitmap.CompressFormat.PNG,100,out),"Screenshot encoding");
        }
        if(light!=null) {
            int bright=0,total=0;
            for(int y=shot.getHeight()/2;y<shot.getHeight()*9/10;y+=12)
                for(int x=shot.getWidth()/5;x<shot.getWidth()*4/5;x+=12) {
                    if(Color.green(shot.getPixel(x,y))>200) bright++;
                    total++;
                }
            check(light?bright>total/3:bright<total/3,"Unexpected surface tone in "+name);
        }
        shot.recycle();
    }
}
