package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AabPackagerEngine
import com.example.data.ApkSignerEngine
import com.example.data.ApkToolRepository
import com.example.data.BuildPipelineEngine
import com.example.data.GitHubApiDiagnostics
import com.example.data.KotlinSourceAnalyzerEngine
import com.example.data.KotlinUiAstCompilerEngine
import com.example.data.LiveCodingLanguage
import com.example.data.MultiLanguageLiveRuntime
import com.example.data.SigningRepository
import com.example.data.ToolchainRepository
import com.example.data.WebToApkWrapperEngine
import com.example.data.tkgit.TkGitBuildConfig
import com.example.data.tkgit.TkGitBuildEngine
import com.example.data.tkgit.TkGitBuildMode
import com.example.data.tkgit.TkGitErrorAndRepairEngine
import com.example.data.tkgit.TkGitKeystoreAndVerifierEngine
import com.example.data.tkgit.TkGitStageState
import com.example.data.tkgit.TkGitStorageManager
import com.example.data.tkgit.TkGitToolchainAndDependencyEngine
import com.example.data.tkgit.TkGitVariant
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildOutputFormat
import com.example.model.BuildProfile
import com.example.model.BuildStage
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import kotlinx.coroutines.runBlocking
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
import java.util.zip.ZipFile
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpgradeFeaturesTest {

    @Test
    fun aabPackagerBuildsAndVerifiesRealSignedAppBundle() {
        val dir = createTempDirectory("tk_aab_unit").toFile()
        try {
            val projDir = File(dir, "proj").apply { mkdirs() }
            val stagingDir = File(dir, "staging").apply { mkdirs() }
            val outputAab = File(dir, "dist/app-release.aab")
            val assetFile = File(projDir, "index.html").apply {
                writeText("<!doctype html><html><body><h1>TK AAB Test</h1></body></html>")
            }
            val manifestXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="com.tkofficial.aabtest"
                    android:versionCode="7"
                    android:versionName="1.7.0">
                    <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="36" />
                    <application android:label="@0x7f020000" android:icon="@0x7f010000">
                        <activity android:name="com.tkofficial.webwrapper.WebWrapperActivity" android:exported="true" />
                    </application>
                </manifest>
            """.trimIndent()

            val kp = ApkSignerEngine.generateQuickDevKeyPair("EC")
            val signSummary = AabPackagerEngine.buildSignedAab(
                stagingDir = stagingDir,
                outputAabFile = outputAab,
                manifestXmlText = manifestXml,
                packageName = "com.tkofficial.aabtest",
                appName = "TK AAB Test",
                dexBytes = byteArrayOf(0x64, 0x65, 0x78, 0x0A, 0x30, 0x33, 0x35, 0x00),
                iconBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
                runtimeConfigAssetPath = "assets/tk_wrapper_config.json",
                runtimeConfigBytes = """{"appName":"TK AAB Test"}""".toByteArray(),
                projectRootDir = projDir,
                projectAssets = listOf(assetFile),
                fallbackDebugKeyPair = kp
            ).getOrThrow()

            assertTrue(signSummary.schemesApplied.any { it.contains("v1") })
            assertTrue(outputAab.exists() && outputAab.length() > 0L)

            val verify = AabPackagerEngine.verifyAabArchive(outputAab)
            assertTrue("Expected valid signed AAB: ${verify.notes}", verify.isValidAab)
            assertTrue(verify.hasBundleConfigPb)
            assertTrue(verify.hasBaseManifestPb)
            assertTrue(verify.hasBaseResourcesPb)
            assertTrue(verify.hasBaseDex)
            assertTrue(verify.hasJarSignature)

            ZipFile(outputAab).use { zf ->
                assertNotNull(zf.getEntry("BundleConfig.pb"))
                assertNotNull(zf.getEntry("base/manifest/AndroidManifest.xml"))
                assertNotNull(zf.getEntry("base/resources.pb"))
                assertNotNull(zf.getEntry("base/dex/classes.dex"))
                assertNotNull(zf.getEntry("base/assets/index.html"))
                assertNotNull(zf.getEntry("META-INF/TKSTUDIO.SF"))
                assertNotNull(zf.getEntry("META-INF/TKSTUDIO.EC"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun buildPipelineSupportsNextJsApkPythonAabAndJavaApkPlusAab() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pipeline = BuildPipelineEngine(context)
        val signingRepo = SigningRepository(context)
        val toolchain = ToolchainRepository(context).inspectToolchain()
        val scratch = createTempDirectory("tk_pipeline_formats").toFile()

        try {
            // 1. Next.js / React project (no prebuilt index.html) -> APK
            val nextDir = File(scratch, "next_app").apply { mkdirs() }
            File(nextDir, "src/app").mkdirs()
            File(nextDir, "src/app/globals.css").writeText(".hero { color: #31D7F5; }")
            File(nextDir, "src/app/page.tsx").writeText(
                """
                import React, { useState } from 'react';
                export default function HomePage() {
                  const [count, setCount] = useState(0);
                  return (
                    <main className="hero">
                      <h1>Next App Live</h1>
                      <button onClick={() => setCount(count + 1)}>Tap {count}</button>
                    </main>
                  );
                }
                """.trimIndent()
            )
            val nextMeta = ProjectMetadata(
                id = "next_1",
                name = "NextDemo",
                directoryPath = nextDir.absolutePath,
                type = ProjectType.NEXT_JS,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 256L,
                fileCount = 2,
                entryFile = "src/app/page.tsx",
                packageId = "com.tkofficial.nextdemo"
            )
            val nextRecord = pipeline.executeBuildWithConfig(
                project = nextMeta,
                mode = BuildMode.AUTO,
                profile = BuildProfile.AUTO,
                config = BuildConfigSpec(
                    appName = "NextDemo",
                    packageId = "com.tkofficial.nextdemo",
                    versionName = "1.0.0",
                    versionCode = 1,
                    outputFormat = BuildOutputFormat.APK
                ),
                toolchainItems = toolchain,
                signingKey = null,
                signingPassword = "",
                signingRepo = signingRepo,
                onStageUpdate = { _, _, _ -> },
                onStepUpdate = {}
            )
            assertTrue("Next.js APK build should succeed: ${nextRecord.logLines.takeLast(4)}", nextRecord.success)
            assertEquals(BuildStage.DONE, nextRecord.stage)
            assertEquals("SIGNED_APK", nextRecord.artifactKind)
            assertTrue(nextRecord.outputPath!!.endsWith(".apk"))
            assertTrue(File(nextRecord.outputPath!!).exists())

            // 2. Python project -> AAB
            val pyDir = File(scratch, "py_app").apply { mkdirs() }
            File(pyDir, "main.py").writeText(
                """
                def greet(name):
                    return f"Hello {name}"
                print(greet("TK Studio"))
                """.trimIndent()
            )
            val pyMeta = ProjectMetadata(
                id = "py_1",
                name = "PyTool",
                directoryPath = pyDir.absolutePath,
                type = ProjectType.PYTHON,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 128L,
                fileCount = 1,
                entryFile = "main.py",
                packageId = "com.tkofficial.pytool"
            )
            val pyRecord = pipeline.executeBuildWithConfig(
                project = pyMeta,
                mode = BuildMode.MANUAL,
                profile = BuildProfile.RELEASE,
                config = BuildConfigSpec(
                    appName = "PyTool",
                    packageId = "com.tkofficial.pytool",
                    versionName = "2.1.0",
                    versionCode = 3,
                    outputFormat = BuildOutputFormat.AAB
                ),
                toolchainItems = toolchain,
                signingKey = null,
                signingPassword = "",
                signingRepo = signingRepo,
                onStageUpdate = { _, _, _ -> },
                onStepUpdate = {}
            )
            assertTrue("Python AAB build should succeed: ${pyRecord.logLines.takeLast(4)}", pyRecord.success)
            assertEquals("SIGNED_AAB", pyRecord.artifactKind)
            assertTrue(pyRecord.outputPath!!.endsWith(".aab"))
            val pyAabFile = File(pyRecord.outputPath!!)
            assertTrue(pyAabFile.exists())
            assertTrue(AabPackagerEngine.verifyAabArchive(pyAabFile).isValidAab)

            // 3. Java Android project -> APK + AAB together
            val javaDir = File(scratch, "java_app").apply { mkdirs() }
            File(javaDir, "MainActivity.java").writeText(
                """
                package com.tkofficial.javademo;
                public class MainActivity {
                    public static void main(String[] args) {
                        System.out.println("Java Engine Ready");
                    }
                }
                """.trimIndent()
            )
            val javaMeta = ProjectMetadata(
                id = "java_1",
                name = "JavaDemo",
                directoryPath = javaDir.absolutePath,
                type = ProjectType.JAVA_ANDROID,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 200L,
                fileCount = 1,
                entryFile = "MainActivity.java",
                packageId = "com.tkofficial.javademo"
            )
            val javaRecord = pipeline.executeBuildWithConfig(
                project = javaMeta,
                mode = BuildMode.CUSTOM,
                profile = BuildProfile.CUSTOM,
                config = BuildConfigSpec(
                    appName = "JavaDemo",
                    packageId = "com.tkofficial.javademo",
                    versionName = "1.2.0",
                    versionCode = 5,
                    outputFormat = BuildOutputFormat.APK_AND_AAB
                ),
                toolchainItems = toolchain,
                signingKey = null,
                signingPassword = "",
                signingRepo = signingRepo,
                onStageUpdate = { _, _, _ -> },
                onStepUpdate = {}
            )
            assertTrue("Java APK+AAB build should succeed: ${javaRecord.logLines.takeLast(4)}", javaRecord.success)
            assertEquals("SIGNED_APK_AND_AAB", javaRecord.artifactKind)
            assertTrue(javaRecord.outputPath!!.endsWith(".apk"))
            assertTrue(File(javaRecord.outputPath!!).exists())
            assertNotNull(javaRecord.secondaryOutputPath)
            assertTrue(javaRecord.secondaryOutputPath!!.endsWith(".aab"))
            val javaAabFile = File(javaRecord.secondaryOutputPath!!)
            assertTrue(javaAabFile.exists())
            assertTrue(AabPackagerEngine.verifyAabArchive(javaAabFile).isValidAab)
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun tkGitBuildEngineProducesSignedAabArtifact() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = TkGitStorageManager(context).also { it.ensureHierarchyInitialized() }
        val signingRepo = SigningRepository(context)
        val apkRepo = ApkToolRepository(context)
        val toolchainEngine = TkGitToolchainAndDependencyEngine(context, storage)
        val keystoreVerifier = TkGitKeystoreAndVerifierEngine(context, storage, signingRepo, apkRepo)
        val repairEngine = TkGitErrorAndRepairEngine(storage)
        val buildEngine = TkGitBuildEngine(context, storage, toolchainEngine, keystoreVerifier, repairEngine, signingRepo)
        val scratch = createTempDirectory("tkgit_aab_test").toFile()

        try {
            val nextDir = File(scratch, "tkgit_next").apply { mkdirs() }
            File(nextDir, "src/app").mkdirs()
            File(nextDir, "src/app/page.tsx").writeText(
                """
                export default function Page() {
                  return <div><h1>TK Git Next App</h1></div>;
                }
                """.trimIndent()
            )
            val project = ProjectMetadata(
                id = "tg_next",
                name = "TkGitNext",
                directoryPath = nextDir.absolutePath,
                type = ProjectType.NEXT_JS,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 128L,
                fileCount = 1,
                entryFile = "src/app/page.tsx",
                packageId = "com.tkofficial.tkgitnext"
            )

            val aabResult = buildEngine.executeBuild(
                project = project,
                config = TkGitBuildConfig(
                    mode = TkGitBuildMode.AUTOMATIC,
                    variant = TkGitVariant.DEBUG,
                    outputFormat = BuildOutputFormat.AAB
                ),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }

            assertTrue("Expected TK Git AAB build success: ${aabResult.summaryMessage}", aabResult.success)
            assertNotNull(aabResult.outputAabPath)
            val aabFile = File(aabResult.outputAabPath!!)
            assertTrue(aabFile.exists())
            assertTrue(AabPackagerEngine.verifyAabArchive(aabFile).isValidAab)
            assertEquals(15, aabResult.stages.count { it.state == TkGitStageState.COMPLETED })
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun multiLanguageLiveRuntimeExecutesPythonJavaAndNextJs() {
        // 1. Python valid execution: def, loop, if/elif/else, f-string, list len
        val pyValid = """
            def double_plus(n):
                return n * 2 + 1
            total = 0
            for i in range(4):
                total += double_plus(i)
            status = "high" if total > 10 else "low"
            print(f"Total={total} ({status})")
        """.trimIndent()
        val pyRes = MultiLanguageLiveRuntime.executePython(pyValid)
        assertTrue("Expected Python execution success: ${pyRes.diagnostics}", pyRes.success)
        assertTrue(pyRes.outputLines.any { it.contains("Total=16 (high)") })

        // Python error reporting includes line number
        val pyBroken = """
            x = 10
            if x > 5
                print("missing colon")
        """.trimIndent()
        val pyErrRes = MultiLanguageLiveRuntime.executePython(pyBroken)
        assertFalse(pyErrRes.success)
        assertTrue(pyErrRes.diagnostics.any { it.severity == "ERROR" && it.line == 2 })

        // 2. Java valid execution + Android UI AST extraction + missing semicolon diagnostic
        val javaValid = """
            package com.tkofficial.demo;
            public class Calculator {
                public static void main(String[] args) {
                    int score = 20 + 22;
                    System.out.println("Result=" + score);
                }
            }
        """.trimIndent()
        val javaRes = MultiLanguageLiveRuntime.executeJava(javaValid, appName = "Calculator")
        assertTrue(javaRes.success)
        assertEquals(LiveCodingLanguage.JAVA, javaRes.language)
        assertTrue(javaRes.outputLines.any { it.contains("Result=42") })
        assertTrue(javaRes.uiNodes.isNotEmpty())

        val javaBroken = """
            public class Broken {
                public static void main(String[] args) {
                    System.out.println("oops")
                }
            }
        """.trimIndent()
        val javaBrokenRes = MultiLanguageLiveRuntime.executeJava(javaBroken)
        assertFalse(javaBrokenRes.success)
        assertTrue(javaBrokenRes.diagnostics.any { it.line == 3 && it.severity == "ERROR" })

        // 3. Next.js / React JSX bundler
        val nextDir = createTempDirectory("tk_next_live").toFile()
        try {
            File(nextDir, "src/app").mkdirs()
            File(nextDir, "src/app/styles.css").writeText(".card-box { padding: 12px; }")
            File(nextDir, "src/app/page.tsx").writeText(
                """
                import { useState } from 'react';
                export default function Page() {
                  const [msg, setMsg] = useState("Ready");
                  return <div className="card-box"><h2>{msg}</h2></div>;
                }
                """.trimIndent()
            )
            val nextRes = MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(nextDir, "NextPreview")
            assertTrue(nextRes.success)
            val html = nextRes.generatedHtml.orEmpty()
            assertTrue(html.contains(".card-box { padding: 12px; }"))
            assertTrue(html.contains("function Page"))
            assertTrue(html.contains("useState"))
        } finally {
            nextDir.deleteRecursively()
        }
    }

    @Test
    fun gitHubRepoInputParserHandlesHttpsSshSlugsAndInvalidInputs() {
        assertEquals("mr-tk" to "tk-studio", GitHubApiDiagnostics.parseGitRepoInput("https://github.com/mr-tk/tk-studio"))
        assertEquals("mr-tk" to "tk-studio", GitHubApiDiagnostics.parseGitRepoInput("https://github.com/mr-tk/tk-studio.git"))
        assertEquals("mr-tk" to "tk-studio", GitHubApiDiagnostics.parseGitRepoInput("git@github.com:mr-tk/tk-studio.git"))
        assertEquals("mr-tk" to "tk-studio", GitHubApiDiagnostics.parseGitRepoInput("mr-tk/tk-studio"))
        assertNull(GitHubApiDiagnostics.parseGitRepoInput(""))
        assertNull(GitHubApiDiagnostics.parseGitRepoInput("singleword"))
        assertNull(GitHubApiDiagnostics.parseGitRepoInput("https://github.com/onlyowner"))
    }

    @Test
    fun multiFileNextJsWithInterfacesIconsAndApostrophesBundlesCleanly() {
        val nextDir = createTempDirectory("tk_next_multi").toFile()
        try {
            File(nextDir, "src/components").mkdirs()
            File(nextDir, "src/app").mkdirs()
            File(nextDir, "package.json").writeText("""{"name":"store","dependencies":{"next":"15.0.0","react":"19.0.0","lucide-react":"0.400.0"}}""")
            File(nextDir, "src/components/Navbar.tsx").writeText(
                """
                'use client';
                import React from 'react';
                import { ShoppingBag, Search } from 'lucide-react';
                export interface NavProps {
                  title: string;
                  count?: number;
                }
                export default function Navbar({ title }: NavProps) {
                  return (
                    <header className="flex items-center justify-between p-4">
                      <span>{title}</span>
                      <ShoppingBag className="w-5 h-5" />
                      <Search className="w-4 h-4" />
                    </header>
                  );
                }
                """.trimIndent()
            )
            File(nextDir, "src/app/page.tsx").writeText(
                """
                import Navbar from '@/components/Navbar';
                type BannerMode = 'promo' | 'default';
                export default function Page() {
                  const mode: BannerMode = 'promo';
                  return (
                    <main>
                      <Navbar title="TK Store" />
                      <p>Don't miss Men's drops in {mode} mode!</p>
                    </main>
                  );
                }
                """.trimIndent()
            )
            val res = MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(nextDir, "TK Store")
            assertTrue("Expected Next.js bundle to succeed: ${res.diagnostics}", res.success)
            val html = res.generatedHtml.orEmpty()
            assertTrue(html.contains("__tkRequire"))
            assertTrue(html.contains("function Navbar"))
            assertTrue(html.contains("Don't miss Men's drops"))
        } finally {
            nextDir.deleteRecursively()
        }
    }

    @Test
    fun kotlinAnalyzerHandlesFourQuoteRawStringsAndAstResolvesStringsXml() {
        val source = "val s = \"\"\"hello \"world\"\"\"\"\nfun ok() = true"
        val analysis = KotlinSourceAnalyzerEngine.analyzeSource("MainActivity.kt", source)
        assertFalse("Expected no unclosed string error, got: ${analysis.diagnostics}", analysis.hasErrors)

        val projDir = createTempDirectory("tk_ast_proj").toFile()
        try {
            File(projDir, "app/src/main/res/values").mkdirs()
            File(projDir, "app/src/main/java/com/demo").mkdirs()
            File(projDir, "app/src/main/res/values/strings.xml").writeText(
                """<resources><string name="welcome_msg">Welcome Home</string></resources>"""
            )
            File(projDir, "app/src/main/java/com/demo/VaComponents.kt").writeText(
                """
                @Composable fun HelperBadge() { Card { Box {} } }
                """.trimIndent()
            )
            File(projDir, "app/src/main/java/com/demo/MainActivity.kt").writeText(
                """
                @Composable fun MainScreen() {
                  Text(stringResource(R.string.welcome_msg))
                  OutlinedTextField(value = searchQueryInput, onValueChange = {})
                  Button(onClick = {}) { Text("Go") }
                }
                """.trimIndent()
            )
            val meta = ProjectMetadata(
                id = "demo_ast",
                name = "DemoApp",
                directoryPath = projDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1000L,
                updatedAt = 1000L,
                sizeBytes = 1024L,
                fileCount = 3,
                entryFile = "app/src/main/java/com/demo/MainActivity.kt",
                packageId = "com.demo.app"
            )
            val plan = KotlinUiAstCompilerEngine.compileProject(projDir, meta, BuildConfigSpec(appName = "DemoApp", packageId = "com.demo.app"))
            assertTrue("Expected non-empty AST screen nodes", plan.nodes.isNotEmpty())
            assertFalse("Must not emit fake placeholder card", plan.nodes.any { it.text.contains("Compose Screen compiled by TK Studio") })
            assertTrue("Should resolve strings.xml string", plan.nodes.any { it.text.contains("Welcome Home") })
            assertTrue("Should infer readable input label", plan.nodes.any { it.kind == "input" && it.text.contains("Search Query", ignoreCase = true) })
        } finally {
            projDir.deleteRecursively()
        }
    }

    @Test
    fun apkRepoFormatsSafTreeLabelsCleanly() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ApkToolRepository(ctx)
        assertEquals("Download/TK", repo.formatSafTreeLabel(android.net.Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADownload%2FTK")))
        assertEquals("Device Folder", repo.formatSafTreeLabel(android.net.Uri.parse("content://com.android.externalstorage.documents/tree/primary%3A")))
    }

    @Test
    fun kotlinSourceAnalyzerHandlesBackticksAndTemplateCharLiterals() {
        val src = """
            package com.demo
            fun `handles { braces } and chars`() {
                val c = '"'
                val msg = "Quote=${'$'}{if (c == '"') "double" else "single"} ok"
                val ok = listOf('(', '{', '[', ']', '}', ')')
            }
        """.trimIndent()
        val analysis = KotlinSourceAnalyzerEngine.analyzeSource("SampleTest.kt", src)
        assertFalse("Expected zero diagnostics, got: ${analysis.diagnostics}", analysis.hasErrors)
    }

    @Test
    fun multiScreenKotlinProjectCompilesWithoutInputSpam() {
        val projDir = createTempDirectory("tk_multiscreen_kt").toFile()
        try {
            File(projDir, "app/src/main/java/com/agin").mkdirs()
            File(projDir, "app/src/test/java/com/agin").mkdirs()
            File(projDir, "app/src/main/res/font").mkdirs()
            File(projDir, "app/src/main/res/font/Inter-Bold.ttf").writeText("font-placeholder")
            File(projDir, "app/src/main/java/com/agin/Theme.kt").writeText("val BrandBlue = 0xFF4169FF")
            File(projDir, "app/src/main/java/com/agin/VaComponents.kt").writeText(
                """
                @Composable fun InputFieldWrapper(value: String, onValueChange: (String) -> Unit) {
                    OutlinedTextField(value = value, onValueChange = onValueChange)
                }
                """.trimIndent()
            )
            File(projDir, "app/src/main/java/com/agin/BrowserScreen.kt").writeText(
                """
                @Composable fun BrowserScreen(uiState: BrowserUiState) {
                    TopAppBar(title = { Text("Web Browser") })
                    OutlinedTextField(
                        value = uiState.addressUrl,
                        onValueChange = {},
                        label = {
                            Text("Search or enter URL")
                        }
                    )
                    Button(onClick = {}) { Text("Open Page") }
                }
                """.trimIndent()
            )
            File(projDir, "app/src/main/java/com/agin/FileManagerScreens.kt").writeText(
                """
                @Composable fun FileManagerScreens(items: List<String>, showHiddenFiles: Boolean) {
                    Text("Files (${'$'}{items.size} total)")
                    OutlinedTextField(value = uiState.folderFilter, onValueChange = {})
                    Row {
                        Text("Show Hidden")
                        Switch(checked = showHiddenFiles, onCheckedChange = {})
                    }
                    Button(onClick = {}) { Text("Scan Storage") }
                }
                """.trimIndent()
            )
            File(projDir, "app/src/test/java/com/agin/BrokenFixtureTest.kt").writeText("fun `bad test`() { val s = \"unclosed")

            val meta = ProjectMetadata(
                id = "agin_multi",
                name = "Agin",
                directoryPath = projDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1000L,
                updatedAt = 1000L,
                sizeBytes = 2048L,
                fileCount = 6,
                entryFile = "app/src/main/java/com/agin/BrowserScreen.kt",
                packageId = "com.example.agin"
            )
            val result = KotlinUiAstCompilerEngine.compileProject(
                projDir,
                meta,
                BuildConfigSpec(appName = "Agin", packageId = "com.example.agin")
            )
            val sectionTitles = result.nodes.filter { it.kind == "section" }.map { it.text }
            assertTrue("Expected humanized Browser section, got $sectionTitles", "Browser" in sectionTitles)
            assertTrue("Expected humanized File Manager section, got $sectionTitles", "File Manager" in sectionTitles)
            assertFalse("Must not expose raw .kt filenames as sections", sectionTitles.any { it.endsWith(".kt") })
            assertFalse("Must not emit empty VaComponents generic Input wrapper", "Va Components" in sectionTitles)
            assertFalse("Must not emit pure Theme section", "Theme" in sectionTitles)

            val inputLabels = result.nodes.filter { it.kind == "input" }.map { it.text }
            assertFalse("Must not repeat raw 'Input' fallback: $inputLabels", "Input" in inputLabels)
            assertTrue("Should extract multiline Browser input label", inputLabels.any { it.contains("Search or enter URL") })
            assertTrue("Should infer dotted folderFilter label", inputLabels.any { it.contains("Folder Filter") })

            assertTrue("Should preserve humanized template text", result.nodes.any { it.text.contains("Files (") })
            assertTrue("Should extract switch with contextual label", result.nodes.any { it.kind == "switch" && it.text != "Enable Feature Toggle" })
        } finally {
            projDir.deleteRecursively()
        }
    }

    @Test
    fun webAndPythonWrappersEnforceZoomLockViewport() {
        val pyDir = createTempDirectory("tk_py_zoom").toFile()
        try {
            File(pyDir, "main.py").writeText("print('Hello Zoom Lock')")
            val meta = ProjectMetadata(
                id = "py_zoom",
                name = "PyLock",
                directoryPath = pyDir.absolutePath,
                type = ProjectType.PYTHON,
                createdAt = 1000L,
                updatedAt = 1000L,
                sizeBytes = 64L,
                fileCount = 1,
                entryFile = "main.py",
                packageId = "com.tkofficial.pylock"
            )
            val preview = WebToApkWrapperEngine.inspectAndGeneratePreview(
                pyDir,
                meta,
                BuildConfigSpec(appName = "PyLock", packageId = "com.tkofficial.pylock")
            )
            val html = preview.synthesizedHtmlEntry?.second.orEmpty()
            assertTrue("Python HTML must disable user-scalable zoom", html.contains("user-scalable=no"))
            assertTrue("Python HTML must lock maximum-scale=1.0", html.contains("maximum-scale=1.0"))
            assertTrue("Generated Kotlin must disable builtInZoomControls", preview.generatedKotlin.contains("builtInZoomControls = false"))
        } finally {
            pyDir.deleteRecursively()
        }
    }

    @Test
    fun apkRepoInstallPermissionAndFileProviderIntentAreValid() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ApkToolRepository(ctx)
        val settingsIntent = repo.createUnknownAppSourcesSettingsIntent()
        assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, settingsIntent.action)
        assertTrue(settingsIntent.dataString?.contains(ctx.packageName) == true)

        val pkgInfo = ctx.packageManager.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        val perms = pkgInfo.requestedPermissions?.toList().orEmpty()
        assertTrue(
            "App manifest must declare REQUEST_INSTALL_PACKAGES for built APK installation",
            perms.contains(android.Manifest.permission.REQUEST_INSTALL_PACKAGES)
        )

        val tmpApk = File(repo.cacheApkDir, "install_check.apk").apply { writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) }
        val handoff = repo.createInstallHandoffIntent(tmpApk)
        assertEquals(android.content.Intent.ACTION_VIEW, handoff.action)
        assertEquals("application/vnd.android.package-archive", handoff.type)
        assertTrue((handoff.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertNotNull(handoff.clipData)
    }
}
