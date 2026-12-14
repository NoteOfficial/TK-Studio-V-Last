package com.example.data.tkgit

import android.content.Context
import com.example.model.ProjectMetadata
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Manages the isolated TK_Git/ directory hierarchy inside app-private filesDir,
 * ensuring canonical path confinement, isolated project builds, backups before edits,
 * DEX/Source ZIP bundling, and safe temporary cleanup without broad storage permissions.
 */
class TkGitStorageManager(private val context: Context) {

    val tkGitRoot: File get() = File(context.filesDir, "tkstudio/TK_Git").apply { mkdirs() }
    val projectsDir: File get() = File(tkGitRoot, "Projects").apply { mkdirs() }
    val toolchainsDir: File get() = File(tkGitRoot, "Toolchains").apply { mkdirs() }
    val gradleDir: File get() = File(tkGitRoot, "Gradle").apply { mkdirs() }
    val androidSdkDir: File get() = File(tkGitRoot, "AndroidSDK").apply { mkdirs() }
    val dependenciesDir: File get() = File(tkGitRoot, "Dependencies").apply { mkdirs() }
    val keystoresDir: File get() = File(tkGitRoot, "Keystores").apply { mkdirs() }
    val buildsDir: File get() = File(tkGitRoot, "Builds").apply { mkdirs() }
    val logsDir: File get() = File(tkGitRoot, "Logs").apply { mkdirs() }
    val reportsDir: File get() = File(tkGitRoot, "Reports").apply { mkdirs() }
    val backupsDir: File get() = File(tkGitRoot, "Backups").apply { mkdirs() }
    val temporaryDir: File get() = File(tkGitRoot, "Temporary").apply { mkdirs() }

    private val excludedZipDirs = setOf(
        ".git", ".tkstudio_git", ".tkstudio_repair_backups", ".gradle",
        "build", "builds", "node_modules", ".next", ".cxx"
    )

    fun ensureHierarchyInitialized() {
        listOf(
            tkGitRoot,
            projectsDir,
            toolchainsDir,
            gradleDir,
            androidSdkDir,
            dependenciesDir,
            keystoresDir,
            buildsDir,
            logsDir,
            reportsDir,
            backupsDir,
            temporaryDir
        ).forEach { it.mkdirs() }
    }

    fun isolatedProjectBuildDir(projectId: String): File =
        File(buildsDir, sanitizeSegment(projectId)).apply { mkdirs() }

    fun listBuiltApks(): List<File> {
        ensureHierarchyInitialized()
        return buildsDir.walkTopDown()
            .filter {
                it.isFile && (
                    it.extension.equals("apk", ignoreCase = true) ||
                        it.extension.equals("aab", ignoreCase = true) ||
                        it.extension.equals("zip", ignoreCase = true)
                    )
            }
            .sortedByDescending { it.lastModified() }
            .toList()
    }

    fun exportDexInspectBundleZip(
        artifactFile: File,
        projectId: String,
        verification: TkGitApkVerificationResult? = null
    ): Result<File> = runCatching {
        ensureHierarchyInitialized()
        require(artifactFile.exists() && artifactFile.isFile) { "Built package not found: ${artifactFile.name}" }
        val outDir = isolatedProjectBuildDir(projectId)
        val outFile = File(outDir, "${sanitizeSegment(artifactFile.nameWithoutExtension)}_dex_bundle.zip")
        val checksums = StringBuilder()
        var dexCount = 0

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zos ->
            ZipInputStream(FileInputStream(artifactFile)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    val keep = !entry.isDirectory && (
                        name.endsWith(".dex", true) ||
                            name == "AndroidManifest.xml" ||
                            name == "base/manifest/AndroidManifest.xml" ||
                            name == "resources.arsc" ||
                            name == "resources.pb" ||
                            name == "BundleConfig.pb" ||
                            name.startsWith("META-INF/")
                        )
                    if (keep) {
                        val bytes = zis.readBytes()
                        if (name.endsWith(".dex", true)) dexCount++
                        val sha = sha256Hex(bytes)
                        checksums.appendLine("$sha  $name (${bytes.size} bytes)")
                        zos.putNextEntry(ZipEntry(name.substringAfterLast('/').ifBlank { name }.let {
                            if (name.startsWith("META-INF/")) name else name
                        }))
                        zos.write(bytes)
                        zos.closeEntry()
                    }
                    entry = zis.nextEntry
                }
            }
            val manifestNote = buildString {
                appendLine("=== TK GIT .DEX & MANIFEST VERIFICATION PACK ===")
                appendLine("Source Artifact: ${artifactFile.name}")
                appendLine("DEX Bytecode Files: $dexCount")
                if (verification != null) {
                    appendLine("Package: ${verification.packageName} v${verification.versionName} (${verification.versionCode})")
                    appendLine("Signed: ${verification.signingVerified} (${verification.signingSchemes.joinToString("+")})")
                    appendLine("ZipAligned: ${verification.isZipAligned}")
                    appendLine("Artifact SHA-256: ${verification.apkSha256}")
                }
                appendLine()
                appendLine("--- Entry SHA-256 Checksums ---")
                append(checksums.toString())
            }.toByteArray(Charsets.UTF_8)

            zos.putNextEntry(ZipEntry("DEX_VERIFY_REPORT.txt"))
            zos.write(manifestNote)
            zos.closeEntry()
        }
        verifyZipArchive(outFile)
        outFile
    }

    fun exportCleanSourceZip(project: ProjectMetadata): Result<File> = runCatching {
        ensureHierarchyInitialized()
        val srcDir = File(project.directoryPath)
        require(srcDir.exists() && srcDir.isDirectory) { "Workspace missing: ${project.name}" }
        val outDir = isolatedProjectBuildDir(project.id)
        val outFile = File(outDir, "${sanitizeSegment(project.name)}_source_${System.currentTimeMillis() % 100000}.zip")
        var count = 0
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zos ->
            srcDir.walkTopDown()
                .onEnter { dir -> dir.name !in excludedZipDirs }
                .filter { it.isFile }
                .forEach { file ->
                    val rel = file.relativeTo(srcDir).path.replace(File.separatorChar, '/')
                    zos.putNextEntry(ZipEntry(rel))
                    FileInputStream(file).use { it.copyTo(zos) }
                    zos.closeEntry()
                    count++
                }
        }
        require(count > 0) { "No source files found to archive." }
        verifyZipArchive(outFile)
        outFile
    }

    private fun verifyZipArchive(zipFile: File) {
        var entries = 0
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            while (zis.nextEntry != null) {
                entries++
                zis.closeEntry()
            }
        }
        require(entries > 0) { "Exported ZIP archive is empty." }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun backupProjectBeforeEdit(projectDir: File, reasonTag: String): File {
        ensureHierarchyInitialized()
        val cleanTag = sanitizeSegment(reasonTag)
        val snapDir = File(backupsDir, "${projectDir.name}_${cleanTag}_${System.currentTimeMillis()}").apply { mkdirs() }
        projectDir.copyRecursively(snapDir, overwrite = true)
        return snapDir
    }

    fun cleanTemporaryWorkspace(): Long {
        val temp = temporaryDir
        val freed = temp.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        temp.deleteRecursively()
        temp.mkdirs()
        return freed
    }

    fun renameBuiltOutput(apkFile: File, newBaseName: String): Result<File> = runCatching {
        val ext = apkFile.extension.lowercase().takeIf { it == "apk" || it == "aab" || it == "zip" } ?: "apk"
        val clean = sanitizeSegment(
            newBaseName.removeSuffix(".apk").removeSuffix(".aab").removeSuffix(".zip")
        )
        val canonicalBuilds = buildsDir.canonicalPath
        require(apkFile.exists() && apkFile.canonicalPath.startsWith(canonicalBuilds + File.separator)) {
            "Output file is outside managed TK_Git/Builds directory."
        }
        val target = File(apkFile.parentFile ?: buildsDir, "$clean.$ext")
        require(!target.exists()) { "A file named '${target.name}' already exists." }
        check(apkFile.renameTo(target)) { "Could not rename '${apkFile.name}'." }
        target
    }

    fun deleteBuiltOutput(apkFile: File): Boolean {
        val canonicalBuilds = buildsDir.canonicalPath
        val targetCanon = runCatching { apkFile.canonicalPath }.getOrNull() ?: return false
        if (!targetCanon.startsWith(canonicalBuilds + File.separator)) return false
        return apkFile.delete()
    }

    fun computeTotalStorageBytes(): Long {
        return tkGitRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun sanitizeSegment(raw: String): String {
        val clean = raw.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
        return clean.ifBlank { "item_${System.currentTimeMillis()}" }
    }
}
