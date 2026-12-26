package com.example.buildsystem.engines

import com.example.buildsystem.core.BuildDiagnosticLine
import com.example.buildsystem.core.BuildSystemSecurity
import com.example.buildsystem.core.BuildTargetType
import com.example.buildsystem.core.ScannedProjectSummary
import com.example.data.AabPackagerEngine
import com.example.data.Aapt2ResourceEngine
import com.example.data.ApkSignerEngine
import com.example.data.DexToolkitEngine
import com.example.data.WebToApkWrapperEngine
import com.example.data.ZipAlignEngine
import com.example.model.BuildConfigSpec
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.SigningKeyInfo
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class TargetExecutionOutcome(
    val status: String, // COMPLETED, FAILED, BLOCKED
    val exitCode: Int,
    val outputFile: File?,
    val signatureVerified: Boolean,
    val summary: String,
    val diagnostics: List<BuildDiagnosticLine>
)

/**
 * Engine 08: Real offline Web-Wrapper APK/AAB packager (delegating to TK's pure-Kotlin
 * AAPT2/AXML/ARSC/DEX/ZipAlign/ApkSigner/AabPackager engines) and honest blocker for
 * native Java/Kotlin Gradle targets when host compilers are missing.
 */
class AndroidBuildEngine(private val outputRootDir: File) {

    fun buildTarget(
        projectDir: File,
        projectId: String,
        projectName: String,
        packageName: String,
        target: BuildTargetType,
        variant: String,
        keysDir: File,
        signingKey: SigningKeyInfo? = null,
        signingPassword: String? = null,
        vaultDir: File? = null
    ): TargetExecutionOutcome {
        val diag = mutableListOf<BuildDiagnosticLine>()
        if (target.hostToolchainRequired) {
            diag += BuildDiagnosticLine(
                level = "ERROR",
                category = "TOOLCHAIN_GATE",
                message = "${target.displayName} cannot compile offline on Android without verified host/ported tools: ${target.requiredToolchains.joinToString(", ")}. Use GitHub Actions CI workflow for real Gradle compilation."
            )
            return TargetExecutionOutcome(
                status = "BLOCKED",
                exitCode = 78,
                outputFile = null,
                signatureVerified = false,
                summary = "Blocked: missing ${target.requiredToolchains.joinToString(", ")}. No fake APK/AAB emitted.",
                diagnostics = diag
            )
        }

        val safeName = projectName.lowercase().replace(Regex("[^a-z0-9._-]"), "_").ifBlank { "app" }
        val safePkg = packageName.ifBlank { "com.tkofficial.${safeName.replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }}" }
        val outDir = File(outputRootDir, projectId).apply { mkdirs() }
        val staging = File(outputRootDir, "_staging_${projectId}_${System.currentTimeMillis()}").apply { mkdirs() }

        return try {
            when (target) {
                BuildTargetType.WEB_WRAPPER_APK -> {
                    val htmlEntry = WebToApkWrapperEngine.resolveHtmlEntryFile(projectDir, "index.html", ProjectType.WEB_APP)
                        ?: return failOutcome(diag, "No index.html / HTML entry found in project directory.")

                    diag += BuildDiagnosticLine("STEP", "ANDROID_BUILD", "Resolved web entry: ${htmlEntry.relativeTo(projectDir).path}")
                    val manifestXml = generateWrapperManifest(safePkg, projectName, variant)
                    val axmlBytes = Aapt2ResourceEngine.compileXmlToBinaryAxml(manifestXml)
                    val arscBytes = Aapt2ResourceEngine.buildMinimalResourcesArsc(safePkg, projectName)
                    val dexBytes = DexToolkitEngine.buildMinimalValidDex()
                    val unsignedApk = File(staging, "${safeName}_unsigned.apk")
                    val alignedApk = File(staging, "${safeName}_aligned.apk")
                    val finalApk = File(outDir, "${safeName}_${variant}_wrapper.apk")

                    val webFiles = collectSafeWebFiles(projectDir)
                    val wrapperConfig = """{"appName":${quoteJson(projectName)},"packageName":${quoteJson(safePkg)},"entry":"${htmlEntry.name}","variant":"$variant"}"""
                        .toByteArray(Charsets.UTF_8)

                    ZipOutputStream(BufferedOutputStream(FileOutputStream(unsignedApk))).use { zos ->
                        writeEntry(zos, "AndroidManifest.xml", axmlBytes)
                        writeEntry(zos, "resources.arsc", arscBytes, stored = true)
                        writeEntry(zos, "classes.dex", dexBytes)
                        writeEntry(zos, "assets/tk_wrapper_config.json", wrapperConfig)
                        webFiles.forEach { file ->
                            val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                            if (BuildSystemSecurity.isSafeArchiveEntry(rel)) {
                                zos.putNextEntry(ZipEntry("assets/www/$rel"))
                                FileInputStream(file).use { it.copyTo(zos) }
                                zos.closeEntry()
                            }
                        }
                    }

                    ZipAlignEngine.alignZipOrApk(unsignedApk, alignedApk).getOrThrow()
                    diag += BuildDiagnosticLine("STEP", "ZIPALIGN", "Aligned wrapper APK (${alignedApk.length()} bytes).")

                    val signRes = signFile(
                        inputFile = alignedApk,
                        outputFile = finalApk,
                        keysDir = keysDir,
                        signingKey = signingKey,
                        signingPassword = signingPassword,
                        vaultDir = vaultDir,
                        isAab = false
                    )
                    val signedSummary = signRes.getOrElse {
                        return failOutcome(diag, "Signing failed (no silent key fallback): ${it.message}")
                    }
                    diag += BuildDiagnosticLine("INFO", "SIGNING", "Signed APK with schemes: ${signedSummary.schemesApplied.joinToString(", ")}")
                    TargetExecutionOutcome(
                        status = "COMPLETED",
                        exitCode = 0,
                        outputFile = finalApk,
                        signatureVerified = true,
                        summary = "Built & signed Web-Wrapper APK (${finalApk.name}, ${finalApk.length()} bytes).",
                        diagnostics = diag
                    )
                }

                BuildTargetType.WEB_WRAPPER_AAB -> {
                    val htmlEntry = WebToApkWrapperEngine.resolveHtmlEntryFile(projectDir, "index.html", ProjectType.WEB_APP)
                        ?: return failOutcome(diag, "No index.html / HTML entry found for Web-Wrapper AAB.")

                    val manifestXml = generateWrapperManifest(safePkg, projectName, variant)
                    val dexBytes = DexToolkitEngine.buildMinimalValidDex()
                    val finalAab = File(outDir, "${safeName}_${variant}_wrapper.aab")
                    val configBytes = """{"appName":${quoteJson(projectName)},"packageName":${quoteJson(safePkg)},"entry":"${htmlEntry.name}"}"""
                        .toByteArray(Charsets.UTF_8)
                    val debugPair = if (signingKey == null) ApkSignerEngine.loadOrCreatePersistentDebugKeyPair(keysDir).first else null
                    val webFiles = collectSafeWebFiles(projectDir)

                    val aabRes = AabPackagerEngine.buildSignedAab(
                        stagingDir = staging,
                        outputAabFile = finalAab,
                        manifestXmlText = manifestXml,
                        packageName = safePkg,
                        appName = projectName,
                        dexBytes = dexBytes,
                        iconBytes = minimalPngIcon(),
                        runtimeConfigAssetPath = "assets/tk_wrapper_config.json",
                        runtimeConfigBytes = configBytes,
                        projectRootDir = projectDir,
                        projectAssets = webFiles,
                        vaultFilesDir = vaultDir,
                        signingKey = signingKey,
                        signingPassword = signingPassword,
                        fallbackDebugKeyPair = debugPair
                    )
                    val signSummary = aabRes.getOrElse {
                        return failOutcome(diag, "AAB packaging/signing failed: ${it.message}")
                    }
                    diag += BuildDiagnosticLine("INFO", "AAB", "Built signed AAB (${signSummary.schemesApplied.joinToString(", ")}).")
                    TargetExecutionOutcome(
                        status = "COMPLETED",
                        exitCode = 0,
                        outputFile = finalAab,
                        signatureVerified = true,
                        summary = "Built & signed Web-Wrapper AAB (${finalAab.name}, ${finalAab.length()} bytes).",
                        diagnostics = diag
                    )
                }

                BuildTargetType.APK_SIGN_VERIFY -> {
                    val sourceApk = projectDir.walkTopDown().firstOrNull { it.isFile && it.extension.equals("apk", ignoreCase = true) }
                        ?: return failOutcome(diag, "No .apk file found in workspace to sign & verify.")
                    val aligned = File(staging, "aligned.apk")
                    val signed = File(outDir, "${sourceApk.nameWithoutExtension}_signed.apk")
                    ZipAlignEngine.alignZipOrApk(sourceApk, aligned).getOrThrow()
                    val summary = signFile(aligned, signed, keysDir, signingKey, signingPassword, vaultDir, isAab = false)
                        .getOrElse { return failOutcome(diag, "APK re-signing failed: ${it.message}") }
                    diag += BuildDiagnosticLine("INFO", "SIGNING", "Signed ${sourceApk.name} -> ${signed.name} (${summary.schemesApplied.joinToString(", ")}).")
                    TargetExecutionOutcome(
                        status = "COMPLETED",
                        exitCode = 0,
                        outputFile = signed,
                        signatureVerified = true,
                        summary = "Aligned, signed & verified APK (${signed.name}).",
                        diagnostics = diag
                    )
                }

                else -> failOutcome(diag, "Unsupported Android target: ${target.displayName}")
            }
        } catch (t: Throwable) {
            failOutcome(diag, "Android build failed: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            runCatching { staging.deleteRecursively() }
        }
    }

    private fun signFile(
        inputFile: File,
        outputFile: File,
        keysDir: File,
        signingKey: SigningKeyInfo?,
        signingPassword: String?,
        vaultDir: File?,
        isAab: Boolean
    ) = if (signingKey != null) {
        if (vaultDir == null || signingPassword.isNullOrEmpty()) {
            Result.failure(IllegalArgumentException("Selected signing key '${signingKey.alias}' requires its password (refusing silent fallback)."))
        } else {
            if (isAab) ApkSignerEngine.signAabWithStoredVaultKey(inputFile, outputFile, vaultDir, signingKey, signingPassword)
            else ApkSignerEngine.signApkWithStoredVaultKey(inputFile, outputFile, vaultDir, signingKey, signingPassword)
        }
    } else {
        val (debugPair, _) = ApkSignerEngine.loadOrCreatePersistentDebugKeyPair(keysDir)
        ApkSignerEngine.signApk(inputFile, outputFile, debugPair.private, debugPair.public, alignFirst = true)
    }

    private fun collectSafeWebFiles(projectDir: File): List<File> =
        projectDir.walkTopDown()
            .onEnter { dir -> dir == projectDir || dir.name !in setOf(".git", "build", "builds", "node_modules", ".tkstudio_git") }
            .filter { it.isFile && it.length() <= 20L * 1024L * 1024L }
            .toList()

    private fun generateWrapperManifest(packageName: String, appName: String, variant: String): String {
        val safeApp = appName.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val debugFlag = if (variant.equals("debug", true)) "true" else "false"
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="$packageName"
                android:versionCode="1"
                android:versionName="1.0.0">
                <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="35" />
                <uses-permission android:name="android.permission.INTERNET" />
                <application android:label="$safeApp" android:allowBackup="false" android:debuggable="$debugFlag">
                    <activity android:name="com.tkofficial.tkstudio.MainActivity" android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
        """.trimIndent()
    }

    private fun writeEntry(zos: ZipOutputStream, name: String, bytes: ByteArray, stored: Boolean = false) {
        val entry = ZipEntry(name)
        if (stored) {
            entry.method = ZipEntry.STORED
            entry.size = bytes.size.toLong()
            entry.compressedSize = bytes.size.toLong()
            val crc = java.util.zip.CRC32().apply { update(bytes) }
            entry.crc = crc.value
        }
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun quoteJson(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "") + "\""

    private fun minimalPngIcon(): ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
        0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
        0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
        0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00,
        0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(),
        0x42, 0x60, 0x82.toByte()
    )

    private fun failOutcome(diag: MutableList<BuildDiagnosticLine>, message: String): TargetExecutionOutcome {
        diag += BuildDiagnosticLine("ERROR", "ANDROID_BUILD", message)
        return TargetExecutionOutcome("FAILED", 1, null, false, message, diag)
    }
}

data class ElfInspection(
    val isValidElf: Boolean,
    val is64Bit: Boolean,
    val abi: String,
    val detail: String
)

/**
 * Engine 09: Native C/C++ project inspector, real ELF .so header validator, and honest
 * blocker when Android Clang/LLVM, CMake, Ninja, and sysroot are absent.
 */
class NativeBuildEngine {

    fun inspectNativeSources(summary: ScannedProjectSummary): List<String> =
        summary.indexedFiles.filter {
            val l = it.lowercase()
            l.endsWith(".c") || l.endsWith(".cpp") || l.endsWith(".cc") || l.endsWith(".h") ||
                l.endsWith("cmakelists.txt") || l.endsWith("android.mk")
        }

    fun inspectElfSharedLibrary(soFile: File): ElfInspection {
        if (!soFile.exists() || !soFile.isFile || soFile.length() < 20) {
            return ElfInspection(false, false, "unknown", "File missing or smaller than 20-byte ELF header.")
        }
        val hdr = ByteArray(20)
        runCatching { soFile.inputStream().use { it.read(hdr) } }.getOrElse {
            return ElfInspection(false, false, "unknown", "Unable to read header: ${it.message}")
        }
        val validMagic = hdr[0] == 0x7F.toByte() && hdr[1] == 'E'.code.toByte() &&
            hdr[2] == 'L'.code.toByte() && hdr[3] == 'F'.code.toByte()
        if (!validMagic) {
            return ElfInspection(false, false, "unknown", "Invalid ELF magic bytes.")
        }
        val is64Bit = hdr[4].toInt() == 2
        val littleEndian = hdr[5].toInt() == 1
        val eMachine = if (littleEndian) {
            (hdr[18].toInt() and 0xFF) or ((hdr[19].toInt() and 0xFF) shl 8)
        } else {
            ((hdr[18].toInt() and 0xFF) shl 8) or (hdr[19].toInt() and 0xFF)
        }
        val abi = when (eMachine) {
            183 -> "arm64-v8a"
            40 -> "armeabi-v7a"
            62 -> "x86_64"
            3 -> "x86"
            else -> "machine-$eMachine"
        }
        return ElfInspection(true, is64Bit, abi, "Valid ELF${if (is64Bit) "64" else "32"} ($abi)")
    }

    fun buildNativeBlockedOutcome(summary: ScannedProjectSummary): TargetExecutionOutcome {
        val sources = inspectNativeSources(summary)
        val diag = listOf(
            BuildDiagnosticLine(
                level = "INFO",
                category = "NATIVE_BUILD",
                message = "Detected ${sources.size} native C/C++/CMake file(s)."
            ),
            BuildDiagnosticLine(
                level = "ERROR",
                category = "TOOLCHAIN_GATE",
                message = "Cannot compile .so offline: Android NDK Clang/LLVM, CMake, Ninja, and sysroot are not bundled (and Play Policy prohibits downloading executable binaries)."
            )
        )
        return TargetExecutionOutcome(
            status = "BLOCKED",
            exitCode = 78,
            outputFile = null,
            signatureVerified = false,
            summary = "Blocked: Clang/LLVM, CMake, Ninja, and Android sysroot required for .so compilation.",
            diagnostics = diag
        )
    }
}

/**
 * Engine 10: Real offline static Web bundler & ZIP archive packager with JSON validation
 * and SHA-256 manifest. Honestly gates framework builds behind a verified Node.js runtime.
 */
class WebBuildEngine(private val outputRootDir: File) {

    fun buildWebOrArchive(
        projectDir: File,
        projectId: String,
        projectName: String,
        target: BuildTargetType
    ): TargetExecutionOutcome {
        val diag = mutableListOf<BuildDiagnosticLine>()
        if (target == BuildTargetType.STATIC_FRAMEWORK_WEB) {
            diag += BuildDiagnosticLine(
                level = "ERROR",
                category = "TOOLCHAIN_GATE",
                message = "Framework build (Next.js/React/Vite) requires a verified offline Node.js runtime. Prebuild into out/ or dist/ first, or run CI."
            )
            return TargetExecutionOutcome(
                status = "BLOCKED",
                exitCode = 78,
                outputFile = null,
                signatureVerified = false,
                summary = "Blocked: Node.js runtime unavailable offline.",
                diagnostics = diag
            )
        }

        val safeName = projectName.lowercase().replace(Regex("[^a-z0-9._-]"), "_").ifBlank { "bundle" }
        val outDir = File(outputRootDir, projectId).apply { mkdirs() }
        val outZip = File(outDir, "${safeName}_${target.id}.zip")
        val ignored = setOf(".git", "node_modules", ".gradle", "builds", ".tkstudio_git")

        return try {
            val manifestLines = mutableListOf<String>()
            var fileCount = 0
            ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
                projectDir.walkTopDown()
                    .onEnter { dir -> dir == projectDir || dir.name !in ignored }
                    .filter { it.isFile }
                    .forEach { file ->
                        val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                        if (!BuildSystemSecurity.isSafeArchiveEntry(rel)) return@forEach
                        if (file.extension.equals("json", ignoreCase = true) && file.length() <= 512L * 1024L) {
                            val txt = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
                            if (txt.isNotBlank() && !isRoughlyBalancedJson(txt)) {
                                diag += BuildDiagnosticLine("WARN", "WEB_BUILD", "JSON bracket mismatch warning in $rel", rel)
                            }
                        }
                        val sha = BuildSystemSecurity.sha256File(file)
                        manifestLines += "$sha  $rel"
                        zos.putNextEntry(ZipEntry(rel))
                        FileInputStream(file).use { it.copyTo(zos) }
                        zos.closeEntry()
                        fileCount++
                    }
                val manifestBytes = manifestLines.joinToString("\n").toByteArray(Charsets.UTF_8)
                zos.putNextEntry(ZipEntry("TK_BUNDLE_SHA256SUMS.txt"))
                zos.write(manifestBytes)
                zos.closeEntry()
            }
            if (fileCount == 0) {
                runCatching { outZip.delete() }
                diag += BuildDiagnosticLine("ERROR", "WEB_BUILD", "No files found to package in project directory.")
                return TargetExecutionOutcome("FAILED", 1, null, false, "Archive failed: workspace is empty.", diag)
            }
            diag += BuildDiagnosticLine("INFO", "WEB_BUILD", "Packaged $fileCount file(s) with TK_BUNDLE_SHA256SUMS.txt (${outZip.length()} bytes).")
            TargetExecutionOutcome(
                status = "COMPLETED",
                exitCode = 0,
                outputFile = outZip,
                signatureVerified = false,
                summary = "Packaged $fileCount file(s) into ${outZip.name} (${outZip.length()} bytes).",
                diagnostics = diag
            )
        } catch (t: Throwable) {
            diag += BuildDiagnosticLine("ERROR", "WEB_BUILD", "Packaging failed: ${t.message ?: t.javaClass.simpleName}")
            TargetExecutionOutcome("FAILED", 1, null, false, "Packaging failed: ${t.message}", diag)
        }
    }

    private fun isRoughlyBalancedJson(raw: String): Boolean {
        var brace = 0
        var bracket = 0
        var inStr = false
        var escaped = false
        for (c in raw) {
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && inStr) {
                escaped = true
                continue
            }
            if (c == '"') {
                inStr = !inStr
                continue
            }
            if (inStr) continue
            when (c) {
                '{' -> brace++
                '}' -> brace--
                '[' -> bracket++
                ']' -> bracket--
            }
            if (brace < 0 || bracket < 0) return false
        }
        return brace == 0 && bracket == 0 && !inStr
    }
}
