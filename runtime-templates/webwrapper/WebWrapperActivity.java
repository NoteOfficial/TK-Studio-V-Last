package com.tkofficial.webwrapper;

import android.annotation.SuppressLint;
import android.app.ActionBar;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.DownloadListener;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure Android-SDK WebView Wrapper Runtime compiled into assets/webwrapper/classes.dex
 * and packaged into user-built Web / Next.js / Web-to-APK applications by TK Studio.
 */
public class WebWrapperActivity extends Activity {

    private static final String APP_ASSETS_HOST = "appassets.androidplatform.net";
    private static final String APP_ASSETS_PREFIX = "/assets/";
    private static final int REQ_FILE_CHOOSER = 4101;
    private static final String LOCKED_VIEWPORT_META =
        "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, minimum-scale=1.0, maximum-scale=1.0, user-scalable=no\" />";
    private static final String ANTI_ZOOM_STYLE =
        "<style id=\"tk-zoom-lock\">html,body{touch-action:pan-x pan-y;-webkit-text-size-adjust:100%;overscroll-behavior:none;}</style>";
    private static final Pattern VIEWPORT_META_PATTERN =
        Pattern.compile("<meta\\s+[^>]*name\\s*=\\s*[\"']viewport[\"'][^>]*>", Pattern.CASE_INSENSITIVE);

    private WebView webView;
    private LinearLayout offlineOverlay;
    private ValueCallback<Uri[]> fileUploadCallback;
    private final Set<String> allowedHosts = new HashSet<>();
    private String appName = "TK App";
    private String entryFile = "index.html";
    private String entryBaseDir = "";

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        ActionBar ab = getActionBar();
        if (ab != null) {
            ab.hide();
        }

        boolean jsEnabled = true;
        boolean domStorageEnabled = true;
        boolean statusBarDarkText = false;
        String orientation = "unspecified";
        allowedHosts.add(APP_ASSETS_HOST);

        try {
            String rawConfig = readAssetText("tk_wrapper_config.json");
            if (rawConfig != null && !rawConfig.trim().isEmpty()) {
                JSONObject cfg = new JSONObject(rawConfig);
                appName = cfg.optString("appName", appName);
                entryFile = cleanRelativePath(cfg.optString("entryFile", entryFile));
                if (entryFile.isEmpty()) entryFile = "index.html";
                int slashIdx = entryFile.lastIndexOf('/');
                entryBaseDir = slashIdx >= 0 ? entryFile.substring(0, slashIdx + 1) : "";
                orientation = cfg.optString("orientation", "unspecified").toLowerCase(Locale.US);
                statusBarDarkText = cfg.optBoolean("statusBarDarkText", false);
                JSONObject wv = cfg.optJSONObject("webView");
                if (wv != null) {
                    jsEnabled = wv.optBoolean("javaScriptEnabled", true);
                    domStorageEnabled = wv.optBoolean("domStorageEnabled", true);
                    JSONArray hosts = wv.optJSONArray("allowlistDomains");
                    if (hosts != null) {
                        for (int i = 0; i < hosts.length(); i++) {
                            String h = hosts.optString(i, "").trim().toLowerCase(Locale.US);
                            if (!h.isEmpty()) allowedHosts.add(h);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // Fall back safely to defaults when wrapper config is absent
        }

        if ("portrait".equals(orientation)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else if ("landscape".equals(orientation)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        }

        final int bgColor = statusBarDarkText ? Color.parseColor("#FFFFFF") : Color.parseColor("#0B0F1A");
        configureSystemBars(bgColor, statusBarDarkText);

        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bgColor);
        root.setFitsSystemWindows(false);

        webView = new WebView(this);
        webView.setBackgroundColor(bgColor);
        offlineOverlay = buildErrorView(bgColor, statusBarDarkText);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(jsEnabled);
        settings.setDomStorageEnabled(domStorageEnabled);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            settings.setAllowFileAccessFromFileURLs(false);
            settings.setAllowUniversalAccessFromFileURLs(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        settings.setLoadWithOverviewMode(false);
        settings.setUseWideViewPort(true);

        // Block multi-touch pinch zoom while keeping single-finger scroll & tap active
        webView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                return event != null && event.getPointerCount() > 1;
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (url != null && APP_ASSETS_HOST.equalsIgnoreCase(url.getHost())) {
                    String path = url.getPath();
                    String rawRel = "";
                    if (path != null) {
                        if (path.startsWith(APP_ASSETS_PREFIX)) {
                            rawRel = path.substring(APP_ASSETS_PREFIX.length());
                        } else {
                            rawRel = path;
                        }
                    }
                    String rel = cleanRelativePath(rawRel);
                    if (rel.isEmpty()) rel = entryFile;

                    WebResourceResponse resolved = openAssetResponse(rel, request.isForMainFrame());
                    if (resolved != null) {
                        return resolved;
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (view == null) return;
                String js =
                    "(function(){" +
                    "try{" +
                    "var m=document.querySelector('meta[name=\"viewport\"]');" +
                    "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}" +
                    "m.content='width=device-width,initial-scale=1.0,minimum-scale=1.0,maximum-scale=1.0,user-scalable=no';" +
                    "document.documentElement.style.touchAction='pan-x pan-y';" +
                    "if(document.body){document.body.style.touchAction='pan-x pan-y';}" +
                    "document.addEventListener('gesturestart',function(e){e.preventDefault();},{passive:false});" +
                    "document.addEventListener('touchstart',function(e){if(e.touches&&e.touches.length>1){e.preventDefault();}},{passive:false});" +
                    "}catch(_){}" +
                    "})();";
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                    view.evaluateJavascript(js, null);
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri == null) return true;
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
                String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.US);
                if ("mailto".equals(scheme) || "tel".equals(scheme)) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (Throwable ignored) {
                    }
                    return true;
                }
                if (!"https".equals(scheme)) {
                    return true;
                }
                if (allowedHosts.contains(host)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Throwable ignored) {
                }
                return true;
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    offlineOverlay.setVisibility(View.VISIBLE);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileUploadCallback != null) {
                    fileUploadCallback.onReceiveValue(null);
                }
                fileUploadCallback = callback;
                try {
                    Intent chooserIntent = params != null ? params.createIntent() : new Intent(Intent.ACTION_GET_CONTENT);
                    startActivityForResult(chooserIntent, REQ_FILE_CHOOSER);
                } catch (Throwable t) {
                    fileUploadCallback = null;
                    return false;
                }
                return true;
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimeType, long contentLength) {
                if (url != null && url.startsWith("https://")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Throwable ignored) {
                    }
                }
            }
        });

        root.addView(webView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ));
        root.addView(offlineOverlay, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ));

        // Ensure built Web apps never collide with system status bar, display cutout, or gesture bar (API 24-36+)
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int left = 0;
                int top = 0;
                int right = 0;
                int bottom = 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Insets sys = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    left = sys.left;
                    top = sys.top;
                    right = sys.right;
                    bottom = sys.bottom;
                } else {
                    left = insets.getSystemWindowInsetLeft();
                    top = insets.getSystemWindowInsetTop();
                    right = insets.getSystemWindowInsetRight();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(left, top, right, bottom);
                return insets;
            }
        });

        setContentView(root);
        root.requestApplyInsets();

        webView.loadUrl("https://" + APP_ASSETS_HOST + APP_ASSETS_PREFIX + entryFile);
    }

    private WebResourceResponse openAssetResponse(String rel, boolean isMainFrame) {
        List<String> candidates = new ArrayList<>();
        candidates.add(rel);
        if (!entryBaseDir.isEmpty()) {
            candidates.add(entryBaseDir + rel);
        }
        candidates.add("public/" + rel);
        candidates.add("out/" + rel);
        candidates.add("dist/" + rel);
        candidates.add("www/" + rel);
        candidates.add("assets/" + rel);
        if (!rel.contains(".")) {
            candidates.add(rel + ".html");
            candidates.add(rel + "/index.html");
            if (!entryBaseDir.isEmpty()) {
                candidates.add(entryBaseDir + rel + ".html");
                candidates.add(entryBaseDir + rel + "/index.html");
            }
            candidates.add("out/" + rel + ".html");
            if (isMainFrame) {
                candidates.add(entryFile);
            }
        }

        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "https://" + APP_ASSETS_HOST);

        for (String candidate : candidates) {
            if (candidate == null || candidate.isEmpty()) continue;
            try {
                InputStream is = getAssets().open(candidate);
                String mime = guessMimeType(candidate);
                if ("text/html".equals(mime)) {
                    byte[] rawBytes = readAllBytes(is);
                    String html = new String(rawBytes, StandardCharsets.UTF_8);
                    String injected = injectAntiZoomMeta(html);
                    return new WebResourceResponse(
                        mime,
                        "UTF-8",
                        200,
                        "OK",
                        headers,
                        new ByteArrayInputStream(injected.getBytes(StandardCharsets.UTF_8))
                    );
                }
                return new WebResourceResponse(mime, "UTF-8", 200, "OK", headers, is);
            } catch (IOException ignored) {
                // Try next asset resolution path
            }
        }
        return null;
    }

    private static String injectAntiZoomMeta(String html) {
        if (html == null) return "";
        String result = VIEWPORT_META_PATTERN.matcher(html).replaceAll(LOCKED_VIEWPORT_META);
        if (result.equals(html)) {
            int headIdx = result.toLowerCase(Locale.US).indexOf("<head>");
            if (headIdx >= 0) {
                int insertPos = headIdx + 6;
                result = result.substring(0, insertPos) + "\n" + LOCKED_VIEWPORT_META + ANTI_ZOOM_STYLE + result.substring(insertPos);
                return result;
            }
            return LOCKED_VIEWPORT_META + ANTI_ZOOM_STYLE + result;
        }
        int headCloseIdx = result.toLowerCase(Locale.US).indexOf("</head>");
        if (headCloseIdx >= 0 && !result.contains("tk-zoom-lock")) {
            result = result.substring(0, headCloseIdx) + ANTI_ZOOM_STYLE + "\n" + result.substring(headCloseIdx);
        }
        return result;
    }

    private static byte[] readAllBytes(InputStream is) throws IOException {
        try (InputStream stream = is; ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = stream.read(buf)) != -1) {
                baos.write(buf, 0, r);
            }
            return baos.toByteArray();
        }
    }

    @SuppressWarnings("deprecation")
    private void configureSystemBars(int bgColor, boolean lightStatusIcons) {
        Window window = getWindow();
        if (window == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            if (Build.VERSION.SDK_INT < 35) {
                window.setStatusBarColor(bgColor);
                window.setNavigationBarColor(bgColor);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController ctrl = window.getInsetsController();
            if (ctrl != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(lightStatusIcons ? mask : 0, mask);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && lightStatusIcons) {
            View decor = window.getDecorView();
            decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE_CHOOSER && fileUploadCallback != null) {
            Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            fileUploadCallback.onReceiveValue(results);
            fileUploadCallback = null;
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
        }
        super.onDestroy();
    }

    private LinearLayout buildErrorView(int bgColor, boolean lightTheme) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(bgColor);
        layout.setPadding(64, 96, 64, 64);
        layout.setVisibility(View.GONE);

        TextView title = new TextView(this);
        title.setText(appName + " — Unable to load page");
        title.setTextColor(lightTheme ? Color.parseColor("#101828") : Color.WHITE);
        title.setTextSize(18f);
        title.setGravity(Gravity.CENTER);
        layout.addView(title);

        Button retry = new Button(this);
        retry.setText("Retry");
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                offlineOverlay.setVisibility(View.GONE);
                if (webView != null) {
                    webView.reload();
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = 32;
        layout.addView(retry, lp);
        return layout;
    }

    private String readAssetText(String path) throws IOException {
        try (InputStream is = getAssets().open(path);
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int r;
            while ((r = is.read(buf)) != -1) {
                baos.write(buf, 0, r);
            }
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String cleanRelativePath(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        while (trimmed.startsWith("./")) trimmed = trimmed.substring(2);
        while (trimmed.startsWith("/")) trimmed = trimmed.substring(1);
        if (trimmed.contains("..")) return "";
        return trimmed;
    }

    private static String guessMimeType(String path) {
        String lower = path.toLowerCase(Locale.US);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        if (lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".cjs")) return "application/javascript";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".json") || lower.endsWith(".webmanifest")) return "application/json";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".avif")) return "image/avif";
        if (lower.endsWith(".ico")) return "image/x-icon";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".woff2")) return "font/woff2";
        if (lower.endsWith(".woff")) return "font/woff";
        if (lower.endsWith(".ttf")) return "font/ttf";
        if (lower.endsWith(".otf")) return "font/otf";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".wasm")) return "application/wasm";
        return "application/octet-stream";
    }
}
