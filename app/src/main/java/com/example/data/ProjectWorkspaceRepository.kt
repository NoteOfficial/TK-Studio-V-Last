package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.GitCommitRecord
import com.example.model.GitDiffFile
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.WorkspaceNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object WorkspaceSecurityCore {
    const val MAX_ZIP_ENTRIES = 10000
    const val MAX_ZIP_BYTES = 100L * 1024L * 1024L

    fun sanitizeSingleSegmentName(rawName: String): String {
        val clean = rawName.trim()
        if (clean.isEmpty() ||
            clean == "." ||
            clean == ".." ||
            clean.contains('/') ||
            clean.contains('\\') ||
            clean.contains('\u0000')
        ) {
            throw SecurityException("Invalid filename or path segment: '$rawName'")
        }
        return clean
    }

    fun resolveConfinedChild(root: File, relativeParent: String, childName: String): File {
        val safeChild = sanitizeSingleSegmentName(childName)
        val canonicalRoot = root.canonicalPath
        val parent = if (relativeParent.isBlank()) root else File(root, relativeParent)
        val canonicalParent = parent.canonicalPath
        if (canonicalParent != canonicalRoot && !canonicalParent.startsWith(canonicalRoot + File.separator)) {
            throw SecurityException("Invalid parent folder outside workspace.")
        }
        val target = File(parent, safeChild)
        if (!target.canonicalPath.startsWith(canonicalRoot + File.separator)) {
            throw SecurityException("Invalid path outside workspace.")
        }
        return target
    }

    fun isSafeZipPath(rawEntryName: String): Boolean {
        if (rawEntryName.isBlank()) return false
        var normalizedName = rawEntryName.replace('\\', '/')
        while (normalizedName.startsWith("./")) {
            normalizedName = normalizedName.removePrefix("./")
        }
        if (rawEntryName.startsWith("/") ||
            rawEntryName.startsWith("\\") ||
            normalizedName.contains("\u0000") ||
            Regex("^[A-Za-z]:").containsMatchIn(normalizedName) ||
            normalizedName.split('/').any { it == ".." }
        ) {
            return false
        }
        return true
    }

    fun extractZipSafely(
        inputStream: InputStream,
        targetDir: File,
        zipSlipGuard: Boolean = true,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): Int {
        targetDir.mkdirs()
        val canonicalTarget = targetDir.canonicalPath
        var extractedFiles = 0
        var entryCount = 0
        var totalExtractedBytes = 0L
        val buffer = ByteArray(8192)

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw SecurityException("ZIP bomb protection: exceeded max entry limit ($MAX_ZIP_ENTRIES).")
                }
                val rawEntryName = entry.name
                var normalizedName = rawEntryName.replace('\\', '/')
                while (normalizedName.startsWith("./")) {
                    normalizedName = normalizedName.removePrefix("./")
                }
                if (normalizedName.isEmpty() || normalizedName == ".") {
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }
                if (zipSlipGuard && !isSafeZipPath(rawEntryName)) {
                    throw SecurityException("Blocked unsafe ZIP path traversal entry: $rawEntryName")
                }
                val entryName = normalizedName
                val outFile = File(targetDir, entryName)
                if (zipSlipGuard &&
                    outFile.canonicalPath != canonicalTarget &&
                    !outFile.canonicalPath.startsWith(canonicalTarget + File.separator)
                ) {
                    throw SecurityException("Blocked unsafe ZIP path traversal entry: $rawEntryName")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(outFile)).use { bos ->
                        var read = zis.read(buffer)
                        while (read != -1) {
                            totalExtractedBytes += read
                            if (zipSlipGuard && totalExtractedBytes > MAX_ZIP_BYTES) {
                                throw SecurityException("ZIP bomb protection: exceeded 100 MB extraction limit.")
                            }
                            bos.write(buffer, 0, read)
                            read = zis.read(buffer)
                        }
                    }
                    extractedFiles++
                    onProgress(extractedFiles, entryName)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        if (extractedFiles == 0) {
            throw IllegalStateException("ZIP archive contains 0 extractable files.")
        }
        return extractedFiles
    }

    fun renameNodeSafely(root: File, absolutePath: String, newName: String): Boolean {
        val canonicalRoot = root.canonicalPath
        val src = File(absolutePath)
        val canonicalSrc = src.canonicalPath
        if (!canonicalSrc.startsWith(canonicalRoot + File.separator) || !src.exists()) {
            return false
        }
        val cleanName = runCatching { sanitizeSingleSegmentName(newName) }.getOrNull() ?: return false
        val parent = src.parentFile ?: return false
        val dest = File(parent, cleanName)
        if (!dest.canonicalPath.startsWith(parent.canonicalPath + File.separator)) return false
        if (dest.exists()) return false
        return src.renameTo(dest)
    }

    fun deleteNodesSafely(root: File, absolutePaths: List<String>) {
        val canonicalRoot = root.canonicalPath
        absolutePaths.forEach { path ->
            val target = File(path)
            val canonical = runCatching { target.canonicalPath }.getOrNull() ?: return@forEach
            if (canonical.startsWith(canonicalRoot + File.separator)) {
                target.deleteRecursively()
            }
        }
    }

    fun copyOrMoveNodeSafely(root: File, srcAbsolutePath: String, destRelativeDir: String, move: Boolean): Boolean {
        val canonicalRoot = root.canonicalPath
        val src = File(srcAbsolutePath)
        val canonicalSrc = runCatching { src.canonicalPath }.getOrNull() ?: return false
        if (!canonicalSrc.startsWith(canonicalRoot + File.separator) || !src.exists()) return false

        val destParent = if (destRelativeDir.isBlank()) root else File(root, destRelativeDir)
        val canonicalDestParent = runCatching { destParent.canonicalPath }.getOrNull() ?: return false
        if ((canonicalDestParent != canonicalRoot && !canonicalDestParent.startsWith(canonicalRoot + File.separator)) ||
            !destParent.exists() || !destParent.isDirectory
        ) {
            return false
        }
        val dest = File(destParent, src.name)
        val canonicalDest = dest.canonicalPath
        if (canonicalDest == canonicalSrc) return false
        if (canonicalDest.startsWith(canonicalSrc + File.separator)) return false
        if (!canonicalDest.startsWith(canonicalRoot + File.separator)) return false

        val copied = src.copyRecursively(dest, overwrite = true)
        if (copied && move) {
            src.deleteRecursively()
        }
        return copied
    }
}

class ProjectWorkspaceRepository(private val context: Context) {

    val rootStudioDir: File get() = File(context.filesDir, "tkstudio").apply { mkdirs() }
    val projectsDir: File get() = File(rootStudioDir, "projects").apply { mkdirs() }
    private val indexFile: File get() = File(rootStudioDir, "projects_index.json")

    suspend fun loadProjects(): List<ProjectMetadata> = withContext(Dispatchers.IO) {
        val raw = readIndexList()
        raw.mapNotNull { meta ->
            val dir = File(meta.directoryPath)
            if (!dir.exists()) return@mapNotNull null
            val stats = computeDirStats(dir)
            meta.copy(sizeBytes = stats.first, fileCount = stats.second)
        }.sortedByDescending { it.updatedAt }
    }

    suspend fun createProject(
        name: String,
        type: ProjectType,
        packageId: String = ""
    ): ProjectMetadata = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifEmpty { "Untitled Project" }
        val resolvedPkg = packageId.trim().takeIf { it.isNotBlank() } ?: run {
            val slug = cleanName.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }
                .let { if (it.first().isDigit()) "app$it" else it }
            "com.tkofficial.$slug"
        }
        val id = UUID.randomUUID().toString().take(8)
        val safeFolder = cleanName.replace(Regex("[^A-Za-z0-9._-]"), "_") + "_$id"
        val dir = File(projectsDir, safeFolder).apply { mkdirs() }
        val now = System.currentTimeMillis()

        val entryFile = when (type) {
            ProjectType.WEB_APP -> {
                writeWebStarter(dir, cleanName)
                "index.html"
            }
            ProjectType.WEB_TO_APK -> {
                writeWebToApkStarter(dir, cleanName, resolvedPkg)
                "www/index.html"
            }
            ProjectType.ANDROID_KOTLIN -> {
                writeKotlinStarter(dir, cleanName, resolvedPkg)
                "app/src/main/java/MainActivity.kt"
            }
            ProjectType.NEXT_JS -> {
                writeNextJsStarter(dir, cleanName)
                "src/app/page.tsx"
            }
            ProjectType.JAVA_ANDROID -> {
                writeJavaAndroidStarter(dir, cleanName, resolvedPkg)
                "app/src/main/java/MainActivity.java"
            }
            ProjectType.PYTHON -> {
                writePythonStarter(dir, cleanName)
                "main.py"
            }
            ProjectType.BLANK -> {
                File(dir, "README.md").writeText("# $cleanName\nCreated in TK Studio.\n")
                "README.md"
            }
        }

        val stats = computeDirStats(dir)
        val meta = ProjectMetadata(
            id = id,
            name = cleanName,
            directoryPath = dir.absolutePath,
            type = type,
            createdAt = now,
            updatedAt = now,
            sizeBytes = stats.first,
            fileCount = stats.second,
            entryFile = entryFile,
            packageId = resolvedPkg
        )
        val all = readIndexList().toMutableList().apply { add(0, meta) }
        saveIndexList(all)
        meta
    }

    suspend fun importZipProject(
        uri: Uri,
        zipSlipGuard: Boolean = true,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): Result<ProjectMetadata> = withContext(Dispatchers.IO) {
        var dir: File? = null
        try {
            val displayName = (queryDisplayName(uri) ?: "imported_project.zip")
                .substringAfterLast('/')
                .substringAfterLast('\\')
            val baseName = displayName.substringBeforeLast('.').ifBlank { "Imported Project" }
            val id = UUID.randomUUID().toString().take(8)
            val targetDir = File(projectsDir, "${baseName.replace(Regex("[^A-Za-z0-9._-]"), "_")}_$id")
            dir = targetDir

            context.contentResolver.openInputStream(uri)?.use { stream ->
                WorkspaceSecurityCore.extractZipSafely(
                    inputStream = stream,
                    targetDir = targetDir,
                    zipSlipGuard = zipSlipGuard,
                    onProgress = onProgress
                )
            } ?: throw IllegalStateException("Unable to read selected archive URI.")

            unwrapSingleRootDirectory(targetDir)

            val detectedType = detectProjectType(targetDir)
            val entryFile = findPrimaryEntryFile(targetDir, detectedType)
            val detectedPkg = detectPackageId(targetDir, baseName)
            val stats = computeDirStats(targetDir)
            val now = System.currentTimeMillis()
            val meta = ProjectMetadata(
                id = id,
                name = baseName,
                directoryPath = targetDir.absolutePath,
                type = detectedType,
                createdAt = now,
                updatedAt = now,
                sizeBytes = stats.first,
                fileCount = stats.second,
                entryFile = entryFile,
                packageId = detectedPkg
            )
            val all = readIndexList().toMutableList().apply { add(0, meta) }
            saveIndexList(all)
            Result.success(meta)
        } catch (t: Throwable) {
            dir?.deleteRecursively()
            if (t is kotlinx.coroutines.CancellationException) throw t
            Result.failure(t)
        }
    }

    suspend fun allocateProjectDir(name: String): File = withContext(Dispatchers.IO) {
        val clean = name.trim().ifEmpty { "cloned_repo" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val id = UUID.randomUUID().toString().take(8)
        File(projectsDir, "${clean}_$id").apply { mkdirs() }
    }

    suspend fun registerClonedWorkspaceDir(dir: File, name: String): ProjectMetadata = withContext(Dispatchers.IO) {
        val detectedType = detectProjectType(dir)
        val entryFile = findPrimaryEntryFile(dir, detectedType)
        val cleanName = name.trim().ifEmpty { dir.name }
        val detectedPkg = detectPackageId(dir, cleanName)
        val stats = computeDirStats(dir)
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString().take(8)
        val meta = ProjectMetadata(
            id = id,
            name = cleanName,
            directoryPath = dir.absolutePath,
            type = detectedType,
            createdAt = now,
            updatedAt = now,
            sizeBytes = stats.first,
            fileCount = stats.second,
            entryFile = entryFile,
            packageId = detectedPkg
        )
        val all = readIndexList().toMutableList().apply { add(0, meta) }
        saveIndexList(all)
        meta
    }

    suspend fun registerExistingDirectory(
        id: String,
        name: String,
        dir: File,
        type: ProjectType,
        entryFile: String,
        packageId: String
    ): ProjectMetadata = withContext(Dispatchers.IO) {
        val stats = computeDirStats(dir)
        val now = System.currentTimeMillis()
        val meta = ProjectMetadata(
            id = id,
            name = name.trim().ifEmpty { dir.name },
            directoryPath = dir.absolutePath,
            type = type,
            createdAt = now,
            updatedAt = now,
            sizeBytes = stats.first,
            fileCount = stats.second,
            entryFile = entryFile,
            packageId = packageId
        )
        val all = readIndexList().filterNot { it.id == id }.toMutableList().apply { add(0, meta) }
        saveIndexList(all)
        meta
    }

    suspend fun exportProjectZip(project: ProjectMetadata, destUri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val rootDir = File(project.directoryPath)
            var bytesWritten = 0L
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                ZipOutputStream(BufferedOutputStream(out)).use { zos ->
                    rootDir.walkTopDown()
                        .filter { !it.absolutePath.contains("${File.separator}.tkstudio_git") }
                        .forEach { file ->
                            val rel = file.relativeTo(rootDir).path.replace(File.separatorChar, '/')
                            if (rel.isEmpty()) return@forEach
                            if (file.isDirectory) {
                                zos.putNextEntry(ZipEntry("$rel/"))
                                zos.closeEntry()
                            } else {
                                zos.putNextEntry(ZipEntry(rel))
                                FileInputStream(file).use { fis ->
                                    bytesWritten += fis.copyTo(zos)
                                }
                                zos.closeEntry()
                            }
                        }
                }
            } ?: throw IllegalStateException("Cannot open destination URI for writing.")
            bytesWritten
        }
    }

    suspend fun renameProject(projectId: String, newName: String): ProjectMetadata? = withContext(Dispatchers.IO) {
        val clean = newName.trim().ifEmpty { return@withContext null }
        val list = readIndexList().toMutableList()
        val idx = list.indexOfFirst { it.id == projectId }
        if (idx < 0) return@withContext null
        val updated = list[idx].copy(name = clean, updatedAt = System.currentTimeMillis())
        list[idx] = updated
        saveIndexList(list)
        updated
    }

    suspend fun duplicateProject(projectId: String): ProjectMetadata? = withContext(Dispatchers.IO) {
        val list = readIndexList().toMutableList()
        val src = list.firstOrNull { it.id == projectId } ?: return@withContext null
        val srcDir = File(src.directoryPath)
        if (!srcDir.exists()) return@withContext null
        val newId = UUID.randomUUID().toString().take(8)
        val newName = "${src.name} Copy"
        val destDir = File(projectsDir, "${newName.replace(Regex("[^A-Za-z0-9._-]"), "_")}_$newId")
        srcDir.copyRecursively(destDir, overwrite = true)
        val stats = computeDirStats(destDir)
        val copy = src.copy(
            id = newId,
            name = newName,
            directoryPath = destDir.absolutePath,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            sizeBytes = stats.first,
            fileCount = stats.second,
            isFavorite = false
        )
        list.add(0, copy)
        saveIndexList(list)
        copy
    }

    suspend fun toggleFavorite(projectId: String) = withContext(Dispatchers.IO) {
        updateProjectMeta(projectId) { it.copy(isFavorite = !it.isFavorite) }
    }

    suspend fun toggleArchive(projectId: String) = withContext(Dispatchers.IO) {
        updateProjectMeta(projectId) { it.copy(isArchived = !it.isArchived) }
    }

    suspend fun updateBuildStatus(projectId: String, status: String) = withContext(Dispatchers.IO) {
        updateProjectMeta(projectId) { it.copy(lastBuildStatus = status, updatedAt = System.currentTimeMillis()) }
    }

    suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
        val list = readIndexList().toMutableList()
        val target = list.firstOrNull { it.id == projectId }
        if (target != null) {
            File(target.directoryPath).deleteRecursively()
            list.removeAll { it.id == projectId }
            saveIndexList(list)
        }
    }

    suspend fun listDirectory(project: ProjectMetadata, relativeDir: String): List<WorkspaceNode> =
        withContext(Dispatchers.IO) {
            val root = File(project.directoryPath)
            val target = if (relativeDir.isBlank()) root else File(root, relativeDir)
            if (!target.exists() || !target.isDirectory) return@withContext emptyList()
            (target.listFiles() ?: emptyArray())
                .filter { it.name != ".tkstudio_git" }
                .map { f ->
                    val rel = f.relativeTo(root).path.replace(File.separatorChar, '/')
                    WorkspaceNode(
                        name = f.name,
                        relativePath = rel,
                        absolutePath = f.absolutePath,
                        isDirectory = f.isDirectory,
                        sizeBytes = if (f.isDirectory) computeDirStats(f).first else f.length(),
                        lastModified = f.lastModified(),
                        extension = if (f.isDirectory) "" else f.extension.lowercase(),
                        childCount = if (f.isDirectory) (f.listFiles()?.count { it.name != ".tkstudio_git" } ?: 0) else 0
                    )
                }
        }

    suspend fun listAllEditableFiles(project: ProjectMetadata): List<WorkspaceNode> = withContext(Dispatchers.IO) {
        val root = File(project.directoryPath)
        if (!root.exists()) return@withContext emptyList()
        root.walkTopDown()
            .filter { it.isFile && !it.absolutePath.contains("${File.separator}.tkstudio_git") }
            .map { f ->
                val rel = f.relativeTo(root).path.replace(File.separatorChar, '/')
                WorkspaceNode(
                    name = f.name,
                    relativePath = rel,
                    absolutePath = f.absolutePath,
                    isDirectory = false,
                    sizeBytes = f.length(),
                    lastModified = f.lastModified(),
                    extension = f.extension.lowercase()
                )
            }
            .sortedBy { it.relativePath }
            .toList()
    }

    suspend fun createFileOrFolder(
        project: ProjectMetadata,
        relativeParent: String,
        name: String,
        isDirectory: Boolean,
        initialContent: String = ""
    ): Result<WorkspaceNode> = withContext(Dispatchers.IO) {
        runCatching {
            val root = File(project.directoryPath)
            val target = WorkspaceSecurityCore.resolveConfinedChild(root, relativeParent, name)
            if (isDirectory) {
                target.mkdirs()
            } else {
                target.parentFile?.mkdirs()
                target.writeText(initialContent)
            }
            touchProject(project.id)
            val rel = target.relativeTo(root).path.replace(File.separatorChar, '/')
            WorkspaceNode(
                name = target.name,
                relativePath = rel,
                absolutePath = target.absolutePath,
                isDirectory = target.isDirectory,
                sizeBytes = target.length(),
                lastModified = target.lastModified(),
                extension = target.extension.lowercase()
            )
        }
    }

    suspend fun readFileText(absolutePath: String): String = withContext(Dispatchers.IO) {
        val file = File(absolutePath)
        if (!file.exists() || file.isDirectory) "" else file.readText()
    }

    suspend fun writeFileText(projectId: String, absolutePath: String, content: String) = withContext(Dispatchers.IO) {
        val projRoot = resolveProjectRootOrProjectsDir(projectId)
        val file = File(absolutePath)
        if (!file.canonicalPath.startsWith(projRoot.canonicalPath + File.separator)) {
            throw SecurityException("Blocked write outside workspace root.")
        }
        file.parentFile?.mkdirs()
        file.writeText(content)
        touchProject(projectId)
    }

    suspend fun renameNode(projectId: String, absolutePath: String, newName: String): Boolean =
        withContext(Dispatchers.IO) {
            val projRoot = resolveProjectRootOrProjectsDir(projectId)
            val ok = WorkspaceSecurityCore.renameNodeSafely(projRoot, absolutePath, newName)
            if (ok) touchProject(projectId)
            ok
        }

    suspend fun deleteNodes(projectId: String, absolutePaths: List<String>) = withContext(Dispatchers.IO) {
        val projRoot = resolveProjectRootOrProjectsDir(projectId)
        WorkspaceSecurityCore.deleteNodesSafely(projRoot, absolutePaths)
        touchProject(projectId)
    }

    suspend fun copyOrMoveNode(
        project: ProjectMetadata,
        srcAbsolutePath: String,
        destRelativeDir: String,
        move: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val root = File(project.directoryPath)
        val ok = WorkspaceSecurityCore.copyOrMoveNodeSafely(root, srcAbsolutePath, destRelativeDir, move)
        if (ok) touchProject(project.id)
        ok
    }

    suspend fun importDocumentIntoDir(
        project: ProjectMetadata,
        relativeDir: String,
        uri: Uri
    ): Result<WorkspaceNode> = withContext(Dispatchers.IO) {
        runCatching {
            val root = File(project.directoryPath)
            val rawName = (queryDisplayName(uri) ?: "imported_file_${System.currentTimeMillis()}")
                .substringAfterLast('/')
                .substringAfterLast('\\')
            val dest = WorkspaceSecurityCore.resolveConfinedChild(root, relativeDir, rawName)
            dest.parentFile?.mkdirs()
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Cannot read selected file.")
            touchProject(project.id)
            WorkspaceNode(
                name = dest.name,
                relativePath = dest.relativeTo(root).path.replace(File.separatorChar, '/'),
                absolutePath = dest.absolutePath,
                isDirectory = false,
                sizeBytes = dest.length(),
                lastModified = dest.lastModified(),
                extension = dest.extension.lowercase()
            )
        }
    }

    private fun resolveProjectRootOrProjectsDir(projectId: String): File {
        val path = readIndexList().firstOrNull { it.id == projectId }?.directoryPath
        return if (!path.isNullOrBlank()) File(path) else projectsDir
    }

    // Local Git Snapshot / Diff tracking inside project/.tkstudio_git
    suspend fun computeLocalDiff(project: ProjectMetadata): List<GitDiffFile> = withContext(Dispatchers.IO) {
        val root = File(project.directoryPath)
        val gitDir = File(root, ".tkstudio_git")
        val headDir = File(gitDir, "head")
        val currentFiles = root.walkTopDown()
            .filter { it.isFile && !it.absolutePath.contains("${File.separator}.tkstudio_git") }
            .associateBy { it.relativeTo(root).path.replace(File.separatorChar, '/') }

        val headFiles = if (headDir.exists()) {
            headDir.walkTopDown().filter { it.isFile }
                .associateBy { it.relativeTo(headDir).path.replace(File.separatorChar, '/') }
        } else emptyMap()

        val diffs = mutableListOf<GitDiffFile>()
        currentFiles.forEach { (rel, file) ->
            val old = headFiles[rel]
            if (old == null) {
                val preview = file.readLines().take(8).joinToString("\n") { "+ $it" }
                diffs.add(GitDiffFile(rel, "ADDED", preview))
            } else {
                val oldText = old.readText()
                val newText = file.readText()
                if (oldText != newText) {
                    val oldLines = oldText.lines()
                    val newLines = newText.lines()
                    val preview = buildString {
                        oldLines.take(4).forEach { appendLine("- $it") }
                        newLines.take(6).forEach { appendLine("+ $it") }
                    }.trimEnd()
                    diffs.add(GitDiffFile(rel, "MODIFIED", preview))
                }
            }
        }
        headFiles.forEach { (rel, _) ->
            if (!currentFiles.containsKey(rel)) {
                diffs.add(GitDiffFile(rel, "DELETED", "- File removed from workspace"))
            }
        }
        diffs.sortedBy { it.relativePath }
    }

    suspend fun commitLocalSnapshot(
        project: ProjectMetadata,
        message: String,
        author: String = "TK OFFICIAL"
    ): GitCommitRecord = withContext(Dispatchers.IO) {
        val root = File(project.directoryPath)
        val gitDir = File(root, ".tkstudio_git").apply { mkdirs() }
        val headDir = File(gitDir, "head")
        headDir.deleteRecursively()
        headDir.mkdirs()

        var fileCount = 0
        root.walkTopDown()
            .filter { it.isFile && !it.absolutePath.contains("${File.separator}.tkstudio_git") }
            .forEach { file ->
                val rel = file.relativeTo(root).path
                val dest = File(headDir, rel)
                dest.parentFile?.mkdirs()
                file.copyTo(dest, overwrite = true)
                fileCount++
            }

        val logFile = File(gitDir, "commits.json")
        val array = if (logFile.exists()) JSONArray(logFile.readText()) else JSONArray()
        val commitId = UUID.randomUUID().toString().take(7)
        val record = GitCommitRecord(
            id = commitId,
            message = message.trim().ifEmpty { "Workspace snapshot" },
            author = author,
            timestamp = System.currentTimeMillis(),
            fileCount = fileCount,
            isRemote = false
        )
        val obj = JSONObject().apply {
            put("id", record.id)
            put("message", record.message)
            put("author", record.author)
            put("timestamp", record.timestamp)
            put("fileCount", record.fileCount)
        }
        val nextArray = JSONArray().apply {
            put(obj)
            for (i in 0 until array.length()) put(array.get(i))
        }
        logFile.writeText(nextArray.toString(2))
        record
    }

    suspend fun loadLocalCommits(project: ProjectMetadata): List<GitCommitRecord> = withContext(Dispatchers.IO) {
        val logFile = File(File(project.directoryPath), ".tkstudio_git/commits.json")
        if (!logFile.exists()) return@withContext emptyList()
        val arr = runCatching { JSONArray(logFile.readText()) }.getOrNull() ?: return@withContext emptyList()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            GitCommitRecord(
                id = o.optString("id"),
                message = o.optString("message"),
                author = o.optString("author", "TK OFFICIAL"),
                timestamp = o.optLong("timestamp"),
                fileCount = o.optInt("fileCount"),
                isRemote = false
            )
        }
    }

    fun getTotalStorageUsageBytes(): Long {
        return computeDirStats(rootStudioDir).first
    }

    private fun updateProjectMeta(projectId: String, transform: (ProjectMetadata) -> ProjectMetadata) {
        val list = readIndexList().toMutableList()
        val idx = list.indexOfFirst { it.id == projectId }
        if (idx >= 0) {
            list[idx] = transform(list[idx])
            saveIndexList(list)
        }
    }

    private fun touchProject(projectId: String) {
        updateProjectMeta(projectId) {
            val stats = computeDirStats(File(it.directoryPath))
            it.copy(updatedAt = System.currentTimeMillis(), sizeBytes = stats.first, fileCount = stats.second)
        }
    }

    private fun computeDirStats(dir: File): Pair<Long, Int> {
        if (!dir.exists()) return 0L to 0
        var size = 0L
        var count = 0
        dir.walkTopDown()
            .filter { it.isFile && !it.absolutePath.contains("${File.separator}.tkstudio_git") }
            .forEach {
                size += it.length()
                count++
            }
        return size to count
    }

    private fun detectPackageId(dir: File, fallbackName: String): String {
        val gradleCandidates = listOf(
            File(dir, "app/build.gradle.kts"),
            File(dir, "app/build.gradle"),
            File(dir, "build.gradle.kts"),
            File(dir, "build.gradle")
        )
        for (gf in gradleCandidates) {
            if (!gf.isFile) continue
            val txt = runCatching { gf.readText() }.getOrNull().orEmpty()
            val appId = Regex("""applicationId\s*=?\s*["']([A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+)["']""")
                .find(txt)?.groupValues?.getOrNull(1)
            if (!appId.isNullOrBlank()) return appId
            val ns = Regex("""namespace\s*=?\s*["']([A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+)["']""")
                .find(txt)?.groupValues?.getOrNull(1)
            if (!ns.isNullOrBlank()) return ns
        }
        val manifest = listOf(
            File(dir, "app/src/main/AndroidManifest.xml"),
            File(dir, "AndroidManifest.xml")
        ).firstOrNull { it.isFile }
        if (manifest != null) {
            val xml = runCatching { manifest.readText() }.getOrNull().orEmpty()
            val pkg = Regex("""package\s*=\s*["']([A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+)["']""")
                .find(xml)?.groupValues?.getOrNull(1)
            if (!pkg.isNullOrBlank()) return pkg
        }
        val appConfig = File(dir, "app.config.json")
        if (appConfig.isFile) {
            val pkg = runCatching { JSONObject(appConfig.readText()).optString("packageId") }.getOrNull()
            if (!pkg.isNullOrBlank() && pkg.contains('.')) return pkg
        }
        val slug = fallbackName.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }
        return "com.tkofficial.$slug"
    }

    private fun unwrapSingleRootDirectory(targetDir: File) {
        File(targetDir, "__MACOSX").takeIf { it.exists() }?.deleteRecursively()
        val rootMarkers = setOf(
            "settings.gradle.kts", "settings.gradle", "build.gradle.kts", "build.gradle",
            "package.json", "app.config.json", "index.html", "AndroidManifest.xml"
        )
        val structuralDirs = setOf(".github", ".gradle", "app", "src", "gradle", "www", "res", "assets", "lib", "libs")
        repeat(5) {
            val entries = targetDir.listFiles()
                ?.filter {
                    it.name != "__MACOSX" &&
                        !it.name.equals(".DS_Store", true) &&
                        !it.name.equals("Thumbs.db", true) &&
                        !it.name.equals("desktop.ini", true)
                }
                .orEmpty()
            if (entries.any { it.isFile && it.name in rootMarkers }) return
            if (entries.any { it.isDirectory && it.name in structuralDirs }) return
            if (entries.size != 1 || !entries[0].isDirectory) return
            val wrapper = entries[0]
            val renamedWrapper = File(targetDir, "__tk_unwrap_${System.nanoTime()}")
            if (!wrapper.renameTo(renamedWrapper)) return
            renamedWrapper.listFiles()?.forEach { child ->
                val dest = File(targetDir, child.name)
                if (!child.renameTo(dest)) {
                    child.copyRecursively(dest, overwrite = true)
                    child.deleteRecursively()
                }
            }
            renamedWrapper.deleteRecursively()
        }
    }

    private fun detectProjectType(dir: File): ProjectType {
        val files = dir.walkTopDown()
            .filter {
                it.isFile &&
                    !it.absolutePath.contains("${File.separator}.tkstudio_git") &&
                    !it.absolutePath.contains("${File.separator}node_modules") &&
                    !it.absolutePath.contains("${File.separator}.git")
            }
            .toList()
        val hasAppConfig = files.any { it.name.equals("app.config.json", true) }
        val hasHtml = files.any { it.extension.equals("html", true) || it.extension.equals("htm", true) }
        val pkgJsonText = File(dir, "package.json").takeIf { it.isFile }
            ?.let { runCatching { it.readText() }.getOrNull() }.orEmpty()
        val hasModernWeb = files.any {
            it.name.equals("package.json", true) ||
                it.name.startsWith("next.config.", true) ||
                it.name.startsWith("vite.config.", true) ||
                it.name.startsWith("svelte.config.", true) ||
                it.name.startsWith("nuxt.config.", true) ||
                it.extension.lowercase() in setOf("tsx", "jsx", "vue", "svelte", "css")
        }
        val hasPython = files.any { it.extension.equals("py", true) || it.name.equals("requirements.txt", true) }
        val hasNextOrReact = pkgJsonText.contains("\"next\"") ||
            pkgJsonText.contains("\"react\"") ||
            files.any {
                it.name.startsWith("next.config.", true) ||
                    it.extension.lowercase() in setOf("tsx", "jsx")
            }
        val hasKotlin = files.any { it.extension.equals("kt", true) }
        val hasJava = files.any { it.extension.equals("java", true) }
        val hasNative = files.any {
            it.name == "AndroidManifest.xml" ||
                it.extension.equals("kt", true) ||
                it.extension.equals("java", true) ||
                it.name.endsWith(".gradle", true) ||
                it.name.endsWith(".gradle.kts", true)
        }
        return when {
            hasAppConfig && hasHtml -> ProjectType.WEB_TO_APK
            hasNextOrReact -> ProjectType.NEXT_JS
            hasJava && !hasKotlin -> ProjectType.JAVA_ANDROID
            hasNative -> ProjectType.ANDROID_KOTLIN
            hasPython && !hasHtml -> ProjectType.PYTHON
            hasHtml || hasModernWeb -> ProjectType.WEB_APP
            else -> ProjectType.BLANK
        }
    }

    private fun findPrimaryEntryFile(dir: File, type: ProjectType): String {
        val preferred = when (type) {
            ProjectType.WEB_TO_APK -> WebToApkWrapperEngine.resolveHtmlEntryFile(dir, "www/index.html")
                ?.relativeTo(dir)?.path?.replace(File.separatorChar, '/') ?: "www/index.html"
            ProjectType.WEB_APP -> WebToApkWrapperEngine.resolveHtmlEntryFile(dir, "index.html")
                ?.relativeTo(dir)?.path?.replace(File.separatorChar, '/')
                ?: listOf(
                    "src/app/page.tsx",
                    "app/page.tsx",
                    "src/pages/index.tsx",
                    "pages/index.tsx",
                    "src/App.tsx",
                    "src/App.jsx",
                    "src/main.tsx",
                    "package.json",
                    "index.html"
                ).firstOrNull { File(dir, it).exists() }
                ?: "index.html"
            ProjectType.NEXT_JS -> listOf(
                "src/app/page.tsx",
                "app/page.tsx",
                "src/pages/index.tsx",
                "pages/index.tsx",
                "src/App.tsx",
                "src/App.jsx",
                "out/index.html",
                "index.html"
            ).firstOrNull { File(dir, it).exists() } ?: "src/app/page.tsx"
            ProjectType.ANDROID_KOTLIN -> "app/src/main/java/MainActivity.kt"
            ProjectType.JAVA_ANDROID -> "app/src/main/java/MainActivity.java"
            ProjectType.PYTHON -> listOf("main.py", "app.py", "run.py")
                .firstOrNull { File(dir, it).exists() } ?: "main.py"
            ProjectType.BLANK -> "README.md"
        }
        if (File(dir, preferred).exists()) return preferred
        if (type == ProjectType.ANDROID_KOTLIN || type == ProjectType.JAVA_ANDROID) {
            val ktOrJava = dir.walkTopDown()
                .filter { it.isFile && !it.absolutePath.contains("${File.separator}.tkstudio_git") && (it.extension.equals("kt", true) || it.extension.equals("java", true)) }
                .sortedBy { if (it.name.contains("Main", true)) 0 else 1 }
                .firstOrNull()
            if (ktOrJava != null) return ktOrJava.relativeTo(dir).path.replace(File.separatorChar, '/')
        }
        return dir.walkTopDown()
            .firstOrNull { it.isFile && !it.absolutePath.contains("${File.separator}.tkstudio_git") }
            ?.relativeTo(dir)?.path?.replace(File.separatorChar, '/') ?: preferred
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }

    private fun readIndexList(): List<ProjectMetadata> {
        if (!indexFile.exists()) return emptyList()
        val arr = runCatching { JSONArray(indexFile.readText()) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            ProjectMetadata(
                id = o.optString("id"),
                name = o.optString("name"),
                directoryPath = o.optString("directoryPath"),
                type = runCatching { ProjectType.valueOf(o.optString("type")) }.getOrDefault(ProjectType.WEB_APP),
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt"),
                sizeBytes = o.optLong("sizeBytes"),
                fileCount = o.optInt("fileCount"),
                isFavorite = o.optBoolean("isFavorite", false),
                isArchived = o.optBoolean("isArchived", false),
                lastBuildStatus = o.optString("lastBuildStatus", "Not Built"),
                entryFile = o.optString("entryFile", "index.html"),
                packageId = o.optString("packageId", "")
            )
        }
    }

    private fun saveIndexList(list: List<ProjectMetadata>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("directoryPath", p.directoryPath)
                put("type", p.type.name)
                put("createdAt", p.createdAt)
                put("updatedAt", p.updatedAt)
                put("sizeBytes", p.sizeBytes)
                put("fileCount", p.fileCount)
                put("isFavorite", p.isFavorite)
                put("isArchived", p.isArchived)
                put("lastBuildStatus", p.lastBuildStatus)
                put("entryFile", p.entryFile)
                put("packageId", p.packageId)
            })
        }
        indexFile.writeText(arr.toString(2))
    }

    private fun writeWebStarter(dir: File, title: String) {
        File(dir, "index.html").writeText(
            """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$title</title>
              <link rel="stylesheet" href="styles.css" />
            </head>
            <body>
              <main class="shell">
                <div class="badge">TK STUDIO LIVE</div>
                <h1>$title</h1>
                <p>Edit HTML, CSS, or JavaScript in Live Coding to see real-time updates.</p>
                <button id="pulseBtn">Run Diagnostic Ping</button>
                <pre id="output">Ready.</pre>
              </main>
              <script src="app.js"></script>
            </body>
            </html>
            """.trimIndent()
        )
        File(dir, "styles.css").writeText(
            """
            :root {
              --bg: #080a12;
              --card: rgba(19, 26, 42, 0.85);
              --primary: #4169ff;
              --cyan: #31d7f5;
              --text: #f4f7ff;
            }
            * { box-sizing: border-box; }
            body {
              margin: 0; min-height: 100vh; display: grid; place-items: center;
              background: radial-gradient(circle at top right, #162247, var(--bg));
              color: var(--text); font-family: system-ui, sans-serif; padding: 20px;
            }
            .shell {
              width: 100%; max-width: 420px; padding: 24px; border-radius: 22px;
              background: var(--card); border: 1px solid rgba(88, 124, 255, 0.35);
              box-shadow: 0 20px 45px rgba(0, 0, 0, 0.45);
            }
            .badge {
              display: inline-block; font-size: 11px; letter-spacing: 0.12em;
              color: var(--cyan); margin-bottom: 10px; font-weight: 700;
            }
            button {
              width: 100%; padding: 14px; border: 0; border-radius: 14px;
              background: linear-gradient(135deg, var(--primary), #587cff);
              color: #fff; font-weight: 600; cursor: pointer; margin-top: 12px;
            }
            pre {
              margin-top: 14px; padding: 12px; border-radius: 12px;
              background: rgba(8, 10, 18, 0.75); color: #3be7a7; font-size: 12px;
            }
            """.trimIndent()
        )
        File(dir, "app.js").writeText(
            """
            const btn = document.getElementById('pulseBtn');
            const out = document.getElementById('output');
            let count = 0;
            btn?.addEventListener('click', () => {
              count += 1;
              const msg = `Ping #${'$'}{count} @ ${'$'}{new Date().toLocaleTimeString()}`;
              out.textContent = msg;
              console.log('[TK Preview]', msg);
            });
            """.trimIndent()
        )
    }

    private fun writeWebToApkStarter(dir: File, title: String, packageId: String) {
        val www = File(dir, "www").apply { mkdirs() }
        writeWebStarter(www, title)
        File(dir, "app.config.json").writeText(
            JSONObject().apply {
                put("appName", title)
                put("packageId", packageId)
                put("versionName", "1.0.0")
                put("versionCode", 1)
                put("entryUrl", "www/index.html")
                put("minSdk", 24)
                put("targetSdk", 36)
            }.toString(2)
        )
    }

    private fun writeKotlinStarter(dir: File, title: String, packageId: String) {
        val src = File(dir, "app/src/main/java").apply { mkdirs() }
        File(src, "MainActivity.kt").writeText(
            """
            package $packageId

            import android.os.Bundle
            import android.widget.Toast
            import androidx.activity.ComponentActivity
            import androidx.activity.compose.setContent
            import androidx.compose.foundation.layout.Arrangement
            import androidx.compose.foundation.layout.Column
            import androidx.compose.foundation.layout.Row
            import androidx.compose.foundation.layout.fillMaxSize
            import androidx.compose.foundation.layout.fillMaxWidth
            import androidx.compose.foundation.layout.padding
            import androidx.compose.material3.Button
            import androidx.compose.material3.MaterialTheme
            import androidx.compose.material3.OutlinedTextField
            import androidx.compose.material3.Scaffold
            import androidx.compose.material3.Switch
            import androidx.compose.material3.Text
            import androidx.compose.material3.TopAppBar
            import androidx.compose.runtime.Composable
            import androidx.compose.runtime.getValue
            import androidx.compose.runtime.mutableIntStateOf
            import androidx.compose.runtime.mutableStateOf
            import androidx.compose.runtime.remember
            import androidx.compose.runtime.setValue
            import androidx.compose.ui.Alignment
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.platform.LocalContext
            import androidx.compose.ui.unit.dp

            class MainActivity : ComponentActivity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContent {
                        MainScreen()
                    }
                }
            }

            @Composable
            fun MainScreen() {
                val context = LocalContext.current
                var messageInput by remember { mutableStateOf("") }
                var liveNotifications by remember { mutableStateOf(true) }
                var tapCount by remember { mutableIntStateOf(0) }

                Scaffold(
                    topBar = {
                        TopAppBar(title = { Text("$title") })
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Kotlin Jetpack Compose workspace ready.", style = MaterialTheme.typography.bodyLarge)
                        OutlinedTextField(
                            value = messageInput,
                            onValueChange = { messageInput = it },
                            label = { Text("Quick Note") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Live Notifications")
                            Switch(
                                checked = liveNotifications,
                                onCheckedChange = { liveNotifications = it }
                            )
                        }
                        Button(
                            onClick = {
                                tapCount++
                                Toast.makeText(context, "Action triggered (${'$'}tapCount)", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Run Action")
                        }
                    }
                }
            }
            """.trimIndent()
        )
        File(dir, "app/src/main").mkdirs()
        File(dir, "app/src/main/AndroidManifest.xml").writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="$packageId">
                <application android:label="$title">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
            """.trimIndent()
        )
    }

    private fun writeNextJsStarter(dir: File, title: String) {
        val appDir = File(dir, "src/app").apply { mkdirs() }
        File(appDir, "page.tsx").writeText(
            """
            'use client';
            import { useState } from 'react';

            export default function HomePage() {
              const [count, setCount] = useState(0);

              return (
                <main className="p-6 flex flex-col gap-4">
                  <div className="tk-next-card">
                    <div className="text-sm font-semibold" style={{ color: '#38bdf8' }}>NEXT.JS LIVE</div>
                    <h1 className="text-2xl font-bold">$title</h1>
                    <p className="text-sm">Interactive React + TSX compiled live inside TK Studio.</p>
                    <button onClick={() => setCount(count + 1)}>
                      Tap Counter: {count}
                    </button>
                  </div>
                </main>
              );
            }
            """.trimIndent()
        )
        File(appDir, "globals.css").writeText(
            """
            body { background: radial-gradient(circle at top right, #0e2444, #07131d); }
            """.trimIndent()
        )
        File(dir, "next.config.mjs").writeText(
            """
            const nextConfig = { output: 'export' };
            export default nextConfig;
            """.trimIndent()
        )
        File(dir, "package.json").writeText(
            JSONObject().apply {
                put("name", title.lowercase().replace(Regex("[^a-z0-9-]"), "-").ifBlank { "tk-next-app" })
                put("version", "1.0.0")
                put("private", true)
            }.toString(2)
        )
    }

    private fun writeJavaAndroidStarter(dir: File, title: String, packageId: String) {
        val src = File(dir, "app/src/main/java").apply { mkdirs() }
        File(src, "MainActivity.java").writeText(
            """
            package $packageId;

            import android.os.Bundle;
            import android.widget.Button;
            import android.widget.EditText;
            import android.widget.LinearLayout;
            import android.widget.TextView;
            import android.widget.Toast;
            import androidx.appcompat.app.AppCompatActivity;

            public class MainActivity extends AppCompatActivity {
                @Override
                protected void onCreate(Bundle savedInstanceState) {
                    super.onCreate(savedInstanceState);
                    LinearLayout layout = new LinearLayout(this);
                    layout.setOrientation(LinearLayout.VERTICAL);

                    TextView heading = new TextView(this);
                    heading.setText("$title");
                    layout.addView(heading);

                    TextView subtitle = new TextView(this);
                    subtitle.setText("Java Android interactive workspace ready.");
                    layout.addView(subtitle);

                    EditText input = new EditText(this);
                    input.setHint("Enter command or note");
                    layout.addView(input);

                    Button runBtn = new Button(this);
                    runBtn.setText("Run Java Action");
                    runBtn.setOnClickListener(v ->
                        Toast.makeText(this, "Executed $title", Toast.LENGTH_SHORT).show()
                    );
                    layout.addView(runBtn);

                    setContentView(layout);
                }

                public static void main(String[] args) {
                    String app = "$title";
                    int build = 1;
                    System.out.println("Running " + app + " (build " + build + ")");
                }
            }
            """.trimIndent()
        )
        File(dir, "app/src/main").mkdirs()
        File(dir, "app/src/main/AndroidManifest.xml").writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="$packageId">
                <application android:label="$title">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
            """.trimIndent()
        )
    }

    private fun writePythonStarter(dir: File, title: String) {
        File(dir, "main.py").writeText(
            """
            # $title — TK Studio Python Workspace
            def greet(name):
                return f"Hello, {name}!"

            items = ["APK", "AAB", "Live Code"]
            print(greet("$title"))
            for i in range(len(items)):
                print(f"Module {i + 1}: {items[i]}")
            """.trimIndent()
        )
    }
}
