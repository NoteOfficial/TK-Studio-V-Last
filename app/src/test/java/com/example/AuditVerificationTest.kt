package com.example

import com.example.data.ApkToolRepository
import com.example.data.BackupRestoreCore
import com.example.data.GitHubRepository
import com.example.data.NativeCompatibilityAnalyzer
import com.example.data.SecretScannerCore
import com.example.data.WebToApkWrapperEngine
import com.example.data.WorkflowBuilderEngine
import com.example.data.WorkspaceSecurityCore
import com.example.model.BuildConfigSpec
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.ui.screens.LivePreviewSecurityCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

class AuditVerificationTest {

    @Test
    fun workspaceSecurityCoreBlocksZipSlipEmptyAndSelfDescendant() {
        val root = createTempDirectory("tk_ws_sec").toFile()
        val outside = createTempDirectory("tk_ws_out").toFile()
        try {
            // 1. Block traversal entry during ZIP extraction
            val slipZip = ByteArrayOutputStream().use { baos ->
                ZipOutputStream(baos).use { zos ->
                    zos.putNextEntry(ZipEntry("../evil.txt"))
                    zos.write("bad".toByteArray())
                    zos.closeEntry()
                }
                baos.toByteArray()
            }
            try {
                WorkspaceSecurityCore.extractZipSafely(ByteArrayInputStream(slipZip), root, zipSlipGuard = true)
                fail("Expected SecurityException on ZIP Slip entry")
            } catch (_: SecurityException) {
                // Expected
            }
            assertFalse(File(outside.parentFile, "evil.txt").exists())

            // 2. Reject empty 0-file ZIP
            val emptyZip = ByteArrayOutputStream().use { baos ->
                ZipOutputStream(baos).use { zos ->
                    zos.putNextEntry(ZipEntry("empty_dir/"))
                    zos.closeEntry()
                }
                baos.toByteArray()
            }
            try {
                WorkspaceSecurityCore.extractZipSafely(ByteArrayInputStream(emptyZip), root, zipSlipGuard = true)
                fail("Expected IllegalStateException on 0-file archive")
            } catch (_: IllegalStateException) {
                // Expected
            }

            // 3. Confined child resolution rejects traversal and path separators
            val safeFile = WorkspaceSecurityCore.resolveConfinedChild(root, "src", "app.js")
            assertTrue(safeFile.canonicalPath.startsWith(root.canonicalPath + File.separator))
            try {
                WorkspaceSecurityCore.resolveConfinedChild(root, "", "../escape.js")
                fail("Expected SecurityException on rename/create traversal")
            } catch (_: SecurityException) {
                // Expected
            }

            // 4. Rename rejects collision & traversal; allows valid single-segment rename
            val sub = File(root, "sub").apply { mkdirs() }
            val a = File(sub, "alpha.txt").apply { writeText("alpha") }
            val b = File(sub, "beta.txt").apply { writeText("beta") }
            assertFalse(WorkspaceSecurityCore.renameNodeSafely(root, a.absolutePath, "../escaped.txt"))
            assertFalse(WorkspaceSecurityCore.renameNodeSafely(root, a.absolutePath, "beta.txt"))
            assertTrue(WorkspaceSecurityCore.renameNodeSafely(root, a.absolutePath, "gamma.txt"))
            assertTrue(File(sub, "gamma.txt").exists())

            // 5. Copy/Move blocks self-descendant copy & external files remain intact
            val subChild = File(sub, "nested").apply { mkdirs() }
            File(subChild, "file.txt").writeText("hi")
            assertFalse(WorkspaceSecurityCore.copyOrMoveNodeSafely(root, sub.absolutePath, "sub/nested", move = false))
            val outVictim = File(outside, "victim.txt").apply { writeText("keep") }
            WorkspaceSecurityCore.deleteNodesSafely(root, listOf(outVictim.absolutePath))
            assertTrue(outVictim.exists())
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun backupRestoreCoreUsesStagedAtomicSwapAndPreservesExistingOnFailure() {
        val sandbox = createTempDirectory("tk_bkp_stage").toFile()
        val projectRoot = File(sandbox, "project").apply { mkdirs() }
        val stagingRoot = File(sandbox, "staging").apply { mkdirs() }
        try {
            val originalFile = File(projectRoot, "index.html").apply { writeText("<h1>Original</h1>") }
            val gitFolder = File(projectRoot, ".tkstudio_git").apply { mkdirs() }
            val gitMeta = File(gitFolder, "head.json").apply { writeText("{\"ok\":true}") }

            // Traversal archive must fail in Phase 1 before touching originalFile
            val badBackup = ByteArrayOutputStream().use { baos ->
                ZipOutputStream(baos).use { zos ->
                    zos.putNextEntry(ZipEntry("index.html"))
                    zos.write("<h1>Corrupt</h1>".toByteArray())
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("../../outside.txt"))
                    zos.write("escape".toByteArray())
                    zos.closeEntry()
                }
                baos.toByteArray()
            }
            try {
                BackupRestoreCore.restoreProjectFromArchiveBytes(badBackup, projectRoot, stagingRoot)
                fail("Expected SecurityException on unsafe backup path")
            } catch (_: SecurityException) {
                // Expected
            }
            assertEquals("<h1>Original</h1>", originalFile.readText())
            assertTrue(gitMeta.exists())

            // Empty archive must fail cleanly without deleting originalFile
            val emptyArchive = ByteArrayOutputStream().use { baos ->
                ZipOutputStream(baos).close()
                baos.toByteArray()
            }
            try {
                BackupRestoreCore.restoreProjectFromArchiveBytes(emptyArchive, projectRoot, stagingRoot)
                fail("Expected IllegalStateException on 0-file backup")
            } catch (_: IllegalStateException) {
                // Expected
            }
            assertEquals("<h1>Original</h1>", originalFile.readText())

            // Valid archive succeeds and preserves .tkstudio_git
            val validArchive = ByteArrayOutputStream().use { baos ->
                ZipOutputStream(baos).use { zos ->
                    zos.putNextEntry(ZipEntry("index.html"))
                    zos.write("<h1>Restored</h1>".toByteArray())
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("app.js"))
                    zos.write("console.log(1);".toByteArray())
                    zos.closeEntry()
                }
                baos.toByteArray()
            }
            val count = BackupRestoreCore.restoreProjectFromArchiveBytes(validArchive, projectRoot, stagingRoot)
            assertEquals(2, count)
            assertEquals("<h1>Restored</h1>", originalFile.readText())
            assertTrue(File(projectRoot, "app.js").exists())
            assertTrue(gitMeta.exists())
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun apkZipAlignmentVerifierDistinguishesAlignedAndUnalignedStoredEntries() {
        val dir = createTempDirectory("tk_zipalign").toFile()
        try {
            val payload = "NATIVE_SO_BYTES".toByteArray(StandardCharsets.UTF_8)
            val crc = CRC32().apply { update(payload) }.value

            // Unaligned STORED entry ("a.bin" -> header 30 + 5 = 35 bytes, offset 35 % 4 == 3)
            val unalignedApk = File(dir, "unaligned.apk")
            ZipOutputStream(FileOutputStream(unalignedApk)).use { zos ->
                val stored = ZipEntry("a.bin").apply {
                    method = ZipEntry.STORED
                    size = payload.size.toLong()
                    compressedSize = payload.size.toLong()
                    this.crc = crc
                }
                zos.putNextEntry(stored)
                zos.write(payload)
                zos.closeEntry()
            }
            val unalignedMap = ApkToolRepository.inspectZipArchiveAlignment(unalignedApk)
            assertEquals(false, unalignedMap["a.bin"])

            // Aligned STORED entry ("b.bin" -> header 30 + 5 = 35, +1 extra byte => 36 bytes, offset 36 % 4 == 0)
            // Plus a DEFLATED entry which is always considered zipalign-safe (true)
            val alignedApk = File(dir, "aligned.apk")
            ZipOutputStream(FileOutputStream(alignedApk)).use { zos ->
                val stored = ZipEntry("b.bin").apply {
                    method = ZipEntry.STORED
                    size = payload.size.toLong()
                    compressedSize = payload.size.toLong()
                    this.crc = crc
                    extra = byteArrayOf(0x00)
                }
                zos.putNextEntry(stored)
                zos.write(payload)
                zos.closeEntry()

                val deflated = ZipEntry("classes.dex").apply {
                    method = ZipEntry.DEFLATED
                }
                zos.putNextEntry(deflated)
                zos.write("dex-bytes".toByteArray())
                zos.closeEntry()
            }
            val alignedMap = ApkToolRepository.inspectZipArchiveAlignment(alignedApk)
            assertEquals(true, alignedMap["b.bin"])
            assertEquals(true, alignedMap["classes.dex"])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun livePreviewSecurityCoreEnforcesHttpsOriginAndPathConfinement() {
        val root = createTempDirectory("tk_preview_sec").toFile()
        val outside = createTempDirectory("tk_preview_out").toFile()
        try {
            val www = File(root, "www").apply { mkdirs() }
            val css = File(www, "style.css").apply { writeText("body { color: #fff; }") }
            val secret = File(outside, "secret.txt").apply { writeText("TOP_SECRET") }

            assertEquals("text/css", LivePreviewSecurityCore.resolveMimeType("style.css"))
            assertEquals("text/javascript", LivePreviewSecurityCore.resolveMimeType("bundle.mjs"))
            assertEquals("image/svg+xml", LivePreviewSecurityCore.resolveMimeType("logo.svg"))
            assertEquals("application/wasm", LivePreviewSecurityCore.resolveMimeType("engine.wasm"))

            // Navigation confinement rules
            assertFalse(LivePreviewSecurityCore.isAllowedNavigationUrl("file:///etc/passwd", safeMode = false))
            assertFalse(LivePreviewSecurityCore.isAllowedNavigationUrl("content://com.android/secret", safeMode = false))
            assertFalse(LivePreviewSecurityCore.isAllowedNavigationUrl("javascript:alert(1)", safeMode = false))
            assertFalse(LivePreviewSecurityCore.isAllowedNavigationUrl("https://evil.example.com", safeMode = true))
            assertTrue(LivePreviewSecurityCore.isAllowedNavigationUrl("${LivePreviewSecurityCore.PREVIEW_ORIGIN}/index.html", safeMode = true))

            // File path confinement rules & Next.js out/ fallback resolution
            val nextChunk = File(root, "out/_next/static/chunks/app.js").apply {
                parentFile?.mkdirs()
                writeText("console.log('next chunk');")
            }
            val resolvedNext = LivePreviewSecurityCore.resolveConfinedPreviewFile(www, root, "/_next/static/chunks/app.js")
            assertNotNull(resolvedNext)
            assertEquals(nextChunk.canonicalPath, resolvedNext?.canonicalPath)

            val resolved = LivePreviewSecurityCore.resolveConfinedPreviewFile(www, root, "/style.css?v=123")
            assertNotNull(resolved)
            assertEquals(css.canonicalPath, resolved?.canonicalPath)
            assertNull(LivePreviewSecurityCore.resolveConfinedPreviewFile(www, root, "/../${outside.name}/${secret.name}"))
            assertNull(LivePreviewSecurityCore.resolveConfinedPreviewFile(www, root, "/..\\secret.txt"))
            assertNull(LivePreviewSecurityCore.resolveConfinedPreviewFile(www, root, "/file\u0000.txt"))
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun webToApkAndNativeAnalyzerInspectProjectsAccurately() {
        val dir = createTempDirectory("tk_wrapper_native").toFile()
        try {
            // 1. Web-to-APK inspection & hardened wrapper generation
            val webDir = File(dir, "web_app").apply { mkdirs() }
            File(webDir, "index.html").writeText(
                """<html><head><link rel="stylesheet" href="app.css"></head><body><script src="missing.js"></script><script>fetch('https://api.example.com')</script></body></html>"""
            )
            File(webDir, "app.css").writeText("body{margin:0}")
            val webProj = ProjectMetadata(
                id = "w1",
                name = "ShopWeb",
                directoryPath = webDir.absolutePath,
                type = ProjectType.WEB_TO_APK,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 100L,
                fileCount = 2,
                entryFile = "index.html",
                packageId = "com.tkofficial.shopweb"
            )
            val cfg = BuildConfigSpec(appName = "ShopWeb", packageId = "com.tkofficial.shopweb")
            val webPrev = WebToApkWrapperEngine.inspectAndGeneratePreview(webDir, webProj, cfg)
            assertTrue(webPrev.missingAssets.contains("missing.js"))
            assertTrue(webPrev.suggestedPermissions.contains("android.permission.INTERNET"))
            assertTrue(webPrev.generatedKotlin.contains("MIXED_CONTENT_NEVER_ALLOW"))
            assertTrue(webPrev.generatedKotlin.contains("handler.cancel()"))

            // 2. Native compatibility analyzer & confirmed safe manifest repair
            val nativeDir = File(dir, "native_app").apply { mkdirs() }
            val manifestDir = File(nativeDir, "app/src/main").apply { mkdirs() }
            val manifest = File(manifestDir, "AndroidManifest.xml").apply {
                writeText(
                    """
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <application android:usesCleartextTraffic="true">
                            <activity android:name=".MainActivity">
                                <intent-filter><action android:name="android.intent.action.MAIN"/></intent-filter>
                            </activity>
                        </application>
                    </manifest>
                    """.trimIndent()
                )
            }
            File(nativeDir, "app/build.gradle.kts").apply {
                parentFile?.mkdirs()
                writeText("""plugins { id("com.android.application") }""")
            }
            val nativeProj = ProjectMetadata(
                id = "n1",
                name = "NativeDemo",
                directoryPath = nativeDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 100L,
                fileCount = 2,
                entryFile = "app/src/main/AndroidManifest.xml",
                packageId = "com.tkofficial.nativedemo"
            )
            val report = NativeCompatibilityAnalyzer.analyze(nativeDir, nativeProj, emptyList())
            assertTrue(report.issues.any { it.severity == "BLOCKING" })
            assertTrue(report.canSafeRepairManifest)

            val (backup, fixes) = NativeCompatibilityAnalyzer.applyConfirmedSafeManifestRepair(nativeDir).getOrThrow()
            assertTrue(backup.exists())
            assertTrue(fixes >= 1)
            val repairedText = manifest.readText()
            assertTrue(repairedText.contains("""android:usesCleartextTraffic="false""""))
            assertTrue(repairedText.contains("""android:exported="true""""))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun repositoryAndroidCiWorkflowPassesSecurityAuditAndHasNoLeaks() {
        var cursor: File? = File(".").canonicalFile
        var workflowFile: File? = null
        while (cursor != null) {
            val candidate = File(cursor, ".github/workflows/android-ci.yml")
            if (candidate.exists()) {
                workflowFile = candidate
                break
            }
            cursor = cursor.parentFile
        }
        assertNotNull("Expected .github/workflows/android-ci.yml in repository", workflowFile)
        val yaml = workflowFile!!.readText()
        val audit = WorkflowBuilderEngine.auditWorkflow(yaml)
        assertTrue("Workflow audit failed: ${audit.issues}", audit.isValid)
        assertTrue(audit.permissionsChecked)
        assertTrue(audit.pinnedActionsChecked)
        assertFalse(audit.hasPullRequestSecretRisk)
        assertTrue(WorkflowBuilderEngine.validateYaml(yaml).isEmpty())

        val secretFindings = SecretScannerCore.scanFileLines(
            projectName = "TK Studio",
            filePath = workflowFile.absolutePath,
            fileName = workflowFile.name,
            lines = yaml.lines()
        )
        assertTrue("Expected zero secret/CI issues in android-ci.yml", secretFindings.isEmpty())
    }

    @Test
    fun githubResolvePushRootPreservesCiWorkflowAndGradleRoot() {
        val tempDir = createTempDirectory("tk_pushroot").toFile()
        try {
            // Archive/Wrapper-main containing BOTH .github/workflows/android-ci.yml AND app/build.gradle.kts
            val extractRoot = File(tempDir, "unzipped").apply { mkdirs() }
            val repoRoot = File(extractRoot, "Archive/Wrapper-main").apply { mkdirs() }
            File(repoRoot, ".github/workflows").mkdirs()
            File(repoRoot, ".github/workflows/android-ci.yml").writeText(
                "name: CI\non: push\njobs:\n  build:\n    runs-on: ubuntu-latest\n    steps:\n      - run: echo ok\n"
            )
            File(repoRoot, "settings.gradle.kts").writeText("rootProject.name = \"Demo\"\ninclude(\":app\")\n")
            File(repoRoot, "app").mkdirs()
            File(repoRoot, "app/build.gradle.kts").writeText("plugins { id(\"com.android.application\") }\n")

            val resolved = GitHubRepository().resolveProjectPushRoot(extractRoot)
            assertEquals(
                "resolveProjectPushRoot must return Wrapper-main preserving .github/ instead of descending into app/",
                repoRoot.canonicalPath,
                resolved.canonicalPath
            )
            assertTrue(File(resolved, ".github/workflows/android-ci.yml").exists())
            assertTrue(File(resolved, "app/build.gradle.kts").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
