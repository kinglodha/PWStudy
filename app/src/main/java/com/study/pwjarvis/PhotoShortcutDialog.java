package com.study.pwjarvis;

import android.app.DialogFragment;
import android.os.Bundle;

/** Lets Android restore and close a settings task saved by an older version. */
public final class PhotoShortcutDialog extends DialogFragment {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setShowsDialog(false);
    }

    @Override public void onStart() {
        super.onStart();
        dismissAllowingStateLoss();
    }
}
