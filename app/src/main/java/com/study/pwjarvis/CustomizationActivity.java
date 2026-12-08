package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

public class CustomizationActivity extends Activity {
    private static final int PICK_BACKGROUND = 7101, ACCENT = 7102, TEXT = 7103, FILL = 7104;
    private static final int BASE = 0xFF0B1017, PANEL = 0xFF19212C, MUTED = 0xFFBDCAD9;
    private static final String[] TEXT_NAMES = {"White", "Soft grey", "Mint", "Cyan", "Amber"};
    private static final int[] TEXT_VALUES = {Color.WHITE, 0xFFCFD4DC, 0xFF80CBC4, 0xFF80DEEA, 0xFFFFD180};
    private static final String[] ACCENT_NAMES = {"Blue", "Purple", "Green", "Orange", "Pink"};
    private static final int[] ACCENT_VALUES = {0xFF2370D2, 0xFF8E5BCE, 0xFF269B70, 0xFFDA8732, 0xFFCA4F91};
    private NamedPalette palette;
    private ScrollView scroll;
    private LinearLayout root;

    private int dp(int n) { return TweakControls.dp(this, n); }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            palette = new NamedPalette(this);
        } catch (RuntimeException invalidResources) {
            // Keep Settings accessible when generated shade resources are invalid.
            android.util.Log.e("TweakAppearance", "Named shades unavailable", invalidResources);
            palette = null;
        }
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL); page.setBackgroundColor(BASE);
        TweakControls.fitSafeArea(this, page);
        LinearLayout header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = new Button(this); back.setAllCaps(false); back.setText("‹"); back.setTextSize(26);
        back.setTextColor(Color.WHITE); back.setBackgroundColor(Color.TRANSPARENT); back.setContentDescription("Back");
        back.setOnClickListener(v -> finish()); header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(52)));
        header.addView(label("Appearance & colours", 22, Color.WHITE, true)); page.addView(header);
        scroll = new ScrollView(this); scroll.setFillViewport(true);
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(4), dp(18), dp(24)); scroll.addView(root);
        page.addView(scroll); setContentView(page);
        render();
        if (palette == null) {
            new AlertDialog.Builder(this).setTitle("Named shades unavailable")
                    .setMessage("The 120-shade palette could not be loaded. Classic colours and wallpaper settings remain available.")
                    .setPositiveButton("OK", null).show();
        }
        if (state != null) scroll.post(() -> scroll.scrollTo(0, state.getInt("scroll")));
    }

    private void render() {
        int y = scroll.getScrollY();
        root.removeAllViews();
        section("Interface colours");
        colourRow("Accent colour", AppAppearance.accentColor(this), ACCENT);
        colourRow("Text colour", AppAppearance.textColor(this), TEXT);
        colourRow("Home background", AppAppearance.homeBackground(this), FILL);
        action("Classic colour presets", this::showPresets);
        section("Background image");
        action("Choose image from device", this::pickImage);
        String stored = AppAppearance.backgroundUri(this);
        if (stored != null && !AppAppearance.usesWallpaper(this)) {
            action("Use saved background image", () -> { AppAppearance.setBackgroundUri(this, stored); render(); });
        }
        action("Remove background image", () -> { AppAppearance.clearBackground(this); render(); });
        section("Appearance settings");
        action("Reset all customization", () -> new AlertDialog.Builder(this).setTitle("Reset appearance?")
                .setMessage("Restore the default interface colours and background image setting.")
                .setNegativeButton("Cancel", null).setPositiveButton("Reset", (dialog, which) -> {
                    AppAppearance.reset(this); render();
                }).show());
        action("Done", this::finish);
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private void section(String title) {
        TextView t = label(title, 15, AppAppearance.readableOn(AppAppearance.accentColor(this), BASE), true);
        t.setPadding(dp(4), dp(16), 0, dp(8)); root.addView(t);
    }

    private void colourRow(String title, int colour, int request) {
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(12), dp(12));
        row.setBackground(TweakControls.surface(this, PANEL, 0xFF344352, 14));
        GradientDrawable paint = new GradientDrawable(); paint.setCornerRadius(dp(8));
        paint.setColor(colour); paint.setStroke(dp(1), 0xFF87929E);
        View swatch = new View(this); swatch.setBackground(paint);
        row.addView(swatch, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout labels = new LinearLayout(this); labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(dp(12), 0, dp(8), 0);
        labels.addView(label(title, 16, Color.WHITE, true));
        String detail = palette == null ? AdvancedColours.toHex(colour, false) : palette.describe(colour);
        if (request == FILL && AppAppearance.usesWallpaper(this)) detail += " · Image active";
        labels.addView(label(detail, 13, MUTED, false));
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(label("›", 24, MUTED, false)); row.setFocusable(true);
        row.setContentDescription(title + ", " + detail);
        row.setOnClickListener(v -> {
            if (palette == null) {
                showFallbackColours(request);
                return;
            }
            startActivityForResult(ColourWheelActivity.picker(this, title, colour, false), request);
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.bottomMargin = dp(6); root.addView(row, p);
    }

    /** Keep all three colour controls usable if the generated shade resources fail. */
    private void showFallbackColours(int request) {
        final String[] names;
        final int[] values;
        if (request == TEXT) {
            names = TEXT_NAMES;
            values = TEXT_VALUES;
        } else if (request == ACCENT) {
            names = ACCENT_NAMES;
            values = ACCENT_VALUES;
        } else if (request == FILL) {
            names = new String[]{"AMOLED black", "Midnight", "Slate", "Deep blue", "Warm charcoal"};
            values = new int[]{Color.BLACK, 0xFF05070C, 0xFF19212C, 0xFF10263F, 0xFF29231F};
        } else {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(request == TEXT ? "Text colour" : request == ACCENT ? "Accent colour" : "Home background")
                .setSingleChoiceItems(names, -1, (dialog, index) -> {
                    if (request == TEXT) AppAppearance.setTextColor(this, values[index]);
                    else if (request == ACCENT) AppAppearance.setAccentColor(this, values[index]);
                    else AppAppearance.setHomeBackground(this, values[index]);
                    dialog.dismiss();
                    render();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void showPresets() {
        new AlertDialog.Builder(this).setTitle("Classic colour presets").setItems(new String[]{"Text colour", "Accent colour"}, (d, which) -> {
            boolean text = which == 0;
            new AlertDialog.Builder(this).setTitle(text ? "Text colour" : "Accent colour")
                    .setItems(text ? TEXT_NAMES : ACCENT_NAMES, (dlg, index) -> {
                        if (text) AppAppearance.setTextColor(this, TEXT_VALUES[index]);
                        else AppAppearance.setAccentColor(this, ACCENT_VALUES[index]);
                        render();
                    }).setNegativeButton("Cancel", null).show();
        }).setNegativeButton("Cancel", null).show();
    }

    private TextView label(String title, int size, int colour, boolean bold) {
        TextView t = new TextView(this); t.setText(title); t.setTextSize(size); t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return t;
    }
    private void action(String text, Runnable run) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false); b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START); b.setPadding(dp(14), dp(8), dp(12), dp(8));
        b.setBackgroundTintList(null); b.setBackground(TweakControls.surface(this, PANEL, 0xFF344352, 12));
        b.setMinHeight(dp(48)); b.setOnClickListener(v -> run.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.bottomMargin = dp(6); root.addView(b, p);
    }
    private void pickImage() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(pick, PICK_BACKGROUND);
        } catch (ActivityNotFoundException unavailable) {
            // Some Android devices provide a gallery but no document picker.
            // GET_CONTENT grants temporary access; the result is copied privately.
            Intent gallery = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*");
            gallery.addCategory(Intent.CATEGORY_OPENABLE);
            gallery.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivityForResult(gallery, PICK_BACKGROUND);
            } catch (ActivityNotFoundException missingGallery) {
                Toast.makeText(this, "Image picker unavailable", Toast.LENGTH_SHORT).show();
            }
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == PICK_BACKGROUND) {
            // Some photo pickers return the selection only through ClipData.
            // Never interpret an unrelated activity result as a wallpaper.
            Uri uri = data.getData();
            if (uri == null && data.getClipData() != null
                    && data.getClipData().getItemCount() > 0) {
                uri = data.getClipData().getItemAt(0).getUri();
            }
            if (uri == null) {
                Toast.makeText(this, "No image was selected", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                validateSelectedWallpaper(uri);
                // ACTION_OPEN_DOCUMENT normally grants persistence, but some gallery
                // providers return only a temporary read grant on Android 15.
                if ((data.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0) {
                    // A successful grant must not be leaked if saving the selection
                    // fails. Never release a grant already used by the current image.
                    String previous = AppAppearance.backgroundUri(this);
                    boolean alreadySaved = uri.toString().equals(previous);
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        AppAppearance.setBackgroundUri(this, uri.toString());
                    } catch (RuntimeException saveFailure) {
                        if (!alreadySaved) {
                            try {
                                getContentResolver().releasePersistableUriPermission(
                                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            } catch (SecurityException releaseFailure) {
                                android.util.Log.w("TweakAppearance",
                                        "Could not release failed wallpaper grant", releaseFailure);
                            }
                        }
                        throw saveFailure;
                    }
                } else {
                    savePrivateWallpaperCopy(uri);
                }
            } catch (SecurityException | IllegalArgumentException denied) {
                // Providers may reject persistable grants with either exception.
                // Keep the temporary read grant and save a private copy instead.
                try { savePrivateWallpaperCopy(uri); }
                catch (Exception failure) { showWallpaperFailure(failure); }
            } catch (Exception failure) {
                showWallpaperFailure(failure);
            }
        } else if (data.hasExtra(ColourWheelActivity.COLOUR)) {
            int colour = data.getIntExtra(ColourWheelActivity.COLOUR, Color.TRANSPARENT);
            if (palette == null || palette.indexOf(colour) < 0) return;
            if (request == ACCENT) AppAppearance.setAccentColor(this, colour);
            if (request == TEXT) AppAppearance.setTextColor(this, colour);
            if (request == FILL) AppAppearance.setHomeBackground(this, colour);
        }
        render();
    }
    /**
     * Validate both persistable documents and temporary gallery images before
     * changing the saved preference. Bounds-only decoding avoids full bitmap
     * allocation and rejects mislabeled or unreasonably large images.
     */
    private void validateSelectedWallpaper(Uri source) throws java.io.IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (java.io.InputStream input = getContentResolver().openInputStream(source)) {
            if (input == null) throw new java.io.IOException("Image provider returned no stream");
            BitmapFactory.decodeStream(input, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new java.io.IOException("Selected file is not a supported image");
        }
        if ((long) bounds.outWidth * bounds.outHeight > 40_000_000L) {
            throw new java.io.IOException("Image dimensions exceed 40 megapixels");
        }
    }

    /**
     * Preserve a gallery image without broad storage permissions or a persistent
     * document grant. Only publish the new preference after a complete copy.
     */
    private void savePrivateWallpaperCopy(Uri source) throws java.io.IOException {
        // Use unique files so a failed replacement cannot corrupt the active wallpaper.
        java.io.File temporary = java.io.File.createTempFile("tweak_wallpaper_", ".pending", getFilesDir());
        java.io.File destination = new java.io.File(getFilesDir(),
                "tweak_wallpaper_" + java.util.UUID.randomUUID() + ".jpg");
        final long limit = 20L * 1024 * 1024;
        long copied = 0;
        try {
            try (java.io.InputStream input = getContentResolver().openInputStream(source);
                 java.io.FileOutputStream output = new java.io.FileOutputStream(temporary)) {
                if (input == null) throw new java.io.IOException("Image provider returned no stream");
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    copied += count;
                    if (copied > limit) throw new java.io.IOException("Image exceeds 20 MiB");
                    output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }
            if (copied == 0) throw new java.io.IOException("Image is empty");
            // Content providers can mislabel arbitrary files as images. Verify the
            // encoded image without allocating a full-size bitmap in memory.
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(temporary.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw new java.io.IOException("Selected file is not a supported image");
            }
            // Limit decompression work when this image is displayed later.
            if ((long) bounds.outWidth * bounds.outHeight > 40_000_000L) {
                throw new java.io.IOException("Image dimensions exceed 40 megapixels");
            }
            if (!temporary.renameTo(destination)) {
                throw new java.io.IOException("Unable to save selected image");
            }
            try {
                AppAppearance.setBackgroundUri(this, Uri.fromFile(destination).toString());
            } catch (RuntimeException failure) {
                if (!destination.delete()) {
                    android.util.Log.w("TweakAppearance", "Could not remove uncommitted wallpaper");
                }
                throw failure;
            }
        } finally {
            if (temporary.exists() && !temporary.delete()) {
                android.util.Log.w("TweakAppearance", "Could not remove temporary wallpaper");
            }
        }
    }

    private void showWallpaperFailure(Exception failure) {
        android.util.Log.w("TweakAppearance", "Unable to retain gallery image", failure);
        Toast.makeText(this, "Unable to save selected image", Toast.LENGTH_LONG).show();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state); state.putInt("scroll", scroll.getScrollY());
    }
}
