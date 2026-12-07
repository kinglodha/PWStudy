package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.drawable.Icon;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.exifinterface.media.ExifInterface;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;

/** Reviews the cropped photo before asking the launcher to add or update a shortcut. */
public final class PhotoShortcutDialog extends DialogFragment {
    // Keep the ID used by existing installations so changing the photo updates the same shortcut.
    private static final String ID = "tweak-custom-icon";
    private static final String IMAGE = "image";

    static PhotoShortcutDialog forImage(Uri image) {
        PhotoShortcutDialog fragment = new PhotoShortcutDialog();
        Bundle args = new Bundle();
        args.putParcelable(IMAGE, image);
        fragment.setArguments(args);
        return fragment;
    }

    private static ShortcutInfo pinnedShortcut(Context context) {
        if (Build.VERSION.SDK_INT < 26) return null;
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        if (manager == null) return null;
        try {
            for (ShortcutInfo shortcut : manager.getPinnedShortcuts()) {
                if (ID.equals(shortcut.getId())) return shortcut;
            }
        } catch (RuntimeException e) {
            Log.w("TweakSettings", "Pinned shortcut status unavailable", e);
        }
        return null;
    }

    static boolean isPinned(Context context) {
        return Build.VERSION.SDK_INT >= 26 && pinnedShortcut(context) != null;
    }

    static void followLauncher(Context context, String alias) {
        if (Build.VERSION.SDK_INT < 26) return;
        ShortcutInfo pinned = pinnedShortcut(context);
        // Photo shortcuts must launch the stable real Activity. Launcher aliases
        // are enabled and disabled as the user changes the primary app icon;
        // pointing a pinned shortcut at an alias can make it stop opening TWEAK.
        ComponentName component = new ComponentName(context, MainActivity.class);
        if (pinned == null || component.equals(pinned.getActivity())) return;
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        if (manager == null) {
            Log.w("TweakSettings", "Cannot update photo shortcut: shortcut service unavailable");
            return;
        }
        try {
            // Preserve the pinned photo and launch intent when switching launcher aliases.
            // ShortcutInfo requires a launch intent; an activity-only shortcut
            // can be rejected before updateShortcuts is even called.
            Intent launch = new Intent(context, MainActivity.class).setAction(Intent.ACTION_VIEW)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("go_home", true);
            // Android requires a nonempty short label when building ShortcutInfo,
            // even for an update that only changes the launch target. Reuse the
            // existing label so migration does not rename the user's shortcut.
            CharSequence label = pinned.getShortLabel();
            if (label == null || label.length() == 0) {
                label = context.getApplicationInfo().loadLabel(context.getPackageManager());
            }
            ShortcutInfo update = new ShortcutInfo.Builder(context, ID)
                    .setShortLabel(label).setActivity(component).setIntent(launch).build();
            if (!manager.updateShortcuts(Collections.singletonList(update))) {
                Log.w("TweakSettings", "Photo shortcut activity update was rejected or rate limited");
            }
        } catch (RuntimeException error) {
            // A launcher can reject shortcut updates. The primary icon switch must still work.
            Log.w("TweakSettings", "Could not update pinned photo shortcut activity", error);
        }
    }

    static boolean canUseShortcut(Context context) {
        if (Build.VERSION.SDK_INT < 26) return false;
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        return manager != null && (manager.isRequestPinShortcutSupported() || isPinned(context));
    }

    @Override public Dialog onCreateDialog(Bundle state) {
        Activity activity = getActivity();
        boolean pinned = isPinned(activity);
        Bundle arguments = getArguments();
        Uri uri = arguments == null ? null : arguments.getParcelable(IMAGE);
        ImageView preview = new ImageView(activity);
        preview.setContentDescription("Cropped shortcut photo");
        FrameLayout frame = new FrameLayout(activity);
        int size = TweakControls.dp(activity, 96);
        frame.addView(preview, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("Home-screen photo shortcut")
                .setMessage("Loading photo…")
                .setView(frame)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(pinned ? "Update photo" : "Add to home screen", null);
        ShortcutManager manager = activity.getSystemService(ShortcutManager.class);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            if (uri == null) {
                dialog.setMessage("No photo was selected. Choose an image and try again.");
                return;
            }
            if (manager == null || (!pinned && !manager.isRequestPinShortcutSupported())) {
                dialog.setMessage("Your home app does not support adding photo shortcuts.");
                return;
            }
            new Thread(() -> {
                Bitmap icon;
                try {
                    if (manager == null) throw new IllegalStateException("Shortcut service unavailable");
                    int limit = Math.min(manager.getIconMaxWidth(), manager.getIconMaxHeight());
                    icon = thumbnail(activity, uri, Math.min(256, limit > 0 ? limit : 96));
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    Log.w("TweakSettings", "Could not read shortcut photo", e);
                    activity.runOnUiThread(() -> {
                        if (isAdded() && getDialog() == dialog)
                            dialog.setMessage("Could not read this photo. Choose another image.");
                    });
                    return;
                }
                activity.runOnUiThread(() -> {
                    if (!isAdded() || getDialog() != dialog) return;
                    preview.setImageBitmap(icon);
                    dialog.setMessage(pinned ? "Update the photo on your pinned shortcut."
                            : "Add a separate home-screen shortcut that opens TWEAK.");
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v ->
                            publish(activity, manager, icon, pinned));
                });
            }, "TweakShortcutPhoto").start();
        });
        return dialog;
    }

    private void publish(Activity activity, ShortcutManager manager, Bitmap icon, boolean updating) {
        try {
            Intent launch = new Intent(activity, MainActivity.class).setAction(Intent.ACTION_VIEW)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("go_home", true);
            CharSequence appName = activity.getApplicationInfo().loadLabel(activity.getPackageManager());
            ShortcutInfo shortcut = new ShortcutInfo.Builder(activity, ID)
                    // Use the stable real activity: launcher aliases may be disabled when icons change.
                    .setActivity(new ComponentName(activity, MainActivity.class))
                    .setShortLabel(appName).setLongLabel(appName + " photo shortcut")
                    .setIntent(launch).setIcon(Icon.createWithBitmap(icon)).build();
            if (updating || isPinned(activity)) {
                if (!manager.updateShortcuts(Collections.singletonList(shortcut))) {
                    message(activity, "The launcher could not update the photo. Try again shortly.");
                    return;
                }
                message(activity, "Home-screen shortcut photo updated.");
            } else if (!manager.isRequestPinShortcutSupported()
                    || !manager.requestPinShortcut(shortcut, null)) {
                message(activity, "Your home app could not open the pin request.");
                return;
            }
            dismiss();
        } catch (RuntimeException e) {
            Log.w("TweakSettings", "Could not publish photo shortcut", e);
            message(activity, "Your home app could not apply this shortcut.");
        }
    }

    private static void message(Context context, String value) {
        Toast.makeText(context, value, Toast.LENGTH_LONG).show();
    }

    private static Bitmap thumbnail(Context context, Uri uri, int size) throws IOException {
        Bitmap decoded;
        if (Build.VERSION.SDK_INT >= 28) {
            decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(), uri),
                    (decoder, info, source) -> {
                        int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                        decoder.setTargetSampleSize(Math.max(1, longest / (size * 2)));
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    });
        } else {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, options);
            }
            if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Invalid photo");
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > size * 4)
                options.inSampleSize *= 2;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                decoded = BitmapFactory.decodeStream(in, null, options);
            }
            if (decoded == null) throw new IOException("Unreadable photo");
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    ExifInterface exif = new ExifInterface(in);
                    Matrix orientation = new Matrix();
                    if (exif.isFlipped()) orientation.setScale(-1, 1);
                    orientation.postRotate(exif.getRotationDegrees());
                    if (!orientation.isIdentity()) {
                        decoded = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), orientation, true);
                    }
                }
            } catch (IOException e) {
                Log.d("TweakSettings", "No EXIF orientation", e);
            }
        }
        return ThumbnailUtils.extractThumbnail(decoded, size, size);
    }
}
