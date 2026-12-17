package com.example

import com.example.data.Aapt2ResourceEngine
import com.example.data.AndroidSdkRegistryEngine
import com.example.data.ApkSignerEngine
import com.example.data.ApkToolRepository
import com.example.data.BuildVerificationUtils
import com.example.data.DexToolkitEngine
import com.example.data.KotlinSourceAnalyzerEngine
import com.example.data.KotlinUiAstCompilerEngine
import com.example.data.UtilityToolsEngine
import com.example.data.WebToApkWrapperEngine
import com.example.data.ZipAlignEngine
import com.example.model.AppSettingsState
import com.example.model.BuildConfigSpec
import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import com.example.ui.theme.ThemeBrightnessMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

class ToolchainEnginesTest {

    @Test
    fun zipAlignEngineAlignsStoredAssetsAnd4KbNativeLibrariesAfterDeflatedEntries() {
        val dir = createTempDirectory("tk_zipalign_engine").toFile()
        try {
            val rawApk = File(dir, "raw.apk")
            val assetBytes = "ASSET_BYTES_UNALIGNED".toByteArray(StandardCharsets.UTF_8)
            val soBytes = "ELF_SO_LIB_BYTES_12345".toByteArray(StandardCharsets.UTF_8)

            ZipOutputStream(FileOutputStream(rawApk)).use { zos ->
                zos.putNextEntry(ZipEntry("classes.dex").apply { method = ZipEntry.DEFLATED })
                zos.write("deflated-dex-payload-hello".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/data.bin").apply {
                    method = ZipEntry.STORED
                    size = assetBytes.size.toLong()
                    compressedSize = assetBytes.size.toLong()
                    crc = CRC32().apply { update(assetBytes) }.value
                })
                zos.write(assetBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("lib/arm64-v8a/libnative.so").apply {
                    method = ZipEntry.STORED
                    size = soBytes.size.toLong()
                    compressedSize = soBytes.size.toLong()
                    crc = CRC32().apply { update(soBytes) }.value
                })
                zos.write(soBytes)
                zos.closeEntry()
            }

            val alignedApk = File(dir, "aligned.apk")
            val report = ZipAlignEngine.alignZipOrApk(rawApk, alignedApk).getOrThrow()
            assertTrue("Expected fully aligned APK: ${report.unalignedEntries}", report.isFullyAligned)
            assertEquals(2, report.storedEntries)
            assertEquals(3, report.totalEntries)

            val inspectMap = ApkToolRepository.inspectZipArchiveAlignment(alignedApk)
            assertEquals(true, inspectMap["classes.dex"])
            assertEquals(true, inspectMap["assets/data.bin"])
            assertEquals(true, inspectMap["lib/arm64-v8a/libnative.so"])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun apkSignerEngineSignsWithBothEcAndRsaApplyingV1JarAndV2Block() {
        val dir = createTempDirectory("tk_apksigner").toFile()
        try {
            val unsignedApk = File(dir, "unsigned.apk")
            val asset = "hello-world".toByteArray(StandardCharsets.UTF_8)
            ZipOutputStream(FileOutputStream(unsignedApk)).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml").apply { method = ZipEntry.DEFLATED })
                zos.write("<manifest package=\"com.tkofficial.demo\"/>".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("res/raw/sample.txt").apply {
                    method = ZipEntry.STORED
                    size = asset.size.toLong()
                    compressedSize = asset.size.toLong()
                    crc = CRC32().apply { update(asset) }.value
                })
                zos.write(asset)
                zos.closeEntry()
            }

            for (alg in listOf("EC", "RSA")) {
                val kp = ApkSignerEngine.generateQuickDevKeyPair(alg)
                val signed = File(dir, "signed_${alg.lowercase()}.apk")
                val summary = ApkSignerEngine.signApk(unsignedApk, signed, kp.private, kp.public).getOrThrow()
                assertTrue(summary.schemesApplied.any { it.contains("v1") })
                assertTrue(summary.schemesApplied.any { it.contains("v2") })
                assertTrue("Signed APK should remain zipaligned", summary.isZipAligned)

                ZipFile(signed).use { zf ->
                    assertNotNull(zf.getEntry("META-INF/MANIFEST.MF"))
                    assertNotNull(zf.getEntry("META-INF/TKSTUDIO.SF"))
                    val certEntryName = if (alg == "EC") "META-INF/TKSTUDIO.EC" else "META-INF/TKSTUDIO.RSA"
                    val certEntry = zf.getEntry(certEntryName)
                    assertNotNull("Expected $certEntryName", certEntry)
                    val blob = zf.getInputStream(certEntry).use { it.readBytes() }
                    val cf = CertificateFactory.getInstance("X.509")
                    val certs = cf.generateCertificates(ByteArrayInputStream(blob))
                    assertEquals(1, certs.size)
                    val x509 = certs.first() as X509Certificate
                    x509.verify(kp.public)
                }

                assertTrue("Expected APK Sig Block 42 magic", signed.readBytes().decodeToString().contains("APK Sig Block 42"))
            }

            val keysDir = File(dir, "keys")
            val (firstKp, firstFp) = ApkSignerEngine.loadOrCreatePersistentDebugKeyPair(keysDir)
            val (secondKp, secondFp) = ApkSignerEngine.loadOrCreatePersistentDebugKeyPair(keysDir)
            assertTrue("Persistent debug key pair should be reused", firstKp.public.encoded.contentEquals(secondKp.public.encoded))
            assertEquals(firstFp, secondFp)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aapt2ResourceEngineCompilesDecodesAxmlBuildsArscAndLintsResources() {
        val dir = createTempDirectory("tk_aapt2").toFile()
        try {
            val xml = """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                    package="com.tkofficial.sample"
                    android:versionCode="42"
                    android:versionName="1.4.2">
                    <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="36" />
                    <uses-permission android:name="android.permission.INTERNET" />
                    <application android:label="SampleApp" android:usesCleartextTraffic="false">
                        <activity android:name=".MainActivity" android:exported="true" />
                    </application>
                </manifest>
            """.trimIndent()

            val axml = Aapt2ResourceEngine.compileXmlToBinaryAxml(xml)
            val decoded = Aapt2ResourceEngine.decodeBinaryManifest(axml)
            assertNotNull(decoded)
            assertEquals("com.tkofficial.sample", decoded?.packageName)
            assertEquals("1.4.2", decoded?.versionName)
            assertEquals(42L, decoded?.versionCode)
            assertEquals(24, decoded?.minSdk)
            assertEquals(36, decoded?.targetSdk)
            assertTrue(decoded?.permissions?.contains("android.permission.INTERNET") == true)
            assertTrue(decoded?.activities?.contains(".MainActivity") == true)

            val arsc = Aapt2ResourceEngine.buildMinimalResourcesArsc("com.tkofficial.sample", "SampleApp")
            val arscType = ByteBuffer.wrap(arsc).order(ByteOrder.LITTLE_ENDIAN).getShort(0).toInt() and 0xFFFF
            assertEquals(0x0002, arscType)
            assertTrue(arsc.size > 300)

            val resDrawable = File(dir, "app/src/main/res/drawable").apply { mkdirs() }
            File(resDrawable, "good_icon.png").writeBytes(byteArrayOf(1, 2, 3))
            File(resDrawable, "card_bg.9.png").writeBytes(byteArrayOf(1, 2, 3))
            File(dir, "app/build/res/drawable").apply { mkdirs() }
            File(dir, "app/build/res/drawable/Ignored-Build-File.png").writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(Aapt2ResourceEngine.lintResourcesInDirectory(dir).isEmpty())

            File(resDrawable, "Bad-Icon.png").writeBytes(byteArrayOf(1, 2, 3))
            val lintIssues = Aapt2ResourceEngine.lintResourcesInDirectory(dir)
            assertEquals(1, lintIssues.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fullWebApkPassesRealAndroidSdkToolsVerification() {
        var cursor: File? = File(".").canonicalFile
        var assetsDir: File? = null
        while (cursor != null) {
            val candidate = File(cursor, "app/src/main/assets/webwrapper")
            if (candidate.isDirectory) {
                assetsDir = candidate
                break
            }
            cursor = cursor.parentFile
        }
        assertNotNull("Expected app/src/main/assets/webwrapper directory", assetsDir)
        val dexBytes = File(assetsDir, "classes.dex").readBytes()
        val iconBytes = File(assetsDir, "ic_launcher.png").readBytes()
        assertTrue(DexToolkitEngine.inspectDexBytes(dexBytes).isValid)

        val dir = createTempDirectory("tk_real_apk_verify").toFile()
        try {
            val cfg = BuildConfigSpec(
                appName = "My Web Store",
                packageId = "com.tkofficial.mywebstore",
                versionName = "2.1.0",
                versionCode = 21,
                minSdk = 24,
                targetSdk = 36,
                orientation = "portrait"
            )
            val manifestXml = WebToApkWrapperEngine.generateApkManifestXml(
                cfg,
                listOf("android.permission.INTERNET")
            )
            val axmlBytes = Aapt2ResourceEngine.compileXmlToBinaryAxml(manifestXml)
            val decoded = Aapt2ResourceEngine.decodeBinaryManifest(axmlBytes)
            assertNotNull(decoded)
            assertEquals("com.tkofficial.mywebstore", decoded?.packageName)
            assertEquals(21L, decoded?.versionCode)
            assertEquals("2.1.0", decoded?.versionName)
            assertEquals(24, decoded?.minSdk)
            assertEquals(36, decoded?.targetSdk)
            assertTrue(decoded?.activities?.contains("com.tkofficial.webwrapper.WebWrapperActivity") == true)

            val arscBytes = Aapt2ResourceEngine.buildMinimalResourcesArsc(cfg.packageId, cfg.appName)
            val wrapperCfgBytes = WebToApkWrapperEngine.generateWrapperConfigJson(
                cfg,
                listOf("android.permission.INTERNET"),
                "index.html"
            ).toByteArray(StandardCharsets.UTF_8)

            val unsignedApk = File(dir, "unsigned.apk")
            ZipOutputStream(FileOutputStream(unsignedApk)).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml").apply { method = ZipEntry.DEFLATED })
                zos.write(axmlBytes)
                zos.closeEntry()

                // resources.arsc MUST be STORED (uncompressed) for Android 11+ (targetSdk >= 30)
                zos.putNextEntry(ZipEntry("resources.arsc").apply {
                    method = ZipEntry.STORED
                    size = arscBytes.size.toLong()
                    compressedSize = arscBytes.size.toLong()
                    crc = CRC32().apply { update(arscBytes) }.value
                })
                zos.write(arscBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("res/mipmap-xxxhdpi-v4/ic_launcher.png").apply {
                    method = ZipEntry.STORED
                    size = iconBytes.size.toLong()
                    compressedSize = iconBytes.size.toLong()
                    crc = CRC32().apply { update(iconBytes) }.value
                })
                zos.write(iconBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("classes.dex").apply { method = ZipEntry.DEFLATED })
                zos.write(dexBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/tk_wrapper_config.json").apply { method = ZipEntry.DEFLATED })
                zos.write(wrapperCfgBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/index.html").apply { method = ZipEntry.DEFLATED })
                zos.write("<!doctype html><html><body><h1>Hello TK</h1></body></html>".toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }

            val kp = ApkSignerEngine.generateQuickDevKeyPair("EC")
            val signedApk = File(dir, "signed.apk")
            val signSummary = ApkSignerEngine.signApk(unsignedApk, signedApk, kp.private, kp.public).getOrThrow()
            assertTrue("Signed APK should be zipaligned", signSummary.isZipAligned)

            val sdkBuildTools = File("/opt/android/sdk/build-tools/36.0.0")
            if (sdkBuildTools.isDirectory) {
                fun execTool(vararg cmd: String): Pair<Int, String> {
                    val proc = ProcessBuilder(*cmd).redirectErrorStream(true).start()
                    val out = proc.inputStream.bufferedReader().readText()
                    val code = proc.waitFor()
                    return code to out
                }

                val (aaptCode, aaptOut) = execTool(
                    File(sdkBuildTools, "aapt2").absolutePath,
                    "dump", "badging", signedApk.absolutePath
                )
                assertEquals("aapt2 dump badging failed:\n$aaptOut", 0, aaptCode)
                assertTrue("Expected package in aapt2 output:\n$aaptOut", aaptOut.contains("name='com.tkofficial.mywebstore'"))
                assertTrue("Expected label in aapt2 output:\n$aaptOut", aaptOut.contains("application-label:'My Web Store'"))
                assertTrue("Expected launchable activity in aapt2 output:\n$aaptOut", aaptOut.contains("com.tkofficial.webwrapper.WebWrapperActivity"))

                val (xmlCode, xmlTree) = execTool(
                    File(sdkBuildTools, "aapt2").absolutePath,
                    "dump", "xmltree", signedApk.absolutePath, "--file", "AndroidManifest.xml"
                )
                assertEquals("aapt2 dump xmltree failed:\n$xmlTree", 0, xmlCode)
                assertTrue("Expected NoActionBar framework theme ref 0x01030129:\n$xmlTree", xmlTree.contains("0x01030129"))

                val (alignCode, alignOut) = execTool(
                    File(sdkBuildTools, "zipalign").absolutePath,
                    "-c", "-v", "4", signedApk.absolutePath
                )
                assertEquals("zipalign -c -v 4 failed:\n$alignOut", 0, alignCode)

                val (sigCode, sigOut) = execTool(
                    File(sdkBuildTools, "apksigner").absolutePath,
                    "verify", "--min-sdk-version", "21", "--verbose", signedApk.absolutePath
                )
                assertEquals("apksigner verify failed:\n$sigOut", 0, sigCode)
                assertTrue("Expected v1 verified:\n$sigOut", sigOut.contains("Verified using v1 scheme (JAR signing): true"))
                assertTrue("Expected v2 verified:\n$sigOut", sigOut.contains("Verified using v2 scheme (APK Signature Scheme v2): true"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun dexToolkitEngineBuildsValidDexAndDetectsCorruption() {
        val dex = DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/tkstudio/Demo;")
        val ok = DexToolkitEngine.inspectDexBytes(dex)
        assertTrue(ok.isValid)
        assertEquals("035", ok.dexVersion)
        assertTrue(ok.checksumValid)
        assertTrue(ok.sha1Valid)
        assertEquals(1, ok.classCount)

        val corrupted = dex.copyOf().apply { this[size - 1] = (this[size - 1].toInt() xor 0xFF).toByte() }
        val bad = DexToolkitEngine.inspectDexBytes(corrupted)
        assertFalse(bad.isValid)
        assertFalse(bad.checksumValid)
        assertFalse(bad.sha1Valid)
    }

    @Test
    fun kotlinSourceAnalyzerHandlesNestedCommentsRawStringsAndSyntaxErrors() {
        val validSource = """
            package com.tkofficial.demo
            import androidx.compose.runtime.Composable

            /* outer /* nested {[( */ still comment */
            @Composable
            fun DemoCard() {
                val raw = ${'"'}${'"'}${'"'}unclosed { brace in raw string${'"'}${'"'}${'"'}
                val s = "escaped quote \" and brace } inside string"
                val tpl = "Hello ${'$'}{raw.ifBlank { "Guest" }}!"
            }
        """.trimIndent()

        val validRes = KotlinSourceAnalyzerEngine.analyzeSource("DemoCard.kt", validSource)
        assertFalse("Unexpected syntax error: ${validRes.diagnostics}", validRes.hasErrors)
        assertEquals("com.tkofficial.demo", validRes.packageName)
        assertTrue(validRes.declaredSymbols.contains("DemoCard"))

        val brokenSource = """
            package com.tkofficial.demo
            fun Broken() {
                val list = listOf(1, 2, 3
            }
        """.trimIndent()
        val errRes = KotlinSourceAnalyzerEngine.analyzeSource("Broken.kt", brokenSource)
        assertTrue(errRes.hasErrors)
        assertTrue(errRes.diagnostics.any { it.severity == "ERROR" })
    }

    @Test
    fun sdkRegistryUtilitiesAndDefaultDarkThemeAreValid() {
        val internet = AndroidSdkRegistryEngine.lookupPermission("android.permission.INTERNET")
        assertNotNull(internet)
        assertFalse(internet!!.playPolicyRestricted)

        val broadStorage = AndroidSdkRegistryEngine.lookupPermission("android.permission.READ_EXTERNAL_STORAGE")
        assertNotNull(broadStorage)
        assertTrue(broadStorage!!.playPolicyRestricted)

        val deprecated = AndroidSdkRegistryEngine.scanDeprecatedApisInSource("Legacy.kt", "class Legacy : AsyncTask<Void, Void, Void>()")
        assertTrue(deprecated.any { it.contains("AsyncTask") })

        val b64 = UtilityToolsEngine.base64Encode("TK Studio")
        assertEquals("TK Studio", UtilityToolsEngine.base64Decode(b64).getOrThrow())

        val shortHex = UtilityToolsEngine.convertHexColor("#0af").getOrThrow()
        assertTrue(shortHex.contains("#FF00AAFF"))
        val alphaHex = UtilityToolsEngine.convertHexColor("0x80112233").getOrThrow()
        assertTrue(alphaHex.contains("#80112233"))

        // Default theme must be Cyber Blue dark (DARK)
        assertEquals(ThemeBrightnessMode.DARK, AppSettingsState().brightnessMode)
    }

    @Test
    fun customLogoAndDarkThemeAssetsAreConfiguredCorrectly() {
        var cursor: File? = File(".").canonicalFile
        var resDir: File? = null
        while (cursor != null) {
            val candidate = File(cursor, "app/src/main/res")
            if (candidate.isDirectory) {
                resDir = candidate
                break
            }
            cursor = cursor.parentFile
        }
        assertNotNull("Expected app/src/main/res directory", resDir)
        val res = resDir!!

        fun assertValidPngHeader(file: File) {
            assertTrue("Missing PNG: ${file.absolutePath}", file.isFile)
            val hdr = file.inputStream().use { ins -> ByteArray(8).also { ins.read(it) } }
            val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            assertTrue("Invalid PNG signature in ${file.name}", hdr.contentEquals(pngMagic))
        }

        assertValidPngHeader(File(res, "drawable/tk_studio_logo.png"))
        assertValidPngHeader(File(res, "drawable/tk_studio_logo_fg.png"))
        val bgXml = File(res, "drawable/ic_launcher_background.xml").readText()
        assertTrue(bgXml.contains("#0C1524"))
        val fgXml = File(res, "drawable/ic_launcher_foreground.xml").readText()
        assertTrue(fgXml.contains("@drawable/tk_studio_logo_fg"))
        assertTrue(fgXml.contains("76dp"))
        assertTrue(File(res, "drawable/ic_launcher_monochrome.xml").isFile)

        listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi").forEach { density ->
            val dir = File(res, "mipmap-$density")
            assertValidPngHeader(File(dir, "ic_launcher.png"))
            assertValidPngHeader(File(dir, "ic_launcher_round.png"))
            assertFalse(File(dir, "ic_launcher.webp").exists())
            assertFalse(File(dir, "ic_launcher_round.webp").exists())
        }

        val themesXml = File(res, "values/themes.xml").readText()
        assertTrue(themesXml.contains("android:Theme.DeviceDefault.NoActionBar"))
        assertFalse(themesXml.contains("DeviceDefault.Light"))
    }

    @Test
    fun nativeUiAstCompilerAndNativeRuntimeDexBuildRealApk() {
        var cursor: File? = File(".").canonicalFile
        var assetsRoot: File? = null
        while (cursor != null) {
            val candidate = File(cursor, "app/src/main/assets")
            if (candidate.isDirectory) {
                assetsRoot = candidate
                break
            }
            cursor = cursor.parentFile
        }
        assertNotNull("Expected app/src/main/assets directory", assetsRoot)
        val nativeDexBytes = File(assetsRoot, "nativeruntime/classes.dex").readBytes()
        val iconBytes = File(assetsRoot, "webwrapper/ic_launcher.png").readBytes()
        val dexInfo = DexToolkitEngine.inspectDexBytes(nativeDexBytes)
        assertTrue("Expected valid NativeApp DEX", dexInfo.isValid)
        assertTrue("Expected NativeApp methods in DEX", dexInfo.methodCount > 5)

        val dir = createTempDirectory("tk_native_ast_apk").toFile()
        try {
            // 1. Kotlin/Compose + Manifest project compiles into interactive UI AST + real APK
            val ktDir = File(dir, "kotlin_proj").apply { mkdirs() }
            File(ktDir, "AndroidManifest.xml").writeText(
                """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.tkofficial.vipdemo">
                    <uses-permission android:name="android.permission.CAMERA"/>
                </manifest>
                """.trimIndent()
            )
            File(ktDir, "MainActivity.kt").writeText(
                """
                package com.tkofficial.vipdemo
                import android.widget.Toast
                fun HomeScreen() {
                    Text("VIP Store Dashboard")
                    OutlinedTextField(value = "", onValueChange = {}, label = { Text("Search SKU") })
                    Switch(checked = true, onCheckedChange = {})
                    Button(onClick = { Toast.makeText(ctx, "Order Placed", Toast.LENGTH_SHORT).show() }) {
                        Text("Place Order")
                    }
                }
                """.trimIndent()
            )
            val ktMeta = ProjectMetadata(
                id = "nat1",
                name = "VipDemo",
                directoryPath = ktDir.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 256L,
                fileCount = 2,
                entryFile = "MainActivity.kt",
                packageId = "com.tkofficial.vipdemo"
            )
            val cfg = BuildConfigSpec(
                appName = "Vip Store App",
                packageId = "com.tkofficial.vipdemo",
                versionName = "1.2.0",
                versionCode = 12
            )
            val compileRes = KotlinUiAstCompilerEngine.compileProject(ktDir, ktMeta, cfg)
            assertTrue(compileRes.syntaxErrors.isEmpty())
            assertTrue(compileRes.declaredSymbols.contains("HomeScreen"))
            assertTrue(compileRes.nodes.any { it.kind == "button" && it.text == "Place Order" })
            assertTrue(compileRes.nodes.any { it.kind == "input" })
            assertTrue(compileRes.nodes.any { it.kind == "switch" })
            assertTrue(compileRes.suggestedPermissions.contains("android.permission.CAMERA"))

            val axmlBytes = Aapt2ResourceEngine.compileXmlToBinaryAxml(compileRes.generatedApkManifestXml)
            val arscBytes = Aapt2ResourceEngine.buildMinimalResourcesArsc(compileRes.effectivePackageId, compileRes.effectiveAppName)
            val uiJsonBytes = compileRes.configJson.toByteArray(StandardCharsets.UTF_8)

            val unsignedApk = File(dir, "native_unsigned.apk")
            ZipOutputStream(FileOutputStream(unsignedApk)).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml").apply { method = ZipEntry.DEFLATED })
                zos.write(axmlBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("resources.arsc").apply {
                    method = ZipEntry.STORED
                    size = arscBytes.size.toLong()
                    compressedSize = arscBytes.size.toLong()
                    crc = CRC32().apply { update(arscBytes) }.value
                })
                zos.write(arscBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("res/mipmap-xxxhdpi-v4/ic_launcher.png").apply {
                    method = ZipEntry.STORED
                    size = iconBytes.size.toLong()
                    compressedSize = iconBytes.size.toLong()
                    crc = CRC32().apply { update(iconBytes) }.value
                })
                zos.write(iconBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("classes.dex").apply { method = ZipEntry.DEFLATED })
                zos.write(nativeDexBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/tk_native_ui.json").apply { method = ZipEntry.DEFLATED })
                zos.write(uiJsonBytes)
                zos.closeEntry()
            }

            val kp = ApkSignerEngine.generateQuickDevKeyPair("EC")
            val signedApk = File(dir, "native_signed.apk")
            val signSummary = ApkSignerEngine.signApk(unsignedApk, signedApk, kp.private, kp.public).getOrThrow()
            assertTrue(signSummary.isZipAligned)

            val sdkBuildTools = File("/opt/android/sdk/build-tools/36.0.0")
            if (sdkBuildTools.isDirectory) {
                fun execTool(vararg cmd: String): Pair<Int, String> {
                    val proc = ProcessBuilder(*cmd).redirectErrorStream(true).start()
                    val out = proc.inputStream.bufferedReader().readText()
                    val code = proc.waitFor()
                    return code to out
                }
                val (aaptCode, aaptOut) = execTool(
                    File(sdkBuildTools, "aapt2").absolutePath,
                    "dump", "badging", signedApk.absolutePath
                )
                assertEquals("aapt2 dump badging failed:\n$aaptOut", 0, aaptCode)
                assertTrue("Expected package in aapt2 output:\n$aaptOut", aaptOut.contains("name='com.tkofficial.vipdemo'"))
                assertTrue("Expected NativeAppActivity in aapt2 output:\n$aaptOut", aaptOut.contains("com.tkofficial.nativeruntime.NativeAppActivity"))

                val (sigCode, sigOut) = execTool(
                    File(sdkBuildTools, "apksigner").absolutePath,
                    "verify", "--min-sdk-version", "21", "--verbose", signedApk.absolutePath
                )
                assertEquals("apksigner verify failed:\n$sigOut", 0, sigCode)
            }

            // 2. Blank workspace fallback also builds real UI AST nodes & finds nested HTML when present
            val blankDir = File(dir, "blank_proj").apply { mkdirs() }
            File(blankDir, "README.md").writeText("Store workspace documentation")
            val blankMeta = ktMeta.copy(id = "blank1", name = "TKS_tore_app", directoryPath = blankDir.absolutePath, type = ProjectType.BLANK, entryFile = "README.md")
            val blankCompile = KotlinUiAstCompilerEngine.compileProject(blankDir, blankMeta, cfg.copy(packageId = "com.tkofficial.blankapp"))
            assertTrue("Expected structured fallback UI nodes for blank workspace", blankCompile.nodes.any { it.kind == "button" })

            val nestedHtmlDir = File(dir, "nested_html/subsite").apply { mkdirs() }
            File(nestedHtmlDir, "home.html").writeText("<html><body><h1>Nested</h1></body></html>")
            val resolvedHtml = WebToApkWrapperEngine.resolveHtmlEntryFile(File(dir, "nested_html"), "main.txt")
            assertNotNull("Expected recursive nested HTML entry resolution", resolvedHtml)
            assertEquals("subsite/home.html", resolvedHtml!!.relativeTo(File(dir, "nested_html")).path.replace(File.separatorChar, '/'))

            // 3. Ignored build cache folders must exclude generated directories while keeping root/module Gradle scripts
            assertTrue(BuildVerificationUtils.isIgnoredSourcePath("app/build/intermediates/classes.dex"))
            assertTrue(BuildVerificationUtils.isIgnoredSourcePath(".gradle/8.9/gc.properties"))
            assertFalse(BuildVerificationUtils.isIgnoredSourcePath("build.gradle.kts"))
            assertFalse(BuildVerificationUtils.isIgnoredSourcePath("app/build.gradle.kts"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun largeCentralDirectoryV2SigCheckGradleMetadataAndNextJsResolutionWork() {
        val dir = createTempDirectory("tk_large_cd_v2").toFile()
        try {
            // 1. APK with >160 entries (Central Directory >> 1 KB) still passes ApkSignerEngine.hasV2SignatureBlock + SDK tools
            val unsignedLarge = File(dir, "large_unsigned.apk")
            ZipOutputStream(FileOutputStream(unsignedLarge)).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml").apply { method = ZipEntry.DEFLATED })
                zos.write(Aapt2ResourceEngine.compileXmlToBinaryAxml("""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.tkofficial.largecd"><application android:label="LargeCd"/></manifest>"""))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("classes.dex").apply { method = ZipEntry.DEFLATED })
                zos.write(DexToolkitEngine.buildMinimalValidDex("Lcom/tkofficial/largecd/Main;"))
                zos.closeEntry()
                for (i in 1..180) {
                    zos.putNextEntry(ZipEntry("assets/chunks/chunk_module_very_long_filename_$i.js").apply { method = ZipEntry.DEFLATED })
                    zos.write("console.log($i);".toByteArray())
                    zos.closeEntry()
                }
            }
            val kp = ApkSignerEngine.generateQuickDevKeyPair("EC")
            val signedLarge = File(dir, "large_signed.apk")
            ApkSignerEngine.signApk(unsignedLarge, signedLarge, kp.private, kp.public).getOrThrow()
            assertTrue(
                "Expected ApkSignerEngine.hasV2SignatureBlock to detect v2 block before >1KB Central Directory",
                ApkSignerEngine.hasV2SignatureBlock(signedLarge)
            )
            assertFalse(ApkSignerEngine.hasV2SignatureBlock(unsignedLarge))

            val sdkBuildTools = File("/opt/android/sdk/build-tools/36.0.0")
            if (sdkBuildTools.isDirectory) {
                val proc = ProcessBuilder(
                    File(sdkBuildTools, "apksigner").absolutePath,
                    "verify", "--min-sdk-version", "24", signedLarge.absolutePath
                ).redirectErrorStream(true).start()
                val out = proc.inputStream.bufferedReader().readText()
                assertEquals("apksigner verify failed on >180 entry APK:\n$out", 0, proc.waitFor())
            }

            // 2. Gradle applicationId/namespace extraction when AndroidManifest omits package attribute + DAO noise filtering
            val gradleProj = File(dir, "gradle_app").apply { mkdirs() }
            File(gradleProj, "app/build.gradle.kts").apply {
                parentFile?.mkdirs()
                writeText(
                    """
                    plugins { id("com.android.application") }
                    android {
                        namespace = "com.tkofficial.vdplayer"
                        defaultConfig {
                            applicationId = "com.tkofficial.vdplayer.pro"
                            versionCode = 9
                            versionName = "3.4.0"
                        }
                    }
                    """.trimIndent()
                )
            }
            File(gradleProj, "app/src/main/AndroidManifest.xml").apply {
                parentFile?.mkdirs()
                writeText("""<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application/></manifest>""")
            }
            File(gradleProj, "app/src/main/java/App.kt").apply {
                parentFile?.mkdirs()
                writeText(
                    """
                    package com.tkofficial.vdplayer
                    class VideoPlayerScreen {
                        fun render() {
                            Text("Now Playing ${'$'}{track.title}")
                            Button(onClick = {}) { Text("Play Video") }
                        }
                    }
                    interface MediaDao {
                        fun observeAllDownloads()
                        fun insertHistory()
                        fun deleteById()
                    }
                    """.trimIndent()
                )
            }
            val meta = ProjectMetadata(
                id = "g1",
                name = "VDPlayer",
                directoryPath = gradleProj.absolutePath,
                type = ProjectType.ANDROID_KOTLIN,
                createdAt = 1L,
                updatedAt = 1L,
                sizeBytes = 100L,
                fileCount = 3,
                entryFile = "app/src/main/java/App.kt",
                packageId = ""
            )
            val uiRes = KotlinUiAstCompilerEngine.compileProject(
                gradleProj,
                meta,
                BuildConfigSpec(appName = "VDPlayer", packageId = "", versionName = "", versionCode = 0)
            )
            assertEquals("com.tkofficial.vdplayer.pro", uiRes.effectivePackageId)
            assertEquals("3.4.0", uiRes.effectiveVersionName)
            assertEquals(9, uiRes.effectiveVersionCode)
            assertFalse("Expected ${'$'}{...} expression noise stripped", uiRes.nodes.any { it.text.contains("\${") })
            assertTrue(uiRes.nodes.any { it.kind == "button" && it.text == "Play Video" })
            assertFalse("Expected DAO CRUD methods filtered from symbols", uiRes.declaredSymbols.contains("observeAllDownloads"))
            assertTrue(uiRes.declaredSymbols.contains("VideoPlayerScreen"))

            // 3. Next.js static export resolution prefers out/index.html over .next/server
            val nextDir = File(dir, "next_site").apply { mkdirs() }
            File(nextDir, ".next/server/app/index.html").apply { parentFile?.mkdirs(); writeText("<html>SSR</html>") }
            File(nextDir, "out/index.html").apply { parentFile?.mkdirs(); writeText("<html>Static Out</html>") }
            val nextEntry = WebToApkWrapperEngine.resolveHtmlEntryFile(nextDir, "")
            assertNotNull(nextEntry)
            assertEquals("out/index.html", nextEntry!!.relativeTo(nextDir).path.replace(File.separatorChar, '/'))
        } finally {
            dir.deleteRecursively()
        }
    }
}
