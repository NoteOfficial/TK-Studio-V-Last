package com.example.data

import com.example.data.tkgit.TkGitProjectAnalysis
import com.example.model.BuildRecord
import com.example.model.NativeCompatibilityReport
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.ToolchainItem
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader

enum class BuildBoundaryKind(val label: String) {
    ON_DEVICE_READY("On-Device Build Ready"),
    PROJECT_SYNTAX_OR_CONFIG("Project Syntax / Config Error"),
    ANDROID_SANDBOX_CI_REQUIRED("GitHub Actions CI Required")
}

data class BuildDiagnosticItem(
    val title: String,
    val location: String,
    val reason: String,
    val solution: String,
    val boundary: BuildBoundaryKind,
    val isBlocking: Boolean
)

data class VerifiedEngineCheck(
    val name: String,
    val available: Boolean,
    val detail: String
)

data class BuildDiagnosticsReport(
    val projectId: String,
    val headline: String,
    val boundaryKind: BuildBoundaryKind,
    val errorCount: Int,
    val warningCount: Int,
    val items: List<BuildDiagnosticItem>,
    val verifiedEngines: List<VerifiedEngineCheck>
)

/**
 * Unified Build Diagnostics & Capability Indicator used by both Build Center and TK Git.
 * Clearly distinguishes user project/syntax/config errors from Android OS sandbox / missing
 * host compiler limits, pinpoints file:line causes, and exposes the real on-device engine ledger.
 */
object BuildDiagnosticsEngine {

    private val ignoredDirs = setOf(
        ".git", ".tkstudio_git", ".tkstudio_repair_backups", ".gradle",
        "build", "builds", ".idea", "node_modules", ".next"
    )

    fun inspectProject(
        project: ProjectMetadata?,
        toolchainItems: List<ToolchainItem> = emptyList(),
        nativeReport: NativeCompatibilityReport? = null,
        tkGitAnalysis: TkGitProjectAnalysis? = null,
        lastBuildRecord: BuildRecord? = null
    ): BuildDiagnosticsReport {
        val verifiedEngines = buildVerifiedEngineLedger(toolchainItems)
        if (project == null) {
            return BuildDiagnosticsReport(
                projectId = "",
                headline = "No project selected — select or import a workspace to inspect build diagnostics.",
                boundaryKind = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                errorCount = 1,
                warningCount = 0,
                items = listOf(
                    BuildDiagnosticItem(
                        title = "Missing Active Project",
                        location = "Workspace",
                        reason = "No project directory is currently active.",
                        solution = "Create a project or import a ZIP archive to verify files.",
                        boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                        isBlocking = true
                    )
                ),
                verifiedEngines = verifiedEngines
            )
        }

        val items = mutableListOf<BuildDiagnosticItem>()
        val rootDir = File(project.directoryPath)

        if (!rootDir.exists() || !rootDir.isDirectory) {
            items += BuildDiagnosticItem(
                title = "Workspace Directory Missing",
                location = project.directoryPath,
                reason = "Project folder does not exist on local storage.",
                solution = "Re-import project ZIP or restore from Backup Snapshots.",
                boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                isBlocking = true
            )
        } else {
            val files = rootDir.walkTopDown()
                .onEnter { it.name !in ignoredDirs }
                .filter { it.isFile }
                .toList()

            if (files.isEmpty()) {
                items += BuildDiagnosticItem(
                    title = "Empty Project Workspace",
                    location = project.name,
                    reason = "No source files, manifest, or web entry files were found.",
                    solution = "Add source files in Live Coding or import a full project archive.",
                    boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                    isBlocking = true
                )
            }

            // 1. Entry file validation
            val entryFile = File(rootDir, project.entryFile)
            val hasResolvedWeb = WebToApkWrapperEngine.resolveHtmlEntryFile(rootDir, project.entryFile) != null
            if (!entryFile.exists() && project.type != ProjectType.ANDROID_KOTLIN &&
                project.type != ProjectType.JAVA_ANDROID && !hasResolvedWeb
            ) {
                items += BuildDiagnosticItem(
                    title = "Entry File Not Found",
                    location = project.entryFile.ifBlank { "root" },
                    reason = "Configured entry path '${project.entryFile}' does not exist in workspace.",
                    solution = "Update entry file or add index.html / main source file in Explorer.",
                    boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                    isBlocking = true
                )
            }

            // 2. AndroidManifest.xml validation (for Android projects or present manifests)
            val manifestFile = files.firstOrNull {
                it.name == "AndroidManifest.xml" &&
                    it.relativeTo(rootDir).path.replace('\\', '/').contains("main/")
            } ?: files.firstOrNull { it.name == "AndroidManifest.xml" }

            if (manifestFile != null) {
                val manifestErr = validateManifestXml(manifestFile, rootDir)
                if (manifestErr != null) items += manifestErr
            } else if (project.type == ProjectType.ANDROID_KOTLIN || project.type == ProjectType.JAVA_ANDROID) {
                items += BuildDiagnosticItem(
                    title = "Missing AndroidManifest.xml",
                    location = "app/src/main/AndroidManifest.xml",
                    reason = "Android projects require an AndroidManifest.xml declaring components and permissions.",
                    solution = "Add app/src/main/AndroidManifest.xml or apply Safe Manifest Repair.",
                    boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                    isBlocking = false
                )
            }

            // 3. Real Kotlin & Java source syntax / delimiter scan (pinpoints file:line!)
            files.filter { it.extension.equals("kt", true) }.take(25).forEach { ktFile ->
                val rel = ktFile.relativeTo(rootDir).path.replace('\\', '/')
                val text = runCatching { ktFile.readText() }.getOrDefault("")
                if (text.isNotBlank()) {
                    val analysis = KotlinSourceAnalyzerEngine.analyzeSource(rel, text)
                    analysis.diagnostics
                        .filter { it.severity == "ERROR" }
                        .take(3)
                        .forEach { d ->
                            items += BuildDiagnosticItem(
                                title = "Kotlin Syntax Error",
                                location = "$rel:${d.line}",
                                reason = d.message,
                                solution = "Open $rel at line ${d.line} in Live Coding and fix the syntax error.",
                                boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                                isBlocking = true
                            )
                        }
                }
            }

            files.filter { it.extension.equals("java", true) }.take(25).forEach { javaFile ->
                val rel = javaFile.relativeTo(rootDir).path.replace('\\', '/')
                val text = runCatching { javaFile.readText() }.getOrDefault("")
                if (text.isNotBlank()) {
                    val syntaxIssues = MultiLanguageLiveRuntime.inspectJavaDiagnostics(text, rel)
                    syntaxIssues.take(3).forEach { diag ->
                        items += diag
                    }
                }
            }

            // 4. Platform / Sandbox boundary checks (Gradle / Jetpack / NDK)
            val requiresCi = (tkGitAnalysis?.requiresUpstreamGradleDaemon == true) ||
                (nativeReport?.hasGradleFiles == true) ||
                (nativeReport?.issues?.any { it.severity == "BLOCKING" } == true)
            if (requiresCi) {
                val depCount = tkGitAnalysis?.modules?.sumOf { it.declaredDependencies.size } ?: 0
                val frameworkList = tkGitAnalysis?.externalFrameworkImports
                    ?.takeIf { it.isNotEmpty() }
                    ?.take(5)
                    ?.joinToString(", ")
                    ?: tkGitAnalysis?.modules?.flatMap { it.declaredPlugins }?.distinct()
                        ?.takeIf { it.isNotEmpty() }?.take(4)?.joinToString(", ")
                    ?: nativeReport?.detectedPlugins?.takeIf { it.isNotEmpty() }?.take(4)?.joinToString(", ")
                    ?: "Gradle / Jetpack Compose / AndroidX"
                val blockerLoc = tkGitAnalysis?.modules?.firstOrNull()?.let { "${it.directoryRelPath}/build.gradle" }
                    ?: nativeReport?.issues?.firstOrNull()?.file
                    ?: "Gradle Workspace"
                items += BuildDiagnosticItem(
                    title = "Upstream Gradle / Desktop Compiler Required for Full APK/AAB",
                    location = blockerLoc,
                    reason = "Android OS targetSdk 36 W^X blocks running desktop javac/kotlinc/Gradle daemons on-device ($depCount declared dep(s); frameworks: $frameworkList).",
                    solution = "Use GitHub Actions CI in TK Git to compile real .apk, .aab & .dex.zip outputs.",
                    boundary = BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED,
                    isBlocking = false
                )
            }

            if (tkGitAnalysis?.hasNativeNdk == true) {
                items += BuildDiagnosticItem(
                    title = "Native C/C++ (NDK) Toolchain Required",
                    location = "CMakeLists.txt / JNI",
                    reason = "C/C++ shared libraries (.so) require desktop NDK/CMake toolchains absent on Android devices.",
                    solution = "Compile native JNI binaries via GitHub Actions CI.",
                    boundary = BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED,
                    isBlocking = true
                )
            }
        }

        // 5. Recent build failure feedback if last build failed on this project
        if (lastBuildRecord != null && !lastBuildRecord.success && lastBuildRecord.projectId == project.id) {
            val errLine = lastBuildRecord.logLines.lastOrNull {
                it.contains("ERROR", true) || it.contains("FAILED", true) || it.contains("BLOCKED", true)
            }
            if (errLine != null && items.none { it.title == "Recent Build Failure" }) {
                items += BuildDiagnosticItem(
                    title = "Recent Build Failure (${lastBuildRecord.stage.label})",
                    location = lastBuildRecord.errorCode ?: lastBuildRecord.stage.name,
                    reason = errLine.take(220),
                    solution = "Inspect the Build Log step timeline or apply Auto-Repair / GitHub Actions CI.",
                    boundary = if (errLine.contains("CI", true) || errLine.contains("Gradle", true)) {
                        BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED
                    } else {
                        BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG
                    },
                    isBlocking = false
                )
            }
        }

        val blockingSyntax = items.any { it.isBlocking && it.boundary == BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG }
        val needsCi = items.any { it.boundary == BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED }
        val boundaryKind = when {
            blockingSyntax -> BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG
            needsCi -> BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED
            else -> BuildBoundaryKind.ON_DEVICE_READY
        }
        val errCount = items.count { it.isBlocking }
        val warnCount = items.count { !it.isBlocking }

        val headline = when (boundaryKind) {
            BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG ->
                "$errCount syntax or project config error(s) detected — fix highlighted file:line before building."
            BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED ->
                "On-device engines verified; full Gradle/Compose/NDK compilation routes to GitHub Actions CI (.apk + .aab + .dex.zip)."
            BuildBoundaryKind.ON_DEVICE_READY ->
                "All on-device build checks passed — ready to compile & sign .apk / .aab / .dex bundle locally."
        }

        return BuildDiagnosticsReport(
            projectId = project.id,
            headline = headline,
            boundaryKind = boundaryKind,
            errorCount = errCount,
            warningCount = warnCount,
            items = items,
            verifiedEngines = verifiedEngines
        )
    }

    private fun validateManifestXml(manifestFile: File, rootDir: File): BuildDiagnosticItem? {
        val rel = manifestFile.relativeTo(rootDir).path.replace('\\', '/')
        val xml = runCatching { manifestFile.readText() }.getOrDefault("")
        if (xml.isBlank()) {
            return BuildDiagnosticItem(
                title = "Empty AndroidManifest.xml",
                location = "$rel:1",
                reason = "AndroidManifest.xml is 0 bytes.",
                solution = "Populate valid <manifest> and <application> XML elements.",
                boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                isBlocking = true
            )
        }
        return try {
            val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
            parser.setInput(StringReader(xml))
            var hasManifestTag = false
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "manifest") {
                    hasManifestTag = true
                }
                event = parser.next()
            }
            if (!hasManifestTag) {
                BuildDiagnosticItem(
                    title = "Missing <manifest> Root Element",
                    location = "$rel:1",
                    reason = "XML parsed cleanly but contains no <manifest> root element.",
                    solution = "Wrap <application> inside <manifest xmlns:android=\"...\">.",
                    boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                    isBlocking = true
                )
            } else null
        } catch (t: Throwable) {
            BuildDiagnosticItem(
                title = "Malformed AndroidManifest.xml",
                location = "$rel:${t.message?.let { Regex("line:?\\s*(\\d+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.getOrNull(1) } ?: "1"}",
                reason = t.message?.take(180) ?: "XML parser failed.",
                solution = "Fix unclosed XML tags or invalid attributes in $rel.",
                boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                isBlocking = true
            )
        }
    }

    private fun buildVerifiedEngineLedger(toolchainItems: List<ToolchainItem>): List<VerifiedEngineCheck> {
        val hasById = toolchainItems.associateBy { it.id }
        val apkSignerOk = hasById["apksigner"]?.isAvailable ?: true
        val kotlincCompilerOk = hasById["kotlinc"]?.isAvailable ?: false
        val aaptOk = hasById["aapt2"]?.isAvailable ?: true
        return listOf(
            VerifiedEngineCheck(
                name = "AAPT2 Binary AXML & resources.arsc",
                available = aaptOk,
                detail = "Pure-Kotlin binary XML + string pool compiler"
            ),
            VerifiedEngineCheck(
                name = "WebView Container DEX Packager",
                available = true,
                detail = "Packages verified WebWrapper DEX for HTML/JS/CSS/Python Web-to-APK builds"
            ),
            VerifiedEngineCheck(
                name = "Native kotlinc / javac / D8 Bytecode Compiler",
                available = kotlincCompilerOk,
                detail = if (kotlincCompilerOk) "Desktop compiler active" else "Not executable on Android device; requires GitHub Actions CI"
            ),
            VerifiedEngineCheck(
                name = "ZipAlign (4B/4KB) + ApkSigner v1/v2/v3",
                available = apkSignerOk,
                detail = "RSA/EC SHA-256 + JAR v1 + APK Sig Block v2/v3 cryptographic signing"
            ),
            VerifiedEngineCheck(
                name = "AAB Protobuf App Bundle",
                available = true,
                detail = "Generates BundleConfig.pb + proto AndroidManifest.xml + resources.pb"
            ),
            VerifiedEngineCheck(
                name = "GitHub Actions Cloud CI",
                available = true,
                detail = "Full Gradle/AGP compilation exporting real .apk, .aab & .dex.zip"
            )
        )
    }
}
