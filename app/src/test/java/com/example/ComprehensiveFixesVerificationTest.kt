package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.Aapt2ResourceEngine
import com.example.data.ApkSignerEngine
import com.example.data.BuildPipelineEngine
import com.example.data.GitHubRepository
import com.example.data.MultiLanguageLiveRuntime
import com.example.data.SigningRepository
import com.example.data.ToolchainRepository
import com.example.data.UtilityToolsEngine
import com.example.data.WebToApkWrapperEngine
import com.example.data.WorkflowBuilderEngine
import com.example.data.apktool.java.BinaryXmlEditorEngine
import com.example.data.tkgit.TkGitBuildConfig
import com.example.data.tkgit.TkGitBuildEngine
import com.example.data.tkgit.TkGitBuildMode
import com.example.data.tkgit.TkGitErrorAndRepairEngine
import com.example.data.tkgit.TkGitKeystoreAndVerifierEngine
import com.example.data.tkgit.TkGitStorageManager
import com.example.data.tkgit.TkGitToolchainAndDependencyEngine
import com.example.data.tkgit.TkGitVariant
import com.example.model.BuildConfigSpec
import com.example.model.BuildMode
import com.example.model.BuildOutputFormat
import com.example.model.BuildProfile
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.model.SigningSchemeSelection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ComprehensiveFixesVerificationTest {

    private fun buildMinimalApk(target: File, rawManifest: ByteArray): File {
        val dummyDex = "dex\n035\u0000".toByteArray() + ByteArray(64)
        val dummyArsc = byteArrayOf(0x02, 0x00, 0x0C, 0x00, 0x0C, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00)
        target.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(target)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(rawManifest)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(dummyDex)
            zos.closeEntry()

            val arscEntry = ZipEntry("resources.arsc").apply {
                method = ZipEntry.STORED
                size = dummyArsc.size.toLong()
                compressedSize = dummyArsc.size.toLong()
                crc = CRC32().apply { update(dummyArsc) }.value
            }
            zos.putNextEntry(arscEntry)
            zos.write(dummyArsc)
            zos.closeEntry()
        }
        return target
    }

    private fun hasV1MetaInfSignature(apk: File): Boolean = ZipFile(apk).use { zf ->
        val entries = zf.entries().toList().map { it.name.uppercase() }
        entries.contains("META-INF/MANIFEST.MF") &&
            entries.any { it.endsWith(".SF") } &&
            entries.any { it.endsWith(".EC") || it.endsWith(".RSA") || it.endsWith(".DSA") }
    }

    @Test
    fun apkSignerSupportsV1V2V3AndSelectiveSchemes() {
        val scratch = createTempDirectory("tk_sig_v123_test").toFile()
        try {
            val manifestXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="com.tkofficial.sigtest"
                    android:versionCode="1"
                    android:versionName="1.0.0">
                    <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="36" />
                    <application android:label="SigTest">
                        <activity android:name=".MainActivity" android:exported="true" />
                    </application>
                </manifest>
            """.trimIndent()
            val rawManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(manifestXml)
            val baseApk = buildMinimalApk(File(scratch, "unsigned.apk"), rawManifest)

            val ecKp = ApkSignerEngine.generateQuickDevKeyPair("EC")
            val rsaKp = ApkSignerEngine.generateQuickDevKeyPair("RSA")

            // 1. v1 + v2 + v3 (EC)
            val v123Apk = File(scratch, "signed_v123_ec.apk")
            val res123 = ApkSignerEngine.signApk(
                inputApk = baseApk,
                outputApk = v123Apk,
                privateKey = ecKp.private,
                publicKey = ecKp.public,
                schemes = SigningSchemeSelection(v1 = true, v2 = true, v3 = true)
            ).getOrThrow()
            val probe123 = ApkSignerEngine.detectSignatureSchemes(v123Apk)
            assertTrue("v1 entries must exist", hasV1MetaInfSignature(v123Apk))
            assertTrue("v2 block must exist", probe123.hasV2)
            assertTrue("v3 block must exist", probe123.hasV3)
            assertTrue(res123.schemesApplied.any { it.contains("v3") })

            // 2. v2-only (RSA) -> no v1 META-INF, no v3 block
            val v2OnlyApk = File(scratch, "signed_v2_rsa.apk")
            ApkSignerEngine.signApk(
                inputApk = baseApk,
                outputApk = v2OnlyApk,
                privateKey = rsaKp.private,
                publicKey = rsaKp.public,
                schemes = SigningSchemeSelection(v1 = false, v2 = true, v3 = false)
            ).getOrThrow()
            val probeV2 = ApkSignerEngine.detectSignatureSchemes(v2OnlyApk)
            assertFalse("v1 entries must be omitted when v1=false", hasV1MetaInfSignature(v2OnlyApk))
            assertTrue("v2 block must exist", probeV2.hasV2)
            assertFalse("v3 block must be omitted when v3=false", probeV2.hasV3)

            // 3. v3-only (EC) -> no v1, no v2, yes v3
            val v3OnlyApk = File(scratch, "signed_v3_ec.apk")
            ApkSignerEngine.signApk(
                inputApk = baseApk,
                outputApk = v3OnlyApk,
                privateKey = ecKp.private,
                publicKey = ecKp.public,
                schemes = SigningSchemeSelection(v1 = false, v2 = false, v3 = true)
            ).getOrThrow()
            val probeV3 = ApkSignerEngine.detectSignatureSchemes(v3OnlyApk)
            assertFalse(hasV1MetaInfSignature(v3OnlyApk))
            assertFalse(probeV3.hasV2)
            assertTrue(probeV3.hasV3)

            // 4. v1-only (RSA) -> yes v1, no Sig Block 42
            val v1OnlyApk = File(scratch, "signed_v1_rsa.apk")
            ApkSignerEngine.signApk(
                inputApk = baseApk,
                outputApk = v1OnlyApk,
                privateKey = rsaKp.private,
                publicKey = rsaKp.public,
                schemes = SigningSchemeSelection(v1 = true, v2 = false, v3 = false)
            ).getOrThrow()
            val probeV1 = ApkSignerEngine.detectSignatureSchemes(v1OnlyApk)
            assertTrue(hasV1MetaInfSignature(v1OnlyApk))
            assertFalse(probeV1.hasSigningBlockMagic)
            assertFalse(probeV1.hasV2)
            assertFalse(probeV1.hasV3)
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun binaryXmlEditorPreventsCrashPatternsAndPreservesValidManifest() {
        val manifestWithHexRef = """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.tkofficial.origapp"
                android:versionCode="7"
                android:versionName="1.7.0">
                <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="35" />
                <permission android:name="com.tkofficial.origapp.DYNAMIC_PERM" />
                <uses-permission android:name="android.permission.INTERNET" />
                <application android:label="@0x7f020000" android:allowBackup="true">
                    <activity android:name=".MainActivity" android:exported="true" />
                    <provider android:name=".CustomProvider" android:authorities="com.tkofficial.origapp.provider" android:exported="false" />
                </application>
            </manifest>
        """.trimIndent()
        val raw = Aapt2ResourceEngine.compileXmlToBinaryAxml(manifestWithHexRef)

        // Passing "@0x..." as appName must NOT corrupt the reference into a literal string,
        // and leaving enableDocumentsProvider null/false must NOT inject phantom TkDocumentsProvider.
        val specPreserve = BinaryXmlEditorEngine.QuickEditSpec().apply {
            appName = "@0x7f020000"
            packageName = "com.tkofficial.clonedapp"
            originalPackageName = "com.tkofficial.origapp"
            rewriteAuthoritiesForClone = true
            enableDocumentsProvider = false
        }
        val editedRaw = BinaryXmlEditorEngine.applyQuickEdit(raw, specPreserve)
        val decoded = Aapt2ResourceEngine.decodeBinaryManifest(editedRaw)
        assertNotNull("Edited binary AXML must decode cleanly", decoded)
        assertEquals("com.tkofficial.clonedapp", decoded!!.packageName)
        assertFalse("Should not inject TkDocumentsProvider unless enabled", decoded.reconstructedXml.contains("TkDocumentsProvider"))
        assertTrue("Provider authorities must rewrite cleanly", decoded.reconstructedXml.contains("com.tkofficial.clonedapp.provider"))

        val info = BinaryXmlEditorEngine.inspectManifestQuickEdit(editedRaw)
        assertEquals("com.tkofficial.clonedapp", info.packageName)
        assertFalse(info.hasDocumentsProvider)
        assertTrue(info.providerAuthorities.contains("com.tkofficial.clonedapp.provider"))

        // Literal label replacement still works cleanly when plain text is provided
        val specLabel = BinaryXmlEditorEngine.QuickEditSpec().apply {
            appName = "Patched Title"
        }
        val labeledRaw = BinaryXmlEditorEngine.applyQuickEdit(editedRaw, specLabel)
        val labeledInfo = BinaryXmlEditorEngine.inspectManifestQuickEdit(labeledRaw)
        assertEquals("Patched Title", labeledInfo.appName)
    }

    @Test
    fun multiLineJavaSyntaxAnalyzerAvoidsFalseSemicolonsAndFlagsRealErrors() {
        val validMultiLineJava = """
            package com.tkofficial.sample;
            import java.util.*;
            public class LeafDialog {
                public String buildSummary(int count, boolean active) {
                    String status = active
                        ? "Active"
                        : "Idle";
                    String result = new StringBuilder()
                        .append(status)
                        .append(":")
                        .append(count)
                        .toString();
                    Runnable r = () ->
                        System.out.println(result);
                    r.run();
                    return
                        result;
                }
            }
        """.trimIndent()

        val validRes = MultiLanguageLiveRuntime.executeJava(validMultiLineJava)
        val falseSemicolonErrors = validRes.diagnostics.filter {
            it.severity == "ERROR" && it.message.contains("';'")
        }
        assertTrue(
            "Valid multi-line Java should have zero missing-';' errors, got: $falseSemicolonErrors",
            falseSemicolonErrors.isEmpty()
        )

        val brokenJava = """
            public class Broken {
                public static void main(String[] args) {
                    int x = 42
                    System.out.println(x);
                }
            }
        """.trimIndent()
        val brokenRes = MultiLanguageLiveRuntime.executeJava(brokenJava)
        assertTrue(
            "Missing ';' on `int x = 42` must be flagged, diagnostics=${brokenRes.diagnostics}",
            brokenRes.diagnostics.any { it.severity == "ERROR" && it.message.contains("Missing ';'") }
        )
    }

    @Test
    fun offlineDexZipBuildWebWapAndBuildPipelineWorkEndToEnd() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = TkGitStorageManager(context).also { it.ensureHierarchyInitialized() }
        val signingRepo = SigningRepository(context)
        val apkRepo = com.example.data.ApkToolRepository(context)
        val toolchainEngine = TkGitToolchainAndDependencyEngine(context, storage)
        val keystoreVerifier = TkGitKeystoreAndVerifierEngine(context, storage, signingRepo, apkRepo)
        val repairEngine = TkGitErrorAndRepairEngine(storage)
        val tkGitEngine = TkGitBuildEngine(context, storage, toolchainEngine, keystoreVerifier, repairEngine, signingRepo)
        val pipeline = BuildPipelineEngine(context)
        val toolchainItems = ToolchainRepository(context).inspectToolchain()
        val scratch = createTempDirectory("tk_offline_builds_test").toFile()

        try {
            // 1. TK Git offline DEX+ZIP build on a Gradle Kotlin Android project
            val ktDir = File(scratch, "kotlin_proj").apply { mkdirs() }
            File(ktDir, "settings.gradle.kts").writeText("include(\":app\")")
            File(ktDir, "app/src/main/java/com/tkofficial/kt").mkdirs()
            File(ktDir, "app/src/main/java/com/tkofficial/kt/MainActivity.kt").writeText(
                """
                package com.tkofficial.kt
                class MainActivity { fun render() = "Hello Offline" }
                """.trimIndent()
            )
            File(ktDir, "app/src/main/AndroidManifest.xml").writeText(
                "<manifest package=\"com.tkofficial.kt\"/>"
            )
            File(ktDir, "app/build.gradle.kts").writeText(
                """
                plugins { id("com.android.application") }
                android { namespace = "com.tkofficial.kt"; compileSdk = 36 }
                dependencies { implementation("androidx.compose.material3:material3:1.4.0") }
                """.trimIndent()
            )
            val ktMeta = ProjectMetadata(
                id = "kt_dexzip",
                name = "OfflineKt",
                directoryPath = ktDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 256L,
                fileCount = 3,
                entryFile = "app/src/main/java/com/tkofficial/kt/MainActivity.kt",
                packageId = "com.tkofficial.kt"
            )

            // 1. TK Git offline DEX_ZIP build on native Kotlin project must fail honestly without host compilers (no fake template DEX)
            val dexZipRes = tkGitEngine.executeBuild(
                project = ktMeta,
                config = TkGitBuildConfig(
                    mode = TkGitBuildMode.AUTOMATIC,
                    variant = TkGitVariant.DEBUG,
                    outputFormat = BuildOutputFormat.DEX_ZIP,
                    signingSchemes = SigningSchemeSelection(v1 = true, v2 = true, v3 = true)
                ),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }

            assertFalse("Native Kotlin DEX_ZIP build must not copy template DEX on-device", dexZipRes.success)
            assertTrue(dexZipRes.blockedByPlatformLimit)
            assertEquals(null, dexZipRes.outputDexZipPath)

            // 2. WebToApkWrapperEngine HTTPS wapUrl + customPermissions
            val webDir = File(scratch, "wap_proj").apply { mkdirs() }
            File(webDir, "index.html").writeText("<html><body>Hello Local</body></html>")
            val wapSpec = BuildConfigSpec(
                appName = "My Wap Portal",
                packageId = "com.tkofficial.wapportal",
                wapUrl = "https://portal.example.org/app",
                customPermissions = listOf("android.permission.CAMERA", "android.permission.VIBRATE")
            )
            val wapMeta = ProjectMetadata(
                id = "wap_1",
                name = "My Wap Portal",
                directoryPath = webDir.absolutePath,
                type = ProjectType.WEB_TO_APK,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 64L,
                fileCount = 1,
                entryFile = "index.html",
                packageId = "com.tkofficial.wapportal"
            )
            val webDexZipRes = tkGitEngine.executeBuild(
                project = wapMeta,
                config = TkGitBuildConfig(
                    mode = TkGitBuildMode.AUTOMATIC,
                    variant = TkGitVariant.DEBUG,
                    outputFormat = BuildOutputFormat.DEX_ZIP,
                    signingSchemes = SigningSchemeSelection(v1 = true, v2 = true, v3 = true)
                ),
                selectedKeystore = null,
                keystorePassword = ""
            ) { _, _, _, _, _ -> }
            assertTrue("Web-to-APK DEX_ZIP build should succeed offline: ${webDexZipRes.summaryMessage}", webDexZipRes.success)
            val webDexZipPath = webDexZipRes.outputDexZipPath
            assertNotNull("outputDexZipPath should be populated", webDexZipPath)
            val webDexZipNames = ZipFile(File(webDexZipPath!!)).use { zf -> zf.entries().toList().map { it.name }.toSet() }
            assertTrue(webDexZipNames.containsAll(listOf("classes.dex", "AndroidManifest.xml", "resources.arsc", "SHA256SUMS.txt")))

            val preview = WebToApkWrapperEngine.inspectAndGeneratePreview(webDir, wapMeta, wapSpec)
            assertTrue(preview.configJson.contains("https://portal.example.org/app"))
            assertTrue(preview.configJson.contains("portal.example.org"))
            assertTrue(preview.suggestedPermissions.contains("android.permission.CAMERA"))
            assertTrue(preview.suggestedPermissions.contains("android.permission.VIBRATE"))
            assertNotNull(preview.synthesizedHtmlEntry)

            val apkManifestXml = WebToApkWrapperEngine.generateApkManifestXml(wapSpec, preview.suggestedPermissions)
            assertTrue(apkManifestXml.contains("android.permission.CAMERA"))
            assertTrue(apkManifestXml.contains("android.permission.VIBRATE"))

            // 3. BuildPipelineEngine DEX_ZIP + v1/v2/v3 APK builds
            val pipelineDexZip = pipeline.executeBuildWithConfig(
                project = wapMeta,
                mode = BuildMode.AUTO,
                profile = BuildProfile.AUTO,
                config = wapSpec.copy(outputFormat = BuildOutputFormat.DEX_ZIP),
                toolchainItems = toolchainItems,
                signingKey = null,
                signingPassword = "",
                signingRepo = signingRepo,
                onStageUpdate = { _, _, _ -> },
                onStepUpdate = {}
            )
            assertTrue("BuildPipeline DEX_ZIP failed: ${pipelineDexZip.logLines.takeLast(5)}", pipelineDexZip.success)
            assertEquals("DEX_ZIP", pipelineDexZip.artifactKind)
            val dexZipOut = pipelineDexZip.outputPath!!
            assertTrue(dexZipOut.endsWith(".zip"))
            assertTrue(File(dexZipOut).exists())

            val pipelineApkV123 = pipeline.executeBuildWithConfig(
                project = wapMeta,
                mode = BuildMode.AUTO,
                profile = BuildProfile.AUTO,
                config = wapSpec.copy(
                    outputFormat = BuildOutputFormat.APK,
                    signingSchemes = SigningSchemeSelection(v1 = true, v2 = true, v3 = true)
                ),
                toolchainItems = toolchainItems,
                signingKey = null,
                signingPassword = "",
                signingRepo = signingRepo,
                onStageUpdate = { _, _, _ -> },
                onStepUpdate = {}
            )
            assertTrue("BuildPipeline APK v1+v2+v3 failed: ${pipelineApkV123.logLines.takeLast(5)}", pipelineApkV123.success)
            val builtApk = File(pipelineApkV123.outputPath!!)
            assertTrue(builtApk.exists())
            val builtProbe = ApkSignerEngine.detectSignatureSchemes(builtApk)
            assertTrue(hasV1MetaInfSignature(builtApk))
            assertTrue(builtProbe.hasV2)
            assertTrue(builtProbe.hasV3)
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun gitHubPushHelpersAndCiWorkflowsHandleLargeProjectsAndExecPermissions() {
        val repo = GitHubRepository()
        val scratch = createTempDirectory("tk_github_push_test").toFile()
        try {
            // 1. Multi-level nested wrapper directory resolution
            val outer = File(scratch, "outer_extract").apply { mkdirs() }
            val actualRoot = File(outer, "ArchiveWrapper/MyAndroidApp-main").apply { mkdirs() }
            File(actualRoot, "settings.gradle.kts").writeText("rootProject.name = \"MyApp\"")
            File(actualRoot, "gradlew").writeText("#!/usr/bin/env sh\necho gradlew\n")
            File(actualRoot, "scripts/deploy.sh").apply {
                parentFile?.mkdirs()
                writeText("#!/bin/bash\necho hi\n")
            }
            File(actualRoot, "tools/run_helper").apply {
                parentFile?.mkdirs()
                writeText("#!/bin/sh\necho shebang\n")
            }
            File(actualRoot, "app/Main.kt").apply {
                parentFile?.mkdirs()
                writeText("class Main")
            }

            val resolved = repo.resolveProjectPushRoot(outer)
            assertEquals(actualRoot.canonicalPath, resolved.canonicalPath)

            // 2. Executable Git Tree mode (100755) for gradlew, *.sh, and shebang scripts
            assertEquals("100755", repo.gitTreeModeForFile(File(actualRoot, "gradlew")))
            assertEquals("100755", repo.gitTreeModeForFile(File(actualRoot, "scripts/deploy.sh")))
            assertEquals("100755", repo.gitTreeModeForFile(File(actualRoot, "tools/run_helper")))
            assertEquals("100644", repo.gitTreeModeForFile(File(actualRoot, "app/Main.kt")))

            // 3. No 400-file truncation when collecting pushable files (>400 files)
            val srcMany = File(actualRoot, "app/src/main/java/many").apply { mkdirs() }
            for (i in 1..480) {
                File(srcMany, "File$i.kt").writeText("class File$i")
            }
            val collected = repo.collectPushableFiles(resolved)
            assertTrue("Expected >450 files without 400-cap, got ${collected.size}", collected.size >= 484)

            // 4. WorkflowBuilderEngine chmod +x gradlew + AAB/APK/DEX outputs
            val gradleYaml = WorkflowBuilderEngine.buildWorkflowYaml(
                template = WorkflowBuilderEngine.WorkflowTemplate.ANDROID_GRADLE,
                branch = "main",
                aabOnly = false
            )
            assertTrue(gradleYaml.contains("chmod +x gradlew && ./gradlew"))
            assertTrue(gradleYaml.contains("bundleDebug"))
            assertTrue(gradleYaml.contains("assembleDebug"))
            assertTrue(gradleYaml.contains("tk-debug-dex-bundle.zip"))
        } finally {
            scratch.deleteRecursively()
        }
    }

    @Test
    fun utilityToolsEngineDecodesJwtComputesHmacHexAndConvertsTimestamps() {
        // 1. Hex encode / decode
        val hex = UtilityToolsEngine.hexEncode("TK Studio!")
        assertEquals("544b2053747564696f21", hex)
        assertEquals("TK Studio!", UtilityToolsEngine.hexDecode(hex).getOrThrow())

        // 2. HMAC-SHA256
        val hmacOut = UtilityToolsEngine.computeHmacSha256("my-secret", "payload").getOrThrow()
        assertTrue(hmacOut.contains("HMAC-SHA256 (Hex):"))
        assertTrue(hmacOut.contains("HMAC-SHA256 (Base64):"))
        assertTrue(UtilityToolsEngine.computeHmacSha256("", "payload").isFailure)

        // 3. JWT decode (unpadded Base64Url)
        // header: {"alg":"HS256","typ":"JWT"} -> eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9
        // payload: {"sub":"tk","iat":1700000000,"exp":4000000000} -> eyJzdWIiOiJ0ayIsImlhdCI6MTcwMDAwMDAwMCwiZXhwIjo0MDAwMDAwMDAwfQ
        val jwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJ0ayIsImlhdCI6MTcwMDAwMDAwMCwiZXhwIjo0MDAwMDAwMDAwfQ.sigpart"
        val jwtDecoded = UtilityToolsEngine.decodeJwt(jwt).getOrThrow()
        assertTrue(jwtDecoded.contains("\"alg\": \"HS256\""))
        assertTrue(jwtDecoded.contains("\"sub\": \"tk\""))
        assertTrue(jwtDecoded.contains("ACTIVE"))

        // 4. UUIDv4 & timestamp conversion
        val tsOut = UtilityToolsEngine.generateUuidAndConvertTimestamp("1700000000").getOrThrow()
        val uuidLine = tsOut.lines().first { it.startsWith("Generated UUIDv4:") }.substringAfter(":").trim()
        assertNotNull(UUID.fromString(uuidLine))
        assertTrue(tsOut.contains("Epoch (ms):       1700000000000"))
        assertTrue(tsOut.contains("2023-11-14"))
    }
}
