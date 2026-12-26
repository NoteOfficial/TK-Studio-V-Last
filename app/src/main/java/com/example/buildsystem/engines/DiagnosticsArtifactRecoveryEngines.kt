package com.example.buildsystem.engines

import com.example.buildsystem.core.BuildDiagnosticLine
import com.example.buildsystem.core.BuildSystemSecurity
import com.example.buildsystem.core.RecoveryEntry
import com.example.buildsystem.core.StoredArtifactInfo
import java.io.File
import java.util.UUID

/**
 * Engine 18: Structured log collector, secret redactor, and file:line diagnostic parser.
 */
class LogDiagnosticsEngine {
    private val fileLineRegex = Regex("""([A-Za-z0-9_./\\-]+\.(?:kt|java|xml|gradle|kts|c|cpp|h|js|ts|tsx|json|py)):(\d+)(?::(\d+))?:\s*(error|warning|warn|e|w)?[:\s]*(.*)""", RegexOption.IGNORE_CASE)

    fun parseCompilerOutput(rawText: String, defaultCategory: String = "COMPILER"): List<BuildDiagnosticLine> {
        val out = mutableListOf<BuildDiagnosticLine>()
        rawText.lineSequence().forEach { rawLine ->
            val line = BuildSystemSecurity.redactSecrets(rawLine.trim())
            if (line.isBlank()) return@forEach
            val match = fileLineRegex.find(line)
            if (match != null) {
                val lvlRaw = match.groupValues[4].lowercase()
                val level = when {
                    lvlRaw == "error" || lvlRaw == "e" || line.contains("error:", ignoreCase = true) -> "ERROR"
                    lvlRaw.startsWith("w") || line.contains("warn", ignoreCase = true) -> "WARN"
                    else -> "INFO"
                }
                out += BuildDiagnosticLine(
                    level = level,
                    category = defaultCategory,
                    message = match.groupValues[5].ifBlank { line },
                    filePath = match.groupValues[1],
                    lineNumber = match.groupValues[2].toIntOrNull()
                )
            } else {
                val level = when {
                    line.contains("FAILURE:", true) || line.contains("Exception", true) || line.contains("ERROR", true) -> "ERROR"
                    line.contains("WARN", true) -> "WARN"
                    else -> "INFO"
                }
                out += BuildDiagnosticLine(level = level, category = defaultCategory, message = line)
            }
        }
        return out
    }

    fun formatExportReport(jobId: String, lines: List<BuildDiagnosticLine>, exitCode: Int): String = buildString {
        appendLine("TK Studio Build Diagnostics Report")
        appendLine("Job ID: $jobId")
        appendLine("Exit Code: $exitCode")
        appendLine("Entries: ${lines.size}")
        appendLine("------------------------------------------------------------")
        lines.forEach { d ->
            val loc = if (d.filePath != null) " [${d.filePath}${d.lineNumber?.let { ":$it" } ?: ""}]" else ""
            appendLine("[${d.level}] [${d.category}]$loc ${BuildSystemSecurity.redactSecrets(d.message)}")
        }
    }
}

/**
 * Engine 19: Manages real build output artifacts under filesDir/tkstudio/builds/ (FileProvider-exposed).
 */
class ArtifactEngine(private val buildsRootDir: File) {

    fun registerArtifact(
        jobId: String,
        projectId: String,
        projectName: String,
        file: File,
        kind: String,
        signatureVerified: Boolean,
        versionLabel: String = "0.6.8"
    ): StoredArtifactInfo {
        require(file.exists() && file.isFile) { "Cannot register missing artifact: ${file.absolutePath}" }
        val sha = BuildSystemSecurity.sha256File(file)
        return StoredArtifactInfo(
            id = "art_${UUID.randomUUID().toString().take(8)}",
            jobId = jobId,
            projectId = projectId,
            projectName = projectName,
            kind = kind.uppercase(),
            fileName = file.name,
            filePath = file.absolutePath,
            sizeBytes = file.length(),
            sha256 = sha,
            signatureVerified = signatureVerified,
            versionLabel = versionLabel,
            createdAt = System.currentTimeMillis()
        )
    }

    fun listDiskArtifacts(): List<File> {
        if (!buildsRootDir.exists()) return emptyList()
        val allowed = setOf("apk", "aab", "jar", "aar", "zip", "so")
        return buildsRootDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in allowed && !it.name.startsWith(".") }
            .sortedByDescending { it.lastModified() }
            .toList()
    }

    fun deleteArtifact(filePath: String): Boolean {
        val target = File(filePath)
        val rootCanonical = buildsRootDir.canonicalPath
        val targetCanonical = runCatching { target.canonicalPath }.getOrNull() ?: return false
        if (!targetCanonical.startsWith(rootCanonical + File.separator)) {
            return false // Refuse deleting outside builds root
        }
        return target.exists() && target.delete()
    }
}

/**
 * Engine 20: Crash/interruption recovery engine.
 * Strictly marks interrupted builds as INTERRUPTED (never COMPLETED), cleans orphaned staging dirs,
 * and prepares honest retry actions.
 */
class RecoveryEngine(private val buildsRootDir: File) {

    fun detectAndCleanupOrphanedStaging(): Long {
        if (!buildsRootDir.exists()) return 0L
        var freed = 0L
        buildsRootDir.listFiles()?.forEach { child ->
            if (child.isDirectory && (child.name.startsWith("_staging_") || child.name.startsWith("build_tmp_"))) {
                freed += child.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                child.deleteRecursively()
            }
        }
        return freed
    }

    fun createInterruptedEntry(
        jobId: String,
        projectId: String,
        projectName: String,
        previousStatus: String,
        tempBytesCleaned: Long
    ): RecoveryEntry {
        return RecoveryEntry(
            id = "rec_${UUID.randomUUID().toString().take(8)}",
            jobId = jobId,
            projectId = projectId,
            projectName = projectName,
            previousStatus = previousStatus,
            recoveryStatus = "NEEDS_REVIEW",
            reason = "Previous build stopped while '$previousStatus' (app restarted or process killed). Marked INTERRUPTED — never faked as COMPLETED.",
            tempBytesCleaned = tempBytesCleaned,
            detectedAt = System.currentTimeMillis()
        )
    }
}
