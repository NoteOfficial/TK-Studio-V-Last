package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.data.apktool.java.AntiSplitMergeEngine
import com.example.data.apktool.java.ApkSizeCompressorEngine
import com.example.data.apktool.java.ApkToolDiagnosticException
import com.example.model.AntiSplitMergeReport
import com.example.model.ApkCompressReport
import com.example.model.ApkToolDiagnostic
import com.example.model.InstalledAppEntry
import com.example.model.SigningKeyInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Kotlin bridge over TK Studio's fast Java core engines (AntiSplitMergeEngine,
 * ApkSizeCompressorEngine, BinaryXmlSplitCleaner) + installed split app scanner +
 * SAF/MediaStore output persistence.
 */
class ApkToolAdvancedBridge(
    private val context: Context,
    private val apkRepo: ApkToolRepository
) {
    val outputRootDir: File
        get() = File(context.filesDir, "tkstudio/apk_output").apply { mkdirs() }

    private val tempWorkDir: File
        get() = File(context.filesDir, "tkstudio/apk_work").apply { mkdirs() }

    suspend fun loadInstalledApps(
        splitOnly: Boolean = false,
        includeSystem: Boolean = false
    ): Result<List<InstalledAppEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val pm = context.packageManager
            val seenPackages = linkedMapOf<String, ApplicationInfo>()

            // 1. Play-compliant <queries> MAIN/LAUNCHER discovery (works on Android 11-16 without QUERY_ALL_PACKAGES)
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
            resolved.forEach { ri ->
                val ai = ri.activityInfo?.applicationInfo ?: return@forEach
                seenPackages.putIfAbsent(ai.packageName, ai)
            }

            // 2. Also include TK Studio's own package entry via Play-compliant self lookup
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(context.packageName, PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(context.packageName, 0)
                }
            }.getOrNull()?.let { selfAi ->
                seenPackages.putIfAbsent(selfAi.packageName, selfAi)
            }

            val entries = seenPackages.values.mapNotNull { ai ->
                val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                if (!includeSystem && isSystem && ai.packageName != context.packageName) {
                    return@mapNotNull null
                }
                val basePath = ai.sourceDir ?: return@mapNotNull null
                val splits = ai.splitSourceDirs?.filter { it.isNotBlank() }.orEmpty()
                val isSplit = splits.isNotEmpty()
                if (splitOnly && !isSplit) return@mapNotNull null

                val pkgInfo: PackageInfo? = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageInfo(ai.packageName, PackageManager.PackageInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageInfo(ai.packageName, 0)
                    }
                }.getOrNull()

                val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: ai.packageName
                val versionName = pkgInfo?.versionName ?: "1.0"
                val versionCode = if (pkgInfo != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
                    else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
                } else 0L

                val totalBytes = File(basePath).let { if (it.isFile) it.length() else 0L } +
                    splits.sumOf { p -> File(p).let { if (it.isFile) it.length() else 0L } }

                InstalledAppEntry(
                    packageName = ai.packageName,
                    appName = label,
                    versionName = versionName,
                    versionCode = versionCode,
                    baseApkPath = basePath,
                    splitApkPaths = splits,
                    totalSizeBytes = totalBytes,
                    isSplitApp = isSplit,
                    isSystemApp = isSystem
                )
            }

            entries.sortedWith(
                compareByDescending<InstalledAppEntry> { it.isSplitApp }
                    .thenBy { it.appName.lowercase(Locale.US) }
            )
        }
    }

    suspend fun copyIncomingUriToWorkFile(uri: Uri, hintName: String? = null): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val rawName = hintName?.takeIf { it.isNotBlank() }
                    ?: queryDisplayName(uri)
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    ?: "bundle_${System.currentTimeMillis()}.apks"
                val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dest = File(tempWorkDir, safeName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { out -> input.copyTo(out) }
                } ?: throw ApkToolDiagnosticException(
                    "URI Stream Open",
                    uri.toString(),
                    "Unable to open selected file stream.",
                    "Android storage permission for this URI expired or the document provider denied read access.",
                    "Re-pick the file using the file picker or share it directly from your file manager."
                )
                if (!dest.isFile || dest.length() <= 0L) {
                    throw ApkToolDiagnosticException(
                        "File Read",
                        safeName,
                        "Imported file is empty (0 bytes).",
                        "The selected document returned no readable bytes.",
                        "Confirm the file exists and finished downloading before opening."
                    )
                }
                dest
            }
        }

    suspend fun mergeSplitBundleFile(
        bundleFile: File,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        onLog: (String, String) -> Unit,
        onProgress: (String, Float) -> Unit
    ): Result<AntiSplitMergeReport> = withContext(Dispatchers.IO) {
        runCatching {
            val baseStem = bundleFile.nameWithoutExtension
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "merged_app" }
            val suffix = if (signOutput) "merged_signed" else "merged_unsigned"
            val outFile = File(outputRootDir, "${baseStem}_${suffix}.apk")

            val result = AntiSplitMergeEngine.mergeBundleArchive(
                bundleFile,
                tempWorkDir,
                outFile,
                signOutput,
                createAlignBridge(),
                if (signOutput) createSignerBridge(signingKey, signingPassword) else null,
                createProgressCallback(onLog, onProgress)
            )
            buildMergeReport(result, onLog)
        }
    }

    suspend fun mergeInstalledApp(
        app: InstalledAppEntry,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        onLog: (String, String) -> Unit,
        onProgress: (String, Float) -> Unit
    ): Result<AntiSplitMergeReport> = withContext(Dispatchers.IO) {
        runCatching {
            val baseFile = File(app.baseApkPath)
            if (!baseFile.isFile || !baseFile.canRead()) {
                throw ApkToolDiagnosticException(
                    "Installed App Access",
                    app.baseApkPath,
                    "Cannot read base APK for '${app.appName}' (${app.packageName}).",
                    "This system or protected package restricts direct APK path reads on your Android version.",
                    "Pick an exported .apks / .xapk / .apkm bundle file or choose a user-installed app."
                )
            }
            val splitFiles = app.splitApkPaths.map { File(it) }
            val safePkg = app.packageName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val suffix = if (signOutput) "antisplit_signed" else "antisplit_unsigned"
            val outFile = File(outputRootDir, "${safePkg}_${suffix}.apk")

            val result = AntiSplitMergeEngine.mergeSplitFiles(
                baseFile,
                splitFiles,
                app.packageName,
                app.appName,
                outFile,
                signOutput,
                createAlignBridge(),
                if (signOutput) createSignerBridge(signingKey, signingPassword) else null,
                createProgressCallback(onLog, onProgress)
            )
            buildMergeReport(result, onLog)
        }
    }

    suspend fun compressApkFile(
        inputApk: File,
        signOutput: Boolean,
        stripJunk: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        onLog: (String, String) -> Unit,
        onProgress: (String, Float) -> Unit
    ): Result<ApkCompressReport> = withContext(Dispatchers.IO) {
        runCatching {
            val baseStem = inputApk.nameWithoutExtension
                .removeSuffix("_compressed")
                .removeSuffix("_signed")
                .removeSuffix("_unsigned")
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "compressed_app" }
            val suffix = if (signOutput) "compressed_signed" else "compressed_unsigned"
            val outFile = File(outputRootDir, "${baseStem}_${suffix}.apk")

            val result = ApkSizeCompressorEngine.compressApk(
                inputApk,
                outFile,
                signOutput,
                stripJunk,
                createAlignBridge(),
                if (signOutput) createSignerBridge(signingKey, signingPassword) else null,
                createProgressCallback(onLog, onProgress)
            )

            val savedPublic = tryMirrorToUserFolder(result.outputFile, onLog)
            ApkCompressReport(
                inputFileName = inputApk.name,
                outputFilePath = result.outputFile.absolutePath,
                outputFileName = result.outputFile.name,
                originalBytes = result.originalBytes,
                compressedBytes = result.compressedBytes,
                savedBytes = result.savedBytes,
                savedPercent = result.savedPercent,
                entriesKept = result.entriesKept,
                entriesStripped = result.entriesStripped,
                signed = result.isSigned,
                zipAligned = result.isZipAligned,
                integrityVerified = result.isIntegrityVerified,
                savedToPublicLabel = savedPublic
            )
        }
    }

    private suspend fun buildMergeReport(
        result: AntiSplitMergeEngine.MergeResult,
        onLog: (String, String) -> Unit
    ): AntiSplitMergeReport {
        val inspected = runCatching {
            // Quick read of decoded package name if bundle had no JSON hint
            var resolvedPkg = result.packageName
            java.util.zip.ZipFile(result.outputFile).use { zip ->
                val manifestEntry = zip.getEntry("AndroidManifest.xml")
                if (manifestEntry != null) {
                    val decoded = Aapt2ResourceEngine.decodeBinaryManifest(
                        zip.getInputStream(manifestEntry).use { it.readBytes() }
                    )
                    if (!decoded?.packageName.isNullOrBlank()) {
                        resolvedPkg = decoded.packageName
                    }
                }
            }
            resolvedPkg
        }.getOrDefault(result.packageName)

        val savedPublic = tryMirrorToUserFolder(result.outputFile, onLog)
        return AntiSplitMergeReport(
            outputFilePath = result.outputFile.absolutePath,
            fileName = result.outputFile.name,
            packageName = inspected,
            appLabel = result.appLabel,
            mergedSplitCount = result.mergedSplitCount,
            mergedSplitNames = result.mergedSplitNames,
            mergedAbis = result.mergedAbis,
            dexCount = result.dexCount,
            totalEntries = result.totalEntries,
            cleanedManifestAttrs = result.cleanedManifestAttrs,
            signed = result.isSigned,
            zipAligned = result.isZipAligned,
            outputSizeBytes = result.outputSizeBytes,
            savedToPublicLabel = savedPublic
        )
    }

    private suspend fun tryMirrorToUserFolder(file: File, onLog: (String, String) -> Unit): String? {
        return apkRepo.downloadArtifactToPublicDownloads(file).fold(
            onSuccess = { (label, _) ->
                onLog("INFO", "Exported copy to $label")
                label
            },
            onFailure = {
                onLog("INFO", "Saved in app output vault: ${file.name}")
                null
            }
        )
    }

    private fun createAlignBridge(): ApkToolDiagnosticException.ApkAlignBridge {
        return ApkToolDiagnosticException.ApkAlignBridge { inputApk, outputApk ->
            ZipAlignEngine.alignZipOrApk(inputApk, outputApk).getOrThrow()
        }
    }

    private fun createSignerBridge(
        signingKey: SigningKeyInfo?,
        password: String
    ): ApkToolDiagnosticException.ApkSignerBridge {
        return ApkToolDiagnosticException.ApkSignerBridge { alignedInput, signedOutput ->
            if (signingKey != null) {
                if (password.isBlank()) {
                    throw ApkToolDiagnosticException(
                        "APK Signing",
                        "Signing Key '${signingKey.alias}'",
                        "Password is required for vault key '${signingKey.alias}'.",
                        "Vault private keys are encrypted with PBKDF2-HMAC-SHA256 + AES-256-GCM.",
                        "Enter your keystore password, switch to Quick Dev EC-P256, or turn Sign Output OFF."
                    )
                }
                val summary = ApkSignerEngine.signApkWithStoredVaultKey(
                    context.filesDir,
                    alignedInput,
                    signedOutput,
                    signingKey,
                    password,
                    alignFirst = false
                ).getOrElse { err ->
                    throw ApkToolDiagnosticException(
                        "APK Signing",
                        signingKey.alias,
                        "Vault keystore signing failed: ${err.message}",
                        "Incorrect keystore password or missing encrypted key entry.",
                        "Re-enter the correct password or select Quick Dev EC-P256.",
                        err
                    )
                }
                summary.outputFile
            } else {
                val (kp, _) = ApkSignerEngine.loadOrCreatePersistentDebugKeyPair(
                    File(context.filesDir, "tkstudio/keys")
                )
                ApkSignerEngine.signApk(
                    alignedInput,
                    signedOutput,
                    kp.private,
                    kp.public,
                    null,
                    alignFirst = false
                ).getOrThrow().outputFile
            }
        }
    }

    private fun createProgressCallback(
        onLog: (String, String) -> Unit,
        onProgress: (String, Float) -> Unit
    ): ApkToolDiagnosticException.ProgressCallback {
        return object : ApkToolDiagnosticException.ProgressCallback {
            override fun onLog(level: String, message: String) {
                onLog(level, message)
            }

            override fun onProgress(stageLabel: String, fraction: Float) {
                onProgress(stageLabel, fraction)
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()
    }

    companion object {
        fun isSplitBundleArchive(file: File): Boolean {
            val lower = file.name.lowercase(Locale.US)
            if (lower.endsWith(".apks") || lower.endsWith(".xapk") || lower.endsWith(".apkm")) {
                return true
            }
            if (!file.isFile || file.length() <= 0L) return false
            return runCatching {
                java.util.zip.ZipFile(file).use { zip ->
                    if (zip.getEntry("AndroidManifest.xml") != null) {
                        return@use false
                    }
                    var apkCount = 0
                    var hasBaseApk = false
                    var hasBundleJson = false
                    val en = zip.entries()
                    while (en.hasMoreElements()) {
                        val name = en.nextElement().name.lowercase(Locale.US)
                        when {
                            name == "manifest.json" || name == "info.json" -> hasBundleJson = true
                            name.endsWith(".apk") -> {
                                apkCount++
                                if (name == "base.apk" || name.endsWith("/base.apk")) {
                                    hasBaseApk = true
                                }
                            }
                        }
                        if ((hasBundleJson && apkCount >= 1) || hasBaseApk || apkCount >= 2) {
                            return@use true
                        }
                    }
                    false
                }
            }.getOrDefault(false)
        }

        fun mapExceptionToDiagnostic(err: Throwable, stepFallback: String, targetFallback: String): ApkToolDiagnostic {
            val diag = err as? ApkToolDiagnosticException ?: (err.cause as? ApkToolDiagnosticException)
            return if (diag != null) {
                ApkToolDiagnostic(
                    isError = true,
                    title = "${diag.failedStep} Failed",
                    failedStep = diag.failedStep,
                    missingOrInvalidItem = diag.missingOrInvalidItem,
                    whatWentWrong = diag.whatWentWrong,
                    whyItHappened = diag.whyItHappened,
                    suggestedFix = diag.suggestedFix
                )
            } else {
                ApkToolDiagnostic(
                    isError = true,
                    title = "$stepFallback Failed",
                    failedStep = stepFallback,
                    missingOrInvalidItem = targetFallback,
                    whatWentWrong = err.message ?: "Unexpected processing failure.",
                    whyItHappened = err.javaClass.simpleName + ": an exception interrupted the APK pipeline.",
                    suggestedFix = "Verify the file is intact, check output folder permissions, and inspect the execution logs."
                )
            }
        }
    }
}
