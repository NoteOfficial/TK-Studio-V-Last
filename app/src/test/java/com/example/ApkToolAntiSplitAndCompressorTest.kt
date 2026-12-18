package com.example

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.Aapt2ResourceEngine
import com.example.data.ApkSignerEngine
import com.example.data.ApkToolAdvancedBridge
import com.example.data.ApkToolRepository
import com.example.data.DexToolkitEngine
import com.example.data.LocalizationEngine
import com.example.data.StudioLanguage
import com.example.data.TestQaEngine
import com.example.data.ZipAlignEngine
import com.example.data.apktool.java.AntiSplitMergeEngine
import com.example.data.apktool.java.ApkSizeCompressorEngine
import com.example.data.apktool.java.ApkToolDiagnosticException
import com.example.data.apktool.java.BinaryXmlSplitCleaner
import com.example.data.db.StudioDatabase
import com.example.model.ApkToolDiagnostic
import com.example.model.ApkToolSubSection
import com.example.model.AppSettingsState
import com.example.model.InstalledAppEntry
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ApkToolAntiSplitAndCompressorTest {

    private fun buildSplitManifestXml(
        pkg: String = "com.tkofficial.splitsample",
        includeSplitAttrs: Boolean = true
    ): String {
        val splitAttrs = if (includeSplitAttrs) {
            """
            android:isSplitRequired="true"
            android:requiredSplitTypes="abi,density"
            android:splitTypes="base"
            android:split="config.arm64_v8a"
            """.trimIndent()
        } else ""
        val splitMeta = if (includeSplitAttrs) {
            """
            <meta-data android:name="com.android.vending.splits.required" android:value="true" />
            <meta-data android:name="com.android.dynamic.apk.fused.modules" android:value="base" />
            <meta-data android:name="com.android.vending.derived.apk.id" android:value="42" />
            """.trimIndent()
        } else ""
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="$pkg"
                android:versionCode="12"
                android:versionName="2.4.0"
                $splitAttrs>
                <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
                <uses-permission android:name="android.permission.INTERNET" />
                <application android:label="SplitSample" android:isSplitRequired="true">
                    <activity android:name=".MainActivity" android:exported="true" />
                    $splitMeta
                    <meta-data android:name="com.tkofficial.keep" android:value="ok" />
                </application>
            </manifest>
        """.trimIndent().trimStart()
    }

    private fun createApkFile(
        target: File,
        manifestBytes: ByteArray,
        dexPayload: ByteArray? = null,
        arscBytes: ByteArray? = null,
        extraEntries: Map<String, Pair<ByteArray, Boolean>> = emptyMap()
    ): File {
        target.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(target)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(manifestBytes)
            zos.closeEntry()

            if (dexPayload != null) {
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(dexPayload)
                zos.closeEntry()
            }
            if (arscBytes != null) {
                val entry = ZipEntry("resources.arsc").apply {
                    method = ZipEntry.STORED
                    size = arscBytes.size.toLong()
                    compressedSize = arscBytes.size.toLong()
                    crc = CRC32().apply { update(arscBytes) }.value
                }
                zos.putNextEntry(entry)
                zos.write(arscBytes)
                zos.closeEntry()
            }
            extraEntries.forEach { (name, pair) ->
                val (bytes, stored) = pair
                val entry = if (stored) {
                    ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = bytes.size.toLong()
                        compressedSize = bytes.size.toLong()
                        crc = CRC32().apply { update(bytes) }.value
                    }
                } else {
                    ZipEntry(name).apply { method = ZipEntry.DEFLATED }
                }
                zos.putNextEntry(entry)
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return target
    }

    private fun buildAlignBridge(): ApkToolDiagnosticException.ApkAlignBridge =
        ApkToolDiagnosticException.ApkAlignBridge { input, output ->
            ZipAlignEngine.alignZipOrApk(input, output).getOrThrow()
        }

    private fun buildSignerBridge(keysDir: File): ApkToolDiagnosticException.ApkSignerBridge =
        ApkToolDiagnosticException.ApkSignerBridge { input, output ->
            val (kp, _) = ApkSignerEngine.loadOrCreatePersistentDebugKeyPair(keysDir)
            ApkSignerEngine.signApk(input, output, kp.private, kp.public, null, alignFirst = false)
                .getOrThrow().outputFile
        }

    @Test
    fun binaryXmlSplitCleanerStripsSplitAttributesAndMetadata() {
        val rawAxml = Aapt2ResourceEngine.compileXmlToBinaryAxml(buildSplitManifestXml(includeSplitAttrs = true))
        val beforeDecoded = Aapt2ResourceEngine.decodeBinaryManifest(rawAxml)
        assertNotNull(beforeDecoded)
        assertTrue(beforeDecoded!!.reconstructedXml.contains("isSplitRequired"))
        assertTrue(beforeDecoded.reconstructedXml.contains("com.android.vending.splits.required"))

        val cleaned = BinaryXmlSplitCleaner.cleanManifest(rawAxml)
        val totalCleaned = cleaned.removedAttributes + cleaned.strippedMetaTags
        assertTrue("Expected split attributes/tags removed, count=$totalCleaned", totalCleaned >= 3)

        val afterDecoded = Aapt2ResourceEngine.decodeBinaryManifest(cleaned.cleanedBytes)
        assertNotNull("Cleaned binary AXML must still decode cleanly", afterDecoded)
        assertEquals("com.tkofficial.splitsample", afterDecoded!!.packageName)
        assertTrue("Non-split permissions must remain intact", afterDecoded.permissions.contains("android.permission.INTERNET"))
        assertFalse("isSplitRequired must be removed", afterDecoded.reconstructedXml.contains("isSplitRequired"))
        assertFalse("requiredSplitTypes must be removed", afterDecoded.reconstructedXml.contains("requiredSplitTypes"))
        assertFalse("split attribute must be removed", afterDecoded.reconstructedXml.contains("split=\"config.arm64_v8a\""))
        assertFalse("vending.splits metadata must be removed", afterDecoded.reconstructedXml.contains("com.android.vending.splits.required"))
        assertFalse("fused.modules metadata must be removed", afterDecoded.reconstructedXml.contains("com.android.dynamic.apk.fused.modules"))
        assertTrue("App meta-data must remain intact", afterDecoded.reconstructedXml.contains("com.tkofficial.keep"))
    }

    @Test
    fun antiSplitMergeEngineMergesApksXapkApkmWithSignOnAndOff() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val tempDir = createTempDirectory("tk_antisplit_test").toFile()
        try {
            val workDir = File(tempDir, "work").apply { mkdirs() }
            val keysDir = File(tempDir, "keys").apply { mkdirs() }
            val pkg = "com.tkofficial.splitsample"
            val baseManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(buildSplitManifestXml(pkg, includeSplitAttrs = true))
            val splitManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="$pkg"
                    android:split="config.arm64_v8a">
                </manifest>
                """.trimIndent().trimStart()
            )
            val baseDex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/splitsample/MainActivity;")
            val featureDex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/splitsample/FeatureProEntry;")
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc(pkg, "SplitSample")
            val soBytes = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0)

            val baseApk = createApkFile(
                File(tempDir, "base.apk"),
                baseManifest,
                baseDex,
                arsc,
                mapOf("assets/base.txt" to ("hello-base".toByteArray() to false))
            )
            val armSplit = createApkFile(
                File(tempDir, "config.arm64_v8a.apk"),
                splitManifest,
                null,
                null,
                mapOf(
                    "lib/arm64-v8a/libnative.so" to (soBytes to true),
                    "res/raw/abi_flag.txt" to ("arm64".toByteArray() to false)
                )
            )
            val featureSplit = createApkFile(
                File(tempDir, "feature_pro.apk"),
                splitManifest,
                featureDex,
                null,
                mapOf("assets/feature.json" to ("{\"pro\":true}".toByteArray() to false))
            )

            // 1. Test .apks bundle with Sign ON
            val apksBundle = File(tempDir, "sample.apks")
            ZipOutputStream(FileOutputStream(apksBundle)).use { zos ->
                listOf(baseApk, armSplit, featureSplit).forEach { f ->
                    zos.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            val signedOut = File(tempDir, "out_signed.apk")
            val signedRes = AntiSplitMergeEngine.mergeBundleArchive(
                apksBundle, workDir, signedOut, true,
                buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            assertTrue(signedOut.isFile)
            assertTrue(signedRes.isSigned)
            assertTrue(signedRes.isZipAligned)
            assertEquals(2, signedRes.mergedSplitCount)
            assertEquals(2, signedRes.dexCount)
            assertTrue(signedRes.cleanedManifestAttrs > 0)
            assertTrue(signedRes.mergedAbis.contains("arm64-v8a"))

            val repo = ApkToolRepository(ctx)
            val inspectedSigned = runBlocking { repo.inspectApk(signedOut) }.getOrThrow()
            assertTrue(inspectedSigned.isValidApk)
            assertTrue(inspectedSigned.isVerifiedSignature)
            assertTrue(inspectedSigned.isZipAligned)
            assertEquals(2, inspectedSigned.dexCount)
            assertEquals(pkg, inspectedSigned.packageName)

            ZipFile(signedOut).use { zf ->
                assertNotNull(zf.getEntry("classes.dex"))
                assertNotNull(zf.getEntry("classes2.dex"))
                assertNotNull(zf.getEntry("assets/feature.json"))
                assertNotNull(zf.getEntry("res/raw/abi_flag.txt"))
                assertEquals(ZipEntry.STORED, zf.getEntry("resources.arsc").method)
                assertEquals(ZipEntry.DEFLATED, zf.getEntry("lib/arm64-v8a/libnative.so").method)
            }

            // 2. Test .xapk with manifest.json and Sign OFF
            val xapkBundle = File(tempDir, "sample.xapk")
            ZipOutputStream(FileOutputStream(xapkBundle)).use { zos ->
                val manifestJson = """
                    {
                      "xapk_version": 2,
                      "package_name": "$pkg",
                      "name": "SplitSample XAPK",
                      "split_apks": [
                        {"file": "base.apk", "id": "base"},
                        {"file": "config.arm64_v8a.apk", "id": "config.arm64_v8a"},
                        {"file": "feature_pro.apk", "id": "feature_pro"}
                      ]
                    }
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifestJson)
                zos.closeEntry()
                listOf(baseApk, armSplit, featureSplit).forEach { f ->
                    zos.putNextEntry(ZipEntry("apks/${f.name}"))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            val unsignedOut = File(tempDir, "out_unsigned.apk")
            val unsignedRes = AntiSplitMergeEngine.mergeBundleArchive(
                xapkBundle, workDir, unsignedOut, false,
                buildAlignBridge(), null, null
            )
            assertFalse("Unsigned mode must NOT sign APK", unsignedRes.isSigned)
            assertTrue(unsignedRes.isZipAligned)
            assertEquals(2, unsignedRes.dexCount)
            ZipFile(unsignedOut).use { zf ->
                val hasSigFiles = zf.entries().toList().any {
                    val u = it.name.uppercase()
                    u.startsWith("META-INF/") && (u.endsWith(".SF") || u.endsWith(".RSA") || u.endsWith(".EC"))
                }
                assertFalse("Unsigned APK must contain zero META-INF signature files", hasSigFiles)
            }

            // 3. Test .apkm with info.json and Sign ON
            val apkmBundle = File(tempDir, "sample.apkm")
            ZipOutputStream(FileOutputStream(apkmBundle)).use { zos ->
                val infoJson = """{"pname":"$pkg","app_name":"SplitSample APKM"}""".toByteArray()
                zos.putNextEntry(ZipEntry("info.json"))
                zos.write(infoJson)
                zos.closeEntry()
                listOf(baseApk, armSplit, featureSplit).forEach { f ->
                    zos.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            val apkmOut = File(tempDir, "out_apkm.apk")
            val apkmRes = AntiSplitMergeEngine.mergeBundleArchive(
                apkmBundle, workDir, apkmOut, true,
                buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            assertTrue(apkmRes.isSigned)
            assertEquals("SplitSample APKM", apkmRes.appLabel)
            assertEquals(2, apkmRes.mergedSplitCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun antiSplitMergeEngineAndBridgeProduceStructuredDiagnosticsOnErrors() {
        val tempDir = createTempDirectory("tk_diag_test").toFile()
        try {
            val workDir = File(tempDir, "work").apply { mkdirs() }
            // Case A: Split bundle missing base.apk
            val noBaseBundle = File(tempDir, "missing_base.apks")
            val splitManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(
                buildSplitManifestXml("com.tkofficial.nobase", includeSplitAttrs = true)
            )
            val splitOnly = createApkFile(File(tempDir, "config.xxhdpi.apk"), splitManifest)
            ZipOutputStream(FileOutputStream(noBaseBundle)).use { zos ->
                zos.putNextEntry(ZipEntry(splitOnly.name))
                splitOnly.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }

            var caughtMissingBase: ApkToolDiagnosticException? = null
            try {
                AntiSplitMergeEngine.mergeBundleArchive(
                    noBaseBundle, workDir, File(tempDir, "fail1.apk"),
                    false, buildAlignBridge(), null, null
                )
            } catch (ex: ApkToolDiagnosticException) {
                caughtMissingBase = ex
            }
            assertNotNull("Missing base.apk must throw structured ApkToolDiagnosticException", caughtMissingBase)
            val diag1: ApkToolDiagnostic = ApkToolAdvancedBridge.mapExceptionToDiagnostic(
                caughtMissingBase!!, "Bundle Merge", noBaseBundle.name
            )
            assertTrue(diag1.isError)
            assertEquals("Base APK Verification", diag1.failedStep)
            assertTrue(diag1.missingOrInvalidItem.contains("base.apk"))
            assertTrue(diag1.whatWentWrong.isNotBlank())
            assertTrue(diag1.whyItHappened.isNotBlank())
            assertTrue(diag1.suggestedFix.isNotBlank())

            // Case B: Corrupt ZIP archive
            val corruptBundle = File(tempDir, "corrupt.xapk").apply {
                writeText("not-a-valid-zip-header-corrupted-bytes")
            }
            var caughtCorrupt: ApkToolDiagnosticException? = null
            try {
                AntiSplitMergeEngine.mergeBundleArchive(
                    corruptBundle, workDir, File(tempDir, "fail2.apk"),
                    false, buildAlignBridge(), null, null
                )
            } catch (ex: ApkToolDiagnosticException) {
                caughtCorrupt = ex
            }
            assertNotNull(caughtCorrupt)
            val diag2 = ApkToolAdvancedBridge.mapExceptionToDiagnostic(caughtCorrupt!!, "Bundle Merge", corruptBundle.name)
            assertTrue(diag2.isError)
            assertTrue(diag2.suggestedFix.isNotBlank())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun apkSizeCompressorEngineCompressesSafelyStripsJunkAndVerifiesIntegrity() {
        val tempDir = createTempDirectory("tk_compressor_test").toFile()
        try {
            val keysDir = File(tempDir, "keys").apply { mkdirs() }
            val manifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(buildSplitManifestXml(includeSplitAttrs = false))
            val dex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/splitsample/MainActivity;")
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc("com.tkofficial.splitsample", "CompressTest")
            val soBytes = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0)
            val repetitiveJson = ("{\"key\":\"compress_me_please\",\"value\":123456}\n").repeat(250).toByteArray()

            // Store big repetitive JSON as STORED + include junk entries so compressor achieves dramatic savings
            val bloatedApk = createApkFile(
                File(tempDir, "bloated.apk"),
                manifest,
                dex,
                arsc,
                mapOf(
                    "assets/big_data.json" to (repetitiveJson to true),
                    "lib/arm64-v8a/libfoo.so" to (soBytes to true),
                    "__MACOSX/._junk" to ("appledouble".toByteArray() to false),
                    ".DS_Store" to ("finder".toByteArray() to false),
                    "META-INF/proguard/rules.pro" to ("-keep class *".toByteArray() to false),
                    "META-INF/OLD.SF" to ("stale-sig".toByteArray() to false)
                )
            )

            // Signed compressed output
            val compressedSigned = File(tempDir, "compressed_signed.apk")
            val resSigned = ApkSizeCompressorEngine.compressApk(
                bloatedApk,
                compressedSigned,
                true,
                true,
                buildAlignBridge(),
                buildSignerBridge(keysDir),
                null
            )
            assertTrue(resSigned.isIntegrityVerified)
            assertTrue(resSigned.isZipAligned)
            assertTrue(resSigned.isSigned)
            assertTrue("Expected positive byte savings, got ${resSigned.savedBytes}", resSigned.savedBytes > 0)
            assertTrue("Expected savedPercent > 10%, got ${resSigned.savedPercent}", resSigned.savedPercent > 10.0)
            assertTrue("Expected >= 4 stripped junk/old signature entries", resSigned.entriesStripped >= 4)

            ZipFile(compressedSigned).use { zf ->
                assertEquals(ZipEntry.STORED, zf.getEntry("resources.arsc").method)
                assertEquals(ZipEntry.DEFLATED, zf.getEntry("lib/arm64-v8a/libfoo.so").method)
                assertEquals(ZipEntry.DEFLATED, zf.getEntry("assets/big_data.json").method)
                assertNull(zf.getEntry("__MACOSX/._junk"))
                assertNull(zf.getEntry(".DS_Store"))
                assertNull(zf.getEntry("META-INF/proguard/rules.pro"))
                assertNull(zf.getEntry("META-INF/OLD.SF"))
                assertNotNull(Aapt2ResourceEngine.decodeBinaryManifest(zf.getInputStream(zf.getEntry("AndroidManifest.xml")).readBytes()))
            }

            // Unsigned compressed output
            val compressedUnsigned = File(tempDir, "compressed_unsigned.apk")
            val resUnsigned = ApkSizeCompressorEngine.compressApk(
                bloatedApk,
                compressedUnsigned,
                false,
                true,
                buildAlignBridge(),
                null,
                null
            )
            assertTrue(resUnsigned.isIntegrityVerified)
            assertTrue(resUnsigned.isZipAligned)
            assertFalse(resUnsigned.isSigned)
            ZipFile(compressedUnsigned).use { zf ->
                val hasSigs = zf.entries().toList().any {
                    it.name.uppercase().let { u -> u.endsWith(".SF") || u.endsWith(".RSA") || u.endsWith(".EC") }
                }
                assertFalse("Unsigned compressed APK must have no signatures", hasSigs)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun viewModelAntiSplitShareOpenWithInstalledAppsAndQaChecksPass() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(app)
        val tempDir = createTempDirectory("tk_vm_antisplit").toFile()
        try {
            val pkg = "com.tkofficial.vminterop"
            val baseManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(buildSplitManifestXml(pkg, includeSplitAttrs = true))
            val splitManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(buildSplitManifestXml(pkg, includeSplitAttrs = true))
            val baseDex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/vminterop/MainActivity;")
            val featDex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/vminterop/Extra;")
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc(pkg, "VmInterop")

            val baseApk = createApkFile(File(tempDir, "base.apk"), baseManifest, baseDex, arsc)
            val splitApk = createApkFile(
                File(tempDir, "split_extra.apk"),
                splitManifest,
                featDex,
                null,
                mapOf("assets/payload.json" to (("{\"ok\":true}\n".repeat(120)).toByteArray() to true))
            )

            // 1. Test Share / Open-With bundle URI flow
            val bundle = File(tempDir, "incoming_app.apks")
            ZipOutputStream(FileOutputStream(bundle)).use { zos ->
                listOf(baseApk, splitApk).forEach { f ->
                    zos.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            vm.handleIncomingExternalArchiveUri(Uri.fromFile(bundle), "incoming_app.apks")
            val mergeDeadline = System.currentTimeMillis() + 25_000L
            while ((vm.uiState.value.isInspectingApk || vm.uiState.value.antiSplitReport == null) &&
                System.currentTimeMillis() < mergeDeadline
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(30)
            }
            assertEquals(ApkToolSubSection.ANTISPLIT, vm.uiState.value.apkToolSection)
            val mergeReport = vm.uiState.value.antiSplitReport
            assertNotNull("Open-With .apks URI should complete AntiSplit merge: logs=${vm.uiState.value.apkExecutionLogs}", mergeReport)
            assertEquals(pkg, mergeReport!!.packageName)
            assertEquals(2, mergeReport.dexCount)
            assertTrue(vm.uiState.value.apkExecutionLogs.isNotEmpty())

            // 2. Test standalone APK Compressor on the merged output
            vm.setApkStripJunkEnabled(true)
            vm.compressApkFile(File(mergeReport.outputFilePath), null, "")
            val compDeadline = System.currentTimeMillis() + 25_000L
            while ((vm.uiState.value.isInspectingApk || vm.uiState.value.apkCompressReport == null) &&
                System.currentTimeMillis() < compDeadline
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(30)
            }
            val compReport = vm.uiState.value.apkCompressReport
            assertNotNull("Compressor should output report", compReport)
            assertTrue(compReport!!.integrityVerified)
            assertTrue(compReport.zipAligned)
            assertTrue(
                "Already-L9 APK must not bloat beyond ECDSA DER variance (${compReport.savedBytes})",
                compReport.savedBytes >= -16L
            )

            // 3. Test Installed App Split Merge flow
            val installedEntry = InstalledAppEntry(
                packageName = pkg,
                appName = "VmInterop",
                versionName = "1.0",
                versionCode = 1L,
                baseApkPath = baseApk.absolutePath,
                splitApkPaths = listOf(splitApk.absolutePath),
                totalSizeBytes = baseApk.length() + splitApk.length(),
                isSplitApp = true,
                isSystemApp = false
            )
            vm.setApkSignOutputEnabled(false)
            vm.mergeInstalledAppSplits(installedEntry, null, "")
            val appMergeDeadline = System.currentTimeMillis() + 25_000L
            while ((vm.uiState.value.isInspectingApk || vm.uiState.value.antiSplitReport?.signed != false) &&
                System.currentTimeMillis() < appMergeDeadline
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(30)
            }
            val unsignedMerge = vm.uiState.value.antiSplitReport
            assertNotNull(unsignedMerge)
            assertFalse(unsignedMerge!!.signed)

            // 4. Test Installed Apps Loader (Play-compliant query)
            vm.loadInstalledAppsForSplitMerge(splitOnly = false, includeSystem = true)
            val loadDeadline = System.currentTimeMillis() + 25_000L
            while (vm.uiState.value.isLoadingInstalledApps && System.currentTimeMillis() < loadDeadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(25)
            }
            assertFalse(vm.uiState.value.isLoadingInstalledApps)

            // 5. Verify QA Suite ("Accessibility & Policy" + "Localization") & all 5 languages
            val qa = runBlocking {
                val db = StudioDatabase.getInstance(app)
                TestQaEngine(app).runFullSuite(
                    projects = emptyList(),
                    settings = AppSettingsState(),
                    db = db,
                    buildHistory = emptyList(),
                    signingKeys = emptyList(),
                    selectedProjectId = null
                )
            }
            assertTrue("Accessibility & Policy check must stay compliant: $qa", qa.first { it.suite == "Accessibility & Policy" }.passed)
            assertTrue("Localization audit must pass 100%: $qa", qa.first { it.suite == "Localization" }.passed)

            val newKeys = listOf(
                "AntiSplit M Split APK Merger",
                "Maximum Safe APK Size Compressor",
                "Diagnostic Error Indicator",
                "Live Execution Console",
                "Sign Output APK (v1 + v2)"
            )
            StudioLanguage.entries.filter { it != StudioLanguage.ENGLISH }.forEach { lang ->
                newKeys.forEach { key ->
                    val translated = LocalizationEngine.translateUi(key, lang.code)
                    assertTrue("Missing translation for '$key' in ${lang.code}", translated.isNotBlank() && translated != key)
                }
            }

            // 6. Test .zip-renamed split bundle auto-routing & custom XAPK manifest.json base APK + STORED .mp3 preservation
            val customPkg = "com.tkofficial.customxapk"
            val customBaseFile = createApkFile(
                File(tempDir, "$customPkg.apk"),
                baseManifest,
                baseDex,
                arsc,
                mapOf(
                    "res/raw/sound.mp3" to ("ID3\u0003\u0000audio-bytes-placeholder".toByteArray() to true),
                    "stamp-cert-sha256" to ("play-stamp".toByteArray() to false)
                )
            )
            val xapkWithCustomName = File(tempDir, "renamed_bundle.zip")
            ZipOutputStream(FileOutputStream(xapkWithCustomName)).use { zos ->
                val manifestJson = """
                    {
                      "xapk_version": 2,
                      "package_name": "$customPkg",
                      "name": "CustomNameXAPK",
                      "split_apks": [
                        {"file": "$customPkg.apk", "id": "base"},
                        {"file": "split_extra.apk", "id": "split_extra"}
                      ]
                    }
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifestJson)
                zos.closeEntry()
                listOf(customBaseFile, splitApk).forEach { f ->
                    zos.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            assertTrue("Zip-renamed XAPK must be detected as split bundle", ApkToolAdvancedBridge.isSplitBundleArchive(xapkWithCustomName))
            assertFalse("Single regular APK must NOT be misdetected as split bundle", ApkToolAdvancedBridge.isSplitBundleArchive(customBaseFile))

            val customMergedOut = File(tempDir, "custom_xapk_merged.apk")
            val customMergedRes = AntiSplitMergeEngine.mergeBundleArchive(
                xapkWithCustomName,
                File(tempDir, "work_custom").apply { mkdirs() },
                customMergedOut,
                false,
                buildAlignBridge(),
                null,
                null
            )
            assertEquals(1, customMergedRes.mergedSplitCount)
            assertEquals("CustomNameXAPK", customMergedRes.appLabel)
            ZipFile(customMergedOut).use { zf ->
                assertNull("Old stamp-cert-sha256 must be stripped", zf.getEntry("stamp-cert-sha256"))
                assertEquals(ZipEntry.STORED, zf.getEntry("res/raw/sound.mp3").method)
            }

            val compressedCustom = File(tempDir, "custom_xapk_compressed.apk")
            val compCustomRes = ApkSizeCompressorEngine.compressApk(
                customMergedOut,
                compressedCustom,
                false,
                true,
                buildAlignBridge(),
                null,
                null
            )
            assertTrue(compCustomRes.isIntegrityVerified)
            ZipFile(compressedCustom).use { zf ->
                assertEquals("Originally STORED .mp3 must remain STORED after compression", ZipEntry.STORED, zf.getEntry("res/raw/sound.mp3").method)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun streamingEnginesHandleLargeApkAndSplitsWithoutHeapBloat() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val tempDir = createTempDirectory("tk_stream_stress").toFile()
        try {
            val workDir = File(tempDir, "work").apply { mkdirs() }
            val keysDir = File(tempDir, "keys").apply { mkdirs() }
            val pkg = "com.tkofficial.largestream"

            val baseManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(buildSplitManifestXml(pkg, includeSplitAttrs = true))
            val splitManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="$pkg"
                    android:split="config.arm64_v8a">
                </manifest>
                """.trimIndent().trimStart()
            )
            val baseDex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/largestream/MainActivity;")
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc(pkg, "LargeStream")

            // Multi-megabyte STORED media/asset + repetitive compressible payload to exercise multi-chunk v2 Merkle hashing (> 8 MB)
            val bigStoredMedia = ByteArray(10 * 1024 * 1024) { idx -> ((idx * 31) and 0xFF).toByte() }
            val bigCompressibleJson = ("{\"stream\":\"zero_heap_test\",\"chunk\":987654321}\n").repeat(8000).toByteArray()
            val bigStoredSo = ByteArray(4 * 1024 * 1024) { idx -> ((idx xor 0x5A) and 0xFF).toByte() }
            bigStoredSo[0] = 0x7F; bigStoredSo[1] = 'E'.code.toByte(); bigStoredSo[2] = 'L'.code.toByte(); bigStoredSo[3] = 'F'.code.toByte()

            val baseApk = createApkFile(
                File(tempDir, "base.apk"),
                baseManifest,
                baseDex,
                arsc,
                mapOf(
                    "res/raw/promo_video.mp4" to (bigStoredMedia to true),
                    "assets/bloated_config.json" to (bigCompressibleJson to true)
                )
            )
            val abiSplit = createApkFile(
                File(tempDir, "split_config.arm64_v8a.apk"),
                splitManifest,
                null,
                null,
                mapOf("lib/arm64-v8a/libengine.so" to (bigStoredSo to true))
            )

            val apksBundle = File(tempDir, "large_bundle.apks")
            ZipOutputStream(FileOutputStream(apksBundle)).use { zos ->
                listOf(baseApk, abiSplit).forEach { f ->
                    zos.putNextEntry(ZipEntry(f.name).apply { method = ZipEntry.STORED; size = f.length(); compressedSize = f.length(); crc = CRC32().apply { val b = ByteArray(65536); f.inputStream().use { inp -> while (true) { val n = inp.read(b); if (n <= 0) break; update(b, 0, n) } } }.value })
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }

            val mergedSigned = File(tempDir, "large_merged_signed.apk")
            val mergeRes = AntiSplitMergeEngine.mergeBundleArchive(
                apksBundle, workDir, mergedSigned, true,
                buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            assertTrue(
                "Merged APK should keep 10MB STORED media (>10MB) while compressing 4MB .so (<12MB), actual=${mergedSigned.length()}",
                mergedSigned.exists() && mergedSigned.length() > 10L * 1024L * 1024L && mergedSigned.length() < 12L * 1024L * 1024L
            )
            assertTrue(mergeRes.isSigned)
            assertTrue(mergeRes.isZipAligned)
            assertTrue("Merged multi-MB APK must carry APK Signature Scheme v2", ApkSignerEngine.hasV2SignatureBlock(mergedSigned))
            assertTrue("Merged multi-MB APK must pass ZipAlign verification", ZipAlignEngine.verifyAlignment(mergedSigned).isFullyAligned)

            val inspected = runBlocking { ApkToolRepository(ctx).inspectApk(mergedSigned) }.getOrThrow()
            assertTrue(inspected.isValidApk)
            assertTrue(inspected.isVerifiedSignature)
            assertTrue(inspected.isZipAligned)

            // Compress a 16MB+ bloated APK (STORED media + STORED .so + STORED bloated JSON + junk) with Sign ON
            val bloatedLargeApk = createApkFile(
                File(tempDir, "large_bloated.apk"),
                baseManifest,
                baseDex,
                arsc,
                mapOf(
                    "res/raw/promo_video.mp4" to (bigStoredMedia to true),
                    "lib/arm64-v8a/libengine.so" to (bigStoredSo to true),
                    "assets/bloated_config.json" to (bigCompressibleJson to true),
                    "__MACOSX/._extra" to ("junk".toByteArray() to false),
                    "META-INF/proguard/rules.pro" to ("-keep class *".toByteArray() to false)
                )
            )
            val compressedSigned = File(tempDir, "large_compressed_signed.apk")
            val compRes = ApkSizeCompressorEngine.compressApk(
                bloatedLargeApk,
                compressedSigned,
                true,
                true,
                buildAlignBridge(),
                buildSignerBridge(keysDir),
                null
            )
            assertTrue(compRes.isIntegrityVerified)
            assertTrue(compRes.isZipAligned)
            assertTrue(compRes.isSigned)
            assertTrue("Compressor should yield significant savings on bloated STORED JSON (${compRes.savedBytes})", compRes.savedBytes > 300_000L)
            assertTrue("Compressed APK must carry APK Sig v2", ApkSignerEngine.hasV2SignatureBlock(compressedSigned))
            ZipFile(compressedSigned).use { zf ->
                assertEquals(ZipEntry.STORED, zf.getEntry("resources.arsc").method)
                assertEquals(ZipEntry.DEFLATED, zf.getEntry("lib/arm64-v8a/libengine.so").method)
                assertEquals(ZipEntry.STORED, zf.getEntry("res/raw/promo_video.mp4").method)
                assertEquals(ZipEntry.DEFLATED, zf.getEntry("assets/bloated_config.json").method)
                assertNull(zf.getEntry("__MACOSX/._extra"))
                assertNull(zf.getEntry("META-INF/proguard/rules.pro"))
            }

            // Also verify re-compressing the already-merged APK completes safely without errors
            val mergedRecompressed = File(tempDir, "large_merged_recompressed.apk")
            val reCompRes = ApkSizeCompressorEngine.compressApk(
                mergedSigned,
                mergedRecompressed,
                false,
                true,
                buildAlignBridge(),
                null,
                null
            )
            assertTrue(reCompRes.isIntegrityVerified)
            assertTrue(reCompRes.isZipAligned)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun tkStudioCiWorkflowAndScaffolderBuildBothAabAndApk() {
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
        val repoYaml = workflowFile!!.readText()
        assertTrue("TK Studio CI must run :app:bundleDebug", repoYaml.contains(":app:bundleDebug"))
        assertTrue("TK Studio CI must run :app:assembleDebug", repoYaml.contains(":app:assembleDebug"))
        assertTrue("TK Studio CI must upload tk-studio-debug-aab", repoYaml.contains("tk-studio-debug-aab"))
        assertTrue("TK Studio CI must upload tk-studio-debug-apk", repoYaml.contains("tk-studio-debug-apk"))

        val tempDir = createTempDirectory("tk_dual_ci_scaffold").toFile()
        try {
            val srcDir = File(tempDir, "app/src/main/java/com/tkofficial/tkstudio").apply { mkdirs() }
            File(srcDir, "MainActivity.kt").writeText("package com.tkofficial.tkstudio\nclass MainActivity")
            val tkProj = com.example.model.ProjectMetadata(
                id = "tk_self",
                name = "TK Studio",
                directoryPath = tempDir.absolutePath,
                type = com.example.model.ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 64L,
                fileCount = 1,
                entryFile = "app/src/main/java/com/tkofficial/tkstudio/MainActivity.kt",
                packageId = "com.tkofficial.tkstudio"
            )
            com.example.data.tkgit.TkGitBuildScaffolderEngine.scaffoldProjectBuildFiles(tempDir, tkProj, overwriteExisting = true)
            val generatedCi = File(tempDir, ".github/workflows/tk_android_ci.yml").readText()
            assertTrue("Scaffolded TK Studio CI must run :app:bundleDebug", generatedCi.contains(":app:bundleDebug"))
            assertTrue("Scaffolded TK Studio CI must run :app:assembleDebug", generatedCi.contains(":app:assembleDebug"))
            assertTrue("Scaffolded TK Studio CI must upload debug-aab", generatedCi.contains("debug-aab"))
            assertTrue("Scaffolded TK Studio CI must upload debug-apk", generatedCi.contains("debug-apk"))
            assertTrue(com.example.data.WorkflowBuilderEngine.validateYaml(generatedCi).isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun apkStudioQuickEditXmlBatchDexToolkitAndResourceOptimizerWorkEndToEnd() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val tempDir = createTempDirectory("tk_apk_studio_full").toFile()
        try {
            val keysDir = File(tempDir, "keys").apply { mkdirs() }
            val rawXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="com.tkofficial.demoapp"
                    android:versionCode="10"
                    android:versionName="1.0.0">
                    <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="34" />
                    <uses-permission android:name="android.permission.INTERNET" />
                    <application android:label="DemoApp">
                        <activity android:name=".MainActivity" android:exported="true" />
                        <provider android:name="androidx.core.content.FileProvider"
                            android:authorities="com.tkofficial.demoapp.fileprovider"
                            android:exported="false" />
                    </application>
                </manifest>
            """.trimIndent().trimStart()
            val binManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(rawXml)
            val sampleDex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/demoapp/MainActivity;")
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc("com.tkofficial.demoapp", "DemoApp")
            val tinyPng = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
                0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
                0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(), 0x89.toByte()
            )
            val dupPayload = "duplicate-resource-payload-1234567890".repeat(20).toByteArray()
            val inputApk = createApkFile(
                File(tempDir, "demo_input.apk"),
                binManifest,
                sampleDex,
                arsc,
                mapOf(
                    "classes2.dex" to (sampleDex to false),
                    "res/mipmap-xxxhdpi-v4/ic_launcher.png" to (tinyPng to true),
                    "res/drawable/a.dat" to (dupPayload to false),
                    "res/drawable/b.dat" to (dupPayload to false),
                    "__MACOSX/._junk" to ("junk".toByteArray() to false)
                )
            )

            // 1. Quick Edit + Clone Authorities + Custom Icon + Android TV + DocumentsProvider + Permissions
            val customIconFile = File(tempDir, "new_icon.png").apply { writeBytes(tinyPng) }
            val qeSpec = com.example.data.apktool.java.BinaryXmlEditorEngine.QuickEditSpec().apply {
                appName = "DemoApp Pro"
                packageName = "com.tkofficial.demoapp.clone"
                originalPackageName = "com.tkofficial.demoapp"
                versionName = "2.5.0"
                versionCode = 25L
                minSdk = 26
                targetSdk = 36
                installLocation = 0
                debuggable = true
                allowBackup = false
                usesCleartextTraffic = true
                androidTvAdapted = true
                enableDocumentsProvider = true
                rewriteAuthoritiesForClone = true
                permissionsToSet = listOf("android.permission.INTERNET", "android.permission.VIBRATE")
            }
            val editedApk = File(tempDir, "demo_edited.apk")
            com.example.data.apktool.java.ApkModOperationsEngine.applyQuickEditAndPackage(
                inputApk, editedApk, qeSpec, customIconFile, true,
                buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            val editedInfo = com.example.data.apktool.java.ApkModOperationsEngine.inspectApkManifest(editedApk)
            assertEquals("DemoApp Pro", editedInfo.appName)
            assertEquals("com.tkofficial.demoapp.clone", editedInfo.packageName)
            assertEquals("2.5.0", editedInfo.versionName)
            assertEquals(25L, editedInfo.versionCode)
            assertEquals(26, editedInfo.minSdk)
            assertEquals(36, editedInfo.targetSdk)
            assertEquals(0, editedInfo.installLocation)
            assertTrue(editedInfo.debuggable)
            assertFalse(editedInfo.allowBackup)
            assertTrue(editedInfo.usesCleartextTraffic)
            assertTrue(editedInfo.androidTvAdapted)
            assertFalse("Must not inject phantom TkDocumentsProvider into third-party APK", editedInfo.hasDocumentsProvider)
            assertTrue(editedInfo.permissions.contains("android.permission.VIBRATE"))
            assertTrue(editedInfo.providerAuthorities.contains("com.tkofficial.demoapp.clone.fileprovider"))

            // 2. XML Batch Replace / Translation
            val batchApk = File(tempDir, "demo_xml_batch.apk")
            val xmlRes = com.example.data.apktool.java.ApkModOperationsEngine.batchEditXmlInApk(
                editedApk, batchApk,
                mapOf("DemoApp Pro" to "Translated Studio App"),
                true, true, buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            assertTrue(xmlRes.xmlFilesModified >= 1)
            assertTrue(xmlRes.stringsReplaced >= 1)
            val batchInfo = com.example.data.apktool.java.ApkModOperationsEngine.inspectApkManifest(batchApk)
            assertEquals("Translated Studio App", batchInfo.appName)

            // 3. DEX Toolkit Inspect + DEX Redivision (Deduplicate classes2.dex == classes.dex)
            val dexBundle = com.example.data.apktool.java.ApkDexToolkitJavaEngine.inspectApkDex(batchApk, "", 100)
            assertEquals(2, dexBundle.dexFiles.size)
            assertTrue(dexBundle.dexFiles.all { it.checksumValid && it.sha1Valid })

            val redivApk = File(tempDir, "demo_rediv.apk")
            val redivRes = com.example.data.apktool.java.ApkDexToolkitJavaEngine.redivideDexInApk(
                batchApk, redivApk, true, true, true, buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            assertEquals(2, redivRes.inputDexCount)
            assertEquals(1, redivRes.outputDexCount)
            assertEquals(1, redivRes.removedDuplicates)

            // 4. Resource Analyzer & Optimizer
            val optApk = File(tempDir, "demo_opt.apk")
            val optRes = com.example.data.apktool.java.ApkModOperationsEngine.analyzeAndOptimizeResources(
                redivApk, optApk, true, true, true, buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            assertTrue(optRes.totalResourceEntries >= 3)
            assertTrue(optRes.obfuscatedResourceEntries >= 2)
            assertTrue(optRes.duplicateEntryCount >= 1)
            assertTrue(optRes.strippedEntries >= 1)
            assertTrue(optRes.signed)
            assertTrue(optRes.zipAligned)

            val repo = ApkToolRepository(ctx)
            val finalInspect = runBlocking { repo.inspectApk(optApk) }.getOrThrow()
            assertTrue(finalInspect.isValidApk)
            assertTrue(finalInspect.isVerifiedSignature)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun antiSplitSelectiveSplitPickerAndForceMismatchMergeWorkProperly() {
        val tempDir = createTempDirectory("tk_antisplit_settings").toFile()
        try {
            val workDir = File(tempDir, "work").apply { mkdirs() }
            val keysDir = File(tempDir, "keys").apply { mkdirs() }
            val baseManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(buildSplitManifestXml("com.tkofficial.orig"))
            val mismatchManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(buildSplitManifestXml("com.tkofficial.other"))
            val dex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/orig/Main;")
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc("com.tkofficial.orig", "Orig")

            val baseApk = createApkFile(File(tempDir, "base.apk"), baseManifest, dex, arsc)
            val armSplit = createApkFile(File(tempDir, "split_config.arm64_v8a.apk"), baseManifest, null, null,
                mapOf("lib/arm64-v8a/liba.so" to (byteArrayOf(0x7F, 0x45, 0x4C, 0x46) to true)))
            val x86Split = createApkFile(File(tempDir, "split_config.x86_64.apk"), mismatchManifest, null, null,
                mapOf("lib/x86_64/liba.so" to (byteArrayOf(0x7F, 0x45, 0x4C, 0x46) to true)))

            val bundle = File(tempDir, "multi.apks")
            ZipOutputStream(FileOutputStream(bundle)).use { zos ->
                listOf(baseApk, armSplit, x86Split).forEach { f ->
                    zos.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }

            val modules = com.example.data.apktool.java.ApkModOperationsEngine.inspectSplitBundleModules(bundle)
            assertEquals(3, modules.size)
            assertTrue(modules.any { it.isBase && it.fileName == "base.apk" })
            assertTrue(modules.any { it.fileName == "split_config.arm64_v8a.apk" && it.abiTag == "arm64-v8a" })

            // Mismatch rejection when forceMergeMismatchedSplits == false
            var rejectedMismatch = false
            try {
                AntiSplitMergeEngine.mergeBundleArchive(
                    bundle, workDir, File(tempDir, "reject.apk"), true,
                    setOf("base.apk", "split_config.x86_64.apk"), false,
                    buildAlignBridge(), buildSignerBridge(keysDir), null
                )
            } catch (ex: ApkToolDiagnosticException) {
                rejectedMismatch = ex.whatWentWrong.contains("mismatch", ignoreCase = true) ||
                    ex.failedStep.contains("Verification", ignoreCase = true)
            }
            assertTrue("Expected mismatched split rejection when force=false", rejectedMismatch)

            // Selective merge selecting only base + arm64_v8a succeeds
            val selectiveOut = File(tempDir, "selective_merged.apk")
            val selectiveRes = AntiSplitMergeEngine.mergeBundleArchive(
                bundle, workDir, selectiveOut, true,
                setOf("base.apk", "split_config.arm64_v8a.apk"), false,
                buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            assertEquals(1, selectiveRes.mergedSplitCount)
            assertEquals(listOf("split_config.arm64_v8a.apk"), selectiveRes.mergedSplitNames)
            assertTrue(selectiveRes.isSigned)

            // Forced merge with mismatched split succeeds when force=true
            val forcedOut = File(tempDir, "forced_merged.apk")
            val forcedRes = AntiSplitMergeEngine.mergeBundleArchive(
                bundle, workDir, forcedOut, true,
                setOf("base.apk", "split_config.x86_64.apk"), true,
                buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            assertEquals(1, forcedRes.mergedSplitCount)
            assertTrue(forcedRes.isSigned)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun buildBinaryAxmlWithResIds(
        strings: List<String>,
        resIds: IntArray,
        elements: List<Triple<String, List<IntArray>, Boolean>> // tagName, list of [nsIdx, nameIdx, rawStrIdx, valType, valData], isEnd
    ): ByteArray {
        val strData = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for (i in strings.indices) {
            offsets[i] = strData.size()
            val s = strings[i]
            val utf16 = s.toByteArray(StandardCharsets.UTF_16LE)
            strData.write(s.length and 0xFF)
            strData.write((s.length ushr 8) and 0xFF)
            strData.write(utf16)
            strData.write(0)
            strData.write(0)
        }
        while (strData.size() % 4 != 0) strData.write(0)
        val rawStrBytes = strData.toByteArray()
        val poolHeaderSize = 28
        val stringsStart = poolHeaderSize + strings.size * 4
        val poolTotalSize = stringsStart + rawStrBytes.size
        val poolBuf = java.nio.ByteBuffer.allocate(poolTotalSize).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0001)
            putShort(poolHeaderSize.toShort())
            putInt(poolTotalSize)
            putInt(strings.size)
            putInt(0)
            putInt(0)
            putInt(stringsStart)
            putInt(0)
            offsets.forEach { putInt(it) }
            put(rawStrBytes)
        }.array()

        val resChunkSize = 8 + resIds.size * 4
        val resBuf = java.nio.ByteBuffer.allocate(resChunkSize).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0180)
            putShort(8)
            putInt(resChunkSize)
            resIds.forEach { putInt(it) }
        }.array()

        val body = ByteArrayOutputStream()
        val androidPrefixIdx = strings.indexOf("android").let { if (it >= 0) it else -1 }
        val androidUriIdx = strings.indexOf("http://schemas.android.com/apk/res/android").let { if (it >= 0) it else -1 }
        if (androidPrefixIdx >= 0 && androidUriIdx >= 0) {
            val startNs = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0100); putShort(16); putInt(24)
                putInt(1); putInt(-1)
                putInt(androidPrefixIdx); putInt(androidUriIdx)
            }.array()
            body.write(startNs)
        }
        for ((tagName, attrs, isEnd) in elements) {
            val tagIdx = strings.indexOf(tagName)
            if (!isEnd) {
                val chunkSize = 36 + attrs.size * 20
                val bb = java.nio.ByteBuffer.allocate(chunkSize).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                bb.putShort(0x0102); bb.putShort(16); bb.putInt(chunkSize)
                bb.putInt(1); bb.putInt(-1)
                bb.putInt(-1); bb.putInt(tagIdx)
                bb.putShort(20); bb.putShort(20); bb.putShort(attrs.size.toShort())
                bb.putShort(0); bb.putShort(0); bb.putShort(0)
                for (a in attrs) {
                    bb.putInt(a[0]); bb.putInt(a[1]); bb.putInt(a[2])
                    bb.putShort(8); bb.put(0); bb.put(a[3].toByte()); bb.putInt(a[4])
                }
                body.write(bb.array())
            } else {
                val bb = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                bb.putShort(0x0103); bb.putShort(16); bb.putInt(24)
                bb.putInt(1); bb.putInt(-1)
                bb.putInt(-1); bb.putInt(tagIdx)
                body.write(bb.array())
            }
        }
        if (androidPrefixIdx >= 0 && androidUriIdx >= 0) {
            val nsEnd = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0101); putShort(16); putInt(24)
                putInt(1); putInt(-1)
                putInt(androidPrefixIdx); putInt(androidUriIdx)
            }.array()
            body.write(nsEnd)
        }
        val bodyBytes = body.toByteArray()
        val totalSize = 8 + poolBuf.size + resBuf.size + bodyBytes.size
        return java.nio.ByteBuffer.allocate(totalSize).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0003); putShort(8); putInt(totalSize)
            put(poolBuf)
            put(resBuf)
            put(bodyBytes)
        }.array()
    }

    private fun buildDensitySplitArsc(packageName: String, densityDpi: Int, valueString: String): ByteArray {
        val base = Aapt2ResourceEngine.buildMinimalResourcesArsc(packageName, valueString, valueString)
        // Patch density (offset 20 + 20 = 40 inside ResTable_config, which starts at offset 20 of ResTable_type chunk -> header offset 84 - 64 + 16 = ? Wait: search ResTable_type 0x0201)
        val bb = java.nio.ByteBuffer.wrap(base).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        while (pos + 8 <= base.size) {
            val type = bb.getShort(pos).toInt() and 0xFFFF
            val chunkSize = bb.getInt(pos + 4)
            if (type == 0x0200) {
                var sub = pos + (bb.getShort(pos + 2).toInt() and 0xFFFF)
                while (sub + 8 <= pos + chunkSize) {
                    val st = bb.getShort(sub).toInt() and 0xFFFF
                    val ss = bb.getInt(sub + 4)
                    if (st == 0x0201 && sub + 38 <= pos + chunkSize) {
                        // ResTable_config starts at sub + 20; density is at config offset 16 (short) => sub + 36
                        bb.putShort(sub + 36, densityDpi.toShort())
                    }
                    if (ss <= 0) break
                    sub += ss
                }
            }
            if (chunkSize <= 0) break
            pos += chunkSize
        }
        return base
    }

    @Test
    fun binaryXmlSplitCleanerHandlesEmptyAttrNamesViaResIdsAndStreamsLiveNotes() {
        // String pool intentionally puts "" at indices 0..5 for attribute names resolved solely via CHUNK_RESOURCE_IDS
        val strings = listOf(
            "", "", "", "", "", "", // 0..5 empty attr names matching resIds
            "http://schemas.android.com/apk/res/android", // 6
            "android", // 7
            "manifest", // 8
            "package", // 9
            "com.tkofficial.residsplit", // 10
            "abi", // 11
            "base", // 12
            "application", // 13
            "meta-data", // 14
            "com.android.vending.splits", // 15
            "com.android.stamp.source", // 16
            "https://play.google.com/store", // 17
            "com.tkofficial.keep" // 18
        )
        val resIds = intArrayOf(
            0x01010003, // 0: name
            0x01010025, // 1: resource
            0x010104ea, // 2: extractNativeLibs
            0x0101055c, // 3: isSplitRequired
            0x0101064e, // 4: requiredSplitTypes
            0x0101064f  // 5: splitTypes
        )
        val ns = 6
        val manifestBytes = buildBinaryAxmlWithResIds(
            strings = strings,
            resIds = resIds,
            elements = listOf(
                Triple("manifest", listOf(
                    intArrayOf(-1, 9, 10, 0x03, 10),
                    intArrayOf(ns, 3, -1, 0x12, -1),
                    intArrayOf(ns, 4, 11, 0x03, 11),
                    intArrayOf(ns, 5, 12, 0x03, 12)
                ), false),
                Triple("application", listOf(
                    intArrayOf(ns, 2, -1, 0x12, 0), // extractNativeLibs="false"
                    intArrayOf(ns, 3, -1, 0x12, -1) // isSplitRequired="true"
                ), false),
                Triple("meta-data", listOf(
                    intArrayOf(ns, 0, 15, 0x03, 15),
                    intArrayOf(ns, 1, -1, 0x01, 0x7f130001)
                ), false),
                Triple("meta-data", listOf(), true),
                Triple("meta-data", listOf(
                    intArrayOf(ns, 0, 16, 0x03, 16),
                    intArrayOf(ns, 0, 17, 0x03, 17)
                ), false),
                Triple("meta-data", listOf(), true),
                Triple("meta-data", listOf(
                    intArrayOf(ns, 0, 18, 0x03, 18)
                ), false),
                Triple("meta-data", listOf(), true),
                Triple("application", listOf(), true),
                Triple("manifest", listOf(), true)
            )
        )

        assertEquals(java.lang.Boolean.FALSE, BinaryXmlSplitCleaner.readExtractNativeLibs(manifestBytes))
        val cleanResult = BinaryXmlSplitCleaner.cleanManifest(manifestBytes)
        assertTrue("extractNativeLibs must be detected & stripped", cleanResult.isRemovedExtractNativeLibs())
        assertEquals(0x7f130001, cleanResult.splitsXmlResId)
        assertTrue("All 5 split attributes must be stripped", cleanResult.removedAttributes >= 5)
        assertEquals(2, cleanResult.strippedMetaTags)
        assertNull("extractNativeLibs must no longer exist on cleaned <application>", BinaryXmlSplitCleaner.readExtractNativeLibs(cleanResult.cleanedBytes))
        assertTrue(cleanResult.notes.any { it.contains("Attributes on <application> removed") && it.contains("extractNativeLibs") })
        assertTrue(cleanResult.notes.any { it.contains("Removed-element : <meta-data> name=\"com.android.vending.splits\"") })

        val decoded = Aapt2ResourceEngine.decodeBinaryManifest(cleanResult.cleanedBytes)
        assertNotNull(decoded)
        assertEquals("com.tkofficial.residsplit", decoded!!.packageName)
        assertFalse(decoded.reconstructedXml.contains("isSplitRequired"))
        assertFalse(decoded.reconstructedXml.contains("extractNativeLibs"))
        assertTrue(decoded.reconstructedXml.contains("com.tkofficial.keep"))
    }

    @Test
    fun antiSplitMergeEngineMergesSplitArscConfigChunksAndEmitsLiveProgressLogs() {
        val tempDir = createTempDirectory("tk_arsc_merge_test").toFile()
        try {
            val workDir = File(tempDir, "work").apply { mkdirs() }
            val keysDir = File(tempDir, "keys").apply { mkdirs() }
            val pkg = "com.tkofficial.arscmerge"
            val baseManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(buildSplitManifestXml(pkg, includeSplitAttrs = true))
            val splitManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="$pkg"
                    android:split="config.xhdpi">
                </manifest>
                """.trimIndent().trimStart()
            )
            val baseDex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/arscmerge/MainActivity;")
            val baseArsc = Aapt2ResourceEngine.buildMinimalResourcesArsc(pkg, "ArscBaseApp", "res/mipmap-mdpi-v4/ic_launcher.png")
            val xhdpiSplitArsc = buildDensitySplitArsc(pkg, 320, "res/mipmap-xhdpi-v4/ic_launcher.png")
            val xxhdpiSplitArsc = buildDensitySplitArsc(pkg, 480, "res/mipmap-xxhdpi-v4/ic_launcher.png")

            val baseApk = createApkFile(File(tempDir, "base.apk"), baseManifest, baseDex, baseArsc)
            val xhdpiSplit = createApkFile(
                File(tempDir, "split_config.xhdpi.apk"),
                splitManifest,
                null,
                xhdpiSplitArsc,
                mapOf("res/mipmap-xhdpi-v4/ic_launcher.png" to (byteArrayOf(1, 2, 3, 4) to true))
            )
            val xxhdpiSplit = createApkFile(
                File(tempDir, "split_config.xxhdpi.apk"),
                splitManifest,
                null,
                xxhdpiSplitArsc,
                mapOf("res/mipmap-xxhdpi-v4/ic_launcher.png" to (byteArrayOf(5, 6, 7, 8) to true))
            )

            val bundle = File(tempDir, "arsc_bundle.apks")
            ZipOutputStream(FileOutputStream(bundle)).use { zos ->
                listOf(baseApk, xhdpiSplit, xxhdpiSplit).forEach { f ->
                    zos.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }

            val capturedLogs = mutableListOf<Pair<String, String>>()
            val callback = object : ApkToolDiagnosticException.ProgressCallback {
                override fun onProgress(stageLabel: String, progressFraction: Float) {}
                override fun onLog(level: String, message: String) {
                    capturedLogs.add(level to message)
                }
            }

            val outApk = File(tempDir, "merged_arsc.apk")
            val result = AntiSplitMergeEngine.mergeBundleArchive(
                bundle, workDir, outApk, true,
                buildAlignBridge(), buildSignerBridge(keysDir), callback
            )
            assertEquals(2, result.mergedSplitCount)
            assertTrue(result.isSigned)

            ZipFile(outApk).use { zf ->
                val mergedArscEntry = zf.getEntry("resources.arsc")
                assertEquals(ZipEntry.STORED, mergedArscEntry.method)
                val mergedArscBytes = zf.getInputStream(mergedArscEntry).readBytes()
                assertTrue(
                    "Merged resources.arsc (${mergedArscBytes.size} B) must include chunks from split APKs beyond base (${baseArsc.size} B)",
                    mergedArscBytes.size > baseArsc.size
                )
            }

            val mergeMsgs = capturedLogs.map { it.second }
            assertTrue("Expected AntiSplit-Y 'Searching apk files...'", mergeMsgs.any { it.contains("Searching apk files") })
            assertTrue("Expected 'Found modules:' log", mergeMsgs.any { it.contains("Found modules:") })
            assertTrue("Expected 'Sanitizing manifest...' log", mergeMsgs.any { it.contains("Sanitizing manifest") })
            assertTrue("Expected 'File saved successfully' log", mergeMsgs.any { it.contains("File saved successfully") })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun compressorPreservesStoredSoOnlyWhenExtractNativeLibsIsFalse() {
        val tempDir = createTempDirectory("tk_comp_so_flag").toFile()
        try {
            val manifestXmlWithFalse = """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="com.tkofficial.nativelibfalse"
                    android:versionCode="1"
                    android:versionName="1.0">
                    <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="34" />
                    <application android:label="NativeFalse" android:extractNativeLibs="false">
                        <activity android:name=".MainActivity" android:exported="true" />
                    </application>
                </manifest>
            """.trimIndent().trimStart()
            val binManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(manifestXmlWithFalse)
            val dex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/nativelibfalse/MainActivity;")
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc("com.tkofficial.nativelibfalse", "NativeFalse")
            val soBytes = ByteArray(16384) { (it and 0xFF).toByte() }.apply {
                this[0] = 0x7F; this[1] = 'E'.code.toByte(); this[2] = 'L'.code.toByte(); this[3] = 'F'.code.toByte()
            }
            val apk = createApkFile(
                File(tempDir, "in_false.apk"), binManifest, dex, arsc,
                mapOf("lib/arm64-v8a/libkeepstored.so" to (soBytes to true))
            )
            val outApk = File(tempDir, "out_false.apk")
            val res = ApkSizeCompressorEngine.compressApk(
                apk, outApk, false, true, buildAlignBridge(), null, null
            )
            assertTrue(res.isIntegrityVerified)
            assertTrue(res.isZipAligned)
            ZipFile(outApk).use { zf ->
                assertEquals(
                    "When extractNativeLibs=\"false\", .so must stay STORED",
                    ZipEntry.STORED,
                    zf.getEntry("lib/arm64-v8a/libkeepstored.so").method
                )
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun cloneApkStripsSharedUserIdRewritesCustomPermissionsExpandsRelativeClassesAndMultiAuthorities() {
        val tempDir = createTempDirectory("tk_clone_hardening").toFile()
        try {
            val keysDir = File(tempDir, "keys").apply { mkdirs() }
            val origPkg = "com.tkofficial.orig"
            val clonePkg = "com.tkofficial.cloned"
            val strings = listOf(
                "", "", "", "", "", "", // 0..5 empty attr names resolved by CHUNK_RESOURCE_IDS
                "http://schemas.android.com/apk/res/android", // 6
                "android", // 7
                "manifest", // 8
                "package", // 9
                origPkg, // 10
                "android.uid.system", // 11 (sharedUserId)
                "permission", // 12 tag
                "$origPkg.PERM_SYNC", // 13
                "uses-permission", // 14 tag
                "application", // 15 tag
                "OrigApp", // 16
                "activity", // 17 tag
                ".MainActivity", // 18
                "provider", // 19 tag
                ".SyncProvider", // 20
                "$origPkg.fileprovider;$origPkg.sync" // 21
            )
            val resIds = intArrayOf(
                0x0101000b, // 0: sharedUserId
                0x01010261, // 1: sharedUserLabel
                0x01010003, // 2: name
                0x01010006, // 3: permission
                0x01010001, // 4: label
                0x01010018  // 5: authorities
            )
            val ns = 6
            val rawManifest = buildBinaryAxmlWithResIds(
                strings = strings,
                resIds = resIds,
                elements = listOf(
                    Triple("manifest", listOf(
                        intArrayOf(-1, 9, 10, 0x03, 10),
                        intArrayOf(ns, 0, 11, 0x03, 11),      // android:sharedUserId="android.uid.system"
                        intArrayOf(ns, 1, -1, 0x01, 0x7f010001) // android:sharedUserLabel="@0x7f010001"
                    ), false),
                    Triple("permission", listOf(
                        intArrayOf(ns, 2, 13, 0x03, 13)
                    ), false),
                    Triple("permission", listOf(), true),
                    Triple("uses-permission", listOf(
                        intArrayOf(ns, 2, 13, 0x03, 13)
                    ), false),
                    Triple("uses-permission", listOf(), true),
                    Triple("application", listOf(
                        intArrayOf(ns, 4, 16, 0x03, 16)
                    ), false),
                    Triple("activity", listOf(
                        intArrayOf(ns, 2, 18, 0x03, 18), // .MainActivity
                        intArrayOf(ns, 3, 13, 0x03, 13)  // android:permission="$origPkg.PERM_SYNC"
                    ), false),
                    Triple("activity", listOf(), true),
                    Triple("provider", listOf(
                        intArrayOf(ns, 2, 20, 0x03, 20), // .SyncProvider
                        intArrayOf(ns, 5, 21, 0x03, 21)  // multi-authority
                    ), false),
                    Triple("provider", listOf(), true),
                    Triple("application", listOf(), true),
                    Triple("manifest", listOf(), true)
                )
            )
            val dex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/orig/MainActivity;")
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc(origPkg, "OrigApp")
            val inputApk = createApkFile(File(tempDir, "orig.apk"), rawManifest, dex, arsc)
            val clonedApk = File(tempDir, "cloned.apk")

            val cloneSpec = com.example.data.apktool.java.BinaryXmlEditorEngine.QuickEditSpec().apply {
                appName = "ClonedApp"
                packageName = clonePkg
                originalPackageName = origPkg
                rewriteAuthoritiesForClone = true
            }
            com.example.data.apktool.java.ApkModOperationsEngine.applyQuickEditAndPackage(
                inputApk, clonedApk, cloneSpec, null, true,
                buildAlignBridge(), buildSignerBridge(keysDir), null
            )

            ZipFile(clonedApk).use { zf ->
                val patchedManifest = zf.getInputStream(zf.getEntry("AndroidManifest.xml")).readBytes()
                val decoded = Aapt2ResourceEngine.decodeBinaryManifest(patchedManifest)
                assertNotNull(decoded)
                val xml = decoded!!.reconstructedXml
                assertEquals(clonePkg, decoded.packageName)
                assertFalse("sharedUserId must be stripped on Clone APK", xml.contains("sharedUserId"))
                assertFalse("sharedUserLabel must be stripped on Clone APK", xml.contains("sharedUserLabel"))
                assertTrue("Custom permission must be rewritten for clone", xml.contains("$clonePkg.PERM_SYNC"))
                assertFalse("Old custom permission must not linger", xml.contains("$origPkg.PERM_SYNC"))
                assertTrue("Relative .MainActivity must expand to $origPkg.MainActivity", xml.contains("$origPkg.MainActivity"))
                assertTrue("Relative .SyncProvider must expand to $origPkg.SyncProvider", xml.contains("$origPkg.SyncProvider"))
                assertTrue(
                    "Semicolon multi-authorities must rewrite all matching segments",
                    xml.contains("$clonePkg.fileprovider;$clonePkg.sync")
                )
            }
            assertTrue(ApkSignerEngine.hasV2SignatureBlock(clonedApk))
            assertTrue(ZipAlignEngine.verifyAlignment(clonedApk).isFullyAligned)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun arscTableMergerPreservesStringStylesAndRemapsCompactEntries() {
        fun encodeUtf8Pool(strings: List<String>, includeOneStyle: Boolean): ByteArray {
            val strOut = ByteArrayOutputStream()
            val strOffsets = IntArray(strings.size)
            for (i in strings.indices) {
                strOffsets[i] = strOut.size()
                val s = strings[i]
                val utf8 = s.toByteArray(StandardCharsets.UTF_8)
                strOut.write(s.length and 0x7F)
                strOut.write(utf8.size and 0x7F)
                strOut.write(utf8)
                strOut.write(0)
            }
            while (strOut.size() % 4 != 0) strOut.write(0)
            val strBytes = strOut.toByteArray()

            val styleCount = if (includeOneStyle) 1 else 0
            val styleOffsetsBytes = styleCount * 4
            // One span: nameIdx=0, firstChar=0, lastChar=2, plus 2 end markers (-1, -1) = 20 bytes
            val styleDataBytes = if (includeOneStyle) {
                java.nio.ByteBuffer.allocate(20).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(0); putInt(0); putInt(2); putInt(-1); putInt(-1)
                }.array()
            } else ByteArray(0)

            val headerSize = 28
            val stringsStart = headerSize + strings.size * 4 + styleOffsetsBytes
            val stylesStart = if (includeOneStyle) (stringsStart + strBytes.size) else 0
            val totalSize = stringsStart + strBytes.size + styleDataBytes.size

            return java.nio.ByteBuffer.allocate(totalSize).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0001)
                putShort(headerSize.toShort())
                putInt(totalSize)
                putInt(strings.size)
                putInt(styleCount)
                putInt(0x0100) // FLAG_UTF8
                putInt(stringsStart)
                putInt(stylesStart)
                strOffsets.forEach { putInt(it) }
                if (includeOneStyle) {
                    putInt(0) // styleOffset[0]
                    put(strBytes)
                    put(styleDataBytes)
                } else {
                    put(strBytes)
                }
            }.array()
        }

        fun buildArscPackageWithType(
            pkgName: String,
            typeNames: List<String>,
            keyNames: List<String>,
            typeId: Int,
            densityDpi: Int,
            compactEntry: Boolean,
            keyIdx: Int,
            valueGlobalIdx: Int
        ): ByteArray {
            val typePool = encodeUtf8Pool(typeNames, false)
            val keyPool = encodeUtf8Pool(keyNames, false)
            val entryBytes = if (compactEntry) {
                val flagsAndType = (0x03 shl 8) or 0x0008 // TYPE_STRING + ENTRY_FLAG_COMPACT
                java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                    putShort(keyIdx.toShort())
                    putShort(flagsAndType.toShort())
                    putInt(valueGlobalIdx)
                }.array()
            } else {
                java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                    putShort(8)
                    putShort(0)
                    putInt(keyIdx)
                    putShort(8)
                    put(0)
                    put(0x03)
                    putInt(valueGlobalIdx)
                }.array()
            }
            val cfgSize = 64
            val typeHeaderSize = 20 + cfgSize
            val entriesStart = typeHeaderSize + 4
            val typeChunkSize = entriesStart + entryBytes.size
            val typeChunk = java.nio.ByteBuffer.allocate(typeChunkSize).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0201)
                putShort(typeHeaderSize.toShort())
                putInt(typeChunkSize)
                put(typeId.toByte()); put(0); putShort(0)
                putInt(1) // entryCount
                putInt(entriesStart)
                putInt(cfgSize)
                position(20 + 16)
                putShort(densityDpi.toShort())
                position(typeHeaderSize)
                putInt(0) // entry offset 0
                put(entryBytes)
            }.array()

            val pkgHeaderSize = 288
            val typeStringsOff = pkgHeaderSize
            val keyStringsOff = typeStringsOff + typePool.size
            val pkgSize = keyStringsOff + keyPool.size + typeChunk.size
            return java.nio.ByteBuffer.allocate(pkgSize).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0200)
                putShort(pkgHeaderSize.toShort())
                putInt(pkgSize)
                putInt(0x7f)
                val utf16Name = pkgName.toByteArray(StandardCharsets.UTF_16LE)
                put(utf16Name, 0, minOf(256, utf16Name.size))
                position(268)
                putInt(typeStringsOff)
                putInt(typeNames.size)
                putInt(keyStringsOff)
                putInt(keyNames.size)
                position(typeStringsOff)
                put(typePool)
                put(keyPool)
                put(typeChunk)
            }.array()
        }

        fun wrapResTable(globalPool: ByteArray, pkgChunk: ByteArray): ByteArray {
            val totalSize = 12 + globalPool.size + pkgChunk.size
            return java.nio.ByteBuffer.allocate(totalSize).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0002)
                putShort(12)
                putInt(totalSize)
                putInt(1)
                put(globalPool)
                put(pkgChunk)
            }.array()
        }

        val baseGlobal = encodeUtf8Pool(listOf("b", "BaseStyledApp"), includeOneStyle = true)
        val basePkg = buildArscPackageWithType(
            pkgName = "com.tkofficial.compact",
            typeNames = listOf("raw"),
            keyNames = listOf("base_item"),
            typeId = 1,
            densityDpi = 160,
            compactEntry = false,
            keyIdx = 0,
            valueGlobalIdx = 1
        )
        val baseArsc = wrapResTable(baseGlobal, basePkg)

        val splitGlobal = encodeUtf8Pool(listOf("res/raw/compact_split.json"), includeOneStyle = false)
        val splitPkg = buildArscPackageWithType(
            pkgName = "com.tkofficial.compact",
            typeNames = listOf("raw"),
            keyNames = listOf("compact_split_key"),
            typeId = 1,
            densityDpi = 480,
            compactEntry = true,
            keyIdx = 0,
            valueGlobalIdx = 0
        )
        val splitArsc = wrapResTable(splitGlobal, splitPkg)

        val notes = mutableListOf<String>()
        val mergeRes = com.example.data.apktool.java.ArscTableMerger.merge(baseArsc, listOf(splitArsc), notes)
        assertEquals(1, mergeRes.mergedTypeChunks)
        assertTrue(mergeRes.appendedStrings >= 1)

        // Verify global string pool header invariants after styleCount > 0 append serialization
        val mergedBb = java.nio.ByteBuffer.wrap(mergeRes.mergedArsc).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val poolOffset = 12
        val poolSize = mergedBb.getInt(poolOffset + 4)
        val stringCount = mergedBb.getInt(poolOffset + 8)
        val styleCount = mergedBb.getInt(poolOffset + 12)
        val stringsStart = mergedBb.getInt(poolOffset + 20)
        val stylesStart = mergedBb.getInt(poolOffset + 24)
        assertEquals(3, stringCount)
        assertEquals(1, styleCount)
        assertEquals(28 + stringCount * 4 + styleCount * 4, stringsStart)
        assertTrue("stylesStart ($stylesStart) must sit past stringsStart ($stringsStart) and inside pool ($poolSize)",
            stylesStart in (stringsStart + 1) until poolSize)

        // Verify base styled entry still intact and split compact entry resolves to appended string
        val resolved = com.example.data.apktool.java.ArscTableMerger.resolveResourcePath(mergeRes.mergedArsc, 0x7f010000)
        assertTrue("Resolved resource path must keep valid string ($resolved)",
            resolved == "BaseStyledApp" || resolved == "res/raw/compact_split.json")
    }

    @Test
    fun antiSplitInspectFiltersSingleAbiDpiAndPreservesAlignedStoredSoWhenExtractNativeLibsFalse() {
        val tempDir = createTempDirectory("tk_antisplit_abi_so").toFile()
        try {
            val workDir = File(tempDir, "work").apply { mkdirs() }
            val keysDir = File(tempDir, "keys").apply { mkdirs() }
            val pkg = "com.tkofficial.nativelibs"
            val baseManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="$pkg"
                    android:versionCode="5"
                    android:versionName="1.5.0"
                    android:isSplitRequired="true">
                    <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="36" />
                    <application android:label="NativeLibsApp" android:extractNativeLibs="false">
                        <activity android:name=".MainActivity" android:exported="true" />
                    </application>
                </manifest>
                """.trimIndent().trimStart()
            )
            val splitManifest = Aapt2ResourceEngine.compileXmlToBinaryAxml(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="$pkg"
                    android:versionCode="5"
                    android:split="config.arm64_v8a">
                </manifest>
                """.trimIndent().trimStart()
            )
            val dex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/nativelibs/MainActivity;")
            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc(pkg, "NativeLibsApp")
            val soPayload = ByteArray(8192) { (it and 0xFF).toByte() }.apply {
                this[0] = 0x7F; this[1] = 'E'.code.toByte(); this[2] = 'L'.code.toByte(); this[3] = 'F'.code.toByte()
            }

            val baseApk = createApkFile(File(tempDir, "base.apk"), baseManifest, dex, arsc)
            val arm64 = createApkFile(File(tempDir, "split_config.arm64_v8a.apk"), splitManifest, null, null,
                mapOf("lib/arm64-v8a/libcore.so" to (soPayload to true)))
            val armeabi = createApkFile(File(tempDir, "split_config.armeabi_v7a.apk"), splitManifest, null, null,
                mapOf("lib/armeabi-v7a/libcore.so" to (soPayload to true)))
            val xhdpi = createApkFile(File(tempDir, "split_config.xhdpi.apk"), splitManifest, null, null,
                mapOf("res/drawable-xhdpi/a.png" to (byteArrayOf(1, 2, 3, 4) to true)))
            val xxhdpi = createApkFile(File(tempDir, "split_config.xxhdpi.apk"), splitManifest, null, null,
                mapOf("res/drawable-xxhdpi/a.png" to (byteArrayOf(5, 6, 7, 8) to true)))

            val bundle = File(tempDir, "device_filter.apks")
            ZipOutputStream(FileOutputStream(bundle)).use { zos ->
                listOf(baseApk, arm64, armeabi, xhdpi, xxhdpi).forEach { f ->
                    zos.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }

            val inspected = com.example.data.apktool.java.ApkModOperationsEngine.inspectSplitBundleModules(bundle)
            val matchedAbiSplits = inspected.filter { !it.isBase && it.abiTag.isNotEmpty() && it.matchesDevice }
            val matchedDpiSplits = inspected.filter { !it.isBase && it.densityTag.isNotEmpty() && it.matchesDevice }
            assertTrue("At most 1 ABI split should match device, got $matchedAbiSplits", matchedAbiSplits.size <= 1)
            assertTrue("At most 1 DPI split should match device, got $matchedDpiSplits", matchedDpiSplits.size <= 1)

            // Explicitly merging base + arm64 with extractNativeLibs="false" must keep .so STORED and 4KB-aligned
            val outApk = File(tempDir, "merged_nativelibs.apk")
            val res = AntiSplitMergeEngine.mergeBundleArchive(
                bundle, workDir, outApk, true,
                setOf("base.apk", "split_config.arm64_v8a.apk"), false,
                buildAlignBridge(), buildSignerBridge(keysDir), null
            )
            assertTrue(res.isZipAligned)
            assertTrue(res.isSigned)
            assertTrue(ZipAlignEngine.verifyAlignment(outApk).isFullyAligned)
            ZipFile(outApk).use { zf ->
                val soEntry = zf.getEntry("lib/arm64-v8a/libcore.so")
                assertNotNull(soEntry)
                assertEquals(
                    "With extractNativeLibs=\"false\" and no re-enable flag, .so should remain STORED",
                    ZipEntry.STORED,
                    soEntry.method
                )
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun backupRepositoryEnforcesProjectMismatchAndRestoresStudioBundle() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val tempDir = createTempDirectory("tk_backup_bundle").toFile()
        try {
            val projADir = File(tempDir, "projA").apply { mkdirs() }
            File(projADir, "index.html").writeText("<h1>Project A</h1>")
            val projA = com.example.model.ProjectMetadata(
                id = "proj_a",
                name = "ProjA",
                directoryPath = projADir.absolutePath,
                type = com.example.model.ProjectType.WEB_APP,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 20L,
                fileCount = 1,
                entryFile = "index.html",
                packageId = "com.tkofficial.proja"
            )
            val projBDir = File(tempDir, "projB").apply { mkdirs() }
            File(projBDir, "index.html").writeText("<h1>Project B</h1>")
            val projB = projA.copy(id = "proj_b", name = "ProjB", directoryPath = projBDir.absolutePath)

            val backupRepo = com.example.data.BackupRepository(ctx)
            val workspaceRepo = com.example.data.ProjectWorkspaceRepository(ctx)
            val snapA = runBlocking { backupRepo.createSnapshot(projA, "Snap A") }.getOrThrow()

            // Mismatch project restore must fail cleanly
            val mismatchRestore = runBlocking { backupRepo.restoreSnapshot(snapA, projB) }
            assertTrue("Restoring ProjA snapshot over ProjB must be rejected", mismatchRestore.isFailure)

            // Full Studio bundle snapshot + inspect + restoreStudioBundle
            val bundleSnap = runBlocking {
                backupRepo.createStudioBundleSnapshot(
                    projects = listOf(projA, projB),
                    settingsJson = "{\"theme\":\"CYBER_BLUE\"}",
                    label = "Studio Full"
                )
            }.getOrThrow()
            assertNull(bundleSnap.projectId)

            val summary = runBlocking { backupRepo.inspectBundleSummary(bundleSnap) }.getOrThrow()
            assertTrue("Summary must mention studio_settings.json", summary.any { it.contains("studio_settings.json") })
            assertTrue("Summary must list both projects", summary.count { it.contains("Project '") } == 2)

            val mismatchDirectBundle = runBlocking { backupRepo.restoreSnapshot(bundleSnap, projA) }
            assertTrue("Direct restoreSnapshot on multi-project bundle must fail", mismatchDirectBundle.isFailure)

            val restoredTuple = runBlocking {
                backupRepo.restoreStudioBundle(bundleSnap, null, workspaceRepo)
            }.getOrThrow()
            assertEquals(2, restoredTuple.first)
            assertEquals(2, restoredTuple.second)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}



