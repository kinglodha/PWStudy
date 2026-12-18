package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.DateFormat;
import java.util.Date;

/** Store only a bounded failure history. Paths, content, exception messages and URIs stay out. */
final class PdfDiagnostics {
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("pdf_failures", Context.MODE_PRIVATE);
    }
    static synchronized void failure(Context context, String stage, Throwable failure) {
        try {
            String entry = DateFormat.getDateTimeInstance().format(new Date()) + " · " + stage
                    + " · " + failure.getClass().getSimpleName();
            String records = entry + "\n" + prefs(context).getString("recent", "");
            prefs(context).edit().putString("recent", records.substring(0, Math.min(640, records.length()))).apply();
        } catch (RuntimeException ignored) { }
    }
    static String latest(Context context) {
        try { return prefs(context).getString("recent", "No PDF errors recorded"); }
        catch (RuntimeException ignored) { return "History unavailable"; }
    }
}
