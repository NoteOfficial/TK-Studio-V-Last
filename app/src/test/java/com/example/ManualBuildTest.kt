package com.example

import com.example.data.ManualBuildValidator
import com.example.model.BuildConfigSpec
import com.example.model.BuildOutputFormat
import com.example.model.BuildProfile
import com.example.model.SigningKeyInfo
import com.example.model.SigningSchemeSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualBuildTest {

    private val validSpec = BuildConfigSpec(
        appName = "My Demo App",
        packageId = "com.tkofficial.mydemo",
        versionName = "1.2.3",
        versionCode = 5,
        minSdk = 24,
        targetSdk = 36,
        orientation = "portrait",
        enableJs = true,
        domStorage = true,
        allowlistDomains = "example.com, cdn.example.org",
        wapUrl = "https://example.com",
        outputFileName = "my_demo_release",
        compressionLevel = 6,
        signingSchemes = SigningSchemeSelection(v1 = true, v2 = true, v3 = true),
        outputFormat = BuildOutputFormat.APK
    )

    @Test
    fun validManualSpec_passesValidationWithoutErrors() {
        val res = ManualBuildValidator.validate(validSpec, BuildProfile.MANUAL, emptyList())
        assertTrue(res.isValid)
        assertTrue(res.fieldErrors.isEmpty())
    }

    @Test
    fun invalidPackageSdkUrlAndFilename_areRejectedWithExactFieldErrors() {
        val bad = validSpec.copy(
            appName = " ",
            packageId = "InvalidPackage",
            versionName = "bad version!",
            versionCode = 0,
            minSdk = 34,
            targetSdk = 30,
            wapUrl = "http://insecure.example.com",
            allowlistDomains = "https://not-a-host.com/path",
            outputFileName = "../escape.apk",
            compressionLevel = 12,
            signingSchemes = SigningSchemeSelection(v1 = false, v2 = false, v3 = false),
            signingAlias = "missing_key"
        )
        val res = ManualBuildValidator.validate(bad, BuildProfile.RELEASE, emptyList())
        assertFalse(res.isValid)
        assertTrue(res.fieldErrors.containsKey("appName"))
        assertTrue(res.fieldErrors.containsKey("packageId"))
        assertTrue(res.fieldErrors.containsKey("versionName"))
        assertTrue(res.fieldErrors.containsKey("versionCode"))
        assertTrue(res.fieldErrors.containsKey("targetSdk"))
        assertTrue(res.fieldErrors.containsKey("wapUrl"))
        assertTrue(res.fieldErrors.containsKey("allowlistDomains"))
        assertTrue(res.fieldErrors.containsKey("outputFileName"))
        assertTrue(res.fieldErrors.containsKey("compressionLevel"))
        assertTrue(res.fieldErrors.containsKey("signingSchemes"))
        assertTrue(res.fieldErrors.containsKey("signingAlias"))
    }

    @Test
    fun releaseWithDebugKey_warnsHonestly() {
        val res = ManualBuildValidator.validate(validSpec, BuildProfile.RELEASE, emptyList())
        assertTrue(res.isValid)
        assertTrue(res.warnings.any { it.contains("debug key", ignoreCase = true) })
    }

    @Test
    fun releaseWithValidVaultKey_hasNoDebugKeyWarning() {
        val key = SigningKeyInfo(
            alias = "prod_key",
            commonName = "TK",
            orgUnit = "Mobile",
            organization = "TK OFFICIAL",
            locality = "Dhaka",
            state = "Dhaka",
            country = "BD",
            algorithm = "EC",
            keySize = 256,
            validityYears = 25,
            createdAt = 1L,
            sha256Fingerprint = "AA:BB",
            keystoreFileName = "prod_key.vault"
        )
        val res = ManualBuildValidator.validate(
            spec = validSpec.copy(signingAlias = "prod_key"),
            profile = BuildProfile.RELEASE,
            availableKeys = listOf(key)
        )
        assertTrue(res.isValid)
        assertTrue(res.warnings.none { it.contains("debug key", ignoreCase = true) })
    }

    @Test
    fun dexZip_allowsNoApkSigningSchemes() {
        val res = ManualBuildValidator.validate(
            spec = validSpec.copy(
                outputFormat = BuildOutputFormat.DEX_ZIP,
                signingSchemes = SigningSchemeSelection(v1 = false, v2 = false, v3 = false)
            ),
            profile = BuildProfile.MANUAL,
            availableKeys = emptyList()
        )
        assertTrue(res.isValid)
    }

    @Test
    fun sanitizePackageId_andPreviewOutputFiles_workCorrectly() {
        assertEquals("com.tkofficial.myapp", ManualBuildValidator.sanitizePackageId("MyApp"))
        assertEquals("com.demo.app123", ManualBuildValidator.sanitizePackageId("COM.Demo.123"))
        assertEquals("my_demo_release.apk", ManualBuildValidator.previewOutputFiles(validSpec, "Fallback"))
        assertEquals("my_demo_release.aab", ManualBuildValidator.previewOutputFiles(validSpec.copy(outputFormat = BuildOutputFormat.AAB), "Fallback"))
        assertEquals("my_demo_release.apk + my_demo_release.aab", ManualBuildValidator.previewOutputFiles(validSpec.copy(outputFormat = BuildOutputFormat.APK_AND_AAB), "Fallback"))
        assertEquals("my_demo_release.dex.zip", ManualBuildValidator.previewOutputFiles(validSpec.copy(outputFormat = BuildOutputFormat.DEX_ZIP), "Fallback"))
    }
}
