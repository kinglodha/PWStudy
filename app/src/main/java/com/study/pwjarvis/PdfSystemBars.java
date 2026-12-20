package com.study.pwjarvis;

import android.view.Window;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/** Keep the clock out of PDF windows. An edge swipe can still reveal Android controls. */
final class PdfSystemBars {
    private PdfSystemBars() {}

    static void apply(Window window, boolean fullscreen) {
        WindowInsetsControllerCompat bars =
                WindowCompat.getInsetsController(window, window.getDecorView());
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsetsCompat.Type.statusBars());
        if (fullscreen) bars.hide(WindowInsetsCompat.Type.navigationBars());
        else bars.show(WindowInsetsCompat.Type.navigationBars());
    }
}
