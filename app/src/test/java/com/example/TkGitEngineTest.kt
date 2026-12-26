package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ApkToolRepository
import com.example.data.ProjectWorkspaceRepository
import com.example.data.SigningRepository
import com.example.data.db.StudioDatabase
import com.example.data.db.TkGitBuildHistoryEntity
import com.example.data.tkgit.TkGitBuildConfig
import com.example.data.tkgit.TkGitBuildEngine
import com.example.data.tkgit.TkGitBuildMode
import com.example.data.tkgit.TkGitBuildTypeKind
import com.example.data.tkgit.TkGitErrorAndRepairEngine
import com.example.data.tkgit.TkGitKeystoreAndVerifierEngine
import com.example.data.tkgit.TkGitOfflineReadiness
import com.example.data.tkgit.TkGitProjectDetector
import com.example.data.tkgit.TkGitRepairTier
import com.example.data.tkgit.TkGitStageState
import com.example.data.tkgit.TkGitStorageManager
import com.example.data.tkgit.TkGitToolchainAndDependencyEngine
import com.example.data.tkgit.TkGitVariant
import com.example.data.tkgit.TkGitZipImporter
import com.example.model.AppSettingsState
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.StudioThemeId
import com.example.ui.theme.TKStudioTheme
import com.example.ui.theme.ThemeBrightnessMode
import com.example.viewmodel.StudioUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TkGitEngineTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeScreenReplacesApkInspectorWithFolderStyledTkGitEntry() {
        var navigatedToTkGit = false
        composeRule.setContent {
            TKStudioTheme(themeId = StudioThemeId.CYBER_BLUE, brightnessMode = ThemeBrightnessMode.DARK) {
                HomeScreen(
                    state = StudioUiState(isInitializing = false),
                    settings = AppSettingsState(),
                    onCreateProject = { _, _, _ -> },
                    onImportZip = {},
                    onCancelImport = {},
                    onOpenProjectInLiveCoding = {},
                    onOpenProjectExplorer = {},
                    onNavigateLiveCoding = {},
                    onNavigateBuildCenter = {},
                    onNavigateTkGit = { navigatedToTkGit = true },
                    onNavigateApkInspector = {},
                    onNavigateToolchain = {},
                    onNavigateGitCi = {},
                    onNavigateTutorials = {},
                    onNavigateSigning = {},
                    onNavigateSecurity = {},
                    onNavigateBackup = {},
                    onNavigateAssetStudio = {},
                    onNavigateUtilities = {},
                    onNavigateTestQa = {},
                    onNavigateSettings = {},
                    onRestoreDraft = {},
                    onDismissDraft = {},
                    onNavigateManualBuild = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("quick_action_manual_build").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("quick_action_quick_build").assertDoesNotExist()
        composeRule.onNodeWithTag("quick_action_tk_git").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("TK Git").assertIsDisplayed()
        composeRule.onNodeWithText("APK Inspector").assertDoesNotExist()
        composeRule.onNodeWithTag("quick_action_tk_git").performClick()
        assertTrue(navigatedToTkGit)
    }

    @Test
    fun zipImporterDiscoversNestedRootPreservesBackupAndRejectsCorruptOrZipSlip() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, StudioDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = TkGitStorageManager(context).also { it.ensureHierarchyInitialized() }
        val workspaceRepo = ProjectWorkspaceRepository(context)
        val importer = TkGitZipImporter(context, storage, workspaceRepo)
        val scratch = createTempDirectory("tkgit_zip_test").toFile()

        try {
            // 1. Nested archive wrapper folder (`Repo-main/my_app/...`) -> promoted automatically
            val nestedZip = File(scratch, "NestedAndroidRepo.zip")
            ZipOutputStream(FileOutputStream(nestedZip)).use { zos ->
                fun writeEntry(path: String, body: String) {
                    zos.putNextEntry(ZipEntry(path))
                    zos.write(body.toByteArray())
                    zos.closeEntry()
                }
                writeEntry("Repo-main/my_app/settings.gradle.kts", "include(\":app\")")
                writeEntry("Repo-main/my_app/app/build.gradle.kts", "plugins { id(\"com.android.application\") }\nandroid { namespace = \"com.tkofficial.nested\" }")
                writeEntry("Repo-main/my_app/app/src/main/AndroidManifest.xml", "<manifest package=\"com.tkofficial.nested\"><application/></manifest>")
                writeEntry("Repo-main/my_app/app/src/main/java/Main.kt", "package com.tkofficial.nested\nfun greet() = \"ok\"")
            }

            val imported = importer.importZipFile(nestedZip).getOrThrow()
            assertTrue(imported.promotedFromSubdir)
            assertTrue(File(imported.originalZipBackupPath).exists())
            assertTrue(File(imported.detectedRootPath, "settings.gradle.kts").exists())
            assertEquals("com.tkofficial.nested", imported.project.packageId)

            // 2. Corrupted archive fails cleanly
            val corruptFile = File(scratch, "broken.zip").apply { writeText("NOT_A_ZIP_ARCHIVE") }
            val corruptRes = importer.importZipFile(corruptFile)
            assertTrue(corruptRes.isFailure)

            // 3. Zip-Slip traversal archive fails cleanly
            val slipZip = File(scratch, "evil.zip")
            ZipOutputStream(FileOutputStream(slipZip)).use { zos ->
                zos.putNextEntry(ZipEntry("../../outside_pwned.txt"))
                zos.write("bad".toByteArray())
                zos.closeEntry()
            }
            val slipRes = importer.importZipFile(slipZip)
            assertTrue(slipRes.isFailure)
        } finally {
            scratch.deleteRecursively()
            db.close()
        }
    }

    @Test
    fun detectorParsesMultiModuleCatalogGroovyKotlinJavaAndDetectsConflictsAndRepairs() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = TkGitStorageManager(context).also { it.ensureHierarchyInitialized() }
        val toolchainEngine = TkGitToolchainAndDependencyEngine(context, storage)
        val repairEngine = TkGitErrorAndRepairEngine(storage)
        val dir = createTempDirectory("tkgit_detect_test").toFile()

        try {
            // Multi-module project with libs.versions.toml, AGP 9.x + stale Gradle 7.5 conflict, cleartext manifest, local.properties
            val multiDir = File(dir, "multi").apply { mkdirs() }
            File(multiDir, "settings.gradle.kts").writeText("include(\":app\", \":core\")")
            File(multiDir, "local.properties").writeText("sdk.dir=C:\\\\Users\\\\dev\\\\Android\\\\Sdk\n")
            File(multiDir, "gradle/wrapper").apply { mkdirs() }
            File(multiDir, "gradle/wrapper/gradle-wrapper.properties").writeText(
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-7.5-bin.zip"
            )
            File(multiDir, "gradle/libs.versions.toml").writeText(
                """
                [versions]
                agp = "9.0.1"
                kotlin = "2.2.10"
                [libraries]
                androidx-core = { group = "androidx.core", name = "core-ktx", version = "1.17.0" }
                [plugins]
                android-application = { id = "com.android.application", version.ref = "agp" }
                """.trimIndent()
            )
            File(multiDir, "build.gradle.kts").writeText("plugins { alias(libs.plugins.android.application) apply false }")
            File(multiDir, "app/src/main/java/com/example").apply { mkdirs() }
            File(multiDir, "app/src/main/java/com/example/App.kt").writeText("package com.example\nclass App")
            File(multiDir, "app/src/main/java/com/example/Helper.java").writeText("package com.example;\npublic class Helper {}")
            File(multiDir, "app/src/main/AndroidManifest.xml").writeText(
                "<manifest package=\"com.tkofficial.multi\"><application android:usesCleartextTraffic=\"true\"/></manifest>"
            )
            File(multiDir, "app/build.gradle.kts").writeText(
                """
                plugins { id("com.android.application") }
                android {
                    namespace = "com.tkofficial.multi"
                    compileSdk = 36
                    defaultConfig { minSdk = 24; targetSdk = 36; versionCode = 3; versionName = "1.2.0" }
                }
                dependencies {
                    implementation(libs.androidx.core)
                    implementation("com.squareup.okhttp3:okhttp:4.12.0")
                }
                """.trimIndent()
            )
            File(multiDir, "core").apply { mkdirs() }
            File(multiDir, "core/build.gradle").writeText(
                """
                plugins { id 'com.android.library' }
                android { namespace 'com.tkofficial.core'; compileSdk 36 }
                dependencies { implementation 'com.squareup.okhttp3:okhttp:4.9.3' }
                """.trimIndent()
            )

            val analysis = TkGitProjectDetector.analyzeProjectDirectory("p_multi", "MultiApp", multiDir)
            assertEquals(TkGitBuildTypeKind.MULTI_MODULE_GRADLE, analysis.buildTypeKind)
            assertEquals("Mixed Kotlin DSL + Groovy", analysis.gradleDslLabel)
            assertTrue(analysis.isMultiModule)
            assertTrue(analysis.hasVersionCatalog)
            assertEquals("9.0.1", analysis.agpVersion)
            assertEquals("7.5", analysis.gradleWrapperVersion)
            assertEquals(1, analysis.totalKotlinFiles)
            assertEquals(1, analysis.totalJavaFiles)

            val audit = toolchainEngine.auditProjectToolchainAndDependencies(analysis, hasKeystoreSelected = false, isReleaseVariant = false)
            assertEquals(TkGitOfflineReadiness.INCOMPATIBLE_TOOLCHAIN, audit.readiness)
            assertTrue(audit.compatibilityMatrix.any { !it.compatible && it.componentPair.contains("AGP") })
            assertTrue(audit.missingDependencies.any { it.contains("okhttp") })
            assertTrue(audit.versionConflicts.any { it.contains("okhttp") })

            // Repair proposals include Safe Auto Fix for local.properties + Approval fixes for wrapper & cleartext manifest
            val proposals = repairEngine.generateRepairProposals(multiDir, analysis, emptyList())
            assertTrue(proposals.any { it.tier == TkGitRepairTier.SAFE_AUTO_FIX && it.id == "fix_local_props" })
            val wrapperFix = proposals.firstOrNull { it.id == "fix_gradle_wrapper" }
            assertNotNull(wrapperFix)
            assertEquals(TkGitRepairTier.APPROVAL_REQUIRED, wrapperFix!!.tier)

            val repairMsg = repairEngine.applyRepairWithBackup(multiDir, wrapperFix).getOrThrow()
            assertTrue(repairMsg.contains("Backup saved"))
            assertTrue(File(multiDir, "gradle/wrapper/gradle-wrapper.properties").readText().contains("gradle-9.3.1"))

            // Pure Groovy Java-only project detection
            val javaDir = File(dir, "java_only").apply { mkdirs() }
            File(javaDir, "build.gradle").writeText("plugins { id 'com.android.application' }\nandroid { namespace 'com.tkofficial.javaapp'; compileSdk 36 }")
            File(javaDir, "src/main/AndroidManifest.xml").apply { parentFile?.mkdirs(); writeText("<manifest package=\"com.tkofficial.javaapp\"/>") }
            File(javaDir, "src/main/java/Main.java").apply { parentFile?.mkdirs(); writeText("public class Main {}") }
            val javaAnalysis = TkGitProjectDetector.analyzeProjectDirectory("p_java", "JavaOnly", javaDir)
            assertEquals(TkGitBuildTypeKind.JAVA_ANDROID, javaAnalysis.buildTypeKind)
            assertEquals("Groovy (.gradle)", javaAnalysis.gradleDslLabel)
            assertEquals(1, javaAnalysis.totalJavaFiles)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun debugAndReleaseBuildsProduceVerifiedSignedApksAndEnforceReleaseSigningAndMissingDepGates() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, StudioDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = TkGitStorageManager(context).also { it.ensureHierarchyInitialized() }
        val signingRepo = SigningRepository(context)
        val apkRepo = ApkToolRepository(context)
        val toolchainEngine = TkGitToolchainAndDependencyEngine(context, storage)
        val keystoreVerifier = TkGitKeystoreAndVerifierEngine(context, storage, signingRepo, apkRepo)
        val repairEngine = TkGitErrorAndRepairEngine(storage)
        val buildEngine = TkGitBuildEngine(context, storage, toolchainEngine, keystoreVerifier, repairEngine, signingRepo)
        val scratch = createTempDirectory("tkgit_build_test").toFile()

        try {
            // 1. Web-to-APK project -> Debug APK build + signature verification
            val webDir = File(scratch, "web_shop").apply { mkdirs() }
            File(webDir, "index.html").writeText("<!doctype html><html><body><h1>TK Git Store</h1></body></html>")
            val webMeta = ProjectMetadata(
                id = "t_web1",
                name = "TKGitShop",
                directoryPath = webDir.absolutePath,
                type = ProjectType.WEB_TO_APK,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 64L,
                fileCount = 1,
                entryFile = "index.html",
                packageId = "com.tkofficial.tkgitshop"
            )

            val debugResult = buildEngine.executeBuild(
                project = webMeta,
                config = TkGitBuildConfig(mode = TkGitBuildMode.AUTOMATIC, variant = TkGitVariant.DEBUG),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }

            assertTrue("Expected Debug APK build success: ${debugResult.summaryMessage}", debugResult.success)
            assertFalse(debugResult.blockedByPlatformLimit)
            assertNotNull(debugResult.outputApkPath)
            assertTrue(File(debugResult.outputApkPath!!).exists())
            assertTrue(File(debugResult.logFilePath!!).exists())
            assertTrue(File(debugResult.reportFilePath!!).exists())
            assertEquals(15, debugResult.stages.count { it.state == TkGitStageState.COMPLETED })
            assertEquals(true, debugResult.apkVerification?.allPassed)
            assertEquals("com.tkofficial.tkgitshop", debugResult.apkVerification?.packageName)

            // 2. Release build without Keystore must FAIL honestly
            val noKsRelease = buildEngine.executeBuild(
                project = webMeta,
                config = TkGitBuildConfig(mode = TkGitBuildMode.MANUAL, variant = TkGitVariant.RELEASE),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }
            assertFalse(noKsRelease.success)
            assertTrue(noKsRelease.errorDiagnostics.any { it.category.contains("Signing") })

            // 3. Release build WITH generated encrypted keystore must SUCCEED and match cert fingerprint
            val ksProfile = keystoreVerifier.generateKeystoreProfile(
                alias = "tkgit_rel_cert",
                commonName = "MR TK",
                organization = "TK OFFICIAL",
                algorithm = "EC",
                keySize = 256,
                validityYears = 25,
                password = "secret_release_pass"
            ).getOrThrow()
            val releaseResult = buildEngine.executeBuild(
                project = webMeta,
                config = TkGitBuildConfig(mode = TkGitBuildMode.MANUAL, variant = TkGitVariant.RELEASE),
                selectedKeystore = ksProfile,
                keystorePassword = "secret_release_pass"
            ) { _, _, _, _, _ -> }
            assertTrue("Expected Release build success: ${releaseResult.summaryMessage}", releaseResult.success)
            assertEquals(true, releaseResult.apkVerification?.allPassed)

            // Also verify Release APK with Android SDK apksigner/aapt2 if available on host
            val sdkBuildTools = File("/opt/android/sdk/build-tools/36.0.0")
            if (sdkBuildTools.isDirectory) {
                val proc = ProcessBuilder(
                    File(sdkBuildTools, "apksigner").absolutePath,
                    "verify", "--min-sdk-version", "24", "--verbose", releaseResult.outputApkPath!!
                ).redirectErrorStream(true).start()
                val out = proc.inputStream.bufferedReader().readText()
                assertEquals("apksigner failed:\n$out", 0, proc.waitFor())
            }

            // 4. Missing dependency project in strict offline mode -> BLOCKED honestly (never outputs fake APK)
            val externalDir = File(scratch, "compose_ext").apply { mkdirs() }
            File(externalDir, "settings.gradle.kts").writeText("include(\":app\")")
            File(externalDir, "app/src/main/java").apply { mkdirs() }
            File(externalDir, "app/src/main/java/Main.kt").writeText("class Main")
            File(externalDir, "app/src/main/AndroidManifest.xml").writeText("<manifest package=\"com.tkofficial.ext\"/>")
            File(externalDir, "app/build.gradle.kts").writeText(
                """
                plugins { id("com.android.application") }
                android { namespace = "com.tkofficial.ext"; compileSdk = 36 }
                dependencies { implementation("androidx.compose.material3:material3:1.4.0") }
                """.trimIndent()
            )
            val extMeta = ProjectMetadata(
                id = "t_ext",
                name = "ComposeExternal",
                directoryPath = externalDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 100L,
                fileCount = 3,
                entryFile = "app/src/main/java/Main.kt",
                packageId = "com.tkofficial.ext"
            )
            val blockedRes = buildEngine.executeBuild(
                project = extMeta,
                config = TkGitBuildConfig(
                    mode = TkGitBuildMode.AUTOMATIC,
                    variant = TkGitVariant.DEBUG,
                    strictOfflineMode = true,
                    allowOnDeviceUiAstFallback = false
                ),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }
            assertFalse(blockedRes.success)
            assertTrue(blockedRes.blockedByPlatformLimit)
            assertTrue(blockedRes.outputApkPath == null)

            // 5. Even in ADVANCED mode with allowOnDeviceUiAstFallback=true, native Android project must fail honestly without fake template APK
            val uiAstRes = buildEngine.executeBuild(
                project = extMeta,
                config = TkGitBuildConfig(
                    mode = TkGitBuildMode.ADVANCED,
                    variant = TkGitVariant.DEBUG,
                    strictOfflineMode = false,
                    allowOnDeviceUiAstFallback = true
                ),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }
            assertFalse("Native project must not fall back to fake NativeAppActivity APK", uiAstRes.success)
            assertTrue(uiAstRes.blockedByPlatformLimit)
            assertEquals(null, uiAstRes.outputApkPath)

            // 6. Room Database TkGitBuildHistoryEntity persistence check
            val dao = db.studioDao()
            dao.upsertTkGitBuild(
                TkGitBuildHistoryEntity(
                    buildId = releaseResult.buildId,
                    projectId = webMeta.id,
                    projectName = webMeta.name,
                    projectPath = webMeta.directoryPath,
                    buildDate = System.currentTimeMillis(),
                    buildVariant = "Release",
                    buildMode = "Manual",
                    buildStatus = "SUCCESS",
                    buildDurationMs = releaseResult.durationMs,
                    gradleVersion = releaseResult.gradleVersionUsed,
                    jdkVersion = releaseResult.jdkRuntimeUsed,
                    apkLocation = releaseResult.outputApkPath!!,
                    apkSizeBytes = File(releaseResult.outputApkPath).length(),
                    packageName = "com.tkofficial.tkgitshop",
                    versionName = "1.0.0",
                    versionCode = 1,
                    signingVerified = true,
                    signingSchemes = "v1+v2",
                    certFingerprint = ksProfile.sha256Fingerprint,
                    errorReportLocation = releaseResult.reportFilePath!!,
                    logLocation = releaseResult.logFilePath!!
                )
            )
            val rows = dao.observeTkGitBuilds().first()
            assertEquals(1, rows.size)
            assertEquals(releaseResult.buildId, rows.first().buildId)

            // 7. Cancellation leaves no broken APK and writes cancellation log
            val cancelJob = async {
                buildEngine.executeBuild(
                    project = webMeta,
                    config = TkGitBuildConfig(),
                    selectedKeystore = null,
                    keystorePassword = ""
                ) { pct, _, _, _, _ ->
                    if (pct >= 20) throw CancellationException("User cancelled test")
                }
            }
            val cancelResult = cancelJob.await()
            assertFalse(cancelResult.success)
            assertTrue(cancelResult.cancelled)
            assertEquals(null, cancelResult.outputApkPath)
        } finally {
            scratch.deleteRecursively()
            db.close()
        }
    }

    @Test
    fun fullAgpComposeRoomProjectNeverEmitsFakeNativeAppApkInAutomaticMode() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = TkGitStorageManager(context).also { it.ensureHierarchyInitialized() }
        val signingRepo = SigningRepository(context)
        val apkRepo = ApkToolRepository(context)
        val toolchainEngine = TkGitToolchainAndDependencyEngine(context, storage)
        val keystoreVerifier = TkGitKeystoreAndVerifierEngine(context, storage, signingRepo, apkRepo)
        val repairEngine = TkGitErrorAndRepairEngine(storage)
        val buildEngine = TkGitBuildEngine(context, storage, toolchainEngine, keystoreVerifier, repairEngine, signingRepo)
        val scratch = createTempDirectory("tkgit_full_agp_gate").toFile()

        try {
            // 1. Full AGP 9.1.1 + Compose + Room + libs.versions.toml project (applicationId after namespace)
            val fullDir = File(scratch, "tk_studio_full").apply { mkdirs() }
            File(fullDir, "settings.gradle.kts").writeText("include(\":app\")")
            File(fullDir, "gradle/wrapper").mkdirs()
            File(fullDir, "gradle/wrapper/gradle-wrapper.properties").writeText(
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-9.3.1-bin.zip"
            )
            File(fullDir, "gradle/libs.versions.toml").writeText(
                """
                [versions]
                agp = "9.1.1"
                kotlin = "2.2.10"
                room = "2.7.2"
                [libraries]
                androidx-compose-material3 = { group = "androidx.compose.material3", name = "material3", version = "1.4.0" }
                androidx-room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }
                [plugins]
                android-application = { id = "com.android.application", version.ref = "agp" }
                """.trimIndent()
            )
            File(fullDir, "build.gradle.kts").writeText("plugins { alias(libs.plugins.android.application) apply false }")
            File(fullDir, "app/build.gradle.kts").apply {
                parentFile?.mkdirs()
                writeText(
                    """
                    plugins { alias(libs.plugins.android.application) }
                    android {
                        namespace = "com.example"
                        compileSdk = 36
                        defaultConfig {
                            applicationId = "com.tkofficial.tkstudio"
                            minSdk = 24
                            targetSdk = 36
                            versionCode = 7
                            versionName = "0.6.8"
                        }
                    }
                    dependencies {
                        implementation(libs.androidx.compose.material3)
                        "ksp"(libs.androidx.room.compiler)
                    }
                    """.trimIndent()
                )
            }
            File(fullDir, "app/src/main/AndroidManifest.xml").apply {
                parentFile?.mkdirs()
                writeText("""<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application/></manifest>""")
            }
            File(fullDir, "app/src/main/java/com/example/MainActivity.kt").apply {
                parentFile?.mkdirs()
                writeText(
                    """
                    package com.example
                    import androidx.compose.material3.Text
                    import androidx.room.Database
                    fun AppRoot() { Text("TK Studio") }
                    """.trimIndent()
                )
            }

            val detected = TkGitProjectDetector.analyzeProjectDirectory("p_full", "TK Studio", fullDir)
            assertEquals("com.tkofficial.tkstudio", detected.manifestPackageId)
            assertEquals("9.1.1", detected.agpVersion)
            assertTrue(detected.requiresUpstreamGradleDaemon)
            assertTrue(detected.modules.first().declaredDependencies.any { it.contains("room-compiler") })

            val audit = toolchainEngine.auditProjectToolchainAndDependencies(detected, hasKeystoreSelected = true, isReleaseVariant = false)
            assertFalse("Full Compose/Room project must never claim READY_FOR_OFFLINE_BUILD", audit.readiness == TkGitOfflineReadiness.READY_FOR_OFFLINE_BUILD)

            val meta = ProjectMetadata(
                id = "p_full",
                name = "TK Studio",
                directoryPath = fullDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 512L,
                fileCount = 6,
                entryFile = "app/src/main/java/com/example/MainActivity.kt",
                packageId = "com.tkofficial.tkstudio"
            )

            // Default AUTOMATIC config MUST stop honestly (never emit fake NativeAppActivity APK)
            val autoDefaultRes = buildEngine.executeBuild(
                project = meta,
                config = TkGitBuildConfig(mode = TkGitBuildMode.AUTOMATIC, variant = TkGitVariant.DEBUG),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }
            assertFalse("Default Automatic build must not fake success", autoDefaultRes.success)
            assertTrue(autoDefaultRes.blockedByPlatformLimit)
            assertEquals(null, autoDefaultRes.outputApkPath)
            assertTrue(autoDefaultRes.errorDiagnostics.any { it.recommendedSolution.contains("GitHub Actions CI") })

            // Even if allowOnDeviceUiAstFallback is toggled true, AUTOMATIC mode must still refuse silent proxy APK
            val autoForcedFallbackRes = buildEngine.executeBuild(
                project = meta,
                config = TkGitBuildConfig(
                    mode = TkGitBuildMode.AUTOMATIC,
                    variant = TkGitVariant.DEBUG,
                    allowOnDeviceUiAstFallback = true
                ),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }
            assertFalse(autoForcedFallbackRes.success)
            assertTrue(autoForcedFallbackRes.blockedByPlatformLimit)

            // Stripped Gradle scripts with libs.versions.toml + Compose imports must ALSO never report READY_FOR_OFFLINE_BUILD
            val strippedDir = File(scratch, "stripped_catalog_only").apply { mkdirs() }
            File(strippedDir, "gradle").mkdirs()
            File(fullDir, "gradle/libs.versions.toml").copyTo(File(strippedDir, "gradle/libs.versions.toml"))
            File(strippedDir, "app/src/main/java/com/example").mkdirs()
            File(fullDir, "app/src/main/java/com/example/MainActivity.kt").copyTo(File(strippedDir, "app/src/main/java/com/example/MainActivity.kt"))
            val strippedAnalysis = TkGitProjectDetector.analyzeProjectDirectory("p_strip", "Stripped", strippedDir)
            assertTrue(strippedAnalysis.requiresUpstreamGradleDaemon)
            val strippedAudit = toolchainEngine.auditProjectToolchainAndDependencies(strippedAnalysis)
            assertFalse(strippedAudit.readiness == TkGitOfflineReadiness.READY_FOR_OFFLINE_BUILD)

            // Even in ADVANCED mode with allowOnDeviceUiAstFallback=true, full Compose/Room project must still refuse fake template APK
            val advPreview = buildEngine.executeBuild(
                project = meta,
                config = TkGitBuildConfig(
                    mode = TkGitBuildMode.ADVANCED,
                    variant = TkGitVariant.DEBUG,
                    strictOfflineMode = false,
                    allowOnDeviceUiAstFallback = true
                ),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }
            assertFalse("Full Compose/Room project must not emit template APK in ADVANCED mode", advPreview.success)
            assertTrue(advPreview.blockedByPlatformLimit)
            assertEquals(null, advPreview.outputApkPath)
        } finally {
            scratch.deleteRecursively()
        }
    }
}
