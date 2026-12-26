package com.example.buildsystem.engines

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import com.example.buildsystem.core.DeviceCapabilities
import com.example.buildsystem.core.PerformanceMode
import com.example.buildsystem.core.ResourceBudget
import java.io.File

/**
 * Engine 01: Real hardware, OS, ABI, RAM, storage, thermal, and battery detection.
 * Returns null for metrics unavailable in the current runtime rather than fabricating values.
 */
class DeviceDetectionEngine(private val context: Context) {

    fun detectCapabilities(): DeviceCapabilities {
        val runtime = Runtime.getRuntime()
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val hasMemInfo = runCatching {
            if (activityManager != null) {
                activityManager.getMemoryInfo(memInfo)
                true
            } else {
                false
            }
        }.getOrDefault(false)

        val internalStat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val cacheStat = runCatching { StatFs(context.cacheDir.absolutePath) }.getOrNull()

        val thermalCode: Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.currentThermalStatus
            }.getOrNull()
        } else {
            null
        }

        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val batteryPercent = batteryIntent?.let { intent ->
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else null
        }

        val isCharging = batteryIntent?.let { intent ->
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (status == -1) null
            else status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        }

        val abis = Build.SUPPORTED_ABIS?.toList()?.filter { it.isNotBlank() }.orEmpty()
        val primaryAbi = abis.firstOrNull() ?: System.getProperty("os.arch").orEmpty().ifBlank { "unknown" }

        return DeviceCapabilities(
            androidRelease = Build.VERSION.RELEASE ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER ?: "unknown",
            model = Build.MODEL ?: "unknown",
            supportedAbis = abis,
            primaryAbi = primaryAbi,
            cpuArchitecture = System.getProperty("os.arch") ?: primaryAbi,
            cpuCores = runtime.availableProcessors().coerceAtLeast(1),
            totalRamBytes = if (hasMemInfo && memInfo.totalMem > 0L) memInfo.totalMem else null,
            availableRamBytes = if (hasMemInfo && memInfo.availMem >= 0L) memInfo.availMem else null,
            lowMemory = if (hasMemInfo) memInfo.lowMemory else false,
            appMemoryClassMb = activityManager?.memoryClass ?: 0,
            appLargeMemoryClassMb = activityManager?.largeMemoryClass ?: 0,
            maxJvmHeapBytes = runtime.maxMemory(),
            usedJvmHeapBytes = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L),
            internalFreeBytes = internalStat?.availableBytes?.takeIf { it > 0L } ?: context.filesDir.usableSpace,
            internalTotalBytes = internalStat?.totalBytes?.takeIf { it > 0L } ?: context.filesDir.totalSpace,
            cacheFreeBytes = cacheStat?.availableBytes?.takeIf { it > 0L } ?: context.cacheDir.usableSpace,
            thermalStatusCode = thermalCode,
            thermalStatusLabel = thermalLabel(thermalCode),
            batteryPercent = batteryPercent,
            isCharging = isCharging
        )
    }

    fun hasMinimumStorage(minBytes: Long, targetDir: File = context.filesDir): Boolean {
        val free = runCatching { StatFs(targetDir.absolutePath).availableBytes }.getOrDefault(targetDir.usableSpace)
        return free >= minBytes
    }

    private fun thermalLabel(code: Int?): String = when (code) {
        null -> "Unavailable"
        0 -> "None"
        1 -> "Light"
        2 -> "Moderate"
        3 -> "Severe"
        4 -> "Critical"
        5 -> "Emergency"
        6 -> "Shutdown"
        else -> "Code $code"
    }
}

/**
 * Engine 02: Dynamic CPU, RAM, thermal, and battery budgeting.
 * Automatically throttles workloads when device memory, thermal state, or battery requires safety.
 */
class PerformanceEngine {

    fun calculateBudget(
        caps: DeviceCapabilities,
        requestedMode: PerformanceMode = PerformanceMode.BALANCED
    ): ResourceBudget {
        val availRamMb = caps.availableRamBytes?.div(BYTES_PER_MB)
        val totalRamMb = caps.totalRamBytes?.div(BYTES_PER_MB)
        val maxHeapMb = (caps.maxJvmHeapBytes / BYTES_PER_MB).coerceAtLeast(64L)

        var effectiveMode = requestedMode
        var throttledReason: String? = null

        val isWarm = (caps.thermalStatusCode ?: 0) >= THERMAL_MODERATE
        val isLowRam = caps.lowMemory || (availRamMb != null && availRamMb < LOW_RAM_MB)
        val isLowBattery = caps.batteryPercent != null && caps.batteryPercent < LOW_BATTERY_PCT && caps.isCharging != true

        if (isWarm && effectiveMode != PerformanceMode.THERMAL_SAFE) {
            effectiveMode = PerformanceMode.THERMAL_SAFE
            throttledReason = "Auto-throttled to Thermal Safe (thermal status: ${caps.thermalStatusLabel})."
        } else if (isLowRam && effectiveMode != PerformanceMode.LITE && effectiveMode != PerformanceMode.THERMAL_SAFE) {
            effectiveMode = PerformanceMode.LITE
            val ramNote = if (availRamMb != null) "${availRamMb} MB free RAM" else "low-memory signal"
            throttledReason = "Auto-throttled to Lite mode ($ramNote)."
        } else if (isLowBattery && effectiveMode == PerformanceMode.PERFORMANCE) {
            effectiveMode = PerformanceMode.BATTERY_SAFE
            throttledReason = "Auto-throttled to Battery Safe (${caps.batteryPercent}% battery, not charging)."
        }

        val referenceMb = availRamMb ?: totalRamMb ?: maxHeapMb
        val computedRamBudgetMb = ((referenceMb * effectiveMode.ramBudgetFraction).toLong())
            .coerceIn(64L, maxHeapMb.coerceAtLeast(128L))

        val coreBoundWorkers = when {
            caps.cpuCores >= 8 -> 4
            caps.cpuCores >= 4 -> 2
            else -> 1
        }
        val maxWorkers = minOf(effectiveMode.maxWorkerCap, coreBoundWorkers).coerceAtLeast(1)

        val freeStorageMb = (caps.internalFreeBytes / BYTES_PER_MB).coerceAtLeast(0L)
        val maxCacheSizeMb = when {
            freeStorageMb >= 4096L -> 512L
            freeStorageMb >= 1024L -> 256L
            freeStorageMb >= 256L -> 96L
            else -> 32L
        }

        return ResourceBudget(
            requestedMode = requestedMode,
            effectiveMode = effectiveMode,
            ramBudgetMb = computedRamBudgetMb,
            maxWorkers = maxWorkers,
            allowParallelTasks = effectiveMode.allowParallelTasks && maxWorkers > 1,
            incrementalCacheEnabled = freeStorageMb >= 128L,
            maxCacheSizeMb = maxCacheSizeMb,
            throttledReason = throttledReason
        )
    }

    companion object {
        private const val BYTES_PER_MB = 1024L * 1024L
        private const val LOW_RAM_MB = 512L
        private const val LOW_BATTERY_PCT = 15
        private const val THERMAL_MODERATE = 2
    }
}
