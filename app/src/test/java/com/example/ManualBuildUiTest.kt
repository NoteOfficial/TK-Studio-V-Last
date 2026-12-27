package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.ApkToolRepository
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildProfile
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.ui.screens.BuildCenterScreen
import com.example.ui.theme.StudioThemeId
import com.example.ui.theme.TKStudioTheme
import com.example.ui.theme.ThemeBrightnessMode
import com.example.viewmodel.StudioUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class ManualBuildUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun webProject() = ProjectMetadata(
        id = "proj_web",
        name = "Demo Web App",
        type = ProjectType.WEB_APP,
        directoryPath = "/tmp/demo_web",
        packageId = "com.tkofficial.demoweb",
        entryFile = "index.html",
        createdAt = 1L,
        updatedAt = 1L,
        sizeBytes = 1024L,
        fileCount = 3
    )

    private fun kotlinProject() = ProjectMetadata(
        id = "proj_kt",
        name = "Demo Kotlin App",
        type = ProjectType.ANDROID_KOTLIN,
        directoryPath = "/tmp/demo_kt",
        packageId = "com.tkofficial.demokt",
        entryFile = "MainActivity.kt",
        createdAt = 1L,
        updatedAt = 1L,
        sizeBytes = 2048L,
        fileCount = 8
    )

    private fun renderBuildCenter(
        project: ProjectMetadata,
        cfg: BuildConfigSpec = BuildConfigSpec(
            appName = project.name,
            packageId = project.packageId
        ),
        onStartBuild: () -> Unit = {}
    ) {
        val apkRepo = ApkToolRepository(ApplicationProvider.getApplicationContext())
        composeRule.setContent {
            TKStudioTheme(themeId = StudioThemeId.CYBER_BLUE, brightnessMode = ThemeBrightnessMode.DARK) {
                BuildCenterScreen(
                    state = StudioUiState(
                        isInitializing = false,
                        projects = listOf(project),
                        selectedBuildProjectId = project.id,
                        selectedBuildMode = BuildMode.MANUAL,
                        selectedBuildProfile = BuildProfile.DEBUG,
                        buildConfigSpec = cfg,
                        preflightChecks = listOf("Project directory accessible" to true)
                    ),
                    apkRepo = apkRepo,
                    onSelectProject = {},
                    onSelectMode = {},
                    onSelectProfile = {},
                    onUpdateConfig = {},
                    onApplyAutoConfig = {},
                    onApplyNativeSafeRepair = {},
                    onSetupAndroidCiWorkflow = {},
                    onRefreshPreflight = {},
                    onStartBuild = { onStartBuild() },
                    onCancelBuild = {},
                    onExportReport = { _, _ -> },
                    onSaveArtifactToUri = { _, _ -> },
                    onDownloadArtifactToDownloads = { _, _ -> },
                    onInspectApkFile = {},
                    onOpenToolchain = {},
                    onShowMessage = {},
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun webProject_showsRedesignedTabs_hidesDeadCompilerFlags_andShowsWebViewSettings() {
        renderBuildCenter(webProject())

        composeRule.onNodeWithTag("build_center_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("build_center_project_picker_button").assertIsDisplayed()
        composeRule.onNodeWithTag("manual_tab_configure").assertIsDisplayed()
        composeRule.onNodeWithTag("manual_tab_preflight").assertIsDisplayed()
        composeRule.onNodeWithTag("manual_tab_output").assertIsDisplayed()
        composeRule.onNodeWithTag("start_build_button").assertIsDisplayed()

        // Scroll LazyColumn to ManualBuildPanel item
        composeRule.onNodeWithTag("build_center_lazy_list")
            .performScrollToNode(hasTestTag("manual_build_panel"))

        // Non-working compiler flags option must be completely removed
        composeRule.onNodeWithTag("manual_compiler_flags_input").assertDoesNotExist()
        // Auto Build Analysis clutter must be removed
        composeRule.onNodeWithText("Auto Build Analysis").assertDoesNotExist()

        // Web project genuinely shows WebView runtime URL field
        composeRule.onNodeWithTag("build_wap_url_input").performScrollTo().assertIsDisplayed()

        // Switch through Preflight & Run and Output tabs cleanly
        composeRule.onNodeWithTag("manual_tab_preflight").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("build_center_lazy_list")
            .performScrollToNode(hasText("Preflight Checklist"))
        composeRule.onNodeWithText("Preflight Checklist").assertIsDisplayed()

        composeRule.onNodeWithTag("manual_tab_output").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No Builds Yet").assertIsDisplayed()
    }

    @Test
    fun nativeKotlinProject_hidesWebViewSettings_andShowsCiGuidance() {
        renderBuildCenter(kotlinProject())

        composeRule.onNodeWithTag("build_center_lazy_list")
            .performScrollToNode(hasTestTag("manual_build_panel"))

        composeRule.onNodeWithTag("manual_compiler_flags_input").assertDoesNotExist()
        composeRule.onNodeWithTag("build_wap_url_input").assertDoesNotExist()
        composeRule.onNodeWithTag("manual_allowlist_input").assertDoesNotExist()
        composeRule.onNodeWithText("Open Preflight & GitHub CI").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun validConfig_triggersRealBuildCallbackFromStickyBar() {
        var started = false
        renderBuildCenter(webProject(), onStartBuild = { started = true })

        composeRule.onNodeWithTag("start_build_button").performClick()
        composeRule.waitForIdle()
        assertTrue(started)
    }
}
