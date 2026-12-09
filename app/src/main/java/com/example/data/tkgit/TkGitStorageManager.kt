package com.example.data.tkgit

import android.content.Context
import java.io.File

/**
 * Manages the isolated TK_Git/ directory hierarchy inside app-private filesDir,
 * ensuring canonical path confinement, isolated project builds, backups before edits,
 * and safe temporary cleanup without broad storage permissions.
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
                it.isFile && (it.extension.equals("apk", ignoreCase = true) ||
                    it.extension.equals("aab", ignoreCase = true))
            }
            .sortedByDescending { it.lastModified() }
            .toList()
    }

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
        val ext = apkFile.extension.lowercase().takeIf { it == "apk" || it == "aab" } ?: "apk"
        val clean = sanitizeSegment(newBaseName.removeSuffix(".apk").removeSuffix(".aab"))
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
