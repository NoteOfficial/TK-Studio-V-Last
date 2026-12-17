package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.example.data.apktool.java.AntiSplitMergeEngine
import com.example.data.apktool.java.ApkDexToolkitJavaEngine
import com.example.data.apktool.java.ApkModOperationsEngine
import com.example.data.apktool.java.ApkSizeCompressorEngine
import com.example.data.apktool.java.ApkToolDiagnosticException
import com.example.data.apktool.java.BinaryXmlEditorEngine
import com.example.model.AntiSplitMergeReport
import com.example.model.ApkCompressReport
import com.example.model.ApkModOperationReport
import com.example.model.ApkQuickEditData
import com.example.model.ApkToolDiagnostic
import com.example.model.DexFileInspectionSummary
import com.example.model.DexStringFinding
import com.example.model.DexToolkitReport
import com.example.model.InstalledAppEntry
import com.example.model.SigningKeyInfo
import com.example.model.SigningSchemeSelection
import com.example.model.SplitModuleEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Kotlin bridge over TK Studio's fast Java core engines (AntiSplitMergeEngine,
 * ApkSizeCompressorEngine, BinaryXmlEditorEngine, ApkDexToolkitJavaEngine, ApkModOperationsEngine)
 * + installed split app scanner + SAF/MediaStore output persistence.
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

    suspend fun copyAndTranscodeIconToPng(uri: Uri): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dest = File(tempWorkDir, "custom_icon_${System.currentTimeMillis()}.png")
                val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Cannot open selected image URI.")
                val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                    ?: throw IllegalStateException("Unsupported image format; pick a valid PNG, JPEG, or WebP.")
                val maxDim = 512
                val finalBmp = if (decoded.width > maxDim || decoded.height > maxDim) {
                    val scale = maxDim.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
                    Bitmap.createScaledBitmap(
                        decoded,
                        (decoded.width * scale).toInt().coerceAtLeast(1),
                        (decoded.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                } else {
                    decoded
                }
                FileOutputStream(dest).use { out ->
                    finalBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.flush()
                }
                if (finalBmp !== decoded) finalBmp.recycle()
                decoded.recycle()
                dest
            }
        }

    suspend fun inspectSplitBundleModules(bundleFile: File): Result<List<SplitModuleEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ApkModOperationsEngine.inspectSplitBundleModules(bundleFile).map { m ->
                    SplitModuleEntry(
                        fileName = m.fileName,
                        entryPath = m.entryPath,
                        sizeBytes = m.sizeBytes,
                        isBase = m.isBase,
                        abiTag = m.abiTag,
                        densityTag = m.densityTag,
                        localeTag = m.localeTag,
                        matchesDevice = m.matchesDevice,
                        selected = m.isBase || m.matchesDevice
                    )
                }
            }
        }

    suspend fun mergeSplitBundleFile(
        bundleFile: File,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        schemes: SigningSchemeSelection = SigningSchemeSelection(),
        selectedSplitNames: Set<String>? = null,
        forceMergeMismatched: Boolean = true,
        customSuffix: String = "_merged",
        onLog: (String, String) -> Unit,
        onProgress: (String, Float) -> Unit
    ): Result<AntiSplitMergeReport> = withContext(Dispatchers.IO) {
        runCatching {
            val baseStem = bundleFile.nameWithoutExtension
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "merged_app" }
            val safeSuffix = customSuffix.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "_merged" }
            val sigTag = if (signOutput) "signed" else "unsigned"
            val outFile = File(outputRootDir, "${baseStem}${safeSuffix}_${sigTag}.apk")

            val result = AntiSplitMergeEngine.mergeBundleArchive(
                bundleFile,
                tempWorkDir,
                outFile,
                signOutput,
                selectedSplitNames,
                forceMergeMismatched,
                createAlignBridge(),
                if (signOutput) createSignerBridge(signingKey, signingPassword, schemes) else null,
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
        schemes: SigningSchemeSelection = SigningSchemeSelection(),
        forceMergeMismatched: Boolean = true,
        customSuffix: String = "_antisplit",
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
            val safeSuffix = customSuffix.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "_antisplit" }
            val sigTag = if (signOutput) "signed" else "unsigned"
            val outFile = File(outputRootDir, "${safePkg}${safeSuffix}_${sigTag}.apk")

            val result = AntiSplitMergeEngine.mergeSplitFiles(
                baseFile,
                splitFiles,
                app.packageName,
                app.appName,
                outFile,
                signOutput,
                forceMergeMismatched,
                createAlignBridge(),
                if (signOutput) createSignerBridge(signingKey, signingPassword, schemes) else null,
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
        schemes: SigningSchemeSelection = SigningSchemeSelection(),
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
                if (signOutput) createSignerBridge(signingKey, signingPassword, schemes) else null,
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

    suspend fun inspectApkForQuickEdit(apkFile: File): Result<ApkQuickEditData> =
        withContext(Dispatchers.IO) {
            runCatching {
                val info = ApkModOperationsEngine.inspectApkManifest(apkFile)
                ApkQuickEditData(
                    sourceApkPath = apkFile.absolutePath,
                    sourceApkName = apkFile.name,
                    appName = info.appName,
                    packageName = info.packageName,
                    versionName = info.versionName,
                    versionCode = info.versionCode,
                    minSdk = info.minSdk,
                    targetSdk = info.targetSdk,
                    installLocation = info.installLocation,
                    debuggable = info.debuggable,
                    allowBackup = info.allowBackup,
                    usesCleartextTraffic = info.usesCleartextTraffic,
                    androidTvAdapted = info.androidTvAdapted,
                    hasDocumentsProvider = info.hasDocumentsProvider,
                    permissions = info.permissions
                )
            }
        }

    suspend fun applyQuickEdit(
        inputApk: File,
        spec: BinaryXmlEditorEngine.QuickEditSpec,
        customIconFile: File?,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        schemes: SigningSchemeSelection = SigningSchemeSelection(),
        outputTag: String = "edited",
        onLog: (String, String) -> Unit,
        onProgress: (String, Float) -> Unit
    ): Result<ApkModOperationReport> = withContext(Dispatchers.IO) {
        runCatching {
            val baseStem = inputApk.nameWithoutExtension
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "app" }
            val sigTag = if (signOutput) "signed" else "unsigned"
            val outFile = File(outputRootDir, "${baseStem}_${outputTag}_${sigTag}.apk")
            val out = ApkModOperationsEngine.applyQuickEditAndPackage(
                inputApk,
                outFile,
                spec,
                customIconFile,
                signOutput,
                createAlignBridge(),
                if (signOutput) createSignerBridge(signingKey, signingPassword, schemes) else null,
                createProgressCallback(onLog, onProgress)
            )
            val savedPublic = tryMirrorToUserFolder(out, onLog)
            ApkModOperationReport(
                operationTitle = if (outputTag == "cloned") "APK Cloned" else "Quick Edit Saved",
                outputFilePath = out.absolutePath,
                outputFileName = out.name,
                summaryDetail = "Package: ${spec.packageName ?: "(preserved)"} • Label: ${spec.appName ?: "(preserved)"} • v${spec.versionName ?: "?"}",
                signed = signOutput,
                zipAligned = true,
                outputSizeBytes = out.length(),
                savedToPublicLabel = savedPublic
            )
        }
    }

    suspend fun inspectDexToolkit(apkFile: File, query: String): Result<DexToolkitReport> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bundle = ApkDexToolkitJavaEngine.inspectApkDex(apkFile, query, 150)
                DexToolkitReport(
                    apkName = apkFile.name,
                    dexFiles = bundle.dexFiles.map { df ->
                        DexFileInspectionSummary(
                            entryName = df.entryName,
                            fileSize = df.fileSize,
                            version = df.version,
                            stringCount = df.stringCount,
                            typeCount = df.typeCount,
                            methodCount = df.methodCount,
                            classCount = df.classCount,
                            shortObfuscatedClasses = df.shortObfuscatedClasses,
                            checksumValid = df.checksumValid,
                            sha1Valid = df.sha1Valid,
                            detectedProtections = df.detectedProtections
                        )
                    },
                    protectionsFound = bundle.protectionsFound,
                    totalClasses = bundle.totalClasses,
                    totalMethods = bundle.totalMethods,
                    obfuscatedClassCount = bundle.obfuscatedClassCount,
                    sampleStrings = bundle.sampleStrings,
                    decodedStrings = bundle.decodedStrings.map { d ->
                        DexStringFinding(d.dexEntry, d.rawValue, d.decodedValue, d.encodingKind)
                    }
                )
            }
        }

    suspend fun redivideDex(
        inputApk: File,
        deduplicateDex: Boolean,
        repairChecksums: Boolean,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        schemes: SigningSchemeSelection = SigningSchemeSelection(),
        onLog: (String, String) -> Unit,
        onProgress: (String, Float) -> Unit
    ): Result<ApkModOperationReport> = withContext(Dispatchers.IO) {
        runCatching {
            val baseStem = inputApk.nameWithoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "app" }
            val sigTag = if (signOutput) "signed" else "unsigned"
            val outFile = File(outputRootDir, "${baseStem}_dex_rediv_${sigTag}.apk")
            val res = ApkDexToolkitJavaEngine.redivideDexInApk(
                inputApk,
                outFile,
                deduplicateDex,
                repairChecksums,
                signOutput,
                createAlignBridge(),
                if (signOutput) createSignerBridge(signingKey, signingPassword, schemes) else null,
                createProgressCallback(onLog, onProgress)
            )
            val savedPublic = tryMirrorToUserFolder(res.outputFile, onLog)
            ApkModOperationReport(
                operationTitle = "DEX Redivision Complete",
                outputFilePath = res.outputFile.absolutePath,
                outputFileName = res.outputFile.name,
                summaryDetail = "${res.outputDexCount} DEX kept (from ${res.inputDexCount}) • ${res.removedDuplicates} deduped • ${res.repairedChecksums} header(s) repaired",
                signed = res.signed,
                zipAligned = res.zipAligned,
                outputSizeBytes = res.outputFile.length(),
                savedToPublicLabel = savedPublic
            )
        }
    }

    suspend fun listBinaryXmlEntries(apkFile: File): Result<List<String>> =
        withContext(Dispatchers.IO) { runCatching { ApkModOperationsEngine.listBinaryXmlEntries(apkFile) } }

    suspend fun extractXmlStrings(apkFile: File, entryName: String): Result<List<String>> =
        withContext(Dispatchers.IO) { runCatching { ApkModOperationsEngine.extractStringsFromXmlEntry(apkFile, entryName) } }

    suspend fun batchEditXml(
        inputApk: File,
        replacements: Map<String, String>,
        exactMatch: Boolean,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        schemes: SigningSchemeSelection = SigningSchemeSelection(),
        onLog: (String, String) -> Unit,
        onProgress: (String, Float) -> Unit
    ): Result<ApkModOperationReport> = withContext(Dispatchers.IO) {
        runCatching {
            val baseStem = inputApk.nameWithoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "app" }
            val sigTag = if (signOutput) "signed" else "unsigned"
            val outFile = File(outputRootDir, "${baseStem}_xml_patched_${sigTag}.apk")
            val res = ApkModOperationsEngine.batchEditXmlInApk(
                inputApk,
                outFile,
                replacements,
                exactMatch,
                signOutput,
                createAlignBridge(),
                if (signOutput) createSignerBridge(signingKey, signingPassword, schemes) else null,
                createProgressCallback(onLog, onProgress)
            )
            val savedPublic = tryMirrorToUserFolder(res.outputFile, onLog)
            ApkModOperationReport(
                operationTitle = "XML Batch Edit Complete",
                outputFilePath = res.outputFile.absolutePath,
                outputFileName = res.outputFile.name,
                summaryDetail = "Scanned ${res.xmlFilesScanned} XMLs • Modified ${res.xmlFilesModified} file(s) • ${res.stringsReplaced} string(s) updated",
                signed = res.signed,
                zipAligned = res.zipAligned,
                outputSizeBytes = res.outputFile.length(),
                savedToPublicLabel = savedPublic
            )
        }
    }

    suspend fun optimizeAndAnalyzeResources(
        inputApk: File,
        stripJunk: Boolean,
        signOutput: Boolean,
        signingKey: SigningKeyInfo?,
        signingPassword: String,
        schemes: SigningSchemeSelection = SigningSchemeSelection(),
        onLog: (String, String) -> Unit,
        onProgress: (String, Float) -> Unit
    ): Result<ApkModOperationReport> = withContext(Dispatchers.IO) {
        runCatching {
            val baseStem = inputApk.nameWithoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "app" }
            val sigTag = if (signOutput) "signed" else "unsigned"
            val outFile = File(outputRootDir, "${baseStem}_optimized_${sigTag}.apk")
            val res = ApkModOperationsEngine.analyzeAndOptimizeResources(
                inputApk,
                outFile,
                stripJunk,
                true,
                signOutput,
                createAlignBridge(),
                if (signOutput) createSignerBridge(signingKey, signingPassword, schemes) else null,
                createProgressCallback(onLog, onProgress)
            )
            val savedPublic = tryMirrorToUserFolder(res.outputFile, onLog)
            ApkModOperationReport(
                operationTitle = "Resource Audit & Optimization Complete",
                outputFilePath = res.outputFile.absolutePath,
                outputFileName = res.outputFile.name,
                summaryDetail = "${res.totalResourceEntries} res (${res.obfuscatedResourceEntries} short-named) • ${res.duplicateEntryCount} duplicate payloads • ${res.strippedEntries} junk removed",
                signed = res.signed,
                zipAligned = res.zipAligned,
                outputSizeBytes = res.optimizedBytes,
                savedToPublicLabel = savedPublic
            )
        }
    }

    private suspend fun buildMergeReport(
        result: AntiSplitMergeEngine.MergeResult,
        onLog: (String, String) -> Unit
    ): AntiSplitMergeReport {
        val inspected = runCatching {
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
        password: String,
        schemes: SigningSchemeSelection = SigningSchemeSelection()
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
                    alignFirst = false,
                    schemes = schemes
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
                    alignFirst = false,
                    schemes = schemes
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
