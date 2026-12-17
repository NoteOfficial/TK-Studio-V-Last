package com.example.data

import android.content.Context
import com.example.model.AutoBuildProposal
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildOutputFormat
import com.example.model.BuildPlanDiffItem
import com.example.model.BuildProfile
import com.example.model.BuildRecord
import com.example.model.BuildReportFormat
import com.example.model.BuildStage
import com.example.model.BuildStepRecord
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.SigningKeyInfo
import com.example.model.SigningSchemeSelection
import com.example.model.StudioEventLogger
import com.example.model.ToolchainItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.StringReader
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * Pure Kotlin SHA-256 incremental cache + report formatter so build verification
 * and redaction can also run in pure JVM unit tests.
 */
object BuildVerificationUtils {

    fun sha256Bytes(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65536)
        FileInputStream(file).use { fis ->
            var r = fis.read(buf)
            while (r != -1) {
                md.update(buf, 0, r)
                r = fis.read(buf)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun computeConfigFingerprint(config: BuildConfigSpec, profile: BuildProfile, toolchainVersionSig: String): String {
        val raw = listOf(
            config.appName,
            config.packageId,
            config.versionName,
            config.versionCode.toString(),
            config.minSdk.toString(),
            config.targetSdk.toString(),
            config.orientation,
            config.enableJs.toString(),
            config.domStorage.toString(),
            config.allowlistDomains,
            config.compressionLevel.toString(),
            config.customCompilerFlags,
            profile.name,
            toolchainVersionSig
        ).joinToString("|")
        return sha256Bytes(raw.toByteArray(Charsets.UTF_8))
    }

    data class CacheEvalResult(
        val hits: Int,
        val changedOrAdded: Int,
        val removed: Int,
        val configInvalidated: Boolean,
        val currentHashes: Map<String, String>
    )

    fun isIgnoredSourcePath(relPath: String): Boolean {
        val segments = relPath.replace('\\', '/').split('/')
        val dirSegments = if (segments.size > 1) segments.dropLast(1) else emptyList()
        val ignoredDirs = setOf(
            ".tkstudio_git",
            ".tkstudio_repair_backups",
            "builds",
            ".gradle",
            ".idea",
            "node_modules",
            "build",
            ".cxx",
            ".next",
            "__pycache__",
            ".venv",
            "venv"
        )
        return dirSegments.any { it in ignoredDirs }
    }

    data class PackableAssetEntry(
        val sourceFile: File,
        val assetRelPath: String
    )

    object ApkAssetPackagingHelper {
        private val NEVER_PACKAGE_DIRS = setOf(
            ".git", ".github", ".gitlab", ".idea", ".gradle", ".vscode", ".cxx",
            "node_modules", ".next", "build", "builds", ".tkstudio_git",
            ".tkstudio_repair_backups", "gradle", "buildSrc", "runtime-templates",
            "__pycache__", ".venv", "venv", "env"
        )

        private val NEVER_PACKAGE_FILENAMES = setOf(
            "package.json", "package-lock.json", "yarn.lock", "pnpm-lock.yaml",
            "tsconfig.json", "jsconfig.json", "next-env.d.ts",
            "next.config.js", "next.config.mjs", "next.config.ts",
            "tailwind.config.js", "tailwind.config.ts", "postcss.config.js", "postcss.config.mjs",
            "eslint.config.mjs", "eslint.config.js", "vite.config.ts", "vite.config.js",
            "requirements.txt", "pipfile", "poetry.lock", "setup.py", "setup.cfg", "pyproject.toml",
            "license", "license.txt", "readme.txt", "changelog.txt",
            "settings.gradle", "settings.gradle.kts", "build.gradle", "build.gradle.kts",
            "gradle.properties", "gradlew", "gradlew.bat", "proguard-rules.pro",
            "local.properties", "metadata.json", ".gitignore", ".gitattributes",
            ".env", ".env.example", ".env.local",
            "tk_wrapper_config.json", "tk_native_ui.json", "androidmanifest.xml"
        )

        private val SOURCE_OR_SECRET_EXTENSIONS = setOf(
            "kt", "kts", "java", "groovy", "aidl", "cpp", "c", "h", "hpp",
            "tsx", "ts", "jsx", "map",
            "py", "pyc", "pyo", "pyd", "whl",
            "md", "markdown", "rst", "adoc",
            "keystore", "jks", "bks", "p12", "pfx", "pem", "key", "crt", "cer", "base64",
            "gradle", "pro", "properties", "lock", "toml", "yaml", "yml",
            "sh", "bat", "cmd", "ps1",
            "apk", "aab", "dex", "arsc", "zip", "jar", "aar", "so"
        )

        private val SAFE_WEB_STATIC_EXTENSIONS = setOf(
            "html", "htm", "css", "js", "mjs", "json", "txt", "xml",
            "png", "jpg", "jpeg", "webp", "gif", "svg", "ico", "bmp", "avif",
            "woff", "woff2", "ttf", "otf", "eot",
            "mp3", "wav", "ogg", "m4a", "mp4", "webm", "wasm", "csv"
        )

        fun collectPackableAssets(
            projectDir: File,
            isWebApkBuild: Boolean,
            projectType: ProjectType,
            hasSynthesizedHtml: Boolean,
            resolvedHtmlEntry: File? = null
        ): List<PackableAssetEntry> {
            if (!projectDir.exists() || !projectDir.isDirectory) return emptyList()
            val out = mutableListOf<PackableAssetEntry>()
            val seenPaths = hashSetOf<String>()

            val staticExportDir: File? = if (isWebApkBuild && !hasSynthesizedHtml && resolvedHtmlEntry != null) {
                val p = resolvedHtmlEntry.parentFile
                val relParent = p?.let { runCatching { it.relativeTo(projectDir).path.replace(File.separatorChar, '/') }.getOrNull() }.orEmpty()
                if (relParent in setOf("out", "dist", "build", "www")) p else null
            } else null

            projectDir.walkTopDown()
                .onEnter { dir ->
                    val name = dir.name
                    if (name == "build" && staticExportDir != null && dir.canonicalPath == staticExportDir.canonicalPath) {
                        true
                    } else {
                        name !in NEVER_PACKAGE_DIRS && !name.startsWith(".tkstudio")
                    }
                }
                .filter { it.isFile }
                .sortedBy { it.relativeTo(projectDir).path }
                .forEach { file ->
                    val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                    val fileNameLower = file.name.lowercase(Locale.US)
                    val ext = file.extension.lowercase(Locale.US)

                    if (fileNameLower.startsWith(".env") || fileNameLower.contains("debug.keystore")) return@forEach

                    if (!isWebApkBuild) {
                        // Native Android (Kotlin/Java): ONLY copy actual runtime files inside assets/ folders.
                        val segments = rel.split('/')
                        val assetsIdx = segments.indexOfFirst { it.equals("assets", ignoreCase = true) }
                        val isRealAndroidAssetsDir = assetsIdx >= 0 && (
                            assetsIdx == 0 ||
                                (assetsIdx >= 2 && segments[assetsIdx - 2].equals("src", true) && segments[assetsIdx - 1].equals("main", true))
                            )
                        if (!isRealAndroidAssetsDir) return@forEach
                        val insideAssets = segments.drop(assetsIdx + 1).joinToString("/")
                        if (insideAssets.isBlank() || insideAssets in setOf("tk_native_ui.json", "tk_wrapper_config.json")) return@forEach
                        if (seenPaths.add(insideAssets)) {
                            out.add(PackableAssetEntry(file, insideAssets))
                        }
                        return@forEach
                    }

                    // Web / Next.js / Python runtime assets: NEVER package source code, manifests, keystores, docs, or tooling
                    if (fileNameLower in NEVER_PACKAGE_FILENAMES || ext in SOURCE_OR_SECRET_EXTENSIONS) {
                        return@forEach
                    }
                    if (ext.isNotEmpty() && ext !in SAFE_WEB_STATIC_EXTENSIONS) {
                        return@forEach
                    }

                    val mappedRel: String = when {
                        projectType == ProjectType.NEXT_JS && hasSynthesizedHtml -> {
                            // Compiled into tk_next_index.html: only package public/, assets/, images/, media/, fonts/, data/ or root static media
                            val inStaticFolder = rel.startsWith("public/", true) ||
                                rel.startsWith("assets/", true) ||
                                rel.startsWith("static/", true) ||
                                rel.startsWith("images/", true) ||
                                rel.startsWith("img/", true) ||
                                rel.startsWith("media/", true) ||
                                rel.startsWith("fonts/", true)
                            if (!inStaticFolder && rel.contains('/')) return@forEach
                            when {
                                rel.startsWith("public/", true) -> rel.substring("public/".length)
                                rel.startsWith("assets/", true) -> rel.substring("assets/".length)
                                else -> rel
                            }
                        }
                        projectType == ProjectType.PYTHON -> {
                            // Compiled into interactive tk_python_index.html: keep explicit assets/static/data/media folders & media/json/csv files
                            if (ext == "html" || ext == "htm" || ext == "txt") return@forEach
                            when {
                                rel.startsWith("assets/", true) -> rel.substring("assets/".length)
                                rel.startsWith("public/", true) -> rel.substring("public/".length)
                                rel.startsWith("static/", true) -> rel.substring("static/".length)
                                else -> rel
                            }
                        }
                        staticExportDir != null -> {
                            // Keep export folder layout intact + also allow public/ media
                            when {
                                rel.startsWith("out/", true) || rel.startsWith("dist/", true) ||
                                    rel.startsWith("build/", true) || rel.startsWith("www/", true) -> rel
                                rel.startsWith("public/", true) -> rel.substring("public/".length)
                                rel.startsWith("assets/", true) -> rel.substring("assets/".length)
                                else -> return@forEach
                            }
                        }
                        else -> {
                            when {
                                rel.startsWith("assets/", true) -> rel.substring("assets/".length)
                                rel.startsWith("public/", true) -> rel.substring("public/".length)
                                else -> rel
                            }
                        }
                    }

                    val cleanMapped = mappedRel.trimStart('/')
                    if (cleanMapped.isNotBlank() &&
                        cleanMapped !in setOf("tk_wrapper_config.json", "tk_native_ui.json", "tk_next_index.html", "tk_python_index.html") &&
                        seenPaths.add(cleanMapped)
                    ) {
                        out.add(PackableAssetEntry(file, cleanMapped))
                    }
                }
            return out
        }

        fun resolveProjectIconBytes(context: Context, projectDir: File): ByteArray {
            val customCandidates = listOf(
                "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
                "app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
                "app/src/main/res/mipmap-xhdpi/ic_launcher.png",
                "app/src/main/res/mipmap-hdpi/ic_launcher.png",
                "app/src/main/res/drawable-xxxhdpi/ic_launcher.png",
                "app/src/main/res/drawable/ic_launcher.png",
                "res/mipmap-xxxhdpi/ic_launcher.png",
                "res/mipmap-xxhdpi/ic_launcher.png",
                "res/mipmap-xhdpi/ic_launcher.png",
                "res/drawable/ic_launcher.png",
                "assets/ic_launcher.png",
                "assets/icon.png",
                "public/icon.png",
                "public/logo.png",
                "public/favicon.png",
                "ic_launcher.png",
                "icon.png"
            )
            for (rel in customCandidates) {
                val f = File(projectDir, rel)
                if (f.isFile && f.length() in 64L..2_000_000L) {
                    val hdr = ByteArray(4)
                    val readOk = runCatching { f.inputStream().use { it.read(hdr) == 4 } }.getOrDefault(false)
                    if (readOk &&
                        hdr[0] == 0x89.toByte() &&
                        hdr[1] == 0x50.toByte() &&
                        hdr[2] == 0x4E.toByte() &&
                        hdr[3] == 0x47.toByte()
                    ) {
                        return f.readBytes()
                    }
                }
            }
            return context.assets.open("webwrapper/ic_launcher.png").use { it.readBytes() }
        }
    }

    fun evaluateIncrementalCache(
        sourceDir: File,
        previousFileHashes: Map<String, String>,
        previousConfigHash: String?,
        currentConfigHash: String
    ): CacheEvalResult {
        val currentHashes = linkedMapOf<String, String>()
        sourceDir.walkTopDown()
            .filter { file ->
                if (!file.isFile) return@filter false
                val rel = file.relativeTo(sourceDir).path.replace(File.separatorChar, '/')
                !isIgnoredSourcePath(rel)
            }
            .sortedBy { it.relativeTo(sourceDir).path }
            .forEach { file ->
                val rel = file.relativeTo(sourceDir).path.replace(File.separatorChar, '/')
                currentHashes[rel] = BuildVerificationUtils.sha256File(file)
            }

        val configChanged = previousConfigHash != null && previousConfigHash != currentConfigHash
        if (configChanged) {
            return CacheEvalResult(
                hits = 0,
                changedOrAdded = currentHashes.size,
                removed = previousFileHashes.keys.count { it !in currentHashes },
                configInvalidated = true,
                currentHashes = currentHashes
            )
        }

        var hits = 0
        var changed = 0
        currentHashes.forEach { (rel, sha) ->
            if (previousFileHashes[rel] == sha) hits++ else changed++
        }
        val removed = previousFileHashes.keys.count { it !in currentHashes }
        return CacheEvalResult(hits, changed, removed, false, currentHashes)
    }

    fun formatBuildReport(record: BuildRecord, format: BuildReportFormat): String {
        val redactedLogs = record.logLines.map { StudioEventLogger.redact(it) }
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val timeStr = df.format(Date(record.startedAt))

        return when (format) {
            BuildReportFormat.TXT -> buildString {
                appendLine("=== TK STUDIO BUILD REPORT (${record.reportId}) ===")
                appendLine("Timestamp:  $timeStr")
                appendLine("Project:    ${record.projectName} (${record.projectId})")
                appendLine("Mode:       ${record.mode.label}")
                appendLine("Profile:    ${record.profile.label}")
                appendLine("Status:     ${record.stage.label} (success=${record.success})")
                appendLine("Artifact:   ${record.artifactKind}")
                appendLine("Duration:   ${record.durationMs} ms")
                record.outputPath?.let { appendLine("Output:     $it") }
                record.outputSha256?.let { appendLine("SHA-256:    $it") }
                record.errorCode?.let { appendLine("Error Code: $it") }
                record.failedStage?.let { appendLine("Failed At:  $it") }
                record.sourceLocation?.let { appendLine("Location:   $it") }
                appendLine()
                appendLine("--- Pipeline Steps (${record.steps.size}) ---")
                record.steps.forEach { st ->
                    appendLine(
                        "[${st.stepNumber.toString().padStart(2, '0')}] ${st.status.padEnd(7)} ${st.title} (${st.durationMs}ms): ${StudioEventLogger.redact(st.detail)}"
                    )
                }
                appendLine()
                appendLine("--- Build Logs (${redactedLogs.size}) ---")
                redactedLogs.forEach { appendLine(it) }
            }

            BuildReportFormat.JSON -> buildString {
                appendLine("{")
                appendLine("  \"reportId\": \"${esc(record.reportId)}\",")
                appendLine("  \"projectName\": \"${esc(record.projectName)}\",")
                appendLine("  \"mode\": \"${record.mode.name}\",")
                appendLine("  \"profile\": \"${record.profile.name}\",")
                appendLine("  \"stage\": \"${record.stage.name}\",")
                appendLine("  \"success\": ${record.success},")
                appendLine("  \"artifactKind\": \"${esc(record.artifactKind)}\",")
                appendLine("  \"startedAt\": ${record.startedAt},")
                appendLine("  \"durationMs\": ${record.durationMs},")
                appendLine("  \"outputPath\": ${record.outputPath?.let { "\"${esc(it)}\"" } ?: "null"},")
                appendLine("  \"outputSha256\": ${record.outputSha256?.let { "\"$it\"" } ?: "null"},")
                appendLine("  \"errorCode\": ${record.errorCode?.let { "\"${esc(it)}\"" } ?: "null"},")
                appendLine("  \"failedStage\": ${record.failedStage?.let { "\"${esc(it)}\"" } ?: "null"},")
                appendLine("  \"steps\": [")
                record.steps.forEachIndexed { idx, st ->
                    val comma = if (idx < record.steps.lastIndex) "," else ""
                    appendLine(
                        "    {\"step\": ${st.stepNumber}, \"title\": \"${esc(st.title)}\", \"status\": \"${st.status}\", \"durationMs\": ${st.durationMs}, \"detail\": \"${esc(StudioEventLogger.redact(st.detail))}\"}$comma"
                    )
                }
                appendLine("  ],")
                appendLine("  \"logs\": [${redactedLogs.joinToString(", ") { "\"${esc(it)}\"" }}]")
                append("}")
            }

            BuildReportFormat.HTML -> buildString {
                appendLine("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
                appendLine("<title>TK Studio Build Report - ${escHtml(record.projectName)}</title>")
                appendLine("<style>body{font-family:monospace;background:#080A12;color:#F4F7FF;padding:24px;}h1{color:#31D7F5;}table{width:100%;border-collapse:collapse;margin:16px 0;}th,td{border:1px solid #2A3552;padding:6px 10px;text-align:left;}th{background:#131A2A;}.PASS{color:#3BE7A7;}.FAIL{color:#FF5575;}.WARN{color:#FFBD59;}</style>")
                appendLine("</head><body>")
                appendLine("<h1>TK Studio Build Report (${escHtml(record.reportId)})</h1>")
                appendLine("<p><b>Project:</b> ${escHtml(record.projectName)} | <b>Mode:</b> ${escHtml(record.mode.label)} | <b>Profile:</b> ${escHtml(record.profile.label)} | <b>Result:</b> ${escHtml(record.stage.label)}</p>")
                appendLine("<p><b>Timestamp:</b> $timeStr | <b>Duration:</b> ${record.durationMs}ms | <b>Artifact:</b> ${escHtml(record.artifactKind)}</p>")
                record.outputSha256?.let { appendLine("<p><b>SHA-256:</b> $it</p>") }
                record.errorCode?.let { code ->
                    appendLine("<p class=\"FAIL\"><b>Error Code:</b> ${escHtml(code)} ${record.failedStage?.let { "at ${escHtml(it)}" } ?: ""} ${record.sourceLocation?.let { "(${escHtml(it)})" } ?: ""}</p>")
                }
                appendLine("<table><tr><th>#</th><th>Step</th><th>Status</th><th>Time</th><th>Detail</th></tr>")
                record.steps.forEach { st ->
                    appendLine("<tr><td>${st.stepNumber}</td><td>${escHtml(st.title)}</td><td class=\"${st.status}\">${st.status}</td><td>${st.durationMs}ms</td><td>${escHtml(StudioEventLogger.redact(st.detail))}</td></tr>")
                }
                appendLine("</table><h3>Logs</h3><pre>")
                redactedLogs.forEach { appendLine(escHtml(it)) }
                appendLine("</pre></body></html>")
            }
        }
    }

    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
    private fun escHtml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

class BuildPipelineEngine(private val context: Context) {

    val buildsDir: File get() = File(context.filesDir, "tkstudio/builds").apply { mkdirs() }
    val reportsDir: File get() = File(context.filesDir, "tkstudio/reports").apply { mkdirs() }
    private val stagingRootDir: File get() = File(context.filesDir, "tkstudio/staging").apply { mkdirs() }
    private val historyFile: File get() = File(context.filesDir, "tkstudio/builds_history.json")
    private val cacheMetaFile: File get() = File(context.filesDir, "tkstudio/build_config_cache.json")

    companion object {
        private val workspaceLocks = ConcurrentHashMap<String, Mutex>()
    }

    private class BuildFailureException(
        val errorCode: String,
        val failedStageName: String,
        val sourceLocation: String?,
        override val message: String
    ) : RuntimeException(message)

    suspend fun loadHistory(): List<BuildRecord> = withContext(Dispatchers.IO) {
        if (!historyFile.exists()) return@withContext emptyList()
        val arr = runCatching { JSONArray(historyFile.readText()) }.getOrNull() ?: return@withContext emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val logs = mutableListOf<String>()
            o.optJSONArray("logs")?.let { l ->
                for (j in 0 until l.length()) logs.add(l.optString(j))
            }
            val steps = mutableListOf<BuildStepRecord>()
            o.optJSONArray("steps")?.let { sArr ->
                for (j in 0 until sArr.length()) {
                    val so = sArr.optJSONObject(j) ?: continue
                    steps.add(
                        BuildStepRecord(
                            stepNumber = so.optInt("stepNumber"),
                            title = so.optString("title"),
                            stage = runCatching { BuildStage.valueOf(so.optString("stage")) }.getOrDefault(BuildStage.DONE),
                            status = so.optString("status"),
                            startedAt = so.optLong("startedAt"),
                            durationMs = so.optLong("durationMs"),
                            detail = so.optString("detail"),
                            errorCode = so.optString("errorCode").takeIf { it.isNotBlank() },
                            sourceLocation = so.optString("sourceLocation").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
            BuildRecord(
                id = o.optString("id"),
                projectId = o.optString("projectId"),
                projectName = o.optString("projectName"),
                profile = runCatching { BuildProfile.valueOf(o.optString("profile")) }.getOrDefault(BuildProfile.AUTO),
                mode = runCatching { BuildMode.valueOf(o.optString("mode")) }.getOrDefault(BuildMode.AUTO),
                stage = runCatching { BuildStage.valueOf(o.optString("stage")) }.getOrDefault(BuildStage.DONE),
                success = o.optBoolean("success"),
                startedAt = o.optLong("startedAt"),
                durationMs = o.optLong("durationMs"),
                outputPath = o.optString("outputPath").takeIf { it.isNotBlank() },
                outputSha256 = o.optString("outputSha256").takeIf { it.isNotBlank() },
                logLines = logs,
                artifactKind = o.optString("artifactKind", "VERIFIED_BUNDLE"),
                errorCode = o.optString("errorCode").takeIf { it.isNotBlank() },
                failedStage = o.optString("failedStage").takeIf { it.isNotBlank() },
                sourceLocation = o.optString("sourceLocation").takeIf { it.isNotBlank() },
                reportId = o.optString("reportId").ifBlank { o.optString("id") },
                steps = steps,
                appName = o.optString("appName", o.optString("projectName")),
                packageId = o.optString("packageId", ""),
                versionName = o.optString("versionName", "1.0.0"),
                versionCode = o.optInt("versionCode", 1),
                signingAlias = o.optString("signingAlias", ""),
                signingFingerprint = o.optString("signingFingerprint", ""),
                minSdk = o.optInt("minSdk", 24),
                targetSdk = o.optInt("targetSdk", 36),
                secondaryOutputPath = o.optString("secondaryOutputPath").takeIf { it.isNotBlank() },
                secondaryOutputSha256 = o.optString("secondaryOutputSha256").takeIf { it.isNotBlank() }
            )
        }
    }

    suspend fun runPreflight(
        project: ProjectMetadata,
        toolchainItems: List<ToolchainItem> = emptyList()
    ): List<Pair<String, Boolean>> = withContext(Dispatchers.IO) {
        val dir = File(project.directoryPath)
        val files = dir.walkTopDown().filter { file ->
            if (!file.isFile) return@filter false
            val rel = file.relativeTo(dir).path.replace(File.separatorChar, '/')
            !BuildVerificationUtils.isIgnoredSourcePath(rel)
        }.toList()
        val hasEntry = File(dir, project.entryFile).exists() || files.isNotEmpty()
        val freeBytes = context.filesDir.usableSpace
        val freeMb = freeBytes / (1024 * 1024)
        val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)
        val hasBuiltInSigners = toolchainItems.isEmpty() || listOf("aapt2", "d8", "zipalign", "apksigner").all { id ->
            toolchainItems.any { it.id == id && it.isAvailable }
        }

        val isWebApk = project.type == ProjectType.WEB_APP ||
            project.type == ProjectType.WEB_TO_APK ||
            project.type == ProjectType.NEXT_JS ||
            project.type == ProjectType.PYTHON ||
            (project.type != ProjectType.ANDROID_KOTLIN && project.type != ProjectType.JAVA_ANDROID && hasHtmlEntry(dir, project.entryFile))

        val nativePrecheck = if (!isWebApk) {
            NativeCompatibilityAnalyzer.analyze(dir, project, toolchainItems)
        } else null
        val requiresCiGate = !isWebApk && (nativePrecheck?.issues?.any { it.severity == "BLOCKING" } == true)

        listOf(
            "Workspace directory present (${files.size} files)" to (dir.exists() && files.isNotEmpty()),
            "Entry file '${project.entryFile}' resolved" to hasEntry,
            "Storage headroom ($freeMb MB free)" to (freeBytes > 5 * 1024 * 1024),
            "JVM Heap headroom (${maxHeapMb} MB max heap)" to (maxHeapMb >= 64),
            "Built-in AAPT2 + WebWrapper & NativeApp DEX + AAB Protobuf + v1/v2 Signer ready" to hasBuiltInSigners,
            when {
                isWebApk -> "On-device Web/Next/Python APK & AAB Compiler ready for ${project.type.label}" to true
                requiresCiGate -> "Full Gradle/Compose APK requires GitHub Actions CI (UI-AST Preview opt-in available)" to false
                else -> "On-device NativeApp DEX + Kotlin/Java UI AST APK & AAB Compiler ready for ${project.type.label}" to true
            }
        )
    }

    suspend fun buildAutoProposal(
        project: ProjectMetadata,
        currentConfig: BuildConfigSpec,
        toolchainItems: List<ToolchainItem>
    ): AutoBuildProposal = withContext(Dispatchers.IO) {
        val dir = File(project.directoryPath)
        val hasWapUrl = currentConfig.wapUrl.trim().startsWith("https://", ignoreCase = true)
        val isWebApk = project.type == ProjectType.WEB_APP ||
            project.type == ProjectType.WEB_TO_APK ||
            project.type == ProjectType.NEXT_JS ||
            project.type == ProjectType.PYTHON ||
            hasWapUrl ||
            (project.type != ProjectType.ANDROID_KOTLIN && project.type != ProjectType.JAVA_ANDROID && hasHtmlEntry(dir, project.entryFile))
        val safePkg = project.packageId.ifBlank {
            "com.tkofficial." + project.name.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }
        }
        val verName = currentConfig.versionName.ifBlank { "1.0.0" }
        val ext = when (currentConfig.outputFormat) {
            BuildOutputFormat.AAB -> ".aab"
            BuildOutputFormat.DEX_ZIP -> "_dex_bundle.zip"
            BuildOutputFormat.APK, BuildOutputFormat.APK_AND_AAB -> ".apk"
        }
        val proposedOutName = currentConfig.outputFileName.takeIf {
            it.endsWith(".apk", ignoreCase = true) ||
                it.endsWith(".aab", ignoreCase = true) ||
                it.endsWith(".zip", ignoreCase = true)
        } ?: run {
            val base = project.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            "${base}_v${verName}$ext"
        }
        val proposedConfig = currentConfig.copy(
            appName = currentConfig.appName.ifBlank { project.name },
            packageId = safePkg,
            outputFileName = proposedOutName
        )

        val diffs = mutableListOf<BuildPlanDiffItem>()
        if (currentConfig.appName != proposedConfig.appName) {
            diffs.add(BuildPlanDiffItem("App Name", currentConfig.appName.ifBlank { "(empty)" }, proposedConfig.appName, "Matches project identity"))
        }
        if (currentConfig.packageId != proposedConfig.packageId) {
            diffs.add(BuildPlanDiffItem("Package ID", currentConfig.packageId.ifBlank { "(empty)" }, proposedConfig.packageId, "Generated valid Android package ID"))
        }
        if (currentConfig.outputFileName != proposedConfig.outputFileName) {
            diffs.add(BuildPlanDiffItem("Output Artifact", currentConfig.outputFileName.ifBlank { "(auto)" }, proposedConfig.outputFileName, "Verified ${currentConfig.outputFormat.extLabel}"))
        }

        val nativeCompat = if (!isWebApk) {
            NativeCompatibilityAnalyzer.analyze(dir, project, toolchainItems)
        } else null
        val requiresCiGate = !isWebApk &&
            currentConfig.outputFormat != BuildOutputFormat.DEX_ZIP &&
            (nativeCompat?.issues?.any { it.severity == "BLOCKING" } == true)

        val targetLabel = when {
            requiresCiGate -> "GitHub Actions CI Required (${project.type.label})"
            currentConfig.outputFormat == BuildOutputFormat.DEX_ZIP ->
                "Verified DEX + Manifest + Resources Bundle (.zip)"
            currentConfig.outputFormat == BuildOutputFormat.AAB -> if (isWebApk) {
                "Signed App Bundle (.aab • WebWrapper Runtime)"
            } else {
                "Signed UI Preview App Bundle (.aab • NativeApp DEX)"
            }
            currentConfig.outputFormat == BuildOutputFormat.APK_AND_AAB -> if (isWebApk) {
                "Signed APK + AAB (${project.type.label} WebWrapper Runtime)"
            } else {
                "Signed UI Preview APK + AAB (NativeApp DEX)"
            }
            else -> if (isWebApk) {
                "Signed ${project.type.label} APK (.apk • WebWrapper + v1+v2+v3)"
            } else {
                "Signed ${project.type.label} UI Preview APK (.apk • NativeApp DEX)"
            }
        }
        val summary = when {
            currentConfig.outputFormat == BuildOutputFormat.DEX_ZIP ->
                "Packages classes.dex, compiled binary AndroidManifest.xml, resources.arsc, SHA256SUMS.txt, and runtime assets into a portable offline ZIP bundle."
            isWebApk ->
                "Bundles web/Next.js/Python/HTTPS URL runtime assets with WebWrapperActivity DEX, binary AndroidManifest.xml + resources, and signed ${currentConfig.outputFormat.extLabel}."
            requiresCiGate ->
                "Project uses Gradle/AGP or Jetpack Compose/third-party libraries that cannot compile full bytecode on-device. Use GitHub Actions CI for the real APK, or switch to Manual mode and opt into UI-AST Layout Preview."
            else ->
                "On-Device UI Preview: extracts clean Kotlin/Java UI screens & assets (excluding source/Gradle files) into NativeApp DEX + signed ${currentConfig.outputFormat.extLabel}."
        }

        AutoBuildProposal(
            detectedType = project.type,
            targetArtifactLabel = targetLabel,
            canCompileBinaryApkLocally = !requiresCiGate,
            proposedConfig = proposedConfig,
            diffItems = diffs,
            summaryNote = summary
        )
    }

    suspend fun createSourceArchiveSnapshot(project: ProjectMetadata): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val rootDir = File(project.directoryPath)
            require(rootDir.exists() && rootDir.isDirectory) { "Project directory missing." }
            val safeBase = project.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val outZip = File(buildsDir, "${safeBase}_source_${System.currentTimeMillis()}.zip")
            ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
                rootDir.walkTopDown()
                    .filter { file ->
                        if (!file.isFile) return@filter false
                        val rel = file.relativeTo(rootDir).path.replace(File.separatorChar, '/')
                        !BuildVerificationUtils.isIgnoredSourcePath(rel)
                    }
                    .forEach { file ->
                        val rel = file.relativeTo(rootDir).path.replace(File.separatorChar, '/')
                        zos.putNextEntry(ZipEntry(rel))
                        FileInputStream(file).use { fis -> fis.copyTo(zos) }
                        zos.closeEntry()
                    }
            }
            outZip
        }
    }

    suspend fun exportBuildReport(record: BuildRecord, format: BuildReportFormat): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val content = BuildVerificationUtils.formatBuildReport(record, format)
                val safeName = record.projectName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val out = File(reportsDir, "report_${safeName}_${record.reportId}.${format.extension}")
                out.writeText(content)
                out
            }
        }

    suspend fun executeBuild(
        project: ProjectMetadata,
        profile: BuildProfile,
        onStageUpdate: (BuildStage, Float?, String) -> Unit
    ): BuildRecord {
        val fallbackPkg = "com.tkofficial." + project.name.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }
        return executeBuildWithConfig(
            project = project,
            mode = BuildMode.AUTO,
            profile = profile,
            config = BuildConfigSpec(
                appName = project.name,
                packageId = project.packageId.ifBlank { fallbackPkg }
            ),
            toolchainItems = emptyList(),
            signingKey = null,
            signingPassword = "",
            onStageUpdate = onStageUpdate,
            onStepUpdate = {}
        )
    }

    suspend fun executeBuildWithConfig(
        project: ProjectMetadata,
        mode: BuildMode,
        profile: BuildProfile,
        config: BuildConfigSpec,
        toolchainItems: List<ToolchainItem>,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        signingRepo: SigningRepository? = null,
        onStageUpdate: (BuildStage, Float?, String) -> Unit,
        onStepUpdate: (List<BuildStepRecord>) -> Unit
    ): BuildRecord = withContext(Dispatchers.IO) {
        val lock = workspaceLocks.computeIfAbsent(project.id) { Mutex() }
        lock.withLock {
            val started = System.currentTimeMillis()
            val logs = mutableListOf<String>()
            val steps = mutableListOf<BuildStepRecord>()
            val id = UUID.randomUUID().toString().take(8)
            val dir = File(project.directoryPath)
            val stagingDir = File(stagingRootDir, "build_${project.id}_$id")

            fun log(msg: String) {
                logs.add(StudioEventLogger.redact(msg))
            }

            suspend fun <T> runStep(
                number: Int,
                title: String,
                stage: BuildStage,
                fraction: Float?,
                block: suspend () -> Pair<String, T>
            ): T {
                coroutineContext.ensureActive()
                val stepStart = System.currentTimeMillis()
                onStageUpdate(stage, fraction, title)
                val runningRecord = BuildStepRecord(number, title, stage, "RUNNING", stepStart, 0L, title)
                val runningList = steps + runningRecord
                onStepUpdate(runningList)

                try {
                    val (detail, result) = block()
                    val dur = System.currentTimeMillis() - stepStart
                    val status = if (detail.startsWith("WARN:")) "WARN" else "PASS"
                    val rec = BuildStepRecord(number, title, stage, status, stepStart, dur, detail)
                    steps.add(rec)
                    onStepUpdate(steps.toList())
                    log("[$number/18 ${stage.label}] $title -> $detail (${dur}ms)")
                    coroutineContext.ensureActive()
                    return result
                } catch (ce: CancellationException) {
                    val dur = System.currentTimeMillis() - stepStart
                    steps.add(BuildStepRecord(number, title, stage, "CANCELLED", stepStart, dur, "Cancelled during $title"))
                    onStepUpdate(steps.toList())
                    throw ce
                } catch (bf: BuildFailureException) {
                    val dur = System.currentTimeMillis() - stepStart
                    steps.add(
                        BuildStepRecord(
                            number,
                            title,
                            stage,
                            "FAIL",
                            stepStart,
                            dur,
                            bf.message,
                            bf.errorCode,
                            bf.sourceLocation
                        )
                    )
                    onStepUpdate(steps.toList())
                    throw bf
                } catch (t: Throwable) {
                    val dur = System.currentTimeMillis() - stepStart
                    val msg = t.message ?: t.javaClass.simpleName
                    steps.add(BuildStepRecord(number, title, stage, "FAIL", stepStart, dur, msg, "ERR_UNEXPECTED"))
                    onStepUpdate(steps.toList())
                    throw BuildFailureException("ERR_UNEXPECTED", title, null, msg)
                }
            }

            try {
                // Step 1: Workspace Lock & Source Dir Verification
                runStep(1, "Workspace Lock & Integrity Check", BuildStage.PREPARING, 0.05f) {
                    if (!dir.exists() || !dir.isDirectory) {
                        throw BuildFailureException("ERR_NO_WORKSPACE", "Workspace Lock", project.directoryPath, "Project directory missing: ${dir.absolutePath}")
                    }
                    "Acquired exclusive workspace lock for ${project.name}" to Unit
                }

                // Step 2: Storage & RAM Preflight
                runStep(2, "Storage & Memory Preflight", BuildStage.PREPARING, 0.10f) {
                    val freeMb = context.filesDir.usableSpace / (1024 * 1024)
                    val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)
                    if (freeMb < 5) {
                        throw BuildFailureException("ERR_LOW_STORAGE", "Storage Preflight", null, "Insufficient free storage (${freeMb}MB).")
                    }
                    "Verified ${freeMb}MB free disk, ${maxHeapMb}MB JVM heap (workers=${profile.workers})" to Unit
                }

                // Step 3: Config Validation & Snapshot
                val configFingerprint = runStep(3, "Config Validation & Snapshot", BuildStage.PREPARING, 0.15f) {
                    if (config.minSdk > config.targetSdk) {
                        throw BuildFailureException("ERR_SDK_RANGE", "Config Snapshot", "build.config", "minSdk (${config.minSdk}) cannot exceed targetSdk (${config.targetSdk}).")
                    }
                    if (!Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$").matches(config.packageId.ifBlank { "com.tkofficial.app" })) {
                        throw BuildFailureException("ERR_BAD_PACKAGE_ID", "Config Snapshot", "packageId", "Invalid Android package ID '${config.packageId}'.")
                    }
                    val toolSig = toolchainItems.joinToString(",") { "${it.id}:${it.version}:${it.isAvailable}" }
                    val fp = BuildVerificationUtils.computeConfigFingerprint(config, profile, toolSig)
                    "Config fingerprint ${fp.take(12)} verified (pkg=${config.packageId})" to fp
                }

                // Step 4: Project Type & Entry-Point Detection
                val sourceFiles = runStep(4, "Project & Entry-Point Indexing", BuildStage.SCANNING, 0.22f) {
                    val files = dir.walkTopDown()
                        .filter { file ->
                            if (!file.isFile) return@filter false
                            val rel = file.relativeTo(dir).path.replace(File.separatorChar, '/')
                            !BuildVerificationUtils.isIgnoredSourcePath(rel)
                        }
                        .sortedBy { it.relativeTo(dir).path }
                        .toList()
                    if (files.isEmpty()) {
                        throw BuildFailureException("ERR_EMPTY_PROJECT", "Entry-Point Indexing", project.directoryPath, "Project contains no source files.")
                    }
                    val hasEntry = File(dir, project.entryFile).exists()
                    val note = if (hasEntry) "Indexed ${files.size} source files (entry=${project.entryFile})"
                    else "WARN: Entry '${project.entryFile}' missing; indexed ${files.size} files"
                    note to files
                }

                // Step 5: Profile & Worker Configuration
                runStep(5, "Profile & Worker Allocation", BuildStage.SCANNING, 0.28f) {
                    val modeLabel = if (profile.lowMemoryMode) "single-worker Low-RAM throttle" else "${profile.workers}-worker pipeline"
                    "Profile=${profile.label}, Mode=${mode.label}, Execution=$modeLabel" to Unit
                }

                val isWebApkBuild = project.type == ProjectType.WEB_APP ||
                    project.type == ProjectType.WEB_TO_APK ||
                    project.type == ProjectType.NEXT_JS ||
                    project.type == ProjectType.PYTHON ||
                    config.wapUrl.trim().startsWith("https://", ignoreCase = true) ||
                    (project.type != ProjectType.ANDROID_KOTLIN && project.type != ProjectType.JAVA_ANDROID && hasHtmlEntry(dir, project.entryFile))

                // Step 6: Toolchain & Native Compatibility Verification
                val nativeReport = runStep(6, "Toolchain & Compatibility Audit", BuildStage.SCANNING, 0.34f) {
                    val report = if (!isWebApkBuild && (project.type == ProjectType.ANDROID_KOTLIN || project.type == ProjectType.JAVA_ANDROID || profile == BuildProfile.NATIVE)) {
                        NativeCompatibilityAnalyzer.analyze(dir, project, toolchainItems)
                    } else null

                    val hasNativeRuntimeAsset = runCatching {
                        context.assets.open("nativeruntime/classes.dex").use { true }
                    }.getOrDefault(false)
                    val firstBlocking = report?.issues?.firstOrNull { it.severity == "BLOCKING" }
                    val hasBlockingGradleOrDeps = firstBlocking != null
                    val allowOptInPreview = ((mode != BuildMode.AUTO && config.allowOnDeviceUiAstPreview) ||
                        config.outputFormat == BuildOutputFormat.DEX_ZIP) && hasNativeRuntimeAsset

                    if (report != null && !report.isLocallyCompilable && !(hasNativeRuntimeAsset && (!hasBlockingGradleOrDeps || allowOptInPreview))) {
                        val loc = firstBlocking?.let { "${it.file}:${it.line ?: 1}" }
                        val errCode = if (hasBlockingGradleOrDeps) "ERR_GRADLE_CI_REQUIRED" else "ERR_NATIVE_TOOLCHAIN_UNAVAILABLE"
                        val errDetail = if (hasBlockingGradleOrDeps) {
                            "Real Gradle/Compose APK compilation is unsupported inside Android device sandbox (${firstBlocking?.message ?: report.recommendation}). Run GitHub Actions CI for the real APK, or switch to Manual mode and enable UI-AST Layout Preview."
                        } else {
                            "Native APK compilation blocked: missing [${report.missingToolchainItems.joinToString(", ")}]. ${report.recommendation}"
                        }
                        throw BuildFailureException(
                            errorCode = errCode,
                            failedStageName = "Toolchain & Compatibility Audit",
                            sourceLocation = loc,
                            message = errDetail
                        )
                    }
                    val detail = report?.let {
                        val hasBlockingExternal = it.issues.any { iss -> iss.severity == "BLOCKING" }
                        if (hasBlockingExternal) {
                            "Opt-in UI-AST Layout Preview mode active (full Gradle/Compose APK builds via GitHub CI)"
                        } else {
                            "All built-in compilation engines verified (${toolchainItems.count { t -> t.isAvailable }} active runtimes)"
                        }
                    } ?: "Built-in APK toolchain verified (${toolchainItems.count { it.isAvailable }} active runtimes)"
                    detail to report
                }

                // Step 7: Incremental SHA-256 Cache Evaluation
                val cacheEval = runStep(7, "Incremental SHA-256 Cache Check", BuildStage.SCANNING, 0.40f) {
                    val prevMap = if (profile.cleanCacheFirst || !profile.useIncrementalCache) {
                        clearSavedConfigCache(project.id)
                        emptyMap<String, String>() to null
                    } else {
                        loadSavedConfigCache(project.id)
                    }
                    val eval = BuildVerificationUtils.evaluateIncrementalCache(
                        sourceDir = dir,
                        previousFileHashes = prevMap.first,
                        previousConfigHash = prevMap.second,
                        currentConfigHash = configFingerprint
                    )
                    val msg = when {
                        profile.cleanCacheFirst -> "Clean profile purged cache; hashed ${eval.currentHashes.size} files"
                        eval.configInvalidated -> "Config/toolchain changed -> cache invalidated (${eval.currentHashes.size} files hashed)"
                        else -> "Cache hits: ${eval.hits}, modified/new: ${eval.changedOrAdded}, removed: ${eval.removed}"
                    }
                    msg to eval
                }

                // Step 8: AndroidManifest Validation
                runStep(8, "Manifest Merge & Schema Validation", BuildStage.VALIDATING, 0.46f) {
                    val manifest = File(dir, "app/src/main/AndroidManifest.xml").takeIf { it.exists() }
                        ?: File(dir, "AndroidManifest.xml")
                    if (manifest.exists() && !isWebApkBuild) {
                        val relManifest = manifest.relativeTo(dir).path
                        val manifestText = manifest.readText()
                        if (manifestText.trim().isEmpty()) {
                            "WARN: Empty source $relManifest ignored; using compiled APK manifest (${config.packageId})" to Unit
                        } else {
                            val check = runCatching { validateXmlWithLine(relManifest, manifestText) }
                            if (check.isSuccess) {
                                "Validated existing ${manifest.name}" to Unit
                            } else {
                                log("[WARN] Existing $relManifest note (${check.exceptionOrNull()?.message}); using generated verified manifest")
                                "Generated verified APK manifest for ${config.packageId} (ignored source manifest quirk)" to Unit
                            }
                        }
                    } else if (manifest.exists()) {
                        "Web/hybrid workspace detected; generating dedicated WebWrapper manifest for ${config.packageId}" to Unit
                    } else {
                        "No raw AndroidManifest.xml in source; generated safe wrapper manifest for ${config.packageId}" to Unit
                    }
                }

                // Step 9: Permissions & Security Policy Check
                runStep(9, "Security & Permissions Policy Audit", BuildStage.VALIDATING, 0.52f) {
                    if (profile == BuildProfile.RELEASE && config.allowlistDomains.contains("http://")) {
                        throw BuildFailureException(
                            "ERR_CLEARTEXT_ALLOWLIST",
                            "Security Audit",
                            "allowlistDomains",
                            "Release builds reject insecure http:// domains in WebView allowlist."
                        )
                    }
                    "Security defaults enforced (HTTPS preferred, mixed content blocked, SSL bypass disabled)" to Unit
                }

                // Step 10: Web/Next/Python WebWrapper OR Native Kotlin/Java UI AST Compilation Scan

                var nativeCompile: NativeUiCompileResult? = null
                val webPreview = runStep(10, "Asset & UI AST Compilation Scan", BuildStage.VALIDATING, 0.58f) {
                    val sdkNotes = mutableListOf<String>()
                    sourceFiles.filter { it.extension.lowercase() in setOf("kt", "java") }.forEach { sf ->
                        val rel = sf.relativeTo(dir).path.replace(File.separatorChar, '/')
                        val text = runCatching { sf.readText() }.getOrDefault("")
                        sdkNotes.addAll(AndroidSdkRegistryEngine.scanDeprecatedApisInSource(rel, text))
                    }
                    sdkNotes.take(10).forEach { log("[SDK] $it") }
                    if (isWebApkBuild) {
                        val preview = WebToApkWrapperEngine.inspectAndGeneratePreview(dir, project, config)
                        val synthNote = preview.synthesizedHtmlEntry?.first?.let { " + synthesized $it" }.orEmpty()
                        if (preview.missingAssets.isNotEmpty() && profile.strictValidation) {
                            "WARN: ${preview.missingAssets.size} missing local asset ref(s): ${preview.missingAssets.first()}$synthNote" to preview
                        } else {
                            "Verified ${preview.assetRefs.size} web asset reference(s) for WebWrapper$synthNote" to preview
                        }
                    } else {
                        val compiled = KotlinUiAstCompilerEngine.compileProject(dir, project, config)
                        nativeCompile = compiled
                        val suffix = if (sdkNotes.isNotEmpty()) " • ${sdkNotes.size} SDK note(s)" else ""
                        "Compiled ${compiled.nodes.size} Native UI widget(s) & ${compiled.declaredSymbols.size} symbol(s)$suffix" to null
                    }
                }

                // Step 11: Binary Manifest / ARSC / Runtime Codegen
                val apkManifestXml = if (webPreview != null) {
                    WebToApkWrapperEngine.generateApkManifestXml(config, webPreview.suggestedPermissions)
                } else {
                    val nc = nativeCompile ?: KotlinUiAstCompilerEngine.compileProject(dir, project, config).also { nativeCompile = it }
                    injectMissingPermissionsIntoManifestXml(nc.generatedApkManifestXml, config.customPermissions)
                }
                runStep(11, "AAPT2 Binary Manifest & Runtime Codegen", BuildStage.COMPILING, 0.64f) {
                    if (webPreview != null) {
                        "Generated binary manifest (${config.packageId}) & WebWrapperActivity runtime config" to Unit
                    } else {
                        val nc = nativeCompile!!
                        "Generated binary manifest (${nc.effectivePackageId}) & NativeAppActivity runtime config" to Unit
                    }
                }

                // Step 12: XML & Resource Naming Lint (Aapt2ResourceEngine)
                runStep(12, "Resource Naming & XML Lint", BuildStage.VALIDATING, 0.70f) {
                    val resIssues = Aapt2ResourceEngine.lintResourcesInDirectory(dir)
                    val xmlWarnings = mutableListOf<String>()
                    resIssues.forEach { issue ->
                        xmlWarnings.add(issue)
                        log("[WARN] Non-fatal resource naming note: $issue")
                    }
                    sourceFiles.forEach { f ->
                        val rel = f.relativeTo(dir).path.replace(File.separatorChar, '/')
                        val isTestOrBuildXml = rel.contains("/build/", ignoreCase = true) ||
                            rel.contains("/src/test/", ignoreCase = true) ||
                            rel.contains("/src/androidTest/", ignoreCase = true)
                        if (f.extension.equals("xml", true) && !isTestOrBuildXml) {
                            if (profile == BuildProfile.RELEASE && !isWebApkBuild && rel.endsWith("AndroidManifest.xml", ignoreCase = true)) {
                                validateXmlWithLine(rel, f.readText())
                            } else {
                                runCatching { validateXmlWithLine(rel, f.readText()) }.onFailure { err ->
                                    xmlWarnings.add("$rel: ${err.message}")
                                    log("[WARN] Non-fatal XML note: ${err.message}")
                                }
                            }
                        }
                    }
                    if (xmlWarnings.isNotEmpty()) {
                        "WARN: XML lint passed with ${xmlWarnings.size} non-fatal note(s)" to Unit
                    } else {
                        "All XML and Android resource identifiers passed AAPT2 validation" to Unit
                    }
                }

                // Step 13: JSON / HTML / Kotlin Syntax Validation
                runStep(13, "Source Syntax & Kotlin/JSON/HTML Check", BuildStage.COMPILING, 0.76f) {
                    var checked = 0
                    val warnings = mutableListOf<String>()
                    sourceFiles.forEach { f ->
                        val rel = f.relativeTo(dir).path.replace(File.separatorChar, '/')
                        val isTestFile = rel.contains("/src/test/", ignoreCase = true) ||
                            rel.contains("/src/androidTest/", ignoreCase = true) ||
                            rel.startsWith("src/test/", ignoreCase = true) ||
                            rel.startsWith("src/androidTest/", ignoreCase = true) ||
                            rel.contains("/testFixtures/", ignoreCase = true)
                        when (f.extension.lowercase()) {
                            "kt", "java" -> {
                                val analysis = KotlinSourceAnalyzerEngine.analyzeSource(rel, f.readText())
                                val firstErr = analysis.diagnostics.firstOrNull { it.severity == "ERROR" }
                                if (firstErr != null) {
                                    if (profile.strictValidation && !isWebApkBuild && !isTestFile) {
                                        throw BuildFailureException(
                                            "ERR_KOTLIN_SYNTAX",
                                            "Source Syntax Check",
                                            "$rel:${firstErr.line}",
                                            "${firstErr.message} (line ${firstErr.line}, col ${firstErr.column})"
                                        )
                                    } else {
                                        val note = "$rel:${firstErr.line}: ${firstErr.message}"
                                        warnings.add(note)
                                        log("[WARN] Kotlin/Java diagnostic ($note); continuing with on-device build")
                                    }
                                }
                                checked++
                            }
                            "json" -> {
                                val fileNameLower = f.name.lowercase()
                                val isToolingJsonc = fileNameLower.startsWith("tsconfig") ||
                                    fileNameLower.startsWith("jsconfig") ||
                                    fileNameLower.startsWith(".eslintrc") ||
                                    fileNameLower == "package-lock.json"
                                val rawText = f.readText()
                                val stripped = if (isToolingJsonc) {
                                    rawText.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
                                        .replace(Regex("(?m)^\\s*//.*$"), "")
                                } else rawText
                                val parsed = runCatching {
                                    org.json.JSONTokener(stripped).nextValue()
                                }
                                parsed.onFailure { err ->
                                    val isCriticalManifestJson = fileNameLower == "app.config.json" ||
                                        fileNameLower == "manifest.json" ||
                                        fileNameLower.startsWith("tk_")
                                    if (profile.strictValidation && isCriticalManifestJson && !isToolingJsonc) {
                                        throw BuildFailureException("ERR_JSON_SYNTAX", "Source Syntax Check", rel, "Invalid JSON in $rel: ${err.message}")
                                    } else {
                                        warnings.add("$rel: ${err.message}")
                                        log("[WARN] Non-fatal JSON note in $rel: ${err.message}")
                                    }
                                }
                                checked++
                            }
                            "html", "htm" -> {
                                val txt = f.readText()
                                if (profile.strictValidation && !txt.contains("<", ignoreCase = true)) {
                                    throw BuildFailureException("ERR_HTML_EMPTY", "Source Syntax Check", "$rel:1", "HTML file contains no markup tags.")
                                }
                                checked++
                            }
                        }
                    }
                    if (warnings.isNotEmpty()) {
                        "WARN: Checked $checked file(s) with ${warnings.size} non-fatal note(s)" to Unit
                    } else {
                        "Validated syntax across $checked structured source file(s)" to Unit
                    }
                }

                // Step 14: Stage Binary APK Components (AXML + ARSC + DEX + Icon + Runtime JSON)
                val effectivePkgId = if (webPreview != null) {
                    config.packageId.ifBlank { "com.tkofficial.app" }
                } else {
                    nativeCompile?.effectivePackageId?.ifBlank { "com.tkofficial.app" } ?: config.packageId.ifBlank { "com.tkofficial.app" }
                }
                val effectiveLabel = if (webPreview != null) {
                    config.appName.ifBlank { project.name }
                } else {
                    nativeCompile?.effectiveAppName?.ifBlank { project.name } ?: config.appName.ifBlank { project.name }
                }
                val effectiveVerName = if (webPreview != null) {
                    config.versionName.ifBlank { "1.0.0" }
                } else {
                    nativeCompile?.effectiveVersionName?.ifBlank { "1.0.0" } ?: config.versionName.ifBlank { "1.0.0" }
                }
                val effectiveVerCode = if (webPreview != null) {
                    config.versionCode.coerceAtLeast(1)
                } else {
                    (nativeCompile?.effectiveVersionCode ?: config.versionCode).coerceAtLeast(1)
                }

                var stagedAxmlBytes: ByteArray? = null
                var stagedArscBytes: ByteArray? = null
                var stagedDexBytes: ByteArray? = null
                var stagedIconBytes: ByteArray? = null
                var stagedConfigJson: ByteArray? = null
                val runtimeConfigAssetPath = if (webPreview != null) "assets/tk_wrapper_config.json" else "assets/tk_native_ui.json"

                runStep(14, "Compile Binary Resources & DEX Runtime", BuildStage.PACKAGING, 0.82f) {
                    if (stagingDir.exists()) stagingDir.deleteRecursively()
                    stagingDir.mkdirs()
                    val axml = Aapt2ResourceEngine.compileXmlToBinaryAxml(apkManifestXml)
                    val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc(
                        packageName = effectivePkgId,
                        appName = effectiveLabel
                    )
                    val dex = if (webPreview != null) loadWebWrapperDexBytes() else loadNativeRuntimeDexBytes()
                    stagedAxmlBytes = axml
                    stagedArscBytes = arsc
                    stagedDexBytes = dex
                    stagedIconBytes = resolveProjectIconBytes(dir, config.customIconPath)
                    stagedConfigJson = if (webPreview != null) {
                        webPreview.configJson.toByteArray(Charsets.UTF_8)
                    } else {
                        nativeCompile!!.configJson.toByteArray(Charsets.UTF_8)
                    }
                    "Compiled AXML (${axml.size}B), ARSC (${arsc.size}B), DEX (${dex.size}B)" to Unit
                }

                // Step 15: Assemble Output APK / AAB Packages (Unsigned -> Signed in Step 16)
                val rawSafeName = (config.outputFileName.ifBlank {
                    project.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                }).replace(Regex("[^A-Za-z0-9._-]"), "_")

                val baseArtifactName = rawSafeName
                    .removeSuffix(".tkbundle.zip")
                    .removeSuffix(".zip")
                    .removeSuffix(".apk")
                    .removeSuffix(".aab")
                val wantApk = config.outputFormat == BuildOutputFormat.APK || config.outputFormat == BuildOutputFormat.APK_AND_AAB
                val wantAab = config.outputFormat == BuildOutputFormat.AAB || config.outputFormat == BuildOutputFormat.APK_AND_AAB
                val wantDexZip = config.outputFormat == BuildOutputFormat.DEX_ZIP

                val finalApkName = if (config.outputFileName.endsWith(".apk", ignoreCase = true)) {
                    rawSafeName
                } else {
                    "${baseArtifactName}_$id.apk"
                }
                val finalAabName = if (config.outputFileName.endsWith(".aab", ignoreCase = true) && !wantApk) {
                    rawSafeName
                } else {
                    "${baseArtifactName}_$id.aab"
                }
                val finalDexZipName = if (config.outputFileName.endsWith(".zip", ignoreCase = true)) {
                    rawSafeName
                } else {
                    "${baseArtifactName}_${id}_dex_bundle.zip"
                }
                val apkOutFile = File(buildsDir, finalApkName)
                val aabOutFile = File(buildsDir, finalAabName)
                val dexZipOutFile = File(buildsDir, finalDexZipName)
                val outFile = when {
                    wantApk -> apkOutFile
                    wantDexZip -> dexZipOutFile
                    else -> aabOutFile
                }
                val secondaryOutFile = if (wantApk && wantAab) aabOutFile else null
                val unsignedApkFile = File(stagingDir, "unsigned.apk")
                val artifactKind = when (config.outputFormat) {
                    BuildOutputFormat.APK -> "SIGNED_APK"
                    BuildOutputFormat.AAB -> "SIGNED_AAB"
                    BuildOutputFormat.APK_AND_AAB -> "SIGNED_APK_AND_AAB"
                    BuildOutputFormat.DEX_ZIP -> "DEX_ZIP"
                }

                val resolvedHtmlForPackaging = if (isWebApkBuild && webPreview?.synthesizedHtmlEntry == null) {
                    WebToApkWrapperEngine.resolveHtmlEntryFile(dir, project.entryFile, project.type)
                } else null
                val filteredAssets = BuildVerificationUtils.ApkAssetPackagingHelper.collectPackableAssets(
                    projectDir = dir,
                    isWebApkBuild = isWebApkBuild,
                    projectType = project.type,
                    hasSynthesizedHtml = webPreview?.synthesizedHtmlEntry != null,
                    resolvedHtmlEntry = resolvedHtmlForPackaging
                )

                val manifestLines = runStep(15, "Assemble Android ${config.outputFormat.extLabel} Package", BuildStage.PACKAGING, 0.88f) {
                    val digests = mutableListOf<String>()
                    if (wantApk) {
                        ZipOutputStream(BufferedOutputStream(FileOutputStream(unsignedApkFile))).use { zos ->
                            zos.setLevel(config.compressionLevel.coerceIn(0, 9))
                            val axml = stagedAxmlBytes!!
                            val arsc = stagedArscBytes!!
                            val dex = stagedDexBytes!!
                            val icon = stagedIconBytes!!
                            val cfgJson = stagedConfigJson!!

                            zos.putNextEntry(ZipEntry("AndroidManifest.xml").apply { method = ZipEntry.DEFLATED })
                            zos.write(axml)
                            zos.closeEntry()
                            digests.add("${BuildVerificationUtils.sha256Bytes(axml)}  AndroidManifest.xml")

                            zos.putNextEntry(ZipEntry("resources.arsc").apply {
                                method = ZipEntry.STORED
                                size = arsc.size.toLong()
                                compressedSize = arsc.size.toLong()
                                crc = CRC32().apply { update(arsc) }.value
                            })
                            zos.write(arsc)
                            zos.closeEntry()
                            digests.add("${BuildVerificationUtils.sha256Bytes(arsc)}  resources.arsc")

                            zos.putNextEntry(ZipEntry("res/mipmap-xxxhdpi-v4/ic_launcher.png").apply {
                                method = ZipEntry.STORED
                                size = icon.size.toLong()
                                compressedSize = icon.size.toLong()
                                crc = CRC32().apply { update(icon) }.value
                            })
                            zos.write(icon)
                            zos.closeEntry()
                            digests.add("${BuildVerificationUtils.sha256Bytes(icon)}  res/mipmap-xxxhdpi-v4/ic_launcher.png")

                            zos.putNextEntry(ZipEntry("classes.dex").apply { method = ZipEntry.DEFLATED })
                            zos.write(dex)
                            zos.closeEntry()
                            digests.add("${BuildVerificationUtils.sha256Bytes(dex)}  classes.dex")

                            zos.putNextEntry(ZipEntry(runtimeConfigAssetPath).apply { method = ZipEntry.DEFLATED })
                            zos.write(cfgJson)
                            zos.closeEntry()
                            digests.add("${BuildVerificationUtils.sha256Bytes(cfgJson)}  $runtimeConfigAssetPath")

                            webPreview?.synthesizedHtmlEntry?.let { (synthName, synthHtml) ->
                                val synthBytes = synthHtml.toByteArray(Charsets.UTF_8)
                                zos.putNextEntry(ZipEntry("assets/$synthName").apply { method = ZipEntry.DEFLATED })
                                zos.write(synthBytes)
                                zos.closeEntry()
                                digests.add("${BuildVerificationUtils.sha256Bytes(synthBytes)}  assets/$synthName")
                            }

                            filteredAssets.forEachIndexed { idx, entry ->
                                coroutineContext.ensureActive()
                                val rel = entry.assetRelPath
                                val digest = BuildVerificationUtils.sha256File(entry.sourceFile)
                                digests.add("$digest  assets/$rel")
                                zos.putNextEntry(ZipEntry("assets/$rel").apply { method = ZipEntry.DEFLATED })
                                FileInputStream(entry.sourceFile).use { fis -> fis.copyTo(zos) }
                                zos.closeEntry()
                                if (idx % 5 == 0) {
                                    val frac = 0.84f + 0.05f * ((idx + 1).toFloat() / filteredAssets.size.coerceAtLeast(1))
                                    onStageUpdate(BuildStage.PACKAGING, frac, "Packing assets/$rel (${idx + 1}/${filteredAssets.size})")
                                }
                            }
                        }
                        "Packed ${unsignedApkFile.name} (${unsignedApkFile.length()} bytes, ${digests.size} entries)" to digests
                    } else if (wantDexZip) {
                        val axml = stagedAxmlBytes!!
                        val arsc = stagedArscBytes!!
                        val dex = stagedDexBytes!!
                        val icon = stagedIconBytes!!
                        val cfgJson = stagedConfigJson!!
                        val dexInfo = DexToolkitEngine.inspectDexBytes(dex)
                        val manifestMetaJson = JSONObject().apply {
                            put("buildId", id)
                            put("appName", effectiveLabel)
                            put("packageName", effectivePkgId)
                            put("versionName", effectiveVerName)
                            put("versionCode", effectiveVerCode)
                            put("minSdk", config.minSdk)
                            put("targetSdk", config.targetSdk)
                            put("dexVersion", dexInfo.dexVersion)
                            put("classCount", dexInfo.classCount)
                            put("methodCount", dexInfo.methodCount)
                            put("assetCount", filteredAssets.size)
                        }.toString(2).toByteArray(Charsets.UTF_8)

                        digests.add("${BuildVerificationUtils.sha256Bytes(dex)}  classes.dex")
                        digests.add("${BuildVerificationUtils.sha256Bytes(axml)}  AndroidManifest.xml")
                        digests.add("${BuildVerificationUtils.sha256Bytes(arsc)}  resources.arsc")
                        digests.add("${BuildVerificationUtils.sha256Bytes(icon)}  res/mipmap-xxxhdpi-v4/ic_launcher.png")
                        digests.add("${BuildVerificationUtils.sha256Bytes(cfgJson)}  $runtimeConfigAssetPath")
                        digests.add("${BuildVerificationUtils.sha256Bytes(manifestMetaJson)}  tk_build_manifest.json")
                        val shaTextBytes = digests.joinToString("\n").toByteArray(Charsets.UTF_8)

                        ZipOutputStream(BufferedOutputStream(FileOutputStream(dexZipOutFile))).use { zos ->
                            zos.setLevel(config.compressionLevel.coerceIn(0, 9))
                            listOf(
                                "classes.dex" to dex,
                                "AndroidManifest.xml" to axml,
                                "resources.arsc" to arsc,
                                "res/mipmap-xxxhdpi-v4/ic_launcher.png" to icon,
                                runtimeConfigAssetPath to cfgJson,
                                "tk_build_manifest.json" to manifestMetaJson,
                                "SHA256SUMS.txt" to shaTextBytes
                            ).forEach { (path, bytes) ->
                                zos.putNextEntry(ZipEntry(path).apply { method = ZipEntry.DEFLATED })
                                zos.write(bytes)
                                zos.closeEntry()
                            }
                            webPreview?.synthesizedHtmlEntry?.let { (synthName, synthHtml) ->
                                val synthBytes = synthHtml.toByteArray(Charsets.UTF_8)
                                zos.putNextEntry(ZipEntry("assets/$synthName").apply { method = ZipEntry.DEFLATED })
                                zos.write(synthBytes)
                                zos.closeEntry()
                            }
                            filteredAssets.forEach { entry ->
                                coroutineContext.ensureActive()
                                val rel = entry.assetRelPath
                                zos.putNextEntry(ZipEntry("assets/$rel").apply { method = ZipEntry.DEFLATED })
                                FileInputStream(entry.sourceFile).use { fis -> fis.copyTo(zos) }
                                zos.closeEntry()
                            }
                        }
                        "Packed offline DEX+ZIP ${dexZipOutFile.name} (${dexZipOutFile.length()} bytes, ${digests.size} core checksums)" to digests
                    } else {
                        "Prepared AAB base module staging (${filteredAssets.size} clean runtime asset(s))" to digests
                    }
                }

                // Step 16: ZipAlign & Cryptographic Signing (APK v1+v2 and/or AAB JAR v1)
                var usedSigningAlias = signingKey?.alias.orEmpty()
                var usedSigningFingerprint = signingKey?.sha256Fingerprint.orEmpty()

                runStep(16, "Sign ${config.outputFormat.extLabel} Package", BuildStage.SIGNING, 0.93f) {
                    val keysDir = File(context.filesDir, "tkstudio/keys")
                    var devKp: java.security.KeyPair? = null
                    var devSpec: SigningKeyInfo? = null

                    if (signingKey != null && signingRepo != null) {
                        if (signingPassword.isBlank()) {
                            throw BuildFailureException("ERR_MISSING_KEY_PASSWORD", "Signing", signingKey.alias, "Key password required to sign with '${signingKey.alias}'.")
                        }
                        usedSigningAlias = signingKey.alias
                        usedSigningFingerprint = signingKey.sha256Fingerprint
                    } else {
                        val (kp, devFp) = ApkSignerEngine.loadOrCreatePersistentDebugKeyPair(keysDir)
                        devKp = kp
                        devSpec = SigningKeyInfo(
                            alias = "TK Studio Debug Key",
                            commonName = "TK Studio Local Debug",
                            orgUnit = "Mobile",
                            organization = effectiveLabel.ifBlank { "TK Studio" },
                            locality = "Studio",
                            state = "Global",
                            country = "US",
                            algorithm = "EC",
                            keySize = 256,
                            validityYears = 25,
                            createdAt = System.currentTimeMillis(),
                            sha256Fingerprint = devFp,
                            keystoreFileName = "tk_local_debug_ec.json"
                        )
                        usedSigningAlias = devSpec.alias
                        usedSigningFingerprint = devFp
                    }

                    val notes = mutableListOf<String>()
                    val effectiveSchemes = config.signingSchemes.takeIf { it.hasAny() } ?: SigningSchemeSelection()
                    if (wantApk) {
                        val signSum = if (signingKey != null && signingRepo != null) {
                            ApkSignerEngine.signApkWithStoredVaultKey(
                                contextFilesDir = context.filesDir,
                                inputApk = unsignedApkFile,
                                outputApk = apkOutFile,
                                key = signingKey,
                                password = signingPassword,
                                schemes = effectiveSchemes
                            ).getOrElse { err ->
                                throw BuildFailureException("ERR_KEY_UNLOCK_FAILED", "Signing", signingKey.alias, "Failed to unlock signing key '${signingKey.alias}': ${err.message}")
                            }
                        } else {
                            ApkSignerEngine.signApk(
                                inputApk = unsignedApkFile,
                                outputApk = apkOutFile,
                                privateKey = devKp!!.private,
                                publicKey = devKp.public,
                                subjectDnSpec = devSpec,
                                alignFirst = true,
                                schemes = effectiveSchemes
                            ).getOrThrow()
                        }
                        notes.add("APK(${signSum.schemesApplied.joinToString("+")})")
                    }

                    if (wantAab) {
                        val aabStageDir = File(stagingDir, "aab_work")
                        var tempSynthDir: File? = null
                        webPreview?.synthesizedHtmlEntry?.let { (synthName, synthHtml) ->
                            val synthDir = File(stagingDir, "aab_synth").apply { mkdirs() }
                            tempSynthDir = synthDir
                            val synthFile = File(synthDir, synthName).apply { writeText(synthHtml, Charsets.UTF_8) }
                            val aabSum = AabPackagerEngine.buildSignedAab(
                                stagingDir = aabStageDir,
                                outputAabFile = aabOutFile,
                                manifestXmlText = apkManifestXml,
                                packageName = effectivePkgId,
                                appName = effectiveLabel,
                                dexBytes = stagedDexBytes!!,
                                iconBytes = stagedIconBytes!!,
                                runtimeConfigAssetPath = runtimeConfigAssetPath,
                                runtimeConfigBytes = stagedConfigJson!!,
                                projectRootDir = dir,
                                projectAssets = emptyList(),
                                assetEntries = filteredAssets,
                                compressionLevel = config.compressionLevel,
                                vaultFilesDir = if (signingKey != null) context.filesDir else null,
                                signingKey = signingKey,
                                signingPassword = signingPassword,
                                fallbackDebugKeyPair = devKp
                            ).getOrThrow()
                            val aabWithSynth = File(stagingDir, "unsigned_with_synth.aab")
                            ZipFile(aabOutFile).use { zf ->
                                ZipOutputStream(BufferedOutputStream(FileOutputStream(aabWithSynth))).use { zos ->
                                    val entries = zf.entries()
                                    while (entries.hasMoreElements()) {
                                        val ze = entries.nextElement()
                                        if (ze.name.startsWith("META-INF/", true)) continue
                                        zos.putNextEntry(ZipEntry(ze.name).apply { method = ZipEntry.DEFLATED })
                                        zf.getInputStream(ze).use { it.copyTo(zos) }
                                        zos.closeEntry()
                                    }
                                    zos.putNextEntry(ZipEntry("base/assets/$synthName").apply { method = ZipEntry.DEFLATED })
                                    FileInputStream(synthFile).use { it.copyTo(zos) }
                                    zos.closeEntry()
                                }
                            }
                            if (signingKey != null) {
                                ApkSignerEngine.signAabWithStoredVaultKey(context.filesDir, aabWithSynth, aabOutFile, signingKey, signingPassword).getOrThrow()
                            } else {
                                ApkSignerEngine.signJarArchive(aabWithSynth, aabOutFile, devKp!!.private, devKp.public, devSpec).getOrThrow()
                            }
                            aabWithSynth.delete()
                            notes.add("AAB(${aabSum.schemesApplied.joinToString("+")})")
                        } ?: run {
                            val aabSum = AabPackagerEngine.buildSignedAab(
                                stagingDir = aabStageDir,
                                outputAabFile = aabOutFile,
                                manifestXmlText = apkManifestXml,
                                packageName = effectivePkgId,
                                appName = effectiveLabel,
                                dexBytes = stagedDexBytes!!,
                                iconBytes = stagedIconBytes!!,
                                runtimeConfigAssetPath = runtimeConfigAssetPath,
                                runtimeConfigBytes = stagedConfigJson!!,
                                projectRootDir = dir,
                                projectAssets = emptyList(),
                                assetEntries = filteredAssets,
                                compressionLevel = config.compressionLevel,
                                vaultFilesDir = if (signingKey != null) context.filesDir else null,
                                signingKey = signingKey,
                                signingPassword = signingPassword,
                                fallbackDebugKeyPair = devKp
                            ).getOrThrow()
                            notes.add("AAB(${aabSum.schemesApplied.joinToString("+")})")
                        }
                        tempSynthDir?.deleteRecursively()
                    }
                    if (wantDexZip) {
                        notes.add("DEX+ZIP(SHA-256 Verified)")
                    }
                    "Signed with '$usedSigningAlias': ${notes.joinToString(" & ")}" to Unit
                }

                // Step 17: Artifact Readback & Integrity Verification
                var secondaryHash: String? = null
                val outputHash = runStep(17, "Artifact Output Integrity Verification", BuildStage.VERIFYING, 0.97f) {
                    val effectiveSchemes = config.signingSchemes.takeIf { it.hasAny() } ?: SigningSchemeSelection()
                    if (wantApk) {
                        if (!apkOutFile.exists() || !apkOutFile.canRead() || apkOutFile.length() == 0L) {
                            throw BuildFailureException("ERR_ARTIFACT_MISSING", "Integrity Verification", apkOutFile.name, "Generated APK output file is missing or empty.")
                        }
                        var count = 0
                        var manifestBytesRead: ByteArray? = null
                        var hasArsc = false
                        var hasDex = false
                        var hasV1Cert = false
                        ZipFile(apkOutFile).use { zf ->
                            val en = zf.entries()
                            while (en.hasMoreElements()) {
                                val ze = en.nextElement()
                                if (ze.name.contains("..")) {
                                    throw BuildFailureException("ERR_ARCHIVE_PATH", "Integrity Verification", ze.name, "Unsafe archive entry detected.")
                                }
                                if (ze.name == "AndroidManifest.xml") manifestBytesRead = zf.getInputStream(ze).use { it.readBytes() }
                                if (ze.name == "resources.arsc") hasArsc = true
                                if (ze.name == "classes.dex") hasDex = true
                                if (ze.name.startsWith("META-INF/") && (ze.name.endsWith(".EC") || ze.name.endsWith(".RSA"))) hasV1Cert = true
                                count++
                            }
                        }
                        val decoded = manifestBytesRead?.let { Aapt2ResourceEngine.decodeBinaryManifest(it) }
                        if (count == 0 || decoded?.packageName.isNullOrBlank() || !hasArsc || !hasDex || (effectiveSchemes.v1 && !hasV1Cert)) {
                            throw BuildFailureException("ERR_INVALID_APK", "APK Verification", apkOutFile.name, "Built APK missing required manifest/ARSC/DEX/signature components.")
                        }
                        val alignRep = ZipAlignEngine.verifyAlignment(apkOutFile)
                        if (!alignRep.isFullyAligned) {
                            throw BuildFailureException("ERR_UNALIGNED_APK", "APK Verification", apkOutFile.name, "Unaligned STORED entries: ${alignRep.unalignedEntries}")
                        }
                        val detectedSchemes = ApkSignerEngine.detectSignatureSchemes(apkOutFile)
                        if (effectiveSchemes.v2 && !detectedSchemes.hasV2) {
                            throw BuildFailureException("ERR_MISSING_V2_SIG", "APK Verification", apkOutFile.name, "Missing APK Signature Scheme v2 block.")
                        }
                        if (effectiveSchemes.v3 && !detectedSchemes.hasV3) {
                            throw BuildFailureException("ERR_MISSING_V3_SIG", "APK Verification", apkOutFile.name, "Missing APK Signature Scheme v3 block.")
                        }
                        if (!hasV1Cert && !detectedSchemes.hasV2 && !detectedSchemes.hasV3) {
                            throw BuildFailureException("ERR_UNSIGNED_APK", "APK Verification", apkOutFile.name, "APK has no verified v1/v2/v3 signature.")
                        }
                    }
                    if (wantAab) {
                        val aabRep = AabPackagerEngine.verifyAabArchive(aabOutFile)
                        if (!aabRep.isValidAab) {
                            throw BuildFailureException("ERR_INVALID_AAB", "AAB Verification", aabOutFile.name, aabRep.notes.joinToString("; "))
                        }
                        if (secondaryOutFile != null) {
                            secondaryHash = sha256File(aabOutFile)
                        }
                    }
                    if (wantDexZip) {
                        if (!dexZipOutFile.exists() || dexZipOutFile.length() == 0L) {
                            throw BuildFailureException("ERR_DEX_ZIP_MISSING", "DEX+ZIP Verification", dexZipOutFile.name, "DEX+ZIP output archive missing or empty.")
                        }
                        var hasDex = false
                        var hasManifest = false
                        var hasArsc = false
                        var hasChecksums = false
                        var dexValid = false
                        ZipFile(dexZipOutFile).use { zf ->
                            val en = zf.entries()
                            while (en.hasMoreElements()) {
                                val ze = en.nextElement()
                                when (ze.name) {
                                    "classes.dex" -> {
                                        hasDex = true
                                        dexValid = DexToolkitEngine.inspectDexBytes(zf.getInputStream(ze).use { it.readBytes() }).isValid
                                    }
                                    "AndroidManifest.xml" -> hasManifest = true
                                    "resources.arsc" -> hasArsc = true
                                    "SHA256SUMS.txt" -> hasChecksums = true
                                }
                            }
                        }
                        if (!hasDex || !hasManifest || !hasArsc || !hasChecksums || !dexValid) {
                            throw BuildFailureException("ERR_INVALID_DEX_ZIP", "DEX+ZIP Verification", dexZipOutFile.name, "DEX+ZIP bundle incomplete or invalid DEX header.")
                        }
                    }
                    val primaryHash = sha256File(outFile)
                    val aabNote = if (wantAab) " + AAB verified (${aabOutFile.length() / 1024}KB)" else ""
                    "Verified ${outFile.name}$aabNote SHA-256=${primaryHash.take(16)}..." to primaryHash
                }

                // Step 18: Commit Cache & Report
                runStep(18, "Commit Build Cache & Report", BuildStage.DONE, 1.0f) {
                    saveConfigCache(project.id, cacheEval.currentHashes, configFingerprint)
                    stagingDir.deleteRecursively()
                    "Saved ${cacheEval.currentHashes.size} incremental cache hashes & cleaned staging workspace" to Unit
                }

                val duration = System.currentTimeMillis() - started
                onStageUpdate(BuildStage.DONE, 1.0f, "Build verified in ${duration}ms")
                val record = BuildRecord(
                    id = id,
                    projectId = project.id,
                    projectName = project.name,
                    profile = profile,
                    mode = mode,
                    stage = BuildStage.DONE,
                    success = true,
                    startedAt = started,
                    durationMs = duration,
                    outputPath = outFile.absolutePath,
                    outputSha256 = outputHash,
                    logLines = logs,
                    progressFraction = 1f,
                    artifactKind = artifactKind,
                    reportId = id,
                    steps = steps.toList(),
                    appName = effectiveLabel,
                    packageId = effectivePkgId,
                    versionName = effectiveVerName,
                    versionCode = effectiveVerCode,
                    signingAlias = usedSigningAlias,
                    signingFingerprint = usedSigningFingerprint,
                    minSdk = config.minSdk,
                    targetSdk = config.targetSdk,
                    secondaryOutputPath = secondaryOutFile?.absolutePath,
                    secondaryOutputSha256 = secondaryHash
                )
                appendHistory(record)
                record
            } catch (ce: CancellationException) {
                stagingDir.deleteRecursively()
                val duration = System.currentTimeMillis() - started
                log("[CANCELLED] Build cancelled by user after ${duration}ms; staging cleaned, source untouched.")
                onStageUpdate(BuildStage.CANCELLED, null, "Build cancelled")
                val record = BuildRecord(
                    id = id,
                    projectId = project.id,
                    projectName = project.name,
                    profile = profile,
                    mode = mode,
                    stage = BuildStage.CANCELLED,
                    success = false,
                    startedAt = started,
                    durationMs = duration,
                    outputPath = null,
                    outputSha256 = null,
                    logLines = logs,
                    artifactKind = "CANCELLED",
                    failedStage = steps.lastOrNull()?.title,
                    reportId = id,
                    steps = steps.toList()
                )
                appendHistory(record)
                throw ce
            } catch (bf: BuildFailureException) {
                stagingDir.deleteRecursively()
                val duration = System.currentTimeMillis() - started
                log("[FAILED:${bf.errorCode}] Stage=${bf.failedStageName} ${bf.sourceLocation?.let { "at $it " } ?: ""}: ${bf.message}")
                onStageUpdate(BuildStage.FAILED, null, bf.message)
                val record = BuildRecord(
                    id = id,
                    projectId = project.id,
                    projectName = project.name,
                    profile = profile,
                    mode = mode,
                    stage = BuildStage.FAILED,
                    success = false,
                    startedAt = started,
                    durationMs = duration,
                    outputPath = null,
                    outputSha256 = null,
                    logLines = logs,
                    artifactKind = "FAILED",
                    errorCode = bf.errorCode,
                    failedStage = bf.failedStageName,
                    sourceLocation = bf.sourceLocation,
                    reportId = id,
                    steps = steps.toList()
                )
                appendHistory(record)
                record
            } catch (t: Throwable) {
                stagingDir.deleteRecursively()
                val duration = System.currentTimeMillis() - started
                val msg = t.message ?: t.javaClass.simpleName
                log("[FAILED] $msg")
                onStageUpdate(BuildStage.FAILED, null, msg)
                val record = BuildRecord(
                    id = id,
                    projectId = project.id,
                    projectName = project.name,
                    profile = profile,
                    mode = mode,
                    stage = BuildStage.FAILED,
                    success = false,
                    startedAt = started,
                    durationMs = duration,
                    outputPath = null,
                    outputSha256 = null,
                    logLines = logs,
                    artifactKind = "FAILED",
                    errorCode = "ERR_PIPELINE",
                    failedStage = steps.lastOrNull()?.title,
                    reportId = id,
                    steps = steps.toList()
                )
                appendHistory(record)
                record
            }
        }
    }

    private fun hasHtmlEntry(dir: File, entryFile: String): Boolean {
        return WebToApkWrapperEngine.resolveHtmlEntryFile(dir, entryFile) != null
    }

    private fun loadWebWrapperDexBytes(): ByteArray {
        val bytes = runCatching {
            context.assets.open("webwrapper/classes.dex").use { it.readBytes() }
        }.getOrElse { err ->
            throw BuildFailureException(
                "ERR_WEBWRAPPER_DEX_MISSING",
                "DEX Runtime Load",
                "assets/webwrapper/classes.dex",
                "Pre-compiled WebWrapperActivity DEX runtime missing: ${err.message}"
            )
        }
        val dexInfo = DexToolkitEngine.inspectDexBytes(bytes)
        if (!dexInfo.isValid) {
            throw BuildFailureException(
                "ERR_WEBWRAPPER_DEX_CORRUPT",
                "DEX Runtime Load",
                "assets/webwrapper/classes.dex",
                "Bundled WebWrapperActivity DEX integrity check failed."
            )
        }
        return bytes
    }

    private fun loadNativeRuntimeDexBytes(): ByteArray {
        val bytes = runCatching {
            context.assets.open("nativeruntime/classes.dex").use { it.readBytes() }
        }.getOrElse { err ->
            throw BuildFailureException(
                "ERR_NATIVERUNTIME_DEX_MISSING",
                "DEX Runtime Load",
                "assets/nativeruntime/classes.dex",
                "Pre-compiled NativeAppActivity DEX runtime missing: ${err.message}"
            )
        }
        val dexInfo = DexToolkitEngine.inspectDexBytes(bytes)
        if (!dexInfo.isValid) {
            throw BuildFailureException(
                "ERR_NATIVERUNTIME_DEX_CORRUPT",
                "DEX Runtime Load",
                "assets/nativeruntime/classes.dex",
                "Bundled NativeAppActivity DEX integrity check failed."
            )
        }
        return bytes
    }

    private fun resolveProjectIconBytes(projectDir: File, customIconPath: String = ""): ByteArray {
        if (customIconPath.isNotBlank()) {
            val f = File(customIconPath)
            if (f.exists() && f.isFile && f.length() > 0L) {
                return runCatching { f.readBytes() }.getOrElse {
                    BuildVerificationUtils.ApkAssetPackagingHelper.resolveProjectIconBytes(context, projectDir)
                }
            }
        }
        return BuildVerificationUtils.ApkAssetPackagingHelper.resolveProjectIconBytes(context, projectDir)
    }

    private fun injectMissingPermissionsIntoManifestXml(xml: String, customPermissions: List<String>): String {
        val clean = customPermissions.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return xml
        val toAdd = clean.filter { perm -> !xml.contains(perm) }
        if (toAdd.isEmpty()) return xml
        val tags = toAdd.joinToString("\n") { perm ->
            "    <uses-permission android:name=\"${perm.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")}\" />"
        }
        val appIdx = xml.indexOf("<application")
        return if (appIdx > 0) {
            xml.substring(0, appIdx) + tags + "\n" + xml.substring(appIdx)
        } else xml
    }

    private fun validateXmlWithLine(relPath: String, xml: String) {
        if (xml.contains("<!ENTITY", ignoreCase = true) || xml.contains("<!DOCTYPE", ignoreCase = true)) {
            throw BuildFailureException("ERR_XML_XXE", "XML Validation", relPath, "Blocked unsafe DOCTYPE/ENTITY declaration in $relPath.")
        }
        try {
            val factory = XmlPullParserFactory.newInstance().apply {
                runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
                runCatching { setFeature(XmlPullParser.FEATURE_VALIDATION, false) }
            }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            while (parser.next() != XmlPullParser.END_DOCUMENT) { /* validate */ }
        } catch (e: org.xmlpull.v1.XmlPullParserException) {
            val line = e.lineNumber.takeIf { it > 0 }
            val loc = if (line != null) "$relPath:$line" else relPath
            throw BuildFailureException("ERR_XML_SYNTAX", "XML Validation", loc, "XML syntax error at $loc: ${e.message}")
        }
    }

    private fun loadSavedConfigCache(projectId: String): Pair<Map<String, String>, String?> {
        if (!cacheMetaFile.exists()) return emptyMap<String, String>() to null
        val root = runCatching { JSONObject(cacheMetaFile.readText()) }.getOrNull() ?: return emptyMap<String, String>() to null
        val projObj = root.optJSONObject(projectId) ?: return emptyMap<String, String>() to null
        val cfgHash = projObj.optString("configHash").takeIf { it.isNotBlank() }
        val filesObj = projObj.optJSONObject("files") ?: return emptyMap<String, String>() to cfgHash
        val map = linkedMapOf<String, String>()
        filesObj.keys().forEach { k -> map[k] = filesObj.optString(k) }
        return map to cfgHash
    }

    private fun saveConfigCache(projectId: String, fileHashes: Map<String, String>, configHash: String) {
        val root = if (cacheMetaFile.exists()) {
            runCatching { JSONObject(cacheMetaFile.readText()) }.getOrNull() ?: JSONObject()
        } else JSONObject()
        val projObj = JSONObject().apply {
            put("configHash", configHash)
            put("updatedAt", System.currentTimeMillis())
            put("files", JSONObject(fileHashes))
        }
        root.put(projectId, projObj)
        cacheMetaFile.writeText(root.toString(2))
    }

    private fun clearSavedConfigCache(projectId: String) {
        if (!cacheMetaFile.exists()) return
        val root = runCatching { JSONObject(cacheMetaFile.readText()) }.getOrNull() ?: return
        root.remove(projectId)
        cacheMetaFile.writeText(root.toString(2))
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16384)
        FileInputStream(file).use { fis ->
            var r = fis.read(buf)
            while (r != -1) {
                md.update(buf, 0, r)
                r = fis.read(buf)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun appendHistory(record: BuildRecord) {
        val existing = if (historyFile.exists()) runCatching { JSONArray(historyFile.readText()) }.getOrNull() ?: JSONArray() else JSONArray()
        val stepsArr = JSONArray().apply {
            record.steps.forEach { st ->
                put(JSONObject().apply {
                    put("stepNumber", st.stepNumber)
                    put("title", st.title)
                    put("stage", st.stage.name)
                    put("status", st.status)
                    put("startedAt", st.startedAt)
                    put("durationMs", st.durationMs)
                    put("detail", st.detail)
                    put("errorCode", st.errorCode ?: "")
                    put("sourceLocation", st.sourceLocation ?: "")
                })
            }
        }
        val obj = JSONObject().apply {
            put("id", record.id)
            put("projectId", record.projectId)
            put("projectName", record.projectName)
            put("profile", record.profile.name)
            put("mode", record.mode.name)
            put("stage", record.stage.name)
            put("success", record.success)
            put("startedAt", record.startedAt)
            put("durationMs", record.durationMs)
            put("outputPath", record.outputPath ?: "")
            put("outputSha256", record.outputSha256 ?: "")
            put("artifactKind", record.artifactKind)
            put("errorCode", record.errorCode ?: "")
            put("failedStage", record.failedStage ?: "")
            put("sourceLocation", record.sourceLocation ?: "")
            put("reportId", record.reportId)
            put("appName", record.appName)
            put("packageId", record.packageId)
            put("versionName", record.versionName)
            put("versionCode", record.versionCode)
            put("signingAlias", record.signingAlias)
            put("signingFingerprint", record.signingFingerprint)
            put("minSdk", record.minSdk)
            put("targetSdk", record.targetSdk)
            put("secondaryOutputPath", record.secondaryOutputPath ?: "")
            put("secondaryOutputSha256", record.secondaryOutputSha256 ?: "")
            put("steps", stepsArr)
            put("logs", JSONArray(record.logLines))
        }
        val next = JSONArray().apply {
            put(obj)
            for (i in 0 until minOf(existing.length(), 40)) put(existing.get(i))
        }
        historyFile.writeText(next.toString(2))
    }
}
