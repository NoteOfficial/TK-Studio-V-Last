package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.example.data.ApkToolRepository
import com.example.data.BuildAutoRepairEngine
import com.example.data.SettingsDataStore
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildProfile
import com.example.model.BuildRecord
import com.example.model.BuildStage
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.TopBannerNotification
import com.example.ui.components.TopSoftGlassNotificationOverlay
import com.example.ui.screens.BuildCompletedDialog
import com.example.ui.theme.StudioThemeId
import com.example.ui.theme.TKStudioTheme
import com.example.ui.theme.ThemeBrightnessMode
import kotlinx.coroutines.test.runTest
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
class AutoRepairAndPersistenceTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun buildAutoRepairEngineDiagnosesRepairsBacksUpAndVerifiesZeroRemainingIssues() {
        val dir = createTempDirectory("tk_autorepair").toFile()
        try {
            val manifestDir = File(dir, "app/src/main").apply { mkdirs() }
            val manifest = File(manifestDir, "AndroidManifest.xml").apply {
                writeText(
                    """
                    <!DOCTYPE foo>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.tkofficial.repairdemo">
                        <application android:usesCleartextTraffic="true">
                            <activity android:name=".MainActivity">
                                <intent-filter><action android:name="android.intent.action.MAIN"/></intent-filter>
                            </activity>
                        </application>
                    </manifest>
                    """.trimIndent()
                )
            }

            val ktFile = File(dir, "app/src/main/java/Demo.kt").apply {
                parentFile?.mkdirs()
                writeText(
                    """
                    package com.tkofficial.repairdemo
                    fun greet(): String {
                        val s = "Hello
                        return s
                    """.trimIndent()
                )
            }

            val jsonFile = File(dir, "config.json").apply {
                writeText("""{"app": "TK", "items": [1, 2,],}""")
            }

            val resDir = File(dir, "app/src/main/res/drawable").apply { mkdirs() }
            val badRes = File(resDir, "Bad-Hero.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

            val project = ProjectMetadata(
                id = "repair_proj",
                name = "Repair Demo",
                directoryPath = dir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 512L,
                fileCount = 4,
                entryFile = "app/src/main/java/Demo.kt",
                packageId = "bad_pkg"
            )
            val brokenCfg = BuildConfigSpec(
                appName = "Repair Demo",
                packageId = "bad_pkg",
                minSdk = 35,
                targetSdk = 30,
                allowlistDomains = "http://api.example.com"
            )

            val proposal = BuildAutoRepairEngine.diagnoseBuildFailure(project, brokenCfg, null, "Preflight & syntax failed")
            assertTrue("Expected issues to be detected", proposal.issues.size >= 5)
            assertTrue(proposal.issues.any { it.errorCode == "ERR_BAD_PACKAGE_ID" })
            assertTrue(proposal.issues.any { it.errorCode == "ERR_SDK_RANGE" })
            assertTrue(proposal.issues.any { it.errorCode == "ERR_CLEARTEXT_ALLOWLIST" })
            assertTrue(proposal.issues.any { it.errorCode == "ERR_XML_XXE" })
            assertTrue(proposal.issues.any { it.errorCode == "ERR_KOTLIN_SYNTAX" })
            assertTrue(proposal.issues.any { it.errorCode == "ERR_JSON_SYNTAX" })
            assertTrue(proposal.issues.any { it.errorCode == "ERR_INVALID_RES_NAME" })

            val result = BuildAutoRepairEngine.applySelectedRepairs(project, brokenCfg, proposal)
            assertTrue("Expected repairs applied", result.appliedCount >= 5)
            assertNotNull("Expected repair backup directory", result.backupDirPath)
            assertTrue(File(result.backupDirPath!!).isDirectory)

            // Verify config fixed
            assertEquals("com.tkofficial.repairdemo", result.updatedConfig.packageId)
            assertTrue(result.updatedConfig.minSdk <= result.updatedConfig.targetSdk)
            assertFalse(result.updatedConfig.allowlistDomains.contains("http://"))

            // Verify manifest XML, Kotlin, JSON & res rename fixes
            val repairedManifest = manifest.readText()
            assertFalse(repairedManifest.contains("<!DOCTYPE"))
            assertTrue(repairedManifest.contains("""android:exported="true""""))

            assertFalse(badRes.exists())
            assertTrue(File(resDir, "bad_hero.png").exists())

            val repairedJson = jsonFile.readText()
            assertFalse(repairedJson.contains(",]"))

            val postProposal = BuildAutoRepairEngine.diagnoseBuildFailure(project, result.updatedConfig, null)
            assertTrue("Expected zero remaining repair issues, found: ${postProposal.issues}", postProposal.issues.isEmpty())
            assertFalse("Kotlin repair should resolve syntax error in ${ktFile.name}", postProposal.issues.any { it.filePath.endsWith("Demo.kt") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun settingsDataStorePersistsThemeSynchronouslyAcrossRestarts() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store1 = SettingsDataStore(context)
        store1.update {
            it.copy(
                themeId = StudioThemeId.NEON_VIOLET,
                brightnessMode = ThemeBrightnessMode.LIGHT
            )
        }

        val store2 = SettingsDataStore(context)
        val initial = store2.readInitialSync()
        assertEquals(StudioThemeId.NEON_VIOLET, initial.themeId)
        assertEquals(ThemeBrightnessMode.LIGHT, initial.brightnessMode)
    }

    @Test
    fun mtStyleBuildCompletedDialogAndAutoFixDialogRenderCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val apkRepo = ApkToolRepository(context)
        val dir = createTempDirectory("tk_mt_dialog").toFile()
        try {
            val apkFile = File(dir, "DemoShop.apk")
            ZipOutputStream(FileOutputStream(apkFile)).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write("ok".toByteArray())
                zos.closeEntry()
            }
            val record = BuildRecord(
                id = "b1",
                projectId = "p1",
                projectName = "DemoShop",
                mode = BuildMode.AUTO,
                profile = BuildProfile.AUTO,
                stage = BuildStage.DONE,
                startedAt = 1L,
                durationMs = 420L,
                outputPath = apkFile.absolutePath,
                outputSha256 = "abc123",
                logLines = emptyList(),
                artifactKind = "SIGNED_APK",
                signingAlias = "TK Debug EC-P256",
                appName = "DemoShop",
                packageId = "com.tkofficial.demoshop",
                versionName = "2.5.0",
                versionCode = 25,
                minSdk = 24,
                targetSdk = 36,
                success = true,
                reportId = "r1"
            )

            composeRule.setContent {
                TKStudioTheme(themeId = StudioThemeId.CYBER_BLUE, brightnessMode = ThemeBrightnessMode.DARK) {
                    BuildCompletedDialog(
                        record = record,
                        savedPublicPath = null,
                        apkRepo = apkRepo,
                        onSaveAs = {},
                        onDownloadToDownloads = {},
                        onInspectApk = {},
                        onShowMessage = {},
                        onDismiss = {}
                    )
                }
            }

            composeRule.onNodeWithTag("build_completed_dialog").assertIsDisplayed()
            composeRule.onNodeWithText("com.tkofficial.demoshop").assertIsDisplayed()
            composeRule.onNodeWithText("v1+v2 Verified").assertIsDisplayed()
            composeRule.onNodeWithText("Android 16 (API 36)").assertIsDisplayed()
            composeRule.onNodeWithText("Android 7 (API 24)").assertIsDisplayed()
            composeRule.onNodeWithTag("dialog_download_apk_button").assertIsDisplayed()
            composeRule.onNodeWithTag("dialog_inspect_apk_button").assertIsDisplayed()
            composeRule.onNodeWithTag("dialog_install_apk_button").assertIsDisplayed()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun autoFixBuildErrorDialogDisplaysIssuesAndConfirmButtons() {
        val proposal = com.example.model.BuildRepairProposal(
            projectId = "p1",
            projectName = "BrokenApp",
            buildErrorCode = "ERR_SYNTAX",
            buildErrorMessage = "Missing brace and package ID",
            issues = listOf(
                com.example.model.BuildRepairIssue(
                    id = "i1",
                    errorCode = "ERR_KOTLIN_SYNTAX",
                    filePath = "MainActivity.kt",
                    line = 4,
                    problem = "Unclosed delimiter '{'",
                    fixSummary = "Append closing '}'",
                    selected = true
                )
            )
        )
        composeRule.setContent {
            TKStudioTheme(themeId = StudioThemeId.CYBER_BLUE, brightnessMode = ThemeBrightnessMode.DARK) {
                com.example.ui.screens.AutoFixBuildErrorDialog(
                    proposal = proposal,
                    isRepairing = false,
                    onToggleIssue = {},
                    onConfirmOk = {},
                    onCancelNo = {}
                )
            }
        }
        composeRule.onNodeWithTag("autofix_build_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("autofix_ok_button").assertIsDisplayed()
        composeRule.onNodeWithTag("autofix_no_button").assertIsDisplayed()
        composeRule.onNodeWithText("MainActivity.kt:4").assertIsDisplayed()
    }

    @Test
    fun topSoftGlassBannerRendersCleanly() {
        composeRule.setContent {
            TKStudioTheme(themeId = StudioThemeId.CYBER_BLUE, brightnessMode = ThemeBrightnessMode.DARK) {
                TopSoftGlassNotificationOverlay(
                    banner = TopBannerNotification(
                        id = "77",
                        title = "APK Build Complete",
                        message = "DemoShop.apk signed",
                        isError = false,
                        isProgress = false
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("top_soft_glass_notification").assertIsDisplayed()
        composeRule.onNodeWithText("APK Build Complete").assertIsDisplayed()
        composeRule.onNodeWithTag("top_notification_dismiss").assertIsDisplayed()
    }

    @Test
    fun signingFailureDoesNotEmitCleartextFalsePositiveAndAllFiveLocalesAreComplete() {
        val dir = createTempDirectory("tk_sig_diag").toFile()
        try {
            val manifestDir = File(dir, "app/src/main").apply { mkdirs() }
            File(manifestDir, "AndroidManifest.xml").writeText(
                """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.tkofficial.cleartextok">
                    <application android:usesCleartextTraffic="true">
                        <activity android:name=".MainActivity" android:exported="true" />
                    </application>
                </manifest>
                """.trimIndent()
            )
            val project = ProjectMetadata(
                id = "sig_proj",
                name = "SigOk",
                directoryPath = dir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 100L,
                fileCount = 1,
                entryFile = "app/src/main/AndroidManifest.xml",
                packageId = "com.tkofficial.cleartextok"
            )
            val cfg = BuildConfigSpec(appName = "SigOk", packageId = "com.tkofficial.cleartextok")
            val failed = BuildRecord(
                id = "b_sig",
                projectId = "sig_proj",
                projectName = "SigOk",
                mode = BuildMode.AUTO,
                profile = BuildProfile.AUTO,
                stage = BuildStage.FAILED,
                startedAt = 1L,
                durationMs = 50L,
                outputPath = null,
                outputSha256 = null,
                logLines = emptyList(),
                success = false,
                errorCode = "ERR_MISSING_V2_SIG"
            )
            val proposal = BuildAutoRepairEngine.diagnoseBuildFailure(project, cfg, failed, "Missing v2 block")
            assertFalse(
                "ERR_MISSING_V2_SIG must not trigger false usesCleartextTraffic issue",
                proposal.issues.any { it.problem.contains("cleartext", ignoreCase = true) || it.errorCode == "ERR_XML_SYNTAX" }
            )
            assertTrue(
                "Expected signing retry issue for ERR_MISSING_V2_SIG",
                proposal.issues.any { it.id == "cfg:signing_retry" }
            )

            val auditMap = com.example.data.LocalizationEngine.auditCompleteness()
            assertEquals(5, auditMap.size)
            auditMap.values.forEach { rep ->
                assertEquals(
                    "Locale ${rep.language.code} has blank keys: ${rep.missingOrBlankKeys}",
                    100,
                    rep.coveragePercent
                )
                assertTrue(rep.missingOrBlankKeys.isEmpty())
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
