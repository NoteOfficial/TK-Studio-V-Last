package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.AabPackagerEngine
import com.example.data.ApkSignerEngine
import com.example.data.ApkToolRepository
import com.example.data.BuildBoundaryKind
import com.example.data.BuildDiagnosticsEngine
import com.example.data.BuildPipelineEngine
import com.example.data.GitHubApiDiagnostics
import com.example.data.KotlinSourceAnalyzerEngine
import com.example.data.KotlinUiAstCompilerEngine
import com.example.data.LiveCodingLanguage
import com.example.data.LocalizationEngine
import com.example.data.MultiLanguageLiveRuntime
import com.example.data.SigningRepository
import com.example.data.TestQaEngine
import com.example.data.ToolchainRepository
import com.example.data.WebToApkWrapperEngine
import com.example.data.WorkflowBuilderEngine
import com.example.data.db.StudioDatabase
import com.example.data.tkgit.TkGitBuildConfig
import com.example.data.tkgit.TkGitBuildEngine
import com.example.data.tkgit.TkGitBuildMode
import com.example.data.tkgit.TkGitBuildScaffolderEngine
import com.example.data.tkgit.TkGitBuildTypeKind
import com.example.data.tkgit.TkGitErrorAndRepairEngine
import com.example.data.tkgit.TkGitKeystoreAndVerifierEngine
import com.example.data.tkgit.TkGitOfflineReadiness
import com.example.data.tkgit.TkGitProjectDetector
import com.example.data.tkgit.TkGitStageState
import com.example.data.tkgit.TkGitStorageManager
import com.example.data.tkgit.TkGitToolchainAndDependencyEngine
import com.example.data.tkgit.TkGitVariant
import com.example.data.ProjectWorkspaceRepository
import com.example.model.AppSettingsState
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildOutputFormat
import com.example.model.BuildProfile
import com.example.model.BuildStage
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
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
            val nextOutPath = nextRecord.outputPath!!
            assertTrue(nextOutPath.endsWith(".apk"))
            assertTrue(File(nextOutPath).exists())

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
            val pyOutPath = pyRecord.outputPath!!
            assertTrue(pyOutPath.endsWith(".aab"))
            val pyAabFile = File(pyOutPath)
            assertTrue(pyAabFile.exists())
            assertTrue(AabPackagerEngine.verifyAabArchive(pyAabFile).isValidAab)

            // 3. Java Android project -> fails honestly on-device without host javac/d8/android.jar (never emits fake APK+AAB)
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
            assertFalse("Native Java build must fail honestly without host javac/d8", javaRecord.success)
            assertEquals(BuildStage.FAILED, javaRecord.stage)
            assertEquals("ERR_NATIVE_TOOLCHAIN_UNAVAILABLE", javaRecord.errorCode)
            assertEquals(null, javaRecord.outputPath)
            assertEquals(null, javaRecord.secondaryOutputPath)

            // 4. Web-to-APK project -> APK + AAB together succeed honestly
            val wapDualDir = File(scratch, "wap_dual").apply { mkdirs() }
            File(wapDualDir, "index.html").writeText("<!doctype html><html><body><h1>Dual Build</h1></body></html>")
            val wapDualMeta = ProjectMetadata(
                id = "wap_dual_1",
                name = "WapDual",
                directoryPath = wapDualDir.absolutePath,
                type = ProjectType.WEB_TO_APK,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 128L,
                fileCount = 1,
                entryFile = "index.html",
                packageId = "com.tkofficial.wapdual"
            )
            val wapDualRecord = pipeline.executeBuildWithConfig(
                project = wapDualMeta,
                mode = BuildMode.CUSTOM,
                profile = BuildProfile.CUSTOM,
                config = BuildConfigSpec(
                    appName = "WapDual",
                    packageId = "com.tkofficial.wapdual",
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
            assertTrue("Web-to-APK APK+AAB build should succeed: ${wapDualRecord.logLines.takeLast(4)}", wapDualRecord.success)
            assertEquals("SIGNED_APK_AND_AAB", wapDualRecord.artifactKind)
            val dualApkPath = wapDualRecord.outputPath!!
            val dualAabPath = wapDualRecord.secondaryOutputPath!!
            assertTrue(dualApkPath.endsWith(".apk") && File(dualApkPath).exists())
            assertTrue(dualAabPath.endsWith(".aab") && File(dualAabPath).exists())
            assertTrue(AabPackagerEngine.verifyAabArchive(File(dualAabPath)).isValidAab)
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

    @Test
    fun apkAndAabExcludeSourceConfigsTemplatesAndKeystores() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val scratch = createTempDirectory("tk_clean_pkg").toFile()
        try {
            val projDir = File(scratch, "sample_android").apply { mkdirs() }
            File(projDir, "app/src/main/java/com/example/sample").mkdirs()
            File(projDir, "assets").mkdirs()
            File(projDir, "runtime-templates/nativeruntime").mkdirs()
            File(projDir, ".github/workflows").mkdirs()

            File(projDir, "www").mkdirs()
            File(projDir, "www/index.html").writeText("<!doctype html><html><body><h1>Clean Pkg</h1></body></html>")
            File(projDir, "app/src/main/java/com/example/sample/HomeScreen.kt").writeText(
                """
                @Composable fun HomeScreen() {
                    Text("Welcome Home")
                    Button(onClick = {}) { Text("Open Workspace") }
                }
                """.trimIndent()
            )
            File(projDir, "assets/runtime_data.json").writeText("{\"ready\":true}")
            File(projDir, "runtime-templates/nativeruntime/NativeAppActivity.java").writeText("public class NativeAppActivity {}")
            File(projDir, "debug.keystore").writeText("SECRET_KEYSTORE")
            File(projDir, "debug.keystore.base64").writeText("U0VDUkVU")
            File(projDir, "build.gradle.kts").writeText("plugins {}")
            File(projDir, ".github/workflows/ci.yml").writeText("name: CI")
            File(projDir, "FINAL_AUDIT_REPORT.md").writeText("# Audit")

            val meta = ProjectMetadata(
                id = "clean_pkg_test",
                name = "SampleWebClean",
                directoryPath = projDir.absolutePath,
                type = ProjectType.WEB_TO_APK,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 2048L,
                fileCount = 9,
                entryFile = "www/index.html",
                packageId = "com.tkofficial.sampleclean"
            )

            // 1. BuildPipelineEngine APK + AAB
            val pipeline = BuildPipelineEngine(ctx)
            val signingRepo = SigningRepository(ctx)
            val apkRepo = ApkToolRepository(ctx)
            val record = runBlocking {
                val toolchain = ToolchainRepository(ctx).inspectToolchain()
                pipeline.executeBuildWithConfig(
                    project = meta,
                    mode = BuildMode.MANUAL,
                    profile = BuildProfile.DEBUG,
                    config = BuildConfigSpec(
                        appName = "SampleAndroid",
                        packageId = "com.tkofficial.sampleclean",
                        outputFormat = BuildOutputFormat.APK_AND_AAB
                    ),
                    toolchainItems = toolchain,
                    signingKey = null,
                    signingPassword = "",
                    signingRepo = signingRepo,
                    onStageUpdate = { _, _, _ -> },
                    onStepUpdate = {}
                )
            }
            assertTrue("BuildPipelineEngine should succeed: ${record.logLines.takeLast(5)}", record.success)
            val apkFile = File(record.outputPath!!)
            val aabFile = File(record.secondaryOutputPath!!)
            assertTrue(apkFile.exists())
            assertTrue(aabFile.exists())

            ZipFile(apkFile).use { zip ->
                val assetNames = zip.entries().asSequence().map { it.name }.filter { it.startsWith("assets/") }.toList()
                assertTrue("Expected assets/runtime_data.json in $assetNames", "assets/runtime_data.json" in assetNames)
                assertFalse("Must not leak .kt into APK assets: $assetNames", assetNames.any { it.endsWith(".kt") })
                assertFalse("Must not leak .java into APK assets: $assetNames", assetNames.any { it.endsWith(".java") })
                assertFalse("Must not leak debug.keystore: $assetNames", assetNames.any { it.contains("debug.keystore") })
                assertFalse("Must not leak build.gradle.kts: $assetNames", assetNames.any { it.contains("build.gradle") })
                assertFalse("Must not leak .github: $assetNames", assetNames.any { it.contains(".github") })
                assertFalse("Must not leak runtime-templates: $assetNames", assetNames.any { it.contains("runtime-templates") })
                assertFalse("Must not leak .md docs: $assetNames", assetNames.any { it.endsWith(".md") })
            }

            ZipFile(aabFile).use { zip ->
                val baseAssets = zip.entries().asSequence().map { it.name }.filter { it.startsWith("base/assets/") }.toList()
                assertTrue("Expected base/assets/runtime_data.json in $baseAssets", "base/assets/runtime_data.json" in baseAssets)
                assertFalse("Must not leak .kt into AAB base/assets: $baseAssets", baseAssets.any { it.endsWith(".kt") })
                assertFalse("Must not leak debug.keystore into AAB: $baseAssets", baseAssets.any { it.contains("debug.keystore") })
                assertFalse("Must not leak runtime-templates into AAB: $baseAssets", baseAssets.any { it.contains("runtime-templates") })
            }

            // 2. TkGitBuildEngine APK + AAB
            val storage = TkGitStorageManager(ctx).apply { ensureHierarchyInitialized() }
            val tkGitEngine = TkGitBuildEngine(
                context = ctx,
                storage = storage,
                toolchainEngine = TkGitToolchainAndDependencyEngine(ctx, storage),
                keystoreVerifier = TkGitKeystoreAndVerifierEngine(ctx, storage, signingRepo, apkRepo),
                errorRepairEngine = TkGitErrorAndRepairEngine(storage),
                signingRepo = signingRepo
            )
            val blockedNativeRes = runBlocking {
                tkGitEngine.executeBuild(
                    project = meta.copy(id = "tg_native_blocked"),
                    config = TkGitBuildConfig(
                        mode = TkGitBuildMode.MANUAL,
                        variant = TkGitVariant.DEBUG,
                        outputFormat = BuildOutputFormat.APK_AND_AAB
                    ),
                    selectedKeystore = null,
                    keystorePassword = ""
                ) { _, _, _, _, _ -> }
            }
            assertFalse("TkGitBuildEngine must honestly block when .kt + build.gradle.kts are present", blockedNativeRes.success)
            assertTrue(blockedNativeRes.blockedByPlatformLimit)

            // Clean Web-to-APK workspace without .kt/.java/build.gradle.kts still excludes junk/keystores/templates/docs
            File(projDir, "app").deleteRecursively()
            File(projDir, "build.gradle.kts").delete()
            File(projDir, "runtime-templates/nativeruntime/NativeAppActivity.java").delete()
            File(projDir, "runtime-templates/nativeruntime/classes.dex").writeText("FAKE_TEMPLATE_DEX")
            val tgRes = runBlocking {
                tkGitEngine.executeBuild(
                    project = meta.copy(id = "tg_clean_pkg"),
                    config = TkGitBuildConfig(
                        mode = TkGitBuildMode.MANUAL,
                        variant = TkGitVariant.DEBUG,
                        outputFormat = BuildOutputFormat.APK_AND_AAB
                    ),
                    selectedKeystore = null,
                    keystorePassword = ""
                ) { _, _, _, _, _ -> }
            }
            assertTrue("TkGitBuildEngine should succeed on pure Web-to-APK: ${tgRes.summaryMessage}", tgRes.success)
            ZipFile(File(tgRes.outputApkPath!!)).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.filter { it.startsWith("assets/") }.toList()
                assertTrue("TK Git APK must keep assets/runtime_data.json", "assets/runtime_data.json" in names)
                assertFalse("TK Git APK must not leak .kt, .md, debug.keystore, .github, or templates: $names",
                    names.any { it.endsWith(".kt") || it.endsWith(".md") || it.contains("debug.keystore") || it.contains(".github") || it.contains("runtime-templates") })
            }
            ZipFile(File(tgRes.outputAabPath!!)).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.filter { it.startsWith("base/assets/") }.toList()
                assertTrue("TK Git AAB must keep base/assets/runtime_data.json", "base/assets/runtime_data.json" in names)
                assertFalse("TK Git AAB must not leak .kt, .md, debug.keystore, or runtime-templates: $names",
                    names.any { it.endsWith(".kt") || it.endsWith(".md") || it.contains("debug.keystore") || it.contains("runtime-templates") })
            }
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun kotlinUiAstStripsDialogsTestTagsMimeTypesAndBrokenTemplates() {
        val projDir = createTempDirectory("tk_ast_noise").toFile()
        try {
            File(projDir, "app/src/main/java/com/noise").mkdirs()
            File(projDir, "runtime-templates/nativeruntime").mkdirs()

            File(projDir, "runtime-templates/nativeruntime/NativeAppActivity.java").writeText(
                """
                public class NativeAppActivity {
                    void init() { Button b = new Button("Template Noise Tab"); }
                }
                """.trimIndent()
            )
            File(projDir, "app/src/main/java/com/noise/HomeScreen.kt").writeText(
                """
                @Composable fun HomeScreen(items: List<String>, latestFile: String?, r: Any) {
                    Text("TK Studio")
                    Text("Files (${'$'}{items.size} total)")
                    Text("Label • ${'$'}{r.durationMs}ms${'$'}{latestFile?.let { "ok" } ?: ""}")
                    Button(
                        onClick = { launcher.launch("application/zip") },
                        modifier = Modifier.testTag("home_new_project_button")
                    ) {
                        Text("New Project")
                    }
                    if (showDialog) {
                        AlertDialog(
                            onDismissRequest = {},
                            title = { Text("Create Project") },
                            text = { OutlinedTextField(value = projName, onValueChange = {}, label = { Text("Project Name") }) },
                            confirmButton = { Button(onClick = {}) { Text("Resume") } }
                        )
                    }
                }
                """.trimIndent()
            )

            val meta = ProjectMetadata(
                id = "noise_ast",
                name = "NoiseCheck",
                directoryPath = projDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 512L,
                fileCount = 2,
                entryFile = "app/src/main/java/com/noise/HomeScreen.kt",
                packageId = "com.tkofficial.noisecheck"
            )
            val result = KotlinUiAstCompilerEngine.compileProject(
                projDir,
                meta,
                BuildConfigSpec(appName = "NoiseCheck", packageId = "com.tkofficial.noisecheck")
            )
            val allTexts = result.nodes.map { it.text }
            assertTrue("Should preserve New Project button, got $allTexts", result.nodes.any { it.kind == "button" && it.text == "New Project" })
            assertTrue("Should preserve humanized count text, got $allTexts", allTexts.any { it.contains("Files (0 total)") })
            assertFalse("Must not emit testTag ID as button: $allTexts", allTexts.any { it.contains("home_new_project_button") })
            assertFalse("Must not emit MIME type as button: $allTexts", allTexts.any { it.contains("application/zip") })
            assertFalse("Must not emit broken nested template literal: $allTexts", allTexts.any { it.contains("latestFile?.let") || it.contains("\${") })
            assertFalse("Must not leak AlertDialog field Project Name: $allTexts", allTexts.any { it == "Project Name" })
            assertFalse("Must not leak AlertDialog Resume button: $allTexts", result.nodes.any { it.kind == "button" && it.text == "Resume" })
            assertFalse("Must not scan runtime-templates: $allTexts", allTexts.any { it.contains("Native App") || it.contains("Template Noise Tab") })
        } finally {
            projDir.deleteRecursively()
        }
    }

    @Test
    fun nextJsStrayHtmlDoesNotHijackAndFontsRoutesAsyncTailwindWork() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val scratch = createTempDirectory("tk_next_upgrade").toFile()
        try {
            val nextDir = File(scratch, "next_multi").apply { mkdirs() }
            File(nextDir, "docs").mkdirs()
            File(nextDir, "public").mkdirs()
            File(nextDir, "src/app/about").mkdirs()

            File(nextDir, "docs/extra.html").writeText("<html><body>Stray Docs HTML</body></html>")
            File(nextDir, "package.json").writeText("{\"name\":\"next-multi\"}")
            File(nextDir, "public/banner.svg").writeText("<svg xmlns='http://www.w3.org/2000/svg' width='20' height='20'></svg>")
            File(nextDir, "src/app/layout.tsx").writeText(
                """
                import { Inter } from 'next/font/google';
                const inter = Inter({ subsets: ['latin'] });
                export default function RootLayout({ children }: { children: React.ReactNode }) {
                  return <html lang="en"><body className={inter.className}><main className="p-4 bg-slate-900">{children}</main></body></html>;
                }
                """.trimIndent()
            )
            File(nextDir, "src/app/page.tsx").writeText(
                """
                import Link from 'next/link';
                type AppConfig = { title: string };
                const cfg: AppConfig = { title: "Multi Next Home" };
                export default async function Page() {
                  return (
                    <section className="p-6 rounded-xl bg-blue-600 text-white">
                      <h1>{cfg.title}</h1>
                      <Link href="/about">Go About</Link>
                    </section>
                  );
                }
                """.trimIndent()
            )
            File(nextDir, "src/app/about/page.tsx").writeText(
                """
                import Link from 'next/link';
                export default function AboutPage() {
                  return <div><h2>About Route</h2><Link href="/">Back Home</Link></div>;
                }
                """.trimIndent()
            )

            // Stray docs/extra.html must NOT hijack ProjectType.NEXT_JS
            assertNull(
                "Stray HTML must not hijack NEXT_JS build",
                WebToApkWrapperEngine.resolveHtmlEntryFile(nextDir, "src/app/page.tsx", ProjectType.NEXT_JS)
            )

            val bundle = MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(nextDir, "NextMulti")
            val html = bundle.generatedHtml.orEmpty()
            assertTrue("Bundle must compile routes map", html.contains("__tkRoutes") && html.contains("\"/about\""))
            assertTrue("Bundle must shim next/font", html.contains("__fontShim"))
            assertTrue("Bundle must include Tailwind JIT runtime", html.contains("__applyTailwindJit"))
            assertFalse("Const TS annotation must be stripped", html.contains("const cfg: AppConfig"))

            val meta = ProjectMetadata(
                id = "next_multi_apk",
                name = "NextMulti",
                directoryPath = nextDir.absolutePath,
                type = ProjectType.NEXT_JS,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 1024L,
                fileCount = 6,
                entryFile = "src/app/page.tsx",
                packageId = "com.tkofficial.nextmulti"
            )
            val record = runBlocking {
                BuildPipelineEngine(ctx).executeBuildWithConfig(
                    project = meta,
                    mode = BuildMode.AUTO,
                    profile = BuildProfile.DEBUG,
                    config = BuildConfigSpec(appName = "NextMulti", packageId = "com.tkofficial.nextmulti", outputFormat = BuildOutputFormat.APK),
                    toolchainItems = ToolchainRepository(ctx).inspectToolchain(),
                    signingKey = null,
                    signingPassword = "",
                    signingRepo = SigningRepository(ctx),
                    onStageUpdate = { _, _, _ -> },
                    onStepUpdate = {}
                )
            }
            assertTrue("Next.js APK build should succeed: ${record.logLines.takeLast(5)}", record.success)
            ZipFile(File(record.outputPath!!)).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.filter { it.startsWith("assets/") }.toList()
                assertTrue("Expected assets/tk_next_index.html in $names", "assets/tk_next_index.html" in names)
                assertTrue("Expected assets/banner.svg in $names", "assets/banner.svg" in names)
                assertFalse("Must not dump .tsx or package.json into APK assets: $names", names.any { it.endsWith(".tsx") || it.contains("package.json") || it.contains("extra.html") })
            }
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun pythonApkBundlesInteractiveRunnerWithoutRawSourceDump() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val scratch = createTempDirectory("tk_py_runner_apk").toFile()
        try {
            val pyDir = File(scratch, "py_interactive").apply { mkdirs() }
            File(pyDir, "main.py").writeText(
                """
                name = input("Your name:")
                print(f"Hi {name}")
                """.trimIndent()
            )
            File(pyDir, "README.md").writeText("# Python Tool")
            File(pyDir, "requirements.txt").writeText("requests==2.32.0")

            val meta = ProjectMetadata(
                id = "py_interactive",
                name = "PyInteractive",
                directoryPath = pyDir.absolutePath,
                type = ProjectType.PYTHON,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 256L,
                fileCount = 3,
                entryFile = "main.py",
                packageId = "com.tkofficial.pyinteractive"
            )
            val record = runBlocking {
                BuildPipelineEngine(ctx).executeBuildWithConfig(
                    project = meta,
                    mode = BuildMode.AUTO,
                    profile = BuildProfile.DEBUG,
                    config = BuildConfigSpec(appName = "PyInteractive", packageId = "com.tkofficial.pyinteractive", outputFormat = BuildOutputFormat.APK),
                    toolchainItems = ToolchainRepository(ctx).inspectToolchain(),
                    signingKey = null,
                    signingPassword = "",
                    signingRepo = SigningRepository(ctx),
                    onStageUpdate = { _, _, _ -> },
                    onStepUpdate = {}
                )
            }
            assertTrue("Python APK build should succeed: ${record.logLines.takeLast(5)}", record.success)
            ZipFile(File(record.outputPath!!)).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.filter { it.startsWith("assets/") }.toList()
                assertTrue("Expected assets/tk_python_index.html in $names", "assets/tk_python_index.html" in names)
                assertFalse("Must not leak .py or README.md into APK assets: $names", names.any { it.endsWith(".py") || it.endsWith(".md") || it.endsWith("requirements.txt") })
                val pyHtml = zip.getInputStream(zip.getEntry("assets/tk_python_index.html")).bufferedReader().readText()
                assertTrue("Interactive Python APK must include live JS runner", pyHtml.contains("executePythonJs") && pyHtml.contains("py-input-panel") && pyHtml.contains("btn-run"))
            }
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun kotlinUiAstStripsConditionalRecoveryAndPermissionBannersAndResolvesStrProps() {
        val projDir = createTempDirectory("tk_ast_cond_guard").toFile()
        try {
            File(projDir, "app/src/main/java/com/clean").mkdirs()
            File(projDir, "app/src/main/java/com/clean/HomeScreen.kt").writeText(
                """
                @Composable fun HomeScreen(state: Any, str: Any) {
                    TopAppBar(title = { Text("TK Studio") })
                    if (state.recoveryDrafts.isNotEmpty()) {
                        Button(onClick = {}) { Text("Resume") }
                        Button(onClick = {}) { Text("Dismiss") }
                    }
                    AnimatedVisibility(visible = needsNotifications) {
                        Button(onClick = {}) { Text("Allow Alerts") }
                    }
                    if (!settings.permissionsSetupDismissed) {
                        Button(onClick = {}) { Text("Grant Folder") }
                        Button(onClick = {}) { Text("Allow Installs") }
                    }
                    Text("Quick Workspace")
                    StudioPrimaryButton(text = str.newProject, onClick = {})
                }
                """.trimIndent()
            )
            val meta = ProjectMetadata(
                id = "cond_guard_ast",
                name = "CondGuard",
                directoryPath = projDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 512L,
                fileCount = 1,
                entryFile = "app/src/main/java/com/clean/HomeScreen.kt",
                packageId = "com.tkofficial.condguard"
            )
            val result = KotlinUiAstCompilerEngine.compileProject(
                projDir,
                meta,
                BuildConfigSpec(appName = "CondGuard", packageId = "com.tkofficial.condguard")
            )
            val texts = result.nodes.map { it.text }
            assertTrue("Should preserve TopAppBar heading 'TK Studio', got $texts", texts.any { it == "TK Studio" })
            assertTrue("Should preserve 'Quick Workspace', got $texts", texts.any { it == "Quick Workspace" })
            assertTrue("Should resolve str.newProject to 'New Project', got $texts", result.nodes.any { it.kind == "button" && it.text == "New Project" })
            assertFalse("Must exclude Resume banner button: $texts", texts.any { it == "Resume" })
            assertFalse("Must exclude Dismiss banner button: $texts", texts.any { it == "Dismiss" })
            assertFalse("Must exclude Allow Alerts button: $texts", texts.any { it == "Allow Alerts" })
            assertFalse("Must exclude Grant Folder button: $texts", texts.any { it == "Grant Folder" })
            assertFalse("Must exclude Allow Installs button: $texts", texts.any { it == "Allow Installs" })
        } finally {
            projDir.deleteRecursively()
        }
    }

    @Test
    fun buildPipelineGatesComposeGradleAppsInAutoAndAllowsOptInUiPreview() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val scratch = createTempDirectory("tk_compose_gate").toFile()
        try {
            val projDir = File(scratch, "compose_app").apply { mkdirs() }
            File(projDir, "app/src/main/java/com/composegate").mkdirs()
            File(projDir, "build.gradle.kts").writeText(
                """
                plugins {
                    id("com.android.application") version "8.5.0"
                }
                """.trimIndent()
            )
            File(projDir, "app/src/main/AndroidManifest.xml").writeText(
                """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.tkofficial.composegate">
                    <application android:label="ComposeGate">
                        <activity android:name=".MainActivity" android:exported="true">
                            <intent-filter>
                                <action android:name="android.intent.action.MAIN" />
                                <category android:name="android.intent.category.LAUNCHER" />
                            </intent-filter>
                        </activity>
                    </application>
                </manifest>
                """.trimIndent()
            )
            File(projDir, "app/src/main/java/com/composegate/MainActivity.kt").writeText(
                """
                package com.tkofficial.composegate
                import androidx.compose.material3.Text
                import androidx.compose.material3.Button
                import androidx.compose.runtime.Composable
                @Composable fun MainScreen() {
                    Text("Compose Gate Ready")
                    Button(onClick = {}) { Text("Run") }
                }
                """.trimIndent()
            )
            val meta = ProjectMetadata(
                id = "compose_gate_proj",
                name = "ComposeGate",
                directoryPath = projDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 1024L,
                fileCount = 3,
                entryFile = "app/src/main/java/com/composegate/MainActivity.kt",
                packageId = "com.tkofficial.composegate"
            )
            val pipeline = BuildPipelineEngine(ctx)
            val signingRepo = SigningRepository(ctx)
            val toolchain = runBlocking { ToolchainRepository(ctx).inspectToolchain() }

            val proposal = runBlocking {
                pipeline.buildAutoProposal(
                    meta,
                    BuildConfigSpec(appName = "ComposeGate", packageId = "com.tkofficial.composegate"),
                    toolchain
                )
            }
            assertFalse("Compose + AGP project must report CI required in proposal", proposal.canCompileBinaryApkLocally)

            val autoRecord = runBlocking {
                pipeline.executeBuildWithConfig(
                    project = meta,
                    mode = BuildMode.AUTO,
                    profile = BuildProfile.DEBUG,
                    config = BuildConfigSpec(appName = "ComposeGate", packageId = "com.tkofficial.composegate"),
                    toolchainItems = toolchain,
                    signingKey = null,
                    signingPassword = "",
                    signingRepo = signingRepo,
                    onStageUpdate = { _, _, _ -> },
                    onStepUpdate = {}
                )
            }
            assertFalse("AUTO mode must block Compose/AGP app without silent fallback", autoRecord.success)
            assertTrue("Error code should indicate Gradle CI required: ${autoRecord.errorCode}", autoRecord.errorCode == "ERR_GRADLE_CI_REQUIRED")

            val previewRecord = runBlocking {
                pipeline.executeBuildWithConfig(
                    project = meta,
                    mode = BuildMode.MANUAL,
                    profile = BuildProfile.DEBUG,
                    config = BuildConfigSpec(
                        appName = "ComposeGate",
                        packageId = "com.tkofficial.composegate",
                        allowOnDeviceUiAstPreview = true
                    ),
                    toolchainItems = toolchain,
                    signingKey = null,
                    signingPassword = "",
                    signingRepo = signingRepo,
                    onStageUpdate = { _, _, _ -> },
                    onStepUpdate = {}
                )
            }
            assertFalse("MANUAL mode must also refuse fake template APK even when allowOnDeviceUiAstPreview=true", previewRecord.success)
            assertEquals("ERR_GRADLE_CI_REQUIRED", previewRecord.errorCode)
            assertEquals(null, previewRecord.outputPath)

            // Verify QA suite against a real Web-to-APK build validates workspace, output APK, localization, and permissions
            val webQaDir = File(scratch, "web_qa").apply { mkdirs() }
            File(webQaDir, "index.html").writeText("<html><body><h1>QA Web</h1></body></html>")
            val webQaMeta = meta.copy(
                id = "web_qa_proj",
                name = "WebQa",
                directoryPath = webQaDir.absolutePath,
                type = ProjectType.WEB_TO_APK,
                entryFile = "index.html",
                packageId = "com.tkofficial.webqa"
            )
            val webQaRecord = runBlocking {
                pipeline.executeBuildWithConfig(
                    project = webQaMeta,
                    mode = BuildMode.AUTO,
                    profile = BuildProfile.DEBUG,
                    config = BuildConfigSpec(appName = "WebQa", packageId = "com.tkofficial.webqa"),
                    toolchainItems = toolchain,
                    signingKey = null,
                    signingPassword = "",
                    signingRepo = signingRepo,
                    onStageUpdate = { _, _, _ -> },
                    onStepUpdate = {}
                )
            }
            assertTrue("Web-to-APK QA record should succeed: ${webQaRecord.logLines.takeLast(5)}", webQaRecord.success)
            val qaResults = runBlocking {
                val db = StudioDatabase.getInstance(ctx)
                TestQaEngine(ctx).runFullSuite(
                    projects = listOf(webQaMeta),
                    settings = AppSettingsState(),
                    db = db,
                    buildHistory = listOf(webQaRecord),
                    signingKeys = signingRepo.loadKeys(),
                    selectedProjectId = webQaMeta.id
                )
            }
            assertTrue("Workspace QA check should pass: $qaResults", qaResults.first { it.suite == "Workspace" }.passed)
            assertTrue("Build Output QA check should pass: $qaResults", qaResults.first { it.suite == "Build Output" }.passed)
            assertTrue("Localization QA check should pass: $qaResults", qaResults.first { it.suite == "Localization" }.passed)
            assertTrue("Accessibility & Policy check must allow REQUEST_INSTALL_PACKAGES: $qaResults", qaResults.first { it.suite == "Accessibility & Policy" }.passed)
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun liveCodingTabsAreScopedPerProjectWithoutCrossLanguageLeak() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(app)
        val suffix = System.currentTimeMillis()
        vm.createLiveLanguageProject(LiveCodingLanguage.NEXT_JS, "NextIso_$suffix", "com.tkofficial.nextiso")
        val nextDeadline = System.currentTimeMillis() + 25_000L
        while ((vm.uiState.value.liveProjectId == null || vm.uiState.value.openTabs.none { it.fileName.endsWith(".tsx") }) &&
            System.currentTimeMillis() < nextDeadline
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25)
        }
        val nextProj = vm.uiState.value.projects.first { it.id == vm.uiState.value.liveProjectId }

        vm.createLiveLanguageProject(LiveCodingLanguage.KOTLIN, "KtIso_$suffix", "com.tkofficial.ktiso")
        val ktDeadline = System.currentTimeMillis() + 25_000L
        while ((vm.uiState.value.liveProjectId == nextProj.id || vm.uiState.value.openTabs.none { it.fileName.endsWith(".kt") }) &&
            System.currentTimeMillis() < ktDeadline
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25)
        }
        val ktProj = vm.uiState.value.projects.first { it.id == vm.uiState.value.liveProjectId }
        try {
            val ktTabs = vm.uiState.value.openTabs
            assertTrue("All open tabs must belong strictly to Kotlin project, got: ${ktTabs.map { it.projectId to it.fileName }}", ktTabs.isNotEmpty() && ktTabs.all { it.projectId == ktProj.id })
            assertFalse("Next.js page.tsx tab must not leak into Kotlin project", ktTabs.any { it.fileName.endsWith(".tsx") })

            vm.selectLiveCodingProject(nextProj.id)
            val switchDeadline = System.currentTimeMillis() + 25_000L
            while (vm.uiState.value.liveProjectId != nextProj.id && System.currentTimeMillis() < switchDeadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(25)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val restoredNextTabs = vm.uiState.value.openTabs
            assertTrue("Switching back must restore Next.js tabs only, got: ${restoredNextTabs.map { it.projectId to it.fileName }}", restoredNextTabs.isNotEmpty() && restoredNextTabs.all { it.projectId == nextProj.id })
            assertFalse("Kotlin tabs must not leak into Next.js project", restoredNextTabs.any { it.fileName.endsWith(".kt") })
        } finally {
            File(nextProj.directoryPath).deleteRecursively()
            File(ktProj.directoryPath).deleteRecursively()
        }
    }

    @Test
    fun nestedGradleDetectorBuildDiagnosticsJavaRuntimeAndUiPreviewWorkTogether() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val scratch = createTempDirectory("tk_upgrade_v2").toFile()
        try {
            // 1. Nested archive layout (`wrapper/nested_root/app/...`) must detect Gradle + Version Catalog + deps cleanly
            val outerDir = File(scratch, "TK_Studio_Nested")
            val nestedRoot = File(outerDir, "wrapper/nested_root").apply { mkdirs() }
            File(nestedRoot, "settings.gradle.kts").writeText("include(\":app\")")
            File(nestedRoot, "gradle/wrapper").mkdirs()
            File(nestedRoot, "gradle/wrapper/gradle-wrapper.properties").writeText(
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-9.3.1-bin.zip"
            )
            File(nestedRoot, "gradle/libs.versions.toml").writeText(
                """
                [versions]
                agp = "9.1.1"
                kotlin = "2.2.10"
                [libraries]
                androidx-compose-material3 = { group = "androidx.compose.material3", name = "material3", version = "1.4.0" }
                [plugins]
                android-application = { id = "com.android.application", version.ref = "agp" }
                """.trimIndent()
            )
            File(nestedRoot, "app/src/main/java/com/nested").mkdirs()
            File(nestedRoot, "app/src/main/AndroidManifest.xml").writeText("<manifest package=\"com.tkofficial.nested\"/>")
            File(nestedRoot, "app/build.gradle.kts").writeText(
                """
                plugins { alias(libs.plugins.android.application) }
                android { namespace = "com.tkofficial.nested"; compileSdk = 36 }
                dependencies { implementation(libs.androidx.compose.material3) }
                """.trimIndent()
            )
            File(nestedRoot, "app/src/main/java/com/nested/App.kt").writeText(
                "package com.nested\nimport androidx.compose.material3.Text\nfun App() { Text(\"Hi\") }"
            )

            val analysis = TkGitProjectDetector.analyzeProjectDirectory("p_nested", "NestedStudio", outerDir)
            assertFalse("Nested Gradle project must not fall back to No Gradle Scripts", analysis.gradleDslLabel.contains("No Gradle", true))
            assertTrue("Expected version catalog to be detected recursively", analysis.hasVersionCatalog)
            assertTrue("Expected :app module to be discovered recursively", analysis.modules.any { it.gradlePath == ":app" })
            assertTrue("Expected catalog dependency to be resolved", analysis.modules.sumOf { it.declaredDependencies.size } > 0)
            assertEquals("9.3.1", analysis.gradleWrapperVersion)
            assertEquals(TkGitBuildTypeKind.KOTLIN_ANDROID, analysis.buildTypeKind)

            // 2. BuildDiagnosticsEngine distinguishes syntax/config errors (with file:line) vs sandbox CI boundary vs on-device ready
            val brokenJavaDir = File(scratch, "broken_java").apply { mkdirs() }
            File(brokenJavaDir, "MainActivity.java").writeText(
                """
                public class MainActivity {
                    public static void main(String[] args) {
                        int x = 10
                        System.out.println(x);
                    }
                }
                """.trimIndent()
            )
            val brokenMeta = ProjectMetadata(
                id = "p_broken_java",
                name = "BrokenJava",
                directoryPath = brokenJavaDir.absolutePath,
                type = ProjectType.JAVA_ANDROID,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 128L,
                fileCount = 1,
                entryFile = "MainActivity.java",
                packageId = "com.tkofficial.brokenjava"
            )
            val syntaxReport = BuildDiagnosticsEngine.inspectProject(brokenMeta)
            assertEquals(BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG, syntaxReport.boundaryKind)
            assertTrue(syntaxReport.items.any { it.location.startsWith("MainActivity.java:3") })
            assertTrue(syntaxReport.verifiedEngines.size >= 6)

            val webOkDir = File(scratch, "web_ok").apply { mkdirs() }
            File(webOkDir, "index.html").writeText("<html><body><h1>Ready</h1></body></html>")
            val webMeta = brokenMeta.copy(
                id = "p_web_ok",
                name = "WebReady",
                directoryPath = webOkDir.absolutePath,
                type = ProjectType.WEB_TO_APK,
                entryFile = "index.html"
            )
            val readyReport = BuildDiagnosticsEngine.inspectProject(webMeta)
            assertEquals(BuildBoundaryKind.ON_DEVICE_READY, readyReport.boundaryKind)

            val ciMeta = brokenMeta.copy(
                id = "p_ci_req",
                name = "NestedStudio",
                directoryPath = outerDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                entryFile = "app/src/main/java/com/nested/App.kt"
            )
            val ciReport = BuildDiagnosticsEngine.inspectProject(ciMeta, tkGitAnalysis = analysis)
            assertEquals(BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED, ciReport.boundaryKind)

            // 3. MultiLanguageLiveRuntime executes structured Java (if/else, for, while, helper method, ++, +=, StringBuilder, Math)
            val javaCode = """
                package com.tkofficial.javaplus;
                public class EngineDemo {
                    static int triple(int n) {
                        return n * 3;
                    }
                    public static void main(String[] args) {
                        int sum = 0;
                        for (int i = 1; i <= 3; i++) {
                            if (i == 2) {
                                sum += triple(i);
                            } else {
                                sum += i;
                            }
                        }
                        int k = 0;
                        while (k < 2) {
                            k++;
                        }
                        StringBuilder sb = new StringBuilder();
                        sb.append("sum=").append(sum).append(",max=").append(Math.max(sum, k));
                        System.out.println(sb.toString());
                    }
                }
            """.trimIndent()
            val javaRes = MultiLanguageLiveRuntime.executeJava(javaCode, appName = "EngineDemo")
            assertTrue("Expected structured Java execution success: ${javaRes.diagnostics}", javaRes.success)
            assertTrue("Expected sum=10,max=10 in ${javaRes.outputLines}", javaRes.outputLines.any { it.contains("sum=10,max=10") })

            // 4. KotlinUiAstCompilerEngine extracts interactive Java Android widgets accurately
            val javaUiDir = File(scratch, "java_ui_widgets").apply { mkdirs() }
            File(javaUiDir, "app/src/main/java/com/jui").mkdirs()
            File(javaUiDir, "app/src/main/java/com/jui/MainActivity.java").writeText(
                """
                package com.jui;
                import android.widget.TextView;
                import android.widget.EditText;
                import android.widget.Button;
                import android.widget.Switch;
                import android.widget.Toast;
                public class MainActivity {
                    void setup() {
                        TextView titleView = new TextView(this);
                        titleView.setText("Device Scanner");
                        EditText hostInput = new EditText(this);
                        hostInput.setHint("Enter host address");
                        Switch autoSwitch = new Switch(this);
                        autoSwitch.setText("Auto Sync");
                        Button scanBtn = new Button(this);
                        scanBtn.setText("Run Scan");
                        scanBtn.setOnClickListener(v -> Toast.makeText(this, "Scan triggered", 0).show());
                    }
                }
                """.trimIndent()
            )
            val javaUiMeta = ProjectMetadata(
                id = "p_jui",
                name = "JavaUi",
                directoryPath = javaUiDir.absolutePath,
                type = ProjectType.JAVA_ANDROID,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 512L,
                fileCount = 1,
                entryFile = "app/src/main/java/com/jui/MainActivity.java",
                packageId = "com.jui"
            )
            val javaUiPlan = KotlinUiAstCompilerEngine.compileProject(
                javaUiDir,
                javaUiMeta,
                BuildConfigSpec(appName = "JavaUi", packageId = "com.jui")
            )
            assertTrue("Expected Java heading node", javaUiPlan.nodes.any { it.kind == "heading" && it.text.contains("Device Scanner") })
            assertTrue("Expected Java input node", javaUiPlan.nodes.any { it.kind == "input" && it.text.contains("Enter host address") })
            assertTrue("Expected Java switch node", javaUiPlan.nodes.any { it.kind == "switch" && it.text.contains("Auto Sync") })
            assertTrue("Expected Java button node", javaUiPlan.nodes.any { it.kind == "button" && it.text.contains("Run Scan") })

            // 5. WorkflowBuilderEngine generates .apk + .aab + .dex.zip steps & TkGitStorageManager exports valid clean source/dex ZIPs
            val ciYaml = WorkflowBuilderEngine.generateYaml(WorkflowBuilderEngine.WorkflowTemplate.ANDROID_GRADLE)
            assertTrue(ciYaml.contains("assembleDebug bundleDebug"))
            assertTrue(ciYaml.contains("tk-debug-dex-bundle.zip"))
            assertTrue(ciYaml.contains("app-debug-aab"))

            val storage = TkGitStorageManager(ctx).also { it.ensureHierarchyInitialized() }
            File(nestedRoot, "build").mkdirs()
            File(nestedRoot, "build/ignored.tmp").writeText("skip")
            val srcZip = storage.exportCleanSourceZip(ciMeta).getOrThrow()
            assertTrue(srcZip.exists() && srcZip.length() > 0L)
            ZipFile(srcZip).use { zf ->
                val entries = zf.entries().asSequence().map { it.name }.toList()
                assertTrue(entries.any { it.endsWith("App.kt") })
                assertFalse("Clean source ZIP must exclude build/ directory", entries.any { it.contains("/build/") || it.startsWith("build/") })
            }

            // Export .dex + manifest bundle ZIP from a real generated APK
            val signingRepo = SigningRepository(ctx)
            val apkRepo = ApkToolRepository(ctx)
            val buildEngine = TkGitBuildEngine(
                context = ctx,
                storage = storage,
                toolchainEngine = TkGitToolchainAndDependencyEngine(ctx, storage),
                keystoreVerifier = TkGitKeystoreAndVerifierEngine(ctx, storage, signingRepo, apkRepo),
                errorRepairEngine = TkGitErrorAndRepairEngine(storage),
                signingRepo = signingRepo
            )
            val builtRes = runBlocking {
                buildEngine.executeBuild(
                    project = webMeta,
                    config = TkGitBuildConfig(mode = TkGitBuildMode.AUTOMATIC, variant = TkGitVariant.DEBUG),
                    selectedKeystore = null,
                    keystorePassword = ""
                ) { _, _, _, _, _ -> }
            }
            assertTrue(builtRes.success)
            val dexZip = storage.exportDexInspectBundleZip(File(builtRes.outputApkPath!!), webMeta.id, builtRes.apkVerification).getOrThrow()
            assertTrue(dexZip.exists() && dexZip.length() > 0L)
            ZipFile(dexZip).use { zf ->
                assertNotNull(zf.getEntry("classes.dex"))
                assertNotNull(zf.getEntry("AndroidManifest.xml"))
                assertNotNull(zf.getEntry("DEX_VERIFY_REPORT.txt"))
            }

            // 6. All 5 languages remain 100% translated (0 blank entries) and translate new diagnostic strings
            val audit = LocalizationEngine.auditCompleteness()
            assertTrue(audit.values.all { it.missingOrBlankKeys.isEmpty() && it.coveragePercent == 100 })
            assertTrue(LocalizationEngine.translateUi("Build Diagnostics & Capability Indicator", "bn") != "Build Diagnostics & Capability Indicator")
            assertTrue(LocalizationEngine.translateUi("Export Clean Source ZIP", "ar") != "Export Clean Source ZIP")
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun kotlinStarterQuickBuildLabelsAndTkGitScaffolderWorkEndToEnd() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ProjectWorkspaceRepository(ctx)
        val created = runBlocking { repo.createProject("TK Android Kotlin", ProjectType.ANDROID_KOTLIN) }
        try {
            assertEquals("com.tkofficial.tkandroidkotlin", created.packageId)
            val projDir = File(created.directoryPath)

            // 1. UI-AST extracts distinct Quick Note input & Live Notifications switch without duplicating Quick Note
            val ast = KotlinUiAstCompilerEngine.compileProject(
                projDir,
                created,
                BuildConfigSpec(appName = created.name, packageId = created.packageId)
            )
            assertTrue(ast.nodes.any { it.kind == "input" && it.text == "Quick Note" })
            assertTrue(
                "Expected distinct Live Notifications switch, got: ${ast.nodes.filter { it.kind == "switch" }}",
                ast.nodes.any { it.kind == "switch" && it.text == "Live Notifications" }
            )
            assertFalse(ast.nodes.any { it.kind == "switch" && it.text == "Quick Note" })

            // 2. Kotlin starter must NOT pretend on-device bytecode compile works: BuildPipeline, TK Git Audit, and Diagnostics must fail/block honestly
            val toolchain = runBlocking { ToolchainRepository(ctx).inspectToolchain() }
            val pipeline = BuildPipelineEngine(ctx)
            val signingRepo = SigningRepository(ctx)
            val quickBuild = runBlocking {
                pipeline.executeBuildWithConfig(
                    project = created,
                    mode = BuildMode.AUTO,
                    profile = BuildProfile.DEBUG,
                    config = BuildConfigSpec(appName = created.name, packageId = created.packageId),
                    toolchainItems = toolchain,
                    signingKey = null,
                    signingPassword = "",
                    signingRepo = signingRepo,
                    onStageUpdate = { _, _, _ -> },
                    onStepUpdate = {}
                )
            }
            assertFalse("Kotlin starter must not produce fake APK without host compiler", quickBuild.success)
            assertEquals("ERR_GRADLE_CI_REQUIRED", quickBuild.errorCode)
            assertEquals(null, quickBuild.outputPath)

            val storage = TkGitStorageManager(ctx).also { it.ensureHierarchyInitialized() }
            val preAnalysis = TkGitProjectDetector.analyzeProjectDirectory(created.id, created.name, projDir)
            assertTrue(preAnalysis.requiresUpstreamGradleDaemon)
            val preAudit = TkGitToolchainAndDependencyEngine(ctx, storage).auditProjectToolchainAndDependencies(preAnalysis)
            assertNotEquals(TkGitOfflineReadiness.READY_FOR_OFFLINE_BUILD, preAudit.readiness)
            val preDiag = BuildDiagnosticsEngine.inspectProject(created, toolchain, tkGitAnalysis = preAnalysis)
            assertEquals(BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED, preDiag.boundaryKind)

            // 3. New Kotlin project ALREADY includes complete Gradle, res/, wrapper, tests & CI workflow
            val missingOnNew = TkGitBuildScaffolderEngine.inspectMissingBuildFiles(projDir, created.type)
            assertTrue("New Kotlin project should have 0 missing build files, got: $missingOnNew", missingOnNew.isEmpty())
            assertTrue(File(projDir, "app/build.gradle.kts").exists())
            assertTrue(File(projDir, "gradle/libs.versions.toml").exists())
            assertTrue(File(projDir, ".github/workflows/tk_android_ci.yml").exists())
            assertTrue(File(projDir, "app/src/main/java/com/tkofficial/tkandroidkotlin/MainActivity.kt").exists())

            // Verify TkGitBuildScaffolderEngine still repairs legacy bare projects missing Gradle/CI files
            val legacyDir = File(ctx.cacheDir, "legacy_kt_repair_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                File(legacyDir, "app/src/main/java").mkdirs()
                File(legacyDir, "app/src/main/java/MainActivity.kt").writeText("package com.legacy.app\nclass MainActivity")
                val missingBefore = TkGitBuildScaffolderEngine.inspectMissingBuildFiles(legacyDir, ProjectType.ANDROID_KOTLIN)
                assertTrue(missingBefore.contains("app/build.gradle.kts"))
                assertTrue(missingBefore.contains("gradle/libs.versions.toml"))
                assertTrue(missingBefore.contains(".github/workflows/tk_android_ci.yml"))
                val legacyMeta = created.copy(directoryPath = legacyDir.absolutePath, packageId = "com.legacy.app")
                val scaffoldRes = TkGitBuildScaffolderEngine.scaffoldProjectBuildFiles(legacyDir, legacyMeta)
                assertTrue("Expected created build files: $scaffoldRes", scaffoldRes.createdFiles.contains("app/build.gradle.kts"))
                assertTrue(TkGitBuildScaffolderEngine.inspectMissingBuildFiles(legacyDir, ProjectType.ANDROID_KOTLIN).isEmpty())
            } finally {
                legacyDir.deleteRecursively()
            }

            val postAnalysis = TkGitProjectDetector.analyzeProjectDirectory(created.id, created.name, projDir)
            assertEquals("Kotlin DSL (.kts)", postAnalysis.gradleDslLabel)
            assertTrue(postAnalysis.hasVersionCatalog)
            assertEquals("8.7.3", postAnalysis.agpVersion)
            assertEquals("2.0.21", postAnalysis.kotlinPluginVersion)
            assertEquals("8.9", postAnalysis.gradleWrapperVersion)
            assertTrue(postAnalysis.modules.any { it.gradlePath == ":app" && it.declaredDependencies.isNotEmpty() })

            val postDiag = BuildDiagnosticsEngine.inspectProject(created, toolchain, tkGitAnalysis = postAnalysis)
            val ciItem = postDiag.items.firstOrNull { it.boundary == BuildBoundaryKind.ANDROID_SANDBOX_CI_REQUIRED }
            assertNotNull(ciItem)
            assertFalse("Diagnostics must not display .kt path under frameworks: ${ciItem?.reason}", ciItem?.reason?.contains("MainActivity.kt") == true)
        } finally {
            File(created.directoryPath).deleteRecursively()
        }
    }
}

