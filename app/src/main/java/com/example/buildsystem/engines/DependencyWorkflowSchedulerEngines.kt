package com.example.buildsystem.engines

import com.example.buildsystem.core.BuildStepSpec
import com.example.buildsystem.core.BuildSystemSecurity
import com.example.buildsystem.core.DependencyCheckItem
import com.example.buildsystem.core.DependencyReport
import com.example.buildsystem.core.ProjectAnalysisReport
import com.example.buildsystem.core.ResourceBudget
import com.example.buildsystem.core.WorkflowMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Engine 11: Offline-first Maven & npm dependency resolver.
 * Never fakes installs or secretly downloads from the internet; missing artifacts halt compilation honestly.
 */
class DependencyEngine(private val offlineKitRoot: File) {

    fun checkOfflineDependencies(analysis: ProjectAnalysisReport): DependencyReport {
        val mavenRoot = File(offlineKitRoot, "repositories/maven")
        val npmRoot = File(offlineKitRoot, "repositories/npm")
        val items = mutableListOf<DependencyCheckItem>()

        analysis.declaredDependencies.forEach { coord ->
            if (coord.startsWith("npm:")) {
                val raw = coord.removePrefix("npm:")
                val pkgName = raw.substringBeforeLast("@")
                val version = raw.substringAfterLast("@", "latest")
                val safeSlug = pkgName.replace("/", "__").replace(Regex("[^A-Za-z0-9._@-]"), "_")
                val tgz = File(npmRoot, "$safeSlug-$version.tgz")
                val dirCandidate = File(npmRoot, safeSlug)
                val found = when {
                    tgz.isFile -> tgz
                    dirCandidate.isDirectory -> dirCandidate
                    else -> null
                }
                val sha = found?.takeIf { it.isFile }?.let { runCatching { BuildSystemSecurity.sha256File(it) }.getOrNull() }
                items += DependencyCheckItem(
                    coordinates = coord,
                    ecosystem = "NPM",
                    version = version,
                    resolvedOffline = found != null,
                    sha256 = sha,
                    localPath = found?.absolutePath,
                    license = "Check package LICENSE",
                    note = if (found != null) "Found in local offline npm cache." else "Missing from offline npm cache (build halted for framework targets)."
                )
            } else {
                val parts = coord.split(":")
                val group = parts.getOrNull(0).orEmpty()
                val artifact = parts.getOrNull(1).orEmpty()
                val version = parts.getOrNull(2).orEmpty()
                val relPath = "${group.replace('.', '/')}/$artifact/$version"
                val artifactDir = File(mavenRoot, relPath)
                val jarOrAar = listOf(
                    File(artifactDir, "$artifact-$version.aar"),
                    File(artifactDir, "$artifact-$version.jar")
                ).firstOrNull { it.isFile }
                val sha = jarOrAar?.let { file ->
                    val actual = runCatching { BuildSystemSecurity.sha256File(file) }.getOrNull()
                    val shaFile = File(file.parentFile, "${file.name}.sha256")
                    if (shaFile.isFile) {
                        val expected = shaFile.readText().trim().substringBefore(" ").lowercase()
                        if (actual != null && expected != actual) null else actual
                    } else actual
                }
                val checksumValid = jarOrAar != null && sha != null
                items += DependencyCheckItem(
                    coordinates = coord,
                    ecosystem = "MAVEN",
                    version = version,
                    resolvedOffline = checksumValid,
                    sha256 = sha,
                    localPath = jarOrAar?.absolutePath,
                    license = "Check POM metadata",
                    note = when {
                        jarOrAar == null -> "Missing from offline Maven repository."
                        sha == null -> "Checksum verification failed for local artifact."
                        else -> "Verified offline Maven artifact."
                    }
                )
            }
        }

        val missing = items.count { !it.resolvedOffline }
        val summary = when {
            items.isEmpty() -> "No external dependencies declared."
            missing == 0 -> "All ${items.size} declared dependencies verified offline."
            else -> "$missing of ${items.size} declared dependencies missing from offline repository."
        }
        return DependencyReport(
            projectId = analysis.projectId,
            items = items,
            missingCount = missing,
            allSatisfiedOffline = missing == 0,
            offlineRepoPaths = listOf(mavenRoot.absolutePath, npmRoot.absolutePath),
            summary = summary
        )
    }
}

/**
 * Engine 12: Workflow sequencer supporting AUTO, MANUAL, and CUSTOM modes with conditional rules.
 */
class WorkflowEngine {

    fun filterExecutableSteps(
        steps: List<BuildStepSpec>,
        workflowMode: WorkflowMode,
        isApkTarget: Boolean,
        isSignedTarget: Boolean,
        isAndroidOrWeb: Boolean
    ): List<BuildStepSpec> {
        return steps.sortedBy { it.order }.filter { step ->
            if (!step.enabled && workflowMode == WorkflowMode.CUSTOM) return@filter false
            when (step.condition) {
                "ALWAYS" -> true
                "IF_APK" -> isApkTarget
                "IF_SIGNED" -> isSignedTarget
                "IF_ANDROID_OR_WEB" -> isAndroidOrWeb
                else -> true
            }
        }
    }

    fun shouldShortCircuitOnFailure(step: BuildStepSpec): Boolean = step.mandatory
}

data class ScheduledJobRecord(
    val jobId: String,
    val projectId: String,
    val priority: Int,
    val status: String, // QUEUED, RUNNING, COMPLETED, FAILED, BLOCKED, CANCELLED
    val retryCount: Int,
    val maxRetries: Int,
    val queuedAt: Long
)

/**
 * Engine 13: Bounded build queue & cancellation coordinator honoring PerformanceEngine worker limits.
 */
class SchedulerEngine {
    private val mutex = Mutex()
    private val queue = mutableListOf<ScheduledJobRecord>()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    suspend fun enqueue(jobId: String, projectId: String, priority: Int = 1, maxRetries: Int = 1): ScheduledJobRecord =
        mutex.withLock {
            val rec = ScheduledJobRecord(jobId, projectId, priority, "QUEUED", 0, maxRetries, System.currentTimeMillis())
            queue += rec
            queue.sortWith(compareByDescending<ScheduledJobRecord> { it.priority }.thenBy { it.queuedAt })
            rec
        }

    fun registerCoroutineJob(jobId: String, job: Job) {
        activeJobs[jobId] = job
    }

    suspend fun cancelJob(jobId: String): Boolean {
        activeJobs.remove(jobId)?.cancel(CancellationException("Build cancelled by user."))
        return mutex.withLock {
            val idx = queue.indexOfFirst { it.jobId == jobId }
            if (idx >= 0) {
                queue[idx] = queue[idx].copy(status = "CANCELLED")
                true
            } else {
                false
            }
        }
    }

    suspend fun updateStatus(jobId: String, status: String) = mutex.withLock {
        val idx = queue.indexOfFirst { it.jobId == jobId }
        if (idx >= 0) {
            queue[idx] = queue[idx].copy(status = status)
        }
        if (status !in setOf("QUEUED", "RUNNING")) {
            activeJobs.remove(jobId)
        }
    }

    suspend fun canStartMore(budget: ResourceBudget): Boolean = mutex.withLock {
        queue.count { it.status == "RUNNING" } < budget.maxWorkers
    }

    suspend fun snapshot(): List<ScheduledJobRecord> = mutex.withLock { queue.toList() }
}

data class CacheEvaluation(
    val cacheKey: String,
    val changedFiles: Int,
    val unchangedFiles: Int,
    val invalidEntriesRemoved: Int,
    val totalCacheBytes: Long
)

/**
 * Engine 14: SHA-256 incremental build cache with corruption checks and storage cap enforcement.
 */
class CacheEngine(private val cacheRootDir: File) {

    fun computeProjectFingerprint(projectDir: File): Map<String, String> {
        val map = sortedMapOf<String, String>()
        if (!projectDir.exists()) return map
        val ignored = setOf(".git", "build", "builds", "node_modules", ".tkstudio_git", ".gradle")
        projectDir.walkTopDown()
            .onEnter { dir -> dir == projectDir || dir.name !in ignored }
            .filter { it.isFile && it.length() <= 20L * 1024L * 1024L }
            .forEach { file ->
                val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                runCatching { BuildSystemSecurity.sha256File(file) }.getOrNull()?.let { map[rel] = it }
            }
        return map
    }

    fun evaluateIncrementalDiff(
        projectId: String,
        projectDir: File,
        previousHashes: Map<String, String>
    ): Pair<CacheEvaluation, Map<String, String>> {
        val current = computeProjectFingerprint(projectDir)
        var changed = 0
        var unchanged = 0
        var invalid = 0

        current.forEach { (rel, sha) ->
            val prev = previousHashes[rel]
            when {
                prev == null -> changed++
                prev.length != 64 -> {
                    invalid++
                    changed++
                }
                prev == sha -> unchanged++
                else -> changed++
            }
        }
        val combined = BuildSystemSecurity.sha256String(current.entries.joinToString("\n") { "${it.key}:${it.value}" })
        return CacheEvaluation(
            cacheKey = "$projectId:${combined.take(16)}",
            changedFiles = changed,
            unchangedFiles = unchanged,
            invalidEntriesRemoved = invalid,
            totalCacheBytes = cacheDirectorySize()
        ) to current
    }

    fun cacheDirectorySize(): Long {
        if (!cacheRootDir.exists()) return 0L
        return cacheRootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun enforceSizeCap(maxBytes: Long): Long {
        if (!cacheRootDir.exists()) return 0L
        var total = cacheDirectorySize()
        if (total <= maxBytes) return 0L
        var freed = 0L
        val files = cacheRootDir.walkTopDown().filter { it.isFile }.sortedBy { it.lastModified() }.toList()
        for (f in files) {
            if (total <= maxBytes) break
            val len = f.length()
            if (f.delete()) {
                total -= len
                freed += len
            }
        }
        return freed
    }

    fun clearAllCaches(): Long {
        val freed = cacheDirectorySize()
        if (cacheRootDir.exists()) cacheRootDir.deleteRecursively()
        cacheRootDir.mkdirs()
        return freed
    }
}
