package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.model.ApkComparisonResult
import com.example.model.ApkEntryInfo
import com.example.model.ApkInspectionReport
import com.example.model.ApkSigningCertInfo
import com.example.model.SigningSchemeSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ApkToolRepository(private val context: Context) {

    companion object {
        fun assessSdkCompatibility(
            minSdk: Int?,
            targetSdk: Int?,
            deviceSdk: Int = Build.VERSION.SDK_INT
        ): com.example.model.ApkSdkCompatibilityReport {
            return when {
                minSdk == null -> com.example.model.ApkSdkCompatibilityReport(
                    minSdk = null,
                    targetSdk = targetSdk,
                    deviceSdk = deviceSdk,
                    isInstallableOnDevice = false,
                    statusLabel = "Unknown minSdk",
                    guidance = "AndroidManifest.xml did not expose minSdkVersion cleanly."
                )
                deviceSdk < minSdk -> com.example.model.ApkSdkCompatibilityReport(
                    minSdk = minSdk,
                    targetSdk = targetSdk,
                    deviceSdk = deviceSdk,
                    isInstallableOnDevice = false,
                    statusLabel = "Incompatible (Requires API $minSdk+)",
                    guidance = "This device runs API $deviceSdk, below APK minSdk $minSdk."
                )
                targetSdk != null && targetSdk < 30 -> com.example.model.ApkSdkCompatibilityReport(
                    minSdk = minSdk,
                    targetSdk = targetSdk,
                    deviceSdk = deviceSdk,
                    isInstallableOnDevice = true,
                    statusLabel = "Legacy Target (API $targetSdk)",
                    guidance = "Compatible with device API $deviceSdk, but legacy targetSdk $targetSdk triggers Android compatibility warnings."
                )
                else -> com.example.model.ApkSdkCompatibilityReport(
                    minSdk = minSdk,
                    targetSdk = targetSdk,
                    deviceSdk = deviceSdk,
                    isInstallableOnDevice = true,
                    statusLabel = "Compatible (API $deviceSdk)",
                    guidance = "Device API $deviceSdk meets minSdk $minSdk (targetSdk ${targetSdk ?: "?"})."
                )
            }
        }

        /**
         * Verifies genuine 4-byte zipalign data offset alignment for every uncompressed (STORED) entry
         * by reading the End-of-Central-Directory, scanning Central Directory records, and computing
         * `(localHeaderOffset + 30 + lfhFileNameLen + lfhExtraLen) % 4 == 0L`.
         */
        fun inspectZipArchiveAlignment(file: File): Map<String, Boolean> {
            val result = linkedMapOf<String, Boolean>()
            if (!file.exists() || file.length() < 22L) return result
            runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    val fileLen = raf.length()
                    val searchLen = minOf(fileLen, 65557L).toInt()
                    val tail = ByteArray(searchLen)
                    val tailStart = fileLen - searchLen
                    raf.seek(tailStart)
                    raf.readFully(tail)

                    var eocdPos = -1
                    for (i in (searchLen - 22) downTo 0) {
                        if (tail[i] == 0x50.toByte() &&
                            tail[i + 1] == 0x4B.toByte() &&
                            tail[i + 2] == 0x05.toByte() &&
                            tail[i + 3] == 0x06.toByte()
                        ) {
                            val commentLen = ((tail[i + 20].toInt() and 0xFF) or ((tail[i + 21].toInt() and 0xFF) shl 8))
                            if (i + 22 + commentLen == searchLen) {
                                eocdPos = i
                                break
                            }
                        }
                    }
                    if (eocdPos < 0) return@use

                    val eocdBytes = tail.copyOfRange(eocdPos, eocdPos + 22)
                    val eocdBuf = ByteBuffer.wrap(eocdBytes).order(ByteOrder.LITTLE_ENDIAN)
                    val cdSize = eocdBuf.getInt(12).toLong() and 0xFFFFFFFFL
                    val cdOffset = eocdBuf.getInt(16).toLong() and 0xFFFFFFFFL
                    if (cdOffset < 0 || cdOffset + cdSize > tailStart + eocdPos) return@use

                    var pos = cdOffset
                    val cdEnd = cdOffset + cdSize
                    val header = ByteArray(46)
                    val lfhHeader = ByteArray(30)
                    while (pos + 46 <= cdEnd) {
                        raf.seek(pos)
                        raf.readFully(header)
                        val hb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                        if (hb.getInt(0) != 0x02014B50) break

                        val method = hb.getShort(10).toInt() and 0xFFFF
                        val nameLen = hb.getShort(28).toInt() and 0xFFFF
                        val extraLen = hb.getShort(30).toInt() and 0xFFFF
                        val commentLen = hb.getShort(32).toInt() and 0xFFFF
                        val lfhOffset = hb.getInt(42).toLong() and 0xFFFFFFFFL

                        val nameBytes = ByteArray(nameLen)
                        raf.readFully(nameBytes)
                        val entryName = String(nameBytes, Charsets.UTF_8)

                        if (!entryName.endsWith("/")) {
                            if (method != ZipEntry.STORED) {
                                result[entryName] = true
                            } else if (lfhOffset + 30L <= fileLen) {
                                raf.seek(lfhOffset)
                                raf.readFully(lfhHeader)
                                val lb = ByteBuffer.wrap(lfhHeader).order(ByteOrder.LITTLE_ENDIAN)
                                if (lb.getInt(0) == 0x04034B50) {
                                    val lfhNameLen = lb.getShort(26).toInt() and 0xFFFF
                                    val lfhExtraLen = lb.getShort(28).toInt() and 0xFFFF
                                    val dataOffset = lfhOffset + 30L + lfhNameLen + lfhExtraLen
                                    result[entryName] = (dataOffset % 4L) == 0L
                                } else {
                                    result[entryName] = false
                                }
                            } else {
                                result[entryName] = false
                            }
                        }
                        pos += 46L + nameLen + extraLen + commentLen
                    }
                }
            }
            return result
        }
    }

    val cacheApkDir: File get() = File(context.filesDir, "tkstudio/apk_cache").apply { mkdirs() }
    val extractedDir: File get() = File(context.filesDir, "tkstudio/extracted").apply { mkdirs() }

    suspend fun importApkToCache(uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val name = queryDisplayName(uri) ?: "selected_${System.currentTimeMillis()}.apk"
            val dest = File(cacheApkDir, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Could not open selected APK stream.")
            dest
        }
    }

    fun getSelfApkFile(): File? {
        val path = context.applicationInfo.sourceDir ?: return null
        return File(path).takeIf { it.exists() }
    }

    suspend fun inspectApk(file: File): Result<ApkInspectionReport> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists()) throw IllegalStateException("File does not exist: ${file.absolutePath}")
            val hashes = computeFileHashes(file)
            val entries = mutableListOf<ApkEntryInfo>()
            var dexCount = 0
            val abis = linkedSetOf<String>()
            var hasManifest = false
            var manifestBytes: ByteArray? = null
            var hasMetaInfSig = false
            val metaInfCertBlocks = mutableListOf<ByteArray>()
            val dexNotes = mutableListOf<String>()
            var totalDexMethods = 0
            var allUncompressedAligned = true
            val notes = mutableListOf<String>()

            val alignmentMap = inspectZipArchiveAlignment(file)
            ZipFile(file).use { zip ->
                val enumEntries = zip.entries()
                while (enumEntries.hasMoreElements()) {
                    val e = enumEntries.nextElement()
                    if (!e.isDirectory) {
                        val methodName = if (e.method == ZipEntry.STORED) "STORED" else "DEFLATED"
                        val aligned = if (e.method == ZipEntry.STORED) alignmentMap[e.name] == true else true
                        if (e.method == ZipEntry.STORED && !aligned) {
                            allUncompressedAligned = false
                        }
                        entries.add(
                            ApkEntryInfo(
                                path = e.name,
                                compressedSize = e.compressedSize.coerceAtLeast(0),
                                uncompressedSize = e.size.coerceAtLeast(0),
                                method = methodName,
                                isAligned = aligned
                            )
                        )
                        if (e.name == "AndroidManifest.xml") {
                            hasManifest = true
                            manifestBytes = zip.getInputStream(e).use { it.readBytes() }
                        }
                        if (e.name.startsWith("classes") && e.name.endsWith(".dex")) {
                            dexCount++
                            val dexInfo = zip.getInputStream(e).use { DexToolkitEngine.inspectDexStream(it) }
                            totalDexMethods += dexInfo.methodCount
                            if (dexInfo.isValid) {
                                dexNotes.add("${e.name}: DEX ${dexInfo.dexVersion} (${dexInfo.classCount} classes, ${dexInfo.methodCount} methods)")
                            } else {
                                dexNotes.add("${e.name}: ${dexInfo.summaryNote}")
                            }
                        }
                        if (e.name.startsWith("lib/")) {
                            e.name.split('/').getOrNull(1)?.let { abis.add(it) }
                        }
                        if (e.name.startsWith("META-INF/") && (e.name.endsWith(".RSA") || e.name.endsWith(".DSA") || e.name.endsWith(".EC"))) {
                            hasMetaInfSig = true
                            metaInfCertBlocks.add(zip.getInputStream(e).use { it.readBytes() })
                        }
                    }
                }
            }

            // Try Android PackageManager for authoritative manifest + signature inspection
            val pkgInfo = readArchivePackageInfo(file.absolutePath)
            val decodedAxml = manifestBytes?.let { Aapt2ResourceEngine.decodeBinaryManifest(it) }

            val permissions = linkedSetOf<String>()
            val activities = linkedSetOf<String>()
            val services = linkedSetOf<String>()
            val receivers = linkedSetOf<String>()
            val providers = linkedSetOf<String>()

            pkgInfo?.requestedPermissions?.let { permissions.addAll(it) }
            pkgInfo?.activities?.mapTo(activities) { it.name }
            pkgInfo?.services?.mapTo(services) { it.name }
            pkgInfo?.receivers?.mapTo(receivers) { it.name }
            pkgInfo?.providers?.mapTo(providers) { it.name }

            // Supplement with Aapt2ResourceEngine binary AXML tree when PackageManager misses fields
            if (decodedAxml != null) {
                if (permissions.isEmpty()) permissions.addAll(decodedAxml.permissions)
                if (activities.isEmpty()) activities.addAll(decodedAxml.activities)
                if (services.isEmpty()) services.addAll(decodedAxml.services)
                if (receivers.isEmpty()) receivers.addAll(decodedAxml.receivers)
                if (providers.isEmpty()) providers.addAll(decodedAxml.providers)
            }

            val axmlStrings = decodedAxml?.strings ?: manifestBytes?.let { extractAxmlStrings(it) } ?: emptyList()
            if (permissions.isEmpty()) {
                axmlStrings.filter { it.startsWith("android.permission.") }.forEach { permissions.add(it) }
            }

            val sigSchemes = mutableListOf<String>()
            if (hasMetaInfSig) sigSchemes.add("v1 (JAR Signature)")
            val blockProbe = ApkSignerEngine.detectSignatureSchemes(file)
            if (blockProbe.hasV2) sigSchemes.add("v2 (APK Signature Block)")
            if (blockProbe.hasV3) sigSchemes.add("v3 (Key Rotation Block)")
            if (blockProbe.hasSigningBlockMagic && !blockProbe.hasV2 && !blockProbe.hasV3) {
                sigSchemes.add("APK Sig Block 42 (Custom)")
            }

            val certs = extractSigningCertificates(pkgInfo).ifEmpty {
                extractFallbackCertificatesFromBlobs(metaInfCertBlocks)
            }
            val isVerified = certs.isNotEmpty() || sigSchemes.isNotEmpty()

            if (!hasManifest) {
                notes.add("No AndroidManifest.xml found at archive root; archive may be a generic ZIP or web bundle.")
            }
            if (sigSchemes.isEmpty()) {
                notes.add("No APK signature block or META-INF certificate detected (unsigned archive).")
            }
            notes.addAll(dexNotes.take(4))
            if (totalDexMethods > 65536) {
                notes.add("Multidex active: total DEX method references ($totalDexMethods) exceed 65K single-DEX ceiling.")
            }

            val vCode = if (pkgInfo != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
                else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
            } else {
                decodedAxml?.versionCode ?: 0L
            }

            ApkInspectionReport(
                fileName = file.name,
                filePath = file.absolutePath,
                sizeBytes = file.length(),
                sha256 = hashes.sha256,
                sha1 = hashes.sha1,
                md5 = hashes.md5,
                packageName = pkgInfo?.packageName
                    ?: decodedAxml?.packageName
                    ?: axmlStrings.firstOrNull { it.contains('.') && !it.startsWith("android.") && !it.contains('/') }
                    ?: "Unknown",
                versionName = pkgInfo?.versionName ?: decodedAxml?.versionName ?: "Unknown",
                versionCode = vCode,
                minSdk = pkgInfo?.applicationInfo?.minSdkVersion ?: decodedAxml?.minSdk,
                targetSdk = pkgInfo?.applicationInfo?.targetSdkVersion ?: decodedAxml?.targetSdk,
                permissions = permissions.sorted(),
                activities = activities.toList(),
                services = services.toList(),
                receivers = receivers.toList(),
                providers = providers.toList(),
                entries = entries.sortedBy { it.path },
                dexCount = dexCount,
                abis = abis.sorted(),
                isZipAligned = allUncompressedAligned,
                signatureSchemes = sigSchemes,
                signingCerts = certs,
                isValidApk = hasManifest,
                isVerifiedSignature = isVerified,
                parseNotes = notes
            )
        }
    }

    suspend fun alignApkFile(sourceFile: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val base = sourceFile.nameWithoutExtension.removeSuffix("_aligned").removeSuffix("_signed")
            val outFile = File(cacheApkDir, "${base}_aligned.apk")
            ZipAlignEngine.alignZipOrApk(sourceFile, outFile).getOrThrow()
            outFile
        }
    }

    suspend fun signApkFile(
        sourceFile: File,
        key: com.example.model.SigningKeyInfo?,
        password: String,
        schemes: SigningSchemeSelection = SigningSchemeSelection()
    ): Result<ApkSignSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val base = sourceFile.nameWithoutExtension.removeSuffix("_signed")
            val outFile = File(cacheApkDir, "${base}_signed.apk")
            if (key != null) {
                require(password.isNotBlank()) { "Keystore password required for '${key.alias}'." }
                ApkSignerEngine.signApkWithStoredVaultKey(
                    contextFilesDir = context.filesDir,
                    inputApk = sourceFile,
                    outputApk = outFile,
                    key = key,
                    password = password,
                    schemes = schemes
                ).getOrThrow()
            } else {
                val (kp, _) = ApkSignerEngine.loadOrCreatePersistentDebugKeyPair(
                    File(context.filesDir, "tkstudio/keys")
                )
                ApkSignerEngine.signApk(
                    inputApk = sourceFile,
                    outputApk = outFile,
                    privateKey = kp.private,
                    publicKey = kp.public,
                    subjectDnSpec = null,
                    alignFirst = true,
                    schemes = schemes
                ).getOrThrow()
            }
        }
    }

    private fun extractFallbackCertificatesFromBlobs(blobs: List<ByteArray>): List<ApkSigningCertInfo> {
        if (blobs.isEmpty()) return emptyList()
        val cf = CertificateFactory.getInstance("X.509")
        val certs = mutableListOf<ApkSigningCertInfo>()
        blobs.forEach { blob ->
            runCatching {
                val parsed = cf.generateCertificates(ByteArrayInputStream(blob))
                parsed.forEach { c ->
                    val cert = c as? X509Certificate ?: return@forEach
                    val fp = MessageDigest.getInstance("SHA-256")
                        .digest(cert.encoded)
                        .joinToString(":") { "%02X".format(it) }
                    certs.add(
                        ApkSigningCertInfo(
                            subject = cert.subjectX500Principal.name,
                            issuer = cert.issuerX500Principal.name,
                            sha256Fingerprint = fp,
                            algorithm = cert.sigAlgName
                        )
                    )
                }
            }
        }
        return certs.distinctBy { it.sha256Fingerprint }
    }

    suspend fun compareApks(left: ApkInspectionReport, right: ApkInspectionReport): ApkComparisonResult =
        withContext(Dispatchers.IO) {
            val leftMap = left.entries.associateBy { it.path }
            val rightMap = right.entries.associateBy { it.path }
            val added = rightMap.keys.filter { !leftMap.containsKey(it) }.sorted()
            val removed = leftMap.keys.filter { !rightMap.containsKey(it) }.sorted()
            val modified = leftMap.keys.filter { key ->
                val r = rightMap[key] ?: return@filter false
                val l = leftMap[key] ?: return@filter false
                l.uncompressedSize != r.uncompressedSize || l.compressedSize != r.compressedSize
            }.sorted()

            val leftPerms = left.permissions.toSet()
            val rightPerms = right.permissions.toSet()
            val sigMatch = left.signingCerts.map { it.sha256Fingerprint } == right.signingCerts.map { it.sha256Fingerprint } &&
                left.signingCerts.isNotEmpty()

            ApkComparisonResult(
                leftName = left.fileName,
                rightName = right.fileName,
                sizeDeltaBytes = right.sizeBytes - left.sizeBytes,
                addedFiles = added,
                removedFiles = removed,
                modifiedFiles = modified,
                addedPermissions = (rightPerms - leftPerms).sorted(),
                removedPermissions = (leftPerms - rightPerms).sorted(),
                sha256Match = left.sha256 == right.sha256,
                signatureMatch = sigMatch
            )
        }

    suspend fun extractApkToFolder(apkFile: File, onProgress: (Int, Int, String) -> Unit = { _, _, _ -> }): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val maxEntries = 10_000
                val maxExtractedBytes = 512L * 1024L * 1024L
                val outDir = File(extractedDir, apkFile.nameWithoutExtension + "_" + System.currentTimeMillis()).apply { mkdirs() }
                val canonicalRoot = outDir.canonicalPath
                var totalBytes = 0L
                val buffer = ByteArray(8192)
                ZipFile(apkFile).use { zip ->
                    val list = zip.entries().toList()
                    if (list.size > maxEntries) {
                        throw SecurityException("APK archive exceeds max entry limit ($maxEntries).")
                    }
                    val total = list.size.coerceAtLeast(1)
                    list.forEachIndexed { idx, entry ->
                        if (entry.name.contains('\\') || !WorkspaceSecurityCore.isSafeZipPath(entry.name)) {
                            throw SecurityException("Blocked unsafe path in APK: ${entry.name}")
                        }
                        val outFile = File(outDir, entry.name)
                        if (!outFile.canonicalPath.startsWith(canonicalRoot + File.separator)) {
                            throw SecurityException("Blocked unsafe path traversal in APK: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            zip.getInputStream(entry).use { input ->
                                FileOutputStream(outFile).use { output ->
                                    var read = input.read(buffer)
                                    while (read != -1) {
                                        totalBytes += read
                                        if (totalBytes > maxExtractedBytes) {
                                            throw SecurityException("APK extraction exceeded 512 MB safety ceiling.")
                                        }
                                        output.write(buffer, 0, read)
                                        read = input.read(buffer)
                                    }
                                }
                            }
                        }
                        onProgress(idx + 1, total, entry.name)
                    }
                }
                outDir
            }
        }

    fun createShareApkIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = when (file.extension.lowercase()) {
            "apk" -> "application/vnd.android.package-archive"
            "aab" -> "application/octet-stream"
            else -> "application/zip"
        }
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)
        } else {
            true
        }
    }

    fun createUnknownAppSourcesSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun createInstallHandoffIntent(file: File): Intent {
        require(file.exists() && file.isFile && file.length() > 0L) {
            "APK file missing or empty: ${file.name}"
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newRawUri("APK", uri)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun launchApkInstaller(activityContext: Context, file: File): Result<Unit> {
        return runCatching {
            require(file.exists() && file.isFile && file.length() > 0L) {
                "APK file missing or empty: ${file.name}"
            }
            val uri = FileProvider.getUriForFile(activityContext, "${activityContext.packageName}.fileprovider", file)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("APK", uri)
            }
            @Suppress("DEPRECATION")
            val installPkgIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = uri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                putExtra(Intent.EXTRA_RETURN_RESULT, false)
                clipData = android.content.ClipData.newRawUri("APK", uri)
            }
            val pm = activityContext.packageManager
            val chosen = when {
                viewIntent.resolveActivity(pm) != null -> viewIntent
                installPkgIntent.resolveActivity(pm) != null -> installPkgIntent
                else -> Intent.createChooser(viewIntent, "Install ${file.name}")
            }
            if (activityContext !is android.app.Activity) {
                chosen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(chosen)
        }
    }

    fun formatSafTreeLabel(treeUri: Uri): String {
        val seg = treeUri.lastPathSegment.orEmpty()
        val afterColon = if (':' in seg) seg.substringAfter(':') else seg
        return afterColon.trim('/').ifBlank { "Device Folder" }
    }

    private fun saveToPersistedSafTree(
        sourceFile: File,
        treeUri: Uri,
        mimeType: String
    ): Pair<String, Uri>? {
        val resolver = context.contentResolver
        val treeDocId = android.provider.DocumentsContract.getTreeDocumentId(treeUri) ?: return null
        val parentUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val stamp = java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date())
        val ext = sourceFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" } ?: ""
        val createdUri = runCatching {
            android.provider.DocumentsContract.createDocument(resolver, parentUri, mimeType, sourceFile.name)
                ?: android.provider.DocumentsContract.createDocument(
                    resolver,
                    parentUri,
                    mimeType,
                    "${sourceFile.nameWithoutExtension}_$stamp$ext"
                )
        }.getOrNull() ?: return null

        var bytesCopied = 0L
        return try {
            resolver.openOutputStream(createdUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    bytesCopied = input.copyTo(out, bufferSize = 32 * 1024)
                }
                out.flush()
            } ?: return null
            if (bytesCopied <= 0L) {
                runCatching { android.provider.DocumentsContract.deleteDocument(resolver, createdUri) }
                null
            } else {
                val createdName = queryDisplayName(createdUri) ?: sourceFile.name
                "${formatSafTreeLabel(treeUri)}/$createdName" to createdUri
            }
        } catch (_: Throwable) {
            runCatching { android.provider.DocumentsContract.deleteDocument(resolver, createdUri) }
            null
        }
    }

    /**
     * Directly downloads/saves a built APK, AAB, or archive into the user's granted SAF folder (if any)
     * or public `Downloads/TK Studio/` using Android's zero-permission MediaStore Downloads API on API 29+.
     * On API 24–28 without a persisted SAF folder, returns SAF_REQUIRED so the UI launches CreateDocument.
     */
    suspend fun downloadArtifactToPublicDownloads(sourceFile: File): Result<Pair<String, Uri?>> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(sourceFile.exists() && sourceFile.isFile && sourceFile.length() > 0L) {
                    "Artifact not found or empty: ${sourceFile.name}"
                }
                val mimeType = when (sourceFile.extension.lowercase()) {
                    "apk" -> "application/vnd.android.package-archive"
                    "aab" -> "application/octet-stream"
                    else -> "application/zip"
                }

                // 1. Prefer user-authorized persistent device folder (SAF OpenDocumentTree) when granted
                val writableTree = runCatching {
                    context.contentResolver.persistedUriPermissions
                        .firstOrNull { it.isWritePermission }
                        ?.uri
                }.getOrNull()
                if (writableTree != null) {
                    val savedSaf = saveToPersistedSafTree(sourceFile, writableTree, mimeType)
                    if (savedSaf != null) {
                        return@runCatching savedSaf
                    }
                }

                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    throw IllegalStateException("SAF_REQUIRED")
                }
                val subfolderRel = android.os.Environment.DIRECTORY_DOWNLOADS + "/TK Studio"
                val rootRel = android.os.Environment.DIRECTORY_DOWNLOADS
                val resolver = context.contentResolver
                val collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI

                val ext = sourceFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" } ?: ""
                val base = sourceFile.nameWithoutExtension
                val stamp = java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date())

                fun attemptInsert(relPath: String, fileName: String): Pair<Uri, String>? {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
                    return uri to fileName
                }

                val existingConflict = runCatching {
                    resolver.query(
                        collection,
                        arrayOf(android.provider.MediaStore.MediaColumns._ID),
                        "${android.provider.MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf(sourceFile.name, "%TK Studio%"),
                        null
                    )?.use { c -> c.count > 0 }
                }.getOrDefault(false) ?: false

                val preferredName = if (!existingConflict) sourceFile.name else "${base}_$stamp$ext"
                val insertedSub = attemptInsert(subfolderRel, preferredName)
                val (itemUri, resolvedName, displayFolder) = if (insertedSub != null) {
                    Triple(insertedSub.first, insertedSub.second, "Downloads/TK Studio")
                } else {
                    val fallbackName = "${base}_$stamp$ext"
                    val insertedRoot = attemptInsert(rootRel, preferredName) ?: attemptInsert(rootRel, fallbackName)
                        ?: throw IllegalStateException("SAF_REQUIRED")
                    Triple(insertedRoot.first, insertedRoot.second, "Downloads")
                }

                var bytesCopied = 0L
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            bytesCopied = input.copyTo(out, bufferSize = 32 * 1024)
                        }
                        out.flush()
                    } ?: throw IllegalStateException("Could not open Downloads output stream")
                    require(bytesCopied > 0L) { "Zero bytes written to Downloads." }
                    val doneValues = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    runCatching { resolver.update(itemUri, doneValues, null, null) }

                    runCatching {
                        resolver.query(
                            itemUri,
                            arrayOf(android.provider.MediaStore.MediaColumns.DATA),
                            null,
                            null,
                            null
                        )?.use { c ->
                            if (c.moveToFirst()) {
                                val dataPath = c.getString(0)
                                if (!dataPath.isNullOrBlank()) {
                                    android.media.MediaScannerConnection.scanFile(
                                        context,
                                        arrayOf(dataPath),
                                        arrayOf(mimeType),
                                        null
                                    )
                                }
                            }
                        }
                    }
                } catch (e: Throwable) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    throw e
                }
                "$displayFolder/$resolvedName" to itemUri
            }
        }

    private data class DigestTriplet(val sha256: String, val sha1: String, val md5: String)

    private fun computeFileHashes(file: File): DigestTriplet {
        val d256 = MessageDigest.getInstance("SHA-256")
        val d1 = MessageDigest.getInstance("SHA-1")
        val d5 = MessageDigest.getInstance("MD5")
        val buf = ByteArray(16384)
        FileInputStream(file).use { fis ->
            var read = fis.read(buf)
            while (read != -1) {
                d256.update(buf, 0, read)
                d1.update(buf, 0, read)
                d5.update(buf, 0, read)
                read = fis.read(buf)
            }
        }
        return DigestTriplet(
            sha256 = d256.digest().joinToString("") { "%02x".format(it) },
            sha1 = d1.digest().joinToString("") { "%02x".format(it) },
            md5 = d5.digest().joinToString("") { "%02x".format(it) }
        )
    }

    @Suppress("DEPRECATION")
    private fun readArchivePackageInfo(path: String): PackageInfo? {
        return runCatching {
            val flags = PackageManager.GET_PERMISSIONS or
                PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or
                PackageManager.GET_PROVIDERS or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
                else PackageManager.GET_SIGNATURES
            context.packageManager.getPackageArchiveInfo(path, flags)
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun extractSigningCertificates(pkgInfo: PackageInfo?): List<ApkSigningCertInfo> {
        if (pkgInfo == null) return emptyList()
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.signingInfo?.apkContentsSigners ?: pkgInfo.signingInfo?.signingCertificateHistory
        } else {
            pkgInfo.signatures
        } ?: return emptyList()

        val cf = CertificateFactory.getInstance("X.509")
        return sigs.mapNotNull { sig ->
            runCatching {
                val cert = cf.generateCertificate(ByteArrayInputStream(sig.toByteArray())) as X509Certificate
                val fp = MessageDigest.getInstance("SHA-256")
                    .digest(cert.encoded)
                    .joinToString(":") { "%02X".format(it) }
                ApkSigningCertInfo(
                    subject = cert.subjectX500Principal.name,
                    issuer = cert.issuerX500Principal.name,
                    sha256Fingerprint = fp,
                    algorithm = cert.sigAlgName
                )
            }.getOrNull()
        }
    }

    private fun detectApkSigBlockV2(file: File): Boolean {
        return runCatching {
            if (file.length() < 64) return@runCatching false
            RandomAccessFile(file, "r").use { raf ->
                val searchLen = minOf(file.length(), 65536L).toInt()
                val tail = ByteArray(searchLen)
                raf.seek(file.length() - searchLen)
                raf.readFully(tail)
                val magic = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
                for (i in 0..(tail.size - magic.size)) {
                    var match = true
                    for (j in magic.indices) {
                        if (tail[i + j] != magic[j]) {
                            match = false
                            break
                        }
                    }
                    if (match) return@runCatching true
                }
                false
            }
        }.getOrDefault(false)
    }

    private fun checkZipEntryAlignment(file: File, entry: ZipEntry): Boolean {
        if (entry.method != ZipEntry.STORED) return true
        return inspectZipArchiveAlignment(file)[entry.name] == true
    }

    private fun extractAxmlStrings(bytes: ByteArray): List<String> {
        // Lightweight AXML string pool parser
        return runCatching {
            if (bytes.size < 16) return@runCatching emptyList()
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val fileType = buf.getShort(0).toInt() and 0xFFFF
            if (fileType != 0x0003) return@runCatching emptyList()
            val strChunkType = buf.getShort(8).toInt() and 0xFFFF
            if (strChunkType != 0x0001) return@runCatching emptyList()
            val stringCount = buf.getInt(16)
            val flags = buf.getInt(24)
            val isUtf8 = (flags and 0x100) != 0
            val stringsStart = 8 + buf.getInt(28)
            val offsetsStart = 36
            val result = ArrayList<String>(stringCount.coerceAtMost(1024))
            for (i in 0 until stringCount.coerceAtMost(1024)) {
                val off = stringsStart + buf.getInt(offsetsStart + i * 4)
                if (off < 0 || off >= bytes.size - 2) continue
                val str = if (isUtf8) {
                    var pos = off
                    val u16Len = bytes[pos].toInt() and 0xFF
                    pos += if ((u16Len and 0x80) != 0) 2 else 1
                    val u8Len = bytes[pos].toInt() and 0xFF
                    val actualLen = if ((u8Len and 0x80) != 0) {
                        val b2 = bytes[pos + 1].toInt() and 0xFF
                        pos += 2
                        ((u8Len and 0x7F) shl 8) or b2
                    } else {
                        pos += 1
                        u8Len
                    }
                    if (pos + actualLen <= bytes.size) String(bytes, pos, actualLen, Charsets.UTF_8) else ""
                } else {
                    val len = buf.getShort(off).toInt() and 0xFFFF
                    val start = off + 2
                    if (start + len * 2 <= bytes.size) String(bytes, start, len * 2, Charsets.UTF_16LE) else ""
                }
                if (str.isNotBlank()) result.add(str)
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }
}
