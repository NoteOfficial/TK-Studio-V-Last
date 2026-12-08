package com.example.data

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory

data class DecodedAxmlManifest(
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long?,
    val minSdk: Int?,
    val targetSdk: Int?,
    val permissions: List<String>,
    val activities: List<String>,
    val services: List<String>,
    val receivers: List<String>,
    val providers: List<String>,
    val strings: List<String>,
    val reconstructedXml: String
)

/**
 * Pure-Kotlin Android Asset Packaging Tool (AAPT2) Binary AXML & resources.arsc engine.
 * - Compiles XML manifests into standard Android Binary AXML (chunk 0x0003)
 * - Decodes APK Binary AXML trees with full attributes, permissions, SDK levels, and components
 * - Builds valid minimal resources.arsc table chunks (RES_TABLE_TYPE 0x0002)
 * - Validates res/ naming and XML schemas without running host ELF binaries.
 */
object Aapt2ResourceEngine {

    private const val CHUNK_AXML_FILE = 0x0003
    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_RESOURCE_IDS = 0x0180
    private const val CHUNK_START_NS = 0x0100
    private const val CHUNK_END_NS = 0x0101
    private const val CHUNK_START_TAG = 0x0102
    private const val CHUNK_END_TAG = 0x0103
    private const val CHUNK_TEXT = 0x0104

    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    private val KNOWN_ANDROID_ATTR_IDS = mapOf(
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

    fun compileXmlToBinaryAxml(xml: String): ByteArray {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))

        data class EventNode(
            val type: Int,
            val ns: String?,
            val name: String,
            val attrs: List<Triple<String?, String, String>>,
            val line: Int
        )

        val events = mutableListOf<EventNode>()
        val pool = LinkedHashMap<String, Int>()
        fun intern(s: String): Int = pool.getOrPut(s) { pool.size }

        // Pre-intern known android resource attributes first so resource ID map aligns cleanly 1:1
        val orderedKnownAttrs = KNOWN_ANDROID_ATTR_IDS.keys.toList()
        orderedKnownAttrs.forEach { intern(it) }

        var seqLine = 1
        fun visitElement(el: Element) {
            val line = seqLine++
            val nsUri = el.namespaceURI?.takeIf { it.isNotEmpty() }
            val tagName = el.localName ?: el.tagName
            if (nsUri != null) intern(nsUri)
            intern(tagName)

            val attrNodes = el.attributes
            val attrs = mutableListOf<Triple<String?, String, String>>()
            for (i in 0 until attrNodes.length) {
                val attr = attrNodes.item(i)
                val attrNodeName = attr.nodeName ?: ""
                if (attrNodeName == "xmlns" || attrNodeName.startsWith("xmlns:")) continue
                val ans = attr.namespaceURI?.takeIf { it.isNotEmpty() }
                val aname = attr.localName ?: attrNodeName
                val aval = attr.nodeValue ?: ""
                if (ans != null) intern(ans)
                intern(aname)
                intern(aval)
                attrs.add(Triple(ans, aname, aval))
            }
            events.add(EventNode(CHUNK_START_TAG, nsUri, tagName, attrs, line))

            val children = el.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                if (child.nodeType == Node.ELEMENT_NODE && child is Element) {
                    visitElement(child)
                }
            }
            events.add(EventNode(CHUNK_END_TAG, nsUri, tagName, emptyList(), seqLine++))
        }

        doc.documentElement?.let { visitElement(it) }

        val androidPrefix = "android"
        val androidNs = "http://schemas.android.com/apk/res/android"
        intern(androidPrefix)
        intern(androidNs)

        val strings = pool.keys.toList()
        val stringPoolChunk = encodeUtf16StringPool(strings)

        val resIdBuf = ByteBuffer.allocate(8 + orderedKnownAttrs.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(CHUNK_RESOURCE_IDS.toShort())
            putShort(8)
            putInt(8 + orderedKnownAttrs.size * 4)
            orderedKnownAttrs.forEach { putInt(KNOWN_ANDROID_ATTR_IDS[it] ?: 0) }
        }.array()

        val bodyBaos = ByteArrayOutputStream()
        // StartNamespace
        bodyBaos.write(encodeNamespaceChunk(CHUNK_START_NS, pool[androidPrefix]!!, pool[androidNs]!!, 1))

        events.forEach { ev ->
            when (ev.type) {
                CHUNK_START_TAG -> {
                    val nsIdx = ev.ns?.let { pool[it] } ?: -1
                    val nameIdx = pool[ev.name]!!
                    val attrCount = ev.attrs.size
                    val chunkSize = 36 + attrCount * 20
                    val bb = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
                    bb.putShort(CHUNK_START_TAG.toShort())
                    bb.putShort(16)
                    bb.putInt(chunkSize)
                    bb.putInt(ev.line.coerceAtLeast(1))
                    bb.putInt(-1) // comment
                    bb.putInt(nsIdx)
                    bb.putInt(nameIdx)
                    bb.putShort(20) // attributeStart
                    bb.putShort(20) // attributeSize
                    bb.putShort(attrCount.toShort())
                    bb.putShort(0) // idIndex
                    bb.putShort(0) // classIndex
                    bb.putShort(0) // styleIndex
                    // Sort attributes so Android namespace attributes with resource IDs appear cleanly ordered
                    val sortedAttrs = ev.attrs.sortedBy { (_, aname, _) ->
                        val resId = KNOWN_ANDROID_ATTR_IDS[aname]
                        if (resId != null) resId.toLong() else Long.MAX_VALUE
                    }
                    sortedAttrs.forEach { (ans, aname, aval) ->
                        val aNsIdx = ans?.let { pool[it] } ?: -1
                        val aNameIdx = pool[aname]!!
                        val aValIdx = pool[aval]!!
                        bb.putInt(aNsIdx)
                        bb.putInt(aNameIdx)
                        val refMatch = Regex("^@0x([0-9a-fA-F]{1,8})$").matchEntire(aval.trim())
                        val parsedInt = aval.toIntOrNull()
                        val orientationEnum = if (aname == "screenOrientation") {
                            when (aval.lowercase()) {
                                "landscape" -> 0
                                "portrait" -> 1
                                "behind" -> 3
                                "sensor" -> 4
                                "nosensor" -> 5
                                "fullsensor" -> 10
                                "unspecified" -> -1
                                else -> null
                            }
                        } else null
                        val configMask = if (aname == "configChanges" && parsedInt == null) {
                            parseConfigChangesFlags(aval)
                        } else null
                        when {
                            refMatch != null -> {
                                val refId = refMatch.groupValues[1].toLong(16).toInt()
                                bb.putInt(-1)
                                bb.putShort(8)
                                bb.put(0)
                                bb.put(TYPE_REFERENCE.toByte())
                                bb.putInt(refId)
                            }
                            orientationEnum != null -> {
                                bb.putInt(-1)
                                bb.putShort(8)
                                bb.put(0)
                                bb.put(TYPE_INT_DEC.toByte())
                                bb.putInt(orientationEnum)
                            }
                            configMask != null -> {
                                bb.putInt(-1)
                                bb.putShort(8)
                                bb.put(0)
                                bb.put(TYPE_INT_HEX.toByte())
                                bb.putInt(configMask)
                            }
                            aval == "true" || aval == "false" -> {
                                bb.putInt(-1)
                                bb.putShort(8)
                                bb.put(0)
                                bb.put(TYPE_INT_BOOLEAN.toByte())
                                bb.putInt(if (aval == "true") -1 else 0)
                            }
                            parsedInt != null -> {
                                bb.putInt(-1)
                                bb.putShort(8)
                                bb.put(0)
                                bb.put(TYPE_INT_DEC.toByte())
                                bb.putInt(parsedInt)
                            }
                            else -> {
                                bb.putInt(aValIdx)
                                bb.putShort(8)
                                bb.put(0)
                                bb.put(TYPE_STRING.toByte())
                                bb.putInt(aValIdx)
                            }
                        }
                    }
                    bodyBaos.write(bb.array())
                }
                CHUNK_END_TAG -> {
                    val nsIdx = ev.ns?.let { pool[it] } ?: -1
                    val nameIdx = pool[ev.name]!!
                    val bb = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                    bb.putShort(CHUNK_END_TAG.toShort())
                    bb.putShort(16)
                    bb.putInt(24)
                    bb.putInt(ev.line.coerceAtLeast(1))
                    bb.putInt(-1)
                    bb.putInt(nsIdx)
                    bb.putInt(nameIdx)
                    bodyBaos.write(bb.array())
                }
            }
        }
        // EndNamespace
        bodyBaos.write(encodeNamespaceChunk(CHUNK_END_NS, pool[androidPrefix]!!, pool[androidNs]!!, 1))

        val treeBytes = bodyBaos.toByteArray()
        val totalSize = 8 + stringPoolChunk.size + resIdBuf.size + treeBytes.size
        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(CHUNK_AXML_FILE.toShort())
            putShort(8)
            putInt(totalSize)
            put(stringPoolChunk)
            put(resIdBuf)
            put(treeBytes)
        }
        return out.array()
    }

    fun decodeBinaryManifest(bytes: ByteArray): DecodedAxmlManifest? {
        if (bytes.size < 16) return null
        return runCatching {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val fileType = buf.getShort(0).toInt() and 0xFFFF
            if (fileType != CHUNK_AXML_FILE) return@runCatching null

            var offset = buf.getShort(2).toInt() and 0xFFFF
            var strings = emptyList<String>()
            var packageName: String? = null
            var versionName: String? = null
            var versionCode: Long? = null
            var minSdk: Int? = null
            var targetSdk: Int? = null
            val permissions = linkedSetOf<String>()
            val activities = linkedSetOf<String>()
            val services = linkedSetOf<String>()
            val receivers = linkedSetOf<String>()
            val providers = linkedSetOf<String>()
            val xmlBuilder = StringBuilder()
            var indent = 0

            while (offset + 8 <= bytes.size) {
                val chunkType = buf.getShort(offset).toInt() and 0xFFFF
                val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
                val chunkSize = buf.getInt(offset + 4)
                if (chunkSize < 8 || offset + chunkSize > bytes.size) break

                when (chunkType) {
                    CHUNK_STRING_POOL -> {
                        strings = decodeStringPool(bytes, offset)
                    }
                    CHUNK_START_TAG -> {
                        if (offset + 36 <= bytes.size) {
                            val nameIdx = buf.getInt(offset + 20)
                            val attrStart = buf.getShort(offset + 24).toInt() and 0xFFFF
                            val attrSize = buf.getShort(offset + 26).toInt() and 0xFFFF
                            val attrCount = buf.getShort(offset + 28).toInt() and 0xFFFF
                            val tagName = strings.getOrNull(nameIdx) ?: "tag"
                            xmlBuilder.append("  ".repeat(indent)).append("<").append(tagName)

                            var attrPos = offset + 16 + attrStart
                            val attrs = mutableMapOf<String, String>()
                            for (a in 0 until attrCount) {
                                if (attrPos + 20 > offset + chunkSize) break
                                val aNameIdx = buf.getInt(attrPos + 4)
                                val aRawValIdx = buf.getInt(attrPos + 8)
                                val valType = bytes[attrPos + 15].toInt() and 0xFF
                                val valData = buf.getInt(attrPos + 16)
                                val aName = strings.getOrNull(aNameIdx) ?: "attr_$a"
                                val aVal = when {
                                    aRawValIdx >= 0 && aRawValIdx < strings.size -> strings[aRawValIdx]
                                    valType == TYPE_STRING && valData in strings.indices -> strings[valData]
                                    valType == TYPE_INT_BOOLEAN -> if (valData != 0) "true" else "false"
                                    valType == TYPE_INT_DEC -> valData.toString()
                                    valType == TYPE_REFERENCE -> "@0x${valData.toUInt().toString(16)}"
                                    else -> valData.toString()
                                }
                                attrs[aName] = aVal
                                xmlBuilder.append(" ").append(aName).append("=\"").append(aVal).append("\"")
                                attrPos += attrSize.coerceAtLeast(20)
                            }
                            xmlBuilder.appendLine(">")
                            indent++

                            when (tagName) {
                                "manifest" -> {
                                    packageName = attrs["package"] ?: packageName
                                    versionName = attrs["versionName"] ?: versionName
                                    versionCode = attrs["versionCode"]?.toLongOrNull() ?: versionCode
                                }
                                "uses-sdk" -> {
                                    minSdk = attrs["minSdkVersion"]?.toIntOrNull() ?: minSdk
                                    targetSdk = attrs["targetSdkVersion"]?.toIntOrNull() ?: targetSdk
                                }
                                "uses-permission", "uses-permission-sdk-23" -> {
                                    attrs["name"]?.let { permissions.add(it) }
                                }
                                "activity", "activity-alias" -> attrs["name"]?.let { activities.add(it) }
                                "service" -> attrs["name"]?.let { services.add(it) }
                                "receiver" -> attrs["name"]?.let { receivers.add(it) }
                                "provider" -> attrs["name"]?.let { providers.add(it) }
                            }
                        }
                    }
                    CHUNK_END_TAG -> {
                        indent = (indent - 1).coerceAtLeast(0)
                        val nameIdx = buf.getInt(offset + 20)
                        val tagName = strings.getOrNull(nameIdx) ?: "tag"
                        xmlBuilder.append("  ".repeat(indent)).append("</").append(tagName).appendLine(">")
                    }
                    CHUNK_TEXT -> Unit
                }
                offset += chunkSize
            }

            DecodedAxmlManifest(
                packageName = packageName,
                versionName = versionName,
                versionCode = versionCode,
                minSdk = minSdk,
                targetSdk = targetSdk,
                permissions = permissions.toList(),
                activities = activities.toList(),
                services = services.toList(),
                receivers = receivers.toList(),
                providers = providers.toList(),
                strings = strings,
                reconstructedXml = xmlBuilder.toString().trimEnd()
            )
        }.getOrNull()
    }

    /**
     * Generates a valid Android resources.arsc table (RES_TABLE_TYPE = 0x0002) with
     * mipmap/ic_launcher (0x7f010000) and string/app_name (0x7f020000) RES_TABLE_TYPE_SPEC
     * and RES_TABLE_TYPE entries so Android AssetManager & PackageManager resolve them cleanly.
     */
    fun buildMinimalResourcesArsc(
        packageName: String,
        appName: String,
        iconPath: String = "res/mipmap-xxxhdpi-v4/ic_launcher.png"
    ): ByteArray {
        val globalPool = encodeUtf16StringPool(listOf(iconPath, appName))
        val typePool = encodeUtf16StringPool(listOf("mipmap", "string"))
        val keyPool = encodeUtf16StringPool(listOf("ic_launcher", "app_name"))

        val mipmapSpec = buildSingleEntryTypeSpec(typeId = 1)
        val mipmapType = buildSingleStringEntryType(typeId = 1, keyIdx = 0, globalStringIdx = 0)
        val stringSpec = buildSingleEntryTypeSpec(typeId = 2)
        val stringType = buildSingleStringEntryType(typeId = 2, keyIdx = 1, globalStringIdx = 1)

        // RES_TABLE_PACKAGE_TYPE (0x0200) header is 288 bytes
        val pkgNameBytes = packageName.take(127).toByteArray(StandardCharsets.UTF_16LE)
        val pkgHeader = ByteArray(288)
        System.arraycopy(pkgNameBytes, 0, pkgHeader, 12, minOf(pkgNameBytes.size, 256))
        val pkgSize = 288 + typePool.size + keyPool.size +
            mipmapSpec.size + mipmapType.size + stringSpec.size + stringType.size
        ByteBuffer.wrap(pkgHeader).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0200) // RES_TABLE_PACKAGE_TYPE
            putShort(288)
            putInt(pkgSize)
            putInt(0x7f) // app package id
            position(268)
            putInt(288) // typeStrings offset
            putInt(2)   // lastPublicType
            putInt(288 + typePool.size) // keyStrings offset
            putInt(2)   // lastPublicKey
        }

        val totalSize = 12 + globalPool.size + pkgSize
        val tableHeader = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0002) // RES_TABLE_TYPE
            putShort(12)
            putInt(totalSize)
            putInt(1) // packageCount
        }.array()

        return ByteArrayOutputStream(totalSize).apply {
            write(tableHeader)
            write(globalPool)
            write(pkgHeader)
            write(typePool)
            write(keyPool)
            write(mipmapSpec)
            write(mipmapType)
            write(stringSpec)
            write(stringType)
        }.toByteArray()
    }

    private fun buildSingleEntryTypeSpec(typeId: Int): ByteArray {
        return ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0202) // RES_TABLE_TYPE_SPEC_TYPE
            putShort(16)
            putInt(20)
            put(typeId.toByte())
            put(0)
            putShort(0)
            putInt(1) // entryCount
            putInt(0) // config flags for entry 0
        }.array()
    }

    private fun buildSingleStringEntryType(typeId: Int, keyIdx: Int, globalStringIdx: Int): ByteArray {
        val headerSize = 84 // 20 bytes ResTable_type header + 64 bytes default ResTable_config
        val entriesStart = headerSize + 4
        val entrySize = 16 // 8 bytes ResTable_entry + 8 bytes Res_value
        val chunkSize = entriesStart + entrySize
        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0201) // RES_TABLE_TYPE_TYPE
            putShort(headerSize.toShort())
            putInt(chunkSize)
            put(typeId.toByte())
            put(0)
            putShort(0)
            putInt(1) // entryCount
            putInt(entriesStart)
            putInt(64) // ResTable_config.size = 64 (default config; remaining 60 bytes zeroed)
            position(headerSize)
            putInt(0) // entry offset 0
            // ResTable_entry
            putShort(8) // size
            putShort(0) // flags (simple value)
            putInt(keyIdx) // key string index
            // Res_value
            putShort(8) // size
            put(0) // res0
            put(TYPE_STRING.toByte())
            putInt(globalStringIdx)
        }.array()
    }

    private fun parseConfigChangesFlags(raw: String): Int? {
        val tokens = raw.split('|').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        var mask = 0
        for (tok in tokens) {
            mask = mask or when (tok) {
                "mcc" -> 0x0001
                "mnc" -> 0x0002
                "locale" -> 0x0004
                "touchscreen" -> 0x0008
                "keyboard" -> 0x0010
                "keyboardhidden" -> 0x0020
                "navigation" -> 0x0040
                "orientation" -> 0x0080
                "screenlayout" -> 0x0100
                "uimode" -> 0x0200
                "screensize" -> 0x0400
                "smallestscreensize" -> 0x0800
                "density" -> 0x1000
                "layoutdirection" -> 0x2000
                "fontscale" -> 0x40000000
                else -> return null
            }
        }
        return mask
    }

    fun lintResourcesInDirectory(projectDir: File): List<String> {
        val issues = mutableListOf<String>()
        val nameRegex = Regex("^[a-z0-9_]+$")
        projectDir.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(projectDir).path.replace(File.separatorChar, '/')
            if (rel.contains(".tkstudio_git/") ||
                rel.startsWith("builds/") ||
                rel.contains("/build/") ||
                rel.startsWith("build/") ||
                rel.contains("/.gradle/") ||
                rel.startsWith(".gradle/")
            ) {
                return@forEach
            }
            if (rel.contains("/res/") || rel.startsWith("res/")) {
                val base = f.nameWithoutExtension.removeSuffix(".9")
                if (!f.extension.equals("xml", true) && !nameRegex.matches(base)) {
                    issues.add("Invalid resource name '$rel' (AAPT2 requires lowercase [a-z0-9_])")
                }
            }
        }
        return issues
    }

    private fun encodeNamespaceChunk(type: Int, prefixIdx: Int, uriIdx: Int, line: Int): ByteArray {
        return ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(type.toShort())
            putShort(16)
            putInt(24)
            putInt(line)
            putInt(-1)
            putInt(prefixIdx)
            putInt(uriIdx)
        }.array()
    }

    private fun encodeUtf16StringPool(strings: List<String>): ByteArray {
        val entriesBaos = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        strings.forEachIndexed { idx, s ->
            offsets[idx] = entriesBaos.size()
            val chars = s.toCharArray()
            val len = chars.size
            val bb = ByteBuffer.allocate(2 + len * 2 + 2).order(ByteOrder.LITTLE_ENDIAN)
            bb.putShort(len.toShort())
            chars.forEach { bb.putShort(it.code.toShort()) }
            bb.putShort(0) // NUL terminator
            entriesBaos.write(bb.array())
        }
        while (entriesBaos.size() % 4 != 0) entriesBaos.write(0)
        val rawStrings = entriesBaos.toByteArray()
        val headerSize = 28
        val stringsStart = headerSize + strings.size * 4
        val chunkSize = stringsStart + rawStrings.size
        val bb = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(CHUNK_STRING_POOL.toShort())
        bb.putShort(headerSize.toShort())
        bb.putInt(chunkSize)
        bb.putInt(strings.size)
        bb.putInt(0) // styleCount
        bb.putInt(0) // UTF-16 flags
        bb.putInt(stringsStart)
        bb.putInt(0) // stylesStart
        offsets.forEach { bb.putInt(it) }
        bb.put(rawStrings)
        return bb.array()
    }

    private fun decodeStringPool(bytes: ByteArray, chunkOffset: Int): List<String> {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val stringCount = buf.getInt(chunkOffset + 8).coerceAtMost(8192)
        val flags = buf.getInt(chunkOffset + 16)
        val isUtf8 = (flags and 0x100) != 0
        val stringsStart = chunkOffset + buf.getInt(chunkOffset + 20)
        val offsetsStart = chunkOffset + 28
        val out = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            if (offsetsStart + i * 4 + 4 > bytes.size) break
            val off = stringsStart + buf.getInt(offsetsStart + i * 4)
            if (off < 0 || off >= bytes.size - 2) {
                out.add("")
                continue
            }
            val s = if (isUtf8) {
                var pos = off
                val u16 = bytes[pos].toInt() and 0xFF
                pos += if ((u16 and 0x80) != 0) 2 else 1
                if (pos >= bytes.size) "" else {
                    val u8 = bytes[pos].toInt() and 0xFF
                    val len = if ((u8 and 0x80) != 0 && pos + 1 < bytes.size) {
                        val b2 = bytes[pos + 1].toInt() and 0xFF
                        pos += 2
                        ((u8 and 0x7F) shl 8) or b2
                    } else {
                        pos += 1
                        u8
                    }
                    if (pos + len <= bytes.size) String(bytes, pos, len, StandardCharsets.UTF_8) else ""
                }
            } else {
                val len = buf.getShort(off).toInt() and 0xFFFF
                val start = off + 2
                if (start + len * 2 <= bytes.size) String(bytes, start, len * 2, StandardCharsets.UTF_16LE) else ""
            }
            out.add(s)
        }
        return out
    }
}
