package com.example.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class EnvironmentHealthReport(
    val supportedAbis: List<String>,
    val cpuCores: Int,
    val usedHeapMb: Long,
    val maxHeapMb: Long,
    val usableStorageBytes: Long,
    val recommendedMaxWorkers: Int,
    val canExecuteLocalWebBuilds: Boolean,
    val statusSummary: String
)

data class StorageBreakdown(
    val projectsBytes: Long,
    val buildsBytes: Long,
    val backupsBytes: Long,
    val apkCacheBytes: Long,
    val dbBackupsBytes: Long,
    val extractedBytes: Long
) {
    val cleanableCacheBytes: Long get() = apkCacheBytes + extractedBytes
    val totalBytes: Long get() = projectsBytes + buildsBytes + backupsBytes + apkCacheBytes + dbBackupsBytes + extractedBytes
}

class EnvironmentHealthEngine(private val context: Context) {

    private val deviceEngine = com.example.buildsystem.engines.DeviceDetectionEngine(context)
    private val perfEngine = com.example.buildsystem.engines.PerformanceEngine()
    private val cacheEngine = com.example.buildsystem.engines.CacheEngine(File(context.filesDir, "tkstudio/apk_cache"))

    fun inspectHealth(): EnvironmentHealthReport {
        val caps = deviceEngine.detectCapabilities()
        val budget = perfEngine.calculateBudget(caps)
        val maxHeapMb = (caps.maxJvmHeapBytes / (1024L * 1024L)).coerceAtLeast(1L)
        val usedHeapMb = caps.usedJvmHeapBytes / (1024L * 1024L)
        val freeBytes = caps.internalFreeBytes
        val storageOk = freeBytes > 25L * 1024 * 1024
        val summary = if (storageOk) {
            "Healthy (${caps.cpuCores} cores • ${maxHeapMb}MB heap • ${freeBytes / (1024 * 1024)}MB free • ${budget.effectiveMode.displayName})"
        } else {
            "Low storage (${freeBytes / (1024 * 1024)}MB free) — cleanup recommended"
        }
        return EnvironmentHealthReport(
            supportedAbis = caps.supportedAbis,
            cpuCores = caps.cpuCores,
            usedHeapMb = usedHeapMb,
            maxHeapMb = maxHeapMb,
            usableStorageBytes = freeBytes,
            recommendedMaxWorkers = budget.maxWorkers,
            canExecuteLocalWebBuilds = storageOk,
            statusSummary = summary
        )
    }

    suspend fun computeStorageBreakdown(): StorageBreakdown = withContext(Dispatchers.IO) {
        val root = File(context.filesDir, "tkstudio")
        StorageBreakdown(
            projectsBytes = dirSize(File(root, "projects")),
            buildsBytes = dirSize(File(root, "builds")),
            backupsBytes = dirSize(File(root, "backups")),
            apkCacheBytes = dirSize(File(root, "apk_cache")),
            dbBackupsBytes = dirSize(File(root, "db_backups")),
            extractedBytes = dirSize(File(root, "extracted"))
        )
    }

    /**
     * Safely cleans temporary APK inspection caches and extracted temporary directories ONLY.
     * Source projects, build outputs, backups, and signing keys are strictly protected.
     */
    suspend fun cleanSafeCaches(): Long = withContext(Dispatchers.IO) {
        val root = File(context.filesDir, "tkstudio")
        val extracted = File(root, "extracted")
        val freed = cacheEngine.clearAllCaches() + dirSize(extracted)
        extracted.deleteRecursively()
        extracted.mkdirs()
        freed
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
