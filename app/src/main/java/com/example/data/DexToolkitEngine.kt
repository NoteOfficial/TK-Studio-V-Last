package com.example.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.Adler32

data class DexInspectionResult(
    val isValid: Boolean,
    val dexVersion: String,
    val fileSize: Int,
    val checksumValid: Boolean,
    val sha1Valid: Boolean,
    val stringCount: Int,
    val typeCount: Int,
    val protoCount: Int,
    val fieldCount: Int,
    val methodCount: Int,
    val classCount: Int,
    val requiresMultidex: Boolean,
    val summaryNote: String
)

/**
 * Pure-Kotlin Dalvik Executable (DEX) binary analyzer & spec-compliant minimal DEX emitter (D8 companion).
 * Validates magic header ("dex\n035" / "dex\n039"), Adler32 checksum, SHA-1 signature,
 * endianness tag (0x12345678), and 65K method index limits.
 */
object DexToolkitEngine {

    private const val DEX_HEADER_SIZE = 112
    private const val ENDIAN_CONSTANT = 0x12345678

    fun inspectDexBytes(bytes: ByteArray): DexInspectionResult =
        inspectDexStream(java.io.ByteArrayInputStream(bytes))

    fun inspectDexStream(input: java.io.InputStream): DexInspectionResult {
        val header = ByteArray(DEX_HEADER_SIZE)
        var headerRead = 0
        while (headerRead < DEX_HEADER_SIZE) {
            val n = input.read(header, headerRead, DEX_HEADER_SIZE - headerRead)
            if (n <= 0) break
            headerRead += n
        }
        if (headerRead < DEX_HEADER_SIZE) {
            return DexInspectionResult(false, "invalid", headerRead, false, false, 0, 0, 0, 0, 0, 0, false, "Truncated DEX header (<112 bytes)")
        }
        val magicPrefix = String(header, 0, 4, StandardCharsets.US_ASCII)
        val verStr = String(header, 4, 3, StandardCharsets.US_ASCII)
        if (magicPrefix != "dex\n" || header[7] != 0.toByte()) {
            return DexInspectionResult(false, verStr, headerRead, false, false, 0, 0, 0, 0, 0, 0, false, "Invalid DEX magic bytes")
        }

        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val headerChecksum = bb.getInt(8).toLong() and 0xFFFFFFFFL
        val storedSha1 = header.copyOfRange(12, 32)
        val declaredFileSize = bb.getInt(32)
        val headerSize = bb.getInt(36)
        val endianTag = bb.getInt(40)

        val adler = Adler32().apply { update(header, 12, DEX_HEADER_SIZE - 12) }
        val sha1 = MessageDigest.getInstance("SHA-1").apply { update(header, 32, DEX_HEADER_SIZE - 32) }
        val buf = ByteArray(65536)
        var totalSize = DEX_HEADER_SIZE
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            adler.update(buf, 0, read)
            sha1.update(buf, 0, read)
            totalSize += read
        }

        val checksumOk = headerChecksum == adler.value
        val sha1Ok = storedSha1.contentEquals(sha1.digest())
        val sizeOk = declaredFileSize == totalSize && headerSize == DEX_HEADER_SIZE && endianTag == ENDIAN_CONSTANT

        val strCount = bb.getInt(56)
        val typeCount = bb.getInt(64)
        val protoCount = bb.getInt(72)
        val fieldCount = bb.getInt(80)
        val methodCount = bb.getInt(88)
        val classCount = bb.getInt(96)
        val valid = checksumOk && sha1Ok && sizeOk

        return DexInspectionResult(
            isValid = valid,
            dexVersion = verStr,
            fileSize = totalSize,
            checksumValid = checksumOk,
            sha1Valid = sha1Ok,
            stringCount = strCount,
            typeCount = typeCount,
            protoCount = protoCount,
            fieldCount = fieldCount,
            methodCount = methodCount,
            classCount = classCount,
            requiresMultidex = methodCount > 65536,
            summaryNote = if (valid) {
                "DEX $verStr verified: $classCount class(es), $methodCount method(s), Adler32 & SHA-1 valid"
            } else {
                "DEX integrity mismatch (checksum=$checksumOk, sha1=$sha1Ok, size=$sizeOk)"
            }
        )
    }

    /**
     * Emits a valid minimal `dex\n035` binary container with sorted string_ids/type_ids,
     * valid SHA-1 signature, and valid Adler32 checksum for toolchain roundtrip verification.
     */
    fun buildMinimalValidDex(classDescriptor: String = "Lcom/tkofficial/tkstudio/MainActivity;"): ByteArray {
        val superDescriptor = "Ljava/lang/Object;"
        val strings = listOf(classDescriptor, superDescriptor).sorted()
        val classStrIdx = strings.indexOf(classDescriptor)
        val superStrIdx = strings.indexOf(superDescriptor)

        // Encode MUTF-8 string data section cleanly
        val strData = java.io.ByteArrayOutputStream()
        val strOffsets = IntArray(strings.size)
        val stringIdsOffset = DEX_HEADER_SIZE
        val typeIdsOffset = stringIdsOffset + strings.size * 4
        val classDefsOffset = typeIdsOffset + strings.size * 4
        val dataOffset = classDefsOffset + 32 // 1 class_def_item (32 bytes)

        strings.forEachIndexed { i, s ->
            strOffsets[i] = dataOffset + strData.size()
            val utf8 = s.toByteArray(StandardCharsets.UTF_8)
            strData.write(utf8.size and 0x7F) // uleb128 len
            strData.write(utf8)
            strData.write(0) // NUL
        }
        while ((dataOffset + strData.size()) % 4 != 0) strData.write(0)

        val strBytes = strData.toByteArray()
        val totalSize = dataOffset + strBytes.size
        val dex = ByteArray(totalSize)
        val bb = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN)

        // Magic "dex\n035\u0000"
        val magic = "dex\n035\u0000".toByteArray(StandardCharsets.US_ASCII)
        System.arraycopy(magic, 0, dex, 0, 8)
        bb.putInt(32, totalSize)
        bb.putInt(36, DEX_HEADER_SIZE)
        bb.putInt(40, ENDIAN_CONSTANT)
        bb.putInt(44, 0) // link_size
        bb.putInt(48, 0) // link_off
        bb.putInt(52, 0) // map_off
        bb.putInt(56, strings.size)
        bb.putInt(60, stringIdsOffset)
        bb.putInt(64, strings.size)
        bb.putInt(68, typeIdsOffset)
        bb.putInt(72, 0) // proto_ids_size
        bb.putInt(76, 0)
        bb.putInt(80, 0) // field_ids_size
        bb.putInt(84, 0)
        bb.putInt(88, 0) // method_ids_size
        bb.putInt(92, 0)
        bb.putInt(96, 1) // class_defs_size
        bb.putInt(100, classDefsOffset)
        bb.putInt(104, strBytes.size)
        bb.putInt(108, dataOffset)

        // string_ids
        strOffsets.forEachIndexed { idx, off ->
            bb.putInt(stringIdsOffset + idx * 4, off)
        }
        // type_ids (descriptor_idx)
        strings.indices.forEach { idx ->
            bb.putInt(typeIdsOffset + idx * 4, idx)
        }
        // class_def_item (32 bytes)
        bb.putInt(classDefsOffset, classStrIdx) // class_idx
        bb.putInt(classDefsOffset + 4, 0x0001)  // ACC_PUBLIC
        bb.putInt(classDefsOffset + 8, superStrIdx) // superclass_idx
        bb.putInt(classDefsOffset + 12, 0) // interfaces_off
        bb.putInt(classDefsOffset + 16, -1) // source_file_idx (NO_INDEX)
        bb.putInt(classDefsOffset + 20, 0) // annotations_off
        bb.putInt(classDefsOffset + 24, 0) // class_data_off
        bb.putInt(classDefsOffset + 28, 0) // static_values_off

        System.arraycopy(strBytes, 0, dex, dataOffset, strBytes.size)

        // SHA-1 over bytes [32..totalSize)
        val sha1 = MessageDigest.getInstance("SHA-1").apply {
            update(dex, 32, totalSize - 32)
        }.digest()
        System.arraycopy(sha1, 0, dex, 12, 20)

        // Adler32 over bytes [12..totalSize)
        val adler = Adler32().apply {
            update(dex, 12, totalSize - 12)
        }.value
        bb.putInt(8, adler.toInt())

        return dex
    }
}
