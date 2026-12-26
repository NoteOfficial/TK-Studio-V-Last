package com.example.buildsystem.core

import com.example.data.WorkspaceSecurityCore
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Shared security, redaction, path confinement, and hashing utilities for all 20 Build System engines.
 */
object BuildSystemSecurity {
    const val MAX_ZIP_ENTRIES = 10_000
    const val MAX_EXTRACTED_BYTES = 512L * 1024L * 1024L

    private val secretPatterns = listOf(
        "GitHub Token" to Regex("""(ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})"""),
        "Cloud API Key" to Regex("""AIza[0-9A-Za-z\-_]{25,}"""),
        "Private Key Block" to Regex("""-----BEGIN (RSA |EC |DSA |OPENSSH |)PRIVATE KEY-----"""),
        "AWS Access Key" to Regex("""AKIA[0-9A-Z]{16}"""),
        "Hardcoded Password Assignment" to Regex("""(?i)(storePassword|keyPassword|password|secret|api_?key)\s*[:=]\s*["'][^"'\s]{8,}["']""")
    )

    fun sha256Bytes(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256String(text: String): String =
        sha256Bytes(text.toByteArray(Charsets.UTF_8))

    fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65536)
        FileInputStream(file).use { fis ->
            var r = fis.read(buf)
            while (r != -1) {
                md.update(buf, 0, r)
                r = fis.read(buf)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun isSafeArchiveEntry(rawEntryName: String): Boolean {
        if (rawEntryName.isBlank()) return false
        if (rawEntryName.contains('\\')) return false
        return WorkspaceSecurityCore.isSafeZipPath(rawEntryName)
    }

    fun resolveConfinedFile(root: File, relativePath: String): File {
        if (!isSafeArchiveEntry(relativePath)) {
            throw SecurityException("Blocked unsafe relative path: $relativePath")
        }
        val canonicalRoot = root.canonicalPath
        val target = File(root, relativePath)
        val canonicalTarget = target.canonicalPath
        if (canonicalTarget != canonicalRoot && !canonicalTarget.startsWith(canonicalRoot + File.separator)) {
            throw SecurityException("Path escapes workspace boundary: $relativePath")
        }
        return target
    }

    fun redactSecrets(raw: String): String {
        var out = raw
        secretPatterns.forEach { (label, regex) ->
            out = regex.replace(out) { "[REDACTED:$label]" }
        }
        return out
    }

    fun scanTextForSecrets(relativePath: String, content: String): List<SecurityFinding> {
        val hits = mutableListOf<SecurityFinding>()
        content.lineSequence().forEachIndexed { idx, line ->
            secretPatterns.forEach { (label, regex) ->
                if (regex.containsMatchIn(line)) {
                    val lower = line.lowercase()
                    // Ignore obvious placeholder/example assignments
                    if (label == "Hardcoded Password Assignment" &&
                        (lower.contains("system.getenv") || lower.contains("buildconfig") || lower.contains("example") || lower.contains("placeholder"))
                    ) {
                        return@forEach
                    }
                    hits += SecurityFinding(
                        severity = if (label == "Private Key Block" || label == "GitHub Token") "CRITICAL" else "HIGH",
                        category = "SECRET_DETECTED",
                        filePath = relativePath,
                        line = idx + 1,
                        message = "Potential $label detected in project source."
                    )
                }
            }
        }
        return hits
    }
}
