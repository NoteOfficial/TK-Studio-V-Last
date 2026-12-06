package com.tkofficial.webwrapper;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure Android-SDK WebView Wrapper Runtime compiled into assets/webwrapper/classes.dex
 * and packaged into user-built Web / Web-to-APK applications by TK Studio.
 */
public class WebWrapperActivity extends Activity {

    private static final String APP_ASSETS_HOST = "appassets.androidplatform.net";
    private static final String APP_ASSETS_PREFIX = "/assets/";
    private static final int REQ_FILE_CHOOSER = 4101;

    private WebView webView;
    private LinearLayout offlineOverlay;
    private ValueCallback<Uri[]> fileUploadCallback;
    private final Set<String> allowedHosts = new HashSet<>();
    private String appName = "TK App";
    private String entryFile = "index.html";

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        boolean jsEnabled = true;
        boolean domStorageEnabled = true;
        String orientation = "unspecified";
        allowedHosts.add(APP_ASSETS_HOST);

        try {
            String rawConfig = readAssetText("tk_wrapper_config.json");
            if (rawConfig != null && !rawConfig.trim().isEmpty()) {
                JSONObject cfg = new JSONObject(rawConfig);
                appName = cfg.optString("appName", appName);
                entryFile = cleanRelativePath(cfg.optString("entryFile", entryFile));
                if (entryFile.isEmpty()) entryFile = "index.html";
                orientation = cfg.optString("orientation", "unspecified").toLowerCase(Locale.US);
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

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0B0F1A"));

        webView = new WebView(this);
        offlineOverlay = buildErrorView();

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(jsEnabled);
        settings.setDomStorageEnabled(domStorageEnabled);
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
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportZoom(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (url != null && APP_ASSETS_HOST.equalsIgnoreCase(url.getHost())) {
                    String path = url.getPath();
                    if (path != null && path.startsWith(APP_ASSETS_PREFIX)) {
                        String rel = cleanRelativePath(path.substring(APP_ASSETS_PREFIX.length()));
                        if (rel.isEmpty()) rel = entryFile;
                        try {
                            InputStream is = getAssets().open(rel);
                            String mime = guessMimeType(rel);
                            Map<String, String> headers = new HashMap<>();
                            headers.put("Access-Control-Allow-Origin", "https://" + APP_ASSETS_HOST);
                            return new WebResourceResponse(mime, "UTF-8", 200, "OK", headers, is);
                        } catch (IOException ignored) {
                            return null;
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri == null) return true;
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
                String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.US);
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
        setContentView(root);

        webView.loadUrl("https://" + APP_ASSETS_HOST + APP_ASSETS_PREFIX + entryFile);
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

    private LinearLayout buildErrorView() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(Color.parseColor("#0B0F1A"));
        layout.setPadding(64, 96, 64, 64);
        layout.setVisibility(View.GONE);

        TextView title = new TextView(this);
        title.setText(appName + " — Unable to load page");
        title.setTextColor(Color.WHITE);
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
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return "application/javascript";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".woff2")) return "font/woff2";
        if (lower.endsWith(".woff")) return "font/woff";
        if (lower.endsWith(".ttf")) return "font/ttf";
        if (lower.endsWith(".wasm")) return "application/wasm";
        return "application/octet-stream";
    }
}
