package com.example.data

import com.example.model.BuildConfigSpec
import com.example.model.ProjectMetadata
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader

data class NativeUiNode(
    val kind: String, // "section", "heading", "text", "input", "switch", "button"
    val text: String,
    val detail: String = ""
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
    private val textCallRegex = Regex("""\bText\s*\(\s*(?:text\s*=\s*)?["']([^"']+)["']""")
    private val buttonWithTextRegex = Regex(
        """\b(?:Button|OutlinedButton|ElevatedButton|TextButton|FloatingActionButton|ExtendedFloatingActionButton|StudioPrimaryButton|StudioSecondaryButton)\s*\(([\s\S]{0,400}?)\)""",
        RegexOption.MULTILINE
    )
    private val inputRegex = Regex(
        """\b(?:OutlinedTextField|TextField|BasicTextField)\s*\(([\s\S]{0,300}?)\)""",
        RegexOption.MULTILINE
    )
    private val switchRegex = Regex("""\b(?:Switch|Checkbox)\s*\(""")
    private val labelTextAttrRegex = Regex("""(?:label|placeholder|text)\s*=\s*(?:\{\s*Text\s*\(\s*)?["']([^"']+)["']""")
    private val toastRegex = Regex("""Toast\.makeText\s*\([^,]+,\s*["']([^"']+)["']""")
    private val cardOrScaffoldRegex = Regex("""\b(?:Card|GlassCard|Scaffold|TopAppBar|Surface)\b""")
    private val setTextRegex = Regex("""\.setText\s*\(\s*["']([^"']+)["']\s*\)""")
    private val xmlAttrTextRegex = Regex("""<(TextView|Button|EditText|Switch|CheckBox)\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
    private val androidTextAttrRegex = Regex("""android:(?:text|hint)\s*=\s*["']([^"']+)["']""")
    private val hexColorRegex = Regex("""#([0-9a-fA-F]{6})\b""")

    fun compileProject(
        projectDir: File,
        project: ProjectMetadata,
        config: BuildConfigSpec
    ): NativeUiCompileResult {
        val allFiles = projectDir.walkTopDown()
            .filter {
                it.isFile &&
                    !it.absolutePath.contains("${File.separator}.tkstudio_git") &&
                    !it.absolutePath.contains("${File.separator}.tkstudio_repair_backups") &&
                    !it.absolutePath.contains("${File.separator}builds")
            }
            .sortedBy { it.relativeTo(projectDir).path }
            .toList()

        val relFiles = allFiles.map { it.relativeTo(projectDir).path.replace(File.separatorChar, '/') }
        val stringMap = parseStringsXmlMap(allFiles)
        val manifestInfo = parseProjectManifest(allFiles, stringMap)
        val gradleMeta = parseGradleProjectMetadata(allFiles)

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
        var extractedAccent = "#4169FF"

        val codeFiles = allFiles
            .filter { it.extension.lowercase() in setOf("kt", "java") }
            .sortedWith(
                compareBy<File>(
                    { f ->
                        val n = f.nameWithoutExtension.lowercase()
                        when {
                            n.endsWith("activity") -> 0
                            n.contains("home") || n.contains("main") -> 1
                            n.contains("screen") || n.contains("fragment") -> 2
                            n.contains("theme") || n.contains("color") || n.contains("type") ||
                                n.contains("component") || n.contains("util") || n.contains("model") -> 4
                            else -> 3
                        }
                    },
                    { it.relativeTo(projectDir).path }
                )
            )
        codeFiles.forEach { file ->
            val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
            val text = runCatching { file.readText() }.getOrDefault("")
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

            val parsedFromFile = extractUiNodesFromCode(rel, text, stringMap)
            if (parsedFromFile.isNotEmpty()) {
                nodes.add(NativeUiNode("section", file.name))
                nodes.addAll(parsedFromFile)
            }
        }

        // Also inspect XML layout files if present
        allFiles.filter {
            it.extension.equals("xml", true) &&
                it.relativeTo(projectDir).path.replace(File.separatorChar, '/').contains("layout/")
        }.forEach { layoutFile ->
            val xmlText = runCatching { layoutFile.readText() }.getOrDefault("")
            val layoutNodes = extractUiNodesFromXmlLayout(xmlText, stringMap)
            if (layoutNodes.isNotEmpty()) {
                nodes.add(NativeUiNode("section", layoutFile.name))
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
            nodes.add(NativeUiNode("input", "Workspace input / command"))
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
            extractUiNodesFromXmlLayout(code, emptyMap())
        } else {
            extractUiNodesFromCode(relPath, code, emptyMap())
        }
        if (nodes.isNotEmpty()) return nodes
        return listOf(
            NativeUiNode("heading", fallbackTitle.ifBlank { relPath }),
            NativeUiNode("text", "Source ready in $relPath (${code.lines().size} lines)"),
            NativeUiNode("button", "Run $fallbackTitle", "Executed $relPath on NativeApp runtime")
        )
    }

    private fun extractUiNodesFromCode(
        relPath: String,
        source: String,
        strings: Map<String, String>
    ): List<NativeUiNode> {
        val out = mutableListOf<NativeUiNode>()
        val buttonLabelsSeen = linkedSetOf<String>()
        val toastMsgs = toastRegex.findAll(source).map { it.groupValues[1] }.toList()

        // 1. Balanced Compose Button/FAB extraction supporting nested calls inside onClick = { ... }
        val btnStartRegex = Regex("""\b(?:Button|OutlinedButton|ElevatedButton|TextButton|FloatingActionButton|ExtendedFloatingActionButton|StudioPrimaryButton|StudioSecondaryButton)\s*\(""")
        btnStartRegex.findAll(source).forEach { match ->
            val argsResult = readBalanced(source, match.range.last, '(', ')') ?: return@forEach
            val argsSnippet = argsResult.first
            var nextPos = argsResult.second
            while (nextPos < source.length && source[nextPos].isWhitespace()) nextPos++
            val bodySnippet = if (nextPos < source.length && source[nextPos] == '{') {
                readBalanced(source, nextPos, '{', '}')?.first.orEmpty()
            } else ""

            val trailingLabel = textCallRegex.find(bodySnippet)?.groupValues?.get(1)
            val argTextAttr = labelTextAttrRegex.find(argsSnippet)?.groupValues?.get(1)
            val toastInClick = toastRegex.find(argsSnippet)?.groupValues?.get(1)
                ?: toastRegex.find(bodySnippet)?.groupValues?.get(1)
                ?: toastMsgs.firstOrNull().orEmpty()
            val lbl = trailingLabel ?: argTextAttr ?: if (toastRegex.containsMatchIn(argsSnippet)) null else Regex("""["']([^"']+)["']""").find(argsSnippet)?.groupValues?.get(1)
            val resolved = lbl?.let { sanitizeUiText(resolveStringRef(it, strings)) }
            if (!resolved.isNullOrBlank() && buttonLabelsSeen.add(resolved)) {
                val safeToast = sanitizeUiText(toastInClick).orEmpty()
                out.add(NativeUiNode("button", resolved, safeToast))
            }
        }

        // 2. Balanced Input fields extraction (inferring placeholder/label/R.string or camelCase value var)
        val inputStartRegex = Regex("""\b(?:OutlinedTextField|TextField|BasicTextField)\s*\(""")
        val stringResCallRegex = Regex("""(?:stringResource|getString)\s*\(\s*R\.string\.([A-Za-z0-9_]+)\s*\)""")
        val valueVarRegex = Regex("""value\s*=\s*([A-Za-z_][A-Za-z0-9_]*)""")
        inputStartRegex.findAll(source).forEach { match ->
            val argsSnippet = readBalanced(source, match.range.last, '(', ')')?.first.orEmpty()
            var nextPos = (readBalanced(source, match.range.last, '(', ')')?.second ?: argsSnippet.length)
            while (nextPos < source.length && source[nextPos].isWhitespace()) nextPos++
            val directLbl = labelTextAttrRegex.find(argsSnippet)?.groupValues?.get(1)
            val resLbl = stringResCallRegex.find(argsSnippet)?.groupValues?.get(1)?.let { strings[it] ?: humanizeIdentifier(it) }
            val inferredVarLbl = valueVarRegex.find(argsSnippet)?.groupValues?.get(1)
                ?.takeIf { it !in setOf("it", "text", "value", "state", "str", "input") }
                ?.let { humanizeIdentifier(it) }
            val lbl = directLbl ?: resLbl ?: inferredVarLbl ?: "Input"
            val resolved = sanitizeUiText(resolveStringRef(lbl, strings)) ?: "Input"
            buttonLabelsSeen.add(resolved) // avoid duplicating label = { Text("...") } as standalone text
            out.add(NativeUiNode("input", resolved))
        }

        // Extract Text nodes (promoting first text to heading if not already a button label)
        var headingAdded = false
        textCallRegex.findAll(source).forEach { m ->
            val txt = sanitizeUiText(resolveStringRef(m.groupValues[1], strings))
            if (txt != null && txt !in buttonLabelsSeen) {
                if (!headingAdded) {
                    out.add(0, NativeUiNode("heading", txt))
                    headingAdded = true
                } else {
                    out.add(NativeUiNode("text", txt))
                }
            }
        }

        // Also resolve Text(stringResource(R.string.key)) calls
        Regex("""\bText\s*\(\s*(?:text\s*=\s*)?stringResource\s*\(\s*R\.string\.([A-Za-z0-9_]+)\s*\)""").findAll(source).forEach { m ->
            val resolved = sanitizeUiText(strings[m.groupValues[1]] ?: humanizeIdentifier(m.groupValues[1]))
            if (resolved != null && resolved !in buttonLabelsSeen) {
                if (!headingAdded) {
                    out.add(0, NativeUiNode("heading", resolved))
                    headingAdded = true
                } else {
                    out.add(NativeUiNode("text", resolved))
                }
            }
        }

        setTextRegex.findAll(source).forEach { m ->
            val txt = sanitizeUiText(resolveStringRef(m.groupValues[1], strings))
            if (txt != null) {
                if (!headingAdded) {
                    out.add(0, NativeUiNode("heading", txt))
                    headingAdded = true
                } else {
                    out.add(NativeUiNode("text", txt))
                }
            }
        }

        if (switchRegex.containsMatchIn(source)) {
            out.add(NativeUiNode("switch", "Enable Feature Toggle"))
        }

        return out
    }

    private fun extractUiNodesFromXmlLayout(
        xml: String,
        strings: Map<String, String>
    ): List<NativeUiNode> {
        val out = mutableListOf<NativeUiNode>()
        xmlAttrTextRegex.findAll(xml).forEach { m ->
            val tag = m.groupValues[1].lowercase()
            val attrs = m.groupValues[2]
            val rawText = androidTextAttrRegex.find(attrs)?.groupValues?.get(1).orEmpty()
            val resolved = resolveStringRef(rawText, strings)
            when (tag) {
                "textview" -> if (resolved.isNotBlank()) out.add(NativeUiNode("text", resolved))
                "button" -> out.add(NativeUiNode("button", resolved.ifBlank { "Action" }))
                "edittext" -> out.add(NativeUiNode("input", resolved.ifBlank { "Enter value" }))
                "switch", "checkbox" -> out.add(NativeUiNode("switch", resolved.ifBlank { "Toggle" }))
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
        strings: Map<String, String>
    ): ParsedManifestInfo {
        val manifest = allFiles.firstOrNull {
            it.name == "AndroidManifest.xml" && it.absolutePath.contains("src/main")
        } ?: allFiles.firstOrNull { it.name == "AndroidManifest.xml" } ?: return ParsedManifestInfo()

        val xml = runCatching { manifest.readText() }.getOrNull() ?: return ParsedManifestInfo()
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

    private fun parseStringsXmlMap(allFiles: List<File>): Map<String, String> {
        val stringFiles = allFiles.filter { it.name == "strings.xml" }
            .sortedBy { if (it.absolutePath.contains("values${File.separator}strings.xml")) 0 else 1 }
        if (stringFiles.isEmpty()) return emptyMap()
        val map = linkedMapOf<String, String>()
        val regex = Regex("""<string\s+name=["']([A-Za-z0-9_]+)["'][^>]*>([\s\S]*?)</string>""")
        stringFiles.forEach { stringsFile ->
            runCatching {
                val xml = stringsFile.readText()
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

    private fun parseGradleProjectMetadata(allFiles: List<File>): ParsedGradleMetadata {
        val gradleFiles = allFiles.filter {
            it.name.equals("build.gradle.kts", true) || it.name.equals("build.gradle", true)
        }.sortedBy { if (it.absolutePath.contains("/app/")) 0 else 1 }

        var pkg: String? = null
        var verName: String? = null
        var verCode: Int? = null
        gradleFiles.forEach { file ->
            val text = runCatching { file.readText() }.getOrNull().orEmpty()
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
        if (text.contains("\${") || text.contains("androidx.") || text.contains("java.lang.")) return null
        text = text.replace(Regex("""\$[A-Za-z_][A-Za-z0-9_]*"""), "").replace(Regex("""\s{2,}"""), " ").trim()
        if (text.length < 2) return null
        if (text.all { !it.isLetterOrDigit() }) return null
        return text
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
        if (spaced.isEmpty()) return "Input"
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
