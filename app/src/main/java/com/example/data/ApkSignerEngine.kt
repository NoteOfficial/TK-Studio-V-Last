package com.example.data

import com.example.model.SigningKeyInfo
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ApkSignSummary(
    val outputFile: File,
    val schemesApplied: List<String>,
    val signerSubject: String,
    val certSha256Fingerprint: String,
    val signatureAlgorithm: String,
    val isZipAligned: Boolean
)

/**
 * Pure-Kotlin APK Signature Scheme v1 (JAR / PKCS#7 CMS) & v2 ("APK Sig Block 42") signer
 * plus ASN.1 DER X.509 v3 self-signed certificate builder.
 * Zero native/DCL dependencies; runs completely offline using standard JCE primitives.
 */
object ApkSignerEngine {

    private const val V2_BLOCK_ID = 0x7109871a
    private const val V2_SIG_ALG_RSA_PKCS1_SHA256 = 0x0103
    private const val V2_SIG_ALG_ECDSA_SHA256 = 0x0201
    private val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(StandardCharsets.US_ASCII)

    fun signApk(
        inputApk: File,
        outputApk: File,
        privateKey: PrivateKey,
        publicKey: PublicKey,
        subjectDnSpec: SigningKeyInfo? = null,
        alignFirst: Boolean = true,
        existingCertificate: X509Certificate? = null
    ): Result<ApkSignSummary> = runCatching {
        require(inputApk.exists() && inputApk.isFile) { "Input APK not found: ${inputApk.absolutePath}" }

        val cert = existingCertificate ?: generateSelfSignedX509Cert(
            privateKey = privateKey,
            publicKey = publicKey,
            cn = subjectDnSpec?.commonName ?: "TK Studio Developer",
            ou = subjectDnSpec?.orgUnit ?: "Mobile",
            org = subjectDnSpec?.organization ?: "TK OFFICIAL",
            locality = subjectDnSpec?.locality ?: "Studio",
            state = subjectDnSpec?.state ?: "Global",
            country = subjectDnSpec?.country ?: "US",
            validityYears = subjectDnSpec?.validityYears ?: 25
        )
        val certDer = cert.encoded
        val isEc = privateKey.algorithm.equals("EC", ignoreCase = true)
        val sigAlgName = if (isEc) "SHA256withECDSA" else "SHA256withRSA"
        val sfEntryName = if (isEc) "META-INF/TKSTUDIO.EC" else "META-INF/TKSTUDIO.RSA"

        val workAligned = File(outputApk.parentFile, ".tmp_sign_${System.currentTimeMillis()}.apk")
        outputApk.parentFile?.mkdirs()

        try {
            // 1. Write APK v1 JAR entries (strip any previous META-INF signatures first)
            val entryDigests = linkedMapOf<String, String>()
            val sourceForV1 = if (alignFirst) {
                val alignedPre = File(outputApk.parentFile, ".tmp_prealign_${System.currentTimeMillis()}.apk")
                ZipAlignEngine.alignZipOrApk(inputApk, alignedPre).getOrThrow()
                alignedPre
            } else inputApk

            try {
                val collected = mutableListOf<Pair<ZipEntry, ByteArray>>()
                ZipFile(sourceForV1).use { zip ->
                    val enumEntries = zip.entries()
                    while (enumEntries.hasMoreElements()) {
                        val ze = enumEntries.nextElement()
                        if (ze.isDirectory) continue
                        if (ze.name.startsWith("META-INF/", ignoreCase = true) &&
                            (ze.name.endsWith(".SF", true) ||
                                ze.name.endsWith(".RSA", true) ||
                                ze.name.endsWith(".DSA", true) ||
                                ze.name.endsWith(".EC", true) ||
                                ze.name.equals("META-INF/MANIFEST.MF", true))
                        ) {
                            continue
                        }
                        if (ze.name.contains("..") || ze.name.startsWith("/")) continue
                        val data = zip.getInputStream(ze).use { it.readBytes() }
                        entryDigests[ze.name] = base64Sha256(data)
                        collected.add(ze to data)
                    }
                }

                val manifestText = buildManifestMf(entryDigests)
                val manifestBytes = manifestText.toByteArray(StandardCharsets.UTF_8)
                val sfText = buildSignatureFile(manifestBytes, entryDigests)
                val sfBytes = sfText.toByteArray(StandardCharsets.UTF_8)
                val cmsDer = buildPkcs7SignedData(sfBytes, cert, privateKey)

                val v1UnsignedZip = File(outputApk.parentFile, ".tmp_v1_${System.currentTimeMillis()}.apk")
                try {
                    BufferedOutputStream(FileOutputStream(v1UnsignedZip)).use { bos ->
                        ZipOutputStream(bos).use { zos ->
                            collected.forEach { (orig, bytes) ->
                                val e = ZipEntry(orig.name)
                                if (orig.method == ZipEntry.STORED) {
                                    e.method = ZipEntry.STORED
                                    e.size = bytes.size.toLong()
                                    e.compressedSize = bytes.size.toLong()
                                    e.crc = java.util.zip.CRC32().apply { update(bytes) }.value
                                    if (orig.extra != null) e.extra = orig.extra
                                } else {
                                    e.method = ZipEntry.DEFLATED
                                }
                                zos.putNextEntry(e)
                                zos.write(bytes)
                                zos.closeEntry()
                            }
                            listOf(
                                "META-INF/MANIFEST.MF" to manifestBytes,
                                "META-INF/TKSTUDIO.SF" to sfBytes,
                                sfEntryName to cmsDer
                            ).forEach { (name, payload) ->
                                zos.putNextEntry(ZipEntry(name).apply { method = ZipEntry.DEFLATED })
                                zos.write(payload)
                                zos.closeEntry()
                            }
                        }
                    }

                    // Re-align after adding META-INF so STORED entries remain 4-byte/page aligned before v2 block insertion
                    if (alignFirst) {
                        ZipAlignEngine.alignZipOrApk(v1UnsignedZip, workAligned).getOrThrow()
                    } else {
                        v1UnsignedZip.copyTo(workAligned, overwrite = true)
                    }
                } finally {
                    v1UnsignedZip.delete()
                }
            } finally {
                if (sourceForV1 != inputApk) sourceForV1.delete()
            }

            // 2. Apply APK Signature Scheme v2 Signing Block before Central Directory
            val rawAligned = workAligned.readBytes()
            val signedV2Bytes = appendApkSignatureSchemeV2Block(rawAligned, privateKey, certDer, publicKey.encoded)
            outputApk.writeBytes(signedV2Bytes)

            val certFp = MessageDigest.getInstance("SHA-256").digest(certDer).joinToString(":") { "%02X".format(it) }
            val alignReport = ZipAlignEngine.verifyAlignment(outputApk)

            ApkSignSummary(
                outputFile = outputApk,
                schemesApplied = listOf("v1 (JAR Signature)", "v2 (APK Signature Block)"),
                signerSubject = cert.subjectX500Principal.name,
                certSha256Fingerprint = certFp,
                signatureAlgorithm = sigAlgName,
                isZipAligned = alignReport.isFullyAligned
            )
        } finally {
            workAligned.delete()
        }
    }

    fun signApkWithStoredVaultKey(
        contextFilesDir: File,
        inputApk: File,
        outputApk: File,
        key: SigningKeyInfo,
        password: String
    ): Result<ApkSignSummary> = runCatching {
        val (privateKey, publicKey) = loadVaultKeyPair(contextFilesDir, key, password)
        signApk(inputApk, outputApk, privateKey, publicKey, key, alignFirst = true).getOrThrow()
    }

    /**
     * JAR Signature (v1 MANIFEST.MF + .SF + PKCS#7 .EC/.RSA) for Android App Bundles (.aab)
     * without appending APK v2 Signing Block or requiring APK-style zipalign offsets.
     */
    fun signJarArchive(
        inputArchive: File,
        outputArchive: File,
        privateKey: PrivateKey,
        publicKey: PublicKey,
        subjectDnSpec: SigningKeyInfo? = null,
        existingCertificate: X509Certificate? = null
    ): Result<ApkSignSummary> = runCatching {
        require(inputArchive.exists() && inputArchive.isFile) { "Input archive not found: ${inputArchive.absolutePath}" }
        val cert = existingCertificate ?: generateSelfSignedX509Cert(
            privateKey = privateKey,
            publicKey = publicKey,
            cn = subjectDnSpec?.commonName ?: "TK Studio Developer",
            ou = subjectDnSpec?.orgUnit ?: "Mobile",
            org = subjectDnSpec?.organization ?: "TK OFFICIAL",
            locality = subjectDnSpec?.locality ?: "Studio",
            state = subjectDnSpec?.state ?: "Global",
            country = subjectDnSpec?.country ?: "US",
            validityYears = subjectDnSpec?.validityYears ?: 25
        )
        val certDer = cert.encoded
        val isEc = privateKey.algorithm.equals("EC", ignoreCase = true)
        val sigAlgName = if (isEc) "SHA256withECDSA" else "SHA256withRSA"
        val sfEntryName = if (isEc) "META-INF/TKSTUDIO.EC" else "META-INF/TKSTUDIO.RSA"

        outputArchive.parentFile?.mkdirs()
        val entryDigests = linkedMapOf<String, String>()
        val collected = mutableListOf<Pair<String, ByteArray>>()
        ZipFile(inputArchive).use { zip ->
            val enumEntries = zip.entries()
            while (enumEntries.hasMoreElements()) {
                val ze = enumEntries.nextElement()
                if (ze.isDirectory) continue
                if (ze.name.startsWith("META-INF/", ignoreCase = true) &&
                    (ze.name.endsWith(".SF", true) ||
                        ze.name.endsWith(".RSA", true) ||
                        ze.name.endsWith(".DSA", true) ||
                        ze.name.endsWith(".EC", true) ||
                        ze.name.equals("META-INF/MANIFEST.MF", true))
                ) continue
                if (ze.name.contains("..") || ze.name.startsWith("/")) continue
                val data = zip.getInputStream(ze).use { it.readBytes() }
                entryDigests[ze.name] = base64Sha256(data)
                collected.add(ze.name to data)
            }
        }

        val manifestBytes = buildManifestMf(entryDigests).toByteArray(StandardCharsets.UTF_8)
        val sfBytes = buildSignatureFile(manifestBytes, entryDigests).toByteArray(StandardCharsets.UTF_8)
        val cmsDer = buildPkcs7SignedData(sfBytes, cert, privateKey)

        val tmpOut = File(outputArchive.parentFile, ".tmp_jarsig_${System.currentTimeMillis()}.aab")
        try {
            BufferedOutputStream(FileOutputStream(tmpOut)).use { bos ->
                ZipOutputStream(bos).use { zos ->
                    collected.forEach { (name, bytes) ->
                        zos.putNextEntry(ZipEntry(name).apply { method = ZipEntry.DEFLATED })
                        zos.write(bytes)
                        zos.closeEntry()
                    }
                    listOf(
                        "META-INF/MANIFEST.MF" to manifestBytes,
                        "META-INF/TKSTUDIO.SF" to sfBytes,
                        sfEntryName to cmsDer
                    ).forEach { (name, payload) ->
                        zos.putNextEntry(ZipEntry(name).apply { method = ZipEntry.DEFLATED })
                        zos.write(payload)
                        zos.closeEntry()
                    }
                }
            }
            if (outputArchive.exists()) outputArchive.delete()
            tmpOut.copyTo(outputArchive, overwrite = true)
        } finally {
            tmpOut.delete()
        }

        val certFp = MessageDigest.getInstance("SHA-256").digest(certDer).joinToString(":") { "%02X".format(it) }
        ApkSignSummary(
            outputFile = outputArchive,
            schemesApplied = listOf("JAR v1 (PKCS#7 Signed AAB)"),
            signerSubject = cert.subjectX500Principal.name,
            certSha256Fingerprint = certFp,
            signatureAlgorithm = sigAlgName,
            isZipAligned = false
        )
    }

    fun signAabWithStoredVaultKey(
        contextFilesDir: File,
        inputAab: File,
        outputAab: File,
        key: SigningKeyInfo,
        password: String
    ): Result<ApkSignSummary> = runCatching {
        val (privateKey, publicKey) = loadVaultKeyPair(contextFilesDir, key, password)
        signJarArchive(inputAab, outputAab, privateKey, publicKey, key).getOrThrow()
    }

    private fun loadVaultKeyPair(
        contextFilesDir: File,
        key: SigningKeyInfo,
        password: String
    ): Pair<PrivateKey, PublicKey> {
        val keyFile = File(contextFilesDir, "tkstudio/keys/${key.keystoreFileName}")
        require(keyFile.exists()) { "Key vault file missing for '${key.alias}'." }
        val payload = keyFile.readBytes()
        val privBytes = KeyVaultCrypto.decryptPrivateKeyPayload(payload, password)
        val pubB64 = Regex(""""pub"\s*:\s*"([^"]+)"""").find(String(payload, StandardCharsets.UTF_8))?.groupValues?.get(1)
            ?: throw IllegalStateException("Public key missing from vault entry.")
        val pubBytes = KeyVaultCrypto.decodeBase64(pubB64)
        val kf = KeyFactory.getInstance(key.algorithm)
        val privateKey = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
        val publicKey = kf.generatePublic(X509EncodedKeySpec(pubBytes))
        return privateKey to publicKey
    }

    fun generateQuickDevKeyPair(algorithm: String = "EC"): KeyPair {
        return if (algorithm.equals("EC", ignoreCase = true)) {
            KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp256r1"))
            }.generateKeyPair()
        } else {
            KeyPairGenerator.getInstance("RSA").apply {
                initialize(2048)
            }.generateKeyPair()
        }
    }

    /**
     * Loads or generates a persistent device-local EC-P256 debug keypair so on-device
     * Auto Builds produce consistently signed, Android-installable APKs without blocking.
     */
    fun loadOrCreatePersistentDebugKeyPair(keysDir: File): Pair<KeyPair, String> {
        keysDir.mkdirs()
        val debugFile = File(keysDir, "tk_local_debug_ec.json")
        if (debugFile.isFile) {
            val loaded = runCatching {
                val raw = debugFile.readText(StandardCharsets.UTF_8)
                val privB64 = Regex(""""priv"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1)
                val pubB64 = Regex(""""pub"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1)
                if (!privB64.isNullOrBlank() && !pubB64.isNullOrBlank()) {
                    val kf = KeyFactory.getInstance("EC")
                    val priv = kf.generatePrivate(PKCS8EncodedKeySpec(KeyVaultCrypto.decodeBase64(privB64)))
                    val pub = kf.generatePublic(X509EncodedKeySpec(KeyVaultCrypto.decodeBase64(pubB64)))
                    val fp = MessageDigest.getInstance("SHA-256").digest(pub.encoded)
                        .joinToString(":") { "%02X".format(it) }
                    KeyPair(pub, priv) to fp
                } else null
            }.getOrNull()
            if (loaded != null) return loaded
        }

        val kp = generateQuickDevKeyPair("EC")
        val privB64 = KeyVaultCrypto.encodeBase64(kp.private.encoded)
        val pubB64 = KeyVaultCrypto.encodeBase64(kp.public.encoded)
        val fp = MessageDigest.getInstance("SHA-256").digest(kp.public.encoded)
            .joinToString(":") { "%02X".format(it) }
        debugFile.writeText("""{"alg":"EC","priv":"$privB64","pub":"$pubB64","fp":"$fp"}""", StandardCharsets.UTF_8)
        return kp to fp
    }

    /**
     * Checks whether the APK contains a valid APK Signature Scheme v2 ("APK Sig Block 42")
     * immediately preceding the ZIP Central Directory (independent of Central Directory size).
     */
    fun hasV2SignatureBlock(file: File): Boolean {
        if (!file.isFile || file.length() < 48L) return false
        return runCatching {
            val bytes = file.readBytes()
            val eocdOffset = ZipAlignEngine.findEocdOffset(bytes)
            if (eocdOffset <= 0) return@runCatching false
            val (cdOffset, _) = ZipAlignEngine.readEocdCdInfo(bytes, eocdOffset)
            if (cdOffset < 24 || cdOffset > bytes.size) return@runCatching false
            val magicOffset = cdOffset - APK_SIG_BLOCK_MAGIC.size
            if (magicOffset < 8) return@runCatching false
            val actualMagic = bytes.copyOfRange(magicOffset, cdOffset)
            actualMagic.contentEquals(APK_SIG_BLOCK_MAGIC)
        }.getOrDefault(false)
    }

    // --- APK v2 Signing Block ---
    internal fun appendApkSignatureSchemeV2Block(
        zipBytes: ByteArray,
        privateKey: PrivateKey,
        certDer: ByteArray,
        publicKeyEncoded: ByteArray = certDer
    ): ByteArray {
        val eocdOffset = ZipAlignEngine.findEocdOffset(zipBytes)
        require(eocdOffset > 0) { "Invalid ZIP/APK: missing EOCD" }
        val (cdOffset, cdSize) = ZipAlignEngine.readEocdCdInfo(zipBytes, eocdOffset)
        require(cdOffset in 1 until eocdOffset) { "Invalid ZIP Central Directory offset: $cdOffset" }

        val contents = zipBytes.copyOfRange(0, cdOffset)
        val centralDir = zipBytes.copyOfRange(cdOffset, cdOffset + cdSize)
        val eocdPatched = zipBytes.copyOfRange(eocdOffset, zipBytes.size)
        // Compute APK v2 SHA-256 Merkle-chunked digest over Contents, Central Dir, EOCD (with CD offset preserved before block insertion)
        val contentDigest = computeApkV2Digest(contents, centralDir, eocdPatched)

        val isEc = privateKey.algorithm.equals("EC", ignoreCase = true)
        val v2AlgId = if (isEc) V2_SIG_ALG_ECDSA_SHA256 else V2_SIG_ALG_RSA_PKCS1_SHA256
        val jcaSigAlg = if (isEc) "SHA256withECDSA" else "SHA256withRSA"

        // signedData := lp(digests) + lp(certificates) + lp(additionalAttributes)
        val digestEntry = ByteBuffer.allocate(8 + contentDigest.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(v2AlgId)
            putInt(contentDigest.size)
            put(contentDigest)
        }.array()
        val digestsSeq = lengthPrefixed(lengthPrefixed(digestEntry))
        val certsSeq = lengthPrefixed(lengthPrefixed(certDer))
        val attrsSeq = lengthPrefixed(ByteArray(0))

        val signedData = concat(digestsSeq, certsSeq, attrsSeq)
        val signatureBytes = Signature.getInstance(jcaSigAlg).apply {
            initSign(privateKey)
            update(signedData)
        }.sign()

        val sigPair = ByteBuffer.allocate(8 + signatureBytes.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(v2AlgId)
            putInt(signatureBytes.size)
            put(signatureBytes)
        }.array()
        val sigsSeq = lengthPrefixed(lengthPrefixed(sigPair))

        val signerBytes = concat(
            lengthPrefixed(signedData),
            sigsSeq,
            lengthPrefixed(publicKeyEncoded)
        )
        val v2SchemeValue = lengthPrefixed(lengthPrefixed(signerBytes))

        // Build APK Signing Block container:
        // size-of-block (uint64) | id-value pairs [size uint64, id uint32, value] | size-of-block (uint64) | "APK Sig Block 42"
        val pairLen = 4 + v2SchemeValue.size
        val pairBlock = ByteBuffer.allocate(8 + pairLen).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(pairLen.toLong())
            putInt(V2_BLOCK_ID)
            put(v2SchemeValue)
        }.array()
        val blockInnerSize = pairBlock.size.toLong() + 8L + APK_SIG_BLOCK_MAGIC.size.toLong()
        val sigBlock = ByteBuffer.allocate(8 + blockInnerSize.toInt()).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(blockInnerSize)
            put(pairBlock)
            putLong(blockInnerSize)
            put(APK_SIG_BLOCK_MAGIC)
        }.array()

        // Update EOCD CD offset to cdOffset + sigBlock.size
        val newCdOffset = cdOffset + sigBlock.size
        ByteBuffer.wrap(eocdPatched).order(ByteOrder.LITTLE_ENDIAN).putInt(16, newCdOffset)

        return concat(contents, sigBlock, centralDir, eocdPatched)
    }

    private fun computeApkV2Digest(contents: ByteArray, cd: ByteArray, eocd: ByteArray): ByteArray {
        val chunkSize = 1024 * 1024
        val chunkDigests = mutableListOf<ByteArray>()

        fun processSection(bytes: ByteArray) {
            var pos = 0
            while (pos < bytes.size) {
                val len = minOf(chunkSize, bytes.size - pos)
                val md = MessageDigest.getInstance("SHA-256")
                md.update(0xa5.toByte())
                md.update(intToLe(len))
                md.update(bytes, pos, len)
                chunkDigests.add(md.digest())
                pos += len
            }
            if (bytes.isEmpty()) {
                val md = MessageDigest.getInstance("SHA-256")
                md.update(0xa5.toByte())
                md.update(intToLe(0))
                chunkDigests.add(md.digest())
            }
        }

        processSection(contents)
        processSection(cd)
        processSection(eocd)

        val topMd = MessageDigest.getInstance("SHA-256")
        topMd.update(0x5a.toByte())
        topMd.update(intToLe(chunkDigests.size))
        chunkDigests.forEach { topMd.update(it) }
        return topMd.digest()
    }

    private fun lengthPrefixed(data: ByteArray): ByteArray {
        return ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(data.size)
            put(data)
        }.array()
    }

    private fun intToLe(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val total = arrays.sumOf { it.size }
        val out = ByteArray(total)
        var off = 0
        arrays.forEach { a ->
            System.arraycopy(a, 0, out, off, a.size)
            off += a.size
        }
        return out
    }

    // --- APK v1 MANIFEST.MF / .SF / ASN.1 PKCS#7 CMS ---
    private fun buildManifestMf(digests: Map<String, String>): String = buildString {
        append("Manifest-Version: 1.0\r\n")
        append("Created-By: TK Studio ApkSignerEngine 1.0\r\n\r\n")
        digests.forEach { (name, sha256B64) ->
            append("Name: ").append(name).append("\r\n")
            append("SHA-256-Digest: ").append(sha256B64).append("\r\n\r\n")
        }
    }

    private fun buildSignatureFile(manifestBytes: ByteArray, digests: Map<String, String>): String {
        val manifestDigest = base64Sha256(manifestBytes)
        return buildString {
            append("Signature-Version: 1.0\r\n")
            append("Created-By: TK Studio ApkSignerEngine 1.0\r\n")
            append("SHA-256-Digest-Manifest: ").append(manifestDigest).append("\r\n\r\n")
            digests.forEach { (name, _) ->
                val section = "Name: $name\r\nSHA-256-Digest: ${digests[name]}\r\n\r\n".toByteArray(StandardCharsets.UTF_8)
                append("Name: ").append(name).append("\r\n")
                append("SHA-256-Digest: ").append(base64Sha256(section)).append("\r\n\r\n")
            }
        }
    }

    private fun base64Sha256(bytes: ByteArray): String =
        KeyVaultCrypto.encodeBase64(MessageDigest.getInstance("SHA-256").digest(bytes))

    // --- Minimal Pure-Kotlin ASN.1 DER X.509 v3 Certificate & PKCS#7 SignedData Generator ---
    fun generateSelfSignedX509Cert(
        privateKey: PrivateKey,
        publicKey: PublicKey,
        cn: String = "TK OFFICIAL",
        ou: String = "Mobile",
        org: String = "TK Studio",
        locality: String = "Studio",
        state: String = "Global",
        country: String = "US",
        validityYears: Int = 25
    ): X509Certificate {
        val isEc = privateKey.algorithm.equals("EC", ignoreCase = true)
        val sigAlgOid = if (isEc) OID_ECDSA_WITH_SHA256 else OID_SHA256_WITH_RSA
        val jcaSigAlg = if (isEc) "SHA256withECDSA" else "SHA256withRSA"

        val sigAlgId = if (isEc) {
            derSeq(derOid(sigAlgOid))
        } else {
            derSeq(derOid(sigAlgOid), derNull())
        }

        val nowMs = System.currentTimeMillis() - 60_000L
        val endMs = nowMs + validityYears.coerceIn(1, 50).toLong() * 365L * 24L * 3600L * 1000L
        val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val validity = derSeq(
            derUtcTime(fmt.format(Date(nowMs))),
            derUtcTime(fmt.format(Date(endMs)))
        )

        val serial = BigInteger(63, SecureRandom()).abs().add(BigInteger.ONE)
        val dn = derSeq(
            derSet(derSeq(derOid("2.5.4.6"), derPrintableString(country.take(2).ifBlank { "US" }))),
            derSet(derSeq(derOid("2.5.4.8"), derUtf8String(state.ifBlank { "Global" }))),
            derSet(derSeq(derOid("2.5.4.7"), derUtf8String(locality.ifBlank { "Studio" }))),
            derSet(derSeq(derOid("2.5.4.10"), derUtf8String(org.ifBlank { "TK Studio" }))),
            derSet(derSeq(derOid("2.5.4.11"), derUtf8String(ou.ifBlank { "Mobile" }))),
            derSet(derSeq(derOid("2.5.4.3"), derUtf8String(cn.ifBlank { "TK OFFICIAL" })))
        )

        // TBS Certificate
        val tbsCert = derSeq(
            derExplicit(0, derInteger(BigInteger.valueOf(2))), // v3
            derInteger(serial),
            sigAlgId,
            dn, // Issuer
            validity,
            dn, // Subject
            publicKey.encoded // SubjectPublicKeyInfo is already X.509 DER SEQUENCE
        )

        val sigBytes = Signature.getInstance(jcaSigAlg).apply {
            initSign(privateKey)
            update(tbsCert)
        }.sign()

        val x509Der = derSeq(
            tbsCert,
            sigAlgId,
            derBitString(sigBytes)
        )
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(x509Der)) as X509Certificate
    }

    private fun buildPkcs7SignedData(
        sfBytes: ByteArray,
        cert: X509Certificate,
        privateKey: PrivateKey
    ): ByteArray {
        val isEc = privateKey.algorithm.equals("EC", ignoreCase = true)
        val digestAlgId = derSeq(derOid(OID_SHA256), derNull())
        val sigAlgId = if (isEc) {
            derSeq(derOid(OID_ECDSA_WITH_SHA256))
        } else {
            derSeq(derOid(OID_RSA_ENCRYPTION), derNull())
        }
        val jcaSigAlg = if (isEc) "SHA256withECDSA" else "SHA256withRSA"
        val signature = Signature.getInstance(jcaSigAlg).apply {
            initSign(privateKey)
            update(sfBytes)
        }.sign()

        val issuerAndSerial = derSeq(
            cert.issuerX500Principal.encoded,
            derInteger(cert.serialNumber)
        )
        val signerInfo = derSeq(
            derInteger(BigInteger.ONE), // version = 1
            issuerAndSerial,
            digestAlgId,
            sigAlgId,
            derOctetString(signature)
        )

        val contentInfo = derSeq(derOid(OID_PKCS7_DATA))
        val signedData = derSeq(
            derInteger(BigInteger.ONE),
            derSet(digestAlgId),
            contentInfo,
            derExplicit(0, cert.encoded), // certificates [0] IMPLICIT/constructed
            derSet(signerInfo)
        )
        return derSeq(
            derOid(OID_PKCS7_SIGNED_DATA),
            derExplicit(0, signedData)
        )
    }

    private const val OID_SHA256 = "2.16.840.1.101.3.4.2.1"
    private const val OID_RSA_ENCRYPTION = "1.2.840.113549.1.1.1"
    private const val OID_SHA256_WITH_RSA = "1.2.840.113549.1.1.11"
    private const val OID_ECDSA_WITH_SHA256 = "1.2.840.10045.4.3.2"
    private const val OID_PKCS7_DATA = "1.2.840.113549.1.7.1"
    private const val OID_PKCS7_SIGNED_DATA = "1.2.840.113549.1.7.2"

    private fun derWrap(tag: Int, content: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        baos.write(tag)
        val len = content.size
        when {
            len < 128 -> baos.write(len)
            len <= 0xFF -> {
                baos.write(0x81)
                baos.write(len)
            }
            len <= 0xFFFF -> {
                baos.write(0x82)
                baos.write((len ushr 8) and 0xFF)
                baos.write(len and 0xFF)
            }
            else -> {
                baos.write(0x83)
                baos.write((len ushr 16) and 0xFF)
                baos.write((len ushr 8) and 0xFF)
                baos.write(len and 0xFF)
            }
        }
        baos.write(content)
        return baos.toByteArray()
    }

    private fun derSeq(vararg items: ByteArray): ByteArray = derWrap(0x30, concat(*items))
    private fun derSet(vararg items: ByteArray): ByteArray = derWrap(0x31, concat(*items))
    private fun derExplicit(tagNum: Int, inner: ByteArray): ByteArray = derWrap(0xA0 or tagNum, inner)
    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)
    private fun derInteger(v: BigInteger): ByteArray = derWrap(0x02, v.toByteArray())
    private fun derOctetString(b: ByteArray): ByteArray = derWrap(0x04, b)
    private fun derUtf8String(s: String): ByteArray = derWrap(0x0C, s.toByteArray(StandardCharsets.UTF_8))
    private fun derPrintableString(s: String): ByteArray = derWrap(0x13, s.toByteArray(StandardCharsets.US_ASCII))
    private fun derUtcTime(s: String): ByteArray = derWrap(0x17, s.toByteArray(StandardCharsets.US_ASCII))
    private fun derBitString(bytes: ByteArray): ByteArray {
        val content = ByteArray(bytes.size + 1)
        content[0] = 0x00 // unused bits = 0
        System.arraycopy(bytes, 0, content, 1, bytes.size)
        return derWrap(0x03, content)
    }

    private fun derOid(oid: String): ByteArray {
        val parts = oid.split('.').map { it.toInt() }
        val baos = ByteArrayOutputStream()
        baos.write(parts[0] * 40 + parts[1])
        for (i in 2 until parts.size) {
            var v = parts[i]
            val stack = ArrayDeque<Int>()
            stack.addFirst(v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                stack.addFirst((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            stack.forEach { baos.write(it) }
        }
        return derWrap(0x06, baos.toByteArray())
    }
}
