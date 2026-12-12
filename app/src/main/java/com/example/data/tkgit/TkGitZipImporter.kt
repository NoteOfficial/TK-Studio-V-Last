package com.example.data.tkgit

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.ProjectWorkspaceRepository
import com.example.data.WorkspaceSecurityCore
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

data class TkGitImportResult(
    val project: ProjectMetadata,
    val originalZipBackupPath: String,
    val detectedRootPath: String,
    val extractedFileCount: Int,
    val promotedFromSubdir: Boolean
)

/**
 * Multi-module Android/Gradle Project ZIP Importer.
 * - Validates ZIP magic header, entry count & byte limits (Zip-bomb protection)
 * - Blocks ZIP Slip / path traversal
 * - Preserves original archive inside TK_Git/Backups/imports/
 * - Discovers nested real Gradle/Android root instead of assuming top directory is root
 */
class TkGitZipImporter(
    private val context: Context,
    private val storage: TkGitStorageManager,
    private val workspaceRepo: ProjectWorkspaceRepository
) {

    suspend fun importZipUri(
        uri: Uri,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): Result<TkGitImportResult> = withContext(Dispatchers.IO) {
        storage.ensureHierarchyInitialized()
        val scratchArchive = File(storage.temporaryDir, "import_${System.currentTimeMillis()}.zip")
        try {
            val displayName = (queryDisplayName(uri) ?: "tkgit_project.zip")
                .substringAfterLast('/')
                .substringAfterLast('\\')
            if (!displayName.lowercase().endsWith(".zip")) {
                // Still inspect ZIP magic bytes below in case content URI stripped extension
                onProgress(0, "Checking archive signature for $displayName")
            }

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(scratchArchive).use { out ->
                    input.copyTo(out)
                }
            } ?: return@withContext Result.failure(IllegalStateException("Unable to read selected ZIP URI."))

            val res = importZipFile(scratchArchive, displayName, onProgress)
            scratchArchive.delete()
            res
        } catch (t: Throwable) {
            scratchArchive.delete()
            Result.failure(t)
        }
    }

    suspend fun importZipFile(
        archiveFile: File,
        archiveDisplayName: String = archiveFile.name,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): Result<TkGitImportResult> = withContext(Dispatchers.IO) {
        storage.ensureHierarchyInitialized()
        var stagingDir: File? = null
        var managedProjectDir: File? = null
        try {
            require(archiveFile.exists() && archiveFile.length() >= 4L) {
                "Archive is empty or corrupted."
            }
            val magic = ByteArray(4)
            FileInputStream(archiveFile).use { fis ->
                val read = fis.read(magic)
                require(read == 4 && magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()) {
                    "Invalid ZIP file header (expected PK signature)."
                }
            }

            val id = UUID.randomUUID().toString().take(8)
            val baseName = archiveDisplayName.substringBeforeLast('.').ifBlank { "TKGit Project" }
            val importBackupDir = File(storage.backupsDir, "imports").apply { mkdirs() }
            val preservedZip = File(importBackupDir, "${storage.sanitizeSegment(baseName)}_$id.zip")
            archiveFile.copyTo(preservedZip, overwrite = true)

            stagingDir = File(storage.temporaryDir, "extract_$id").apply { mkdirs() }
            val extractedCount = FileInputStream(archiveFile).use { fis ->
                extractWithStrictValidation(fis, stagingDir, onProgress)
            }

            // Smart nested project root resolution
            val resolvedRoot = discoverRealProjectRoot(stagingDir)
            val promoted = resolvedRoot.canonicalPath != stagingDir.canonicalPath

            val safeFolder = storage.sanitizeSegment(baseName) + "_$id"
            managedProjectDir = File(storage.projectsDir, safeFolder).apply { mkdirs() }
            resolvedRoot.copyRecursively(managedProjectDir, overwrite = true)
            stagingDir.deleteRecursively()
            stagingDir = null

            // Detect real metadata to register cleanly in TK Studio workspace
            val analysis = TkGitProjectDetector.analyzeProjectDirectory(
                projectId = id,
                projectName = baseName,
                projectDir = managedProjectDir
            )
            val hasNextOrReact = managedProjectDir.walkTopDown().any {
                it.isFile && (it.name.startsWith("next.config.", true) || it.extension.lowercase() in setOf("tsx", "jsx"))
            }
            val hasPython = managedProjectDir.walkTopDown().any { it.isFile && it.extension.equals("py", true) }
            val detectedType = when {
                hasNextOrReact -> ProjectType.NEXT_JS
                analysis.modules.isNotEmpty() || analysis.totalKotlinFiles > 0 -> ProjectType.ANDROID_KOTLIN
                analysis.totalJavaFiles > 0 -> ProjectType.JAVA_ANDROID
                hasPython -> ProjectType.PYTHON
                analysis.isOnDeviceWebApkSupported -> ProjectType.WEB_TO_APK
                else -> ProjectType.BLANK
            }
            val entryRel = findBestEntryFile(managedProjectDir, analysis)
            val pkgId = analysis.manifestPackageId
                ?: analysis.modules.firstOrNull { !it.namespaceOrAppId.isNullOrBlank() }?.namespaceOrAppId
                ?: "com.tkofficial.${storage.sanitizeSegment(baseName).lowercase().replace("_", "")}"

            val metadata = workspaceRepo.registerExistingDirectory(
                id = id,
                name = baseName,
                dir = managedProjectDir,
                type = detectedType,
                entryFile = entryRel,
                packageId = pkgId
            )

            Result.success(
                TkGitImportResult(
                    project = metadata,
                    originalZipBackupPath = preservedZip.absolutePath,
                    detectedRootPath = managedProjectDir.absolutePath,
                    extractedFileCount = extractedCount,
                    promotedFromSubdir = promoted
                )
            )
        } catch (t: Throwable) {
            stagingDir?.deleteRecursively()
            managedProjectDir?.deleteRecursively()
            Result.failure(t)
        }
    }

    private fun extractWithStrictValidation(
        inputStream: FileInputStream,
        targetDir: File,
        onProgress: (Int, String) -> Unit
    ): Int {
        // Also enforce strict central ZIP consistency & Zip-Slip/Zip-bomb bounds
        return WorkspaceSecurityCore.extractZipSafely(
            inputStream = BufferedInputStream(inputStream),
            targetDir = targetDir,
            zipSlipGuard = true,
            onProgress = onProgress
        )
    }

    /**
     * Walks the extracted staging tree to locate the real Android/Gradle/Web root directory,
     * handling nested archive wrapper folders (e.g. `Repo-main/project/...`) cleanly.
     */
    fun discoverRealProjectRoot(stagingDir: File): File {
        fun hasMarker(dir: File, names: Set<String>): Boolean =
            names.any { File(dir, it).exists() }

        val gradleRootMarkers = setOf("settings.gradle.kts", "settings.gradle", "gradlew")
        val buildMarkers = setOf("build.gradle.kts", "build.gradle")
        val manifestOrWebMarkers = setOf(
            "AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml",
            "src/main/AndroidManifest.xml",
            "next.config.js",
            "next.config.mjs",
            "next.config.ts",
            "package.json",
            "src/app/page.tsx",
            "app/page.tsx",
            "main.py",
            "app.py",
            "index.html",
            "www/index.html"
        )

        val candidates = mutableListOf<Pair<Int, File>>()
        fun walk(dir: File, depth: Int) {
            if (depth > 4) return
            val score = when {
                hasMarker(dir, gradleRootMarkers) -> 100 - depth
                hasMarker(dir, buildMarkers) -> 80 - depth
                hasMarker(dir, manifestOrWebMarkers) -> 60 - depth
                else -> 0
            }
            if (score > 0) candidates.add(score to dir)
            dir.listFiles()?.filter { it.isDirectory && it.name != "__MACOSX" }?.forEach { sub ->
                walk(sub, depth + 1)
            }
        }
        walk(stagingDir, 0)
        candidates.maxByOrNull { it.first }?.let { return it.second }

        // Fallback: unwrap single-folder container if staging root only has one non-__MACOSX subfolder
        var current = stagingDir
        repeat(3) {
            val children = current.listFiles()?.filter { it.name != "__MACOSX" } ?: emptyList()
            if (children.size == 1 && children.first().isDirectory) {
                current = children.first()
            } else {
                return current
            }
        }
        return current
    }

    private fun findBestEntryFile(root: File, analysis: TkGitProjectAnalysis): String {
        val candidates = listOf(
            "app/src/main/java/MainActivity.kt",
            "app/src/main/kotlin/MainActivity.kt",
            "app/build.gradle.kts",
            "app/build.gradle",
            "build.gradle.kts",
            "build.gradle",
            "app/src/main/AndroidManifest.xml",
            "AndroidManifest.xml",
            "src/app/page.tsx",
            "src/app/page.jsx",
            "app/page.tsx",
            "app/page.jsx",
            "pages/index.tsx",
            "pages/index.jsx",
            "src/App.tsx",
            "src/App.jsx",
            "App.tsx",
            "main.py",
            "app.py",
            "index.py",
            "www/index.html",
            "index.html"
        )
        candidates.firstOrNull { File(root, it).exists() }?.let { return it }
        if (analysis.modules.isNotEmpty()) {
            val firstModDir = analysis.modules.first().directoryRelPath
            val kt = root.walkTopDown().firstOrNull {
                it.isFile && (it.extension == "kt" || it.extension == "java") &&
                    (firstModDir == "." || it.relativeTo(root).path.startsWith(firstModDir))
            }
            if (kt != null) return kt.relativeTo(root).path.replace(File.separatorChar, '/')
        }
        val firstCodeFile = root.walkTopDown().firstOrNull {
            it.isFile && it.extension.lowercase() in setOf("kt", "java", "tsx", "jsx", "ts", "js", "py", "html", "htm")
        } ?: root.walkTopDown().firstOrNull { it.isFile }
        return firstCodeFile?.relativeTo(root)?.path?.replace(File.separatorChar, '/') ?: "README.md"
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
