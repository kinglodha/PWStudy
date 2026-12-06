package com.study.pwjarvis;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceResponse;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

public class TelegramViewerActivity extends Activity {
    private static final int BG = Color.rgb(5, 7, 12);
    private static final int PANEL = Color.rgb(18, 25, 38);
    private static final String TELEGRAM_WEB = "https://web.telegram.org/k/";

    private static final class StudyChannel {
        final String name;
        final String url;
        final String subject;

        StudyChannel(String name, String url, String subject) {
            this.name = name;
            this.url = url;
            this.subject = subject;
        }
    }

    private final StudyChannel[] channels = {
            new StudyChannel("Yakeen 2.0 Alpha", "https://t.me/yakeen_2_aplha_2027", "BATCH"),
            new StudyChannel("Yakeen NEET", "https://t.me/YakeenNeet_3", "BATCH"),
            new StudyChannel("PHYSICS", "https://t.me/+1Us9I5v80jNjNDQ1", "PHYSICS"),
            new StudyChannel("SALEEM SIR PHYSICS PW", "https://t.me/saleem_sir_phy_pw", "PHYSICS"),
            new StudyChannel("SALEEM SIR PHYSICS", "https://t.me/Saleem_Sir_physics_NEET", "PHYSICS"),
            new StudyChannel("PHYSICAL CHEMISTRY", "https://t.me/+jPzDsZLxVUZmMGVl", "CHEMISTRY"),
            new StudyChannel("INORGANIC CHEMISTRY", "https://t.me/+lVhOzKTDSs84MGJl", "CHEMISTRY"),
            new StudyChannel("ORGANIC CHEMISTRY", "https://t.me/+zrVWpo5mY5FmNDU1", "CHEMISTRY"),
            new StudyChannel("BOTANY", "https://t.me/+_MYNwUQF1n43YjRl", "BIOLOGY"),
            new StudyChannel("ZOOLOGY", "https://t.me/+aLgCob6m9bhlYjU1", "BIOLOGY")
    };

    private WebView web;
    private LinearLayout pageRoot;
    private FrameLayout fullscreenLayer;
    private View fullscreenVideo;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private Button landscapeButton;
    private boolean manualLandscape;
    private int orientationBeforeFullscreen = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private LinearLayout header;
    private LinearLayout webContainer;
    private TextView channelNotice;
    private long channelNavigationSerial;
    private String channelListMessage() {
        return "Choose one of your " + channels.length + " study channels.";
    }
    private Button studyBackOverlay;
    private FrameLayout telegramContent;
    private StudyChannel selectedChannel;
    private Button retryVideo;
    private boolean amoled;
    private int stalledChecks;
    private double lastVideoTime = -1;
    private final android.os.Handler monitor = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable videoMonitor = new Runnable() {
        @Override public void run() {
            WebView current = web;
            if (current == null || selectedChannel == null) return;
            handoffNativeVideo(current);
            current.evaluateJavascript("(function(){var v=document.querySelector('video');return v&&!v.ended&&(!v.paused||v.error)?[v.currentTime,v.readyState,!!v.error]:null;})()", result -> {
                if (current != web || selectedChannel == null) return;
                try {
                    org.json.JSONArray data = new org.json.JSONArray(result);
                    double time = data.getDouble(0);
                    boolean stalled = data.getBoolean(2) || (data.getInt(1) < 3 && Math.abs(time-lastVideoTime)<0.1);
                    stalledChecks = stalled ? stalledChecks + 1 : 0;
                    lastVideoTime = time;
                    retryVideo.setVisibility(stalledChecks >= 4 || data.getBoolean(2) ? View.VISIBLE : View.GONE);
                } catch (Exception ignored) { stalledChecks=0; lastVideoTime=-1; retryVideo.setVisibility(View.GONE); }
            });
            monitor.postDelayed(this, 4000);
        }
    };
    private TextView status;
    private LinearLayout channelPanel;
    private ScrollView channelScroll;
    private boolean pageFailed;
    private long nativeGestureAt = -1;
    private boolean nativeLaunchPending;
    private boolean nativeUnsupportedNotified;
    private final ExecutorService pdfWorker = Executors.newSingleThreadExecutor();

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // Keep channel view edge-to-edge inside the app. Pad only the list.
        amoled = getSharedPreferences("telegram_controls", MODE_PRIVATE).getBoolean("amoled", true);
        root.setBackgroundColor(amoled ? Color.BLACK : BG);
        pageRoot = root;

        header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(8), dp(12), dp(8));
        TextView heading = new TextView(this);
        heading.setText("STUDY CHANNELS");
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(16);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(heading, new LinearLayout.LayoutParams(0, dp(44), 1));

        Button channelsButton = new Button(this);
        channelsButton.setText("Channels");
        channelsButton.setAllCaps(false);
        channelsButton.setOnClickListener(v -> showChannelList());
        header.addView(channelsButton, new LinearLayout.LayoutParams(-2, dp(42)));
        root.addView(header);

        status = new TextView(this);
        status.setText(channelListMessage());
        status.setTextColor(0xFFADB8C8);
        status.setTextSize(12);
        status.setPadding(dp(15), dp(4), dp(15), dp(8));
        root.addView(status);

        channelPanel = new LinearLayout(this);
        channelPanel.setOrientation(LinearLayout.VERTICAL);
        channelScroll = new ScrollView(this);
        channelScroll.setFillViewport(false);
        channelScroll.setPadding(dp(12), 0, dp(12), dp(8));
        channelScroll.addView(channelPanel);
        root.addView(channelScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        webContainer = new LinearLayout(this);
        webContainer.setOrientation(LinearLayout.VERTICAL);
        webContainer.setVisibility(View.GONE);
        channelNotice = new TextView(this);
        channelNotice.setTextColor(Color.WHITE);
        channelNotice.setPadding(dp(12), dp(6), dp(12), dp(6));
        channelNotice.setVisibility(View.GONE);
        webContainer.addView(channelNotice, new LinearLayout.LayoutParams(-1, -2));
        telegramContent = new FrameLayout(this);
        // Preserve the existing in-app back protection, but cover only the
        // leading arrow area instead of the wider Telegram search field.
        Button arrowGuard = new Button(this);
        studyBackOverlay = arrowGuard;
        arrowGuard.setText("‹");
        arrowGuard.setTextSize(25);
        arrowGuard.setAllCaps(false);
        arrowGuard.setMinWidth(0);
        arrowGuard.setMinHeight(0);
        arrowGuard.setMinimumWidth(0);
        arrowGuard.setMinimumHeight(0);
        arrowGuard.setStateListAnimator(null);
        arrowGuard.setContentDescription("Return to study channels");
        arrowGuard.setPadding(0, 0, 0, 0);
        arrowGuard.setOnClickListener(v -> showChannelList());
        telegramContent.addView(arrowGuard, new FrameLayout.LayoutParams(dp(48), dp(56),
                Gravity.TOP | Gravity.START));
        webContainer.addView(telegramContent, new LinearLayout.LayoutParams(-1, 0, 1));

        // Reserve a small bottom control row so rotation never covers search,
        // messages, or Telegram's own compose and video controls.
        FrameLayout rotationFooter = new FrameLayout(this);
        landscapeButton = new Button(this);
        landscapeButton.setText("⟳");
        landscapeButton.setAllCaps(false);
        landscapeButton.setTextSize(26);
        landscapeButton.setGravity(Gravity.CENTER);
        landscapeButton.setPadding(0, 0, 0, 0);
        landscapeButton.setMinWidth(0);
        landscapeButton.setMinimumWidth(0);
        landscapeButton.setMinHeight(0);
        landscapeButton.setMinimumHeight(0);
        landscapeButton.setStateListAnimator(null);
        landscapeButton.setContentDescription("Rotate to landscape");
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            landscapeButton.setTooltipText("Rotate to landscape");
        }
        landscapeButton.setOnClickListener(v -> toggleTelegramLandscape());
        boolean right = getSharedPreferences("telegram_controls", MODE_PRIVATE)
                .getInt("rotation_position", 0) == 1;
        FrameLayout.LayoutParams rotationParams = new FrameLayout.LayoutParams(
                dp(48), dp(48), Gravity.BOTTOM | (right ? Gravity.RIGHT : Gravity.LEFT));
        rotationParams.leftMargin = right ? 0 : dp(8);
        rotationParams.rightMargin = right ? dp(8) : 0;
        rotationFooter.addView(landscapeButton, rotationParams);
        retryVideo = new Button(this);
        retryVideo.setText("Retry video");
        retryVideo.setAllCaps(false);
        retryVideo.setVisibility(View.GONE);
        retryVideo.setOnClickListener(v -> retryStalledVideo());
        rotationFooter.addView(retryVideo, new FrameLayout.LayoutParams(-2, dp(48), Gravity.CENTER));
        webContainer.addView(rotationFooter, new LinearLayout.LayoutParams(-1, dp(48)));
        root.addView(webContainer, new LinearLayout.LayoutParams(-1, 0, 1));

        FrameLayout outer = new FrameLayout(this);
        outer.addView(root, new FrameLayout.LayoutParams(-1, -1));
        fullscreenLayer = new FrameLayout(this);
        fullscreenLayer.setBackgroundColor(Color.BLACK);
        fullscreenLayer.setVisibility(View.GONE);
        outer.addView(fullscreenLayer, new FrameLayout.LayoutParams(-1, -1));
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        setContentView(outer);
        updateVideoSystemUi();
        ViewCompat.requestApplyInsets(root);
        AppAppearance.apply(this, root);
        if (amoled) {
            root.setBackgroundColor(Color.BLACK);
            webContainer.setBackgroundColor(Color.BLACK);
            telegramContent.setBackgroundColor(Color.BLACK);
        }
        transparentIcon(landscapeButton, false);
        transparentIcon(studyBackOverlay, true);
        buildChannelList();
    }

    private void transparentIcon(Button button, boolean back) {
        button.setBackgroundTintList(null);
        android.graphics.drawable.GradientDrawable mask = new android.graphics.drawable.GradientDrawable();
        mask.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF),
                new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT), mask));
        button.setTextColor(Color.WHITE);
        button.setShadowLayer(dp(2), 0, 0, Color.BLACK);
        button.setElevation(0);
        button.setTranslationZ(back ? dp(1) : 0);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void createChannelWebView() {
        web = new WebView(this);
        web.setBackgroundColor(amoled ? Color.BLACK : BG);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        // Telegram Web delivers HTML5 video fullscreen through WebChromeClient.
        // Without these callbacks Android keeps playback inside the portrait WebView.
        web.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_UP)
                nativeGestureAt = android.os.SystemClock.elapsedRealtime();
            return false;
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (view == null || fullscreenLayer == null || fullscreenVideo != null) {
                    if (callback != null) callback.onCustomViewHidden();
                    return;
                }
                callback.onCustomViewHidden();
                handoffNativeVideo(web);
            }

            @Override
            public void onHideCustomView() {
                exitVideoFullscreen(false);
            }
        });
        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, length) -> {
            Uri uri = Uri.parse(url);
            if (isPdfLink(uri) || (mimeType != null
                    && mimeType.toLowerCase(Locale.ROOT).contains("pdf"))) {
                downloadAndOpenPdf(url, userAgent);
            } else if (url != null && url.startsWith("blob:")) {
                Toast.makeText(this, "Telegram Web blob downloads need native integration.",
                        Toast.LENGTH_LONG).show();
            }
        });
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                return handleNavigation(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(Uri.parse(url));
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                super.onPageStarted(view, url, icon);
                if (view != web || selectedChannel == null) return;
                pageFailed = false;
                status.setText("Opening selected study channel…");
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (view == web && selectedChannel != null && request.isForMainFrame()) {
                    pageFailed = true;
                    showChannelError("Telegram could not load. Check internet and Android WebView.");
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse response) {
                super.onReceivedHttpError(view, request, response);
                if (view == web && selectedChannel != null && request.isForMainFrame() && response.getStatusCode() >= 400) {
                    pageFailed = true;
                    showChannelError("Telegram returned HTTP " + response.getStatusCode()
                            + ". The page may be unavailable.");
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (view != web || selectedChannel == null) return;
                CookieManager.getInstance().flush();
                applyTelegramAmoled(view);
                if (!pageFailed) {
                    status.setText("Use Back to return to your " + channels.length + " study channels. "
                            + "Telegram may request sign-in if this device has no saved session.");
                    if (channelNotice != null) channelNotice.setVisibility(View.GONE);
                }
            }
        });
        telegramContent.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
    }

    /** Move a visible, user-started, ordinary HTTPS video into the native player. */
    private void handoffNativeVideo(WebView current) {
        if (current == null || current != web || !hasWindowFocus() || nativeLaunchPending) return;
        nativeLaunchPending = true;
        final long serial = channelNavigationSerial;
        current.evaluateJavascript("(function(){var v=Array.from(document.querySelectorAll(\'video\')).find(function(x){var r=x.getBoundingClientRect();return !x.paused&&!x.ended&&r.width>=96&&r.height>=54&&r.bottom>0&&r.right>0&&r.top<innerHeight&&r.left<innerWidth;});if(!v)return null;var u=v.currentSrc||\'\';var supported=u.indexOf(\'https://\')===0&&!v.mediaKeys&&!v.textTracks.length&&!v.querySelector(\'track\');v.pause();return [supported?u:\'\',v.currentTime||0];})()", result -> {
            nativeLaunchPending = false;
            if (current != web || serial != channelNavigationSerial || !hasWindowFocus() || isFinishing()) return;
            try {
                org.json.JSONArray data = new org.json.JSONArray(result);
                Uri uri = Uri.parse(data.optString(0));
                String path = uri.getPath();
                boolean supported = "https".equals(uri.getScheme()) && uri.getHost()!=null && uri.getEncodedUserInfo()==null
                        && path!=null && path.toLowerCase(Locale.ROOT).matches(".*\\\\.(mp4|m4v|webm|mkv|mov|m3u8|mpd)$");
                boolean recent = nativeGestureAt >= 0 && android.os.SystemClock.elapsedRealtime()-nativeGestureAt < 60000;
                if (supported && recent) {
                    nativeGestureAt = -1;
                    startActivity(new Intent(this, PlayerActivity.class).setData(uri));
                } else if (!nativeUnsupportedNotified) {
                    nativeUnsupportedNotified = true;
                    Toast.makeText(this, "Native playback needs a compatible direct video source. Browser playback is disabled.", Toast.LENGTH_LONG).show();
                }
            } catch (Exception ignored) {}
        });
    }

    private void disposeChannelWebView() {
        nativeGestureAt = -1;
        nativeLaunchPending = false;
        nativeUnsupportedNotified = false;
        monitor.removeCallbacks(videoMonitor);
        stalledChecks = 0;
        lastVideoTime = -1;
        if (retryVideo != null) retryVideo.setVisibility(View.GONE);
        if (web == null) return;
        WebView old = web;
        web = null;
        old.stopLoading();
        old.onPause();
        old.clearHistory();
        telegramContent.removeView(old);
        old.destroy();
    }

    private void applyTelegramAmoled(WebView current) {
        if (!amoled) return;
        current.evaluateJavascript("(function(){if(document.getElementById('tweak-amoled'))return;"
                + "var s=document.createElement('style');s.id='tweak-amoled';"
                + "s.textContent='html,body{color-scheme:dark;background:#000!important}"
                + ":root{--surface-color:#000;--background-color:#000;--chat-background:#000}"
                + ".chat-background,.bubbles,.sidebar-left,.sidebar-right,.chat-input,.chat-topbar{background-color:#000!important}';"
                + "(document.head||document.documentElement).appendChild(s);})()", null);
    }

    private void retryStalledVideo() {
        if (web == null) return;
        nativeGestureAt = android.os.SystemClock.elapsedRealtime();
        web.evaluateJavascript("(function(){var v=document.querySelector('video');"
                + "if(!v)return false;var t=v.currentTime;"
                + "if(v.error){v.addEventListener('loadedmetadata',function(){try{v.currentTime=t;v.play().catch(function(){});}catch(e){}},{once:true});v.load();}"
                + "else{v.play().catch(function(){});}return true;})()", result -> {
            if ("false".equals(result)) Toast.makeText(this, "Reopen this lecture to retry loading.", Toast.LENGTH_SHORT).show();
        });
    }

    private void buildChannelList() {
        channelPanel.removeAllViews();
        String currentGroup = "";
        for (StudyChannel channel : channels) {
            if (!channel.subject.equals(currentGroup)) {
                currentGroup = channel.subject;
                TextView group = new TextView(this);
                group.setText(currentGroup);
                group.setTextColor(0xFF9EBCE5);
                group.setTextSize(12);
                group.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                group.setPadding(dp(4), dp(12), dp(4), dp(4));
                channelPanel.addView(group, new LinearLayout.LayoutParams(-1, dp(34)));
            }
            Button button = new Button(this);
            button.setAllCaps(false);
            button.setText(channel.name + "\nOPEN CHANNEL");
            button.setTextColor(Color.WHITE);
            button.setTextSize(14);
            button.setGravity(Gravity.CENTER);
            button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(PANEL));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(66));
            params.bottomMargin = dp(8);
            channelPanel.addView(button, params);
            button.setOnClickListener(v -> openChannel(channel));
        }
    }

    private void showChannelError(String message) {
        status.setText(message);
        if (channelNotice != null && webContainer.getVisibility() == View.VISIBLE) {
            channelNotice.setText(message);
            channelNotice.setVisibility(View.VISIBLE);
        }
    }

    private void showWebPage(String url, String message) {
        channelScroll.setVisibility(View.GONE);
        header.setVisibility(View.GONE);
        status.setVisibility(View.GONE);
        webContainer.setVisibility(View.VISIBLE);
        status.setText(message);
        pageFailed = false;
        channelNotice.setVisibility(View.GONE);
        disposeChannelWebView();
        createChannelWebView();
        // Force a new document, not only a hash change in the existing SPA.
        // Cookies and origin-scoped WebView storage remain intact.
        String destination = url.startsWith(TELEGRAM_WEB + "#")
                ? TELEGRAM_WEB + "?tweak_channel=" + (++channelNavigationSerial)
                    + url.substring(TELEGRAM_WEB.length()) : url;
        web.loadUrl(destination);
        monitor.postDelayed(videoMonitor, 4000);
    }

    private void openChannel(StudyChannel channel) {
        String link = toTelegramWebLink(Uri.parse(channel.url));
        if (link == null) {
            status.setText("This channel link is not supported.");
            return;
        }
        selectedChannel = channel;
        showWebPage(link, "Opening " + channel.name
                + ". Sign in only if Telegram requests it.");
    }

    private void updateRotationIcon() {
        if (landscapeButton == null) return;
        landscapeButton.setText(manualLandscape ? "⟲" : "⟳");
        String action = manualLandscape ? "Rotate to portrait" : "Rotate to landscape";
        landscapeButton.setContentDescription(action);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            landscapeButton.setTooltipText(action);
        }
    }

    private void toggleTelegramLandscape() {
        if (fullscreenVideo != null) return; // HTML5 fullscreen owns rotation.
        manualLandscape = !manualLandscape;
        updateRotationIcon();
        setRequestedOrientation(manualLandscape
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }

    private void updateVideoSystemUi() {
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (fullscreenVideo == null) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            controller.show(WindowInsetsCompat.Type.systemBars());
            controller.setAppearanceLightStatusBars(false);
        } else {
            controller.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsetsCompat.Type.systemBars());
        }
        if (pageRoot != null) ViewCompat.requestApplyInsets(pageRoot);
    }

    private void exitVideoFullscreen(boolean notifyWeb) {
        if (fullscreenVideo == null) return;
        View previous = fullscreenVideo;
        WebChromeClient.CustomViewCallback callback = fullscreenCallback;
        fullscreenVideo = null;
        fullscreenCallback = null;
        fullscreenLayer.removeView(previous);
        fullscreenLayer.setVisibility(View.GONE);
        pageRoot.setVisibility(View.VISIBLE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(orientationBeforeFullscreen);
        updateVideoSystemUi();
        if (notifyWeb && callback != null) callback.onCustomViewHidden();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Keep the existing Telegram WebView and the playing HTML5 video alive.
        updateVideoSystemUi();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) updateVideoSystemUi();
    }

    private void showChannelList() {
        exitVideoFullscreen(true);
        manualLandscape = false;
        updateRotationIcon();
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        selectedChannel = null;
        disposeChannelWebView();
        webContainer.setVisibility(View.GONE);
        channelNotice.setVisibility(View.GONE);
        updateVideoSystemUi();
        header.setVisibility(View.VISIBLE);
        status.setVisibility(View.VISIBLE);
        channelScroll.setVisibility(View.VISIBLE);
        status.setText(channelListMessage());
    }

    private boolean handleNavigation(Uri uri) {
        if (uri == null || selectedChannel == null || web == null) return true;
        if (isPdfLink(uri)) {
            downloadAndOpenPdf(uri.toString(), web.getSettings().getUserAgentString());
            return true;
        }
        if (isAllowedTelegramUrl(uri)) return false;
        String destination = toTelegramWebLink(uri);
        if (destination != null && destination.equals(toTelegramWebLink(Uri.parse(selectedChannel.url)))) {
            web.loadUrl(destination);
            return true;
        }
        status.setText("Blocked navigation outside Telegram inside PWStudy.");
        return true;
    }

    private boolean isPdfLink(Uri uri) {
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())) return false;
        String path = uri.getPath();
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    /**
     * Telegram Web cannot render most PDF responses itself. For real HTTPS PDF
     * URLs, save an authenticated copy in the offline library and open our
     * native reader. Blob URLs still require a native Telegram media API.
     */
    private void downloadAndOpenPdf(String url, String userAgent) {
        if (url == null || !url.startsWith("https://")) {
            Toast.makeText(this, "Only HTTPS PDF downloads are supported.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Opening PDF in PWStudy…", Toast.LENGTH_SHORT).show();
        final String cookies = CookieManager.getInstance().getCookie(url);
        pdfWorker.execute(() -> {
            HttpURLConnection connection = null;
            File temp = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(60000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("Accept", "application/pdf,*/*");
                connection.setRequestProperty("Referer", TELEGRAM_WEB);
                if (userAgent != null) connection.setRequestProperty("User-Agent", userAgent);
                if (cookies != null) connection.setRequestProperty("Cookie", cookies);
                if (connection.getResponseCode() < 200 || connection.getResponseCode() >= 300)
                    throw new Exception("HTTP " + connection.getResponseCode());
                File parent = new File(getExternalFilesDir(null), "PWStudy/Documents");
                if (!parent.isDirectory() && !parent.mkdirs())
                    throw new Exception("Cannot create PDF folder");
                String base = Uri.parse(url).getLastPathSegment();
                if (base == null || !base.toLowerCase(Locale.ROOT).endsWith(".pdf"))
                    base = "Telegram.pdf";
                base = base.replaceAll("[^a-zA-Z0-9._-]", "_");
                String filename = System.currentTimeMillis() + "_" + base;
                File destination = new File(parent, filename);
                temp = new File(parent, filename + ".download");
                try (BufferedInputStream in = new BufferedInputStream(connection.getInputStream());
                     FileOutputStream out = new FileOutputStream(temp)) {
                    byte[] header = new byte[1024];
                    int size = in.read(header);
                    if (size < 5) throw new Exception("Empty or invalid PDF");
                    boolean pdf = false;
                    for (int i = 0; i <= size - 5; i++) {
                        if (header[i] == '%' && header[i+1] == 'P' &&
                                header[i+2] == 'D' && header[i+3] == 'F' &&
                                header[i+4] == '-') { pdf = true; break; }
                    }
                    if (!pdf) throw new Exception("Server returned a page, not a PDF");
                    out.write(header, 0, size);
                    byte[] buffer = new byte[16384];
                    int n;
                    while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                }
                if (!temp.renameTo(destination))
                    throw new Exception("Cannot finish downloaded PDF");
                if (!isFinishing() && !isDestroyed()) {
                    runOnUiThread(() -> {
                        Intent open = new Intent(this, PdfActivity.class);
                        open.putExtra("file_path", destination.getAbsolutePath());
                        startActivity(open);
                    });
                }
            } catch (Exception error) {
                String message = error.getMessage();
                if (!isFinishing() && !isDestroyed()) runOnUiThread(() ->
                        Toast.makeText(this, "PDF could not open: " + message,
                                Toast.LENGTH_LONG).show());
            } finally {
                if (temp != null && temp.exists()) temp.delete();
                if (connection != null) connection.disconnect();
            }
        });
    }

    // Telegram's t.me pages are previews, not an authenticated channel client.
    // Route supported deep links to the Telegram Web client instead of opening
    // an external Android application. Web K deep-link handling is best effort;
    // reliable private-channel access will require an authenticated TDLib client.
    private String toTelegramWebLink(Uri uri) {
        if (uri == null) return null;
        String scheme = uri.getScheme();
        String deepLink = null;
        if ("tg".equalsIgnoreCase(scheme)) {
            String host = uri.getHost();
            if ("join".equalsIgnoreCase(host) || "resolve".equalsIgnoreCase(host)) {
                deepLink = uri.toString();
            }
        } else if ("https".equalsIgnoreCase(scheme)) {
            String host = uri.getHost();
            if (host == null) return null;
            host = host.toLowerCase(Locale.ROOT);
            if (!(host.equals("t.me") || host.equals("telegram.me"))) return null;
            String path = uri.getPath();
            if (path == null || path.length() < 2) return null;
            String handle = path.substring(1);
            if (handle.indexOf('/') >= 0) return null;
            if (handle.startsWith("+")) {
                if (handle.length() < 2) return null;
                deepLink = "tg://join?invite=" + handle.substring(1);
            } else if (handle.matches("[A-Za-z0-9_]{5,32}")) {
                return TELEGRAM_WEB + "#@" + handle;
            }
        }
        return deepLink == null ? null
                : TELEGRAM_WEB + "#?tgaddr=" + Uri.encode(deepLink);
    }

    private boolean isAllowedTelegramUrl(Uri uri) {
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())) return false;
        String host = uri.getHost();
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        return host.equals("web.telegram.org")
                || host.equals("telegram.org") || host.endsWith(".telegram.org");
    }

    @Override
    public void onBackPressed() {
        if (fullscreenVideo != null) {
            exitVideoFullscreen(true);
        } else if (web != null && webContainer.getVisibility() == View.VISIBLE) {
            // Never navigate into Telegram Web's previous pages on Android Back.
            showChannelList();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        exitVideoFullscreen(true);
        pdfWorker.shutdownNow();
        selectedChannel = null;
        disposeChannelWebView();
        super.onDestroy();
    }
}
