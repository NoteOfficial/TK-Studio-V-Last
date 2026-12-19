package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.BuildPipelineEngine
import com.example.data.MultiLanguageLiveRuntime
import com.example.data.ProjectWorkspaceRepository
import com.example.data.SigningRepository
import com.example.data.ToolchainRepository
import com.example.data.tkgit.TkGitBuildScaffolderEngine
import com.example.data.tkgit.TkGitProjectDetector
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildProfile
import com.example.model.ProjectCreationOptions
import com.example.model.ProjectType
import com.example.ui.screens.flattenVisibleTree
import com.example.ui.screens.scanProjectTreeNodes
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProjectTemplateScaffolderTest {

    @Test
    fun javaAndroidKotlinDslCreatesCompleteRealGradleProjectAndFailsOfflineBuildHonestly() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ProjectWorkspaceRepository(ctx)
        val options = ProjectCreationOptions(
            minSdk = 26,
            targetSdk = 35,
            useKotlinDsl = true,
            accentHex = "#10B981",
            includeCiWorkflow = true,
            includeUnitTests = true
        )
        val proj = runBlocking {
            repo.createProject("Agin Pro", ProjectType.JAVA_ANDROID, "com.agin.proapp", options)
        }
        val dir = File(proj.directoryPath)
        try {
            assertEquals("com.agin.proapp", proj.packageId)
            assertEquals("app/src/main/java/com/agin/proapp/MainActivity.java", proj.entryFile)

            val requiredPaths = listOf(
                "settings.gradle.kts",
                "build.gradle.kts",
                "app/build.gradle.kts",
                "gradle.properties",
                "gradle/libs.versions.toml",
                "gradle/wrapper/gradle-wrapper.properties",
                "gradlew",
                "gradlew.bat",
                "app/proguard-rules.pro",
                ".gitignore",
                "README.md",
                "app/src/main/AndroidManifest.xml",
                "app/src/main/java/com/agin/proapp/MainActivity.java",
                "app/src/test/java/com/agin/proapp/ExampleUnitTest.java",
                "app/src/main/res/layout/activity_main.xml",
                "app/src/main/res/values/strings.xml",
                "app/src/main/res/values/colors.xml",
                "app/src/main/res/values/themes.xml",
                "app/src/main/res/values-night/themes.xml",
                "app/src/main/res/drawable/ic_launcher_background.xml",
                "app/src/main/res/drawable/ic_launcher_foreground.xml",
                "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml",
                "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml",
                "app/src/main/res/xml/backup_rules.xml",
                "app/src/main/res/xml/data_extraction_rules.xml",
                ".github/workflows/tk_android_ci.yml"
            )
            requiredPaths.forEach { rel ->
                assertTrue("Missing scaffolded file: $rel", File(dir, rel).isFile)
            }

            assertTrue(TkGitBuildScaffolderEngine.inspectMissingBuildFiles(dir, proj.type).isEmpty())

            val appGradle = File(dir, "app/build.gradle.kts").readText()
            assertTrue(appGradle.contains("minSdk = 26"))
            assertTrue(appGradle.contains("targetSdk = 35"))
            assertTrue(appGradle.contains("""applicationId = "com.agin.proapp""""))

            val colorsXml = File(dir, "app/src/main/res/values/colors.xml").readText()
            assertTrue(colorsXml.contains("#10B981"))

            val ciYaml = File(dir, ".github/workflows/tk_android_ci.yml").readText()
            assertTrue(ciYaml.contains("gradle/actions/setup-gradle@v4"))
            assertTrue(ciYaml.contains(":app:assembleDebug :app:bundleDebug"))
            assertTrue(ciYaml.contains("Upload APK Artifact"))
            assertTrue(ciYaml.contains("Upload AAB Artifact"))

            val analysis = TkGitProjectDetector.analyzeProjectDirectory(proj.id, proj.name, dir)
            assertEquals("Kotlin DSL (.kts)", analysis.gradleDslLabel)
            assertTrue(analysis.hasVersionCatalog)
            assertEquals("8.7.3", analysis.agpVersion)
            assertEquals("8.9", analysis.gradleWrapperVersion)

            // Honest build gating: Java Android must NOT emit a fake offline APK
            val toolchain = runBlocking { ToolchainRepository(ctx).inspectToolchain() }
            val result = runBlocking {
                BuildPipelineEngine(ctx).executeBuildWithConfig(
                    project = proj,
                    mode = BuildMode.AUTO,
                    profile = BuildProfile.DEBUG,
                    config = BuildConfigSpec(appName = proj.name, packageId = proj.packageId),
                    toolchainItems = toolchain,
                    signingKey = null,
                    signingPassword = "",
                    signingRepo = SigningRepository(ctx),
                    onStageUpdate = { _, _, _ -> },
                    onStepUpdate = {}
                )
            }
            assertFalse(result.success)
            assertEquals("ERR_GRADLE_CI_REQUIRED", result.errorCode)
            assertNull(result.outputPath)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun javaAndroidGroovyDslRespectsOptions() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ProjectWorkspaceRepository(ctx)
        val options = ProjectCreationOptions(
            minSdk = 28,
            targetSdk = 36,
            useKotlinDsl = false,
            accentHex = "#F59E0B",
            includeCiWorkflow = false,
            includeUnitTests = false
        )
        val proj = runBlocking {
            repo.createProject("Groovy Sample", ProjectType.JAVA_ANDROID, "org.demo.groovysample", options)
        }
        val dir = File(proj.directoryPath)
        try {
            assertTrue(File(dir, "settings.gradle").isFile)
            assertTrue(File(dir, "build.gradle").isFile)
            assertTrue(File(dir, "app/build.gradle").isFile)
            assertFalse(File(dir, "app/build.gradle.kts").exists())
            assertFalse(File(dir, ".github/workflows/tk_android_ci.yml").exists())
            assertFalse(File(dir, "app/src/test/java/org/demo/groovysample/ExampleUnitTest.java").exists())

            val appGradle = File(dir, "app/build.gradle").readText()
            assertTrue(appGradle.contains("minSdk 28"))
            assertTrue(appGradle.contains("targetSdk 36"))
            assertTrue(appGradle.contains("namespace 'org.demo.groovysample'"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun nextJsCreatesCompleteAppRouterProjectAndPreviewsAndBuildsOfflineApk() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ProjectWorkspaceRepository(ctx)
        val options = ProjectCreationOptions(accentHex = "#8B5CF6", includeCiWorkflow = true)
        val proj = runBlocking {
            repo.createProject("Pulse Next", ProjectType.NEXT_JS, "com.pulse.nextapp", options)
        }
        val dir = File(proj.directoryPath)
        try {
            val expected = listOf(
                "package.json",
                "next.config.mjs",
                "tsconfig.json",
                "postcss.config.mjs",
                "tailwind.config.ts",
                "src/app/layout.tsx",
                "src/app/globals.css",
                "src/app/page.tsx",
                "public/manifest.json",
                "public/favicon.svg",
                ".github/workflows/tk_next_ci.yml",
                ".gitignore",
                "README.md"
            )
            expected.forEach { rel ->
                assertTrue("Missing Next.js file: $rel", File(dir, rel).isFile)
            }

            val pkg = JSONObject(File(dir, "package.json").readText())
            assertTrue(pkg.getJSONObject("scripts").has("build"))
            assertTrue(pkg.getJSONObject("dependencies").has("next"))
            assertTrue(pkg.getJSONObject("devDependencies").has("typescript"))

            val css = File(dir, "src/app/globals.css").readText()
            assertTrue(css.contains("#8B5CF6"))

            // Next.js live runtime bundle check
            val preview = MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(dir, proj.name)
            assertTrue("Expected Next.js bundle to succeed: ${preview.diagnostics}", preview.success)
            assertNotNull(preview.generatedHtml)
            assertTrue(preview.generatedHtml!!.contains("Pulse Next"))

            // Real offline WebView APK build check
            val toolchain = runBlocking { ToolchainRepository(ctx).inspectToolchain() }
            val result = runBlocking {
                BuildPipelineEngine(ctx).executeBuildWithConfig(
                    project = proj,
                    mode = BuildMode.AUTO,
                    profile = BuildProfile.DEBUG,
                    config = BuildConfigSpec(appName = proj.name, packageId = proj.packageId),
                    toolchainItems = toolchain,
                    signingKey = null,
                    signingPassword = "",
                    signingRepo = SigningRepository(ctx),
                    onStageUpdate = { _, _, _ -> },
                    onStepUpdate = {}
                )
            }
            assertTrue(
                "Expected Next.js offline APK build to succeed: ${result.errorCode} ${result.logLines.takeLast(5)}",
                result.success
            )
            assertNotNull(result.outputPath)
            assertTrue(File(result.outputPath!!).length() > 1024)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun webAndWebToApkTemplatesUseStructuredDirectoriesAndTreeHelpersAutoExpandMatches() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ProjectWorkspaceRepository(ctx)
        val options = ProjectCreationOptions(minSdk = 26, targetSdk = 35, accentHex = "#14B8A6")
        val wap = runBlocking {
            repo.createProject("Ocean Web", ProjectType.WEB_TO_APK, "com.ocean.web", options)
        }
        val dir = File(wap.directoryPath)
        try {
            assertEquals("www/index.html", wap.entryFile)
            assertTrue(File(dir, "www/css/styles.css").isFile)
            assertTrue(File(dir, "www/js/app.js").isFile)
            assertTrue(File(dir, "www/manifest.json").isFile)
            val cfg = JSONObject(File(dir, "app.config.json").readText())
            assertEquals(26, cfg.getInt("minSdk"))
            assertEquals("#14B8A6", cfg.getString("accentColor"))

            val tree = scanProjectTreeNodes(dir)
            val collapsed = flattenVisibleTree(tree, emptySet(), "")
            assertTrue(collapsed.any { it.node.relativePath == "www" })
            assertFalse(collapsed.any { it.node.relativePath == "www/js/app.js" })

            val searched = flattenVisibleTree(tree, emptySet(), "app.js")
            assertTrue(searched.any { it.node.relativePath == "www" && it.isExpanded })
            assertTrue(searched.any { it.node.relativePath == "www/js" && it.isExpanded })
            assertTrue(searched.any { it.node.relativePath == "www/js/app.js" })
        } finally {
            dir.deleteRecursively()
        }
    }
}
