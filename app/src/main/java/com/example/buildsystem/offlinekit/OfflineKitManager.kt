package com.example.buildsystem.offlinekit

import android.content.Context
import com.example.buildsystem.core.BuildSystemSecurity
import com.example.buildsystem.core.OfflineKitComponent
import com.example.buildsystem.core.OfflineKitReport
import org.json.JSONObject
import java.io.File

/**
 * Manages the app-private TKStudio_Offline_Kit layout, verifies asset manifests,
 * licenses, and SHA-256 checksums without downloading or executing untrusted binaries.
 */
class OfflineKitManager(private val context: Context) {

    val kitRootDir: File
        get() = File(context.filesDir, "tkstudio/TKStudio_Offline_Kit")

    fun ensureDirectoryLayout(): File {
        val root = kitRootDir
        listOf(
            "manifests",
            "checksums",
            "licenses",
            "toolchains",
            "sdk/platforms",
            "sdk/build-tools",
            "ndk/clang",
            "ndk/cmake",
            "ndk/ninja",
            "ndk/sysroot",
            "runtime/nodejs",
            "repositories/maven",
            "repositories/npm"
        ).forEach { File(root, it).mkdirs() }

        copyAssetIfMissing("TKStudio_Offline_Kit/manifests/offline_kit_manifest.json", File(root, "manifests/offline_kit_manifest.json"))
        copyAssetIfMissing("TKStudio_Offline_Kit/checksums/SHA256SUMS.txt", File(root, "checksums/SHA256SUMS.txt"))
        copyAssetIfMissing("TKStudio_Offline_Kit/licenses/LICENSES.txt", File(root, "licenses/LICENSES.txt"))
        return root
    }

    fun verifyKit(): OfflineKitReport {
        val root = ensureDirectoryLayout()
        val manifestFile = File(root, "manifests/offline_kit_manifest.json")
        val jsonText = runCatching { manifestFile.readText(Charsets.UTF_8) }.getOrNull()
            ?: runCatching {
                context.assets.open("TKStudio_Offline_Kit/manifests/offline_kit_manifest.json")
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull()

        if (jsonText.isNullOrBlank()) {
            return OfflineKitReport(
                kitVersion = "unknown",
                kitRootPath = root.absolutePath,
                components = emptyList(),
                verifiedCount = 0,
                missingCount = 1,
                mismatchCount = 0,
                summary = "Offline kit manifest missing or unreadable."
            )
        }

        val parsed = runCatching { JSONObject(jsonText) }.getOrNull()
            ?: return OfflineKitReport(
                kitVersion = "invalid",
                kitRootPath = root.absolutePath,
                components = emptyList(),
                verifiedCount = 0,
                missingCount = 0,
                mismatchCount = 1,
                summary = "Offline kit manifest JSON is corrupted."
            )

        val kitVersion = parsed.optString("kitVersion", "1.0.0")
        val arr = parsed.optJSONArray("components")
        val components = mutableListOf<OfflineKitComponent>()
        var verified = 0
        var missing = 0
        var mismatch = 0

        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val expectedSha = obj.optString("expectedSha256", "not-bundled")
                val relPath = obj.optString("relativePath", "")
                val declaredCompat = obj.optString("compatibility", "NOT_BUNDLED_REQUIRES_PORT")

                val status = when {
                    declaredCompat == "VERIFIED_ON_DEVICE" -> {
                        verified++
                        "VERIFIED_ON_DEVICE"
                    }
                    relPath.isNotBlank() && File(root, relPath).let { it.isFile } -> {
                        val file = File(root, relPath)
                        val actual = runCatching { BuildSystemSecurity.sha256File(file) }.getOrNull()
                        if (expectedSha.length == 64 && actual != null && actual.equals(expectedSha, ignoreCase = true)) {
                            verified++
                            "INSTALLED_AND_VERIFIED"
                        } else {
                            mismatch++
                            "CHECKSUM_MISMATCH"
                        }
                    }
                    else -> {
                        missing++
                        "NOT_BUNDLED_REQUIRES_PORT"
                    }
                }

                components += OfflineKitComponent(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    category = obj.optString("category"),
                    version = obj.optString("version"),
                    provenance = obj.optString("provenance"),
                    license = obj.optString("license"),
                    architecture = obj.optString("architecture"),
                    minAndroidApi = obj.optInt("minAndroidApi", 24),
                    compatibility = declaredCompat,
                    expectedSha256 = expectedSha,
                    status = status,
                    testStatus = obj.optString("testStatus", "NOT_AVAILABLE"),
                    relativePath = relPath
                )
            }
        }

        val summary = "Offline Kit v$kitVersion: $verified verified built-in • $missing unbundled host toolchains • $mismatch checksum mismatches."
        return OfflineKitReport(
            kitVersion = kitVersion,
            kitRootPath = root.absolutePath,
            components = components,
            verifiedCount = verified,
            missingCount = missing,
            mismatchCount = mismatch,
            summary = summary
        )
    }

    fun readLicensesText(): String {
        val file = File(ensureDirectoryLayout(), "licenses/LICENSES.txt")
        return runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("Licenses file unavailable.")
    }

    private fun copyAssetIfMissing(assetPath: String, dest: File) {
        if (dest.exists()) return
        runCatching {
            dest.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }
}
