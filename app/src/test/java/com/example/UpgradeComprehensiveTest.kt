package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows
import com.example.data.ApkToolRepository
import com.example.data.KotlinUiAstCompilerEngine
import com.example.data.LocalLanguageCode
import com.example.data.LocalStrings
import com.example.data.LocalizationEngine
import com.example.data.MultiLanguageLiveRuntime
import com.example.data.LiveCodingLanguage
import com.example.data.ProjectWorkspaceRepository
import com.example.data.SigningRepository
import com.example.data.TutorialsRepository
import com.example.data.tkgit.TkGitBuildConfig
import com.example.data.tkgit.TkGitBuildEngine
import com.example.data.tkgit.TkGitBuildMode
import com.example.data.tkgit.TkGitErrorAndRepairEngine
import com.example.data.tkgit.TkGitKeystoreAndVerifierEngine
import com.example.data.tkgit.TkGitStorageManager
import com.example.data.tkgit.TkGitToolchainAndDependencyEngine
import com.example.data.tkgit.TkGitVariant
import com.example.data.tkgit.TkGitZipImporter
import com.example.model.AppSettingsState
import com.example.model.BuildConfigSpec
import com.example.model.BuildOutputFormat
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.ui.components.TutorialStepCard
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TutorialsScreen
import com.example.ui.theme.StudioThemeId
import com.example.ui.theme.TKStudioTheme
import com.example.ui.theme.ThemeBrightnessMode
import com.example.viewmodel.StudioUiState
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpgradeComprehensiveTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun liveRuntimeHandlesPythonInputsNextJsArrowMemoCommentsAndJavaKotlinUiAst() {
        val scratch = createTempDirectory("tk_live_runtime_suite").toFile()
        try {
            // 1. Python input() prompt extraction + custom inputs execution
            val pyCode = """
                name = input("Enter user name:")
                role = input("Role:")
                print(f"Welcome {name} as {role}")
            """.trimIndent()
            val pyResult = MultiLanguageLiveRuntime.executePython(pyCode, inputs = listOf("Tariq", "Lead"))
            assertTrue("Python execution failed: ${pyResult.diagnostics}", pyResult.success)
            assertEquals(listOf("Enter user name:", "Role:"), pyResult.detectedInputPrompts)
            assertTrue(pyResult.outputLines.any { it.contains("Welcome Tariq as Lead") })

            // 2. Next.js TSX JSX comments, arrow export, and React.memo() export
            val nextArrowDir = File(scratch, "next_arrow").apply { mkdirs() }
            File(nextArrowDir, "src/app").mkdirs()
            File(nextArrowDir, "src/app/page.tsx").writeText(
                """
                import React from 'react';
                export default () => (
                  <main className="p-4">
                    {/* Comment must never render or break JSX */}
                    <h1>Arrow Ready</h1>
                  </main>
                );
                """.trimIndent()
            )
            val arrowBundle = MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(nextArrowDir, "ArrowApp")
            assertTrue("Arrow bundle failed: ${arrowBundle.diagnostics}", arrowBundle.success)
            val arrowHtml = arrowBundle.generatedHtml.orEmpty()
            assertTrue(arrowHtml.contains("var __TKDefaultPage = () =>"))
            assertTrue(arrowHtml.contains("Arrow Ready"))

            val nextMemoDir = File(scratch, "next_memo").apply { mkdirs() }
            File(nextMemoDir, "src/app").mkdirs()
            File(nextMemoDir, "src/app/page.tsx").writeText(
                """
                import React, { memo } from 'react';
                const Inner = () => <section><h2>Memoized View</h2></section>;
                export default memo(Inner);
                """.trimIndent()
            )
            val memoBundle = MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(nextMemoDir, "MemoApp")
            assertTrue("Memo bundle failed: ${memoBundle.diagnostics}", memoBundle.success)
            assertTrue(memoBundle.generatedHtml.orEmpty().contains("var __TKDefaultPage = memo(Inner);"))

            // 3. Java execution + Android UI AST
            val javaDir = File(scratch, "java_app").apply { mkdirs() }
            val javaSource = """
                package com.tkofficial.javatest;
                public class MainActivity {
                    public static void main(String[] args) {
                        String msg = "TK Live Java";
                        System.out.println(msg);
                        button.setText("Run Build");
                    }
                }
            """.trimIndent()
            File(javaDir, "src/main/java").mkdirs()
            File(javaDir, "src/main/java/MainActivity.java").writeText(javaSource)
            val javaRes = MultiLanguageLiveRuntime.executeJava(
                source = javaSource,
                projectDir = javaDir,
                appName = "JavaLive",
                packageId = "com.tkofficial.javatest",
                preferredFileRel = "src/main/java/MainActivity.java"
            )
            assertTrue(javaRes.success)
            assertTrue(javaRes.outputLines.any { it.contains("TK Live Java") })
            assertTrue(javaRes.uiNodes.any { it.text == "Run Build" })

            // 4. Kotlin UI-AST AST extraction preserves exact sourceRelPath and rawLiteral
            val ktDir = File(scratch, "kt_app").apply { mkdirs() }
            File(ktDir, "app/src/main/java").mkdirs()
            File(ktDir, "app/src/main/java/HomeScreen.kt").writeText(
                """
                package com.tkofficial.ktlive
                import androidx.compose.material3.*
                @Composable
                fun HomeScreen() {
                    Text("Original Headline")
                    Button(onClick = {}) { Text("Tap Action") }
                }
                """.trimIndent()
            )
            val ktCompile = KotlinUiAstCompilerEngine.compileProject(
                projectDir = ktDir,
                project = ProjectMetadata(
                    id = "kt_live",
                    name = "KtLive",
                    directoryPath = ktDir.absolutePath,
                    type = ProjectType.ANDROID_KOTLIN,
                    createdAt = 1L,
                    updatedAt = 1L,
                    sizeBytes = 100L,
                    fileCount = 1,
                    entryFile = "app/src/main/java/HomeScreen.kt",
                    packageId = "com.tkofficial.ktlive"
                ),
                config = BuildConfigSpec(appName = "KtLive", packageId = "com.tkofficial.ktlive")
            )
            assertTrue(ktCompile.nodes.any { it.rawLiteral == "Original Headline" && it.sourceRelPath == "app/src/main/java/HomeScreen.kt" })
            assertTrue(ktCompile.nodes.any { it.kind == "button" && it.rawLiteral == "Tap Action" })
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun viewModelLiveCodingCreatesNestedFileAndSyncsPreviewTextEditsToCode() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(app)
        val projectName = "VmDemoKt_${System.currentTimeMillis()}"
        vm.createLiveLanguageProject(LiveCodingLanguage.KOTLIN, projectName, "com.tkofficial.demo")

        val waitDeadline = System.currentTimeMillis() + 25_000L
        while ((vm.uiState.value.activeTabPath == null || vm.uiState.value.liveProjectId == null) &&
            System.currentTimeMillis() < waitDeadline
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25)
        }
        val liveProjId = vm.uiState.value.liveProjectId
        val activeTab = vm.uiState.value.openTabs.firstOrNull { it.absolutePath == vm.uiState.value.activeTabPath }
        assertNotNull("Expected open project in Live Coding", liveProjId)
        assertNotNull("Expected open tab in Live Coding", activeTab)

        val proj = vm.uiState.value.projects.first { it.id == liveProjId }
        try {
            vm.updateActiveEditorText(
                """
                package com.tkofficial.demo
                import androidx.compose.material3.*
                @Composable
                fun HomeScreen() {
                    Text("Old Banner")
                    Button(onClick = {}) { Text("Start") }
                }
                """.trimIndent()
            )
            // Sync preview edit -> code
            vm.updateLiveUiNodeTextInCode(
                rawLiteral = "Old Banner",
                newText = "Fresh Live Headline",
                targetRelPath = activeTab!!.relativePath,
                nearLineNumber = 5
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val updatedContent = vm.uiState.value.openTabs.firstOrNull { it.absolutePath == activeTab.absolutePath }?.content.orEmpty()
            assertTrue("Expected updated literal in active editor tab", updatedContent.contains("\"Fresh Live Headline\""))
            assertFalse(updatedContent.contains("\"Old Banner\""))

            // Create nested file via inline Live Coding "+ File"
            vm.createNewFileInLiveCoding(proj.id, "app/src/main/java/components/BadgeCard.kt")
            val created = File(proj.directoryPath, "app/src/main/java/components/BadgeCard.kt")
            val fileDeadline = System.currentTimeMillis() + 25_000L
            while (!created.exists() && System.currentTimeMillis() < fileDeadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(25)
            }
            assertTrue("Nested file must be created on disk", created.isFile)
            assertTrue("Starter code should include Composable BadgeCardScreen", created.readText().contains("fun BadgeCardScreen()"))
        } finally {
            File(proj.directoryPath).deleteRecursively()
        }
    }

    @Test
    fun tkGitImporterAndBuildEngineSupportNextJsPythonAndApkAndAabInAutoAndManualModes() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = TkGitStorageManager(context).also { it.ensureHierarchyInitialized() }
        val workspaceRepo = ProjectWorkspaceRepository(context)
        val importer = TkGitZipImporter(context, storage, workspaceRepo)
        val signingRepo = SigningRepository(context)
        val apkRepo = ApkToolRepository(context)
        val toolchainEngine = TkGitToolchainAndDependencyEngine(context, storage)
        val keystoreVerifier = TkGitKeystoreAndVerifierEngine(context, storage, signingRepo, apkRepo)
        val repairEngine = TkGitErrorAndRepairEngine(storage)
        val buildEngine = TkGitBuildEngine(context, storage, toolchainEngine, keystoreVerifier, repairEngine, signingRepo)
        val scratch = createTempDirectory("tkgit_next_py_aab").toFile()

        try {
            // 1. Import nested Next.js repo ZIP -> detects ProjectType.NEXT_JS and src/app/page.tsx
            val nextZip = File(scratch, "NextRepo.zip")
            ZipOutputStream(FileOutputStream(nextZip)).use { zos ->
                fun put(path: String, text: String) {
                    zos.putNextEntry(ZipEntry(path))
                    zos.write(text.toByteArray())
                    zos.closeEntry()
                }
                put("my-next-main/package.json", """{"name":"next-shop","dependencies":{"next":"15.0.0"}}""")
                put("my-next-main/next.config.mjs", "export default {};")
                put(
                    "my-next-main/src/app/page.tsx",
                    "export default function Page(){ return <main><h1>TK Git Next</h1></main>; }"
                )
            }
            val nextImport = importer.importZipFile(nextZip).getOrThrow()
            assertEquals(ProjectType.NEXT_JS, nextImport.project.type)
            assertEquals("src/app/page.tsx", nextImport.project.entryFile)

            // Automatic APK_AND_AAB Debug build
            val autoDualRes = buildEngine.executeBuild(
                project = nextImport.project,
                config = TkGitBuildConfig(
                    mode = TkGitBuildMode.AUTOMATIC,
                    variant = TkGitVariant.DEBUG,
                    outputFormat = BuildOutputFormat.APK_AND_AAB
                ),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }
            assertTrue("Expected Next.js Auto APK+AAB success: ${autoDualRes.summaryMessage}", autoDualRes.success)
            val autoApkPath = autoDualRes.outputApkPath!!
            val autoAabPath = autoDualRes.outputAabPath!!
            assertTrue(File(autoApkPath).isFile)
            assertTrue(File(autoAabPath).isFile)
            assertEquals(true, autoDualRes.apkVerification?.allPassed)

            ZipFile(File(autoAabPath)).use { aabZip ->
                assertNotNull("AAB must contain BundleConfig.pb", aabZip.getEntry("BundleConfig.pb"))
                assertNotNull("AAB must contain base/manifest/AndroidManifest.xml", aabZip.getEntry("base/manifest/AndroidManifest.xml"))
                assertNotNull("AAB must contain compiled web wrapper html", aabZip.getEntry("base/assets/tk_next_index.html"))
            }

            // 2. Python ZIP import + Manual Release APK_AND_AAB build with Release keystore
            val pyZip = File(scratch, "PyTools.zip")
            ZipOutputStream(FileOutputStream(pyZip)).use { zos ->
                zos.putNextEntry(ZipEntry("py-cli/main.py"))
                zos.write("""n = input("Target:")\nprint(f"Built {n}")""".toByteArray())
                zos.closeEntry()
            }
            val pyImport = importer.importZipFile(pyZip).getOrThrow()
            assertEquals(ProjectType.PYTHON, pyImport.project.type)
            assertEquals("main.py", pyImport.project.entryFile)

            val ksProfile = keystoreVerifier.generateKeystoreProfile(
                alias = "tkgit_aab_rel",
                commonName = "TK Builder",
                organization = "TK OFFICIAL",
                algorithm = "EC",
                keySize = 256,
                validityYears = 25,
                password = "aab_release_password"
            ).getOrThrow()

            val manualRelRes = buildEngine.executeBuild(
                project = pyImport.project,
                config = TkGitBuildConfig(
                    mode = TkGitBuildMode.MANUAL,
                    variant = TkGitVariant.RELEASE,
                    outputFormat = BuildOutputFormat.APK_AND_AAB
                ),
                selectedKeystore = ksProfile,
                keystorePassword = "aab_release_password"
            ) { _, _, _, _, _ -> }
            assertTrue("Expected Python Manual Release APK+AAB success: ${manualRelRes.summaryMessage}", manualRelRes.success)
            val manualApkPath = manualRelRes.outputApkPath!!
            val manualAabPath = manualRelRes.outputAabPath!!
            assertTrue(File(manualApkPath).isFile)
            assertTrue(File(manualAabPath).isFile)
            ZipFile(File(manualApkPath)).use { apk ->
                assertNotNull(apk.getEntry("assets/tk_python_index.html"))
                assertEquals(null, apk.getEntry("assets/main.py"))
            }
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun fiveLanguageLocalizationAnd266TutorialsAreCompleteAcrossAllLocales() {
        val sampleStaticKeys = listOf(
            "Allow APK Installation",
            "Credential Storage",
            "PIN",
            "Could not open Settings:",
            "+ File",
            "Quick Edit UI Copy",
            "Edit UI"
        )
        val dynamicSamples = listOf(
            "Split 50%",
            "Found 2 fixable issue(s). Select fixes and tap OK to repair & rebuild:",
            "Edit UI Element (Heading)",
            "Android requires 'Install unknown apps' permission for TK Studio to install demo.apk directly. Enable the toggle in Settings and return to start installation."
        )

        // English must remain verbatim
        (sampleStaticKeys + dynamicSamples).forEach { key ->
            assertEquals(key, LocalizationEngine.translateUi(key, "en"))
        }

        // bn, ar, zh, ur must translate every static phrase and dynamic template
        listOf("bn", "ar", "zh", "ur").forEach { code ->
            sampleStaticKeys.forEach { key ->
                val translated = LocalizationEngine.translateUi(key, code)
                assertNotEquals("Missing static translation for '$key' in $code", key, translated)
                assertTrue(translated.isNotBlank())
            }
            dynamicSamples.forEach { msg ->
                val translated = LocalizationEngine.translateUi(msg, code)
                assertNotEquals("Missing pattern translation for '$msg' in $code", msg, translated)
                assertTrue(translated.isNotBlank())
            }
        }

        // All 266 tutorial lessons across 5 languages
        val englishLessons = TutorialsRepository.lessonsFor("en")
        assertEquals(266, englishLessons.size)
        assertEquals("tut_001", englishLessons.first().id)
        assertEquals("tut_266", englishLessons.last().id)

        listOf("bn", "ar", "zh", "ur").forEach { code ->
            val localized = TutorialsRepository.lessonsFor(code)
            assertEquals("Expected 266 lessons for $code", 266, localized.size)
            localized.forEachIndexed { idx, lesson ->
                val en = englishLessons[idx]
                assertEquals(en.id, lesson.id)
                assertEquals(en.steps.size, lesson.steps.size)
                assertNotEquals("Untranslated title on ${en.id} ($code)", en.title, lesson.title)
                assertNotEquals("Untranslated summary on ${en.id} ($code)", en.summary, lesson.summary)
                assertNotEquals("Untranslated expectedResult on ${en.id} ($code)", en.expectedResult, lesson.expectedResult)
                assertNotEquals("Untranslated commonError on ${en.id} ($code)", en.commonError, lesson.commonError)
                assertNotEquals("Untranslated checkpointQuestion on ${en.id} ($code)", en.checkpointQuestion, lesson.checkpointQuestion)
                lesson.steps.forEachIndexed { sIdx, st ->
                    assertNotEquals("Untranslated step title on ${en.id}:$sIdx ($code)", en.steps[sIdx].title, st.title)
                    assertNotEquals("Untranslated step instruction on ${en.id}:$sIdx ($code)", en.steps[sIdx].instruction, st.instruction)
                }
            }
        }
    }

    @Test
    fun composeBengaliTutorialsScreenRendersWithTranslatedLessonsAndDiagrams() {
        val bnLessons = TutorialsRepository.lessonsFor("bn")
        composeRule.setContent {
            TKStudioTheme(themeId = StudioThemeId.CYBER_BLUE, brightnessMode = ThemeBrightnessMode.DARK) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Ltr,
                    LocalLanguageCode provides "bn",
                    LocalStrings provides LocalizationEngine.stringsFor("bn")
                ) {
                    TutorialsScreen(
                        settings = AppSettingsState(languageCode = "bn"),
                        onToggleBookmark = {},
                        onToggleStep = {},
                        onBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tutorials_screen").assertIsDisplayed()
        composeRule.onNodeWithText(bnLessons.first().title).assertIsDisplayed()
    }

    @Test
    fun composeRtlArabicTutorialStepCardAndUrduSettingsRenderCleanly() {
        val arLessons = TutorialsRepository.lessonsFor("ar")
        composeRule.setContent {
            TKStudioTheme(themeId = StudioThemeId.CYBER_BLUE, brightnessMode = ThemeBrightnessMode.DARK) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalLanguageCode provides "ar",
                    LocalStrings provides LocalizationEngine.stringsFor("ar")
                ) {
                    TutorialStepCard(
                        lesson = arLessons.first(),
                        completedSteps = emptySet(),
                        isBookmarked = false,
                        onToggleBookmark = {},
                        onToggleStep = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(arLessons.first().title).assertIsDisplayed()
    }

    @Test
    fun composeUrduSettingsScreenNavigatesToLanguageSubpageCleanly() {
        composeRule.setContent {
            TKStudioTheme(themeId = StudioThemeId.CYBER_BLUE, brightnessMode = ThemeBrightnessMode.DARK) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalLanguageCode provides "ur",
                    LocalStrings provides LocalizationEngine.stringsFor("ur")
                ) {
                    SettingsScreen(
                        initialCategory = null,
                        settings = AppSettingsState(languageCode = "ur"),
                        state = StudioUiState(isInitializing = false),
                        onUpdateSettings = {},
                        onSetTheme = {},
                        onSetBrightness = {},
                        onOpenToolchain = {},
                        onOpenSecurity = {},
                        onOpenSigning = {},
                        onOpenBackup = {},
                        onOpenGitCi = {},
                        onBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_screen")
            .performScrollToNode(hasTestTag("settings_cat_language"))
        composeRule.onNodeWithTag("settings_cat_language").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_cat_language").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_subpage").assertIsDisplayed()
    }
}
