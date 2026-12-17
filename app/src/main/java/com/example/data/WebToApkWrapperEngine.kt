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

    fun resolveHtmlEntryFile(
        projectDir: File,
        preferredEntry: String = "index.html",
        projectType: ProjectType? = null
    ): File? {
        if (projectType == ProjectType.NEXT_JS) {
            val nextStaticExports = listOf(
                File(projectDir, "out/index.html"),
                File(projectDir, "dist/index.html"),
                File(projectDir, "build/index.html"),
                File(projectDir, "www/index.html")
            )
            return nextStaticExports.firstOrNull { it.isFile }
        }
        if (projectType == ProjectType.PYTHON) {
            val pref = preferredEntry.trim()
            if (pref.endsWith(".html", true) || pref.endsWith(".htm", true)) {
                val f = File(projectDir, pref)
                if (f.isFile) return f
            }
            return null
        }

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
        val rawWap = config.wapUrl.trim()
        val cleanWapUrl = rawWap.takeIf { it.startsWith("https://", ignoreCase = true) && it.length > "https://".length }
        val wapHost = cleanWapUrl?.let { url ->
            runCatching { java.net.URI(url).host?.lowercase()?.takeIf { h -> h.isNotBlank() } }.getOrNull()
        }
        val effectiveConfig = if (!wapHost.isNullOrBlank()) {
            val mergedDomains = (config.allowlistDomains.split(",", ";", " ").map { it.trim() }.filter { it.isNotBlank() } + wapHost)
                .distinct().joinToString(",")
            config.copy(allowlistDomains = mergedDomains)
        } else config

        val resolvedEntry = resolveHtmlEntryFile(projectDir, project.entryFile, project.type)
        val hasPrebuiltHtml = resolvedEntry != null
        var synthesizedEntry: Pair<String, String>? = null

        val entryRel: String
        val htmlText: String
        val entryDir: File

        if (cleanWapUrl != null) {
            entryRel = "tk_wap_bridge.html"
            entryDir = projectDir
            htmlText = buildWapRedirectHtml(
                appName = effectiveConfig.appName.ifBlank { project.name },
                wapUrl = cleanWapUrl
            )
            synthesizedEntry = entryRel to htmlText
        } else if (hasPrebuiltHtml) {
            val ef = resolvedEntry!!
            entryDir = ef.parentFile ?: projectDir
            entryRel = runCatching { ef.relativeTo(projectDir).path.replace(File.separatorChar, '/') }
                .getOrDefault(project.entryFile.ifBlank { "index.html" })
            htmlText = runCatching { ef.readText() }.getOrDefault("")
        } else if (project.type == ProjectType.NEXT_JS || MultiLanguageLiveRuntime.resolveNextJsOrReactEntry(projectDir) != null) {
            val nextRes = MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(
                projectDir = projectDir,
                appTitle = effectiveConfig.appName.ifBlank { project.name }
            )
            entryRel = "tk_next_index.html"
            htmlText = nextRes.generatedHtml ?: ""
            entryDir = projectDir
            synthesizedEntry = entryRel to htmlText
        } else if (project.type == ProjectType.PYTHON) {
            val pyFile = File(projectDir, project.entryFile).takeIf { it.isFile && it.extension.equals("py", true) }
                ?: projectDir.walkTopDown()
                    .onEnter { d -> d.name !in setOf(".git", ".tkstudio_git", "builds", "__pycache__", ".venv", "venv") }
                    .firstOrNull { it.isFile && it.extension.equals("py", true) }
            val pySource = pyFile?.let { runCatching { it.readText() }.getOrDefault("") }.orEmpty()
            val pyRes = MultiLanguageLiveRuntime.executePython(pySource)
            val safeTitle = escapeXml(effectiveConfig.appName.ifBlank { project.name })
            val scriptName = escapeXml(pyFile?.name ?: "main.py")
            val escapedErr = escapeXml(pyRes.diagnostics.joinToString("\n") { "Line ${it.line}: ${it.message}" })
            val encodedPySource = pySource
                .replace("\\", "\\\\")
                .replace("`", "\\`")
                .replace("\${", "\\\${")
                .replace("</script>", "<\\/script>")
            entryRel = "tk_python_index.html"
            htmlText = buildInteractivePythonRuntimeHtml(
                safeTitle = safeTitle,
                scriptName = scriptName,
                escapedInitialOut = escapeXml(pyRes.outputLines.joinToString("\n")),
                escapedErr = escapedErr,
                escapedJsTemplatePy = encodedPySource
            )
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
        if (cleanWapUrl != null) {
            suggestedPerms.add("android.permission.INTERNET")
            suggestedPerms.add("android.permission.ACCESS_NETWORK_STATE")
        }

        if (cleanWapUrl == null) {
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
        } else {
            assetRefs.add(cleanWapUrl)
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

        val customPerms = effectiveConfig.customPermissions.map { it.trim() }.filter { it.isNotBlank() }
        val effectivePermissions = ((approvedPermissions.ifEmpty { suggestedPerms.toList() }) + customPerms)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
        val generatedKotlin = generateWrapperMainActivityKotlin(effectiveConfig, entryRel)
        val generatedManifest = generateWrapperManifestXml(effectiveConfig, effectivePermissions)
        val configJson = generateWrapperConfigJson(effectiveConfig, effectivePermissions, entryRel)

        val limitations = detectWebFrameworkLimitations(projectDir, allWebText).toMutableList()
        if (rawWap.isNotBlank() && cleanWapUrl == null) {
            limitations.add(0, "Live Web URL (wapUrl) must use https:// for Android security compliance.")
        } else if (cleanWapUrl != null) {
            limitations.add(0, "Live Web-to-APK URL configured: $cleanWapUrl (HTTPS verified)")
        }
        val securityDefaults = listOf(
            "HTTPS-only navigation enforced; MIXED_CONTENT_NEVER_ALLOW set",
            "onReceivedSslError strictly calls handler.cancel() (unsafe proceed disabled)",
            "allowFileAccess = false, allowFileAccessFromFileURLs = false, allowUniversalAccessFromFileURLs = false",
            "Local & root-relative assets served via WebViewAssetLoader (https://appassets.androidplatform.net/assets/)",
            "No unrestricted @JavascriptInterface bridge generated",
            if (effectiveConfig.allowlistDomains.isBlank()) {
                "Allowlist locked to local appassets origin only"
            } else {
                "External navigation restricted to allowlisted hosts: ${effectiveConfig.allowlistDomains}"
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
            suggestedPermissions = effectivePermissions,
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
        val cleanWapUrl = config.wapUrl.trim().takeIf { it.startsWith("https://", ignoreCase = true) }
        val wapHost = cleanWapUrl?.let { runCatching { java.net.URI(it).host?.lowercase() }.getOrNull() }
        val allowHostsList = (config.allowlistDomains
            .split(",", ";", " ")
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() } + listOfNotNull(wapHost)).distinct()
        val allowHostsKotlin = if (allowHostsList.isEmpty()) {
            "setOf(\"appassets.androidplatform.net\")"
        } else {
            "setOf(" + (listOf("appassets.androidplatform.net") + allowHostsList).distinct().joinToString(", ") { "\"${escapeKotlin(it)}\"" } + ")"
        }

        val orientationCall = when (config.orientation.lowercase()) {
            "portrait" -> "requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT"
            "landscape" -> "requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE"
            else -> "// Screen orientation follows manifest/system sensor"
        }

        val startUrlLiteral = cleanWapUrl?.let { "\"${escapeKotlin(it)}\"" }
            ?: "\"https://appassets.androidplatform.net/assets/${escapeKotlin(cleanEntry)}\""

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

        webView.loadUrl($startUrlLiteral)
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
        val mergedPermissions = (permissions + config.customPermissions)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
        val permsBlock = mergedPermissions.joinToString("\n") { perm ->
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
        val cleanWapUrl = config.wapUrl.trim().takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()
        val wapHost = cleanWapUrl.takeIf { it.isNotBlank() }?.let {
            runCatching { java.net.URI(it).host?.lowercase() }.getOrNull()
        }
        val allowlist = (config.allowlistDomains.split(",", ";", " ")
            .map { it.trim() }.filter { it.isNotBlank() } + listOfNotNull(wapHost)).distinct()
        val mergedPerms = (permissions + config.customPermissions)
            .map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted()
        val cleanEntry = entryFile.removePrefix("./").ifBlank { "index.html" }
        return """
{
  "appName": "${escapeJson(config.appName)}",
  "packageId": "${escapeJson(config.packageId)}",
  "entryFile": "${escapeJson(cleanEntry)}",
  "wapUrl": "${escapeJson(cleanWapUrl)}",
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
  "permissions": [${mergedPerms.joinToString(", ") { "\"${escapeJson(it)}\"" }}]
}
        """.trimIndent()
    }

    private fun buildWapRedirectHtml(appName: String, wapUrl: String): String {
        val safeTitle = escapeXml(appName)
        val safeUrl = escapeXml(wapUrl)
        val jsUrl = escapeJson(wapUrl)
        return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <meta http-equiv="refresh" content="0;url=$safeUrl" />
  <title>$safeTitle</title>
  <style>
    body { margin: 0; background: #07131d; color: #eaf4ff; font-family: system-ui, sans-serif; display: flex; min-height: 100vh; align-items: center; justify-content: center; padding: 20px; }
    .box { max-width: 420px; text-align: center; background: #0f1c2e; border: 1px solid rgba(56,189,248,0.35); border-radius: 18px; padding: 24px; }
    a.btn { display: inline-block; margin-top: 14px; padding: 12px 20px; border-radius: 12px; background: #0284c7; color: #fff; text-decoration: none; font-weight: 600; }
  </style>
</head>
<body>
  <div class="box">
    <h2>$safeTitle</h2>
    <p>Opening live HTTPS app...</p>
    <a class="btn" href="$safeUrl">Open App</a>
  </div>
  <script>window.location.replace("$jsUrl");</script>
</body>
</html>
        """.trimIndent()
    }

    private fun buildInteractivePythonRuntimeHtml(
        safeTitle: String,
        scriptName: String,
        escapedInitialOut: String,
        escapedErr: String,
        escapedJsTemplatePy: String
    ): String = """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, minimum-scale=1.0, maximum-scale=1.0, user-scalable=no" />
  <title>$safeTitle</title>
  <style>
    * { box-sizing: border-box; }
    html, body { touch-action: pan-x pan-y; -webkit-text-size-adjust: 100%; overscroll-behavior: none; }
    body { margin: 0; background: #07131d; color: #eaf4ff; font-family: system-ui, -apple-system, sans-serif; padding: 14px; }
    .card { background: #0f1c2e; border: 1px solid rgba(56,189,248,0.28); border-radius: 18px; padding: 16px; box-shadow: 0 12px 28px rgba(0,0,0,0.35); }
    .hdr { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 10px; }
    h2 { margin: 0; color: #38bdf8; font-size: 19px; }
    .pill { background: rgba(56,189,248,0.16); border: 1px solid rgba(56,189,248,0.4); color: #7dd3fc; font-size: 11px; font-weight: 700; padding: 4px 10px; border-radius: 999px; white-space: nowrap; }
    .sub { color: #94a3b8; font-size: 12px; margin-bottom: 10px; font-family: monospace; }
    .toolbar { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 10px; }
    button { background: #0284c7; color: #fff; border: 1px solid rgba(56,189,248,0.45); border-radius: 10px; padding: 9px 14px; font-weight: 600; font-size: 13px; cursor: pointer; min-height: 42px; }
    button.sec { background: #1e293b; border-color: rgba(148,163,184,0.3); color: #e2e8f0; }
    pre { background: #050b12; border: 1px solid rgba(56,189,248,0.18); padding: 12px; border-radius: 12px; white-space: pre-wrap; word-break: break-word; font-family: monospace; font-size: 13px; color: #3be7a7; margin: 0 0 10px 0; min-height: 96px; }
    .err { color: #fca5a5; border-color: rgba(239,68,68,0.45); background: rgba(127,29,29,0.22); min-height: auto; }
    .input-box { display: none; background: #0b1625; border: 1px solid rgba(56,189,248,0.45); border-radius: 12px; padding: 10px; margin-bottom: 10px; }
    .input-box label { display: block; font-size: 12px; color: #7dd3fc; margin-bottom: 6px; font-family: monospace; }
    .input-row { display: flex; gap: 8px; }
    .input-row input { flex: 1; background: #050b12; color: #f8fafc; border: 1px solid rgba(148,163,184,0.35); border-radius: 9px; padding: 9px 11px; font-size: 14px; }
    textarea { width: 100%; min-height: 170px; background: #050b12; color: #e2e8f0; border: 1px solid rgba(148,163,184,0.28); border-radius: 12px; padding: 10px; font-family: monospace; font-size: 12px; margin-top: 8px; display: none; }
  </style>
</head>
<body>
  <div class="card">
    <div class="hdr">
      <h2>$safeTitle</h2>
      <span class="pill">Live Python</span>
    </div>
    <div class="sub">$scriptName</div>
    <div class="toolbar">
      <button id="btn-run">Run</button>
      <button id="btn-clear" class="sec">Clear</button>
      <button id="btn-edit" class="sec">Edit Code</button>
    </div>
    <div id="py-input-panel" class="input-box">
      <label id="py-prompt-lbl">input():</label>
      <div class="input-row">
        <input id="py-input-field" type="text" placeholder="Enter value..." />
        <button id="btn-submit-input">Submit</button>
      </div>
    </div>
    <pre id="py-out">${escapedInitialOut.ifBlank { "(Ready)" }}</pre>
    <pre id="py-err" class="err" style="${if (escapedErr.isBlank()) "display:none" else ""}">$escapedErr</pre>
    <textarea id="py-code"></textarea>
  </div>
  <script>
  (function() {
    var defaultSource = `$escapedJsTemplatePy`;
    var codeEl = document.getElementById('py-code');
    var outEl = document.getElementById('py-out');
    var errEl = document.getElementById('py-err');
    var inputPanel = document.getElementById('py-input-panel');
    var promptLbl = document.getElementById('py-prompt-lbl');
    var inputField = document.getElementById('py-input-field');
    codeEl.value = defaultSource;
    var inputAnswers = [];

    function stripComment(raw) {
      var s = false, d = false, esc = false;
      for (var i = 0; i < raw.length; i++) {
        var c = raw[i];
        if (esc) { esc = false; continue; }
        if (c === '\\') { esc = true; continue; }
        if (c === "'" && !d) s = !s;
        else if (c === '"' && !s) d = !d;
        else if (c === '#' && !s && !d) return raw.slice(0, i);
      }
      return raw;
    }

    function splitTop(expr, sep) {
      var p = 0, b = 0, c = 0, q = null, esc = false;
      for (var i = 0; i <= expr.length - sep.length; i++) {
        var ch = expr[i];
        if (esc) { esc = false; continue; }
        if (ch === '\\') { esc = true; continue; }
        if (q) { if (ch === q) q = null; continue; }
        if (ch === '"' || ch === "'") { q = ch; continue; }
        if (ch === '(') p++; else if (ch === ')') p--;
        else if (ch === '[') b++; else if (ch === ']') b--;
        else if (ch === '{') c++; else if (ch === '}') c--;
        if (p === 0 && b === 0 && c === 0 && expr.slice(i, i + sep.length) === sep) {
          return [expr.slice(0, i), expr.slice(i + sep.length)];
        }
      }
      return null;
    }

    function splitArgs(raw) {
      var res = [], cur = '', p = 0, b = 0, c = 0, q = null, esc = false;
      for (var i = 0; i < raw.length; i++) {
        var ch = raw[i];
        if (esc) { cur += ch; esc = false; continue; }
        if (ch === '\\') { cur += ch; esc = true; continue; }
        if (q) { cur += ch; if (ch === q) q = null; continue; }
        if (ch === '"' || ch === "'") { q = ch; cur += ch; continue; }
        if (ch === '(') p++; else if (ch === ')') p--;
        else if (ch === '[') b++; else if (ch === ']') b--;
        else if (ch === '{') c++; else if (ch === '}') c--;
        if (ch === ',' && p === 0 && b === 0 && c === 0) {
          if (cur.trim()) res.push(cur.trim());
          cur = '';
        } else cur += ch;
      }
      if (cur.trim()) res.push(cur.trim());
      return res;
    }

    function pyStr(v) {
      if (v === null || v === undefined) return 'None';
      if (typeof v === 'boolean') return v ? 'True' : 'False';
      if (Array.isArray(v)) return '[' + v.map(function(x){ return typeof x === 'string' ? "'" + x + "'" : pyStr(x); }).join(', ') + ']';
      return String(v);
    }

    function executePythonJs(src, answers) {
      var out = [];
      var fns = {};
      var env = {};
      var inputCursor = 0;
      var lines = [];
      src.split(/\r?\n/).forEach(function(raw, idx) {
        var sc = stripComment(raw);
        if (!sc.trim()) return;
        var indent = sc.search(/\S/);
        lines.push({ indent: indent < 0 ? 0 : indent, stmt: sc.trim(), line: idx + 1 });
      });

      var budget = 8000;
      function ReturnErr(val) { this.val = val; }
      function NeedInput(prompt) { this.prompt = prompt; }

      function evalExpr(raw, scope) {
        var e = raw.trim();
        if (!e) return null;
        if (e.length >= 2 && (e[0] === 'f' || e[0] === 'F') && (e[1] === '"' || e[1] === "'")) {
          var q = e[1];
          if (e[e.length - 1] === q) {
            var body = e.slice(2, -1);
            return body.replace(/\{([^}]+)\}/g, function(_, inner) {
              return pyStr(evalExpr(inner, scope));
            });
          }
        }
        if ((e[0] === '"' && e[e.length - 1] === '"') || (e[0] === "'" && e[e.length - 1] === "'")) {
          return e.slice(1, -1);
        }
        if (e === 'True') return true;
        if (e === 'False') return false;
        if (e === 'None') return null;
        if (/^-?\d+(\.\d+)?$/.test(e)) return Number(e);
        if (e[0] === '[' && e[e.length - 1] === ']') {
          return splitArgs(e.slice(1, -1)).map(function(it) { return evalExpr(it, scope); });
        }

        var tern = splitTop(e, ' if ');
        if (tern) {
          var el = splitTop(tern[1], ' else ');
          if (el) return evalExpr(el[0], scope) ? evalExpr(tern[0], scope) : evalExpr(el[1], scope);
        }
        var orP = splitTop(e, ' or ');
        if (orP) return evalExpr(orP[0], scope) || evalExpr(orP[1], scope);
        var andP = splitTop(e, ' and ');
        if (andP) return evalExpr(andP[0], scope) && evalExpr(andP[1], scope);
        if (e.indexOf('not ') === 0) return !evalExpr(e.slice(4), scope);

        var ops = ['==', '!=', '<=', '>=', '<', '>'];
        for (var oi = 0; oi < ops.length; oi++) {
          var op = ops[oi], sp = splitTop(e, op);
          if (sp) {
            var lv = evalExpr(sp[0], scope), rv = evalExpr(sp[1], scope);
            if (op === '==') return lv == rv;
            if (op === '!=') return lv != rv;
            if (op === '<=') return lv <= rv;
            if (op === '>=') return lv >= rv;
            if (op === '<') return lv < rv;
            return lv > rv;
          }
        }
        var plus = splitTop(e, '+');
        if (plus && plus[0].trim()) return evalExpr(plus[0], scope) + evalExpr(plus[1], scope);
        var minus = splitTop(e, '-');
        if (minus && minus[0].trim()) return evalExpr(minus[0], scope) - evalExpr(minus[1], scope);
        var fl = splitTop(e, '//');
        if (fl) return Math.floor(evalExpr(fl[0], scope) / evalExpr(fl[1], scope));
        var dv = splitTop(e, '/');
        if (dv) return evalExpr(dv[0], scope) / evalExpr(dv[1], scope);
        var ml = splitTop(e, '*');
        if (ml) return evalExpr(ml[0], scope) * evalExpr(ml[1], scope);
        var md = splitTop(e, '%');
        if (md) return evalExpr(md[0], scope) % evalExpr(md[1], scope);

        var callM = e.match(/^([A-Za-z_][A-Za-z0-9_]*)\s*\(([\s\S]*)\)$/);
        if (callM) {
          var fn = callM[1], args = splitArgs(callM[2]).map(function(a) { return evalExpr(a, scope); });
          if (fn === 'print') { out.push(args.map(pyStr).join(' ')); return null; }
          if (fn === 'input') {
            var pTxt = args.length ? pyStr(args[0]) : 'Enter value:';
            if (inputCursor < answers.length) {
              var ans = answers[inputCursor++];
              out.push(pTxt + ' ' + ans);
              return ans;
            }
            throw new NeedInput(pTxt);
          }
          if (fn === 'len') return (args[0] && args[0].length) || 0;
          if (fn === 'int') return parseInt(args[0], 10) || 0;
          if (fn === 'float') return parseFloat(args[0]) || 0;
          if (fn === 'str') return pyStr(args[0]);
          if (fn === 'abs') return Math.abs(args[0]);
          if (fn === 'round') return Math.round(args[0]);
          if (fn === 'min') return Math.min.apply(null, args);
          if (fn === 'max') return Math.max.apply(null, args);
          if (fn === 'sum') return (args[0] || []).reduce(function(a,b){return a+b;}, 0);
          if (fn === 'range') {
            var start = args.length > 1 ? Number(args[0]) : 0;
            var stop = Number(args.length > 1 ? args[1] : args[0]);
            var step = args.length > 2 ? Number(args[2]) : 1;
            var arr = [];
            for (var k = start; step > 0 ? k < stop : k > stop; k += step) arr.push(k);
            return arr;
          }
          if (fns[fn]) {
            var fdef = fns[fn], local = Object.assign({}, scope);
            fdef.params.forEach(function(pn, pi) { local[pn] = args[pi]; });
            try { runBlock(fdef.body, local); } catch (sig) { if (sig instanceof ReturnErr) return sig.val; throw sig; }
            return null;
          }
        }
        if (/^[A-Za-z_][A-Za-z0-9_]*$/.test(e) && (e in scope)) return scope[e];
        return null;
      }

      function runBlock(blk, scope) {
        var i = 0;
        while (i < blk.length) {
          if (--budget <= 0) throw new Error('Execution limit reached');
          var cur = blk[i], st = cur.stmt;
          function collect(from) {
            var ch = [], j = from;
            if (j < blk.length && blk[j].indent > cur.indent) {
              var bi = blk[j].indent;
              while (j < blk.length && blk[j].indent >= bi) ch.push(blk[j++]);
            }
            return [ch, j];
          }
          if (st.indexOf('def ') === 0) {
            var dm = st.match(/^def\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(([^)]*)\)\s*:$/);
            var cRes = collect(i + 1);
            if (dm) fns[dm[1]] = { params: dm[2].split(',').map(function(s){return s.trim();}).filter(Boolean), body: cRes[0] };
            i = cRes[1];
          } else if (st.indexOf('return') === 0) {
            var rExpr = st.slice(6).trim();
            throw new ReturnErr(rExpr ? evalExpr(rExpr, scope) : null);
          } else if (st.indexOf('if ') === 0) {
            var branches = [];
            var firstBody = collect(i + 1);
            branches.push([st.slice(3, -1).trim(), firstBody[0]]);
            var curIdx = firstBody[1];
            while (curIdx < blk.length && blk[curIdx].indent === cur.indent) {
              var ns = blk[curIdx].stmt;
              if (ns.indexOf('elif ') === 0) {
                var eb = collect(curIdx + 1);
                branches.push([ns.slice(5, -1).trim(), eb[0]]);
                curIdx = eb[1];
              } else if (ns === 'else:') {
                var elb = collect(curIdx + 1);
                branches.push([null, elb[0]]);
                curIdx = elb[1];
                break;
              } else break;
            }
            for (var bi2 = 0; bi2 < branches.length; bi2++) {
              if (branches[bi2][0] === null || evalExpr(branches[bi2][0], scope)) {
                runBlock(branches[bi2][1], scope);
                break;
              }
            }
            i = curIdx;
          } else if (st.indexOf('for ') === 0) {
            var fm = st.match(/^for\s+([A-Za-z_][A-Za-z0-9_]*)\s+in\s+([\s\S]+):$/);
            var fb = collect(i + 1);
            if (fm) {
              var iter = evalExpr(fm[2], scope) || [];
              for (var xi = 0; xi < iter.length; xi++) {
                scope[fm[1]] = iter[xi];
                runBlock(fb[0], scope);
              }
            }
            i = fb[1];
          } else if (st.indexOf('while ') === 0) {
            var wc = st.slice(6, -1).trim();
            var wb = collect(i + 1);
            while (evalExpr(wc, scope)) {
              if (--budget <= 0) throw new Error('While loop limit reached');
              runBlock(wb[0], scope);
            }
            i = wb[1];
          } else if (st.indexOf('import ') === 0 || st.indexOf('from ') === 0 || st === 'pass') {
            i++;
          } else {
            var aug = st.match(/^([A-Za-z_][A-Za-z0-9_]*)\s*(\+=|-=|\*=|\/=)\s*([\s\S]+)$/);
            if (aug) {
              var rv = evalExpr(aug[3], scope), lv = scope[aug[1]] || 0;
              scope[aug[1]] = aug[2] === '+=' ? lv + rv : aug[2] === '-=' ? lv - rv : aug[2] === '*=' ? lv * rv : lv / rv;
            } else {
              var eq = splitTop(st, '=');
              if (eq && /^[A-Za-z_][A-Za-z0-9_]*$/.test(eq[0].trim()) && eq[1][0] !== '=') {
                scope[eq[0].trim()] = evalExpr(eq[1], scope);
              } else {
                var app = st.match(/^([A-Za-z_][A-Za-z0-9_]*)\.append\s*\(([\s\S]+)\)$/);
                if (app && Array.isArray(scope[app[1]])) scope[app[1]].push(evalExpr(app[2], scope));
                else evalExpr(st, scope);
              }
            }
            i++;
          }
        }
      }

      try {
        runBlock(lines, env);
        return { ok: true, lines: out, needInput: null, error: '' };
      } catch (e) {
        if (e instanceof NeedInput) return { ok: true, lines: out, needInput: e.prompt, error: '' };
        return { ok: false, lines: out, needInput: null, error: String(e && e.message ? e.message : e) };
      }
    }

    function runCurrent() {
      var res = executePythonJs(codeEl.value, inputAnswers);
      outEl.textContent = res.lines.length ? res.lines.join('\n') : '(No stdout output)';
      if (res.needInput) {
        promptLbl.textContent = res.needInput;
        inputPanel.style.display = 'block';
        inputField.value = '';
        inputField.focus();
      } else {
        inputPanel.style.display = 'none';
      }
      if (res.error) {
        errEl.style.display = 'block';
        errEl.textContent = res.error;
      } else {
        errEl.style.display = 'none';
      }
    }

    document.getElementById('btn-run').addEventListener('click', function() {
      inputAnswers = [];
      runCurrent();
    });
    document.getElementById('btn-clear').addEventListener('click', function() {
      inputAnswers = [];
      outEl.textContent = '(Cleared)';
      errEl.style.display = 'none';
      inputPanel.style.display = 'none';
    });
    document.getElementById('btn-edit').addEventListener('click', function() {
      codeEl.style.display = codeEl.style.display === 'block' ? 'none' : 'block';
    });
    document.getElementById('btn-submit-input').addEventListener('click', function() {
      inputAnswers.push(inputField.value);
      runCurrent();
    });
    inputField.addEventListener('keydown', function(ev) {
      if (ev.key === 'Enter') {
        inputAnswers.push(inputField.value);
        runCurrent();
      }
    });

    runCurrent();
  })();
  </script>
</body>
</html>
    """.trimIndent()

    private fun escapeKotlin(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
    private fun escapeXml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun escapeJson(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
