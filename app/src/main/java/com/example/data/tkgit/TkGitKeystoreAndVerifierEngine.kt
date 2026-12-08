package com.example.data.tkgit

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.ApkToolRepository
import com.example.data.KeyVaultCrypto
import com.example.data.SigningRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.util.UUID

/**
 * Manages Keystores (imported JKS/PKCS12/BKS and generated PBKDF2-AES-GCM encrypted keys)
 * and runs genuine APK cryptographic & manifest verification.
 */
class TkGitKeystoreAndVerifierEngine(
    private val context: Context,
    private val storage: TkGitStorageManager,
    private val signingRepo: SigningRepository,
    private val apkRepo: ApkToolRepository
) {

    private val registryFile: File get() = File(storage.keystoresDir, "tkgit_keystores.json")

    suspend fun loadKeystores(): List<TkGitKeystoreProfile> = withContext(Dispatchers.IO) {
        storage.ensureHierarchyInitialized()
        val custom = readStoredProfiles()
        val vaultKeys = signingRepo.loadKeys().map { k ->
            TkGitKeystoreProfile(
                id = "vault_${k.keystoreFileName}",
                alias = k.alias,
                fileName = k.keystoreFileName,
                format = "TKKEY_VAULT",
                algorithm = k.algorithm,
                keySize = k.keySize,
                commonName = k.commonName,
                sha256Fingerprint = k.sha256Fingerprint,
                createdAt = k.createdAt,
                isDebugProfile = k.alias.contains("debug", ignoreCase = true)
            )
        }
        (custom + vaultKeys).distinctBy { it.id }.sortedByDescending { it.createdAt }
    }

    suspend fun generateKeystoreProfile(
        alias: String,
        commonName: String,
        organization: String,
        algorithm: String,
        keySize: Int,
        validityYears: Int,
        password: String
    ): Result<TkGitKeystoreProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val res = signingRepo.createSigningKey(
                alias = alias.ifBlank { "tkgit_release" },
                commonName = commonName.ifBlank { "MR TK" },
                orgUnit = "TK Git",
                organization = organization.ifBlank { "TK OFFICIAL" },
                locality = "Studio",
                state = "Global",
                country = "BD",
                algorithm = algorithm,
                keySize = keySize,
                validityYears = validityYears,
                storePassword = password
            ).getOrThrow()
            TkGitKeystoreProfile(
                id = "vault_${res.keystoreFileName}",
                alias = res.alias,
                fileName = res.keystoreFileName,
                format = "TKKEY_VAULT",
                algorithm = res.algorithm,
                keySize = res.keySize,
                commonName = res.commonName,
                sha256Fingerprint = res.sha256Fingerprint,
                createdAt = res.createdAt,
                isDebugProfile = false
            )
        }
    }

    suspend fun importKeystoreUri(
        uri: Uri,
        storePassword: String,
        aliasOverride: String = ""
    ): Result<TkGitKeystoreProfile> = withContext(Dispatchers.IO) {
        storage.ensureHierarchyInitialized()
        runCatching {
            require(storePassword.isNotEmpty()) { "Enter the keystore password to validate the certificate." }
            val rawName = queryDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.jks"
            val cleanName = storage.sanitizeSegment(rawName)
            val dest = File(storage.keystoresDir, cleanName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("Could not open selected keystore stream.")

            val ext = cleanName.substringAfterLast('.', "").lowercase()
            val candidateTypes = when (ext) {
                "p12", "pfx" -> listOf("PKCS12", "JKS", "BKS")
                "bks" -> listOf("BKS", "PKCS12", "JKS")
                else -> listOf("JKS", "PKCS12", "BKS")
            }

            var loadedStore: KeyStore? = null
            var detectedType = "JKS"
            var lastErr: Throwable? = null
            for (ksType in candidateTypes) {
                try {
                    val ks = KeyStore.getInstance(ksType)
                    FileInputStream(dest).use { fis -> ks.load(fis, storePassword.toCharArray()) }
                    loadedStore = ks
                    detectedType = ksType
                    break
                } catch (t: Throwable) {
                    lastErr = t
                }
            }
            if (loadedStore == null) {
                dest.delete()
                throw IllegalArgumentException("Keystore validation failed (${lastErr?.message ?: "invalid password or unsupported JKS/PKCS12/BKS format"}). Note: Some desktop JKS files may require conversion to PKCS12.")
            }

            val aliases = loadedStore.aliases().toList()
            val alias = aliasOverride.trim().takeIf { it.isNotBlank() && loadedStore.containsAlias(it) }
                ?: aliases.firstOrNull { loadedStore.isKeyEntry(it) }
                ?: aliases.firstOrNull()
                ?: throw IllegalStateException("Keystore contains zero certificate aliases.")

            val cert = loadedStore.getCertificate(alias)
                ?: throw IllegalStateException("No X.509 certificate found for alias '$alias'.")
            val sha256 = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
                .joinToString(":") { "%02X".format(it) }

            val profile = TkGitKeystoreProfile(
                id = "imp_${UUID.randomUUID().toString().take(8)}",
                alias = alias,
                fileName = dest.name,
                format = detectedType,
                algorithm = cert.publicKey.algorithm,
                keySize = 2048,
                commonName = "Imported ($detectedType)",
                sha256Fingerprint = sha256,
                createdAt = System.currentTimeMillis(),
                isDebugProfile = alias.contains("debug", ignoreCase = true)
            )
            val list = readStoredProfiles().toMutableList().apply { add(0, profile) }
            saveStoredProfiles(list)
            profile
        }
    }

    suspend fun validateKeystorePassword(profile: TkGitKeystoreProfile, password: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (profile.format == "TKKEY_VAULT") {
                val matched = signingRepo.loadKeys().firstOrNull { it.keystoreFileName == profile.fileName }
                    ?: throw IllegalStateException("Vault key missing.")
                val ok = signingRepo.verifyKeyPassword(matched, password).getOrThrow()
                if (!ok) throw IllegalArgumentException("Incorrect vault password.")
                "Verified PBKDF2-AES-256 decryption for alias '${profile.alias}'."
            } else {
                val file = File(storage.keystoresDir, profile.fileName)
                require(file.exists()) { "Keystore file '${profile.fileName}' missing." }
                val ks = KeyStore.getInstance(profile.format)
                FileInputStream(file).use { fis -> ks.load(fis, password.toCharArray()) }
                val key = ks.getKey(profile.alias, password.toCharArray())
                    ?: throw IllegalStateException("Private key unavailable for alias '${profile.alias}'.")
                "Verified ${profile.format} private key (${key.algorithm}) for alias '${profile.alias}'."
            }
        }
    }

    suspend fun backupKeystoreProfile(profile: TkGitKeystoreProfile): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val outDir = File(storage.backupsDir, "keystores").apply { mkdirs() }
            if (profile.format == "TKKEY_VAULT") {
                val vaultFile = File(context.filesDir, "tkstudio/keys/${profile.fileName}")
                require(vaultFile.exists()) { "Encrypted vault key '${profile.fileName}' missing." }
                val dest = File(outDir, "backup_${System.currentTimeMillis()}_${vaultFile.name}")
                vaultFile.copyTo(dest, overwrite = true)
                dest
            } else {
                val src = File(storage.keystoresDir, profile.fileName)
                require(src.exists()) { "Keystore file missing." }
                val dest = File(outDir, "backup_${System.currentTimeMillis()}_${src.name}")
                src.copyTo(dest, overwrite = true)
                dest
            }
        }
    }

    suspend fun deleteKeystoreProfile(profile: TkGitKeystoreProfile): Boolean = withContext(Dispatchers.IO) {
        if (profile.format == "TKKEY_VAULT") {
            val matched = signingRepo.loadKeys().firstOrNull { it.keystoreFileName == profile.fileName }
            if (matched != null) {
                signingRepo.deleteKey(matched)
                return@withContext true
            }
            return@withContext false
        }
        val list = readStoredProfiles().filterNot { it.id == profile.id }
        saveStoredProfiles(list)
        File(storage.keystoresDir, profile.fileName).delete()
    }

    /**
     * Verifies a built or selected APK file on disk: file existence, ZIP structure, binary AndroidManifest.xml
     * metadata, 4-byte ZipAlign alignment, APK Sig Block v2 / v3 ID probe, and X.509 certificate extraction.
     */
    suspend fun verifyApk(apkFile: File): Result<TkGitApkVerificationResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (!apkFile.exists() || apkFile.length() == 0L) {
                return@runCatching TkGitApkVerificationResult(
                    apkPath = apkFile.absolutePath,
                    fileExists = false,
                    fileSizeBytes = 0L,
                    structureValid = false,
                    packageName = "",
                    versionName = "",
                    versionCode = 0L,
                    minSdk = null,
                    targetSdk = null,
                    isZipAligned = false,
                    signingVerified = false,
                    signingSchemes = emptyList(),
                    certFingerprints = emptyList(),
                    apkSha256 = "",
                    notes = listOf("APK output file missing or empty.")
                )
            }

            val inspection = apkRepo.inspectApk(apkFile).getOrThrow()
            val schemes = inspection.signatureSchemes.toMutableList()
            if (hasV3SigningBlock(apkFile) && "v3" !in schemes) {
                schemes.add("v3")
            }

            val notes = inspection.parseNotes.toMutableList()
            if (!inspection.isZipAligned) {
                notes.add("One or more uncompressed entries failed 4-byte ZipAlign verification.")
            }
            if (!inspection.isVerifiedSignature) {
                notes.add("No verified APK signature (v1/v2) detected.")
            }

            TkGitApkVerificationResult(
                apkPath = apkFile.absolutePath,
                fileExists = true,
                fileSizeBytes = apkFile.length(),
                structureValid = inspection.isValidApk,
                packageName = inspection.packageName,
                versionName = inspection.versionName,
                versionCode = inspection.versionCode,
                minSdk = inspection.minSdk,
                targetSdk = inspection.targetSdk,
                isZipAligned = inspection.isZipAligned,
                signingVerified = inspection.isVerifiedSignature,
                signingSchemes = schemes,
                certFingerprints = inspection.signingCerts.map { it.sha256Fingerprint }.distinct(),
                apkSha256 = inspection.sha256,
                notes = notes
            )
        }
    }

    private fun hasV3SigningBlock(apkFile: File): Boolean {
        return runCatching {
            RandomAccessFile(apkFile, "r").use { raf ->
                val len = raf.length()
                val tailLen = minOf(len, 65557L).toInt()
                val tail = ByteArray(tailLen)
                raf.seek(len - tailLen)
                raf.readFully(tail)
                var eocd = -1
                for (i in (tailLen - 22) downTo 0) {
                    if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4B.toByte() &&
                        tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()
                    ) {
                        val cLen = (tail[i + 20].toInt() and 0xFF) or ((tail[i + 21].toInt() and 0xFF) shl 8)
                        if (i + 22 + cLen == tailLen) {
                            eocd = i
                            break
                        }
                    }
                }
                if (eocd < 0) return@use false
                val cdOffset = ByteBuffer.wrap(tail, eocd + 16, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                if (cdOffset < 32L) return@use false
                val magicBuf = ByteArray(16)
                raf.seek(cdOffset - 16L)
                raf.readFully(magicBuf)
                if (String(magicBuf, Charsets.US_ASCII) != "APK Sig Block 42") return@use false
                val sizeBuf = ByteArray(8)
                raf.seek(cdOffset - 24L)
                raf.readFully(sizeBuf)
                val blockSize = ByteBuffer.wrap(sizeBuf).order(ByteOrder.LITTLE_ENDIAN).long
                val blockStart = cdOffset - blockSize - 8L
                if (blockStart < 0) return@use false
                var cursor = blockStart + 8L
                val blockEnd = cdOffset - 24L
                while (cursor + 12L <= blockEnd) {
                    raf.seek(cursor)
                    val pairHdr = ByteArray(12)
                    raf.readFully(pairHdr)
                    val pb = ByteBuffer.wrap(pairHdr).order(ByteOrder.LITTLE_ENDIAN)
                    val pairLen = pb.getLong(0)
                    val pairId = pb.getInt(8)
                    if (pairId == 0xf05368c0.toInt()) return@use true
                    if (pairLen < 4L) break
                    cursor += 8L + pairLen
                }
                false
            }
        }.getOrDefault(false)
    }

    private fun readStoredProfiles(): List<TkGitKeystoreProfile> {
        if (!registryFile.exists()) return emptyList()
        val arr = runCatching { JSONArray(registryFile.readText()) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            TkGitKeystoreProfile(
                id = o.optString("id"),
                alias = o.optString("alias"),
                fileName = o.optString("fileName"),
                format = o.optString("format", "JKS"),
                algorithm = o.optString("algorithm", "RSA"),
                keySize = o.optInt("keySize", 2048),
                commonName = o.optString("commonName"),
                sha256Fingerprint = o.optString("sha256Fingerprint"),
                createdAt = o.optLong("createdAt"),
                isDebugProfile = o.optBoolean("isDebugProfile", false)
            )
        }
    }

    private fun saveStoredProfiles(list: List<TkGitKeystoreProfile>) {
        val arr = JSONArray()
        list.forEach { k ->
            arr.put(JSONObject().apply {
                put("id", k.id)
                put("alias", k.alias)
                put("fileName", k.fileName)
                put("format", k.format)
                put("algorithm", k.algorithm)
                put("keySize", k.keySize)
                put("commonName", k.commonName)
                put("sha256Fingerprint", k.sha256Fingerprint)
                put("createdAt", k.createdAt)
                put("isDebugProfile", k.isDebugProfile)
            })
        }
        registryFile.writeText(arr.toString(2))
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
