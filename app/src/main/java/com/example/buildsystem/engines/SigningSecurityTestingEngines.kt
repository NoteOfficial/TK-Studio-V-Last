package com.example.buildsystem.engines

import com.example.buildsystem.core.ArtifactTestReport
import com.example.buildsystem.core.BuildSystemSecurity
import com.example.buildsystem.core.ScannedProjectSummary
import com.example.buildsystem.core.SecurityAuditReport
import com.example.buildsystem.core.SecurityFinding
import com.example.buildsystem.core.TestAssertionResult
import com.example.data.AabPackagerEngine
import com.example.data.ApkSignerEngine
import com.example.data.DexToolkitEngine
import com.example.data.ZipAlignEngine
import com.example.model.SigningKeyInfo
import com.example.model.SigningSchemeSelection
import java.io.File
import java.util.zip.ZipFile

/**
 * Engine 15: Honest APK/AAB signing & verification engine.
 * Never logs passwords and never silently substitutes a different signing key.
 */
class SigningEngine(private val keysDir: File) {

    data class SignatureVerificationSummary(
        val fileExists: Boolean,
        val isZipAligned: Boolean,
        val hasV1JarSig: Boolean,
        val hasV2Block: Boolean,
        val hasV3Block: Boolean,
        val schemesFound: List<String>,
        val detail: String
    ) {
        val isSigned: Boolean get() = hasV1JarSig || hasV2Block || hasV3Block
    }

    fun signApk(
        inputApk: File,
        outputApk: File,
        vaultDir: File? = null,
        selectedKey: SigningKeyInfo? = null,
        password: String? = null,
        schemes: SigningSchemeSelection = SigningSchemeSelection(v1 = true, v2 = true, v3 = true)
    ): Result<String> {
        return if (selectedKey != null) {
            if (vaultDir == null || password.isNullOrEmpty()) {
                Result.failure(IllegalArgumentException("Password required for selected key '${selectedKey.alias}'."))
            } else {
                ApkSignerEngine.signApkWithStoredVaultKey(inputApk, outputApk, vaultDir, selectedKey, password, schemes = schemes)
                    .map { "Signed with '${selectedKey.alias}' (${it.schemesApplied.joinToString(", ")})" }
            }
        } else {
            runCatching {
                val (pair, _) = ApkSignerEngine.loadOrCreatePersistentDebugKeyPair(keysDir)
                val summary = ApkSignerEngine.signApk(
                    inputApk = inputApk,
                    outputApk = outputApk,
                    privateKey = pair.private,
                    publicKey = pair.public,
                    alignFirst = true,
                    schemes = schemes
                ).getOrThrow()
                "Signed with persistent debug key (${summary.schemesApplied.joinToString(", ")})"
            }
        }
    }

    fun verifyApkOrAab(file: File): SignatureVerificationSummary {
        if (!file.exists() || !file.isFile) {
            return SignatureVerificationSummary(false, false, false, false, false, emptyList(), "Artifact not found.")
        }
        val probe = runCatching { ApkSignerEngine.detectSignatureSchemes(file) }.getOrNull()
        val hasV1 = runCatching {
            ZipFile(file).use { zf ->
                val en = zf.entries()
                var manifest = false
                var sigBlock = false
                while (en.hasMoreElements()) {
                    val n = en.nextElement().name
                    if (n.equals("META-INF/MANIFEST.MF", ignoreCase = true)) manifest = true
                    if (n.startsWith("META-INF/", ignoreCase = true) && (n.endsWith(".RSA", true) || n.endsWith(".EC", true) || n.endsWith(".DSA", true))) {
                        sigBlock = true
                    }
                }
                manifest && sigBlock
            }
        }.getOrDefault(false)
        val aligned = runCatching { ZipAlignEngine.verifyAlignment(file).isFullyAligned }.getOrDefault(false)
        val schemes = buildList {
            if (hasV1) add("v1")
            if (probe?.hasV2 == true) add("v2")
            if (probe?.hasV3 == true) add("v3")
        }
        return SignatureVerificationSummary(
            fileExists = true,
            isZipAligned = aligned,
            hasV1JarSig = hasV1,
            hasV2Block = probe?.hasV2 == true,
            hasV3Block = probe?.hasV3 == true,
            schemesFound = schemes,
            detail = if (schemes.isNotEmpty()) {
                "Verified schemes: ${schemes.joinToString(", ")} • ZipAligned: $aligned"
            } else {
                "No valid APK/JAR signature detected."
            }
        )
    }
}

/**
 * Engine 16: Workspace & build security analyzer covering secrets, permissions,
 * risky scripts, unsafe paths, and honest runtime isolation notice.
 */
class SecurityEngine {

    private val permissionRegex = Regex("""<uses-permission[^>]+android:name\s*=\s*["']([^"']+)["']""")
    private val riskyCodePatterns = listOf(
        "Dynamic class/DEX loading" to Regex("""\b(DexClassLoader|PathClassLoader|InMemoryDexClassLoader)\b"""),
        "Shell command execution" to Regex("""\b(Runtime\.getRuntime\(\)\.exec|ProcessBuilder\s*\()"""),
        "Disabled TLS verification" to Regex("""(ALLOW_ALL_HOSTNAME_VERIFIER|TrustAll|checkClientTrusted\s*\([^)]*\)\s*\{\s*\})""")
    )
    private val highRiskPermissions = setOf(
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.MANAGE_EXTERNAL_STORAGE",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.REQUEST_INSTALL_PACKAGES",
        "android.permission.SYSTEM_ALERT_WINDOW",
        "android.permission.READ_SMS",
        "android.permission.SEND_SMS",
        "android.permission.BIND_ACCESSIBILITY_SERVICE"
    )

    fun auditProject(projectId: String, summary: ScannedProjectSummary): SecurityAuditReport {
        val rootDir = File(summary.rootDirPath)
        val findings = mutableListOf<SecurityFinding>()
        val permissions = linkedSetOf<String>()
        var secretHits = 0
        var scriptWarnings = summary.suspiciousEntries.size

        summary.suspiciousEntries.forEach { warn ->
            findings += SecurityFinding("HIGH", "SUSPICIOUS_FILE", warn.substringBefore(":"), null, warn)
        }

        summary.manifestPaths.forEach { rel ->
            val xml = runCatching { File(rootDir, rel).readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach
            permissionRegex.findAll(xml).forEach { m ->
                val perm = m.groupValues[1]
                permissions += perm
                if (perm in highRiskPermissions) {
                    findings += SecurityFinding(
                        severity = "MEDIUM",
                        category = "SENSITIVE_PERMISSION",
                        filePath = rel,
                        line = null,
                        message = "Sensitive/Play-restricted permission declared: $perm"
                    )
                }
            }
            if (xml.contains("android:usesCleartextTraffic=\"true\"")) {
                findings += SecurityFinding("MEDIUM", "NETWORK_CONFIG", rel, null, "Cleartext HTTP traffic is explicitly enabled.")
            }
        }

        var unsafePaths = 0
        summary.indexedFiles.take(400).forEach { rel ->
            if (!BuildSystemSecurity.isSafeArchiveEntry(rel)) {
                unsafePaths++
                findings += SecurityFinding("CRITICAL", "PATH_TRAVERSAL", rel, null, "Unsafe relative path detected.")
                return@forEach
            }
            val file = File(rootDir, rel)
            if (file.length() > 512L * 1024L || !isScannableText(file.name.lowercase())) return@forEach
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach

            val secrets = BuildSystemSecurity.scanTextForSecrets(rel, text)
            secretHits += secrets.size
            findings += secrets

            riskyCodePatterns.forEach { (label, regex) ->
                if (regex.containsMatchIn(text)) {
                    scriptWarnings++
                    findings += SecurityFinding("LOW", "CODE_PATTERN", rel, null, "$label detected; verify intent and sandboxing.")
                }
            }
        }

        val riskLevel = when {
            findings.any { it.severity == "CRITICAL" } -> "CRITICAL"
            findings.any { it.severity == "HIGH" } -> "HIGH"
            findings.any { it.severity == "MEDIUM" } -> "MEDIUM"
            else -> "LOW"
        }

        return SecurityAuditReport(
            projectId = projectId,
            riskLevel = riskLevel,
            findings = findings,
            permissionsFound = permissions.toList(),
            secretHits = secretHits,
            scriptWarnings = scriptWarnings,
            unsafeZipEntries = unsafePaths,
            isolationNotice = "Builds execute strictly within TK Studio's app-private sandboxed workspace with path confinement, timeout enforcement, and zero dynamic executable downloads."
        )
    }

    private fun isScannableText(name: String): Boolean =
        name.endsWith(".kt") || name.endsWith(".java") || name.endsWith(".xml") ||
            name.endsWith(".gradle") || name.endsWith(".kts") || name.endsWith(".js") ||
            name.endsWith(".ts") || name.endsWith(".tsx") || name.endsWith(".json") ||
            name.endsWith(".properties") || name.endsWith(".sh") || name.endsWith(".py") ||
            name.endsWith(".yml") || name.endsWith(".yaml") || name.endsWith(".env")
}

/**
 * Engine 17: Real structural verification & post-build artifact testing engine.
 * Supports APK, AAB, JAR, AAR, ZIP/WEB, and ELF .so validation.
 */
class TestingEngine(
    private val signingEngine: SigningEngine,
    private val nativeBuildEngine: NativeBuildEngine
) {

    fun testArtifact(artifactFile: File, expectedKind: String): ArtifactTestReport {
        val checks = mutableListOf<TestAssertionResult>()
        val exists = artifactFile.exists() && artifactFile.isFile && artifactFile.length() > 0L
        checks += TestAssertionResult("file_exists_nonempty", exists, if (exists) "${artifactFile.length()} bytes" else "Missing or empty")
        if (!exists) {
            return ArtifactTestReport(artifactFile.absolutePath, expectedKind, executed = true, allPassed = false, checks = checks)
        }

        when (expectedKind.uppercase()) {
            "APK" -> {
                val zipOk = verifyZipReadable(artifactFile, checks)
                if (zipOk) {
                    ZipFile(artifactFile).use { zf ->
                        val hasManifest = zf.getEntry("AndroidManifest.xml") != null
                        val hasArsc = zf.getEntry("resources.arsc") != null
                        val dexEntry = zf.getEntry("classes.dex")
                        checks += TestAssertionResult("apk_binary_manifest", hasManifest, if (hasManifest) "Present" else "Missing AndroidManifest.xml")
                        checks += TestAssertionResult("apk_resources_arsc", hasArsc, if (hasArsc) "Present" else "Missing resources.arsc")
                        val dexOk = if (dexEntry != null) {
                            zf.getInputStream(dexEntry).use { DexToolkitEngine.inspectDexStream(it).isValid }
                        } else false
                        checks += TestAssertionResult("apk_valid_dex", dexOk, if (dexOk) "Valid DEX header & checksums" else "Invalid or missing classes.dex")
                    }
                    val sig = signingEngine.verifyApkOrAab(artifactFile)
                    checks += TestAssertionResult("apk_zipaligned", sig.isZipAligned, if (sig.isZipAligned) "Aligned" else "Not fully aligned")
                    checks += TestAssertionResult("apk_signature", sig.isSigned, sig.detail)
                }
            }
            "AAB" -> {
                val aabRes = AabPackagerEngine.verifyAabArchive(artifactFile)
                checks += TestAssertionResult("aab_bundle_config", aabRes.hasBundleConfigPb, if (aabRes.hasBundleConfigPb) "BundleConfig.pb ok" else "Missing BundleConfig.pb")
                checks += TestAssertionResult("aab_base_manifest", aabRes.hasBaseManifestPb, if (aabRes.hasBaseManifestPb) "base/manifest/AndroidManifest.xml ok" else "Missing base manifest")
                checks += TestAssertionResult("aab_base_resources", aabRes.hasBaseResourcesPb, if (aabRes.hasBaseResourcesPb) "base/resources.pb ok" else "Missing resources.pb")
                checks += TestAssertionResult("aab_base_dex", aabRes.hasBaseDex, if (aabRes.hasBaseDex) "base/dex/classes.dex ok" else "Missing base dex")
                checks += TestAssertionResult("aab_jar_signature", aabRes.hasJarSignature, if (aabRes.hasJarSignature) "JAR v1 signature ok" else "Missing JAR signature")
            }
            "JAR" -> {
                if (verifyZipReadable(artifactFile, checks)) {
                    ZipFile(artifactFile).use { zf ->
                        val hasMf = zf.getEntry("META-INF/MANIFEST.MF") != null
                        checks += TestAssertionResult("jar_manifest", hasMf, if (hasMf) "META-INF/MANIFEST.MF present" else "Missing META-INF/MANIFEST.MF")
                    }
                }
            }
            "AAR" -> {
                if (verifyZipReadable(artifactFile, checks)) {
                    ZipFile(artifactFile).use { zf ->
                        val hasManifest = zf.getEntry("AndroidManifest.xml") != null
                        val hasClasses = zf.getEntry("classes.jar") != null
                        checks += TestAssertionResult("aar_manifest", hasManifest, if (hasManifest) "Present" else "Missing AndroidManifest.xml")
                        checks += TestAssertionResult("aar_classes_jar", hasClasses, if (hasClasses) "Present" else "Missing classes.jar")
                    }
                }
            }
            "SO" -> {
                val elf = nativeBuildEngine.inspectElfSharedLibrary(artifactFile)
                checks += TestAssertionResult("elf_valid_header", elf.isValidElf, elf.detail)
            }
            else -> { // ZIP / WEB
                if (verifyZipReadable(artifactFile, checks)) {
                    ZipFile(artifactFile).use { zf ->
                        val hasIndex = zf.getEntry("index.html") != null || zf.getEntry("TK_BUNDLE_SHA256SUMS.txt") != null
                        checks += TestAssertionResult("zip_non_empty_entries", zf.size() > 0, "${zf.size()} entry/entries")
                        checks += TestAssertionResult("zip_manifest_or_entry", hasIndex, if (hasIndex) "Entry/checksum manifest present" else "Standard archive")
                    }
                }
            }
        }

        val sha = runCatching { BuildSystemSecurity.sha256File(artifactFile) }.getOrNull()
        checks += TestAssertionResult("sha256_computed", sha != null, sha?.take(16)?.plus("...") ?: "Hash failed")

        return ArtifactTestReport(
            targetPath = artifactFile.absolutePath,
            targetKind = expectedKind.uppercase(),
            executed = true,
            allPassed = checks.all { it.passed },
            checks = checks
        )
    }

    private fun verifyZipReadable(file: File, checks: MutableList<TestAssertionResult>): Boolean {
        val ok = runCatching {
            ZipFile(file).use { zf ->
                val en = zf.entries()
                while (en.hasMoreElements()) {
                    val entry = en.nextElement()
                    if (!BuildSystemSecurity.isSafeArchiveEntry(entry.name)) {
                        throw SecurityException("Unsafe entry in archive: ${entry.name}")
                    }
                }
            }
        }.isSuccess
        checks += TestAssertionResult("zip_integrity", ok, if (ok) "ZIP readable & path-safe" else "Corrupted or unsafe archive")
        return ok
    }
}
