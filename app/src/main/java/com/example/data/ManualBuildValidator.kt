package com.example.data

import com.example.model.BuildConfigSpec
import com.example.model.BuildOutputFormat
import com.example.model.BuildProfile
import com.example.model.SigningKeyInfo
import java.net.URI

data class ManualBuildValidationResult(
    val fieldErrors: Map<String, String> = emptyMap(),
    val warnings: List<String> = emptyList()
) {
    val isValid: Boolean get() = fieldErrors.isEmpty()
    val errorSummary: String
        get() = fieldErrors.values.firstOrNull().orEmpty()
}

/**
 * Pure Kotlin validator for Manual & Custom Build configurations.
 * Blocks invalid package IDs, SDK inversions, non-HTTPS URLs, unsafe filenames, and empty signing schemes
 * before the build pipeline executes.
 */
object ManualBuildValidator {

    private val packageIdRegex = Regex("""^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$""")
    private val versionNameRegex = Regex("""^[A-Za-z0-9][A-Za-z0-9._+\-]{0,31}$""")
    private val domainRegex = Regex("""^[a-z0-9]([a-z0-9\-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9\-]{0,61}[a-z0-9])?)*$""")
    private val safeOutputNameRegex = Regex("""^[A-Za-z0-9._\- ]{1,64}$""")

    fun validate(
        spec: BuildConfigSpec,
        profile: BuildProfile,
        availableKeys: List<SigningKeyInfo>
    ): ManualBuildValidationResult {
        val errors = linkedMapOf<String, String>()
        val warnings = mutableListOf<String>()

        val appName = spec.appName.trim()
        if (appName.isEmpty()) {
            errors["appName"] = "Application name is required."
        } else if (appName.length > 50) {
            errors["appName"] = "Application name should be 50 characters or fewer."
        } else if (appName.any { it.isISOControl() }) {
            errors["appName"] = "Application name contains invalid control characters."
        }

        val pkg = spec.packageId.trim()
        if (pkg.isEmpty()) {
            errors["packageId"] = "Package ID is required (e.g. com.company.app)."
        } else if (!packageIdRegex.matches(pkg)) {
            errors["packageId"] = "Use lowercase dot-separated segments (e.g. com.tkofficial.myapp)."
        }

        val verName = spec.versionName.trim()
        if (verName.isEmpty()) {
            errors["versionName"] = "Version name is required (e.g. 1.0.0)."
        } else if (!versionNameRegex.matches(verName)) {
            errors["versionName"] = "Use only letters, digits, '.', '-', '_', or '+'."
        }

        if (spec.versionCode < 1) {
            errors["versionCode"] = "Version code must be 1 or greater."
        }

        if (spec.minSdk !in 21..36) {
            errors["minSdk"] = "minSdk must be between 21 and 36."
        }
        if (spec.targetSdk !in 24..36) {
            errors["targetSdk"] = "targetSdk must be between 24 and 36."
        } else if (spec.targetSdk < spec.minSdk) {
            errors["targetSdk"] = "targetSdk (${spec.targetSdk}) must be >= minSdk (${spec.minSdk})."
        } else if (spec.targetSdk < 35) {
            warnings += "targetSdk ${spec.targetSdk} is below modern Google Play target (35+)."
        }

        val wap = spec.wapUrl.trim()
        if (wap.isNotEmpty()) {
            if (!wap.startsWith("https://", ignoreCase = true)) {
                errors["wapUrl"] = "Live website URL must start with https://"
            } else {
                val host = runCatching { URI(wap).host }.getOrNull()
                if (host.isNullOrBlank()) {
                    errors["wapUrl"] = "Enter a valid HTTPS URL with a hostname (e.g. https://example.com)."
                }
            }
        }

        val rawAllowlist = spec.allowlistDomains.trim()
        if (rawAllowlist.isNotEmpty()) {
            val bad = rawAllowlist.split(",", ";")
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .firstOrNull { !domainRegex.matches(it) }
            if (bad != null) {
                errors["allowlistDomains"] = "Invalid domain '$bad' (use hostnames only, no https:// or paths)."
            }
        }

        val outName = spec.outputFileName.trim()
        if (outName.isNotEmpty()) {
            if (outName.contains("..") || outName.contains('/') || outName.contains('\\') || !safeOutputNameRegex.matches(outName)) {
                errors["outputFileName"] = "Output name cannot contain paths, '..', or special characters."
            }
        }

        if (spec.compressionLevel !in 0..9) {
            errors["compressionLevel"] = "Compression level must be between 0 and 9."
        }

        if (spec.outputFormat != BuildOutputFormat.DEX_ZIP && !spec.signingSchemes.hasAny()) {
            errors["signingSchemes"] = "Enable at least one signature scheme (v1, v2, or v3)."
        }

        if (spec.signingAlias.isNotBlank()) {
            val keyExists = availableKeys.any { it.alias == spec.signingAlias }
            if (!keyExists) {
                errors["signingAlias"] = "Selected signing key '${spec.signingAlias}' was not found in the vault."
            }
        } else if (profile == BuildProfile.RELEASE && spec.outputFormat != BuildOutputFormat.DEX_ZIP) {
            warnings += "Release profile selected with local debug key. Choose a vault key for production signing."
        }

        return ManualBuildValidationResult(fieldErrors = errors, warnings = warnings)
    }

    fun sanitizePackageId(raw: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9._]"), "")
            .split('.')
            .filter { it.isNotBlank() }
            .map { seg -> if (seg.first().isDigit()) "app$seg" else seg }
        return when {
            cleaned.isEmpty() -> "com.tkofficial.app"
            cleaned.size == 1 -> "com.tkofficial.${cleaned.first()}"
            else -> cleaned.joinToString(".")
        }
    }

    fun previewOutputFiles(spec: BuildConfigSpec, fallbackProjectName: String): String {
        val baseRaw = spec.outputFileName.trim().ifBlank {
            "${fallbackProjectName.ifBlank { "tk_app" }}_v${spec.versionName.ifBlank { "1.0.0" }}"
        }
        val base = baseRaw
            .removeSuffix(".apk")
            .removeSuffix(".aab")
            .removeSuffix(".zip")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "tk_app" }
        return when (spec.outputFormat) {
            BuildOutputFormat.APK -> "$base.apk"
            BuildOutputFormat.AAB -> "$base.aab"
            BuildOutputFormat.APK_AND_AAB -> "$base.apk + $base.aab"
            BuildOutputFormat.DEX_ZIP -> "$base.dex.zip"
        }
    }
}
