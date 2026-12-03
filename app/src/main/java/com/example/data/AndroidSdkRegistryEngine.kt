package com.example.data

import android.os.Build

data class SdkPermissionSpec(
    val permission: String,
    val protectionLevel: String,
    val playPolicyRestricted: Boolean,
    val note: String
)

data class SdkApiSymbolSpec(
    val fqn: String,
    val addedApiLevel: Int,
    val deprecatedInApi: Int? = null,
    val replacementHint: String? = null
)

/**
 * Embedded Android Platform SDK Registry (API 24–36) (`android.jar` on-device companion).
 * Indexes standard Android permissions, Play Policy safety flags, framework classes, and deprecation rules
 * without needing to execute or load an external desktop android.jar.
 */
object AndroidSdkRegistryEngine {

    const val TARGET_COMPILE_SDK = 36

    private val permissionCatalog = listOf(
        SdkPermissionSpec("android.permission.INTERNET", "normal", false, "Standard install-time network access"),
        SdkPermissionSpec("android.permission.ACCESS_NETWORK_STATE", "normal", false, "Read network connectivity state"),
        SdkPermissionSpec("android.permission.VIBRATE", "normal", false, "Haptic feedback motor access"),
        SdkPermissionSpec("android.permission.POST_NOTIFICATIONS", "dangerous", false, "Runtime notification prompt on Android 13+ (API 33+)"),
        SdkPermissionSpec("android.permission.CAMERA", "dangerous", false, "Runtime camera prompt required before CameraX/Camera2"),
        SdkPermissionSpec("android.permission.RECORD_AUDIO", "dangerous", false, "Runtime microphone permission"),
        SdkPermissionSpec("android.permission.ACCESS_FINE_LOCATION", "dangerous", false, "Runtime GPS location permission"),
        SdkPermissionSpec("android.permission.ACCESS_COARSE_LOCATION", "dangerous", false, "Approximate runtime location"),
        SdkPermissionSpec("android.permission.BLUETOOTH_CONNECT", "dangerous", false, "Required on Android 12+ (API 31+) for Bluetooth"),
        SdkPermissionSpec("android.permission.READ_EXTERNAL_STORAGE", "dangerous", true, "Play Policy: prefer zero-permission Photo Picker / SAF"),
        SdkPermissionSpec("android.permission.WRITE_EXTERNAL_STORAGE", "dangerous", true, "Deprecated on API 29+; prefer scoped storage / SAF"),
        SdkPermissionSpec("android.permission.MANAGE_EXTERNAL_STORAGE", "special", true, "Play Policy restricted: avoid unless core file manager"),
        SdkPermissionSpec("android.permission.REQUEST_INSTALL_PACKAGES", "signature/special", true, "Play Policy restricted permission")
    ).associateBy { it.permission }

    private val apiSymbols = listOf(
        SdkApiSymbolSpec("android.app.Activity", 1),
        SdkApiSymbolSpec("android.content.Context", 1),
        SdkApiSymbolSpec("android.content.Intent", 1),
        SdkApiSymbolSpec("android.webkit.WebView", 1),
        SdkApiSymbolSpec("android.security.keystore.KeyGenParameterSpec", 23),
        SdkApiSymbolSpec("android.os.AsyncTask", 3, deprecatedInApi = 30, replacementHint = "Use Kotlin Coroutines + Dispatchers.IO"),
        SdkApiSymbolSpec("android.preference.PreferenceManager", 1, deprecatedInApi = 29, replacementHint = "Use Jetpack DataStore"),
        SdkApiSymbolSpec("android.app.ProgressDialog", 1, deprecatedInApi = 26, replacementHint = "Use inline Compose Material 3 progress indicators")
    ).associateBy { it.fqn }

    fun lookupPermission(permission: String): SdkPermissionSpec? = permissionCatalog[permission]

    fun listFrameworkCoreClassesCount(): Int = apiSymbols.size + permissionCatalog.size

    fun probeDeviceFrameworkClasses(): List<String> {
        val core = listOf(
            "android.app.Activity",
            "android.webkit.WebView",
            "android.content.pm.PackageManager",
            "android.security.keystore.KeyGenParameterSpec",
            "java.util.zip.ZipFile",
            "javax.crypto.Cipher"
        )
        return core.filter { name ->
            runCatching { Class.forName(name) }.isSuccess
        }
    }

    fun scanDeprecatedApisInSource(relPath: String, content: String): List<String> {
        val notes = mutableListOf<String>()
        apiSymbols.values.filter { it.deprecatedInApi != null }.forEach { sym ->
            val simple = sym.fqn.substringAfterLast('.')
            if (content.contains(sym.fqn) || Regex("""\b$simple\b""").containsMatchIn(content)) {
                notes.add("$relPath references deprecated $simple (API ${sym.deprecatedInApi}): ${sym.replacementHint}")
            }
        }
        return notes
    }

    fun sdkSummary(): String =
        "Android SDK Registry API 24–$TARGET_COMPILE_SDK (${permissionCatalog.size} permission specs, runtime API ${Build.VERSION.SDK_INT})"
}
