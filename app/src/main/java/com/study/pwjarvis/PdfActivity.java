package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.text.TextUtils;
import android.graphics.Bitmap;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.os.Handler;
import android.os.Looper;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import java.util.List;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.graphics.drawable.GradientDrawable;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class PdfActivity extends Activity {
    private ParcelFileDescriptor descriptor;
    private PdfRenderer renderer;
    private PdfRenderer.Page page;
    private Bitmap renderedBitmap;
    private boolean ocrBusy;
    private ImageView image;
    private TextView pageLabel;
    private TextView documentTitle;
    private SeekBar pageSeek;
    private LinearLayout topBar;
    private HorizontalScrollView topScroll;
    private LinearLayout fixedHeader;
    private boolean minimalReader;
    private String documentId;
    private boolean savedFitSetting;
    private boolean tapEdges;
    private int pageIndex = 0;
    private int rotation = 0;
    private int themeMode = 0;
    private float zoom = 1f;
    private boolean fullscreen = false;
    private boolean fitWidth = false;
    private LinearLayout controls;
    private final Handler controlHandler = new Handler(Looper.getMainLooper());
    private boolean controlsVisible = true;
    private boolean readerDialogOpen;
    private boolean touchInProgress;
    private TextView themeButton;
    private TextView classicRotateButton;
    private final Runnable hideControlsTask = () -> setControlsVisible(false);
    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;
    private final Matrix imageMatrix = new Matrix();
    private float baseScale = 1f;
    private float imageScale = 1f;
    private float offsetX = 0f;
    private float offsetY = 0f;
    private boolean matrixReady = false;
    private boolean restoreViewport;
    private float restoreCenterX = 0.5f;
    private float restoreCenterY = 0.5f;
    private float restoreZoom = 1f;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private float lastTouchX;
    private float lastTouchY;
    private float lastScaleFocusX;
    private float lastScaleFocusY;
    private boolean hadMultiplePointers;
    private boolean gesturePannedX;
    private boolean gesturePannedY;
    private int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        PdfToolbarLayout.applyReaderDefaults(this);
        savedFitSetting = PdfReaderSettings.fitWidth(this);
        fitWidth = savedFitSetting;
        themeMode = PdfReaderSettings.theme(this);
        if (state != null && state.containsKey("pdf_viewport_zoom")) {
            rotation = state.getInt("pdf_rotation", 0);
            fullscreen = state.getBoolean("pdf_fullscreen", false);
            if (fullscreen) getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            fitWidth = state.getBoolean("pdf_fit_width", fitWidth);
            restoreZoom = state.getFloat("pdf_viewport_zoom", 1f);
            restoreCenterX = state.getFloat("pdf_center_x", 0.5f);
            restoreCenterY = state.getFloat("pdf_center_y", 0.5f);
            restoreViewport = !Float.isNaN(restoreZoom) && !Float.isInfinite(restoreZoom)
                    && !Float.isNaN(restoreCenterX) && !Float.isInfinite(restoreCenterX)
                    && !Float.isNaN(restoreCenterY) && !Float.isInfinite(restoreCenterY);
        }
        minimalReader=getPreferences(MODE_PRIVATE).getBoolean("minimal_reader",true);
        updateScreenAwake();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        // Android 15 enforces edge-to-edge for target SDK 35. Keep controls
        // inside the safe touch area in both portrait and landscape.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        image = new ImageView(this);
        image.setBackgroundColor(Color.TRANSPARENT);
        image.setScaleType(ImageView.ScaleType.MATRIX);
        image.setAdjustViewBounds(false);
        image.setHapticFeedbackEnabled(false);
        root.addView(image, new FrameLayout.LayoutParams(-1, -1));
        image.addOnLayoutChangeListener((v, left, top, right, bottom,
                                         oldLeft, oldTop, oldRight, oldBottom) -> {
            int oldWidth = oldRight - oldLeft;
            int oldHeight = oldBottom - oldTop;
            if (right - left != oldWidth || bottom - top != oldHeight) {
                updateImageMatrix(oldWidth, oldHeight);
            }
        });
        topScroll = new HorizontalScrollView(this);
        topScroll.setHorizontalScrollBarEnabled(false);
        topScroll.setFillViewport(true);
        topScroll.setBackgroundColor(Color.TRANSPARENT);
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(7), dp(3), dp(7), dp(3));
        topScroll.addView(topBar, new FrameLayout.LayoutParams(-2, dp(54)));


        documentTitle = new TextView(this);
        documentTitle.setText("PDF Reader");
        documentTitle.setSingleLine(true);
        documentTitle.setEllipsize(TextUtils.TruncateAt.END);
        documentTitle.setGravity(Gravity.CENTER_VERTICAL);
        documentTitle.setTextColor(Color.WHITE);
        documentTitle.setTextSize(15);
        documentTitle.setMinWidth(0);
        documentTitle.setPadding(dp(8), 0, dp(6), 0);
        documentTitle.setOnLongClickListener(v -> {
            startActivity(new Intent(this, PdfToolbarEditorActivity.class));
            return true;
        });

        fixedHeader=new LinearLayout(this);
        fixedHeader.setGravity(Gravity.CENTER_VERTICAL);
        fixedHeader.setPadding(dp(4),dp(3),dp(4),dp(3));
        fixedHeader.setBackgroundColor(Color.TRANSPARENT);
        TextView back=overlayAction("‹","Back to previous screen",this::finish);
        fixedHeader.addView(back,new LinearLayout.LayoutParams(dp(44),dp(46)));
        fixedHeader.addView(documentTitle,new LinearLayout.LayoutParams(0,dp(46),1));
        fixedHeader.addView(topScroll,new LinearLayout.LayoutParams(dp(120),dp(48)));
        themeButton=overlayAction("Theme ▾","Choose reading theme",this::showThemeChoices);
        themeButton.setTextSize(14);
        fixedHeader.addView(themeButton,new LinearLayout.LayoutParams(dp(86),dp(46)));
        classicRotateButton=overlayAction("🔃","Switch portrait or landscape",this::toggleReaderOrientation);
        classicRotateButton.setOnLongClickListener(v -> { showRotationChoices(); return true; });
        fixedHeader.addView(classicRotateButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        TextView menu=overlayAction("⋮","Reader options",this::quickActions);
        fixedHeader.addView(menu,new LinearLayout.LayoutParams(dp(44),dp(46)));
        root.addView(fixedHeader,new FrameLayout.LayoutParams(-1,dp(54),Gravity.TOP));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(5), dp(5), dp(5), dp(5));
        controls.setBackgroundColor(Color.TRANSPARENT);
        root.addView(controls, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        pageLabel = new TextView(this);
        pageLabel.setTextColor(Color.WHITE);
        pageLabel.setGravity(Gravity.CENTER);
        pageLabel.setTextSize(14);
        pageSeek = new SeekBar(this);
        pageSeek.setContentDescription("Jump to page");
        pageSeek.setMax(0);
        pageSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seek, int value, boolean fromUser) {
                if (fromUser && renderer != null)
                    pageLabel.setText("Page " + (value + 1) + " / " + renderer.getPageCount());
            }
            @Override public void onStartTrackingTouch(SeekBar seek) {
                controlHandler.removeCallbacks(hideControlsTask);
            }
            @Override public void onStopTrackingTouch(SeekBar seek) {
                if (renderer != null) showPage(seek.getProgress());
                scheduleControlsHide();
            }
        });
        rebuildToolbars();
        setContentView(root);
        androidx.core.view.ViewCompat.requestApplyInsets(root);
        applyTheme(false);
        scheduleControlsHide();
        scaleDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector detector) {
                hadMultiplePointers = true;
                lastScaleFocusX = detector.getFocusX();
                lastScaleFocusY = detector.getFocusY();
                return true;
            }
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float focusX = detector.getFocusX();
                float focusY = detector.getFocusY();
                offsetX += focusX - lastScaleFocusX;
                offsetY += focusY - lastScaleFocusY;
                setZoomAt(zoom * detector.getScaleFactor(), focusX, focusY);
                lastScaleFocusX = focusX;
                lastScaleFocusY = focusY;
                return true;
            }
        });
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (!tapEdges) {
                    setControlsVisible(!controlsVisible);
                    scheduleControlsHide();
                }
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                // Wait for confirmation so a double tap at either edge only zooms.
                if (!tapEdges || !hasWindowFocus()) return false;
                int width = image.getWidth();
                if (e.getX() < width * 0.25f) {
                    showPage(pageIndex - 1);
                } else if (e.getX() >= width * 0.75f) {
                    showPage(pageIndex + 1);
                } else {
                    setControlsVisible(!controlsVisible);
                }
                scheduleControlsHide();
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                setControlsVisible(true);
                setZoomAt(zoom > 1.6f ? 1f : 2.5f, e.getX(), e.getY());
                scheduleControlsHide();
                return true;
            }
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (!PdfReaderSettings.swipeNavigation(PdfActivity.this) || e1 == null
                        || e2 == null || hadMultiplePointers) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > dp(55) && Math.abs(dx) > Math.abs(dy)
                        && !gesturePannedX && !canPanX()) {
                    if (dx < 0) showPage(pageIndex + 1); else showPage(pageIndex - 1);
                    return true;
                }
                if (Math.abs(dy) > dp(70) && Math.abs(dy) > Math.abs(dx)
                        && !gesturePannedY && !canPanY()) {
                    if (dy < 0) showPage(pageIndex + 1); else showPage(pageIndex - 1);
                    return true;
                }
                return false;
            }
        });
        image.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                hadMultiplePointers = false;
                gesturePannedX = false;
                gesturePannedY = false;
                activePointerId = event.getPointerId(0);
                lastTouchX = event.getX(0);
                lastTouchY = event.getY(0);
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                hadMultiplePointers = true;
            }
            scaleDetector.onTouchEvent(event);
            if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1
                    && !scaleDetector.isInProgress()) {
                int pointerIndex = event.findPointerIndex(activePointerId);
                if (pointerIndex >= 0) {
                    float x = event.getX(pointerIndex);
                    float y = event.getY(pointerIndex);
                    boolean panX = canPanX();
                    boolean panY = canPanY();
                    if (panX || panY) {
                        if (panX) {
                            if (x != lastTouchX) gesturePannedX = true;
                            offsetX += x - lastTouchX;
                        }
                        if (panY) {
                            if (y != lastTouchY) gesturePannedY = true;
                            offsetY += y - lastTouchY;
                        }
                        applyImageMatrix();
                    }
                    lastTouchX = x;
                    lastTouchY = y;
                }
            } else if (action == MotionEvent.ACTION_POINTER_UP) {
                int liftedIndex = event.getActionIndex();
                int remainingIndex = liftedIndex == 0 ? 1 : 0;
                if (remainingIndex < event.getPointerCount()) {
                    activePointerId = event.getPointerId(remainingIndex);
                    lastTouchX = event.getX(remainingIndex);
                    lastTouchY = event.getY(remainingIndex);
                } else {
                    activePointerId = MotionEvent.INVALID_POINTER_ID;
                }
            }
            gestureDetector.onTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                activePointerId = MotionEvent.INVALID_POINTER_ID;
            }
            return true;
        });

        try {
            Uri uri = getIntent().getData();
            if (uri != null && "content".equalsIgnoreCase(uri.getScheme())) {
                documentId = uri.toString();
                String name = displayName(uri);
                documentTitle.setText(name);
                // SAF and Android Downloads files must be opened using their
                // content URI, not by constructing an inaccessible disk path.
                descriptor = getContentResolver().openFileDescriptor(uri, "r");
                // Some providers grant only temporary access; persist it when offered.
                try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch (SecurityException | IllegalArgumentException ignored) {}
            } else {
                String path = getIntent().getStringExtra("file_path");
                if (path == null && uri != null && "file".equalsIgnoreCase(uri.getScheme()))
                    path = uri.getPath();
                if (path == null) throw new Exception("PDF path or URI missing");
                File file = new File(path);
                if (!file.isFile()) throw new Exception("PDF file not found");
                documentId = file.getAbsolutePath();
                documentTitle.setText(file.getName());
                descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            }
            if (descriptor == null) throw new Exception("Cannot access selected PDF");
            renderer = new PdfRenderer(descriptor);
            if (renderer.getPageCount() == 0) throw new Exception("PDF contains no pages");
            pageSeek.setMax(renderer.getPageCount() - 1);
            int initialPage = state == null
                    ? (PdfReaderSettings.rememberPage(this)
                        ? PdfReaderSettings.lastPage(this, documentId) : 0)
                    : state.getInt("page", 0);
            if(state==null&&getIntent().hasExtra("initial_page"))initialPage=getIntent().getIntExtra("initial_page",initialPage);
            showPage(Math.max(0, Math.min(renderer.getPageCount() - 1, initialPage)));
            PdfRecentHistory.record(this,documentId,documentTitle.getText().toString());
        } catch (Exception e) {
            Toast.makeText(this, "PDF नहीं खुल पाया: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    /** Rebuild the visible toolbar using saved slot, order, size, color and label. */
    private void rebuildToolbars() {
        if (topBar == null || controls == null || pageSeek == null) return;
        topBar.removeAllViews();
        controls.removeAllViews();
        topScroll.setVisibility(minimalReader?View.GONE:View.VISIBLE);
        if (classicRotateButton != null) classicRotateButton.setVisibility(minimalReader ? View.GONE : View.VISIBLE);
        if(minimalReader){
            buildPagePanel();
            updatePageLabel();
            return;
        }
        List<String> topItems = PdfToolbarLayout.items(this, 0, false);
        boolean addedTitle = false;
        for (String id : topItems) {
            if (!addedTitle && "settings".equals(id)) {
                addDocumentTitle();
                addedTitle = true;
            }
            addConfiguredItem(topBar, id, true, topItems.size());
            if (!addedTitle && "back".equals(id)) {
                addDocumentTitle();
                addedTitle = true;
            }
        }
        if (!addedTitle) addDocumentTitle();

        for (int slot = 1; slot <= 4; slot++) {
            List<String> items = PdfToolbarLayout.items(this, slot, false);
            if (items.isEmpty()) continue;
            HorizontalScrollView scroller = new HorizontalScrollView(this);
            scroller.setFillViewport(true);
            scroller.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumWidth(getResources().getDisplayMetrics().widthPixels - dp(10));
            for (String id : items) addConfiguredItem(row, id, false, items.size());
            scroller.addView(row, new FrameLayout.LayoutParams(-2, -2));
            LinearLayout.LayoutParams outer = new LinearLayout.LayoutParams(-1, -2);
            outer.bottomMargin = dp(2);
            controls.addView(scroller, outer);
        }
        updatePageLabel();
    }

    private TextView overlayAction(String label,String description,Runnable action){
        TextView item=new TextView(this);
        item.setText(label);item.setTextColor(Color.WHITE);item.setTextSize(22);
        item.setGravity(Gravity.CENTER);item.setContentDescription(description);
        item.setBackground(TweakControls.surface(this,0x66000000,Color.TRANSPARENT,24));
        item.setFocusable(true);
        item.setClickable(true);
        item.setOnClickListener(v->{action.run();scheduleControlsHide();});
        return item;
    }

    /** Compact floating page navigation; no full-width toolbar covers the document. */
    private void buildPagePanel(){
        LinearLayout panel=new LinearLayout(this);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setBackground(TweakControls.surface(this,0xa6000000,0x33ffffff,24));
        TextView previous=overlayAction("‹","Previous page",()->showPage(pageIndex-1));
        TextView next=overlayAction("›","Next page",()->showPage(pageIndex+1));
        if(pageLabel.getParent() instanceof ViewGroup)((ViewGroup)pageLabel.getParent()).removeView(pageLabel);
        pageLabel.setTextSize(14);
        pageLabel.setContentDescription("Current page; tap to jump to another page");
        pageLabel.setFocusable(true);pageLabel.setOnClickListener(v->showJumpDialog());
        panel.addView(previous,new LinearLayout.LayoutParams(dp(44),dp(44)));
        panel.addView(pageLabel,new LinearLayout.LayoutParams(dp(88),dp(44)));
        panel.addView(next,new LinearLayout.LayoutParams(dp(44),dp(44)));
        // Keep the original page paddle; place rotation separately at bottom right.
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(panel,new LinearLayout.LayoutParams(-2,-2));
        View spacer = new View(this);
        row.addView(spacer,new LinearLayout.LayoutParams(0,1,1f));
        TextView rotateButton=overlayAction("🔃","Switch portrait or landscape",this::toggleReaderOrientation);
        rotateButton.setBackground(TweakControls.surface(this,0x55000000,0x33ffffff,24));
        rotateButton.setOnLongClickListener(v -> { showRotationChoices(); return true; });
        row.addView(rotateButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout.LayoutParams position=new LinearLayout.LayoutParams(-1,-2);
        position.setMargins(dp(8),0,dp(8),dp(12));
        controls.addView(row,position);
    }

    private void showThemeChoices(){
        if (readerDialogOpen || isFinishing()) return;
        String[] choices={"Original PDF · black background","Sepia · black background","AMOLED black · inverted PDF"};
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Reading theme")
            .setSingleChoiceItems(choices,themeMode,(choice,index)->{
                themeMode=index;
                PdfReaderSettings.setTheme(this,index);
                applyTheme(true);
                choice.dismiss();
            }).setNegativeButton("Close",null).create();
        showReaderDialog(dialog);
    }

    private void showReaderDialog(AlertDialog dialog) {
        if (readerDialogOpen || isFinishing()) return;
        readerDialogOpen = true;
        controlHandler.removeCallbacks(hideControlsTask);
        setControlsVisible(true);
        dialog.setOnDismissListener(d -> {
            readerDialogOpen = false;
            scheduleControlsHide();
        });
        dialog.show();
    }

    private void toggleReaderOrientation() {
        boolean landscape = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        setRequestedOrientation(landscape
                ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    private void showRotationChoices() {
        if (readerDialogOpen || isFinishing()) return;
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("PDF rotation")
                .setItems(new String[]{"Portrait screen","Landscape screen","Auto rotate screen","Rotate PDF page 90°"}, (d, which) -> {
                    switch(which) {
                        case 0: setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT); break;
                        case 1: setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE); break;
                        case 2: setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); break;
                        case 3: rotation=(rotation+90)%360; renderPage(); break;
                    }
                }).setNegativeButton("Close",null).create();
        showReaderDialog(dialog);
    }

    private void addDocumentTitle() { /* The filename stays fixed outside the scrolling controls. */ }

    private void addConfiguredItem(LinearLayout row, String id, boolean top, int count) {
        if ("page_indicator".equals(id)) {
            if (pageLabel.getParent() instanceof ViewGroup)
                ((ViewGroup) pageLabel.getParent()).removeView(pageLabel);
            int height = itemHeight(id);
            pageLabel.setTextSize(PdfToolbarLayout.size(this, id) == 2 ? 16 : 14);
            LinearLayout.LayoutParams params = top
                    ? new LinearLayout.LayoutParams(dp(145), height)
                    : new LinearLayout.LayoutParams(0, height, 1f);
            row.addView(pageLabel, params);
            return;
        }
        if ("page_slider".equals(id)) {
            if (pageSeek.getParent() instanceof ViewGroup)
                ((ViewGroup) pageSeek.getParent()).removeView(pageSeek);
            LinearLayout.LayoutParams params = top
                    ? new LinearLayout.LayoutParams(dp(150), itemHeight(id))
                    : new LinearLayout.LayoutParams(0, itemHeight(id), 1f);
            row.addView(pageSeek, params);
            return;
        }

        Button button = new Button(this);
        button.setText(PdfToolbarLayout.label(this, id));
        button.setContentDescription(PdfToolbarLayout.name(id));
        button.setTextSize(PdfToolbarLayout.size(this, id) == 0 ? 11
                : PdfToolbarLayout.size(this, id) == 2 ? 15 : 12);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setMinWidth(dp(46));
        button.setPadding(dp(5), 0, dp(5), 0);
        button.setBackgroundTintList(null);
        button.setBackground(TweakControls.surface(this,Color.TRANSPARENT,
                PdfToolbarLayout.accent(this,id),28));
        button.setOnClickListener(clickAction(id));
        button.setHapticFeedbackEnabled(false);
        // Every control can jump directly to its editor by long-pressing it.
        button.setOnLongClickListener(v -> {
            startActivity(new Intent(this, PdfToolbarEditorActivity.class));
            return true;
        });
        LinearLayout.LayoutParams params = top
                ? new LinearLayout.LayoutParams(-2, itemHeight(id))
                : new LinearLayout.LayoutParams(0, itemHeight(id), 1f);
        params.setMargins(dp(2), dp(1), dp(2), dp(1));
        row.addView(button, params);
    }

    private int itemHeight(String id) {
        int size = PdfToolbarLayout.size(this, id);
        return dp(size == 0 ? 36 : size == 2 ? 50 : 42);
    }

    private View.OnClickListener clickAction(String id) {
        switch (id) {
            case "back": return v -> finish();
            case "settings": return v -> {
                Intent intent = new Intent(this, SettingsActivity.class);
                intent.putExtra("section", "pdf");
                startActivity(intent);
            };
            case "zoom_out": return v -> setZoom(zoom / 1.25f);
            case "zoom_reset": return v -> setZoom(1f);
            case "zoom_in": return v -> setZoom(zoom * 1.25f);
            case "fit_width": return v -> setFitWidth();
            case "fit_page": return v -> setFitPage();
            case "rotate": return v -> { rotation = (rotation + 90) % 360; renderPage(); };
            case "go_to": return v -> showJumpDialog();
            case "full": return v -> toggleFullscreen();
            case "theme": return v -> showThemeChoices();
            case "previous": return v -> showPage(pageIndex - 1);
            case "next": return v -> showPage(pageIndex + 1);
            case "study_tools": return v -> openStudyTools();
            case "offline_ocr": return v -> showPageTools();
            default: return v -> {};
        }
    }

    private Button headerButton(String label,String description,Runnable action){
        Button b=new Button(this);b.setText(label);b.setContentDescription(description);
        TweakControls.button(b,false,true);
        b.setBackground(TweakControls.surface(this,Color.TRANSPARENT,0xff649afa,28));
        b.setTextSize(20);b.setOnClickListener(v->action.run());return b;
    }
    private String displayName(Uri uri){
        try(android.database.Cursor cursor=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()&&!cursor.isNull(0))return cursor.getString(0);
        }catch(Exception ignored){}
        String path=uri.getLastPathSegment();
        if(path==null)return "PDF Document";
        int slash=path.lastIndexOf('/');return slash>=0?path.substring(slash+1):path;
    }
    private void goHome(){
        if(renderer!=null)PdfReaderSettings.savePage(this,documentId,pageIndex);
        startActivity(new Intent(this,MainActivity.class).putExtra("go_home",true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
    private void quickActions(){
        if(renderer==null)return;
        String[] actions={"Home","Back to PDF list","First page","Last page","Fit page","Fit width","Bookmark current page","Offline OCR","PDF study tools","Customize controls","Reader settings","Go to page","Rotate page","Fullscreen","Reading theme",minimalReader?"Show classic toolbar":"Use minimal reader","Named bookmarks","Screen rotation"};
        AlertDialog actionDialog = new AlertDialog.Builder(this).setTitle("Reader actions").setItems(actions,(d,n)->{
            switch(n){
                case 0:goHome();break;
                case 1:startActivity(new Intent(this,PdfManagerActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));finish();break;
                case 2:showPage(0);break;
                case 3:showPage(renderer.getPageCount()-1);break;
                case 4:setFitPage();break;
                case 5:setFitWidth();break;
                case 6:PdfStudyStorage.toggleBookmark(this,documentId,pageIndex);Toast.makeText(this,PdfStudyStorage.isBookmarked(this,documentId,pageIndex)?"Page bookmarked":"Bookmark removed",Toast.LENGTH_SHORT).show();break;
                case 7:showPageTools();break;
                case 8:openStudyTools();break;
                case 9:startActivity(new Intent(this,PdfToolbarEditorActivity.class));break;
                case 10:startActivity(new Intent(this,SettingsActivity.class).putExtra("section","pdf"));break;
                case 11:showJumpDialog();break;
                case 12:rotation=(rotation+90)%360;renderPage();break;
                case 13:toggleFullscreen();break;
                case 14:d.dismiss();controlHandler.post(this::showThemeChoices);break;
                case 15:minimalReader=!minimalReader;getPreferences(MODE_PRIVATE).edit().putBoolean("minimal_reader",minimalReader).apply();pageLabel.setOnClickListener(null);rebuildToolbars();break;
                case 16:showNamedBookmarks();break;
                case 17:d.dismiss();controlHandler.post(this::showRotationChoices);break;
            }
        }).setNegativeButton("Close",null).create();
        showReaderDialog(actionDialog);
    }

    /** Named bookmarks are separate from legacy quick-toggle bookmarks. */
    /** Search and manage offline bookmarks without changing the PDF or toolbar layout. */
    private void showNamedBookmarks() {
        showNamedBookmarksFiltered("");
    }

    private void showNamedBookmarksFiltered(String query) {
        if (renderer == null || documentId == null || isFinishing()) return;
        final String filter = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        final List<PdfBookmarks.Entry> matches = new java.util.ArrayList<>();
        for (PdfBookmarks.Entry entry : PdfBookmarks.list(this, documentId)) {
            if (filter.isEmpty() || entry.title.toLowerCase(java.util.Locale.ROOT).contains(filter)
                    || String.valueOf(entry.page + 1).contains(filter)) {
                matches.add(entry);
            }
        }
        String[] labels = new String[matches.size() + 3];
        labels[0] = "＋ Save current page " + (pageIndex + 1);
        labels[1] = "⌕ Search bookmarks" + (filter.isEmpty() ? "" : " · " + query);
        labels[2] = "⇄ Backup / restore bookmarks";
        for (int i = 0; i < matches.size(); i++) {
            PdfBookmarks.Entry entry = matches.get(i);
            labels[i + 3] = "Page " + (entry.page + 1) + " · " + entry.title;
        }
        new AlertDialog.Builder(this)
                .setTitle("Named PDF bookmarks (" + matches.size() + " shown)")
                .setItems(labels, (dialog, selected) -> {
                    if (selected == 0) {
                        editNamedBookmark(pageIndex, null, query);
                    } else if (selected == 1) {
                        EditText searchBox = new EditText(this);
                        searchBox.setSingleLine(true);
                        searchBox.setHint("Title or page number");
                        searchBox.setText(query);
                        int padding = (int) (16 * getResources().getDisplayMetrics().density);
                        searchBox.setPadding(padding, padding, padding, padding);
                        new AlertDialog.Builder(this).setTitle("Find a bookmark")
                                .setView(searchBox)
                                .setNegativeButton("Cancel", (d, which) ->
                                        showNamedBookmarksFiltered(query))
                                .setNeutralButton("Show all", (d, which) ->
                                        showNamedBookmarksFiltered(""))
                                .setPositiveButton("Search", (d, which) ->
                                        showNamedBookmarksFiltered(searchBox.getText().toString()))
                                .show();
                    } else {
                        if (selected == 2) showBookmarkBackupOptions(query);
                        else showNamedBookmarkActions(matches.get(selected - 3), query);
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    /** Share only bookmark metadata, never the private PDF bytes or access URI. */
    private void showBookmarkBackupOptions(String query) {
        if (documentId == null || renderer == null || isFinishing()) return;
        new AlertDialog.Builder(this).setTitle("Bookmark backup")
                .setItems(new String[]{"Share bookmark backup", "Restore from pasted JSON"},
                        (dialog, choice) -> {
                            if (choice == 0) {
                                String backup = PdfBookmarks.exportJson(this, documentId);
                                Intent send = new Intent(Intent.ACTION_SEND);
                                send.setType("application/json");
                                send.putExtra(Intent.EXTRA_SUBJECT, "TWEAK PDF bookmarks");
                                send.putExtra(Intent.EXTRA_TEXT, backup);
                                try {
                                    startActivity(Intent.createChooser(send, "Share bookmark backup"));
                                } catch (android.content.ActivityNotFoundException missing) {
                                    Toast.makeText(this, "No sharing app available",
                                            Toast.LENGTH_LONG).show();
                                }
                            } else {
                                restoreNamedBookmarkBackup(query);
                            }
                        })
                .setNegativeButton("Back", (dialog, which) ->
                        showNamedBookmarksFiltered(query)).show();
    }

    /** Validate all records and pages before asking to replace existing notes. */
    private void restoreNamedBookmarkBackup(String query) {
        if (renderer == null || documentId == null || isFinishing()) return;
        EditText input = new EditText(this);
        input.setHint("Paste a TWEAK bookmark JSON backup");
        input.setMinLines(4);
        input.setMaxLines(10);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        new AlertDialog.Builder(this).setTitle("Restore named bookmarks")
                .setMessage("This replaces named bookmarks for the open PDF only. "
                        + "Your PDF pages and quick bookmarks are unchanged.")
                .setView(input)
                .setNegativeButton("Cancel", (dialog, which) ->
                        showNamedBookmarksFiltered(query))
                .setPositiveButton("Validate backup", (dialog, validateButton) -> {
                    String json = input.getText().toString();
                    try {
                        if (json.length() > 200_000)
                            throw new org.json.JSONException("Backup exceeds 200 KB");
                        org.json.JSONArray array = new org.json.JSONArray(json);
                        if (array.length() > 500)
                            throw new org.json.JSONException("Too many bookmarks");
                        java.util.HashSet<Integer> pages = new java.util.HashSet<>();
                        for (int i = 0; i < array.length(); i++) {
                            org.json.JSONObject item = array.getJSONObject(i);
                            int page = item.getInt("page");
                            if (page < 0 || page >= renderer.getPageCount()
                                    || !pages.add(page))
                                throw new org.json.JSONException("Invalid or duplicate page at entry "
                                        + (i + 1));
                        }
                        new AlertDialog.Builder(this)
                                .setTitle("Replace named bookmarks?")
                                .setMessage("Validated " + array.length()
                                        + " bookmarks. Existing named bookmarks for this PDF "
                                        + "will be replaced. This cannot be undone.")
                                .setNegativeButton("Keep existing", (d, which) ->
                                        showNamedBookmarksFiltered(query))
                                .setPositiveButton("Restore", (d, which) -> {
                                    boolean saved;
                                    try {
                                        saved = PdfBookmarks.importJson(this, documentId, json);
                                    } catch (org.json.JSONException invalid) {
                                        saved = false;
                                    }
                                    Toast.makeText(this, saved ? "Bookmarks restored"
                                            : "Restore failed; check your backup",
                                            Toast.LENGTH_LONG).show();
                                    showNamedBookmarksFiltered("");
                                }).show();
                    } catch (org.json.JSONException invalid) {
                        new AlertDialog.Builder(this).setTitle("Invalid bookmark backup")
                                .setMessage(invalid.getMessage() == null
                                        ? "Backup could not be parsed" : invalid.getMessage())
                                .setPositiveButton("OK", (d, which) ->
                                        restoreNamedBookmarkBackup(query)).show();
                    }
                }).show();
    }

    private void editNamedBookmark(int pageNumber, String existingTitle, String query) {
        if (renderer == null || pageNumber < 0 || pageNumber >= renderer.getPageCount()) {
            Toast.makeText(this, "Page is unavailable", Toast.LENGTH_SHORT).show();
            return;
        }
        EditText title = new EditText(this);
        title.setSingleLine(true);
        title.setHint("Bookmark title");
        title.setText(existingTitle == null ? "Page " + (pageNumber + 1) : existingTitle);
        title.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
                .setTitle((existingTitle == null ? "Save" : "Rename")
                        + " bookmark · page " + (pageNumber + 1))
                .setView(title)
                .setNegativeButton("Cancel", (d, which) -> showNamedBookmarksFiltered(query))
                .setPositiveButton("Save", (d, which) -> {
                    boolean saved = PdfBookmarks.save(this, documentId, pageNumber,
                            title.getText().toString());
                    Toast.makeText(this, saved ? "Bookmark saved" :
                            "Unable to save bookmark", Toast.LENGTH_SHORT).show();
                    showNamedBookmarksFiltered(query);
                }).show();
    }

    private void showNamedBookmarkActions(PdfBookmarks.Entry entry, String query) {
        if (renderer == null || isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("Page " + (entry.page + 1) + " · " + entry.title)
                .setItems(new String[]{"Go to page", "Rename bookmark", "Delete bookmark"},
                        (dialog, action) -> {
                            if (action == 0) {
                                if (entry.page < renderer.getPageCount()) showPage(entry.page);
                                else Toast.makeText(this, "Bookmark page is outside this PDF",
                                        Toast.LENGTH_LONG).show();
                            } else if (action == 1) {
                                editNamedBookmark(entry.page, entry.title, query);
                            } else {
                                new AlertDialog.Builder(this)
                                        .setTitle("Delete bookmark?")
                                        .setMessage(entry.title + " · Page " + (entry.page + 1)
                                                + "\\nThe PDF file will not be changed.")
                                        .setNegativeButton("Keep", (d, which) ->
                                                showNamedBookmarksFiltered(query))
                                        .setPositiveButton("Delete", (d, which) -> {
                                            boolean removed = PdfBookmarks.remove(
                                                    this, documentId, entry.page);
                                            Toast.makeText(this, removed ? "Bookmark deleted" :
                                                    "Bookmark not found", Toast.LENGTH_SHORT).show();
                                            showNamedBookmarksFiltered(query);
                                        }).show();
                            }
                        })
                .setNegativeButton("Back", (d, which) -> showNamedBookmarksFiltered(query))
                .show();
    }

    /** Open offline document tools without changing the existing PDF reader state. */
    private void openStudyTools() {
        if (documentId == null || renderer == null) return;
        Intent tools = new Intent(this, PdfStudyToolsActivity.class);
        tools.putExtra("document_id", documentId);
        tools.putExtra("page_index", pageIndex);
        tools.putExtra("page_count", renderer.getPageCount());
        if(getIntent().getData()!=null&&"content".equals(getIntent().getData().getScheme()))tools.setData(getIntent().getData()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivityForResult(tools,710);}catch(RuntimeException e){android.util.Log.e("TweakReader","PDF tools failed to launch",e);Toast.makeText(this,"Unable to open PDF tools",Toast.LENGTH_LONG).show();}
    }

    @Override @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 710 && resultCode == RESULT_OK && data != null && renderer != null) {
            int target = data.getIntExtra("go_to_page", -1);
            if (target >= 0 && target < renderer.getPageCount()) showPage(target);
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touchInProgress = true;
            controlHandler.removeCallbacks(hideControlsTask);
        }
        try {
            return super.dispatchTouchEvent(event);
        } finally {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touchInProgress = false;
                scheduleControlsHide();
            }
        }
    }

    private void scheduleControlsHide() {
        controlHandler.removeCallbacks(hideControlsTask);
        int seconds = PdfReaderSettings.controlsDelay(this);
        if (controlsVisible && !readerDialogOpen && !touchInProgress && seconds > 0)
            controlHandler.postDelayed(hideControlsTask, seconds * 1000L);
    }
    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        if (controls != null) controls.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (fixedHeader != null) fixedHeader.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) controlHandler.removeCallbacks(hideControlsTask);
    }

    private void setZoom(float value) {
        setZoomAt(value, image.getWidth() / 2f, image.getHeight() / 2f);
    }

    private void setZoomAt(float value, float focusX, float focusY) {
        fitWidth = false;
        if (!matrixReady) {
            zoom = Math.max(0.5f, Math.min(4f, value));
            return;
        }
        Drawable drawable = image.getDrawable();
        float widthZoom = image.getWidth() / (float) drawable.getIntrinsicWidth() / baseScale;
        float nextZoom = Math.max(0.5f, Math.min(Math.max(4f, widthZoom), value));
        float factor = nextZoom / zoom;
        offsetX = focusX - (focusX - offsetX) * factor;
        offsetY = focusY - (focusY - offsetY) * factor;
        zoom = nextZoom;
        imageScale = baseScale * zoom;
        applyImageMatrix();
        updatePageLabel();
    }

    private void setFitWidth() {
        fitWidth = true;
        zoom = 1f;
        matrixReady = false;
        updateImageMatrix(0, 0);
    }

    private void setFitPage() {
        fitWidth = false;
        zoom = 1f;
        matrixReady = false;
        updateImageMatrix(0, 0);
    }

    // Scale is relative to Fit Page. Keeping the same document point at the
    // viewport center avoids jumps when fullscreen changes the available size.
    private void updateImageMatrix(int oldWidth, int oldHeight) {
        if (image == null || image.getDrawable() == null) return;
        Drawable drawable = image.getDrawable();
        int drawableWidth = drawable.getIntrinsicWidth();
        int drawableHeight = drawable.getIntrinsicHeight();
        int viewWidth = image.getWidth();
        int viewHeight = image.getHeight();
        if (drawableWidth <= 0 || drawableHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) return;

        boolean preserveCenter = matrixReady && oldWidth > 0 && oldHeight > 0;
        float centerX = preserveCenter ? (oldWidth / 2f - offsetX) / imageScale : drawableWidth / 2f;
        float centerY = preserveCenter ? (oldHeight / 2f - offsetY) / imageScale : drawableHeight / 2f;
        baseScale = Math.min(viewWidth / (float) drawableWidth, viewHeight / (float) drawableHeight);
        if (fitWidth) zoom = viewWidth / (float) drawableWidth / baseScale;
        else if (restoreViewport) zoom = Math.max(0.5f, Math.min(4f, restoreZoom));
        imageScale = baseScale * zoom;
        if (restoreViewport) {
            offsetX = viewWidth / 2f - restoreCenterX * drawableWidth * imageScale;
            offsetY = viewHeight / 2f - restoreCenterY * drawableHeight * imageScale;
            restoreViewport = false;
        } else if (preserveCenter) {
            offsetX = viewWidth / 2f - centerX * imageScale;
            offsetY = viewHeight / 2f - centerY * imageScale;
        } else {
            offsetX = (viewWidth - drawableWidth * imageScale) / 2f;
            offsetY = fitWidth && drawableHeight * imageScale > viewHeight
                    ? 0f : (viewHeight - drawableHeight * imageScale) / 2f;
        }
        matrixReady = true;
        applyImageMatrix();
        updatePageLabel();
    }

    private boolean canPanX() {
        if (!matrixReady || image.getDrawable() == null) return false;
        return image.getDrawable().getIntrinsicWidth() * imageScale > image.getWidth() + 0.5f;
    }

    private boolean canPanY() {
        if (!matrixReady || image.getDrawable() == null) return false;
        return image.getDrawable().getIntrinsicHeight() * imageScale > image.getHeight() + 0.5f;
    }

    private void applyImageMatrix() {
        if (!matrixReady || image.getDrawable() == null) return;
        Drawable drawable = image.getDrawable();
        float contentWidth = drawable.getIntrinsicWidth() * imageScale;
        float contentHeight = drawable.getIntrinsicHeight() * imageScale;
        int viewWidth = image.getWidth();
        int viewHeight = image.getHeight();
        offsetX = contentWidth <= viewWidth ? (viewWidth - contentWidth) / 2f
                : Math.max(viewWidth - contentWidth, Math.min(0f, offsetX));
        offsetY = contentHeight <= viewHeight ? (viewHeight - contentHeight) / 2f
                : Math.max(viewHeight - contentHeight, Math.min(0f, offsetY));
        imageMatrix.setValues(new float[]{imageScale, 0f, offsetX, 0f, imageScale, offsetY, 0f, 0f, 1f});
        image.setImageMatrix(imageMatrix);
    }

    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        if (fullscreen) getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
    }

    private void showJumpDialog() {
        if (renderer == null) return;
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("Page number (1-" + renderer.getPageCount() + ")");
        new AlertDialog.Builder(this).setTitle("Go to page").setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Go", (d, w) -> {
                    try {
                        int target = Integer.parseInt(input.getText().toString().trim()) - 1;
                        if (target < 0 || target >= renderer.getPageCount()) {
                            Toast.makeText(this, "Page number out of range", Toast.LENGTH_SHORT).show();
                        } else showPage(target);
                    } catch (Exception e) {
                        Toast.makeText(this, "Enter a valid page number", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private void cycleTheme() {
        themeMode = (themeMode + 1) % 3;
        PdfReaderSettings.setTheme(this, themeMode);
        applyTheme(true);
    }

    private void applyTheme(boolean announce) {
        if (image == null) return;
        if (themeButton != null) {
            themeButton.setText(themeMode == 1 ? "Sepia ▾" : themeMode == 2 ? "Night ▾" : "Theme ▾");
        }
        if (themeMode == 0) {
            image.setColorFilter(null);
            image.setBackgroundColor(Color.TRANSPARENT);
        } else if (themeMode == 1) {
            ColorMatrix sepia = new ColorMatrix(new float[]{
                    .393f,.769f,.189f,0,0,
                    .349f,.686f,.168f,0,0,
                    .272f,.534f,.131f,0,0,
                    0,0,0,1,0});
            image.setColorFilter(new ColorMatrixColorFilter(sepia));
            image.setBackgroundColor(Color.TRANSPARENT);
        } else {
            ColorMatrix dark = new ColorMatrix(new float[]{
                    -1,0,0,0,255,
                    0,-1,0,0,255,
                    0,0,-1,0,255,
                    0,0,0,1,0});
            image.setColorFilter(new ColorMatrixColorFilter(dark));
            image.setBackgroundColor(Color.TRANSPARENT);
        }
        if (announce) {
            Toast.makeText(this,
                    themeMode == 0 ? "Normal theme" :
                    themeMode == 1 ? "Sepia theme" : "Night / inverted theme",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void updatePageLabel() {
        if (renderer == null || pageLabel == null) return;
        pageLabel.setText(minimalReader?(pageIndex+1)+"/"+renderer.getPageCount():
                "Page "+(pageIndex+1)+" / "+renderer.getPageCount()+"  •  "+Math.round(zoom*100f)+"%");
    }

    private void updateScreenAwake() {
        if (PdfReaderSettings.keepAwake(this))
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onResume() {
        super.onResume();
        tapEdges = PdfReaderSettings.tapEdges(this);
        int preferredTheme = PdfReaderSettings.theme(this);
        if (themeMode != preferredTheme) {
            themeMode = preferredTheme;
            applyTheme(false);
        }
        boolean preferredFit = PdfReaderSettings.fitWidth(this);
        if (savedFitSetting != preferredFit) {
            savedFitSetting = preferredFit;
            if (renderer != null) {
                if (preferredFit) setFitWidth();
                else setFitPage();
            } else fitWidth = preferredFit;
        }
        updateScreenAwake();
        rebuildToolbars();
        if (controlsVisible) {
            setControlsVisible(true);
            scheduleControlsHide();
        }
    }

    @Override protected void onStop() {
        if (renderer != null) PdfReaderSettings.flushPage(this, documentId, pageIndex);
        super.onStop();
    }

    private void showPage(int index) {
        if (renderer == null || index < 0 || index >= renderer.getPageCount()) return;
        pageIndex = index;
        renderPage();
        PdfReaderSettings.savePage(this, documentId, pageIndex);
        PdfReadingProgress.record(this, documentId, pageIndex, renderer.getPageCount());
    }

    /**
     * Render a PDF page without sacrificing the currently visible page when a
     * provider fails, the bitmap is too large, or the device is low on memory.
     * A smaller bitmap is retried on allocation failure instead of crashing.
     */
    private void renderPage() {
        if (renderer == null) return;
        Bitmap next = null;
        PdfRenderer.Page opened = null;
        try {
            if (page != null) {
                page.close();
                page = null;
            }
            opened = renderer.openPage(pageIndex);
            float aspect = opened.getHeight() / (float) Math.max(1, opened.getWidth());
            if (Float.isNaN(aspect) || Float.isInfinite(aspect) || aspect <= 0f)
                throw new IllegalArgumentException("Invalid PDF page dimensions");
            int desiredWidth = Math.max(1, getResources().getDisplayMetrics().widthPixels * 2);
            int width = Math.max(1, Math.min(3072, Math.min(desiredWidth,
                    (int) Math.sqrt(6000000f / Math.max(.01f, aspect)))));
            int height = Math.max(1, Math.round(width * aspect));
            if (height > 4096) {
                width = Math.max(1, Math.round(width * (4096f / height)));
                height = 4096;
            }

            // Retry with smaller allocations on devices with limited heap.
            // Do not recycle the currently displayed bitmap until replacement
            // succeeds; an unsuccessful render must leave the reader usable.
            OutOfMemoryError memoryFailure = null;
            for (int attempt = 0; attempt < 3 && next == null; attempt++) {
                Bitmap candidate = null;
                try {
                    candidate = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    candidate.eraseColor(Color.WHITE);
                    opened.render(candidate, null, null,
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    if (rotation != 0) {
                        Matrix turn = new Matrix();
                        turn.postRotate(rotation);
                        Bitmap rotated = Bitmap.createBitmap(candidate, 0, 0,
                                candidate.getWidth(), candidate.getHeight(), turn, true);
                        if (rotated != candidate) {
                            candidate.recycle();
                            candidate = rotated;
                        }
                    }
                    next = candidate;
                } catch (OutOfMemoryError error) {
                    memoryFailure = error;
                    if (candidate != null && !candidate.isRecycled()) candidate.recycle();
                    width = Math.max(1, width / 2);
                    height = Math.max(1, height / 2);
                } catch (RuntimeException error) {
                    if (candidate != null && !candidate.isRecycled()) candidate.recycle();
                    throw error;
                }
            }
            if (next == null) {
                throw new IllegalStateException("Insufficient memory for page", memoryFailure);
            }

            Bitmap previous = renderedBitmap;
            image.setImageBitmap(next);
            renderedBitmap = next;
            next = null;
            if (previous != null && previous != renderedBitmap && !previous.isRecycled())
                previous.recycle();
            zoom = 1f;
            matrixReady = false;
            updateImageMatrix(0, 0);
            if (pageSeek != null) pageSeek.setProgress(pageIndex);
            updatePageLabel();
        } catch (RuntimeException | OutOfMemoryError error) {
            android.util.Log.w("TweakPdf", "Page rendering failed", error);
            Toast.makeText(this, "Page render failed. Try another page or a smaller PDF.",
                    Toast.LENGTH_LONG).show();
        } finally {
            if (next != null && !next.isRecycled()) next.recycle();
            if (opened != null) {
                try { opened.close(); } catch (RuntimeException ignored) {}
            }
            page = null;
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("page", pageIndex);
        out.putInt("pdf_rotation", rotation);
        out.putBoolean("pdf_fullscreen", fullscreen);
        out.putBoolean("pdf_fit_width", fitWidth);
        out.putFloat("pdf_viewport_zoom", zoom);
        if (matrixReady && image != null && image.getDrawable() != null && imageScale > 0f) {
            float width = image.getDrawable().getIntrinsicWidth() * imageScale;
            float height = image.getDrawable().getIntrinsicHeight() * imageScale;
            out.putFloat("pdf_center_x", Math.max(0f, Math.min(1f,
                    (image.getWidth() / 2f - offsetX) / Math.max(1f, width))));
            out.putFloat("pdf_center_y", Math.max(0f, Math.min(1f,
                    (image.getHeight() / 2f - offsetY) / Math.max(1f, height))));
        }
        super.onSaveInstanceState(out);
    }

    private void showPageTools() {
        if (ocrBusy) {
            Toast.makeText(this, "Recognition is already running", Toast.LENGTH_SHORT).show();
            return;
        }
        if (renderedBitmap == null || renderer == null) return;
        String[] options = {
                "English text (offline)",
                "Hindi / Devanagari text (offline)",
                "English text — enhance scanned page",
                "Hindi text — enhance scanned page"
        };
        new AlertDialog.Builder(this).setTitle("Page tools")
                .setItems(options, (dialog, index) -> recognizePage(
                        index == 1 || index == 3, index >= 2))
                .setNegativeButton("Cancel", null).show();
    }

    private void recognizePage(boolean hindi, boolean enhanced) {
        if (ocrBusy || renderedBitmap == null || renderedBitmap.isRecycled()) return;
        final Bitmap snapshot;
        try {
            // Snapshot independently so changing pages or closing the viewer is safe.
            int w = renderedBitmap.getWidth(), h = renderedBitmap.getHeight();
            float scale = Math.min(1f, 2200f / Math.max(w, h));
            snapshot = Bitmap.createBitmap(Math.max(1, Math.round(w * scale)),
                    Math.max(1, Math.round(h * scale)), Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(snapshot);
            canvas.drawBitmap(renderedBitmap, null,
                    new android.graphics.Rect(0, 0, snapshot.getWidth(), snapshot.getHeight()),
                    new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        } catch (RuntimeException | OutOfMemoryError error) {
            Toast.makeText(this, "Not enough resources to scan this page", Toast.LENGTH_LONG).show();
            return;
        }
        final int scannedPage = pageIndex + 1;
        ocrBusy = true;
        Toast.makeText(this, "Reading page " + scannedPage + " offline…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            com.google.mlkit.vision.text.TextRecognizer client = null;
            try {
                if (enhanced) enhanceForOcr(snapshot);
                if (hindi) {
                    client = com.google.mlkit.vision.text.TextRecognition.getClient(
                            new com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions.Builder().build());
                } else {
                    client = com.google.mlkit.vision.text.TextRecognition.getClient(
                            com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS);
                }
                final com.google.mlkit.vision.text.TextRecognizer recognizer = client;
                recognizer.process(com.google.mlkit.vision.common.InputImage.fromBitmap(snapshot, 0))
                        .addOnCompleteListener(task -> {
                            try {
                                if (task.isSuccessful()) {
                                    finishOcr(scannedPage, task.getResult().getText(), null);
                                } else {
                                    finishOcr(scannedPage, null, task.getException());
                                }
                            } finally {
                                recognizer.close();
                                snapshot.recycle();
                            }
                        });
            } catch (RuntimeException | LinkageError | OutOfMemoryError error) {
                if (client != null) client.close();
                snapshot.recycle();
                runOnUiThread(() -> finishOcr(scannedPage, null, error));
            }
        }, "TweakPageOCR").start();
    }

    private static void enhanceForOcr(Bitmap image) {
        if (!org.opencv.android.OpenCVLoader.initLocal()) {
            throw new IllegalStateException("Document enhancement unavailable");
        }
        org.opencv.core.Mat source = new org.opencv.core.Mat();
        org.opencv.core.Mat gray = new org.opencv.core.Mat();
        org.opencv.core.Mat enhanced = new org.opencv.core.Mat();
        try {
            org.opencv.android.Utils.bitmapToMat(image, source);
            org.opencv.imgproc.Imgproc.cvtColor(source, gray,
                    org.opencv.imgproc.Imgproc.COLOR_RGBA2GRAY);
            if (gray.rows() < 31 || gray.cols() < 31) throw new IllegalArgumentException("Page too small for enhancement");
            org.opencv.imgproc.Imgproc.adaptiveThreshold(gray, enhanced, 255,
                    org.opencv.imgproc.Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                    org.opencv.imgproc.Imgproc.THRESH_BINARY, 31, 12);
            org.opencv.imgproc.Imgproc.cvtColor(enhanced, source,
                    org.opencv.imgproc.Imgproc.COLOR_GRAY2RGBA);
            org.opencv.android.Utils.matToBitmap(source, image);
        } finally {
            source.release();
            gray.release();
            enhanced.release();
        }
    }

    private void finishOcr(int scannedPage, String text, Throwable error) {
        ocrBusy = false;
        if (isFinishing() || isDestroyed()) return;
        if (error != null) {
            android.util.Log.w("TweakOCR", "Page OCR failed", error);
            Toast.makeText(this, "Could not recognize this page. Try normal mode.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "No readable text found", Toast.LENGTH_LONG).show();
            return;
        }
        TextView output = new TextView(this);
        output.setText(text);
        output.setTextIsSelectable(true);
        output.setPadding(24, 16, 24, 16);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(output);
        new AlertDialog.Builder(this).setTitle("Recognized text • page " + scannedPage)
                .setView(scroll)
                .setPositiveButton("Copy text", (dialog, which) -> {
                    android.content.ClipboardManager clipboard =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                                "Tweak PDF page " + scannedPage, text));
                        Toast.makeText(this, "Text copied", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    @Override protected void onDestroy() {
        controlHandler.removeCallbacks(hideControlsTask);
        try { if (page != null) page.close(); } catch (Exception ignored) {}
        try { if (renderer != null) renderer.close(); } catch (Exception ignored) {}
        try { if (descriptor != null) descriptor.close(); } catch (Exception ignored) {}
        image.setImageDrawable(null);
        if (renderedBitmap != null && !renderedBitmap.isRecycled()) renderedBitmap.recycle();
        renderedBitmap = null;
        super.onDestroy();
    }
}

