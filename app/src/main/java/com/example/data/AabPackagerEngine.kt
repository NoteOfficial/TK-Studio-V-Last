package com.example.data

import com.example.model.SigningKeyInfo
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

data class AabVerificationResult(
    val fileExists: Boolean,
    val fileSizeBytes: Long,
    val hasBundleConfigPb: Boolean,
    val hasBaseManifestPb: Boolean,
    val hasBaseResourcesPb: Boolean,
    val hasBaseDex: Boolean,
    val hasJarSignature: Boolean,
    val bundleEntriesCount: Int,
    val notes: List<String>
) {
    val isValidAab: Boolean
        get() = fileExists &&
            fileSizeBytes > 0L &&
            hasBundleConfigPb &&
            hasBaseManifestPb &&
            hasBaseResourcesPb &&
            hasBaseDex &&
            hasJarSignature
}

/**
 * Pure-Kotlin Android App Bundle (.aab) packager & binary Protobuf compiler.
 * Produces standard BundleConfig.pb, base/manifest/AndroidManifest.xml (aapt.pb.XmlNode),
 * base/resources.pb (aapt.pb.ResourceTable), base/dex/classes.dex, base/res/..., base/assets/...,
 * and signs the archive with JAR v1 PKCS#7 signatures for distribution & bundletool compatibility.
 */
object AabPackagerEngine {

    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

    private val ANDROID_ATTR_IDS = mapOf(
        "theme" to 0x01010000,
        "label" to 0x01010001,
        "icon" to 0x01010002,
        "name" to 0x01010003,
        "exported" to 0x01010010,
        "screenOrientation" to 0x0101001e,
        "configChanges" to 0x0101001f,
        "minSdkVersion" to 0x0101020c,
        "versionCode" to 0x0101021b,
        "versionName" to 0x0101021c,
        "targetSdkVersion" to 0x01010270,
        "allowBackup" to 0x01010280,
        "usesCleartextTraffic" to 0x010104ec
    )

    fun buildSignedAab(
        stagingDir: File,
        outputAabFile: File,
        manifestXmlText: String,
        packageName: String,
        appName: String,
        dexBytes: ByteArray,
        iconBytes: ByteArray,
        runtimeConfigAssetPath: String,
        runtimeConfigBytes: ByteArray,
        projectRootDir: File,
        projectAssets: List<File>,
        assetEntries: List<BuildVerificationUtils.PackableAssetEntry>? = null,
        compressionLevel: Int = 6,
        vaultFilesDir: File? = null,
        signingKey: SigningKeyInfo? = null,
        signingPassword: String? = null,
        fallbackDebugKeyPair: KeyPair? = null,
        customCert: java.security.cert.X509Certificate? = null,
        signingSpec: SigningKeyInfo? = null
    ): Result<ApkSignSummary> = runCatching {
        stagingDir.mkdirs()
        outputAabFile.parentFile?.mkdirs()

        val bundleConfigPb = buildBundleConfigPb()
        val manifestPb = compileXmlToProtoXmlNode(manifestXmlText)
        val resourcesPb = buildResourceTablePb(
            packageName = packageName.ifBlank { "com.tkofficial.app" },
            appName = appName.ifBlank { "TK App" }
        )

        val unsignedAab = File(stagingDir, "unsigned.aab")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(unsignedAab))).use { zos ->
            zos.setLevel(compressionLevel.coerceIn(0, 9))
            writeDeflatedEntry(zos, "BundleConfig.pb", bundleConfigPb)
            writeDeflatedEntry(zos, "base/manifest/AndroidManifest.xml", manifestPb)
            writeDeflatedEntry(zos, "base/resources.pb", resourcesPb)
            writeDeflatedEntry(zos, "base/dex/classes.dex", dexBytes)
            writeDeflatedEntry(zos, "base/res/mipmap-xxxhdpi-v4/ic_launcher.png", iconBytes)

            val baseConfigPath = if (runtimeConfigAssetPath.startsWith("base/")) {
                runtimeConfigAssetPath
            } else {
                "base/$runtimeConfigAssetPath"
            }
            writeDeflatedEntry(zos, baseConfigPath, runtimeConfigBytes)

            if (assetEntries != null) {
                assetEntries.forEach { entry ->
                    val cleanRel = entry.assetRelPath.trimStart('/')
                    if (cleanRel.isBlank() || cleanRel in setOf("tk_wrapper_config.json", "tk_native_ui.json")) return@forEach
                    zos.putNextEntry(ZipEntry("base/assets/$cleanRel").apply { method = ZipEntry.DEFLATED })
                    FileInputStream(entry.sourceFile).use { fis -> fis.copyTo(zos) }
                    zos.closeEntry()
                }
            } else {
                projectAssets.forEach { file ->
                    val rel = file.relativeTo(projectRootDir).path.replace(File.separatorChar, '/')
                    if (BuildVerificationUtils.isIgnoredSourcePath(rel)) return@forEach
                    if (rel == "tk_wrapper_config.json" || rel == "tk_native_ui.json") return@forEach
                    zos.putNextEntry(ZipEntry("base/assets/$rel").apply { method = ZipEntry.DEFLATED })
                    FileInputStream(file).use { fis -> fis.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }

        val signResult = when {
            vaultFilesDir != null && signingKey != null && !signingPassword.isNullOrEmpty() -> {
                ApkSignerEngine.signAabWithStoredVaultKey(
                    contextFilesDir = vaultFilesDir,
                    inputAab = unsignedAab,
                    outputAab = outputAabFile,
                    key = signingKey,
                    password = signingPassword
                )
            }
            fallbackDebugKeyPair != null -> {
                ApkSignerEngine.signJarArchive(
                    inputArchive = unsignedAab,
                    outputArchive = outputAabFile,
                    privateKey = fallbackDebugKeyPair.private,
                    publicKey = fallbackDebugKeyPair.public,
                    subjectDnSpec = signingSpec,
                    existingCertificate = customCert
                )
            }
            else -> {
                val kp = ApkSignerEngine.generateQuickDevKeyPair("EC")
                ApkSignerEngine.signJarArchive(unsignedAab, outputAabFile, kp.private, kp.public)
            }
        }
        unsignedAab.delete()
        signResult.getOrThrow()
    }

    /**
     * Generates a valid android.bundle.BundleConfig protobuf payload.
     */
    fun buildBundleConfigPb(bundletoolVersion: String = "1.15.6"): ByteArray {
        val bundletoolMsg = protoMsg {
            writeString(2, bundletoolVersion) // Bundletool.version = 2
        }
        val splitsConfigMsg = protoMsg {
            // SplitDimension.value: 1=ABI, 2=SCREEN_DENSITY, 3=LANGUAGE; negate=true keeps clean unified base
            listOf(1, 2, 3).forEach { dim ->
                writeBytes(1, protoMsg {
                    writeVarintField(1, dim.toLong())
                    writeBool(2, true)
                })
            }
        }
        val optimizationsMsg = protoMsg {
            writeBytes(1, splitsConfigMsg)
        }
        val compressionMsg = protoMsg {
            writeString(1, "res/raw/**")
            writeString(1, "assets/**/*.mp4")
        }
        return protoMsg {
            writeBytes(1, bundletoolMsg)
            writeBytes(2, optimizationsMsg)
            writeBytes(3, compressionMsg)
        }
    }

    /**
     * Compiles AndroidManifest XML into aapt.pb.XmlNode protobuf bytes for AAB base/manifest/AndroidManifest.xml.
     */
    fun compileXmlToProtoXmlNode(xml: String): ByteArray {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val root = doc.documentElement ?: error("Manifest XML has no root element")
        var lineCounter = 1

        fun encodeElementNode(el: Element, isRoot: Boolean): ByteArray {
            val line = lineCounter++
            val elNs = el.namespaceURI?.takeIf { it.isNotEmpty() }.orEmpty()
            val elName = el.localName ?: el.tagName

            val elBytes = protoMsg {
                if (isRoot) {
                    writeBytes(1, protoMsg {
                        writeString(1, "android")
                        writeString(2, ANDROID_NS)
                        writeBytes(3, encodeSourcePos(line))
                    })
                }
                if (elNs.isNotEmpty()) writeString(2, elNs)
                writeString(3, elName)

                val attrs = el.attributes
                for (i in 0 until attrs.length) {
                    val attr = attrs.item(i)
                    val attrNodeName = attr.nodeName ?: ""
                    if (attrNodeName == "xmlns" || attrNodeName.startsWith("xmlns:")) continue
                    val ans = attr.namespaceURI?.takeIf { it.isNotEmpty() }.orEmpty()
                    val aname = attr.localName ?: attrNodeName
                    val aval = attr.nodeValue ?: ""
                    val resId = if (ans == ANDROID_NS) ANDROID_ATTR_IDS[aname] else null

                    writeBytes(4, protoMsg {
                        if (ans.isNotEmpty()) writeString(1, ans)
                        writeString(2, aname)
                        writeString(3, aval)
                        writeBytes(4, encodeSourcePos(line))
                        if (resId != null) writeVarintField(5, resId.toLong() and 0xFFFFFFFFL)
                        compileAttributeItem(aname, aval)?.let { itemBytes ->
                            writeBytes(6, itemBytes)
                        }
                    })
                }

                val children = el.childNodes
                for (i in 0 until children.length) {
                    val c = children.item(i)
                    if (c.nodeType == Node.ELEMENT_NODE && c is Element) {
                        writeBytes(5, encodeElementNode(c, isRoot = false))
                    }
                }
            }

            return protoMsg {
                writeBytes(1, elBytes)
                writeBytes(3, encodeSourcePos(line))
            }
        }

        return encodeElementNode(root, isRoot = true)
    }

    /**
     * Generates a valid aapt.pb.ResourceTable declaring mipmap/ic_launcher (0x7f010000) and string/app_name (0x7f020000).
     */
    fun buildResourceTablePb(
        packageName: String,
        appName: String,
        iconPath: String = "res/mipmap-xxxhdpi-v4/ic_launcher.png"
    ): ByteArray {
        val icLauncherItem = protoMsg {
            writeBytes(4, protoMsg { // Item.file = 4
                writeString(1, iconPath) // FileReference.path = 1
            })
        }
        val appNameItem = protoMsg {
            writeBytes(2, protoMsg { // Item.str = 2
                writeString(1, appName) // String.value = 1
            })
        }

        fun buildTypePb(typeId: Int, typeName: String, entryName: String, itemPb: ByteArray): ByteArray {
            val configVal = protoMsg {
                writeBytes(1, ByteArray(0)) // default Configuration
                writeBytes(2, protoMsg { // Value
                    writeBytes(6, itemPb) // Value.item = 6
                })
            }
            val entry = protoMsg {
                writeBytes(1, protoMsg { writeVarintField(1, 0L) }) // EntryId.id = 0
                writeString(2, entryName)
                writeBytes(3, protoMsg { writeVarintField(1, 2L) }) // Visibility.PUBLIC
                writeBytes(5, configVal)
            }
            return protoMsg {
                writeBytes(1, protoMsg { writeVarintField(1, typeId.toLong()) }) // TypeId.id
                writeString(2, typeName)
                writeBytes(3, entry)
            }
        }

        val packageMsg = protoMsg {
            writeBytes(2, protoMsg { writeVarintField(1, 0x7fL) }) // PackageId.id = 0x7f
            writeString(3, packageName)
            writeBytes(4, buildTypePb(1, "mipmap", "ic_launcher", icLauncherItem))
            writeBytes(4, buildTypePb(2, "string", "app_name", appNameItem))
        }

        return protoMsg {
            writeBytes(1, protoMsg { writeBytes(1, ByteArray(0)) }) // empty StringPool
            writeBytes(2, packageMsg)
        }
    }

    fun verifyAabArchive(aabFile: File): AabVerificationResult {
        if (!aabFile.exists() || !aabFile.isFile) {
            return AabVerificationResult(false, 0L, false, false, false, false, false, 0, listOf("AAB file missing"))
        }
        val notes = mutableListOf<String>()
        var hasBundleConfig = false
        var hasManifest = false
        var hasResources = false
        var hasDex = false
        var hasManifestMf = false
        var hasSf = false
        var hasCert = false
        var entryCount = 0

        runCatching {
            ZipFile(aabFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val ze = entries.nextElement()
                    if (ze.isDirectory) continue
                    entryCount++
                    when {
                        ze.name == "BundleConfig.pb" -> {
                            val b = zip.getInputStream(ze).use { it.readBytes() }
                            hasBundleConfig = b.isNotEmpty() && ((b[0].toInt() and 0x07) == 2)
                        }
                        ze.name == "base/manifest/AndroidManifest.xml" -> {
                            val b = zip.getInputStream(ze).use { it.readBytes() }
                            hasManifest = b.isNotEmpty() && ((b[0].toInt() and 0x07) == 2)
                        }
                        ze.name == "base/resources.pb" -> {
                            val b = zip.getInputStream(ze).use { it.readBytes() }
                            hasResources = b.isNotEmpty() && ((b[0].toInt() and 0x07) == 2)
                        }
                        ze.name == "base/dex/classes.dex" -> {
                            val header = ByteArray(8)
                            val read = zip.getInputStream(ze).use { it.read(header) }
                            hasDex = read >= 8 && header[0] == 'd'.code.toByte() && header[1] == 'e'.code.toByte() && header[2] == 'x'.code.toByte()
                        }
                        ze.name.equals("META-INF/MANIFEST.MF", true) -> hasManifestMf = true
                        ze.name.startsWith("META-INF/", true) && ze.name.endsWith(".SF", true) -> hasSf = true
                        ze.name.startsWith("META-INF/", true) &&
                            (ze.name.endsWith(".EC", true) || ze.name.endsWith(".RSA", true) || ze.name.endsWith(".DSA", true)) -> hasCert = true
                    }
                }
            }
        }.onFailure { err ->
            notes.add("ZIP open failed: ${err.message}")
        }

        if (!hasBundleConfig) notes.add("Missing or malformed BundleConfig.pb")
        if (!hasManifest) notes.add("Missing or malformed base/manifest/AndroidManifest.xml")
        if (!hasResources) notes.add("Missing or malformed base/resources.pb")
        if (!hasDex) notes.add("Missing or invalid base/dex/classes.dex")
        if (!(hasManifestMf && hasSf && hasCert)) notes.add("Missing JAR signature META-INF entries")

        return AabVerificationResult(
            fileExists = true,
            fileSizeBytes = aabFile.length(),
            hasBundleConfigPb = hasBundleConfig,
            hasBaseManifestPb = hasManifest,
            hasBaseResourcesPb = hasResources,
            hasBaseDex = hasDex,
            hasJarSignature = hasManifestMf && hasSf && hasCert,
            bundleEntriesCount = entryCount,
            notes = notes
        )
    }

    private fun compileAttributeItem(attrName: String, attrVal: String): ByteArray? {
        val trimmed = attrVal.trim()
        val refMatch = Regex("^@0x([0-9a-fA-F]{1,8})$").matchEntire(trimmed)
        if (refMatch != null) {
            val id = refMatch.groupValues[1].toLong(16) and 0xFFFFFFFFL
            return protoMsg {
                writeBytes(1, protoMsg { writeVarintField(2, id) }) // Item.ref = 1 -> Reference.id = 2
            }
        }
        if (trimmed == "true" || trimmed == "false") {
            return protoMsg {
                writeBytes(7, protoMsg { writeBool(7, trimmed == "true") }) // Item.prim -> boolean_value = 7
            }
        }
        val intVal = trimmed.toIntOrNull()
        if (intVal != null) {
            return protoMsg {
                writeBytes(7, protoMsg { writeSignedVarintField(5, intVal.toLong()) }) // int_decimal_value = 5
            }
        }
        if (attrName == "screenOrientation") {
            val enumVal = when (trimmed.lowercase()) {
                "landscape" -> 0L
                "portrait" -> 1L
                "sensor" -> 4L
                "unspecified" -> -1L
                else -> null
            }
            if (enumVal != null) {
                return protoMsg {
                    writeBytes(7, protoMsg { writeSignedVarintField(5, enumVal) })
                }
            }
        }
        return null
    }

    private fun encodeSourcePos(line: Int): ByteArray = protoMsg {
        writeVarintField(1, line.toLong().coerceAtLeast(1L))
    }

    private fun writeDeflatedEntry(zos: ZipOutputStream, name: String, bytes: ByteArray) {
        zos.putNextEntry(ZipEntry(name).apply { method = ZipEntry.DEFLATED })
        zos.write(bytes)
        zos.closeEntry()
    }

    // --- Minimal Protobuf Binary Wire Writer ---
    private class ProtoBufWriter {
        private val out = ByteArrayOutputStream()

        fun writeString(fieldNumber: Int, value: String) {
            val b = value.toByteArray(StandardCharsets.UTF_8)
            writeBytes(fieldNumber, b)
        }

        fun writeBytes(fieldNumber: Int, bytes: ByteArray) {
            writeTag(fieldNumber, 2) // length-delimited
            writeRawVarint(bytes.size.toLong())
            out.write(bytes)
        }

        fun writeVarintField(fieldNumber: Int, value: Long) {
            writeTag(fieldNumber, 0)
            writeRawVarint(value)
        }

        fun writeSignedVarintField(fieldNumber: Int, value: Long) {
            writeTag(fieldNumber, 0)
            writeRawVarint(value)
        }

        fun writeBool(fieldNumber: Int, value: Boolean) {
            writeVarintField(fieldNumber, if (value) 1L else 0L)
        }

        private fun writeTag(fieldNumber: Int, wireType: Int) {
            writeRawVarint(((fieldNumber shl 3) or wireType).toLong())
        }

        private fun writeRawVarint(v: Long) {
            var value = v
            while (true) {
                if ((value and 0x7FL.inv()) == 0L) {
                    out.write(value.toInt())
                    return
                } else {
                    out.write(((value.toInt() and 0x7F) or 0x80))
                    value = value ushr 7
                }
            }
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private inline fun protoMsg(block: ProtoBufWriter.() -> Unit): ByteArray {
        val w = ProtoBufWriter()
        w.block()
        return w.toByteArray()
    }
}
