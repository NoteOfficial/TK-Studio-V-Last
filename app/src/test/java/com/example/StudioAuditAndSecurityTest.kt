package com.example

import com.example.data.ApkToolRepository
import com.example.data.GitHubRepository
import com.example.data.MultiLanguageLiveRuntime
import com.example.data.ProjectTemplateScaffolder
import com.example.data.WebAndScriptTemplateScaffolder
import com.example.data.WorkspaceSecurityCore
import com.example.data.tkgit.TkGitBuildScaffolderEngine
import com.example.model.ProjectCreationOptions
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudioAuditAndSecurityTest {

    @Test
    fun gitHubCollectPushableFilesExcludesSecretsAndKeystores() {
        val root = Files.createTempDirectory("tk_secret_filter").toFile()
        try {
            File(root, ".env").writeText("API_KEY=secret")
            File(root, ".env.local").writeText("TOKEN=abc")
            File(root, ".env.example").writeText("API_KEY=")
            File(root, "release.jks").writeText("keystore")
            File(root, "app.keystore").writeText("keystore")
            File(root, "cert.pem").writeText("pem")
            File(root, "private.key").writeText("key")
            File(root, "bundle.p12").writeText("p12")
            File(root, "bundle.pfx").writeText("pfx")
            File(root, "debug.keystore.base64").writeText("b64")
            File(root, "local.properties").writeText("sdk.dir=/opt")
            File(root, "build.gradle.kts").writeText("// gradle")
            File(root, "src").mkdirs()
            File(root, "src/Main.kt").writeText("class Main")

            val pushed = GitHubRepository().collectPushableFiles(root)
                .map { it.relativeTo(root).path.replace('\\', '/') }
                .toSet()

            assertFalse(pushed.contains(".env"))
            assertFalse(pushed.contains(".env.local"))
            assertFalse(pushed.contains("release.jks"))
            assertFalse(pushed.contains("app.keystore"))
            assertFalse(pushed.contains("cert.pem"))
            assertFalse(pushed.contains("private.key"))
            assertFalse(pushed.contains("bundle.p12"))
            assertFalse(pushed.contains("bundle.pfx"))
            assertFalse(pushed.contains("debug.keystore.base64"))
            assertFalse(pushed.contains("local.properties"))

            assertTrue(pushed.contains(".env.example"))
            assertTrue(pushed.contains("build.gradle.kts"))
            assertTrue(pushed.contains("src/Main.kt"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun scaffolderEmitsCleanManifestSdkAndWebCiYaml() {
        val androidDir = Files.createTempDirectory("tk_scaffold_android").toFile()
        val webDir = Files.createTempDirectory("tk_scaffold_web").toFile()
        try {
            val androidMeta = ProjectMetadata(
                id = "a1",
                name = "My Cool App",
                directoryPath = androidDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 0L,
                fileCount = 0,
                entryFile = "app/src/main/java/com/example/coolapp/MainActivity.kt",
                packageId = "com.example.coolapp"
            )
            TkGitBuildScaffolderEngine.scaffoldProjectBuildFiles(androidDir, androidMeta, overwriteExisting = true)

            val manifest = File(androidDir, "app/src/main/AndroidManifest.xml").readText()
            assertFalse("Manifest must omit deprecated package= attribute", manifest.contains("package="))
            assertTrue(manifest.contains("android:allowBackup=\"false\""))

            val appGradle = File(androidDir, "app/build.gradle.kts").readText()
            assertTrue(appGradle.contains("compileSdk = 35"))
            assertTrue(appGradle.contains("targetSdk = 35"))

            val androidCi = File(androidDir, ".github/workflows/tk_android_ci.yml").readText()
            assertTrue(androidCi.contains("permissions:\n  contents: read"))
            assertTrue(androidCi.contains("gradle-wrapper.jar"))
            assertFalse("Artifact name must not contain spaces", androidCi.contains("name: My Cool App"))

            val webMeta = ProjectMetadata(
                id = "w1",
                name = "TK Studio Web",
                directoryPath = webDir.absolutePath,
                type = ProjectType.WEB_APP,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 0L,
                fileCount = 0,
                entryFile = "index.html",
                packageId = "com.example.tkweb"
            )
            TkGitBuildScaffolderEngine.scaffoldProjectBuildFiles(webDir, webMeta, overwriteExisting = true)
            val webCi = File(webDir, ".github/workflows/tk_android_ci.yml").readText()
            assertFalse("Web CI must not invoke Gradle assembleDebug", webCi.contains("assembleDebug"))
            assertTrue(webCi.contains("permissions:\n  contents: read"))
            assertTrue(webCi.contains("Validate JSON"))
        } finally {
            androidDir.deleteRecursively()
            webDir.deleteRecursively()
        }
    }

    @Test
    fun webAndPythonScaffolderEscapesSpecialTitlesAndSetsCiPermissions() {
        val trickyTitle = "Joe's \"App\"\\v1\nInjected"
        val files = mutableMapOf<String, String>()
        val writer: (String, String, Boolean) -> Unit = { path, content, _ -> files[path] = content }
        val opts = ProjectCreationOptions(includeCiWorkflow = true)

        WebAndScriptTemplateScaffolder.scaffoldNextJsProject(trickyTitle, "com.example.next", opts, writer)
        val layoutTsx = files["src/app/layout.tsx"].orEmpty()
        assertTrue(layoutTsx.contains("title: 'Joe\\'s \"App\"\\\\v1\\nInjected'"))
        val nextCi = files[".github/workflows/tk_next_ci.yml"].orEmpty()
        assertTrue(nextCi.contains("permissions:\n  contents: read"))

        files.clear()
        WebAndScriptTemplateScaffolder.scaffoldPythonProject(trickyTitle, opts, writer)
        val mainPy = files["main.py"].orEmpty()
        assertTrue(mainPy.contains("""print(greet("Joe's \"App\"\\v1\nInjected"))"""))
        assertTrue(mainPy.contains("""render_summary("Joe's \"App\"\\v1\nInjected", items)"""))

        files.clear()
        WebAndScriptTemplateScaffolder.scaffoldWebToApkProject(trickyTitle, "com.example.web", opts, writer)
        val webCi = files[".github/workflows/web_check.yml"].orEmpty()
        assertTrue(webCi.contains("permissions:\n  contents: read"))
    }

    @Test
    fun apkExtractRejectsTraversalAndBackslashEntries() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        val repo = ApkToolRepository(ctx)
        val maliciousApk = Files.createTempFile("tk_bad_apk", ".apk").toFile()
        try {
            ZipOutputStream(FileOutputStream(maliciousApk)).use { zos ->
                zos.putNextEntry(ZipEntry("../evil.txt"))
                zos.write("boom".toByteArray())
                zos.closeEntry()
            }
            val result = repo.extractApkToFolder(maliciousApk)
            assertTrue("Expected extraction failure for traversal entry", result.isFailure)

            assertFalse(WorkspaceSecurityCore.isSafeZipPath("../evil.txt"))
            assertFalse(WorkspaceSecurityCore.isSafeZipPath("C:\\Windows\\evil.txt"))
            assertFalse(WorkspaceSecurityCore.isSafeZipPath("a\u0000b.txt"))
            assertTrue(WorkspaceSecurityCore.isSafeZipPath("assets/index.html"))
        } finally {
            maliciousApk.delete()
        }
    }

    @Test
    fun projectTemplateScaffolderCreatesCompleteNativeProjects() {
        val opts = ProjectCreationOptions(
            minSdk = 24,
            targetSdk = 35,
            includeCiWorkflow = true
        )
        listOf(ProjectType.JAVA_ANDROID, ProjectType.ANDROID_KOTLIN).forEach { type ->
            val dir = Files.createTempDirectory("tk_tpl_$type").toFile()
            try {
                val res = ProjectTemplateScaffolder.scaffoldProject(
                    dir = dir,
                    title = "AuditSample",
                    type = type,
                    packageId = "com.example.auditsample",
                    options = opts
                )
                assertTrue("Entry file should exist for $type", File(dir, res.entryFile).exists())
                assertTrue("settings.gradle.kts missing for $type", File(dir, "settings.gradle.kts").exists())
                assertTrue("build.gradle.kts missing for $type", File(dir, "build.gradle.kts").exists())
                assertTrue("app/build.gradle.kts missing for $type", File(dir, "app/build.gradle.kts").exists())
                assertTrue("gradle/libs.versions.toml missing for $type", File(dir, "gradle/libs.versions.toml").exists())
                assertTrue("app/src/main/AndroidManifest.xml missing for $type", File(dir, "app/src/main/AndroidManifest.xml").exists())
                assertTrue("app/src/main/res/values/strings.xml missing for $type", File(dir, "app/src/main/res/values/strings.xml").exists())
                assertTrue(".github/workflows/tk_android_ci.yml missing for $type", File(dir, ".github/workflows/tk_android_ci.yml").exists())

                val ciYaml = File(dir, ".github/workflows/tk_android_ci.yml").readText()
                assertTrue(ciYaml.contains("gradle-wrapper.jar"))
                assertTrue(ciYaml.contains("permissions:\n  contents: read"))
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun previewRuntimeAvoidsUnsafeErrorInnerHtml() {
        val dir = Files.createTempDirectory("tk_next_runtime").toFile()
        try {
            ProjectTemplateScaffolder.scaffoldProject(
                dir = dir,
                title = "DemoNext",
                type = ProjectType.NEXT_JS,
                packageId = "com.example.demonext",
                options = ProjectCreationOptions()
            )
            val result = MultiLanguageLiveRuntime.compileNextJsToHtmlBundle(
                projectDir = dir,
                appTitle = "DemoNext"
            )
            val rendered = result.generatedHtml.orEmpty()
            assertTrue("Expected compiled Next.js HTML preview", rendered.isNotBlank())
            assertFalse(rendered.contains("innerHTML = '<div class=\"tk-next-card\"><h3>Async Render Error</h3>"))
            assertFalse(rendered.contains("innerHTML = '<div class=\"tk-next-card\" style=\"border-color:#ef4444\">"))
            assertTrue(rendered.contains("errPre.textContent = String(err);"))
            assertTrue(rendered.contains("errPre.textContent = String(err.stack || err.message || err);"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
