package com.example.data

import com.example.model.BuildConfigSpec
import com.example.model.BuildRecord
import com.example.model.BuildRepairIssue
import com.example.model.BuildRepairProposal
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import org.json.JSONTokener
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.util.UUID

data class AutoRepairApplyResult(
    val appliedCount: Int,
    val skippedCount: Int,
    val modifiedFiles: List<String>,
    val updatedConfig: BuildConfigSpec,
    val backupDirPath: String?
)

/**
 * Pure-Kotlin real build error diagnosis and repair engine.
 * Scans project config, AndroidManifest/XML schemas, Android res/ filenames,
 * Kotlin/Java delimiters/strings/comments, JSON syntax, and HTML entry markup,
 * backs up edited files into `.tkstudio_repair_backups/`, and applies deterministic fixes.
 */
object BuildAutoRepairEngine {

    private sealed class RepairAction {
        data class FixConfig(val transform: (BuildConfigSpec) -> BuildConfigSpec) : RepairAction()
        data class CreateStarterFile(val relativePath: String, val content: String) : RepairAction()
        data class RenameResourceFile(val oldRelativePath: String, val newRelativePath: String) : RepairAction()
        data class RewriteFileText(val relativePath: String, val transform: (String) -> String?) : RepairAction()
    }

    private data class PlannedIssue(
        val issue: BuildRepairIssue,
        val action: RepairAction
    )

    private val pkgRegex = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
    private val resNameRegex = Regex("^[a-z0-9_]+$")

    fun diagnoseBuildFailure(
        project: ProjectMetadata,
        config: BuildConfigSpec,
        failedRecord: BuildRecord?,
        errorMessage: String? = null
    ): BuildRepairProposal {
        val errCode = failedRecord?.errorCode ?: "BUILD_DIAGNOSIS"
        val errSummary = errorMessage?.takeIf { it.isNotBlank() }
            ?: failedRecord?.logLines?.lastOrNull { it.contains("[FAILED", ignoreCase = true) }
            ?: failedRecord?.failedStage?.let { "Failed at $it" }
            ?: "Build pipeline reported errors."

        val plans = inspectPlannedRepairs(project, config, errCode).toMutableList()
        if (errCode in setOf("ERR_MISSING_V2_SIG", "ERR_UNALIGNED_APK", "ERR_SIGNING_FAILED") && plans.isEmpty()) {
            plans.add(
                PlannedIssue(
                    issue = BuildRepairIssue(
                        id = "cfg:signing_retry",
                        errorCode = errCode,
                        filePath = "build.config",
                        line = null,
                        problem = "APK signing or ZipAlign integrity check failed ($errCode)",
                        fixSummary = "Reset signing key selection to verified Debug key & enable v2 signing"
                    ),
                    action = RepairAction.FixConfig { c -> c.copy(signingAlias = "") }
                )
            )
        }

        return BuildRepairProposal(
            projectId = project.id,
            projectName = project.name,
            buildErrorCode = errCode,
            buildErrorMessage = errSummary,
            issues = plans.map { it.issue }
        )
    }

    fun applySelectedRepairs(
        project: ProjectMetadata,
        config: BuildConfigSpec,
        proposal: BuildRepairProposal
    ): AutoRepairApplyResult {
        val dir = File(project.directoryPath)
        val selectedIds = proposal.issues.filter { it.selected }.map { it.id }.toSet()
        val allPlans = inspectPlannedRepairs(project, config, proposal.buildErrorCode).toMutableList()
        if ("cfg:signing_retry" in selectedIds && allPlans.none { it.issue.id == "cfg:signing_retry" }) {
            allPlans.add(
                PlannedIssue(
                    issue = BuildRepairIssue(
                        id = "cfg:signing_retry",
                        errorCode = proposal.buildErrorCode,
                        filePath = "build.config",
                        line = null,
                        problem = "APK signing retry",
                        fixSummary = "Reset signing key selection to verified Debug key"
                    ),
                    action = RepairAction.FixConfig { c -> c.copy(signingAlias = "") }
                )
            )
        }
        val selectedPlans = allPlans.filter { it.issue.id in selectedIds }

        var backupDir: File? = null
        fun ensureBackupDir(): File {
            val existing = backupDir
            if (existing != null) return existing
            val created = File(dir, ".tkstudio_repair_backups/repair_${System.currentTimeMillis()}").apply { mkdirs() }
            backupDir = created
            return created
        }

        fun backupFile(relPath: String, src: File) {
            if (!src.isFile) return
            val dst = File(ensureBackupDir(), relPath)
            if (!dst.exists()) {
                dst.parentFile?.mkdirs()
                src.copyTo(dst, overwrite = true)
            }
        }

        var nextConfig = config
        var applied = 0
        val modified = linkedSetOf<String>()

        selectedPlans.forEach { plan ->
            when (val act = plan.action) {
                is RepairAction.FixConfig -> {
                    nextConfig = act.transform(nextConfig)
                    applied++
                    modified.add("build.config")
                }
                is RepairAction.CreateStarterFile -> {
                    val target = File(dir, act.relativePath)
                    if (!target.exists()) {
                        target.parentFile?.mkdirs()
                        target.writeText(act.content)
                        applied++
                        modified.add(act.relativePath)
                    }
                }
                is RepairAction.RenameResourceFile -> {
                    val oldFile = File(dir, act.oldRelativePath)
                    val newFile = File(dir, act.newRelativePath)
                    if (oldFile.isFile) {
                        val resolvedTarget = if (!newFile.exists()) {
                            newFile
                        } else {
                            val stem = newFile.nameWithoutExtension
                            val ext = newFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" } ?: ""
                            File(newFile.parentFile, "${stem}_fixed$ext")
                        }
                        backupFile(act.oldRelativePath, oldFile)
                        resolvedTarget.parentFile?.mkdirs()
                        if (oldFile.renameTo(resolvedTarget)) {
                            applied++
                            modified.add(resolvedTarget.relativeTo(dir).path.replace(File.separatorChar, '/'))
                        }
                    }
                }
                is RepairAction.RewriteFileText -> {
                    val file = File(dir, act.relativePath)
                    if (file.isFile) {
                        val original = runCatching { file.readText() }.getOrNull() ?: return@forEach
                        val updated = act.transform(original) ?: return@forEach
                        if (updated != original) {
                            backupFile(act.relativePath, file)
                            file.writeText(updated)
                            applied++
                            modified.add(act.relativePath)
                        }
                    }
                }
            }
        }

        // Also re-run selected custom matching when selectedIds don't overlap deterministic IDs (fallback by filePath+errorCode)
        if (applied == 0 && selectedIds.isNotEmpty()) {
            val selectedKeys = proposal.issues.filter { it.selected }.map { "${it.errorCode}|${it.filePath}" }.toSet()
            allPlans.filter { "${it.issue.errorCode}|${it.issue.filePath}" in selectedKeys }.forEach { plan ->
                when (val act = plan.action) {
                    is RepairAction.FixConfig -> {
                        nextConfig = act.transform(nextConfig)
                        applied++
                        modified.add("build.config")
                    }
                    is RepairAction.CreateStarterFile -> {
                        val target = File(dir, act.relativePath)
                        if (!target.exists()) {
                            target.parentFile?.mkdirs()
                            target.writeText(act.content)
                            applied++
                            modified.add(act.relativePath)
                        }
                    }
                    is RepairAction.RenameResourceFile -> {
                        val oldFile = File(dir, act.oldRelativePath)
                        val newFile = File(dir, act.newRelativePath)
                        if (oldFile.isFile && !newFile.exists()) {
                            backupFile(act.oldRelativePath, oldFile)
                            if (oldFile.renameTo(newFile)) {
                                applied++
                                modified.add(act.newRelativePath)
                            }
                        }
                    }
                    is RepairAction.RewriteFileText -> {
                        val file = File(dir, act.relativePath)
                        if (file.isFile) {
                            val original = runCatching { file.readText() }.getOrNull() ?: return@forEach
                            val updated = act.transform(original) ?: return@forEach
                            if (updated != original) {
                                backupFile(act.relativePath, file)
                                file.writeText(updated)
                                applied++
                                modified.add(act.relativePath)
                            }
                        }
                    }
                }
            }
        }

        val skipped = (proposal.issues.size - applied).coerceAtLeast(0)
        return AutoRepairApplyResult(
            appliedCount = applied,
            skippedCount = skipped,
            modifiedFiles = modified.toList(),
            updatedConfig = nextConfig,
            backupDirPath = backupDir?.absolutePath
        )
    }

    private fun inspectPlannedRepairs(
        project: ProjectMetadata,
        config: BuildConfigSpec,
        buildErrorCode: String = "BUILD_DIAGNOSIS"
    ): List<PlannedIssue> {
        if (buildErrorCode in setOf("ERR_MISSING_V2_SIG", "ERR_UNALIGNED_APK", "ERR_SIGNING_FAILED")) {
            return listOf(
                PlannedIssue(
                    issue = BuildRepairIssue(
                        id = "cfg:signing_retry",
                        errorCode = buildErrorCode,
                        filePath = "build.config",
                        line = null,
                        problem = "APK signing or ZipAlign integrity check failed ($buildErrorCode)",
                        fixSummary = "Reset signing key selection to verified Debug key & enable v2 signing"
                    ),
                    action = RepairAction.FixConfig { c -> c.copy(signingAlias = "") }
                )
            )
        }
        val dir = File(project.directoryPath)
        val plans = mutableListOf<PlannedIssue>()

        // 1. Package ID validation
        val effectivePkg = config.packageId.ifBlank { "com.tkofficial.app" }
        if (!pkgRegex.matches(effectivePkg)) {
            val cleanSuffix = project.name.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }
            val fixedPkg = "com.tkofficial.$cleanSuffix"
            plans.add(
                PlannedIssue(
                    issue = BuildRepairIssue(
                        id = "cfg:pkg",
                        errorCode = "ERR_BAD_PACKAGE_ID",
                        filePath = "build.config",
                        line = null,
                        problem = "Invalid Android package ID '${config.packageId}'",
                        fixSummary = "Set packageId to '$fixedPkg'"
                    ),
                    action = RepairAction.FixConfig { c -> c.copy(packageId = fixedPkg) }
                )
            )
        }

        // 2. SDK range validation
        if (config.minSdk > config.targetSdk || config.minSdk < 21 || config.targetSdk < 24) {
            val fixedTarget = maxOf(24, config.targetSdk)
            val fixedMin = config.minSdk.coerceIn(21, fixedTarget)
            plans.add(
                PlannedIssue(
                    issue = BuildRepairIssue(
                        id = "cfg:sdk",
                        errorCode = "ERR_SDK_RANGE",
                        filePath = "build.config",
                        line = null,
                        problem = "Invalid SDK range minSdk=${config.minSdk} > targetSdk=${config.targetSdk}",
                        fixSummary = "Set minSdk=$fixedMin, targetSdk=$fixedTarget"
                    ),
                    action = RepairAction.FixConfig { c -> c.copy(minSdk = fixedMin, targetSdk = fixedTarget) }
                )
            )
        }

        // 3. Insecure http:// allowlist in release
        if (config.allowlistDomains.contains("http://")) {
            plans.add(
                PlannedIssue(
                    issue = BuildRepairIssue(
                        id = "cfg:cleartext",
                        errorCode = "ERR_CLEARTEXT_ALLOWLIST",
                        filePath = "build.config",
                        line = null,
                        problem = "Insecure http:// domain found in WebView allowlist",
                        fixSummary = "Upgrade allowlist URLs to https://"
                    ),
                    action = RepairAction.FixConfig { c ->
                        c.copy(allowlistDomains = c.allowlistDomains.replace("http://", "https://"))
                    }
                )
            )
        }

        if (!dir.exists() || !dir.isDirectory) return plans

        val files = dir.walkTopDown()
            .filter { file ->
                if (!file.isFile) return@filter false
                val rel = file.relativeTo(dir).path.replace(File.separatorChar, '/')
                !BuildVerificationUtils.isIgnoredSourcePath(rel)
            }
            .sortedBy { it.relativeTo(dir).path }
            .toList()

        // 4. Empty project starter file
        if (files.isEmpty()) {
            val (rel, starter) = when (project.type) {
                ProjectType.WEB_APP, ProjectType.WEB_TO_APK -> "index.html" to """
                    <!DOCTYPE html>
                    <html>
                    <head><meta charset="utf-8"><title>${project.name}</title></head>
                    <body><h1>${project.name}</h1></body>
                    </html>
                """.trimIndent()
                ProjectType.NEXT_JS -> "src/app/page.tsx" to """
                    export default function HomePage() {
                      return <main className="p-6"><h1>${project.name}</h1></main>;
                    }
                """.trimIndent()
                ProjectType.ANDROID_KOTLIN -> "MainActivity.kt" to """
                    package ${effectivePkg.takeIf { pkgRegex.matches(it) } ?: "com.tkofficial.app"}

                    class MainActivity {
                        fun title(): String = "${project.name}"
                    }
                """.trimIndent()
                ProjectType.JAVA_ANDROID -> "MainActivity.java" to """
                    package ${effectivePkg.takeIf { pkgRegex.matches(it) } ?: "com.tkofficial.app"};

                    public class MainActivity {
                        public static void main(String[] args) {
                            System.out.println("${project.name}");
                        }
                    }
                """.trimIndent()
                ProjectType.PYTHON -> "main.py" to "print(\"${project.name}\")\n"
                ProjectType.BLANK -> "README.md" to "# ${project.name}\n"
            }
            plans.add(
                PlannedIssue(
                    issue = BuildRepairIssue(
                        id = "empty:$rel",
                        errorCode = "ERR_EMPTY_PROJECT",
                        filePath = rel,
                        line = 1,
                        problem = "Project has no source files",
                        fixSummary = "Create starter '$rel'"
                    ),
                    action = RepairAction.CreateStarterFile(rel, starter)
                )
            )
            return plans
        }

        // 5. Resource naming lint fixes under res/
        files.forEach { file ->
            val rel = file.relativeTo(dir).path.replace(File.separatorChar, '/')
            if ((rel.contains("/res/") || rel.startsWith("res/")) && !file.extension.equals("xml", true)) {
                val base = file.nameWithoutExtension.removeSuffix(".9")
                if (!resNameRegex.matches(base)) {
                    val isNinePatch = file.nameWithoutExtension.endsWith(".9")
                    val sanitizedStem = base.lowercase()
                        .replace(Regex("[^a-z0-9_]+"), "_")
                        .trim('_')
                        .ifBlank { "res_asset_${UUID.randomUUID().toString().take(4)}" }
                        .let { if (it.first().isDigit()) "res_$it" else it }
                    val newName = buildString {
                        append(sanitizedStem)
                        if (isNinePatch) append(".9")
                        if (file.extension.isNotBlank()) append(".${file.extension.lowercase()}")
                    }
                    val parentRel = File(rel).parent?.replace('\\', '/')
                    val newRel = if (parentRel.isNullOrBlank()) newName else "$parentRel/$newName"
                    plans.add(
                        PlannedIssue(
                            issue = BuildRepairIssue(
                                id = "res:$rel",
                                errorCode = "ERR_INVALID_RES_NAME",
                                filePath = rel,
                                line = null,
                                problem = "Invalid Android resource filename '${file.name}'",
                                fixSummary = "Rename to '$newName' ([a-z0-9_])"
                            ),
                            action = RepairAction.RenameResourceFile(rel, newRel)
                        )
                    )
                }
            }
        }

        // 6. Per-file syntax & manifest repairs
        files.forEach { file ->
            val rel = file.relativeTo(dir).path.replace(File.separatorChar, '/')
            val ext = file.extension.lowercase()
            val text = runCatching { file.readText() }.getOrNull() ?: return@forEach

            when (ext) {
                "xml" -> {
                    val xmlIssue = diagnoseXml(rel, text)
                    if (xmlIssue != null) plans.add(xmlIssue)
                }
                "kt", "java" -> {
                    val ktIssue = diagnoseKotlinOrJava(rel, text)
                    if (ktIssue != null) plans.add(ktIssue)
                }
                "json" -> {
                    val lower = rel.lowercase()
                    val isJsoncConfig = lower.endsWith("tsconfig.json") ||
                        lower.endsWith("jsconfig.json") ||
                        lower.contains(".eslintrc")
                    if (!isJsoncConfig) {
                        val jsonIssue = diagnoseJson(rel, text)
                        if (jsonIssue != null) plans.add(jsonIssue)
                    }
                }
                "html", "htm" -> {
                    if (!text.contains("<", ignoreCase = true)) {
                        plans.add(
                            PlannedIssue(
                                issue = BuildRepairIssue(
                                    id = "html:$rel",
                                    errorCode = "ERR_HTML_EMPTY",
                                    filePath = rel,
                                    line = 1,
                                    problem = "HTML file lacks markup tags",
                                    fixSummary = "Wrap content in valid HTML5 <html><body> template"
                                ),
                                action = RepairAction.RewriteFileText(rel) { src ->
                                    if (src.contains("<", ignoreCase = true)) null
                                    else """
                                        <!DOCTYPE html>
                                        <html>
                                        <head><meta charset="utf-8"><title>${project.name}</title></head>
                                        <body>
                                        ${src.trim()}
                                        </body>
                                        </html>
                                    """.trimIndent()
                                }
                            )
                        )
                    }
                }
            }
        }

        return plans
    }

    private fun diagnoseXml(relPath: String, content: String): PlannedIssue? {
        val hasXxe = content.contains("<!DOCTYPE", ignoreCase = true) || content.contains("<!ENTITY", ignoreCase = true)
        val xmlParseError = parseXmlError(content)
        val isManifest = relPath.endsWith("AndroidManifest.xml", ignoreCase = true)
        val needsExportedPatch = isManifest &&
            Regex("""<(activity|service|receiver)(?![^>]*android:exported)[^>]*>[\s\S]*?<intent-filter>""")
                .containsMatchIn(content)

        if (!hasXxe && xmlParseError == null && !needsExportedPatch) {
            return null
        }

        val repairedPreview = repairXmlContent(content, isManifest) ?: return null
        if (repairedPreview == content) return null

        val errCode = if (hasXxe) "ERR_XML_XXE" else "ERR_XML_SYNTAX"
        val problem = when {
            hasXxe -> "Unsafe <!DOCTYPE>/<!ENTITY> declaration"
            xmlParseError != null -> "XML syntax error: ${xmlParseError.second}"
            else -> "Missing android:exported attribute on intent-filter component"
        }
        val fixDesc = buildList {
            if (hasXxe) add("Remove unsafe DOCTYPE/ENTITY")
            if (xmlParseError != null) add("Escape stray '&' and balance unclosed XML tags")
            if (needsExportedPatch) add("Add android:exported to intent-filter components")
        }.joinToString("; ")

        return PlannedIssue(
            issue = BuildRepairIssue(
                id = "xml:$relPath",
                errorCode = errCode,
                filePath = relPath,
                line = xmlParseError?.first ?: 1,
                problem = problem,
                fixSummary = fixDesc
            ),
            action = RepairAction.RewriteFileText(relPath) { cur ->
                repairXmlContent(cur, isManifest)
            }
        )
    }

    private fun parseXmlError(xml: String): Pair<Int?, String>? {
        return try {
            val factory = XmlPullParserFactory.newInstance().apply {
                runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
                runCatching { setFeature(XmlPullParser.FEATURE_VALIDATION, false) }
            }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            while (parser.next() != XmlPullParser.END_DOCUMENT) { /* validate */ }
            null
        } catch (e: org.xmlpull.v1.XmlPullParserException) {
            (e.lineNumber.takeIf { it > 0 }) to (e.message ?: "Malformed XML")
        }
    }

    internal fun repairXmlContent(raw: String, isManifest: Boolean): String? {
        var text = raw
            .replace(Regex("""<!DOCTYPE[^>]*>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<!ENTITY[^>]*>""", RegexOption.IGNORE_CASE), "")

        // Escape bare ampersands not already part of XML entity
        text = text.replace(Regex("""&(?!(?:amp|lt|gt|quot|apos|#\d+|#x[0-9a-fA-F]+);)"""), "&amp;")

        // Repair missing '>' right before next '<' on broken open tags if unambiguous
        text = text.replace(Regex("""(<[A-Za-z_:][A-Za-z0-9_.:-]*\b[^>]*?)\r?\n(\s*<)""")) { m ->
            val head = m.groupValues[1]
            if (!head.endsWith(">") && head.endsWith("\"") && head.indexOf('<', startIndex = 1) < 0) {
                "${head}>\n${m.groupValues[2]}"
            } else m.value
        }

        // Track open/close XML tags and close any trailing unclosed tags cleanly
        val openTags = ArrayDeque<String>()
        val tagRegex = Regex("""<(/)?([A-Za-z_:][A-Za-z0-9_.:-]*)([^>]*)>""")
        tagRegex.findAll(text).forEach { m ->
            val full = m.value
            if (full.startsWith("<?") || full.startsWith("<!--") || full.startsWith("<!")) return@forEach
            val isClosing = m.groupValues[1] == "/"
            val name = m.groupValues[2]
            val attrs = m.groupValues[3]
            val isSelfClosing = attrs.trimEnd().endsWith("/")
            if (!isClosing && !isSelfClosing) {
                openTags.addLast(name)
            } else if (isClosing) {
                val idx = openTags.lastIndexOf(name)
                if (idx >= 0) {
                    while (openTags.size > idx) openTags.removeLast()
                }
            }
        }
        if (openTags.isNotEmpty()) {
            val sb = StringBuilder(text.trimEnd())
            while (openTags.isNotEmpty()) {
                sb.append("\n</").append(openTags.removeLast()).append(">")
            }
            text = sb.toString()
        }

        if (isManifest) {
            if (Regex("""<(activity|service|receiver)(?![^>]*android:exported)[^>]*>[\s\S]*?<intent-filter>""").containsMatchIn(text)) {
                text = text.replace(
                    Regex("""(<(activity|service|receiver))((?![^>]*android:exported)[^>]*>)([\s\S]*?<intent-filter>[\s\S]*?</\2>)""")
                ) { m ->
                    val prefix = m.groupValues[1]
                    val tagRest = m.groupValues[3]
                    val body = m.groupValues[4]
                    val isLauncher = body.contains("android.intent.action.MAIN")
                    "$prefix android:exported=\"$isLauncher\"$tagRest$body"
                }
            }
        }

        if (text.contains("<!DOCTYPE", ignoreCase = true) || text.contains("<!ENTITY", ignoreCase = true)) return null
        return if (parseXmlError(text) == null) text else null
    }

    private fun diagnoseKotlinOrJava(relPath: String, content: String): PlannedIssue? {
        val analysis = KotlinSourceAnalyzerEngine.analyzeSource(relPath, content)
        val errors = analysis.diagnostics.filter { it.severity == "ERROR" }
        if (errors.isEmpty()) return null

        val repaired = repairKotlinOrJavaContent(relPath, content) ?: return null
        if (repaired == content) return null

        val first = errors.first()
        val fixDesc = if (errors.size == 1) {
            "Repair ${first.message} (${errors.size} syntax issue)"
        } else {
            "Auto-balance ${errors.size} delimiter/literal syntax error(s) (starting at line ${first.line})"
        }
        return PlannedIssue(
            issue = BuildRepairIssue(
                id = "kt:$relPath",
                errorCode = "ERR_KOTLIN_SYNTAX",
                filePath = relPath,
                line = first.line,
                problem = "${first.message} (line ${first.line}, col ${first.column})",
                fixSummary = fixDesc
            ),
            action = RepairAction.RewriteFileText(relPath) { cur ->
                repairKotlinOrJavaContent(relPath, cur)
            }
        )
    }

    internal fun repairKotlinOrJavaContent(relPath: String, raw: String): String? {
        val initial = KotlinSourceAnalyzerEngine.analyzeSource(relPath, raw)
        val initialErrors = initial.diagnostics.filter { it.severity == "ERROR" }
        if (initialErrors.isEmpty()) return null

        var text = raw

        // Fix unclosed block comments & raw strings first so subsequent lexer scan sees balanced tokens
        initialErrors.forEach { d ->
            when {
                d.message.contains("Unclosed block comment") -> {
                    text = text.trimEnd() + "\n*/\n"
                }
                d.message.contains("Unclosed raw string") -> {
                    text = text + "\"\"\""
                }
            }
        }

        // Re-scan for single-line string/char literal & unmatched closing delimiter offsets
        val pass2 = KotlinSourceAnalyzerEngine.analyzeSource(relPath, text)
        val err2 = pass2.diagnostics.filter { it.severity == "ERROR" }

        // Close unclosed single-line double/single quotes at end of the offending line
        val lines = text.split("\n").toMutableList()
        err2.filter { it.message.contains("Unclosed string literal") || it.message.contains("Unclosed character literal") }
            .sortedByDescending { it.line }
            .forEach { d ->
                val idx = d.line - 1
                if (idx in lines.indices) {
                    val quote = if (d.message.contains("character")) '\'' else '"'
                    val lineVal = lines[idx].trimEnd('\r')
                    lines[idx] = "$lineVal$quote"
                }
            }
        text = lines.joinToString("\n")

        // Remove unexpected closing delimiters at exact line:col in reverse order, then close unclosed opening delimiters
        val pass3 = KotlinSourceAnalyzerEngine.analyzeSource(relPath, text)
        val err3 = pass3.diagnostics.filter { it.severity == "ERROR" }
        val lineOffsets = computeLineStartOffsets(text)
        val removeIndices = err3.filter { it.message.startsWith("Unexpected closing delimiter") }
            .mapNotNull { d ->
                val start = lineOffsets.getOrNull(d.line - 1) ?: return@mapNotNull null
                val pos = start + (d.column - 1)
                pos.takeIf { it in text.indices && text[it] in setOf('}', ')', ']') }
            }
            .sortedDescending()

        if (removeIndices.isNotEmpty()) {
            val sb = StringBuilder(text)
            removeIndices.forEach { idx -> sb.deleteCharAt(idx) }
            text = sb.toString()
        }

        val pass4 = KotlinSourceAnalyzerEngine.analyzeSource(relPath, text)
        val unclosed = pass4.diagnostics
            .filter { it.severity == "ERROR" && it.message.startsWith("Unclosed delimiter '") }
        if (unclosed.isNotEmpty()) {
            val sb = StringBuilder(text.trimEnd())
            unclosed.forEach { d ->
                val ch = d.message.substringAfter("Unclosed delimiter '").firstOrNull()
                val closeCh = when (ch) {
                    '{' -> "\n}"
                    '(' -> ")"
                    '[' -> "]"
                    else -> ""
                }
                sb.append(closeCh)
            }
            if (!sb.endsWith("\n")) sb.append('\n')
            text = sb.toString()
        }

        val finalErrors = KotlinSourceAnalyzerEngine.analyzeSource(relPath, text)
            .diagnostics.count { it.severity == "ERROR" }
        return if (finalErrors < initialErrors.size) text else null
    }

    private fun computeLineStartOffsets(text: String): List<Int> {
        val offsets = mutableListOf(0)
        for (i in text.indices) {
            if (text[i] == '\n') offsets.add(i + 1)
        }
        return offsets
    }

    private fun diagnoseJson(relPath: String, content: String): PlannedIssue? {
        val parseErr = try {
            JSONTokener(content).nextValue()
            null
        } catch (t: Throwable) {
            t.message ?: "Invalid JSON"
        } ?: return null

        val repaired = repairJsonContent(content) ?: return null
        if (repaired == content) return null

        return PlannedIssue(
            issue = BuildRepairIssue(
                id = "json:$relPath",
                errorCode = "ERR_JSON_SYNTAX",
                filePath = relPath,
                line = 1,
                problem = "Invalid JSON: $parseErr",
                fixSummary = "Remove trailing commas and balance JSON braces/brackets"
            ),
            action = RepairAction.RewriteFileText(relPath) { cur -> repairJsonContent(cur) }
        )
    }

    internal fun repairJsonContent(raw: String): String? {
        var text = raw.trim()
            .replace(Regex(""",(\s*[}\]])"""), "$1")

        // Count unclosed { and [ outside strings
        val stack = ArrayDeque<Char>()
        var inStr = false
        var escaped = false
        text.forEach { c ->
            if (inStr) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inStr = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '{' -> stack.addLast('}')
                    '[' -> stack.addLast(']')
                    '}', ']' -> if (stack.lastOrNull() == c) stack.removeLast()
                }
            }
        }
        if (inStr) text += "\""
        while (stack.isNotEmpty()) {
            text += stack.removeLast()
        }
        return runCatching {
            JSONTokener(text).nextValue()
            text
        }.getOrNull()
    }
}
