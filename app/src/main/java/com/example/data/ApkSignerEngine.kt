package com.example.data

import com.example.model.SigningKeyInfo
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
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
import java.util.zip.CRC32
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
 * Uses constant-memory disk-streaming I/O (64KB/1MB chunks) so 100MB-500MB+ APKs sign cleanly without OOM.
 */
object ApkSignerEngine {

    private const val V2_BLOCK_ID = 0x7109871a
    private const val V2_SIG_ALG_RSA_PKCS1_SHA256 = 0x0103
    private const val V2_SIG_ALG_ECDSA_SHA256 = 0x0201
    private const val STREAM_BUFFER_SIZE = 65536
    private val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(StandardCharsets.US_ASCII)

    private fun isStrippedSignatureEntry(name: String): Boolean {
        if (name.equals("stamp-cert-sha256", ignoreCase = true) || name.startsWith("META-INF/STAMP", ignoreCase = true)) {
            return true
        }
        return name.startsWith("META-INF/", ignoreCase = true) && (
            name.endsWith(".SF", ignoreCase = true) ||
                name.endsWith(".RSA", ignoreCase = true) ||
                name.endsWith(".DSA", ignoreCase = true) ||
                name.endsWith(".EC", ignoreCase = true) ||
                name.equals("META-INF/MANIFEST.MF", ignoreCase = true)
            )
    }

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

        outputApk.parentFile?.mkdirs()
        val v1AlignedZip = File(outputApk.parentFile, ".tmp_v1_${System.currentTimeMillis()}.apk")
        val copyBuf = ByteArray(STREAM_BUFFER_SIZE)

        try {
            // Pass 1: Stream each entry through SHA-256 without holding payloads in heap
            val entryDigests = linkedMapOf<String, String>()
            ZipFile(inputApk).use { zip ->
                val enumEntries = zip.entries()
                while (enumEntries.hasMoreElements()) {
                    val ze = enumEntries.nextElement()
                    if (ze.isDirectory) continue
                    if (isStrippedSignatureEntry(ze.name)) continue
                    if (ze.name.contains("..") || ze.name.startsWith("/") || ze.name.startsWith("\\")) continue

                    val md = MessageDigest.getInstance("SHA-256")
                    zip.getInputStream(ze).use { input ->
                        while (true) {
                            val n = input.read(copyBuf)
                            if (n == -1) break
                            md.update(copyBuf, 0, n)
                        }
                    }
                    entryDigests[ze.name] = KeyVaultCrypto.encodeBase64(md.digest())
                }
            }

            val manifestBytes = buildManifestMf(entryDigests).toByteArray(StandardCharsets.UTF_8)
            val sfBytes = buildSignatureFile(manifestBytes, entryDigests).toByteArray(StandardCharsets.UTF_8)
            val cmsDer = buildPkcs7SignedData(sfBytes, cert, privateKey)

            // Pass 2: Stream entries into v1 JAR signed archive with inline 4B/4KB STORED ZipAlign
            ZipFile(inputApk).use { zip ->
                val countingBos = object : java.io.FilterOutputStream(
                    BufferedOutputStream(FileOutputStream(v1AlignedZip), STREAM_BUFFER_SIZE)
                ) {
                    var bytesWritten = 0L
                        private set

                    override fun write(b: Int) {
                        out.write(b)
                        bytesWritten++
                    }

                    override fun write(b: ByteArray, off: Int, len: Int) {
                        out.write(b, off, len)
                        bytesWritten += len
                    }
                }
                ZipOutputStream(countingBos).use { zos ->
                    zos.setLevel(java.util.zip.Deflater.BEST_COMPRESSION)
                    val enumEntries = zip.entries()
                    while (enumEntries.hasMoreElements()) {
                        val orig = enumEntries.nextElement()
                        if (orig.isDirectory) continue
                        if (isStrippedSignatureEntry(orig.name)) continue
                        if (orig.name.contains("..") || orig.name.startsWith("/") || orig.name.startsWith("\\")) continue

                        val outEntry = ZipEntry(orig.name)
                        if (orig.time > 0L) outEntry.time = orig.time
                        if (orig.method == ZipEntry.STORED) {
                            var size = orig.size
                            var crc = orig.crc
                            if (size < 0L || crc < 0L) {
                                val crcCalc = CRC32()
                                var total = 0L
                                zip.getInputStream(orig).use { input ->
                                    while (true) {
                                        val n = input.read(copyBuf)
                                        if (n == -1) break
                                        crcCalc.update(copyBuf, 0, n)
                                        total += n
                                    }
                                }
                                size = total
                                crc = crcCalc.value
                            }
                            zos.flush()
                            val nameBytesLen = orig.name.toByteArray(StandardCharsets.UTF_8).size
                            val align = if (orig.name.endsWith(".so", ignoreCase = true)) 4096 else 4
                            val baseDataOffset = countingBos.bytesWritten + 30L + nameBytesLen
                            val mod = (baseDataOffset % align).toInt()
                            val padBytes = if (mod == 0) 0 else align - mod

                            outEntry.method = ZipEntry.STORED
                            outEntry.size = size
                            outEntry.compressedSize = size
                            outEntry.crc = crc
                            if (padBytes > 0) {
                                outEntry.extra = ByteArray(padBytes)
                            }
                            zos.putNextEntry(outEntry)
                            zip.getInputStream(orig).use { input ->
                                while (true) {
                                    val n = input.read(copyBuf)
                                    if (n == -1) break
                                    zos.write(copyBuf, 0, n)
                                }
                            }
                            zos.closeEntry()
                            zos.flush()
                        } else {
                            outEntry.method = ZipEntry.DEFLATED
                            zos.setLevel(if (orig.name.endsWith(".arsc", ignoreCase = true)) 1 else java.util.zip.Deflater.BEST_COMPRESSION)
                            zos.putNextEntry(outEntry)
                            zip.getInputStream(orig).use { input ->
                                while (true) {
                                    val n = input.read(copyBuf)
                                    if (n == -1) break
                                    zos.write(copyBuf, 0, n)
                                }
                            }
                            zos.closeEntry()
                            zos.flush()
                        }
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

            // Pass 3: Stream APK Signature Scheme v2 Signing Block before Central Directory
            appendApkSignatureSchemeV2BlockToFile(
                inputFile = v1AlignedZip,
                outputFile = outputApk,
                privateKey = privateKey,
                certDer = certDer,
                publicKeyEncoded = publicKey.encoded
            )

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
            v1AlignedZip.delete()
        }
    }

    fun signApkWithStoredVaultKey(
        contextFilesDir: File,
        inputApk: File,
        outputApk: File,
        key: SigningKeyInfo,
        password: String,
        alignFirst: Boolean = true
    ): Result<ApkSignSummary> = runCatching {
        val (privateKey, publicKey) = loadVaultKeyPair(contextFilesDir, key, password)
        signApk(inputApk, outputApk, privateKey, publicKey, key, alignFirst = alignFirst).getOrThrow()
    }

    /**
     * JAR Signature (v1 MANIFEST.MF + .SF + PKCS#7 .EC/.RSA) for Android App Bundles (.aab)
     * using zero-heap 64KB streaming I/O.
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
        val copyBuf = ByteArray(STREAM_BUFFER_SIZE)

        ZipFile(inputArchive).use { zip ->
            val enumEntries = zip.entries()
            while (enumEntries.hasMoreElements()) {
                val ze = enumEntries.nextElement()
                if (ze.isDirectory) continue
                if (isStrippedSignatureEntry(ze.name)) continue
                if (ze.name.contains("..") || ze.name.startsWith("/") || ze.name.startsWith("\\")) continue

                val md = MessageDigest.getInstance("SHA-256")
                zip.getInputStream(ze).use { input ->
                    while (true) {
                        val n = input.read(copyBuf)
                        if (n == -1) break
                        md.update(copyBuf, 0, n)
                    }
                }
                entryDigests[ze.name] = KeyVaultCrypto.encodeBase64(md.digest())
            }
        }

        val manifestBytes = buildManifestMf(entryDigests).toByteArray(StandardCharsets.UTF_8)
        val sfBytes = buildSignatureFile(manifestBytes, entryDigests).toByteArray(StandardCharsets.UTF_8)
        val cmsDer = buildPkcs7SignedData(sfBytes, cert, privateKey)

        val tmpOut = File(outputArchive.parentFile, ".tmp_jarsig_${System.currentTimeMillis()}.aab")
        try {
            ZipFile(inputArchive).use { zip ->
                BufferedOutputStream(FileOutputStream(tmpOut), STREAM_BUFFER_SIZE).use { bos ->
                    ZipOutputStream(bos).use { zos ->
                        val enumEntries = zip.entries()
                        while (enumEntries.hasMoreElements()) {
                            val ze = enumEntries.nextElement()
                            if (ze.isDirectory) continue
                            if (isStrippedSignatureEntry(ze.name)) continue
                            if (ze.name.contains("..") || ze.name.startsWith("/") || ze.name.startsWith("\\")) continue

                            val outEntry = ZipEntry(ze.name).apply {
                                method = ZipEntry.DEFLATED
                                if (ze.time > 0L) time = ze.time
                            }
                            zos.putNextEntry(outEntry)
                            zip.getInputStream(ze).use { input ->
                                while (true) {
                                    val n = input.read(copyBuf)
                                    if (n == -1) break
                                    zos.write(copyBuf, 0, n)
                                }
                            }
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
            }
            if (outputArchive.exists()) outputArchive.delete()
            copyFileStreaming(tmpOut, outputArchive, copyBuf)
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
     * immediately preceding the ZIP Central Directory using RandomAccessFile (zero full-file read).
     */
    fun hasV2SignatureBlock(file: File): Boolean {
        if (!file.isFile || file.length() < 48L) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val eocdOffset = findEocdOffsetFromRaf(raf)
                if (eocdOffset <= 0L) return@runCatching false
                val (_, cdOffset) = readEocdCdInfoFromRaf(raf, eocdOffset)
                val magicOffset = cdOffset - APK_SIG_BLOCK_MAGIC.size
                if (magicOffset < 8L || cdOffset > raf.length()) return@runCatching false
                val actualMagic = ByteArray(APK_SIG_BLOCK_MAGIC.size)
                raf.seek(magicOffset)
                raf.readFully(actualMagic)
                actualMagic.contentEquals(APK_SIG_BLOCK_MAGIC)
            }
        }.getOrDefault(false)
    }

    // --- Streaming APK v2 Signing Block ---
    private fun appendApkSignatureSchemeV2BlockToFile(
        inputFile: File,
        outputFile: File,
        privateKey: PrivateKey,
        certDer: ByteArray,
        publicKeyEncoded: ByteArray
    ) {
        val sigBlock: ByteArray
        val cdOffset: Long
        val cdSize: Long
        val eocdPatched: ByteArray

        RandomAccessFile(inputFile, "r").use { raf ->
            val fileLen = raf.length()
            val eocdOffset = findEocdOffsetFromRaf(raf)
            require(eocdOffset > 0L) { "Invalid ZIP/APK: missing EOCD" }
            val (parsedCdSize, parsedCdOffset) = readEocdCdInfoFromRaf(raf, eocdOffset)
            cdSize = parsedCdSize
            cdOffset = parsedCdOffset
            require(cdOffset in 1L until eocdOffset) { "Invalid ZIP Central Directory offset: $cdOffset" }

            val eocdLen = (fileLen - eocdOffset).toInt()
            eocdPatched = ByteArray(eocdLen)
            raf.seek(eocdOffset)
            raf.readFully(eocdPatched)

            val contentDigest = computeApkV2DigestStreaming(raf, cdOffset, cdSize, eocdPatched)
            sigBlock = buildV2SigBlockContainer(contentDigest, privateKey, certDer, publicKeyEncoded)

            val newCdOffset = (cdOffset + sigBlock.size).toInt()
            ByteBuffer.wrap(eocdPatched).order(ByteOrder.LITTLE_ENDIAN).putInt(16, newCdOffset)

            outputFile.parentFile?.mkdirs()
            val copyBuf = ByteArray(STREAM_BUFFER_SIZE)
            BufferedOutputStream(FileOutputStream(outputFile), STREAM_BUFFER_SIZE).use { bos ->
                copyRafRange(raf, 0L, cdOffset, bos, copyBuf)
                bos.write(sigBlock)
                copyRafRange(raf, cdOffset, cdSize, bos, copyBuf)
                bos.write(eocdPatched)
                bos.flush()
            }
        }
    }

    private fun buildV2SigBlockContainer(
        contentDigest: ByteArray,
        privateKey: PrivateKey,
        certDer: ByteArray,
        publicKeyEncoded: ByteArray
    ): ByteArray {
        val isEc = privateKey.algorithm.equals("EC", ignoreCase = true)
        val v2AlgId = if (isEc) V2_SIG_ALG_ECDSA_SHA256 else V2_SIG_ALG_RSA_PKCS1_SHA256
        val jcaSigAlg = if (isEc) "SHA256withECDSA" else "SHA256withRSA"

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

        val pairLen = 4 + v2SchemeValue.size
        val pairBlock = ByteBuffer.allocate(8 + pairLen).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(pairLen.toLong())
            putInt(V2_BLOCK_ID)
            put(v2SchemeValue)
        }.array()
        val blockInnerSize = pairBlock.size.toLong() + 8L + APK_SIG_BLOCK_MAGIC.size.toLong()
        return ByteBuffer.allocate(8 + blockInnerSize.toInt()).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(blockInnerSize)
            put(pairBlock)
            putLong(blockInnerSize)
            put(APK_SIG_BLOCK_MAGIC)
        }.array()
    }

    private fun computeApkV2DigestStreaming(
        raf: RandomAccessFile,
        cdOffset: Long,
        cdSize: Long,
        eocdBytes: ByteArray
    ): ByteArray {
        val chunkSize = 1024 * 1024
        val chunkBuf = ByteArray(chunkSize)
        val chunkDigests = mutableListOf<ByteArray>()

        fun processFileRange(startOffset: Long, totalLen: Long) {
            if (totalLen <= 0L) {
                val md = MessageDigest.getInstance("SHA-256")
                md.update(0xa5.toByte())
                md.update(intToLe(0))
                chunkDigests.add(md.digest())
                return
            }
            raf.seek(startOffset)
            var remaining = totalLen
            while (remaining > 0L) {
                val toRead = minOf(chunkSize.toLong(), remaining).toInt()
                raf.readFully(chunkBuf, 0, toRead)
                val md = MessageDigest.getInstance("SHA-256")
                md.update(0xa5.toByte())
                md.update(intToLe(toRead))
                md.update(chunkBuf, 0, toRead)
                chunkDigests.add(md.digest())
                remaining -= toRead
            }
        }

        processFileRange(0L, cdOffset)
        processFileRange(cdOffset, cdSize)

        if (eocdBytes.isEmpty()) {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(0xa5.toByte())
            md.update(intToLe(0))
            chunkDigests.add(md.digest())
        } else {
            var pos = 0
            while (pos < eocdBytes.size) {
                val len = minOf(chunkSize, eocdBytes.size - pos)
                val md = MessageDigest.getInstance("SHA-256")
                md.update(0xa5.toByte())
                md.update(intToLe(len))
                md.update(eocdBytes, pos, len)
                chunkDigests.add(md.digest())
                pos += len
            }
        }

        val topMd = MessageDigest.getInstance("SHA-256")
        topMd.update(0x5a.toByte())
        topMd.update(intToLe(chunkDigests.size))
        chunkDigests.forEach { topMd.update(it) }
        return topMd.digest()
    }

    private fun findEocdOffsetFromRaf(raf: RandomAccessFile): Long {
        val fileLen = raf.length()
        if (fileLen < 22L) return -1L
        val searchLen = minOf(fileLen, 65557L).toInt()
        val tailStart = fileLen - searchLen
        val tail = ByteArray(searchLen)
        raf.seek(tailStart)
        raf.readFully(tail)
        for (i in (searchLen - 22) downTo 0) {
            if (tail[i] == 0x50.toByte() &&
                tail[i + 1] == 0x4B.toByte() &&
                tail[i + 2] == 0x05.toByte() &&
                tail[i + 3] == 0x06.toByte()
            ) {
                val cLen = (tail[i + 20].toInt() and 0xFF) or ((tail[i + 21].toInt() and 0xFF) shl 8)
                if (i + 22 + cLen == searchLen) return tailStart + i
            }
        }
        return -1L
    }

    private fun readEocdCdInfoFromRaf(raf: RandomAccessFile, eocdOffset: Long): Pair<Long, Long> {
        val hdr = ByteArray(22)
        raf.seek(eocdOffset)
        raf.readFully(hdr)
        val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val cdSize = bb.getInt(12).toLong() and 0xFFFFFFFFL
        val cdOffset = bb.getInt(16).toLong() and 0xFFFFFFFFL
        return cdSize to cdOffset
    }

    private fun copyRafRange(
        raf: RandomAccessFile,
        startOffset: Long,
        length: Long,
        out: BufferedOutputStream,
        buf: ByteArray
    ) {
        raf.seek(startOffset)
        var remaining = length
        while (remaining > 0L) {
            val chunk = minOf(buf.size.toLong(), remaining).toInt()
            raf.readFully(buf, 0, chunk)
            out.write(buf, 0, chunk)
            remaining -= chunk
        }
    }

    private fun copyFileStreaming(src: File, dst: File, buf: ByteArray) {
        dst.parentFile?.mkdirs()
        src.inputStream().use { input ->
            FileOutputStream(dst).use { out ->
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    out.write(buf, 0, n)
                }
            }
        }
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

        val tbsCert = derSeq(
            derExplicit(0, derInteger(BigInteger.valueOf(2))),
            derInteger(serial),
            sigAlgId,
            dn,
            validity,
            dn,
            publicKey.encoded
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
            derInteger(BigInteger.ONE),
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
            derExplicit(0, cert.encoded),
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
        content[0] = 0x00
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
