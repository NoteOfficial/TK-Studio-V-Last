package com.example.data

import com.example.model.BuildConfigSpec
import com.example.model.ProjectMetadata
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader

data class NativeUiNode(
    val kind: String, // "section", "heading", "text", "input", "switch", "button", "chip", "listitem"
    val text: String,
    val detail: String = "",
    val sourceRelPath: String = "",
    val lineNumber: Int = 0,
    val rawLiteral: String = ""
)

data class NativeUiCompileResult(
    val configJson: String,
    val generatedApkManifestXml: String,
    val effectiveAppName: String,
    val effectivePackageId: String,
    val effectiveVersionName: String,
    val effectiveVersionCode: Int,
    val suggestedPermissions: List<String>,
    val nodes: List<NativeUiNode>,
    val declaredSymbols: List<String>,
    val sourceFiles: List<String>,
    val syntaxErrors: List<String>
)

/**
 * Pure-Kotlin AST & UI Compiler for Kotlin, Compose, Java, XML Layouts, and Workspace projects.
 * Extracts real UI components, strings, permissions, manifest attributes, and symbols from project
 * source files and compiles them into `assets/tk_native_ui.json` + binary AXML manifest bound
 * to `com.tkofficial.nativeruntime.NativeAppActivity`.
 */
object KotlinUiAstCompilerEngine {

    private val stringResourceRefRegex = Regex("""@string/([A-Za-z0-9_]+)""")
    private val textCallRegex = Regex("""\bText\s*\(\s*(?:text\s*=\s*)?["']([^"'\n]+)["']""")
    private val labelTextAttrRegex = Regex(
        """(?:label|placeholder|supportingText|title|headlineContent|hint)\s*=\s*(?:\{\s*(?:[\s\S]{0,120}?\bText\s*\(\s*(?:text\s*=\s*)?)?)?["']([^"'\n]+)["']"""
    )
    private val toastRegex = Regex("""Toast\.makeText\s*\([^,]+,\s*["']([^"']+)["']""")
    private val setTextRegex = Regex("""\.setText\s*\(\s*["']([^"']+)["']\s*\)""")
    private val xmlAttrTextRegex = Regex("""<(TextView|Button|EditText|Switch|CheckBox)\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
    private val androidTextAttrRegex = Regex("""android:(?:text|hint)\s*=\s*["']([^"']+)["']""")
    private val hexColorRegex = Regex("""#([0-9a-fA-F]{6})\b""")
    private val stringResCallRegex = Regex("""(?:stringResource|getString)\s*\(\s*R\.string\.([A-Za-z0-9_]+)\s*\)""")
    private val iconDescRegex = Regex("""\bIcon\s*\([\s\S]{0,220}?contentDescription\s*=\s*["']([^"'\n]+)["']""")

    private fun readTextWithTabs(
        file: File,
        unsavedTabsByCanonicalPath: Map<String, String>
    ): String {
        if (unsavedTabsByCanonicalPath.isNotEmpty()) {
            val canon = runCatching { file.canonicalPath }.getOrNull()
            if (canon != null && unsavedTabsByCanonicalPath.containsKey(canon)) {
                return unsavedTabsByCanonicalPath[canon].orEmpty()
            }
            val abs = file.absolutePath
            if (unsavedTabsByCanonicalPath.containsKey(abs)) {
                return unsavedTabsByCanonicalPath[abs].orEmpty()
            }
        }
        return runCatching { file.readText() }.getOrDefault("")
    }

    fun compileProject(
        projectDir: File,
        project: ProjectMetadata,
        config: BuildConfigSpec,
        unsavedTabsByCanonicalPath: Map<String, String> = emptyMap(),
        preferredFileRel: String? = null
    ): NativeUiCompileResult {
        val excludedDirSegments = setOf(
            ".tkstudio_git", ".tkstudio_repair_backups", ".git", ".github", ".gradle",
            "node_modules", "build", "builds", "buildSrc", "runtime-templates",
            ".next", "__pycache__", ".venv", "venv"
        )
        val allFiles = projectDir.walkTopDown()
            .onEnter { d -> d.name !in excludedDirSegments && !d.name.startsWith(".tkstudio") }
            .filter { it.isFile }
            .sortedBy { it.relativeTo(projectDir).path }
            .toList()

        val relFiles = allFiles.map { it.relativeTo(projectDir).path.replace(File.separatorChar, '/') }
        val stringMap = parseStringsXmlMap(allFiles, unsavedTabsByCanonicalPath)
        val manifestInfo = parseProjectManifest(allFiles, stringMap, unsavedTabsByCanonicalPath)
        val gradleMeta = parseGradleProjectMetadata(allFiles, unsavedTabsByCanonicalPath)

        val effectivePkg = config.packageId.takeIf { it.isNotBlank() && it != "com.example" }
            ?: manifestInfo.packageName?.takeIf { it.contains('.') && it != "com.example" }
            ?: gradleMeta.packageId?.takeIf { it.contains('.') && it != "com.example" }
            ?: project.packageId.takeIf { it.isNotBlank() && it != "com.example" }
            ?: ("com.tkofficial." + project.name.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" })
        val effectiveAppName = config.appName.ifBlank {
            manifestInfo.appLabel ?: project.name
        }
        val effectiveVerName = config.versionName.ifBlank {
            manifestInfo.versionName ?: gradleMeta.versionName ?: "1.0.0"
        }
        val effectiveVerCode = if (config.versionCode > 0) {
            config.versionCode
        } else {
            manifestInfo.versionCode ?: gradleMeta.versionCode ?: 1
        }

        val permissions = linkedSetOf<String>()
        permissions.addAll(manifestInfo.permissions)

        val rawSymbols = linkedSetOf<String>()
        val syntaxErrors = mutableListOf<String>()
        val nodes = mutableListOf<NativeUiNode>()
        val seenScreens = linkedSetOf<String>()
        var extractedAccent = "#4169FF"
        val normalizedPreferred = preferredFileRel?.replace('\\', '/')?.trimStart('/')

        val codeFiles = allFiles
            .filter { f ->
                val rel = f.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                f.extension.lowercase() in setOf("kt", "java") &&
                    !rel.contains("/src/test/", ignoreCase = true) &&
                    !rel.contains("/src/androidTest/", ignoreCase = true) &&
                    !rel.contains("/testFixtures/", ignoreCase = true) &&
                    !rel.startsWith("src/test/", ignoreCase = true) &&
                    !rel.startsWith("src/androidTest/", ignoreCase = true) &&
                    !rel.startsWith("runtime-templates/", ignoreCase = true)
            }
            .sortedWith(
                compareBy<File>(
                    { f ->
                        val rel = f.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                        val n = f.nameWithoutExtension.lowercase()
                        when {
                            normalizedPreferred != null && rel == normalizedPreferred -> -1
                            n.contains("home") -> 0
                            n.endsWith("activity") || n.contains("main") -> 1
                            n.contains("screen") || n.contains("fragment") -> 2
                            n.contains("dialog") || n.contains("sheet") || n.contains("theme") ||
                                n.contains("color") || n.contains("type") || n.contains("component") ||
                                n.contains("widget") || n.contains("util") || n.contains("model") ||
                                n.contains("repository") || n.contains("engine") || n.contains("viewmodel") ||
                                n.contains("dao") -> 4
                            else -> 3
                        }
                    },
                    { it.relativeTo(projectDir).path }
                )
            )

        val hasPrimaryUiFiles = codeFiles.any { f ->
            val n = f.nameWithoutExtension.lowercase()
            n.endsWith("screen") || n.endsWith("screens") || n.endsWith("activity") || n.endsWith("fragment")
        }

        codeFiles.forEach { file ->
            val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
            val text = readTextWithTabs(file, unsavedTabsByCanonicalPath)
            val analysis = KotlinSourceAnalyzerEngine.analyzeSource(rel, text)
            rawSymbols.addAll(analysis.declaredSymbols)
            analysis.diagnostics.filter { it.severity == "ERROR" }.forEach { d ->
                syntaxErrors.add("$rel:${d.line}: ${d.message}")
            }

            if (text.contains("HttpURLConnection") || text.contains("Retrofit") || text.contains("OkHttp") || text.contains("https://")) {
                permissions.add("android.permission.INTERNET")
                permissions.add("android.permission.ACCESS_NETWORK_STATE")
            }
            if (text.contains("CAMERA") || text.contains("CameraX")) {
                permissions.add("android.permission.CAMERA")
            }
            if (text.contains("ACCESS_FINE_LOCATION") || text.contains("FusedLocationProvider")) {
                permissions.add("android.permission.ACCESS_FINE_LOCATION")
            }

            hexColorRegex.find(text)?.let { m ->
                extractedAccent = "#${m.groupValues[1]}"
            }

            val isPreferredActive = normalizedPreferred != null && rel == normalizedPreferred
            val baseLower = file.nameWithoutExtension.lowercase()
            val isPureThemeOrNonScreenFile = baseLower in setOf(
                "color", "colors", "theme", "type", "typography", "shape", "shapes",
                "constants", "buildconfig", "studioapp", "appnavigation", "navgraph"
            ) || baseLower.endsWith("dialogs") || baseLower.endsWith("dialog") ||
                baseLower.endsWith("sheet") || baseLower.endsWith("sheets") ||
                baseLower.endsWith("repository") || baseLower.endsWith("engine") ||
                baseLower.endsWith("viewmodel") || baseLower.endsWith("dao") ||
                baseLower.endsWith("model") || baseLower.endsWith("models") ||
                baseLower.endsWith("helper") || baseLower.endsWith("helpers") ||
                baseLower.endsWith("utils") || baseLower.endsWith("state")
            val isSecondaryFileWhenPrimaryExists = hasPrimaryUiFiles && (
                baseLower.endsWith("components") || baseLower.endsWith("widgets") ||
                    (!baseLower.endsWith("screen") && !baseLower.endsWith("screens") &&
                        !baseLower.endsWith("activity") && !baseLower.endsWith("fragment") &&
                        rel != project.entryFile)
                )

            if (isPreferredActive || (!isPureThemeOrNonScreenFile && !isSecondaryFileWhenPrimaryExists)) {
                val parsedFromFile = extractUiNodesFromCode(rel, text, stringMap)
                val isComponentOnlyLibrary = !isPreferredActive &&
                    (baseLower.endsWith("components") || baseLower.endsWith("widgets")) &&
                    parsedFromFile.none { it.kind in setOf("heading", "button", "listitem") }
                if (parsedFromFile.isNotEmpty() && !isComponentOnlyLibrary) {
                    val baseTitle = formatScreenTitle(file, effectiveAppName)
                    val screenTitle = if (seenScreens.add(baseTitle)) baseTitle else "${baseTitle} (${file.nameWithoutExtension})"
                    nodes.add(NativeUiNode("section", screenTitle, sourceRelPath = rel))
                    nodes.addAll(parsedFromFile)
                }
            }
        }

        // Also inspect XML layout files if present (preferring active unsaved layout first if edited)
        allFiles.filter {
            it.extension.equals("xml", true) &&
                it.relativeTo(projectDir).path.replace(File.separatorChar, '/').contains("layout/")
        }.sortedBy {
            val r = it.relativeTo(projectDir).path.replace(File.separatorChar, '/')
            if (normalizedPreferred != null && r == normalizedPreferred) 0 else 1
        }.forEach { layoutFile ->
            val rel = layoutFile.relativeTo(projectDir).path.replace(File.separatorChar, '/')
            val xmlText = readTextWithTabs(layoutFile, unsavedTabsByCanonicalPath)
            val layoutNodes = extractUiNodesFromXmlLayout(xmlText, stringMap, rel)
            if (layoutNodes.isNotEmpty()) {
                val screenTitle = humanizeIdentifier(layoutFile.nameWithoutExtension.removePrefix("activity_").removePrefix("fragment_"))
                nodes.add(NativeUiNode("section", screenTitle, sourceRelPath = rel))
                nodes.addAll(layoutNodes)
            }
        }

        val symbols = filterMeaningfulSymbols(rawSymbols)

        // Fallback structured UI for Blank / non-UI workspaces so EVERY built APK launches cleanly with real content
        if (nodes.isEmpty()) {
            nodes.add(NativeUiNode("section", effectiveAppName))
            nodes.add(NativeUiNode("heading", effectiveAppName))
            val readmeFile = allFiles.firstOrNull { it.name.equals("README.md", true) }
                ?: allFiles.firstOrNull { it.extension.lowercase() in setOf("md", "txt", "json") }
            val previewExcerpt = readmeFile?.let { f ->
                runCatching { f.readLines().take(6).joinToString("\n") }.getOrNull()
            }?.takeIf { it.isNotBlank() }
                ?: "Packaged ${allFiles.size} workspace file(s) with TK Studio APK Engine."
            nodes.add(NativeUiNode("text", previewExcerpt))
            if (symbols.isNotEmpty()) {
                nodes.add(NativeUiNode("text", "Key Components: ${symbols.take(8).joinToString(", ")}"))
            }
            nodes.add(NativeUiNode("input", "Enter command or text"))
            nodes.add(NativeUiNode("button", "Run Workspace Action", "Executed in $effectiveAppName"))
        }

        val resolvedConfig = config.copy(
            appName = effectiveAppName,
            packageId = effectivePkg,
            versionName = effectiveVerName,
            versionCode = effectiveVerCode
        )

        val configJson = buildString {
            appendLine("{")
            appendLine("""  "appName": ${jsonStr(effectiveAppName)},""")
            appendLine("""  "packageId": ${jsonStr(effectivePkg)},""")
            appendLine("""  "versionName": ${jsonStr(effectiveVerName)},""")
            appendLine("""  "versionCode": $effectiveVerCode,""")
            appendLine("""  "entryFile": ${jsonStr(project.entryFile)},""")
            appendLine("""  "orientation": ${jsonStr(config.orientation.ifBlank { "unspecified" })},""")
            appendLine("""  "darkTheme": true,""")
            appendLine("""  "accentColor": ${jsonStr(extractedAccent)},""")
            appendLine("""  "sourceFileCount": ${relFiles.size},""")
            appendLine("""  "symbols": [${symbols.joinToString(", ") { jsonStr(it) }}],""")
            appendLine("""  "files": [${relFiles.take(80).joinToString(", ") { jsonStr(it) }}],""")
            appendLine("""  "nodes": [""")
            nodes.forEachIndexed { idx, n ->
                val comma = if (idx < nodes.lastIndex) "," else ""
                appendLine("""    {"kind": ${jsonStr(n.kind)}, "text": ${jsonStr(n.text)}, "detail": ${jsonStr(n.detail)}}$comma""")
            }
            appendLine("  ]")
            append("}")
        }

        val manifestXml = generateApkManifestXml(resolvedConfig, permissions.toList())

        return NativeUiCompileResult(
            configJson = configJson,
            generatedApkManifestXml = manifestXml,
            effectiveAppName = effectiveAppName,
            effectivePackageId = effectivePkg,
            effectiveVersionName = effectiveVerName,
            effectiveVersionCode = effectiveVerCode,
            suggestedPermissions = permissions.sorted(),
            nodes = nodes,
            declaredSymbols = symbols.toList(),
            sourceFiles = relFiles,
            syntaxErrors = syntaxErrors
        )
    }

    private fun formatScreenTitle(file: File, appName: String): String {
        val raw = file.nameWithoutExtension
        val stripped = when {
            raw.equals("MainActivity", ignoreCase = true) -> appName.ifBlank { "Main" }
            raw.endsWith("Screens", ignoreCase = true) && raw.length > 7 -> raw.dropLast(7)
            raw.endsWith("Screen", ignoreCase = true) && raw.length > 6 -> raw.dropLast(6)
            raw.endsWith("Fragment", ignoreCase = true) && raw.length > 8 -> raw.dropLast(8)
            raw.endsWith("Activity", ignoreCase = true) && raw.length > 8 -> raw.dropLast(8)
            else -> raw
        }
        return humanizeIdentifier(stripped).ifBlank { raw }
    }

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
            appendLine("""            android:name="com.tkofficial.nativeruntime.NativeAppActivity"""")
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

    fun compileSourceTextToNodes(
        relPath: String,
        code: String,
        fallbackTitle: String
    ): List<NativeUiNode> {
        val nodes = if (relPath.endsWith(".xml", ignoreCase = true)) {
            extractUiNodesFromXmlLayout(code, emptyMap(), relPath)
        } else {
            extractUiNodesFromCode(relPath, code, emptyMap())
        }
        if (nodes.isNotEmpty()) return nodes
        return listOf(
            NativeUiNode("heading", fallbackTitle.ifBlank { relPath }, sourceRelPath = relPath, lineNumber = 1),
            NativeUiNode("text", "Source ready in $relPath (${code.lines().size} lines)", sourceRelPath = relPath, lineNumber = 1),
            NativeUiNode("button", "Run $fallbackTitle", "Executed $relPath on NativeApp runtime", sourceRelPath = relPath, lineNumber = 1)
        )
    }

    private fun lineNumberAt(source: String, offset: Int): Int {
        val safe = offset.coerceIn(0, source.length)
        var line = 1
        for (i in 0 until safe) {
            if (source[i] == '\n') line++
        }
        return line
    }

    private fun extractUiNodesFromCode(
        relPath: String,
        rawSource: String,
        strings: Map<String, String>
    ): List<NativeUiNode> {
        val source = stripOverlayContainerBlocks(rawSource)
        val headings = mutableListOf<NativeUiNode>()
        val inputs = mutableListOf<NativeUiNode>()
        val chips = mutableListOf<NativeUiNode>()
        val switches = mutableListOf<NativeUiNode>()
        val listItems = mutableListOf<NativeUiNode>()
        val texts = mutableListOf<NativeUiNode>()
        val buttons = mutableListOf<NativeUiNode>()

        val consumedLabels = linkedSetOf<String>()
        val buttonLabelsSeen = linkedSetOf<String>()
        val toastMsgs = toastRegex.findAll(source).map { it.groupValues[1] }.toList()
        val fileBaseName = relPath.substringAfterLast('/').substringBeforeLast('.')

        // 0. TopAppBar titles become primary headings
        val appBarRegex = Regex("""\b(?:TopAppBar|CenterAlignedTopAppBar|MediumTopAppBar|LargeTopAppBar)\s*\(""")
        appBarRegex.findAll(source).forEach { match ->
            val argsSnippet = readBalanced(source, match.range.last, '(', ')')?.first.orEmpty()
            val rawTitle = labelTextAttrRegex.find(argsSnippet)?.groupValues?.get(1)
                ?: textCallRegex.find(argsSnippet)?.groupValues?.get(1)
            val resolved = rawTitle?.let { sanitizeUiText(resolveStringRef(it, strings)) }
            if (!resolved.isNullOrBlank() && consumedLabels.add(resolved)) {
                headings.add(
                    NativeUiNode(
                        kind = "heading",
                        text = resolved,
                        sourceRelPath = relPath,
                        lineNumber = lineNumberAt(source, match.range.first),
                        rawLiteral = rawTitle.orEmpty()
                    )
                )
            }
        }

        // 1. Balanced Compose Button / FAB / IconButton extraction (ignore Modifier.testTag and onClick lambdas)
        val btnStartRegex = Regex(
            """\b(?:Button|OutlinedButton|ElevatedButton|TextButton|FloatingActionButton|ExtendedFloatingActionButton|IconButton|StudioPrimaryButton|StudioSecondaryButton)\s*\("""
        )
        btnStartRegex.findAll(source).forEach { match ->
            val argsResult = readBalanced(source, match.range.last, '(', ')') ?: return@forEach
            val argsSnippet = argsResult.first
            var nextPos = argsResult.second
            while (nextPos < source.length && source[nextPos].isWhitespace()) nextPos++
            val bodySnippet = if (nextPos < source.length && source[nextPos] == '{') {
                readBalanced(source, nextPos, '{', '}')?.first.orEmpty()
            } else ""

            val cleanedArgs = stripButtonNoiseArgs(argsSnippet)
            val trailingLabel = textCallRegex.find(bodySnippet)?.groupValues?.get(1)
                ?: stringResCallRegex.find(bodySnippet)?.groupValues?.get(1)?.let { strings[it] ?: humanizeIdentifier(it) }
                ?: iconDescRegex.find(bodySnippet)?.groupValues?.get(1)
            val argTextAttr = labelTextAttrRegex.find(cleanedArgs)?.groupValues?.get(1)
                ?: textCallRegex.find(cleanedArgs)?.groupValues?.get(1)
                ?: stringResCallRegex.find(cleanedArgs)?.groupValues?.get(1)?.let { strings[it] ?: humanizeIdentifier(it) }
                ?: iconDescRegex.find(cleanedArgs)?.groupValues?.get(1)
            val strPropAttr = Regex("""\b(?:text|label)\s*=\s*(?:str|strings)\.([A-Za-z0-9_]+)""")
                .find(cleanedArgs)?.groupValues?.get(1)
                ?.takeIf { it.length >= 3 }
                ?.let { humanizeIdentifier(it) }
            val toastInClick = toastRegex.find(argsSnippet)?.groupValues?.get(1)
                ?: toastRegex.find(bodySnippet)?.groupValues?.get(1)
                ?: toastMsgs.firstOrNull().orEmpty()
            val directArgLiteral = if (toastRegex.containsMatchIn(cleanedArgs)) {
                null
            } else {
                Regex("""["']([^"'\n]+)["']""").find(cleanedArgs)?.groupValues?.get(1)
                    ?.takeUnless { isTechnicalTokenString(it) }
            }
            val lbl = trailingLabel ?: argTextAttr ?: strPropAttr ?: directArgLiteral
            val resolved = lbl?.let { sanitizeUiText(resolveStringRef(it, strings)) }
            if (!resolved.isNullOrBlank() && !isTechnicalTokenString(resolved) && buttonLabelsSeen.add(resolved)) {
                consumedLabels.add(resolved)
                val safeToast = sanitizeUiText(toastInClick).orEmpty()
                buttons.add(
                    NativeUiNode(
                        kind = "button",
                        text = resolved,
                        detail = safeToast,
                        sourceRelPath = relPath,
                        lineNumber = lineNumberAt(source, match.range.first),
                        rawLiteral = if (lbl == strPropAttr) "" else lbl
                    )
                )
            }
        }

        // 2. NavigationBarItem / Tab / FilterChip / AssistChip -> horizontal chips
        val chipRegex = Regex("""\b(?:NavigationBarItem|Tab|LeadingIconTab|FilterChip|AssistChip|SuggestionChip|InputChip)\s*\(""")
        val seenChips = linkedSetOf<String>()
        chipRegex.findAll(source).forEach { match ->
            val argsResult = readBalanced(source, match.range.last, '(', ')') ?: return@forEach
            val argsSnippet = argsResult.first
            var nextPos = argsResult.second
            while (nextPos < source.length && source[nextPos].isWhitespace()) nextPos++
            val bodySnippet = if (nextPos < source.length && source[nextPos] == '{') {
                readBalanced(source, nextPos, '{', '}')?.first.orEmpty()
            } else ""
            val combined = "$argsSnippet\n$bodySnippet"
            val rawLbl = labelTextAttrRegex.find(combined)?.groupValues?.get(1)
                ?: textCallRegex.find(combined)?.groupValues?.get(1)
                ?: stringResCallRegex.find(combined)?.groupValues?.get(1)?.let { strings[it] ?: humanizeIdentifier(it) }
                ?: iconDescRegex.find(combined)?.groupValues?.get(1)
            val resolved = rawLbl?.let { sanitizeUiText(resolveStringRef(it, strings)) }
            if (!resolved.isNullOrBlank() && seenChips.add(resolved)) {
                consumedLabels.add(resolved)
                chips.add(
                    NativeUiNode(
                        kind = "chip",
                        text = resolved,
                        detail = "$resolved selected",
                        sourceRelPath = relPath,
                        lineNumber = lineNumberAt(source, match.range.first),
                        rawLiteral = rawLbl
                    )
                )
            }
        }

        // 3. ListItem / DropdownMenuItem -> clean interactive list items
        val listItemRegex = Regex("""\b(?:ListItem|DropdownMenuItem)\s*\(""")
        listItemRegex.findAll(source).forEach { match ->
            val argsSnippet = readBalanced(source, match.range.last, '(', ')')?.first.orEmpty()
            val rawTexts = textCallRegex.findAll(argsSnippet).map { it.groupValues[1] }.toList()
            val allTexts = rawTexts.mapNotNull { sanitizeUiText(resolveStringRef(it, strings)) }
            val head = allTexts.firstOrNull()
            if (!head.isNullOrBlank()) {
                val sub = allTexts.getOrNull(1).orEmpty()
                consumedLabels.add(head)
                if (sub.isNotBlank()) consumedLabels.add(sub)
                listItems.add(
                    NativeUiNode(
                        kind = "listitem",
                        text = head,
                        detail = sub,
                        sourceRelPath = relPath,
                        lineNumber = lineNumberAt(source, match.range.first),
                        rawLiteral = rawTexts.firstOrNull().orEmpty()
                    )
                )
            }
        }

        // 4. Balanced Input fields extraction (multiline label/placeholder/decorationBox/state property)
        val inputStartRegex = Regex("""\b(?:OutlinedTextField|TextField|BasicTextField)\s*\(""")
        val valueVarRegex = Regex("""value\s*=\s*([A-Za-z_][A-Za-z0-9_.]*)""")
        val placeholderOrLabelNestedRegex = Regex(
            """(?:label|placeholder|supportingText|decorationBox)\s*=\s*\{[\s\S]{0,420}?\bText\s*\(\s*(?:text\s*=\s*)?["']([^"'\n]+)["']"""
        )
        val contextDefaultInputLabel = when {
            fileBaseName.contains("browser", true) -> "Search or enter URL"
            fileBaseName.contains("file", true) -> "Search files or folder path"
            fileBaseName.contains("gallery", true) -> "Search photos or album"
            fileBaseName.contains("search", true) -> "Search query"
            else -> "Enter text"
        }
        inputStartRegex.findAll(source).forEach { match ->
            val argsResult = readBalanced(source, match.range.last, '(', ')') ?: return@forEach
            val argsSnippet = argsResult.first
            var nextPos = argsResult.second
            while (nextPos < source.length && source[nextPos].isWhitespace()) nextPos++
            val bodySnippet = if (nextPos < source.length && source[nextPos] == '{') {
                readBalanced(source, nextPos, '{', '}')?.first.orEmpty()
            } else ""
            val combined = "$argsSnippet\n$bodySnippet"

            val nestedLbl = placeholderOrLabelNestedRegex.find(combined)?.groupValues?.get(1)
            val directLbl = labelTextAttrRegex.find(combined)?.groupValues?.get(1)
                ?: textCallRegex.find(combined)?.groupValues?.get(1)
            val resLbl = stringResCallRegex.find(combined)?.groupValues?.get(1)?.let { strings[it] ?: humanizeIdentifier(it) }
            val valuePropRaw = valueVarRegex.find(argsSnippet)?.groupValues?.get(1)?.substringAfterLast('.')
            val inferredVarLbl = valuePropRaw
                ?.takeIf { it.lowercase() !in setOf("it", "text", "value", "state", "str", "input", "v") }
                ?.let { humanizeIdentifier(it) }

            val rawEditableLiteral = nestedLbl ?: directLbl
            val candidate = rawEditableLiteral ?: resLbl ?: inferredVarLbl ?: contextDefaultInputLabel
            val resolved = sanitizeUiText(resolveStringRef(candidate, strings)) ?: contextDefaultInputLabel
            consumedLabels.add(resolved)
            inputs.add(
                NativeUiNode(
                    kind = "input",
                    text = resolved,
                    sourceRelPath = relPath,
                    lineNumber = lineNumberAt(source, match.range.first),
                    rawLiteral = rawEditableLiteral.orEmpty()
                )
            )
        }

        // 5. Switch / Checkbox extraction with smart adjacent label / checked variable inference
        val switchCallRegex = Regex("""\b(?:Switch|Checkbox|RadioButton)\s*\(""")
        val checkedVarRegex = Regex("""(?:checked|selected)\s*=\s*([A-Za-z_][A-Za-z0-9_.!]*)""")
        val seenSwitches = linkedSetOf<String>()
        switchCallRegex.findAll(source).forEach { match ->
            val argsSnippet = readBalanced(source, match.range.last, '(', ')')?.first.orEmpty()
            val windowStart = (match.range.first - 240).coerceAtLeast(0)
            val windowEnd = (match.range.last + argsSnippet.length + 240).coerceAtMost(source.length)
            val contextWindow = source.substring(windowStart, windowEnd)

            val varLabel = checkedVarRegex.find(argsSnippet)?.groupValues?.get(1)
                ?.trimStart('!')
                ?.substringAfterLast('.')
                ?.takeIf { it.lowercase() !in setOf("checked", "selected", "enabled", "value", "it", "state") }
                ?.let { humanizeIdentifier(it) }
            val rawNearby = textCallRegex.findAll(contextWindow)
                .map { it.groupValues[1] }
                .firstOrNull { candidateRaw ->
                    val sanitized = sanitizeUiText(resolveStringRef(candidateRaw, strings))
                    sanitized != null && sanitized !in consumedLabels
                }
            val nearbyText = rawNearby?.let { sanitizeUiText(resolveStringRef(it, strings)) }
            val resolved = nearbyText ?: varLabel
            if (!resolved.isNullOrBlank() && seenSwitches.add(resolved)) {
                consumedLabels.add(resolved)
                switches.add(
                    NativeUiNode(
                        kind = "switch",
                        text = resolved,
                        sourceRelPath = relPath,
                        lineNumber = lineNumberAt(source, match.range.first),
                        rawLiteral = if (nearbyText != null && rawNearby != null) rawNearby else ""
                    )
                )
            }
        }

        // 5b. Java/Kotlin Android View widgets (TextView, EditText, Button, Switch, CheckBox)
        val javaWidgetTypes = linkedMapOf<String, String>()
        Regex("""\b(TextView|EditText|TextInputEditText|Button|MaterialButton|Switch|SwitchCompat|CheckBox)\s+([A-Za-z_][A-Za-z0-9_]*)\b""")
            .findAll(source)
            .forEach { m ->
                javaWidgetTypes[m.groupValues[2]] = m.groupValues[1].lowercase()
            }
        Regex("""\b([A-Za-z_][A-Za-z0-9_]*)\s*=\s*new\s+(TextView|EditText|TextInputEditText|Button|MaterialButton|Switch|SwitchCompat|CheckBox)\s*\(""")
            .findAll(source)
            .forEach { m ->
                javaWidgetTypes[m.groupValues[1]] = m.groupValues[2].lowercase()
            }
        Regex("""\b([A-Za-z_][A-Za-z0-9_]*)\.(setText|setHint)\s*\(\s*["']([^"'\n]+)["']\s*\)""")
            .findAll(source)
            .forEach { m ->
                val varName = m.groupValues[1]
                val setter = m.groupValues[2]
                val rawLit = m.groupValues[3]
                val txt = sanitizeUiText(resolveStringRef(rawLit, strings)) ?: return@forEach
                val wType = javaWidgetTypes[varName]
                val ln = lineNumberAt(source, m.range.first)
                if (wType != null && consumedLabels.add(txt)) {
                    when {
                        wType.contains("button") && buttonLabelsSeen.add(txt) -> {
                            val clickToast = Regex("""$varName\.setOnClickListener[\s\S]{0,260}?Toast\.makeText\([^,]+,\s*["']([^"'\n]+)["']""")
                                .find(source)?.groupValues?.get(1)
                                ?: toastMsgs.firstOrNull().orEmpty()
                            buttons.add(
                                NativeUiNode(
                                    kind = "button",
                                    text = txt,
                                    detail = sanitizeUiText(clickToast).orEmpty(),
                                    sourceRelPath = relPath,
                                    lineNumber = ln,
                                    rawLiteral = rawLit
                                )
                            )
                        }
                        wType.contains("edit") || setter == "setHint" -> {
                            inputs.add(
                                NativeUiNode(
                                    kind = "input",
                                    text = txt,
                                    sourceRelPath = relPath,
                                    lineNumber = ln,
                                    rawLiteral = rawLit
                                )
                            )
                        }
                        wType.contains("switch") || wType.contains("checkbox") -> {
                            switches.add(
                                NativeUiNode(
                                    kind = "switch",
                                    text = txt,
                                    sourceRelPath = relPath,
                                    lineNumber = ln,
                                    rawLiteral = rawLit
                                )
                            )
                        }
                        else -> {
                            val kind = if (headings.isEmpty() || varName.contains("head", true) || varName.contains("title", true)) "heading" else "text"
                            val node = NativeUiNode(
                                kind = kind,
                                text = txt,
                                sourceRelPath = relPath,
                                lineNumber = ln,
                                rawLiteral = rawLit
                            )
                            if (kind == "heading") headings.add(node) else texts.add(node)
                        }
                    }
                }
            }

        // 6. Standalone Text(...) & setText(...) nodes
        textCallRegex.findAll(source).forEach { m ->
            val rawLit = m.groupValues[1]
            val txt = sanitizeUiText(resolveStringRef(rawLit, strings))
            if (txt != null && txt !in consumedLabels) {
                consumedLabels.add(txt)
                val kind = if (headings.isEmpty()) "heading" else "text"
                val node = NativeUiNode(
                    kind = kind,
                    text = txt,
                    sourceRelPath = relPath,
                    lineNumber = lineNumberAt(source, m.range.first),
                    rawLiteral = rawLit
                )
                if (kind == "heading") headings.add(node) else texts.add(node)
            }
        }

        Regex("""\bText\s*\(\s*(?:text\s*=\s*)?stringResource\s*\(\s*R\.string\.([A-Za-z0-9_]+)\s*\)""").findAll(source).forEach { m ->
            val resolved = sanitizeUiText(strings[m.groupValues[1]] ?: humanizeIdentifier(m.groupValues[1]))
            if (resolved != null && resolved !in consumedLabels) {
                consumedLabels.add(resolved)
                val kind = if (headings.isEmpty()) "heading" else "text"
                val node = NativeUiNode(
                    kind = kind,
                    text = resolved,
                    sourceRelPath = relPath,
                    lineNumber = lineNumberAt(source, m.range.first)
                )
                if (kind == "heading") headings.add(node) else texts.add(node)
            }
        }

        setTextRegex.findAll(source).forEach { m ->
            val rawLit = m.groupValues[1]
            val txt = sanitizeUiText(resolveStringRef(rawLit, strings))
            if (txt != null && txt !in consumedLabels) {
                consumedLabels.add(txt)
                val kind = if (headings.isEmpty()) "heading" else "text"
                val node = NativeUiNode(
                    kind = kind,
                    text = txt,
                    sourceRelPath = relPath,
                    lineNumber = lineNumberAt(source, m.range.first),
                    rawLiteral = rawLit
                )
                if (kind == "heading") headings.add(node) else texts.add(node)
            }
        }

        val ordered = mutableListOf<NativeUiNode>()
        ordered.addAll(headings.take(3))
        ordered.addAll(chips.take(8))
        ordered.addAll(inputs.take(6))
        ordered.addAll(switches.take(6))
        ordered.addAll(listItems.take(8))
        ordered.addAll(texts.take(12))
        ordered.addAll(buttons.take(8))
        return ordered.sortedWith(
            compareBy<NativeUiNode> { if (it.kind == "heading") 0 else 1 }
                .thenBy { it.lineNumber }
        )
    }

    private fun extractUiNodesFromXmlLayout(
        xml: String,
        strings: Map<String, String>,
        relPath: String = ""
    ): List<NativeUiNode> {
        val out = mutableListOf<NativeUiNode>()
        xmlAttrTextRegex.findAll(xml).forEach { m ->
            val tag = m.groupValues[1].lowercase()
            val attrs = m.groupValues[2]
            val rawText = androidTextAttrRegex.find(attrs)?.groupValues?.get(1).orEmpty()
            val resolved = resolveStringRef(rawText, strings)
            val lineNum = lineNumberAt(xml, m.range.first)
            when (tag) {
                "textview" -> if (resolved.isNotBlank()) out.add(NativeUiNode("text", resolved, sourceRelPath = relPath, lineNumber = lineNum, rawLiteral = rawText))
                "button" -> out.add(NativeUiNode("button", resolved.ifBlank { "Action" }, sourceRelPath = relPath, lineNumber = lineNum, rawLiteral = rawText))
                "edittext" -> out.add(NativeUiNode("input", resolved.ifBlank { "Enter value" }, sourceRelPath = relPath, lineNumber = lineNum, rawLiteral = rawText))
                "switch", "checkbox" -> out.add(NativeUiNode("switch", resolved.ifBlank { "Toggle" }, sourceRelPath = relPath, lineNumber = lineNum, rawLiteral = rawText))
            }
        }
        return out
    }

    private data class ParsedManifestInfo(
        val packageName: String? = null,
        val appLabel: String? = null,
        val versionName: String? = null,
        val versionCode: Int? = null,
        val permissions: List<String> = emptyList()
    )

    private fun parseProjectManifest(
        allFiles: List<File>,
        strings: Map<String, String>,
        unsavedTabs: Map<String, String> = emptyMap()
    ): ParsedManifestInfo {
        val manifest = allFiles.firstOrNull {
            it.name == "AndroidManifest.xml" && it.absolutePath.contains("src/main")
        } ?: allFiles.firstOrNull { it.name == "AndroidManifest.xml" } ?: return ParsedManifestInfo()

        val xml = readTextWithTabs(manifest, unsavedTabs).ifBlank { return ParsedManifestInfo() }
        val parsed = runCatching {
            val factory = XmlPullParserFactory.newInstance().apply {
                runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
            }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var pkg: String? = null
            var label: String? = null
            var verName: String? = null
            var verCode: Int? = null
            val perms = mutableListOf<String>()

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "manifest" -> {
                            pkg = parser.getAttributeValue(null, "package") ?: pkg
                            verName = getAndroidAttr(parser, "versionName") ?: verName
                            verCode = getAndroidAttr(parser, "versionCode")?.toIntOrNull() ?: verCode
                        }
                        "application" -> {
                            val rawLabel = getAndroidAttr(parser, "label")
                            if (!rawLabel.isNullOrBlank()) {
                                label = resolveStringRef(rawLabel, strings)
                            }
                        }
                        "uses-permission", "uses-permission-sdk-23" -> {
                            getAndroidAttr(parser, "name")?.let { perms.add(it) }
                        }
                    }
                }
                event = parser.next()
            }
            ParsedManifestInfo(pkg, label, verName, verCode, perms)
        }.getOrNull()

        if (parsed != null) return parsed

        val pkg = Regex("""\bpackage\s*=\s*["']([^"']+)["']""").find(xml)?.groupValues?.get(1)
        val rawLabel = Regex("""android:label\s*=\s*["']([^"']+)["']""").find(xml)?.groupValues?.get(1)
        val label = rawLabel?.let { resolveStringRef(it, strings) }
        val verName = Regex("""android:versionName\s*=\s*["']([^"']+)["']""").find(xml)?.groupValues?.get(1)
        val verCode = Regex("""android:versionCode\s*=\s*["'](\d+)["']""").find(xml)?.groupValues?.get(1)?.toIntOrNull()
        val perms = Regex("""<uses-permission(?:-sdk-23)?\b[^>]*android:name\s*=\s*["']([^"']+)["']""")
            .findAll(xml)
            .map { it.groupValues[1] }
            .distinct()
            .toList()
        return ParsedManifestInfo(pkg, label, verName, verCode, perms)
    }

    private fun parseStringsXmlMap(
        allFiles: List<File>,
        unsavedTabs: Map<String, String> = emptyMap()
    ): Map<String, String> {
        val stringFiles = allFiles.filter { it.name == "strings.xml" }
            .sortedBy { if (it.absolutePath.contains("values${File.separator}strings.xml")) 0 else 1 }
        if (stringFiles.isEmpty()) return emptyMap()
        val map = linkedMapOf<String, String>()
        val regex = Regex("""<string\s+name=["']([A-Za-z0-9_]+)["'][^>]*>([\s\S]*?)</string>""")
        stringFiles.forEach { stringsFile ->
            runCatching {
                val xml = readTextWithTabs(stringsFile, unsavedTabs)
                regex.findAll(xml).forEach { m ->
                    val key = m.groupValues[1]
                    val cleanedVal = m.groupValues[2]
                        .replace("\\'", "'")
                        .replace("\\\"", "\"")
                        .trim()
                    if (!map.containsKey(key) && cleanedVal.isNotEmpty()) {
                        map[key] = cleanedVal
                    }
                }
            }
        }
        return map
    }

    private fun getAndroidAttr(parser: XmlPullParser, name: String): String? {
        for (i in 0 until parser.attributeCount) {
            val attrName = parser.getAttributeName(i)
            if (attrName == name || attrName.endsWith(":$name")) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private data class ParsedGradleMetadata(
        val packageId: String? = null,
        val versionName: String? = null,
        val versionCode: Int? = null
    )

    private fun parseGradleProjectMetadata(
        allFiles: List<File>,
        unsavedTabs: Map<String, String> = emptyMap()
    ): ParsedGradleMetadata {
        val gradleFiles = allFiles.filter {
            it.name.equals("build.gradle.kts", true) || it.name.equals("build.gradle", true)
        }.sortedBy { if (it.absolutePath.contains("/app/")) 0 else 1 }

        var pkg: String? = null
        var verName: String? = null
        var verCode: Int? = null
        gradleFiles.forEach { file ->
            val text = readTextWithTabs(file, unsavedTabs)
            if (pkg == null) {
                pkg = Regex("""applicationId\s*=?\s*["']([A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+)["']""")
                    .find(text)?.groupValues?.getOrNull(1)
                    ?: Regex("""namespace\s*=?\s*["']([A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+)["']""")
                        .find(text)?.groupValues?.getOrNull(1)
            }
            if (verName == null) {
                verName = Regex("""versionName\s*=?\s*["']([^"']+)["']""")
                    .find(text)?.groupValues?.getOrNull(1)
            }
            if (verCode == null) {
                verCode = Regex("""versionCode\s*=?\s*(\d+)""")
                    .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            }
        }
        return ParsedGradleMetadata(pkg, verName, verCode)
    }

    private fun sanitizeUiText(raw: String): String? {
        var text = raw.trim()
        if (text.isEmpty()) return null
        if (text.contains("androidx.") || text.contains("java.lang.") || text.contains("kotlin.")) return null
        if (isTechnicalTokenString(text)) return null

        val hadTemplate = text.contains("\${") || Regex("""\$[A-Za-z_]""").containsMatchIn(raw)
        val hadComplexTemplate = text.contains("\${") && (text.contains("?.") || text.contains("if (") || text.contains("when (") || text.contains(".joinToString") || text.count { it == '{' } > 2)
        text = cleanBalancedKotlinTemplates(text)
        text = text.replace(Regex("""\$[A-Za-z_][A-Za-z0-9_]*"""), "")
            .replace(Regex("""\(\s*\)"""), "")
            .replace(Regex("""\s*•\s*(?:•\s*)+"""), " • ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .trim('•', '-', '|', ':', ',')
            .trim()

        if (hadComplexTemplate && (text.length < 4 || text.count { it.isLetter() } < 3 || text.endsWith("ms"))) {
            return null
        }
        if (hadTemplate) {
            if (text.startsWith("(") || text.endsWith("(")) return null
            if (text.firstOrNull()?.isLowerCase() == true) return null
            if (text.count { it.isLetter() } < 4) return null
        }
        if (isTechnicalTokenString(text)) return null
        if (text.length < 2) return null
        if (text.count { it.isLetter() } < 2 && text.none { it.isDigit() }) return null
        return text
    }

    private fun cleanBalancedKotlinTemplates(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        val n = input.length
        while (i < n) {
            if (i + 1 < n && input[i] == '$' && input[i + 1] == '{') {
                var depth = 1
                var j = i + 2
                var inStr = false
                var strChar = '"'
                var escaped = false
                while (j < n && depth > 0) {
                    val c = input[j]
                    if (inStr) {
                        if (escaped) escaped = false
                        else if (c == '\\') escaped = true
                        else if (c == strChar) inStr = false
                    } else {
                        if (c == '"' || c == '\'') {
                            inStr = true
                            strChar = c
                        } else if (c == '{') {
                            depth++
                        } else if (c == '}') {
                            depth--
                        }
                    }
                    j++
                }
                val expr = input.substring(i + 2, (j - 1).coerceAtLeast(i + 2)).trim()
                val leaf = expr.substringAfterLast('.').substringBefore('(').trim()
                when {
                    leaf in setOf("size", "count", "length", "totalCount") -> sb.append("0")
                    expr.contains("?.") || expr.contains('{') || expr.contains("if ") || expr.contains("when ") -> {
                        // Drop complex conditional/lambda template cleanly
                    }
                    else -> {
                        // Drop bare variable placeholders instead of polluting UI with 'Name', 'Duration Ms', 'File Count'
                    }
                }
                i = j
            } else {
                sb.append(input[i])
                i++
            }
        }
        return sb.toString()
    }

    private fun isTechnicalTokenString(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return true
        // snake_case testTags / IDs / preferences keys (e.g. home_new_project_button)
        if (Regex("""^[a-z][a-z0-9]*(?:_[a-z0-9]+)+$""").matches(t)) return true
        // MIME types (e.g. application/zip, image/*, */*)
        if (Regex("""^[a-z*]+/[a-z0-9.+*-]+$""", RegexOption.IGNORE_CASE).matches(t)) return true
        // package IDs or dotted code references
        if (Regex("""^[a-z]+(\.[a-z0-9_]+){2,}$""").matches(t)) return true
        // bare file paths or globs
        if (t.startsWith("assets/") || t.startsWith("*.") || t.startsWith("res/")) return true
        return false
    }

    private fun stripButtonNoiseArgs(argsSnippet: String): String {
        var cleaned = argsSnippet
        // Strip onClick = { ... }
        val onClickRegex = Regex("""\bonClick\s*=\s*\{""")
        var safety = 0
        while (safety++ < 8) {
            val m = onClickRegex.find(cleaned) ?: break
            val openIdx = m.range.last
            val bal = readBalanced(cleaned, openIdx, '{', '}') ?: break
            cleaned = cleaned.removeRange(m.range.first, bal.second)
        }
        // Strip .testTag("...") and .contentDescription(...) style modifier calls inside args
        cleaned = cleaned.replace(Regex("""\.testTag\s*\([^)]*\)"""), "")
        cleaned = cleaned.replace(Regex("""\.launch\s*\([^)]*\)"""), "")
        return cleaned
    }

    private fun stripOverlayContainerBlocks(source: String): String {
        val masked = maskNamedBlocks(
            source = source,
            regex = Regex("""\b(?:AlertDialog|Dialog|StudioDialog|ModalBottomSheet|BottomSheet|DropdownMenu|Popup|AnimatedVisibility)\s*\(""")
        )
        return maskConditionalGuardBlocks(masked)
    }

    private fun maskNamedBlocks(source: String, regex: Regex): String {
        val sb = StringBuilder(source.length)
        var cursor = 0
        while (cursor < source.length) {
            val match = regex.find(source, cursor)
            if (match == null) {
                sb.append(source, cursor, source.length)
                break
            }
            sb.append(source, cursor, match.range.first)
            val parenBal = readBalanced(source, match.range.last, '(', ')')
            if (parenBal == null) {
                sb.append(source, match.range.first, source.length)
                break
            }
            var endPos = parenBal.second
            while (endPos < source.length && source[endPos].isWhitespace()) endPos++
            if (endPos < source.length && source[endPos] == '{') {
                val bodyBal = readBalanced(source, endPos, '{', '}')
                if (bodyBal != null) {
                    endPos = bodyBal.second
                }
            }
            for (k in match.range.first until endPos) {
                sb.append(if (source[k] == '\n') '\n' else ' ')
            }
            cursor = endPos
        }
        return sb.toString()
    }

    private fun maskConditionalGuardBlocks(source: String): String {
        val guardConditionRegex = Regex(
            """recovery|draft|permission|dismissed|needsnotifications|needsfolder|needsinstall|iserror|haserror|error\s*!=\s*null|isloading|isbuilding|isimporting|showsearch|showdialog|showsheet|showpopup|showmenu|pending|matchingtools|matchingtutorials|syntaxerrors|canrequest|showexit|isapplocked""",
            RegexOption.IGNORE_CASE
        )
        val ifRegex = Regex("""(?<![.\w])if\s*\(""")
        val sb = StringBuilder(source.length)
        var cursor = 0
        while (cursor < source.length) {
            val match = ifRegex.find(source, cursor)
            if (match == null) {
                sb.append(source, cursor, source.length)
                break
            }
            val condBal = readBalanced(source, match.range.last, '(', ')')
            if (condBal == null) {
                sb.append(source, cursor, match.range.last + 1)
                cursor = match.range.last + 1
                continue
            }
            var bodyStart = condBal.second
            while (bodyStart < source.length && source[bodyStart].isWhitespace()) bodyStart++
            if (bodyStart < source.length && source[bodyStart] == '{' && guardConditionRegex.containsMatchIn(condBal.first)) {
                val bodyBal = readBalanced(source, bodyStart, '{', '}')
                if (bodyBal != null) {
                    sb.append(source, cursor, match.range.first)
                    for (k in match.range.first until bodyBal.second) {
                        sb.append(if (source[k] == '\n') '\n' else ' ')
                    }
                    cursor = bodyBal.second
                    continue
                }
            }
            sb.append(source, cursor, condBal.second)
            cursor = condBal.second
        }
        return sb.toString()
    }

    private fun filterMeaningfulSymbols(rawSymbols: Collection<String>): List<String> {
        val noisyPrefixes = listOf(
            "get", "set", "insert", "update", "delete", "remove", "observe", "find",
            "query", "migrate", "create", "build", "decode", "encode", "parse", "format",
            "hash", "compute", "has", "is", "can", "should", "onBind", "onCreateViewHolder"
        )
        val cleaned = rawSymbols
            .asSequence()
            .filter { s ->
                s.length >= 3 &&
                    noisyPrefixes.none { p -> s.startsWith(p) && s != p } &&
                    s !in setOf("Companion", "Factory", "Builder", "Keys", "Holder", "ViewHolder", "Adapter", "equals", "hashCode", "toString")
            }
            .sortedBy { s ->
                when {
                    s.endsWith("Activity") || s.endsWith("Screen") || s.endsWith("Fragment") -> 0
                    s.endsWith("ViewModel") || s.endsWith("Service") || s.endsWith("Engine") -> 1
                    s.firstOrNull()?.isUpperCase() == true -> 2
                    else -> 3
                }
            }
            .distinct()
            .take(36)
            .toList()
        return cleaned
    }

    private fun resolveStringRef(raw: String, strings: Map<String, String>): String {
        val trimmed = raw.trim()
        val m = stringResourceRefRegex.matchEntire(trimmed)
        if (m != null) return strings[m.groupValues[1]] ?: humanizeIdentifier(m.groupValues[1])
        val rMatch = Regex("""R\.string\.([A-Za-z0-9_]+)""").find(trimmed)
        if (rMatch != null && trimmed == rMatch.value) {
            return strings[rMatch.groupValues[1]] ?: humanizeIdentifier(rMatch.groupValues[1])
        }
        return raw
    }

    private fun humanizeIdentifier(raw: String): String {
        val spaced = raw
            .replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
        if (spaced.isEmpty()) return "Enter value"
        return spaced.split(Regex("\\s+")).joinToString(" ") { w ->
            w.replaceFirstChar { c -> c.uppercase() }
        }
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun readBalanced(src: String, openIdx: Int, openCh: Char, closeCh: Char): Pair<String, Int>? {
        if (openIdx < 0 || openIdx >= src.length || src[openIdx] != openCh) return null
        var depth = 0
        var inStr = false
        var strChar = '"'
        var escaped = false
        for (i in openIdx until src.length) {
            val c = src[i]
            if (inStr) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == strChar) inStr = false
                continue
            }
            if (c == '"' || c == '\'') {
                inStr = true
                strChar = c
            } else if (c == openCh) {
                depth++
            } else if (c == closeCh) {
                depth--
                if (depth == 0) {
                    return src.substring(openIdx + 1, i) to (i + 1)
                }
            }
        }
        return null
    }

    private fun jsonStr(s: String): String = buildString(s.length + 4) {
        append('"')
        s.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }
}
