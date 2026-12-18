package com.study.pwjarvis;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.widget.Toast;

/**
 * Narrow external entry point for documents opened from Android file managers.
 * The PDF reader remains private; no unrelated app screen is exported.
 */
public final class ExternalPdfActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent incoming = getIntent();
        Uri document;
        try { document = incoming == null ? null : extractPdfUri(incoming); }
        catch(RuntimeException malformed) { document=null; }
        if (document == null) {
            Toast.makeText(this, "Choose a PDF from your files", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        PdfViewerLauncher.open(this,document.toString(),-1);
        finish();
    }

    private static Uri extractPdfUri(Intent intent) {
        String action = intent.getAction();
        Uri uri;
        if (Intent.ACTION_VIEW.equals(action)) {
            uri = intent.getData();
        } else if (Intent.ACTION_SEND.equals(action)) {
            Parcelable stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            uri = stream instanceof Uri ? (Uri) stream : null;
        } else {
            return null;
        }
        if (uri == null) return null;
        String scheme = uri.getScheme();
        // Do not allow remote URLs or arbitrary schemes into a local reader.
        if (!"content".equalsIgnoreCase(scheme) && !"file".equalsIgnoreCase(scheme)) {
            return null;
        }
        if ("file".equalsIgnoreCase(scheme)) {
            String path=uri.getPath();
            if(path==null) return null;
            try { path=new java.io.File(path).getCanonicalPath(); }
            catch(java.io.IOException invalid) { return null; }
            if(!path.startsWith(android.os.Environment.getExternalStorageDirectory()+"/")
                    || path.contains("/Android/") || !path.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) return null;
        }
        String type = intent.getType();
        if (type != null && !("application/pdf".equalsIgnoreCase(type)
                || "application/octet-stream".equalsIgnoreCase(type))) {
            return null;
        }
        return uri;
    }
}
