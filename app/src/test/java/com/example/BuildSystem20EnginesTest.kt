package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.buildsystem.controller.TkBuildSystemController
import com.example.buildsystem.core.BuildSystemSecurity
import com.example.buildsystem.core.BuildTargetType
import com.example.buildsystem.core.DeviceCapabilities
import com.example.buildsystem.core.PerformanceMode
import com.example.buildsystem.core.ToolchainStatus
import com.example.buildsystem.core.WorkflowMode
import com.example.buildsystem.data.BuildJobEntity
import com.example.buildsystem.engines.BuildPlannerEngine
import com.example.buildsystem.engines.CacheEngine
import com.example.buildsystem.engines.DependencyEngine
import com.example.buildsystem.engines.LogDiagnosticsEngine
import com.example.buildsystem.engines.NativeBuildEngine
import com.example.buildsystem.engines.PerformanceEngine
import com.example.buildsystem.engines.ProjectAnalyzerEngine
import com.example.buildsystem.engines.ProjectScannerEngine
import com.example.buildsystem.engines.RecoveryEngine
import com.example.buildsystem.engines.RuntimeEngine
import com.example.buildsystem.engines.SchedulerEngine
import com.example.buildsystem.engines.SecurityEngine
import com.example.buildsystem.engines.SigningEngine
import com.example.buildsystem.engines.TestingEngine
import com.example.buildsystem.engines.ToolchainManagerEngine
import com.example.buildsystem.engines.WebBuildEngine
import com.example.buildsystem.engines.WorkflowEngine
import com.example.data.db.StudioDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BuildSystem20EnginesTest {

    private lateinit var context: Context
    private lateinit var db: StudioDatabase
    private lateinit var controller: TkBuildSystemController
    private lateinit var workspace: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, StudioDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        controller = TkBuildSystemController(context, db)
        workspace = File(context.cacheDir, "tk_bs_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        db.close()
        workspace.deleteRecursively()
    }

    @Test
    fun performanceEngine_throttlesOnThermalLowRamAndLowBattery() {
        val perf = PerformanceEngine()
        val base = DeviceCapabilities(
            androidRelease = "16", sdkInt = 36, manufacturer = "Test", model = "Phone",
            supportedAbis = listOf("arm64-v8a"), primaryAbi = "arm64-v8a", cpuArchitecture = "aarch64",
            cpuCores = 8, totalRamBytes = 8L * 1024 * 1024 * 1024, availableRamBytes = 4L * 1024 * 1024 * 1024,
            lowMemory = false, appMemoryClassMb = 256, appLargeMemoryClassMb = 512,
            maxJvmHeapBytes = 512L * 1024 * 1024, usedJvmHeapBytes = 64L * 1024 * 1024,
            internalFreeBytes = 10L * 1024 * 1024 * 1024, internalTotalBytes = 64L * 1024 * 1024 * 1024,
            cacheFreeBytes = 5L * 1024 * 1024 * 1024, thermalStatusCode = 0, thermalStatusLabel = "None",
            batteryPercent = 80, isCharging = false
        )
        assertEquals(PerformanceMode.PERFORMANCE, perf.calculateBudget(base, PerformanceMode.PERFORMANCE).effectiveMode)

        val warm = base.copy(thermalStatusCode = 3, thermalStatusLabel = "Severe")
        val warmBudget = perf.calculateBudget(warm, PerformanceMode.PERFORMANCE)
        assertEquals(PerformanceMode.THERMAL_SAFE, warmBudget.effectiveMode)
        assertNotNull(warmBudget.throttledReason)
        assertEquals(1, warmBudget.maxWorkers)

        val lowRam = base.copy(availableRamBytes = 256L * 1024 * 1024)
        assertEquals(PerformanceMode.LITE, perf.calculateBudget(lowRam, PerformanceMode.BALANCED).effectiveMode)

        val lowBat = base.copy(batteryPercent = 10, isCharging = false)
        assertEquals(PerformanceMode.BATTERY_SAFE, perf.calculateBudget(lowBat, PerformanceMode.PERFORMANCE).effectiveMode)
    }

    @Test
    fun scannerAndSecurityEngine_blockZipSlipAndDetectSecretsAndPermissions() {
        val scanner = ProjectScannerEngine()
        val zipFile = File(workspace, "evil.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("../escape.txt"))
            zos.write("boom".toByteArray())
            zos.closeEntry()
        }
        val dest = File(workspace, "out")
        assertTrue(scanner.extractZipSafely(zipFile, dest).isFailure)

        val proj = File(workspace, "sec_proj").apply { mkdirs() }
        File(proj, "AndroidManifest.xml").writeText(
            """<manifest><uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE"/></manifest>"""
        )
        File(proj, "config.js").writeText("""const token = "ghp_1234567890abcdefghijklmnop";""")
        val scan = scanner.scanDirectory(proj)
        val report = SecurityEngine().auditProject("p1", scan)
        assertTrue(report.secretHits >= 1)
        assertEquals("CRITICAL", report.riskLevel)
        assertTrue(report.permissionsFound.contains("android.permission.MANAGE_EXTERNAL_STORAGE"))
    }

    @Test
    fun projectAnalyzerAndToolchainManager_reportHonestAvailability() {
        val proj = File(workspace, "kt_app").apply { mkdirs() }
        File(proj, "settings.gradle.kts").writeText("""include(":app")""")
        File(proj, "app/src/main").mkdirs()
        File(proj, "app/build.gradle.kts").writeText(
            """
            android {
                compileSdk = 35
                defaultConfig { applicationId = "com.demo.kt"; minSdk = 24; targetSdk = 35 }
            }
            dependencies { implementation("androidx.core:core-ktx:1.15.0") }
            """.trimIndent()
        )
        File(proj, "app/src/main/AndroidManifest.xml").writeText("""<manifest package="com.demo.kt" />""")
        File(proj, "app/src/main/MainActivity.kt").writeText("class MainActivity {}")

        val scan = ProjectScannerEngine().scanDirectory(proj)
        val analysis = ProjectAnalyzerEngine().analyze("kt1", "KtDemo", scan)
        assertEquals("Android Kotlin", analysis.detectedKind)
        assertEquals(35, analysis.compileSdk)
        assertEquals(BuildTargetType.ANDROID_KOTLIN_APK, analysis.recommendedTarget)
        assertFalse(analysis.compatibleOffline)
        assertTrue(analysis.compatibilityIssues.any { it.contains("gradle-wrapper.jar") })

        val tools = ToolchainManagerEngine(context).inspectToolchains()
        assertTrue(tools.any { it.id == "aapt2" && it.status == ToolchainStatus.AVAILABLE_VERIFIED })
        assertTrue(tools.any { it.id == "javac" && it.status == ToolchainStatus.MISSING })
        assertTrue(tools.any { it.id == "kotlinc" && it.status == ToolchainStatus.MISSING })
        assertTrue(tools.any { it.id == "clang_llvm" && it.status == ToolchainStatus.MISSING })
        assertTrue(tools.any { it.id == "nodejs_runtime" && it.status == ToolchainStatus.MISSING })
    }

    @Test
    fun nativeBuildEngine_validatesElfHeadersAndBlocksMissingNdk() {
        val native = NativeBuildEngine()
        val fakeSo = File(workspace, "libtest.so")
        val hdr = ByteArray(24)
        hdr[0] = 0x7F; hdr[1] = 'E'.code.toByte(); hdr[2] = 'L'.code.toByte(); hdr[3] = 'F'.code.toByte()
        hdr[4] = 2 // 64-bit
        hdr[5] = 1 // little-endian
        hdr[18] = 183.toByte(); hdr[19] = 0 // EM_AARCH64 -> arm64-v8a
        fakeSo.writeBytes(hdr)

        val elf = native.inspectElfSharedLibrary(fakeSo)
        assertTrue(elf.isValidElf)
        assertTrue(elf.is64Bit)
        assertEquals("arm64-v8a", elf.abi)

        val badSo = File(workspace, "bad.so").apply { writeText("not an elf") }
        assertFalse(native.inspectElfSharedLibrary(badSo).isValidElf)

        val scan = ProjectScannerEngine().scanDirectory(workspace)
        val blocked = native.buildNativeBlockedOutcome(scan)
        assertEquals("BLOCKED", blocked.status)
        assertNull(blocked.outputFile)
    }

    @Test
    fun dependencyEngine_haltsOnMissingOfflineArtifactAndVerifiesPresentOne() {
        val kitDir = File(workspace, "kit").apply { mkdirs() }
        val depDir = File(kitDir, "repositories/maven/com/example/lib/1.0.0").apply { mkdirs() }
        val jar = File(depDir, "lib-1.0.0.jar").apply { writeBytes("dummy-jar-bytes".toByteArray()) }
        File(depDir, "lib-1.0.0.jar.sha256").writeText(BuildSystemSecurity.sha256File(jar))

        val proj = File(workspace, "dep_proj").apply { mkdirs() }
        File(proj, "build.gradle.kts").writeText(
            """
            dependencies {
                implementation("com.example:lib:1.0.0")
                implementation("com.missing:ghost:9.9.9")
            }
            """.trimIndent()
        )
        val scan = ProjectScannerEngine().scanDirectory(proj)
        val analysis = ProjectAnalyzerEngine().analyze("dp1", "DepDemo", scan)
        val report = DependencyEngine(kitDir).checkOfflineDependencies(analysis)
        assertEquals(2, report.items.size)
        assertEquals(1, report.missingCount)
        assertFalse(report.allSatisfiedOffline)
        assertTrue(report.items.first { it.coordinates == "com.example:lib:1.0.0" }.resolvedOffline)
        assertFalse(report.items.first { it.coordinates == "com.missing:ghost:9.9.9" }.resolvedOffline)
    }

    @Test
    fun endToEnd_staticWebAndWrapperApkBuildVerify_andHostTargetsBlockedHonestly() = runBlocking {
        val webDir = File(workspace, "real_web").apply { mkdirs() }
        File(webDir, "index.html").writeText("<!doctype html><html><body><h1>TK Studio Live</h1></body></html>")
        File(webDir, "app.js").writeText("console.log('ready');")
        File(webDir, "data.json").writeText("""{"ok": true}""")

        // 1. Real STATIC_WEB build
        val webResult = controller.executeBuild(
            projectDir = webDir,
            projectId = "web_1",
            projectName = "DemoWeb",
            packageName = "com.tkofficial.demoweb",
            target = BuildTargetType.STATIC_WEB,
            variant = "default",
            workflowMode = WorkflowMode.AUTO,
            requestedPerfMode = PerformanceMode.BALANCED
        )
        assertEquals("COMPLETED", webResult.status)
        assertEquals(0, webResult.exitCode)
        assertNotNull(webResult.outputPath)
        assertTrue(File(webResult.outputPath!!).exists())
        assertTrue(webResult.testReport?.allPassed == true)

        // 2. Real WEB_WRAPPER_APK build & signing verification
        val apkResult = controller.executeBuild(
            projectDir = webDir,
            projectId = "web_1",
            projectName = "DemoWebApk",
            packageName = "com.tkofficial.demoweb",
            target = BuildTargetType.WEB_WRAPPER_APK,
            variant = "debug",
            workflowMode = WorkflowMode.AUTO,
            requestedPerfMode = PerformanceMode.BALANCED
        )
        assertEquals("COMPLETED", apkResult.status)
        assertTrue(apkResult.signatureVerified)
        assertTrue(apkResult.testReport?.allPassed == true)
        assertTrue(File(apkResult.outputPath!!).exists())

        // 3. Real WEB_WRAPPER_AAB build & verification
        val aabResult = controller.executeBuild(
            projectDir = webDir,
            projectId = "web_1",
            projectName = "DemoWebAab",
            packageName = "com.tkofficial.demoweb",
            target = BuildTargetType.WEB_WRAPPER_AAB,
            variant = "debug",
            workflowMode = WorkflowMode.AUTO,
            requestedPerfMode = PerformanceMode.BALANCED
        )
        assertEquals("COMPLETED", aabResult.status)
        assertTrue(aabResult.testReport?.allPassed == true)

        // 4. Honest BLOCKED status for missing host toolchains (never fake success!)
        val hostTargets = listOf(
            BuildTargetType.JAVA_JAR,
            BuildTargetType.KOTLIN_JAR,
            BuildTargetType.ANDROID_JAVA_APK,
            BuildTargetType.ANDROID_KOTLIN_APK,
            BuildTargetType.NATIVE_SO,
            BuildTargetType.STATIC_FRAMEWORK_WEB
        )
        hostTargets.forEach { target ->
            val res = controller.executeBuild(
                projectDir = webDir,
                projectId = "host_1",
                projectName = "HostProj",
                packageName = "com.tkofficial.host",
                target = target,
                variant = "debug",
                workflowMode = WorkflowMode.AUTO,
                requestedPerfMode = PerformanceMode.BALANCED
            )
            assertEquals("Expected BLOCKED for $target", "BLOCKED", res.status)
            assertNull("Must not emit fake artifact for $target", res.outputPath)
            assertTrue(res.blockingReasons.isNotEmpty())
        }

        // Verify Room persistence populated jobs & artifacts
        val storedJobs = db.buildSystemDao().observeBuildJobs().first()
        assertTrue(storedJobs.size >= 9)
        val storedArtifacts = db.buildSystemDao().observeArtifacts().first()
        assertEquals(3, storedArtifacts.size)
    }

    @Test
    fun recoveryEngine_marksInterruptedJobsNeverCompletedAndCleansStaging() = runBlocking {
        val staging = File(context.filesDir, "tkstudio/builds/_staging_orphan_test").apply { mkdirs() }
        File(staging, "temp.bin").writeBytes(ByteArray(1024))

        db.buildSystemDao().upsertJob(
            BuildJobEntity(
                jobId = "job_crash_1",
                projectId = "p_crash",
                projectName = "CrashApp",
                targetId = "static_web",
                variant = "default",
                workflowMode = "AUTO",
                status = "RUNNING",
                exitCode = -1,
                outputPath = null,
                outputSha256 = null,
                outputSizeBytes = 0L,
                signatureVerified = false,
                summaryMessage = "In progress",
                blockingReasons = "",
                startedAt = 1000L,
                finishedAt = 1000L
            )
        )

        val count = controller.recoverInterruptedJobsOnStartup()
        assertEquals(1, count)
        assertFalse(staging.exists())
        val recoveredJob = db.buildSystemDao().observeBuildJobs().first().first { it.jobId == "job_crash_1" }
        assertEquals("INTERRUPTED", recoveredJob.status)
        assertTrue(db.buildSystemDao().observeRecoveryEntries().first().isNotEmpty())
    }

    @Test
    fun remainingEngines_workflowSchedulerCacheDiagnosticsOfflineKitRuntime_workAsExpected() = runBlocking {
        // OfflineKitManager
        val kitReport = controller.offlineKitManager.verifyKit()
        assertTrue(kitReport.verifiedCount >= 4)
        assertTrue(kitReport.missingCount >= 10)
        assertEquals(0, kitReport.mismatchCount)

        // Diagnostics redaction + file:line parsing
        val parsed = LogDiagnosticsEngine().parseCompilerOutput(
            """MainActivity.kt:42: error: unresolved reference foo token=ghp_1234567890abcdefghijklmnop"""
        )
        assertEquals(1, parsed.size)
        assertEquals("ERROR", parsed.first().level)
        assertEquals(42, parsed.first().lineNumber)
        assertTrue(parsed.first().message.contains("REDACTED"))

        // CacheEngine diff
        val cacheDir = File(workspace, "cache").apply { mkdirs() }
        val projDir = File(workspace, "cproj").apply { mkdirs() }
        File(projDir, "a.txt").writeText("v1")
        val cacheEngine = CacheEngine(cacheDir)
        val (eval1, hashes1) = cacheEngine.evaluateIncrementalDiff("cp", projDir, emptyMap())
        assertEquals(1, eval1.changedFiles)
        val (eval2, _) = cacheEngine.evaluateIncrementalDiff("cp", projDir, hashes1)
        assertEquals(0, eval2.changedFiles)
        assertEquals(1, eval2.unchangedFiles)

        // SchedulerEngine queue & cancel
        val sched = SchedulerEngine()
        sched.enqueue("j1", "p1", priority = 2)
        assertTrue(sched.cancelJob("j1"))
        assertEquals("CANCELLED", sched.snapshot().first().status)

        // WorkflowEngine conditional steps
        val caps = controller.deviceDetectionEngine.detectCapabilities()
        val tools = ToolchainManagerEngine(context).inspectToolchains()
        val analysis = ProjectAnalyzerEngine().analyze("w1", "W", ProjectScannerEngine().scanDirectory(projDir))
        val plan = BuildPlannerEngine().createPlan(analysis, BuildTargetType.STATIC_WEB, "default", WorkflowMode.CUSTOM, caps, tools, customStepToggles = mapOf("cache_check" to false))
        val filtered = WorkflowEngine().filterExecutableSteps(plan.steps, WorkflowMode.CUSTOM, isApkTarget = false, isSignedTarget = false, isAndroidOrWeb = true)
        assertTrue(filtered.none { it.stepId == "cache_check" })
        assertTrue(filtered.none { it.stepId == "align_archive" })

        // RuntimeEngine rejects empty command
        val rtRes = RuntimeEngine().executeCommand(emptyList(), workspace)
        assertFalse(rtRes.succeeded)

        // Engine matrix contains exactly 20 distinct engines
        val budget = PerformanceEngine().calculateBudget(caps, PerformanceMode.BALANCED)
        val matrix = controller.getEngineMatrix(caps, budget, tools, kitReport)
        assertEquals(20, matrix.size)
        assertEquals((1..20).toList(), matrix.map { it.number })
    }
}
