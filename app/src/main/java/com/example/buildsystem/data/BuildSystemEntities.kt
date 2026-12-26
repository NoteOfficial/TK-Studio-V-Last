package com.example.buildsystem.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "build_jobs")
data class BuildJobEntity(
    @PrimaryKey val jobId: String,
    val projectId: String,
    val projectName: String,
    val targetId: String,
    val variant: String,
    val workflowMode: String,
    val status: String, // QUEUED, RUNNING, COMPLETED, FAILED, BLOCKED, CANCELLED, INTERRUPTED
    val exitCode: Int,
    val outputPath: String?,
    val outputSha256: String?,
    val outputSizeBytes: Long,
    val signatureVerified: Boolean,
    val summaryMessage: String,
    val blockingReasons: String,
    val startedAt: Long,
    val finishedAt: Long
)

@Entity(tableName = "build_steps")
data class BuildStepEntity(
    @PrimaryKey val stepRecordId: String,
    val jobId: String,
    val stepOrder: Int,
    val stepId: String,
    val title: String,
    val engineId: String,
    val status: String, // PENDING, RUNNING, COMPLETED, SKIPPED, FAILED, BLOCKED
    val detail: String,
    val updatedAt: Long
)

@Entity(tableName = "build_logs")
data class BuildLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: String,
    val level: String,
    val category: String,
    val message: String,
    val filePath: String?,
    val lineNumber: Int?,
    val timestamp: Long
)

@Entity(tableName = "build_artifacts")
data class BuildArtifactEntity(
    @PrimaryKey val artifactId: String,
    val jobId: String,
    val projectId: String,
    val projectName: String,
    val kind: String,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val signatureVerified: Boolean,
    val versionLabel: String,
    val createdAt: Long
)

@Entity(tableName = "device_profiles")
data class DeviceProfileEntity(
    @PrimaryKey val id: String,
    val androidRelease: String,
    val sdkInt: Int,
    val model: String,
    val primaryAbi: String,
    val cpuCores: Int,
    val totalRamBytes: Long?,
    val availableRamBytes: Long?,
    val internalFreeBytes: Long,
    val thermalStatusLabel: String,
    val batteryPercent: Int?,
    val isCharging: Boolean?,
    val effectivePerformanceMode: String,
    val capturedAt: Long
)

@Entity(tableName = "toolchains")
data class ToolchainEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val version: String,
    val license: String,
    val abi: String,
    val status: String,
    val executableOnAndroid: Boolean,
    val sha256: String,
    val testStatus: String,
    val note: String,
    val checkedAt: Long
)

@Entity(tableName = "dependencies")
data class DependencyEntity(
    @PrimaryKey val cacheId: String,
    val projectId: String,
    val coordinates: String,
    val ecosystem: String,
    val version: String,
    val resolvedOffline: Boolean,
    val sha256: String?,
    val note: String,
    val checkedAt: Long
)

@Entity(tableName = "security_reports")
data class SecurityReportEntity(
    @PrimaryKey val reportId: String,
    val projectId: String,
    val riskLevel: String,
    val secretHits: Int,
    val scriptWarnings: Int,
    val unsafeZipEntries: Int,
    val permissionsCsv: String,
    val findingsSummary: String,
    val scannedAt: Long
)

@Entity(tableName = "build_cache")
data class BuildCacheRecordEntity(
    @PrimaryKey val cacheKey: String,
    val projectId: String,
    val changedFiles: Int,
    val unchangedFiles: Int,
    val invalidEntriesRemoved: Int,
    val totalCacheBytes: Long,
    val updatedAt: Long
)

@Entity(tableName = "build_recovery")
data class BuildRecoveryEntity(
    @PrimaryKey val recoveryId: String,
    val jobId: String,
    val projectId: String,
    val projectName: String,
    val previousStatus: String,
    val recoveryStatus: String, // NEEDS_REVIEW, CLEANED, RETRY_READY
    val reason: String,
    val tempBytesCleaned: Long,
    val detectedAt: Long
)

@Dao
interface BuildSystemDao {
    @Query("SELECT * FROM build_jobs ORDER BY startedAt DESC")
    fun observeBuildJobs(): Flow<List<BuildJobEntity>>

    @Query("SELECT * FROM build_jobs WHERE status IN ('QUEUED', 'RUNNING')")
    suspend fun getIncompleteJobs(): List<BuildJobEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJob(job: BuildJobEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSteps(steps: List<BuildStepEntity>)

    @Query("SELECT * FROM build_steps WHERE jobId = :jobId ORDER BY stepOrder ASC")
    suspend fun getStepsForJob(jobId: String): List<BuildStepEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLogs(logs: List<BuildLogEntity>)

    @Query("SELECT * FROM build_logs WHERE jobId = :jobId ORDER BY id ASC")
    suspend fun getLogsForJob(jobId: String): List<BuildLogEntity>

    @Query("SELECT * FROM build_artifacts ORDER BY createdAt DESC")
    fun observeArtifacts(): Flow<List<BuildArtifactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArtifact(artifact: BuildArtifactEntity)

    @Query("DELETE FROM build_artifacts WHERE artifactId = :artifactId")
    suspend fun deleteArtifact(artifactId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDeviceProfile(profile: DeviceProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertToolchains(items: List<ToolchainEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDependencies(items: List<DependencyEntity>)

    @Query("DELETE FROM dependencies WHERE projectId = :projectId")
    suspend fun clearProjectDependencies(projectId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSecurityReport(report: SecurityReportEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBuildCache(record: BuildCacheRecordEntity)

    @Query("SELECT * FROM build_recovery ORDER BY detectedAt DESC")
    fun observeRecoveryEntries(): Flow<List<BuildRecoveryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveryEntry(entry: BuildRecoveryEntity)

    @Query("DELETE FROM build_recovery WHERE recoveryId = :recoveryId")
    suspend fun deleteRecoveryEntry(recoveryId: String)

    @Query("DELETE FROM build_recovery")
    suspend fun clearRecoveryEntries()
}
