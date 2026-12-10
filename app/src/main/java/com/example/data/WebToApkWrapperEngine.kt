package com.example.data

import com.example.model.BuildConfigSpec
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.WebWrapperPreview
import java.io.File

/**
 * Validates Web / HTML5 projects and generates an inspectable, security-hardened
 * Kotlin Android WebView wrapper project + AndroidManifest + wrapper config.
 */
object WebToApkWrapperEngine {

    private val localAssetRefRegex = Regex(
        """<(?:script[^>]+src|link[^>]+href|img[^>]+src)=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )

    fun resolveHtmlEntryFile(projectDir: File, preferredEntry: String = "index.html"): File? {
        val candidates = listOf(
            File(projectDir, preferredEntry.ifBlank { "index.html" }),
            File(projectDir, "index.html"),
            File(projectDir, "out/index.html"),
            File(projectDir, "dist/index.html"),
            File(projectDir, "build/index.html"),
            File(projectDir, "www/index.html"),
            File(projectDir, "public/index.html"),
            File(projectDir, "src/index.html")
        )
        candidates.firstOrNull { f ->
            f.isFile && (f.extension.equals("html", true) || f.extension.equals("htm", true))
        }?.let { return it }

        return projectDir.walkTopDown()
            .filter {
                it.isFile &&
                    !it.absolutePath.contains("${File.separator}.tkstudio_git") &&
                    !it.absolutePath.contains("${File.separator}builds") &&
                    !it.absolutePath.contains("${File.separator}node_modules") &&
                    !it.absolutePath.contains("${File.separator}.next${File.separator}server") &&
                    (it.extension.equals("html", true) || it.extension.equals("htm", true))
            }
            .sortedBy {
                val rel = it.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                val isIndex = if (it.name.equals("index.html", true)) 0 else 1
                val depth = rel.count { ch -> ch == '/' }
                isIndex * 100 + depth
            }
            .firstOrNull()
    }

    fun inspectAndGeneratePreview(
        projectDir: File,
        project: ProjectMetadata,
        config: BuildConfigSpec,
        approvedPermissions: List<String> = emptyList()
    ): WebWrapperPreview {
        val resolvedEntry = resolveHtmlEntryFile(projectDir, project.entryFile)
        val hasPrebuiltHtml = resolvedEntry != null
        var synthesizedEntry: Pair<String, String>? = null

        val entryRel: String
        val htmlText: String
        val entryDir: File

        if (hasPrebuiltHtml) {
            val ef = resolvedEntry!!
            entryDir = ef.parentFile ?: projectDir
            entryRel = runCatching { ef.relativeTo(projectDir).path.replace(File.separatorChar, '/') }
                .getOrDefault(project.entryFile.ifBlank { "index.html" })
            htmlText = runCatching { ef.readText() }.getOrDefault("")
        } else if (project.type == ProjectType.NEXT_JS || MultiLanguageLiveRuntime.resolveNextJsOrReactEntry(projectDir) != null) {
            val nextRes = MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(
                projectDir = projectDir,
                appTitle = config.appName.ifBlank { project.name }
            )
            entryRel = "tk_next_index.html"
            htmlText = nextRes.generatedHtml ?: ""
            entryDir = projectDir
            synthesizedEntry = entryRel to htmlText
        } else if (project.type == ProjectType.PYTHON) {
            val pyFile = File(projectDir, project.entryFile).takeIf { it.isFile }
                ?: projectDir.walkTopDown().firstOrNull { it.isFile && it.extension.equals("py", true) }
            val pySource = pyFile?.let { runCatching { it.readText() }.getOrDefault("") }.orEmpty()
            val pyRes = MultiLanguageLiveRuntime.executePython(pySource)
            val escapedOut = pyRes.outputLines.joinToString("\n")
                .ifBlank { "(No stdout output)" }
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            val escapedErr = pyRes.diagnostics.joinToString("\n") { "Line ${it.line}: ${it.message}" }
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            val safeTitle = config.appName.ifBlank { project.name }.replace("<", "&lt;")
            entryRel = "tk_python_index.html"
            htmlText = """
                <!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1.0, minimum-scale=1.0, maximum-scale=1.0, user-scalable=no">
                <title>$safeTitle</title>
                <style>html,body{touch-action:pan-x pan-y;-webkit-text-size-adjust:100%;overscroll-behavior:none;}body{margin:0;background:#07131d;color:#eaf4ff;font-family:monospace;padding:18px;}
                .card{background:#0f1c2e;border:1px solid #38bdf844;border-radius:16px;padding:16px;}
                h2{margin:0 0 8px 0;color:#38bdf8;font-family:sans-serif;}
                pre{background:#050b12;padding:12px;border-radius:10px;white-space:pre-wrap;color:#3be7a7;}
                .err{color:#fca5a5;}</style></head>
                <body><div class="card"><h2>$safeTitle</h2>
                <div>Python Script: ${pyFile?.name ?: "main.py"}</div>
                <pre>$escapedOut</pre>
                ${if (escapedErr.isNotBlank()) "<pre class=\"err\">$escapedErr</pre>" else ""}
                </div></body></html>
            """.trimIndent()
            entryDir = projectDir
            synthesizedEntry = entryRel to htmlText
        } else {
            val ef = File(projectDir, project.entryFile.ifBlank { "index.html" })
            entryDir = ef.parentFile ?: projectDir
            entryRel = runCatching { ef.relativeTo(projectDir).path.replace(File.separatorChar, '/') }
                .getOrDefault(project.entryFile.ifBlank { "index.html" })
            htmlText = if (ef.exists()) runCatching { ef.readText() }.getOrDefault("") else ""
        }

        val assetRefs = mutableListOf<String>()
        val missingAssets = mutableListOf<String>()
        val suggestedPerms = linkedSetOf<String>()

        localAssetRefRegex.findAll(htmlText).forEach { m ->
            val rawRef = m.groupValues[1].trim()
            if (rawRef.isNotBlank() &&
                !rawRef.startsWith("data:") &&
                !rawRef.startsWith("blob:") &&
                !rawRef.startsWith("javascript:")
            ) {
                assetRefs.add(rawRef)
                if (rawRef.startsWith("https://") || rawRef.startsWith("http://") || rawRef.startsWith("//")) {
                    suggestedPerms.add("android.permission.INTERNET")
                    suggestedPerms.add("android.permission.ACCESS_NETWORK_STATE")
                } else {
                    val cleanRel = rawRef.substringBefore('?').substringBefore('#')
                        .removePrefix("./").removePrefix("/")
                    val candidates = listOf(
                        File(entryDir, cleanRel),
                        File(projectDir, cleanRel),
                        File(projectDir, "public/$cleanRel"),
                        File(projectDir, "out/$cleanRel"),
                        File(projectDir, "dist/$cleanRel"),
                        File(projectDir, "www/$cleanRel")
                    )
                    if (candidates.none { it.exists() }) {
                        missingAssets.add(rawRef)
                    }
                }
            }
        }

        // Scan JS/HTML for Web APIs that warrant Android permissions
        val allWebText = projectDir.walkTopDown()
            .filter {
                it.isFile &&
                    !it.absolutePath.contains("${File.separator}node_modules") &&
                    !it.absolutePath.contains("${File.separator}builds") &&
                    it.extension.lowercase() in setOf("html", "htm", "js", "mjs", "css", "tsx", "jsx") &&
                    it.length() < 512_000
            }
            .take(80)
            .joinToString("\n") { runCatching { it.readText() }.getOrDefault("") }

        if (allWebText.contains("fetch(") || allWebText.contains("XMLHttpRequest") || allWebText.contains("https://")) {
            suggestedPerms.add("android.permission.INTERNET")
            suggestedPerms.add("android.permission.ACCESS_NETWORK_STATE")
        }
        if (allWebText.contains("navigator.geolocation")) {
            suggestedPerms.add("android.permission.ACCESS_COARSE_LOCATION")
        }
        if (allWebText.contains("getUserMedia")) {
            suggestedPerms.add("android.permission.CAMERA")
        }

        val effectivePermissions = (approvedPermissions.ifEmpty { suggestedPerms.toList() }).distinct().sorted()
        val generatedKotlin = generateWrapperMainActivityKotlin(config, entryRel)
        val generatedManifest = generateWrapperManifestXml(config, effectivePermissions)
        val configJson = generateWrapperConfigJson(config, effectivePermissions, entryRel)

        val limitations = detectWebFrameworkLimitations(projectDir, allWebText)
        val securityDefaults = listOf(
            "HTTPS-only navigation enforced; MIXED_CONTENT_NEVER_ALLOW set",
            "onReceivedSslError strictly calls handler.cancel() (unsafe proceed disabled)",
            "allowFileAccess = false, allowFileAccessFromFileURLs = false, allowUniversalAccessFromFileURLs = false",
            "Local & root-relative assets served via WebViewAssetLoader (https://appassets.androidplatform.net/assets/)",
            "No unrestricted @JavascriptInterface bridge generated",
            if (config.allowlistDomains.isBlank()) {
                "Allowlist locked to local appassets origin only"
            } else {
                "External navigation restricted to allowlisted hosts: ${config.allowlistDomains}"
            }
        )

        return WebWrapperPreview(
            generatedKotlin = generatedKotlin,
            generatedManifest = generatedManifest,
            configJson = configJson,
            assetRefs = assetRefs.distinct(),
            missingAssets = missingAssets.distinct(),
            securityDefaults = securityDefaults,
            frameworkLimitations = limitations,
            suggestedPermissions = suggestedPerms.toList(),
            synthesizedHtmlEntry = synthesizedEntry
        )
    }

    fun detectWebFrameworkLimitations(projectDir: File, combinedSource: String = ""): List<String> {
        val out = mutableListOf<String>()
        val hasPkgJson = File(projectDir, "package.json").exists()
        val hasStaticExport = File(projectDir, "out/index.html").isFile ||
            File(projectDir, "dist/index.html").isFile ||
            File(projectDir, "build/index.html").isFile
        val hasTs = projectDir.walkTopDown().any {
            it.isFile &&
                !it.absolutePath.contains("${File.separator}node_modules") &&
                (it.extension == "ts" || it.extension == "tsx" || it.extension == "jsx")
        }
        val hasVite = File(projectDir, "vite.config.js").exists() || File(projectDir, "vite.config.ts").exists()
        val hasNext = File(projectDir, "next.config.js").exists() ||
            File(projectDir, "next.config.mjs").exists() ||
            File(projectDir, "next.config.ts").exists()
        val hasNodeModules = File(projectDir, "node_modules").exists()

        if (hasNext) {
            if (File(projectDir, "out/index.html").isFile) {
                out.add("Next.js static export (out/index.html + /_next/) detected and ready for offline WebWrapper APK packaging.")
            } else {
                out.add("Next.js TSX/JSX source compiled with built-in offline React JSX runtime into tk_next_index.html (Node optional for full SSR).")
            }
        }
        if ((hasVite || hasPkgJson || hasTs) && !hasStaticExport) {
            out.add("Unbundled TypeScript/JSX/Vite source: export static dist/ or out/ HTML+JS bundle before WebView packaging.")
        } else if (hasStaticExport && !hasNext) {
            out.add("Static compiled web bundle (dist/ or build/) detected and compatible with offline WebWrapper APK.")
        }
        if (hasNodeModules) {
            out.add("node_modules directory is automatically excluded from APK assets; only runtime assets are packaged.")
        }
        if (combinedSource.contains("process.env") || combinedSource.contains("require(")) {
            out.add("CommonJS require() / Node process.env APIs require bundling before browser WebView execution.")
        }
        if (out.isEmpty()) {
            out.add("Static HTML5/CSS3/ES6 project is fully compatible with TK Studio WebView Wrapper runtime.")
        }
        return out
    }

    fun generateWrapperMainActivityKotlin(config: BuildConfigSpec, entryFile: String): String {
        val pkg = config.packageId.ifBlank { "com.tkofficial.app" }
        val cleanEntry = entryFile.removePrefix("./").ifBlank { "index.html" }
        val allowHostsList = config.allowlistDomains
            .split(",", ";", " ")
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
        val allowHostsKotlin = if (allowHostsList.isEmpty()) {
            "setOf(\"appassets.androidplatform.net\")"
        } else {
            "setOf(" + (listOf("appassets.androidplatform.net") + allowHostsList).joinToString(", ") { "\"${escapeKotlin(it)}\"" } + ")"
        }

        val orientationCall = when (config.orientation.lowercase()) {
            "portrait" -> "requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT"
            "landscape" -> "requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE"
            else -> "// Screen orientation follows manifest/system sensor"
        }

        return """
package $pkg

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.View
import android.webkit.DownloadListener
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.webkit.WebViewAssetLoader

class MainActivity : ComponentActivity() {

    private lateinit var webView: WebView
    private lateinit var offlineOverlay: LinearLayout
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private val allowedHosts: Set<String> = $allowHostsKotlin

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        fileUploadCallback?.onReceiveValue(uris.toTypedArray())
        fileUploadCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        $orientationCall

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        val root = FrameLayout(this)
        webView = WebView(this)
        offlineOverlay = buildErrorView()

        with(webView.settings) {
            javaScriptEnabled = ${config.enableJs}
            domStorageEnabled = ${config.domStorage}
            allowFileAccess = false
            allowContentAccess = true
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase().orEmpty()
                val host = uri.host?.lowercase().orEmpty()
                if (scheme != "https") return true // Block insecure cleartext or file:// navigation
                if (host in allowedHosts) return false
                startActivity(Intent(Intent.ACTION_VIEW, uri))
                return true
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel() // Never bypass SSL certificate validation
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    offlineOverlay.visibility = View.VISIBLE
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = filePathCallback
                fileChooserLauncher.launch(fileChooserParams.acceptTypes.ifEmpty { arrayOf("*/*") })
                return true
            }
        }

        webView.setDownloadListener(DownloadListener { url, _, _, _, _ ->
            if (url.startsWith("https://")) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        })

        root.addView(webView)
        root.addView(offlineOverlay)
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        webView.loadUrl("https://appassets.androidplatform.net/assets/$cleanEntry")
    }

    private fun buildErrorView(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(48, 96, 48, 48)
            addView(TextView(context).apply { text = "${escapeKotlin(config.appName)} — Unable to load page" })
            addView(Button(context).apply {
                text = "Retry"
                setOnClickListener {
                    visibility = View.GONE
                    webView.reload()
                }
            })
        }
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }
}
        """.trimIndent()
    }

    fun generateWrapperManifestXml(config: BuildConfigSpec, permissions: List<String>): String {
        val pkg = config.packageId.ifBlank { "com.tkofficial.app" }
        val appName = config.appName.ifBlank { "TK App" }
        val screenOrientationAttr = when (config.orientation.lowercase()) {
            "portrait" -> """android:screenOrientation="portrait""""
            "landscape" -> """android:screenOrientation="landscape""""
            else -> """android:screenOrientation="unspecified""""
        }
        val permsBlock = permissions.joinToString("\n") { perm ->
            """    <uses-permission android:name="$perm" />"""
        }
        return buildString {
            appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
            appendLine("""<manifest xmlns:android="http://schemas.android.com/apk/res/android"""")
            appendLine("""    package="$pkg"""")
            appendLine("""    android:versionCode="${config.versionCode}"""")
            appendLine("""    android:versionName="${config.versionName}">""")
            appendLine("""    <uses-sdk android:minSdkVersion="${config.minSdk}" android:targetSdkVersion="${config.targetSdk}" />""")
            if (permsBlock.isNotBlank()) appendLine(permsBlock)
            appendLine("""    <application""")
            appendLine("""        android:label="${escapeXml(appName)}"""")
            appendLine("""        android:allowBackup="false"""")
            appendLine("""        android:usesCleartextTraffic="false">""")
            appendLine("""        <activity""")
            appendLine("""            android:name=".MainActivity"""")
            appendLine("""            android:exported="true"""")
            appendLine("""            $screenOrientationAttr>""")
            appendLine("""            <intent-filter>""")
            appendLine("""                <action android:name="android.intent.action.MAIN" />""")
            appendLine("""                <category android:name="android.intent.category.LAUNCHER" />""")
            appendLine("""            </intent-filter>""")
            appendLine("""        </activity>""")
            appendLine("""    </application>""")
            appendLine("""</manifest>""")
        }.trimEnd()
    }

    /**
     * Manifest tailored for direct on-device APK compilation:
     * references compiled resources.arsc entries (@0x7f020000 app_name, @0x7f010000 ic_launcher)
     * and binds the precompiled WebWrapperActivity in classes.dex across any custom packageId.
     */
    fun generateApkManifestXml(config: BuildConfigSpec, permissions: List<String>): String {
        val pkg = config.packageId.ifBlank { "com.tkofficial.app" }
        val screenOrientationAttr = when (config.orientation.lowercase()) {
            "portrait" -> """android:screenOrientation="portrait""""
            "landscape" -> """android:screenOrientation="landscape""""
            else -> """android:screenOrientation="unspecified""""
        }
        val permsBlock = permissions.distinct().sorted().joinToString("\n") { perm ->
            """    <uses-permission android:name="${escapeXml(perm)}" />"""
        }
        return buildString {
            appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
            appendLine("""<manifest xmlns:android="http://schemas.android.com/apk/res/android"""")
            appendLine("""    package="${escapeXml(pkg)}"""")
            appendLine("""    android:versionCode="${config.versionCode.coerceAtLeast(1)}"""")
            appendLine("""    android:versionName="${escapeXml(config.versionName.ifBlank { "1.0.0" })}">""")
            appendLine("""    <uses-sdk android:minSdkVersion="${config.minSdk.coerceIn(21, 36)}" android:targetSdkVersion="${config.targetSdk.coerceIn(24, 36)}" />""")
            if (permsBlock.isNotBlank()) appendLine(permsBlock)
            appendLine("""    <application""")
            appendLine("""        android:label="@0x7f020000"""")
            appendLine("""        android:icon="@0x7f010000"""")
            appendLine("""        android:theme="@0x01030129"""")
            appendLine("""        android:allowBackup="false"""")
            appendLine("""        android:usesCleartextTraffic="false">""")
            appendLine("""        <activity""")
            appendLine("""            android:name="com.tkofficial.webwrapper.WebWrapperActivity"""")
            appendLine("""            android:exported="true"""")
            appendLine("""            android:theme="@0x01030129"""")
            appendLine("""            android:configChanges="orientation|screenSize|keyboardHidden"""")
            appendLine("""            $screenOrientationAttr>""")
            appendLine("""            <intent-filter>""")
            appendLine("""                <action android:name="android.intent.action.MAIN" />""")
            appendLine("""                <category android:name="android.intent.category.LAUNCHER" />""")
            appendLine("""            </intent-filter>""")
            appendLine("""        </activity>""")
            appendLine("""    </application>""")
            appendLine("""</manifest>""")
        }.trimEnd()
    }

    fun generateWrapperConfigJson(
        config: BuildConfigSpec,
        permissions: List<String>,
        entryFile: String = "index.html"
    ): String {
        val allowlist = config.allowlistDomains.split(",", ";", " ")
            .map { it.trim() }.filter { it.isNotBlank() }
        val cleanEntry = entryFile.removePrefix("./").ifBlank { "index.html" }
        return """
{
  "appName": "${escapeJson(config.appName)}",
  "packageId": "${escapeJson(config.packageId)}",
  "entryFile": "${escapeJson(cleanEntry)}",
  "versionName": "${escapeJson(config.versionName)}",
  "versionCode": ${config.versionCode},
  "minSdk": ${config.minSdk},
  "targetSdk": ${config.targetSdk},
  "orientation": "${escapeJson(config.orientation)}",
  "splashTitle": "${escapeJson(config.splashTitle)}",
  "statusBarDarkText": ${config.statusBarDarkText},
  "webView": {
    "javaScriptEnabled": ${config.enableJs},
    "domStorageEnabled": ${config.domStorage},
    "mixedContentAllowed": false,
    "allowFileAccess": false,
    "allowUniversalAccessFromFileURLs": false,
    "allowInsecureSslBypass": false,
    "allowlistDomains": [${allowlist.joinToString(", ") { "\"${escapeJson(it)}\"" }}]
  },
  "permissions": [${permissions.joinToString(", ") { "\"${escapeJson(it)}\"" }}]
}
        """.trimIndent()
    }

    private fun escapeKotlin(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
    private fun escapeXml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun escapeJson(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
