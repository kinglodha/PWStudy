package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;
import java.io.*;
import java.lang.ref.WeakReference;
import java.security.MessageDigest;
import java.util.Locale;

/** Local metadata comparison. The OS installer remains authoritative. No install permission. */
final class TweakUpdate {
    static final int PICK=414;
    private static final long MAX=512L<<20;
    private static final int FLAGS=Build.VERSION.SDK_INT>=28
            ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;

    private static PackageInfo installed(Context context) throws Exception {
        return context.getPackageManager().getPackageInfo(context.getPackageName(),FLAGS);
    }
    private static long code(PackageInfo pkg) {
        return Build.VERSION.SDK_INT>=28 ? pkg.getLongVersionCode() : pkg.versionCode;
    }
    private static String certificate(PackageInfo pkg) throws Exception {
        Signature[] signers=Build.VERSION.SDK_INT>=28 ?
                pkg.signingInfo==null ? null : pkg.signingInfo.getApkContentsSigners() : pkg.signatures;
        if(signers==null || signers.length!=1) throw new IOException("Expected a single signer");
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray());
        StringBuilder hex=new StringBuilder();
        for(byte b:hash) hex.append(String.format(Locale.ROOT,"%02X",b&255));
        return hex.toString();
    }
    static void whatsNew(Activity host) {
        try {
            PackageInfo info=installed(host);
            android.content.SharedPreferences seen=host.getSharedPreferences("release_notes",0);
            String marker="shown_pdf_v2";
            if(seen.getBoolean(marker,false) || host.isFinishing() || host.isDestroyed()) return;
            if(info.lastUpdateTime>info.firstInstallTime) {
                new AlertDialog.Builder(host).setTitle("What’s new in TWEAK 2")
                    .setMessage("Try page previews, markup and reading themes from the reader menu. Find the recycle bin in PDF display options. Check future APKs under Settings → Updates & about.")
                    .setPositiveButton("Got it",null).show();
            }
            seen.edit().putBoolean(marker,true).apply();
        } catch(Exception unavailable) { /* Release notes must never block startup. */ }
    }
    static void show(Activity host) {
        String info;
        try {
            PackageInfo current=installed(host);
            info=current.packageName+"\n"+current.versionName+"  ·  "+code(current)
                    +"\n\nCertificate SHA-256\n"+certificate(current);
        } catch(Exception unavailable) { info=host.getPackageName(); }
        new AlertDialog.Builder(host).setTitle("Updates and about")
                .setMessage(info+"\n\nCheck a downloaded APK before updating. Your data and installed app will stay unchanged.")
                .setPositiveButton("Check APK",(d,n)->{
                    try {
                        host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/vnd.android.package-archive"),PICK);
                    } catch(RuntimeException e) { Toast.makeText(host,"No file picker available",Toast.LENGTH_SHORT).show(); }
                }).setNegativeButton("Close",null).show();
    }
    static void inspect(Activity host,Intent result) {
        final Uri uri;
        try {
            uri=result.getData();
            if(uri==null || !"content".equals(uri.getScheme()) || uri.getAuthority()==null) throw new IOException();
        } catch(Exception invalid) { Toast.makeText(host,"Select one APK",Toast.LENGTH_SHORT).show(); return; }
        Context app=host.getApplicationContext();
        WeakReference<Activity> owner=new WeakReference<>(host);
        Toast.makeText(app,"Checking package and certificate…",Toast.LENGTH_SHORT).show();
        Thread checker = new Thread(()->{
            String message;
            File copy=null;
            try {
                copy=File.createTempFile("apk-check-", ".apk",app.getCacheDir());
                long available=Math.min(MAX,app.getCacheDir().getUsableSpace()-(16L<<20));
                try(InputStream input=app.getContentResolver().openInputStream(uri);
                    OutputStream out=new FileOutputStream(copy)) {
                    if(input==null) throw new IOException();
                    byte[] data=new byte[65536];
                    for(int n;(n=input.read(data))!=-1;) {
                        if(n<=0 || (available-=n)<0) throw new IOException();
                        out.write(data,0,n);
                    }
                }
                PackageInfo candidate=app.getPackageManager().getPackageArchiveInfo(copy.getPath(),FLAGS);
                if(candidate==null) throw new IOException();
                PackageInfo current=installed(app);
                message=compare(current,candidate);
            } catch(Exception | OutOfMemoryError error) {
                message="Could not check this APK. Check free space and choose a complete, signed APK up to 512 MB.";
            } finally { if(copy!=null) copy.delete(); }
            final String details=message;
            new android.os.Handler(app.getMainLooper()).post(()->{
                Activity a=owner.get();
                if(a!=null && !a.isDestroyed() && !a.isFinishing())
                    new AlertDialog.Builder(a).setTitle("APK check").setMessage(details).setPositiveButton("Close",null).show();
            });
        },"check-apk");
        // Thread creation can fail under memory pressure or OEM process limits.
        // Do not let an optional APK inspection crash the Settings Activity.
        try {
            checker.start();
        } catch (RuntimeException startFailure) {
            android.util.Log.w("TweakUpdate", "Could not start APK inspection", startFailure);
            try {
                Toast.makeText(host, "Could not start APK check. Please try again.", Toast.LENGTH_SHORT).show();
            } catch (RuntimeException notificationFailure) {
                android.util.Log.w("TweakUpdate", "Could not display APK inspection error", notificationFailure);
            }
        }
    }
    static String compare(PackageInfo current,PackageInfo candidate) throws Exception {
        String reason;
        if(!current.packageName.equals(candidate.packageName))
            reason="Different package. Android treats this as a separate app. Keep the installed app and use its matching update.";
        else if(!certificate(current).equals(certificate(candidate)))
            reason="Different signing certificate. Keep your data and get an APK signed with the original TWEAK key.";
        else if(code(candidate)<code(current))
            reason="Older build. Choose a newer version.";
        else if(code(candidate)==code(current))
            reason="Same build number. There is no version increase.";
        else reason="Package and certificate match. This version is newer. Android will perform the final installation checks.";
        return reason+"\n\nInstalled\n"+current.packageName+"  ·  "+code(current)
                +"\n\nSelected\n"+candidate.packageName+"  ·  "+code(candidate)
                +"\n\nSelected certificate SHA-256\n"+certificate(candidate);
    }
}
