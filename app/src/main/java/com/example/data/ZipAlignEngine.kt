package com.example.data

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ZipAlignReport(
    val totalEntries: Int,
    val storedEntries: Int,
    val unalignedEntries: List<String>,
    val isFullyAligned: Boolean
)

/**
 * Pure-Kotlin 4-byte / 4096-byte page ZIP alignment engine (zipalign equivalent).
 * Uses constant-memory 64KB streaming I/O so large 300MB-500MB+ APKs never throw OutOfMemoryError.
 */
object ZipAlignEngine {

    private const val LFH_FIXED_SIZE = 30L
    private const val STREAM_BUFFER_SIZE = 65536

    fun alignZipOrApk(
        inputFile: File,
        outputFile: File,
        defaultAlignment: Int = 4,
        pageAlignSoLibs: Boolean = true
    ): Result<ZipAlignReport> = runCatching {
        require(inputFile.exists() && inputFile.isFile) { "Input archive missing: ${inputFile.absolutePath}" }
        require(defaultAlignment >= 1) { "Alignment must be >= 1" }

        val tempOut = if (inputFile.canonicalPath == outputFile.canonicalPath) {
            File(outputFile.parentFile, "${outputFile.name}.align.tmp")
        } else {
            outputFile
        }
        tempOut.parentFile?.mkdirs()

        val copyBuf = ByteArray(STREAM_BUFFER_SIZE)
        ZipFile(inputFile).use { zip ->
            val countingBos = object : java.io.FilterOutputStream(BufferedOutputStream(FileOutputStream(tempOut), STREAM_BUFFER_SIZE)) {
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
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val srcEntry = en.nextElement()
                    if (srcEntry.isDirectory) continue
                    if (srcEntry.name.contains("..") || srcEntry.name.startsWith("/") || srcEntry.name.startsWith("\\")) {
                        continue
                    }

                    val nameBytesLen = srcEntry.name.toByteArray(StandardCharsets.UTF_8).size
                    val isSo = srcEntry.name.endsWith(".so", ignoreCase = true)
                    val isUncompressed = srcEntry.method == ZipEntry.STORED ||
                        srcEntry.name.equals("resources.arsc", ignoreCase = true)

                    val outEntry = ZipEntry(srcEntry.name)
                    if (srcEntry.time > 0L) outEntry.time = srcEntry.time

                    if (isUncompressed) {
                        var entrySize = if (srcEntry.method == ZipEntry.STORED) srcEntry.size else -1L
                        var entryCrc = if (srcEntry.method == ZipEntry.STORED) srcEntry.crc else -1L
                        if (entrySize < 0L || entryCrc < 0L) {
                            val crcCalc = CRC32()
                            var total = 0L
                            zip.getInputStream(srcEntry).use { input ->
                                while (true) {
                                    val n = input.read(copyBuf)
                                    if (n == -1) break
                                    crcCalc.update(copyBuf, 0, n)
                                    total += n
                                }
                            }
                            entrySize = total
                            entryCrc = crcCalc.value
                        }

                        zos.flush()
                        val align = if (pageAlignSoLibs && isSo) 4096 else defaultAlignment
                        val currentOffset = countingBos.bytesWritten
                        val baseDataOffset = currentOffset + LFH_FIXED_SIZE + nameBytesLen
                        val mod = (baseDataOffset % align).toInt()
                        val padBytes = if (mod == 0) 0 else align - mod

                        outEntry.method = ZipEntry.STORED
                        outEntry.size = entrySize
                        outEntry.compressedSize = entrySize
                        outEntry.crc = entryCrc
                        if (padBytes > 0) {
                            outEntry.extra = ByteArray(padBytes)
                        }
                        zos.putNextEntry(outEntry)
                        zip.getInputStream(srcEntry).use { input ->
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
                        zos.setLevel(defLevelFor(srcEntry.name))
                        zos.putNextEntry(outEntry)
                        zip.getInputStream(srcEntry).use { input ->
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
            }
        }

        if (tempOut.canonicalPath != outputFile.canonicalPath) {
            if (outputFile.exists()) outputFile.delete()
            if (!tempOut.renameTo(outputFile)) {
                tempOut.copyTo(outputFile, overwrite = true)
                tempOut.delete()
            }
        }

        verifyAlignment(outputFile)
    }

    private fun defLevelFor(name: String): Int {
        return when {
            name.endsWith(".arsc", ignoreCase = true) -> 1
            else -> java.util.zip.Deflater.BEST_COMPRESSION
        }
    }

    fun verifyAlignment(file: File): ZipAlignReport {
        val map = ApkToolRepository.inspectZipArchiveAlignment(file)
        var storedCount = 0
        val unaligned = mutableListOf<String>()
        runCatching {
            ZipFile(file).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    if (!ze.isDirectory && ze.method == ZipEntry.STORED) {
                        storedCount++
                        if (map[ze.name] != true) {
                            unaligned.add(ze.name)
                        }
                    }
                }
            }
        }
        return ZipAlignReport(
            totalEntries = map.size,
            storedEntries = storedCount,
            unalignedEntries = unaligned,
            isFullyAligned = unaligned.isEmpty() && map.isNotEmpty()
        )
    }

    /**
     * Reads ZIP End-of-Central-Directory (EOCD) offsets cleanly.
     */
    fun findEocdOffset(bytes: ByteArray): Int {
        val searchMin = maxOf(0, bytes.size - 65557)
        for (i in (bytes.size - 22) downTo searchMin) {
            if (bytes[i] == 0x50.toByte() &&
                bytes[i + 1] == 0x4B.toByte() &&
                bytes[i + 2] == 0x05.toByte() &&
                bytes[i + 3] == 0x06.toByte()
            ) {
                val cLen = (bytes[i + 20].toInt() and 0xFF) or ((bytes[i + 21].toInt() and 0xFF) shl 8)
                if (i + 22 + cLen == bytes.size) return i
            }
        }
        return -1
    }

    fun readEocdCdInfo(bytes: ByteArray, eocdOffset: Int): Pair<Int, Int> {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val cdSize = bb.getInt(eocdOffset + 12)
        val cdOffset = bb.getInt(eocdOffset + 16)
        return cdOffset to cdSize
    }
}
