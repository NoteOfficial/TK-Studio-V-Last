package com.example

import com.example.data.Aapt2ResourceEngine
import com.example.data.ApkSignerEngine
import com.example.data.ApkToolRepository
import com.example.data.BackupRestoreCore
import com.example.data.DexToolkitEngine
import com.example.data.KotlinSourceAnalyzerEngine
import com.example.data.LocalGitEngine
import com.example.data.NativeCompatibilityAnalyzer
import com.example.data.SecretScannerCore
import com.example.data.UtilityToolsEngine
import com.example.data.WebToApkWrapperEngine
import com.example.data.WorkspaceSecurityCore
import com.example.data.ZipAlignEngine
import com.example.model.BuildConfigSpec
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

class EndToEndEnginesAuditTest {

    @Test
    fun sampleWebJavaKotlinXmlFixturesAndCorruptedInputAreAnalyzedCorrectly() {
        val dir = createTempDirectory("tk_e2e_fixtures").toFile()
        try {
            // 1. HTML / CSS / JS fixture with inline origin script & missing reference
            val webDir = File(dir, "web_fixture").apply { mkdirs() }
            File(webDir, "index.html").writeText(
                """
                <!doctype html>
                <html>
                <head><link rel="stylesheet" href="theme.css"></head>
                <body>
                    <script src="app.js"></script>
                    <script src="absent_chart.js"></script>
                    <script>fetch("https://cdn.example.org/data.json");</script>
                </body>
                </html>
                """.trimIndent()
            )
            File(webDir, "theme.css").writeText("body { background: #080A12; color: #F4F7FF; }")
            File(webDir, "app.js").writeText("export function init() { return 42; }")

            val webMeta = ProjectMetadata(
                id = "e2e_web",
                name = "AuditWeb",
                directoryPath = webDir.absolutePath,
                type = ProjectType.WEB_TO_APK,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 128L,
                fileCount = 3,
                entryFile = "index.html",
                packageId = "com.tkofficial.auditweb"
            )
            val webPreview = WebToApkWrapperEngine.inspectAndGeneratePreview(
                webDir,
                webMeta,
                BuildConfigSpec(appName = "AuditWeb", packageId = "com.tkofficial.auditweb", allowlistDomains = "cdn.example.org")
            )
            assertTrue(webPreview.missingAssets.contains("absent_chart.js"))
            assertFalse(webPreview.missingAssets.contains("theme.css"))
            assertTrue(webPreview.generatedManifest.contains("""android:usesCleartextTraffic="false""""))

            // 2. Java & Kotlin fixtures (valid + invalid brace mismatch + XXE blocked XML)
            val kotlinValid = """
                package com.tkofficial.sample
                class Calculator {
                    fun add(a: Int, b: Int): Int = a + b
                }
            """.trimIndent()
            val ktReport = KotlinSourceAnalyzerEngine.analyzeSource("Calculator.kt", kotlinValid)
            assertFalse(ktReport.hasErrors)
            assertEquals("com.tkofficial.sample", ktReport.packageName)
            assertTrue(ktReport.declaredSymbols.contains("Calculator"))

            val javaBroken = """
                package com.tkofficial.sample;
                public class BrokenJava {
                    public int run() {
                        return (1 + 2;
                }
            """.trimIndent()
            val javaReport = KotlinSourceAnalyzerEngine.analyzeSource("BrokenJava.java", javaBroken)
            assertTrue(javaReport.hasErrors)

            val xxeXml = """<?xml version="1.0"?><!DOCTYPE foo [<!ENTITY xxe "bad">]><manifest package="com.x"/>"""
            assertTrue(UtilityToolsEngine.formatXmlPretty(xxeXml).isFailure)
            val aapt2Rejected = runCatching {
                Aapt2ResourceEngine.compileXmlToBinaryAxml(xxeXml)
            }
            assertTrue("Expected Aapt2ResourceEngine to block DOCTYPE/ENTITY", aapt2Rejected.isFailure)

            // 3. Corrupted non-ZIP bytes rejected cleanly
            val corruptBytes = "NOT_A_REAL_ZIP_ARCHIVE_BYTES".toByteArray(StandardCharsets.UTF_8)
            val corruptOutDir = File(dir, "corrupt_out")
            val corruptExtract = runCatching {
                WorkspaceSecurityCore.extractZipSafely(ByteArrayInputStream(corruptBytes), corruptOutDir, zipSlipGuard = true)
            }
            assertTrue(corruptExtract.isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pureKotlinBuildArtifactRoundTripProducesAlignedAndSignedApk() {
        val dir = createTempDirectory("tk_apk_roundtrip").toFile()
        try {
            val manifestXml = """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="com.tkofficial.roundtrip"
                    android:versionCode="7"
                    android:versionName="0.6.8">
                    <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="36" />
                    <uses-permission android:name="android.permission.INTERNET" />
                    <application android:label="RoundTrip" android:usesCleartextTraffic="false">
                        <activity android:name=".MainActivity" android:exported="true" />
                    </application>
                </manifest>
            """.trimIndent()

            val axml = Aapt2ResourceEngine.compileXmlToBinaryAxml(manifestXml)
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc("com.tkofficial.roundtrip", "RoundTrip")
            val dex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/roundtrip/MainActivity;")
            val rawAsset = "console.log('tk');".toByteArray(StandardCharsets.UTF_8)

            val rawApk = File(dir, "unsigned_unaligned.apk")
            ZipOutputStream(FileOutputStream(rawApk)).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml").apply { method = ZipEntry.DEFLATED })
                zos.write(axml)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("resources.arsc").apply {
                    method = ZipEntry.STORED
                    size = arsc.size.toLong()
                    compressedSize = arsc.size.toLong()
                    crc = CRC32().apply { update(arsc) }.value
                })
                zos.write(arsc)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("classes.dex").apply { method = ZipEntry.DEFLATED })
                zos.write(dex)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/www/app.js").apply {
                    method = ZipEntry.STORED
                    size = rawAsset.size.toLong()
                    compressedSize = rawAsset.size.toLong()
                    crc = CRC32().apply { update(rawAsset) }.value
                })
                zos.write(rawAsset)
                zos.closeEntry()
            }

            val alignedApk = File(dir, "aligned.apk")
            val alignReport = ZipAlignEngine.alignZipOrApk(rawApk, alignedApk).getOrThrow()
            assertTrue(alignReport.isFullyAligned)

            val kp = ApkSignerEngine.generateQuickDevKeyPair("EC")
            val signedApk = File(dir, "final-signed-aligned.apk")
            val signSummary = ApkSignerEngine.signApk(alignedApk, signedApk, kp.private, kp.public).getOrThrow()
            assertTrue(signSummary.isZipAligned)
            assertTrue(signSummary.schemesApplied.any { it.contains("v1") })
            assertTrue(signSummary.schemesApplied.any { it.contains("v2") })

            ZipFile(signedApk).use { zf ->
                assertNotNull(zf.getEntry("AndroidManifest.xml"))
                assertNotNull(zf.getEntry("resources.arsc"))
                assertNotNull(zf.getEntry("classes.dex"))
                assertNotNull(zf.getEntry("META-INF/MANIFEST.MF"))
                assertNotNull(zf.getEntry("META-INF/TKSTUDIO.SF"))
                assertNotNull(zf.getEntry("META-INF/TKSTUDIO.EC"))

                val decodedManifest = Aapt2ResourceEngine.decodeBinaryManifest(
                    zf.getInputStream(zf.getEntry("AndroidManifest.xml")).use { it.readBytes() }
                )
                assertEquals("com.tkofficial.roundtrip", decodedManifest?.packageName)
                assertEquals(7L, decodedManifest?.versionCode)

                val dexReport = DexToolkitEngine.inspectDexBytes(
                    zf.getInputStream(zf.getEntry("classes.dex")).use { it.readBytes() }
                )
                assertTrue(dexReport.isValid)
                assertTrue(dexReport.checksumValid)
            }

            val alignmentMap = ApkToolRepository.inspectZipArchiveAlignment(signedApk)
            assertTrue(alignmentMap.values.all { it })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun localGitStashResetAndSecretLineRepairWorkEndToEnd() {
        val dir = createTempDirectory("tk_git_repair_e2e").toFile()
        try {
            LocalGitEngine.initRepo(dir, "main").getOrThrow()
            val configFile = File(dir, "config.properties").apply {
                writeText("endpoint=https://api.example.com\nGITHUB_TOKEN=ghp_1234567890abcdefghij\n")
            }
            LocalGitEngine.commitStaged(dir, "Initial commit", "TK", "tk@example.com", stageAllIfEmpty = true).getOrThrow()

            // Stash uncommitted edit and pop it back
            configFile.appendText("debugMode=true\n")
            val stash = LocalGitEngine.stashChanges(dir, "WIP edit").getOrThrow()
            assertEquals(1, stash.fileCount)
            assertFalse(configFile.readText().contains("debugMode=true"))

            LocalGitEngine.popStash(dir, stash.id).getOrThrow()
            assertTrue(configFile.readText().contains("debugMode=true"))

            // Reset restores committed HEAD cleanly
            LocalGitEngine.resetWorkingTreeToHead(dir).getOrThrow()
            assertFalse(configFile.readText().contains("debugMode=true"))

            // Secret scanner finds hardcoded token and line-level repair replaces only that secret
            val findings = SecretScannerCore.scanFileLines(
                projectName = "E2E",
                filePath = configFile.absolutePath,
                fileName = configFile.name,
                lines = configFile.readLines()
            )
            val tokenFinding = findings.firstOrNull { it.canRepair }
            assertNotNull("Expected auto-repairable secret finding", tokenFinding)
            val lines = configFile.readLines().toMutableList()
            val targetIdx = (tokenFinding!!.lineNumber ?: 1) - 1
            assertEquals(tokenFinding.repairOriginalLine, lines[targetIdx])
            lines[targetIdx] = tokenFinding.repairReplacementLine!!
            configFile.writeText(lines.joinToString("\n") + "\n")
            assertFalse(configFile.readText().contains("ghp_1234567890abcdefghij"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun backupRestoreProtectsAgainstCorruptArchiveAndPreservesExistingFiles() {
        val dir = createTempDirectory("tk_backup_corrupt").toFile()
        try {
            val projDir = File(dir, "proj").apply { mkdirs() }
            val stageDir = File(dir, "stage").apply { mkdirs() }
            val safeFile = File(projDir, "main.html").apply { writeText("<h1>Safe</h1>") }

            val garbageBytes = ByteArrayOutputStream().apply {
                write("CORRUPT_ARCHIVE".toByteArray())
            }.toByteArray()

            val res = runCatching {
                BackupRestoreCore.restoreProjectFromArchiveBytes(garbageBytes, projDir, stageDir)
            }
            assertTrue(res.isFailure)
            assertEquals("<h1>Safe</h1>", safeFile.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}
