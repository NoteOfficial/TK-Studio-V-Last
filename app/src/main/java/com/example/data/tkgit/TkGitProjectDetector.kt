package com.example.data.tkgit

import com.example.data.MultiLanguageLiveRuntime
import com.example.data.WebToApkWrapperEngine
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader

/**
 * Real configuration-reading Android/Gradle/Kotlin/Java Project Detector.
 * Parses settings.gradle(.kts), gradle-wrapper.properties, gradle/libs.versions.toml,
 * module build.gradle(.kts), AndroidManifest.xml, and source trees without inventing config.
 */
object TkGitProjectDetector {

    private val ignoredDirs = setOf(".git", ".tkstudio_git", ".tkstudio_repair_backups", ".gradle", "build", "builds", ".idea", "node_modules", ".next")

    fun analyzeProjectDirectory(
        projectId: String,
        projectName: String,
        projectDir: File
    ): TkGitProjectAnalysis {
        if (!projectDir.exists() || !projectDir.isDirectory) {
            return emptyAnalysis(projectId, projectName, projectDir.absolutePath)
        }

        val allFiles = projectDir.walkTopDown()
            .onEnter { dir -> dir.name !in ignoredDirs }
            .filter { it.isFile }
            .toList()

        fun depthFromRoot(file: File): Int =
            runCatching { file.relativeTo(projectDir).path.replace('\\', '/').count { it == '/' } }.getOrDefault(99)

        val settingsKts = allFiles.filter { it.name == "settings.gradle.kts" }.minByOrNull { depthFromRoot(it) }
        val settingsGroovy = allFiles.filter { it.name == "settings.gradle" }.minByOrNull { depthFromRoot(it) }
        val gradleRootDir = settingsKts?.parentFile ?: settingsGroovy?.parentFile ?: projectDir

        val wrapperProps = File(gradleRootDir, "gradle/wrapper/gradle-wrapper.properties").takeIf { it.exists() }
            ?: allFiles.filter { it.name == "gradle-wrapper.properties" }.minByOrNull { depthFromRoot(it) }
        val versionCatalog = File(gradleRootDir, "gradle/libs.versions.toml").takeIf { it.exists() }
            ?: allFiles.filter { it.name == "libs.versions.toml" }.minByOrNull { depthFromRoot(it) }
        val rootBuildKts = File(gradleRootDir, "build.gradle.kts").takeIf { it.exists() }
            ?: allFiles.filter { it.name == "build.gradle.kts" && it.parentFile?.canonicalPath == gradleRootDir.canonicalPath }.firstOrNull()
        val rootBuildGroovy = File(gradleRootDir, "build.gradle").takeIf { it.exists() }
            ?: allFiles.filter { it.name == "build.gradle" && it.parentFile?.canonicalPath == gradleRootDir.canonicalPath }.firstOrNull()

        val catalogMap = versionCatalog?.let { parseVersionCatalog(it.readText()) } ?: CatalogParsed()
        val gradleWrapperVer = wrapperProps?.let { parseGradleWrapperVersion(it.readText()) }

        // Detect AGP & Kotlin versions from root build.gradle* or version catalog
        val rootBuildText = (rootBuildKts ?: rootBuildGroovy)?.readText().orEmpty()
        var agpVer = extractAgpVersion(rootBuildText, catalogMap)
        var kotlinVer = extractKotlinVersion(rootBuildText, catalogMap)
        var javaVer = extractJavaCompatibility(rootBuildText)

        val settingsText = (settingsKts ?: settingsGroovy)?.readText().orEmpty()
        val declaredIncludes = parseIncludedModules(settingsText)

        // Locate all Gradle module directories relative to gradleRootDir AND recursively from allFiles
        val discoveredModuleDirs = linkedSetOf<Pair<String, File>>()
        declaredIncludes.forEach { modPath ->
            val rel = modPath.trimStart(':').replace(':', File.separatorChar)
            val dir = File(gradleRootDir, rel)
            if (dir.exists() && dir.isDirectory) {
                discoveredModuleDirs.add(modPath to dir)
            }
        }
        // Auto-discover any module directory containing build.gradle(.kts) other than the top-level settings root
        allFiles.asSequence()
            .filter { it.name == "build.gradle.kts" || it.name == "build.gradle" }
            .mapNotNull { it.parentFile }
            .distinctBy { it.canonicalPath }
            .forEach { modDir ->
                val isRootBuildWithSettings = (settingsKts != null || settingsGroovy != null) &&
                    modDir.canonicalPath == gradleRootDir.canonicalPath
                if (!isRootBuildWithSettings && discoveredModuleDirs.none { it.second.canonicalPath == modDir.canonicalPath }) {
                    val relPath = runCatching { modDir.relativeTo(gradleRootDir).path.replace('\\', '/') }.getOrDefault(modDir.name)
                    val modPath = if (relPath.isBlank() || relPath == ".") ":app" else ":" + relPath.replace('/', ':')
                    discoveredModuleDirs.add(modPath to modDir)
                }
            }
        if (discoveredModuleDirs.isEmpty() && (rootBuildKts != null || rootBuildGroovy != null)) {
            discoveredModuleDirs.add(":app" to gradleRootDir)
        }

        val modules = mutableListOf<TkGitModuleInfo>()
        discoveredModuleDirs.forEach { (modPath, modDir) ->
            val info = analyzeModule(modPath, projectDir, modDir, catalogMap)
            modules.add(info)
            if (agpVer == null) agpVer = extractAgpVersion(readModuleBuildText(modDir), catalogMap)
            if (kotlinVer == null) kotlinVer = extractKotlinVersion(readModuleBuildText(modDir), catalogMap)
            if (javaVer == null) javaVer = extractJavaCompatibility(readModuleBuildText(modDir))
        }

        val manifestFiles = allFiles.filter { it.name == "AndroidManifest.xml" }
        val mainManifest = manifestFiles.firstOrNull {
            it.relativeTo(projectDir).path.replace('\\', '/').contains("main/AndroidManifest.xml")
        } ?: manifestFiles.firstOrNull()
        val parsedManifest = mainManifest?.let { parseManifestXml(it.readText()) }

        val totalKt = allFiles.count { it.extension.equals("kt", true) }
        val totalJava = allFiles.count { it.extension.equals("java", true) }
        val totalXml = allFiles.count { it.extension.equals("xml", true) }
        val totalAssets = allFiles.count {
            val rel = it.relativeTo(projectDir).path.replace('\\', '/')
            rel.contains("/assets/") || rel.startsWith("assets/") || rel.startsWith("www/") ||
                rel.startsWith("out/") || rel.startsWith("dist/") || rel.startsWith("public/")
        }
        val hasNdk = allFiles.any {
            it.name == "CMakeLists.txt" || it.extension.lowercase() in setOf("c", "cpp", "cc", "h", "hpp") || it.name == "Android.mk"
        }
        val resolvedHtmlEntry = WebToApkWrapperEngine.resolveHtmlEntryFile(projectDir)
        val hasNextOrReact = MultiLanguageLiveRuntime.resolveNextJsOrReactEntry(projectDir) != null
        val hasPython = allFiles.any { it.extension.equals("py", true) }
        val hasHtml = resolvedHtmlEntry != null ||
            hasNextOrReact ||
            hasPython ||
            allFiles.any { it.extension.equals("html", true) || it.extension.equals("htm", true) }

        val mainAppModule = modules.firstOrNull { it.isApplication }?.gradlePath ?: modules.firstOrNull()?.gradlePath
        val usesKts = settingsKts != null || rootBuildKts != null || modules.any { it.usesKotlinDsl }
        val usesGroovy = settingsGroovy != null || rootBuildGroovy != null || modules.any { !it.usesKotlinDsl }
        val gradleDslLabel = when {
            usesKts && usesGroovy -> "Mixed Kotlin DSL + Groovy"
            usesKts -> "Kotlin DSL (.kts)"
            usesGroovy -> "Groovy (.gradle)"
            allFiles.any { it.name == "next.config.js" || it.name == "next.config.mjs" || it.name == "next.config.ts" } -> "Next.js Web"
            allFiles.any { it.name == "vite.config.ts" || it.name == "vite.config.js" } -> "Vite Web"
            allFiles.any { it.name == "package.json" } -> "Web / Node Workspace"
            else -> "No Gradle Scripts"
        }

        val buildTypeKind = when {
            hasNdk -> TkGitBuildTypeKind.NATIVE_NDK
            modules.size > 1 -> TkGitBuildTypeKind.MULTI_MODULE_GRADLE
            modules.isNotEmpty() && modules.all { it.isLibrary && !it.isApplication } -> TkGitBuildTypeKind.ANDROID_LIBRARY
            totalKt > 0 && totalJava > 0 -> TkGitBuildTypeKind.MIXED_KOTLIN_JAVA
            totalKt > 0 -> TkGitBuildTypeKind.KOTLIN_ANDROID
            totalJava > 0 -> TkGitBuildTypeKind.JAVA_ANDROID
            hasHtml -> TkGitBuildTypeKind.WEB_TO_APK
            else -> TkGitBuildTypeKind.BLANK_OR_CUSTOM
        }

        val allExternalDeps = (modules.flatMap { it.declaredDependencies } + catalogMap.libraries.values).distinct()
        val hasExternalDeps = allExternalDeps.isNotEmpty()
        val hasCatalogEntries = catalogMap.libraries.isNotEmpty() || catalogMap.plugins.isNotEmpty()
        val hasGradleScriptsAnywhere = settingsKts != null || settingsGroovy != null ||
            rootBuildKts != null || rootBuildGroovy != null || modules.isNotEmpty() ||
            versionCatalog != null || allFiles.any { it.name == "build.gradle.kts" || it.name == "build.gradle" }
        val nonUiExternalPrefixes = listOf(
            "import androidx.room.",
            "import androidx.lifecycle.",
            "import androidx.navigation.",
            "import androidx.work.",
            "import androidx.hilt.",
            "import dagger.hilt.",
            "import retrofit2.",
            "import okhttp3.",
            "import com.google.firebase.",
            "import io.coil",
            "import io.ktor.",
            "import kotlinx.serialization."
        )
        val externalImportPrefixes = listOf("import androidx.compose.") + nonUiExternalPrefixes
        val externalImports = linkedSetOf<String>()
        var hasNonUiExternalImport = false
        val codeFiles = allFiles.filter { it.extension.equals("kt", true) || it.extension.equals("java", true) }
        codeFiles
            .take(120)
            .forEach { srcFile ->
                runCatching {
                    srcFile.bufferedReader().useLines { lines ->
                        lines.take(80).forEach { line ->
                            val trimmed = line.trim()
                            val matched = externalImportPrefixes.firstOrNull { trimmed.startsWith(it) }
                            if (matched != null) {
                                externalImports.add(matched.removePrefix("import ").trimEnd('.'))
                                if (nonUiExternalPrefixes.any { trimmed.startsWith(it) }) {
                                    hasNonUiExternalImport = true
                                }
                            }
                        }
                    }
                }
            }
        val jarOrAarPresent = allFiles.any { it.extension.lowercase() in setOf("jar", "aar") }
        val isLightweightStudioUiAst = !hasGradleScriptsAnywhere &&
            !hasCatalogEntries &&
            !hasNdk &&
            !jarOrAarPresent &&
            !hasNonUiExternalImport &&
            codeFiles.size <= 16
        val effectiveExternalFrameworkImports = if (isLightweightStudioUiAst) emptyList() else externalImports.toList()
        val hasNativeSource = totalKt > 0 || totalJava > 0
        val requiresUpstreamGradle = hasNativeSource || hasExternalDeps || modules.size > 1 || hasNdk ||
            hasCatalogEntries || effectiveExternalFrameworkImports.isNotEmpty() ||
            modules.any { mod -> mod.declaredPlugins.any { p -> p.contains("compose") || p.contains("ksp") || p.contains("kapt") || p.contains("hilt") || p.contains("android") } }

        val uiAstSupported = false
        val securityWarnings = collectSecurityWarnings(allFiles, projectDir, rootBuildText)

        return TkGitProjectAnalysis(
            projectId = projectId,
            projectName = projectName,
            projectRootPath = projectDir.absolutePath,
            buildTypeKind = buildTypeKind,
            gradleDslLabel = gradleDslLabel,
            hasGradleWrapper = File(gradleRootDir, "gradlew").exists() || wrapperProps != null,
            gradleWrapperVersion = gradleWrapperVer,
            hasVersionCatalog = versionCatalog != null,
            agpVersion = agpVer,
            kotlinPluginVersion = kotlinVer,
            requiredJavaVersion = javaVer ?: "11",
            modules = modules,
            mainAppModule = mainAppModule,
            isMultiModule = modules.size > 1,
            hasAndroidManifest = mainManifest != null,
            manifestPackageId = parsedManifest?.packageId
                ?: modules.firstOrNull { it.isApplication }?.namespaceOrAppId
                ?: modules.firstOrNull { !it.namespaceOrAppId.isNullOrBlank() }?.namespaceOrAppId,
            manifestPermissions = parsedManifest?.permissions ?: emptyList(),
            totalKotlinFiles = totalKt,
            totalJavaFiles = totalJava,
            totalXmlFiles = totalXml,
            totalAssetFiles = totalAssets,
            hasNativeNdk = hasNdk,
            isOnDeviceUiAstSupported = uiAstSupported,
            isOnDeviceWebApkSupported = hasHtml,
            requiresUpstreamGradleDaemon = requiresUpstreamGradle,
            securityWarnings = securityWarnings,
            analyzedAt = System.currentTimeMillis(),
            externalFrameworkImports = effectiveExternalFrameworkImports
        )
    }

    private fun readModuleBuildText(modDir: File): String {
        val kts = File(modDir, "build.gradle.kts").takeIf { it.exists() }?.readText().orEmpty()
        val groovy = File(modDir, "build.gradle").takeIf { it.exists() }?.readText().orEmpty()
        return if (kts.isNotBlank()) kts else groovy
    }

    private fun analyzeModule(
        modPath: String,
        projectRoot: File,
        modDir: File,
        catalog: CatalogParsed
    ): TkGitModuleInfo {
        val ktsFile = File(modDir, "build.gradle.kts").takeIf { it.exists() }
        val groovyFile = File(modDir, "build.gradle").takeIf { it.exists() }
        val text = (ktsFile ?: groovyFile)?.readText().orEmpty()
        val relDir = runCatching {
            val r = modDir.relativeTo(projectRoot).path.replace('\\', '/')
            r.ifBlank { "." }
        }.getOrDefault(".")

        val plugins = extractPlugins(text, catalog)
        val isApp = plugins.any { it.contains("com.android.application") || it.contains("android.application") } ||
            text.contains("applicationId")
        val isLib = !isApp && plugins.any { it.contains("com.android.library") || it.contains("android.library") }

        val appId = Regex("""applicationId\s*(?:=|\s)\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1)
            ?: Regex("""namespace\s*(?:=|\s)\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1)
        val compileSdk = Regex("""compileSdk(?:\s*=|\s+)\s*(\d{2})""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("""compileSdk\s*\{\s*version\s*=\s*release\((\d{2})\)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val minSdk = Regex("""minSdk(?:Version)?\s*=?\s*(\d{1,2})""").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val targetSdk = Regex("""targetSdk(?:Version)?\s*=?\s*(\d{1,2})""").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val versionName = Regex("""versionName\s*=?\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1)
        val versionCode = Regex("""versionCode\s*=?\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()

        val buildTypes = extractNamedBlocks(text, "buildTypes").ifEmpty { listOf("debug", "release") }
        val flavors = extractNamedBlocks(text, "productFlavors")
        val signingConfigs = extractNamedBlocks(text, "signingConfigs")
        val dependencies = extractDependencies(text, catalog)

        val modFiles = modDir.walkTopDown()
            .onEnter { dir -> dir.name !in ignoredDirs }
            .filter { it.isFile }
            .toList()

        return TkGitModuleInfo(
            gradlePath = modPath,
            directoryRelPath = relDir,
            isApplication = isApp,
            isLibrary = isLib,
            usesKotlinDsl = ktsFile != null,
            namespaceOrAppId = appId,
            compileSdk = compileSdk,
            minSdk = minSdk,
            targetSdk = targetSdk,
            versionName = versionName,
            versionCode = versionCode,
            buildTypes = buildTypes,
            productFlavors = flavors,
            signingConfigs = signingConfigs,
            declaredDependencies = dependencies,
            declaredPlugins = plugins,
            kotlinFileCount = modFiles.count { it.extension.equals("kt", true) },
            javaFileCount = modFiles.count { it.extension.equals("java", true) },
            xmlResourceCount = modFiles.count { it.extension.equals("xml", true) },
            assetFileCount = modFiles.count { it.relativeTo(modDir).path.replace('\\', '/').contains("assets/") },
            hasNativeCode = modFiles.any { it.name == "CMakeLists.txt" || it.extension.lowercase() in setOf("c", "cpp", "h") }
        )
    }

    private fun extractNamedBlocks(text: String, sectionName: String): List<String> {
        val out = linkedSetOf<String>()
        val idx = text.indexOf(sectionName)
        if (idx < 0) return emptyList()
        val slice = text.substring(idx).take(2200)
        Regex("""create\(["']([A-Za-z0-9_-]+)["']\)""").findAll(slice).forEach { m ->
            out.add(m.groupValues[1])
        }
        Regex("""^\s*([a-zA-Z][A-Za-z0-9_-]*)\s*\{""", RegexOption.MULTILINE).findAll(slice).forEach { m ->
            val name = m.groupValues[1]
            if (name !in setOf(sectionName, "all", "unitTests", "signingConfigs", "buildTypes", "productFlavors", "create", "getByName")) {
                out.add(name)
            }
        }
        return out.toList()
    }

    private fun extractPlugins(text: String, catalog: CatalogParsed): List<String> {
        val out = linkedSetOf<String>()
        Regex("""id\s*\(\s*["']([^"']+)["']\s*\)(?:\s*version\s*["']([^"']+)["'])?""").findAll(text).forEach { m ->
            val id = m.groupValues[1]
            val ver = m.groupValues[2].takeIf { it.isNotBlank() }
            out.add(if (ver != null) "$id:$ver" else id)
        }
        Regex("""id\s+["']([^"']+)["'](?:\s+version\s+["']([^"']+)["'])?""").findAll(text).forEach { m ->
            val id = m.groupValues[1]
            val ver = m.groupValues[2].takeIf { it.isNotBlank() }
            out.add(if (ver != null) "$id:$ver" else id)
        }
        Regex("""alias\s*\(\s*libs\.plugins\.([A-Za-z0-9_.]+)\s*\)""").findAll(text).forEach { m ->
            val aliasKey = m.groupValues[1].replace('.', '-')
            val resolved = catalog.plugins[aliasKey] ?: "libs.plugins.${m.groupValues[1]}"
            out.add(resolved)
        }
        return out.toList()
    }

    private fun extractDependencies(text: String, catalog: CatalogParsed): List<String> {
        val out = linkedSetOf<String>()
        val confRegex = """(?:["']?(?:implementation|api|compileOnly|runtimeOnly|testImplementation|androidTestImplementation|ksp|kapt|annotationProcessor)["']?)"""
        Regex("""$confRegex\s*\(?\s*["']([^"'\n]+:[^"'\n]+:[^"'\n]+)["']\s*\)?""").findAll(text).forEach { m ->
            out.add(m.groupValues[1].trim())
        }
        Regex("""$confRegex\s*\(\s*(?:platform\s*\(\s*)?libs\.([A-Za-z0-9_.]+)\s*\)?""").findAll(text).forEach { m ->
            val key = m.groupValues[1].replace('.', '-')
            val resolved = catalog.libraries[key] ?: "libs.${m.groupValues[1]}"
            out.add(resolved)
        }
        return out.toList()
    }

    private data class CatalogParsed(
        val versions: Map<String, String> = emptyMap(),
        val libraries: Map<String, String> = emptyMap(),
        val plugins: Map<String, String> = emptyMap()
    )

    private fun parseVersionCatalog(toml: String): CatalogParsed {
        val versions = linkedMapOf<String, String>()
        val libs = linkedMapOf<String, String>()
        val plugins = linkedMapOf<String, String>()
        var section = ""
        toml.lineSequence().forEach { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.removeSurrounding("[", "]").trim().lowercase()
                return@forEach
            }
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) return@forEach
            val key = line.substring(0, eqIdx).trim()
            val value = line.substring(eqIdx + 1).trim()
            when (section) {
                "versions" -> {
                    versions[key] = value.trim('"', '\'')
                }
                "libraries" -> {
                    val group = Regex("""group\s*=\s*["']([^"']+)["']""").find(value)?.groupValues?.get(1)
                    val name = Regex("""name\s*=\s*["']([^"']+)["']""").find(value)?.groupValues?.get(1)
                    val module = Regex("""module\s*=\s*["']([^"']+)["']""").find(value)?.groupValues?.get(1)
                    val verRef = Regex("""version\.ref\s*=\s*["']([^"']+)["']""").find(value)?.groupValues?.get(1)
                    val verDirect = Regex("""version\s*=\s*["']([^"']+)["']""").find(value)?.groupValues?.get(1)
                    val resolvedVer = verRef?.let { versions[it] } ?: verDirect
                    val coord = when {
                        group != null && name != null -> "$group:$name${resolvedVer?.let { ":$it" } ?: ""}"
                        module != null -> "$module${resolvedVer?.let { ":$it" } ?: ""}"
                        else -> value.trim('"', '\'')
                    }
                    libs[key] = coord
                }
                "plugins" -> {
                    val id = Regex("""id\s*=\s*["']([^"']+)["']""").find(value)?.groupValues?.get(1)
                    val verRef = Regex("""version\.ref\s*=\s*["']([^"']+)["']""").find(value)?.groupValues?.get(1)
                    val verDirect = Regex("""version\s*=\s*["']([^"']+)["']""").find(value)?.groupValues?.get(1)
                    val resolvedVer = verRef?.let { versions[it] } ?: verDirect
                    if (id != null) {
                        plugins[key] = if (resolvedVer != null) "$id:$resolvedVer" else id
                    }
                }
            }
        }
        return CatalogParsed(versions, libs, plugins)
    }

    private fun parseGradleWrapperVersion(props: String): String? =
        Regex("""distributionUrl\s*=.*gradle-([0-9.]+)""").find(props)?.groupValues?.get(1)

    private fun extractAgpVersion(text: String, catalog: CatalogParsed): String? {
        catalog.versions["agp"]?.let { return it }
        catalog.plugins.values.firstOrNull { it.startsWith("com.android.application:") }?.let {
            return it.substringAfter(':')
        }
        return Regex("""com\.android\.(?:application|library|tools\.build:gradle)[^"'\n]*["':]([0-9]+\.[0-9]+(?:\.[0-9]+)?)""")
            .find(text)?.groupValues?.get(1)
    }

    private fun extractKotlinVersion(text: String, catalog: CatalogParsed): String? {
        catalog.versions["kotlin"]?.let { return it }
        catalog.plugins.values.firstOrNull { it.startsWith("org.jetbrains.kotlin.") }?.substringAfter(':', "")?.takeIf { it.isNotBlank() }?.let {
            return it
        }
        return Regex("""kotlin[^"'\n]*version\s*["']([0-9]+\.[0-9]+(?:\.[0-9]+)?)["']""")
            .find(text)?.groupValues?.get(1)
    }

    private fun extractJavaCompatibility(text: String): String? {
        Regex("""VERSION_(\d{1,2})""").find(text)?.groupValues?.get(1)?.let { return it }
        Regex("""jvmToolchain\s*\(\s*(\d{1,2})\s*\)""").find(text)?.groupValues?.get(1)?.let { return it }
        Regex("""jvmTarget\s*=?\s*["']?(\d{1,2})["']?""").find(text)?.groupValues?.get(1)?.let { return it }
        return null
    }

    private fun parseIncludedModules(settingsText: String): List<String> {
        val out = linkedSetOf<String>()
        Regex("""include\s*\(([^)]+)\)""").findAll(settingsText).forEach { m ->
            Regex("""["'](:[^"']+)["']""").findAll(m.groupValues[1]).forEach { arg ->
                out.add(arg.groupValues[1])
            }
        }
        Regex("""include\s+["'](:[^"'\n]+)["']""").findAll(settingsText).forEach { m ->
            out.add(m.groupValues[1])
        }
        return out.toList()
    }

    private data class ParsedManifestSummary(val packageId: String?, val permissions: List<String>)

    private fun parseManifestXml(xml: String): ParsedManifestSummary {
        var pkg: String? = null
        val perms = linkedSetOf<String>()
        runCatching {
            val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    if (parser.name == "manifest") {
                        pkg = parser.getAttributeValue(null, "package")
                    } else if (parser.name == "uses-permission" || parser.name == "uses-permission-sdk-23") {
                        parser.getAttributeValue(null, "android:name")?.let { perms.add(it) }
                    }
                }
                event = parser.next()
            }
        }
        return ParsedManifestSummary(pkg, perms.toList())
    }

    private fun collectSecurityWarnings(files: List<File>, root: File, rootBuildText: String): List<String> {
        val warnings = mutableListOf<String>()
        val hasGradleScripts = files.any { it.name.startsWith("build.gradle") || it.name.startsWith("settings.gradle") }
        if (hasGradleScripts) {
            warnings.add("Gradle build scripts can execute arbitrary code on build hosts; review scripts before trusting untrusted ZIPs.")
        }
        if (rootBuildText.contains("http://")) {
            warnings.add("Insecure HTTP repository/endpoint URL detected in Gradle configuration.")
        }
        files.filter { it.extension.lowercase() in setOf("kt", "java", "xml", "gradle", "kts", "properties") }.take(60).forEach { f ->
            val rel = f.relativeTo(root).path.replace('\\', '/')
            val txt = runCatching { f.readText() }.getOrDefault("")
            if (txt.contains("usesCleartextTraffic=\"true\"")) {
                warnings.add("$rel allows cleartext HTTP traffic.")
            }
            if (Regex("""(?:AIza[0-9A-Za-z_-]{20,}|ghp_[0-9A-Za-z]{20,})""").containsMatchIn(txt)) {
                warnings.add("$rel may contain an embedded API key or token literal.")
            }
        }
        return warnings.distinct()
    }

    private fun emptyAnalysis(id: String, name: String, path: String) = TkGitProjectAnalysis(
        projectId = id,
        projectName = name,
        projectRootPath = path,
        buildTypeKind = TkGitBuildTypeKind.BLANK_OR_CUSTOM,
        gradleDslLabel = "Missing Workspace",
        hasGradleWrapper = false,
        gradleWrapperVersion = null,
        hasVersionCatalog = false,
        agpVersion = null,
        kotlinPluginVersion = null,
        requiredJavaVersion = null,
        modules = emptyList(),
        mainAppModule = null,
        isMultiModule = false,
        hasAndroidManifest = false,
        manifestPackageId = null,
        manifestPermissions = emptyList(),
        totalKotlinFiles = 0,
        totalJavaFiles = 0,
        totalXmlFiles = 0,
        totalAssetFiles = 0,
        hasNativeNdk = false,
        isOnDeviceUiAstSupported = false,
        isOnDeviceWebApkSupported = false,
        requiresUpstreamGradleDaemon = false,
        securityWarnings = listOf("Project directory not found."),
        analyzedAt = System.currentTimeMillis()
    )
}
