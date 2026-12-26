package com.example.buildsystem.engines

import android.content.Context
import android.os.Build
import com.example.buildsystem.core.BuildSystemSecurity
import com.example.buildsystem.core.RuntimeExecutionResult
import com.example.buildsystem.core.ToolchainDescriptor
import com.example.buildsystem.core.ToolchainStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Engine 06: Honest registry of verified built-in pure-Kotlin engines, analyzer-only modules,
 * and missing host/ported compilers. Never fakes availability of desktop binaries on Android.
 */
class ToolchainManagerEngine(private val context: Context) {

    fun inspectToolchains(): List<ToolchainDescriptor> {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val primaryAbi = abis.firstOrNull() ?: "unknown"
        val api = Build.VERSION.SDK_INT
        val kitDir = File(context.filesDir, "tkstudio/TKStudio_Offline_Kit/toolchains")

        return listOf(
            ToolchainDescriptor(
                id = "aapt2",
                name = "TK Pure-Kotlin AAPT2 / AXML / ARSC",
                category = "Resources",
                version = "2.1-kt",
                source = "Built-in TK Studio",
                license = "Project Internal",
                abi = "JVM / ART (All ABIs)",
                minAndroidApi = 24,
                status = ToolchainStatus.AVAILABLE_VERIFIED,
                sha256 = "builtin-kotlin-aapt2-v2",
                executableOnAndroid = true,
                installedPath = null,
                compatibilityNote = "Compiles binary AndroidManifest.xml and resources.arsc purely in Kotlin.",
                testStatus = "VERIFIED"
            ),
            ToolchainDescriptor(
                id = "zipalign",
                name = "TK Streaming ZipAlign Engine",
                category = "Packaging",
                version = "2.0-kt",
                source = "Built-in TK Studio",
                license = "Project Internal",
                abi = "JVM / ART (All ABIs)",
                minAndroidApi = 24,
                status = ToolchainStatus.AVAILABLE_VERIFIED,
                sha256 = "builtin-kotlin-zipalign-v2",
                executableOnAndroid = true,
                installedPath = null,
                compatibilityNote = "4-byte entry & 4096-byte page alignment for uncompressed .so / resources.arsc.",
                testStatus = "VERIFIED"
            ),
            ToolchainDescriptor(
                id = "apksigner",
                name = "TK Pure-Kotlin APK/AAB Signer (v1/v2/v3)",
                category = "Signing",
                version = "3.0-kt",
                source = "Built-in TK Studio",
                license = "Project Internal",
                abi = "JVM / ART (All ABIs)",
                minAndroidApi = 24,
                status = ToolchainStatus.AVAILABLE_VERIFIED,
                sha256 = "builtin-kotlin-apksigner-v3",
                executableOnAndroid = true,
                installedPath = null,
                compatibilityNote = "Real PKCS#7 JAR v1, APK Sig Block v2, and v3 signing with X.509 certificates.",
                testStatus = "VERIFIED"
            ),
            ToolchainDescriptor(
                id = "zip_packager",
                name = "TK Safe ZIP / Web Bundle Packager",
                category = "Packaging",
                version = "2.0-kt",
                source = "Built-in TK Studio",
                license = "Project Internal",
                abi = "JVM / ART (All ABIs)",
                minAndroidApi = 24,
                status = ToolchainStatus.AVAILABLE_VERIFIED,
                sha256 = "builtin-kotlin-zip-packager-v2",
                executableOnAndroid = true,
                installedPath = null,
                compatibilityNote = "Path-confined ZIP packaging with SHA-256 manifest generation.",
                testStatus = "VERIFIED"
            ),
            ToolchainDescriptor(
                id = "kotlinc_analyzer",
                name = "TK Kotlin / Java Source Analyzer",
                category = "Analysis",
                version = "2.1-ast",
                source = "Built-in TK Studio",
                license = "Project Internal",
                abi = "JVM / ART (All ABIs)",
                minAndroidApi = 24,
                status = ToolchainStatus.PARTIAL_ANALYZER_ONLY,
                sha256 = "builtin-kotlin-analyzer-v2",
                executableOnAndroid = true,
                installedPath = null,
                compatibilityNote = "Static syntax/import/SDK analysis only. Cannot emit JVM bytecode or DEX.",
                testStatus = "VERIFIED_ANALYZER"
            ),
            ToolchainDescriptor(
                id = "dex_inspector",
                name = "TK DEX Binary Inspector",
                category = "Inspection",
                version = "1.5-kt",
                source = "Built-in TK Studio",
                license = "Project Internal",
                abi = "JVM / ART (All ABIs)",
                minAndroidApi = 24,
                status = ToolchainStatus.PARTIAL_ANALYZER_ONLY,
                sha256 = "builtin-dex-inspector",
                executableOnAndroid = true,
                installedPath = null,
                compatibilityNote = "Validates DEX 035/039 headers, Adler32, SHA-1, and multidex limits.",
                testStatus = "VERIFIED_INSPECTOR"
            ),
            missingToolchain(
                id = "javac",
                name = "OpenJDK javac Compiler",
                category = "Compiler",
                version = "17 / 21 (Required)",
                source = "Not bundled (requires host/ported JVM)",
                license = "GPL-2.0 with Classpath Exception",
                abi = primaryAbi,
                api = api,
                kitDir = kitDir,
                note = "Android ART excludes javax.tools.ToolProvider; full Java compilation runs on host JDK / GitHub Actions."
            ),
            missingToolchain(
                id = "kotlinc",
                name = "Kotlin Compiler (kotlinc)",
                category = "Compiler",
                version = "2.x (Required)",
                source = "Not bundled (requires host/ported JVM)",
                license = "Apache-2.0",
                abi = primaryAbi,
                api = api,
                kitDir = kitDir,
                note = "Full Kotlin IR & Compose compiler plugin require desktop/host JVM runtime."
            ),
            missingToolchain(
                id = "jar_tool",
                name = "JDK jar Packager",
                category = "Packaging",
                version = "17 / 21 (Required)",
                source = "Not bundled",
                license = "GPL-2.0 with Classpath Exception",
                abi = primaryAbi,
                api = api,
                kitDir = kitDir,
                note = "Used after javac/kotlinc compilation to produce compiled JVM JAR artifacts."
            ),
            missingToolchain(
                id = "gradle",
                name = "Gradle Build Tool Daemon",
                category = "Build Tool",
                version = "8.9+ / 9.x (Required)",
                source = "Not executable on standard Android APK",
                license = "Apache-2.0",
                abi = primaryAbi,
                api = api,
                kitDir = kitDir,
                note = "Upstream Gradle daemon requires desktop JDK and writable execution forbidden by Android W^X & Play Policy."
            ),
            missingToolchain(
                id = "android_sdk",
                name = "Android SDK Platform (android.jar)",
                category = "SDK",
                version = "API 35 / 36 (Required)",
                source = "Not bundled in app APK",
                license = "Android SDK License",
                abi = "Platform-independent JAR",
                api = api,
                kitDir = kitDir,
                note = "Full platform android.jar is required for compiling Java/Kotlin Android API references."
            ),
            missingToolchain(
                id = "d8",
                name = "D8 / R8 DEX Compiler",
                category = "Compiler",
                version = "8.x (Required)",
                source = "Not bundled in app APK",
                license = "BSD-3-Clause",
                abi = "JVM Bytecode",
                api = api,
                kitDir = kitDir,
                note = "Required to lower .class bytecode into Android classes.dex."
            ),
            missingToolchain(
                id = "bundletool",
                name = "Android bundletool",
                category = "Packaging",
                version = "1.17+ (Required for native AAB)",
                source = "Not bundled in app APK",
                license = "Apache-2.0",
                abi = "JVM Bytecode",
                api = api,
                kitDir = kitDir,
                note = "Built-in pure-Kotlin AAB packager covers Web-Wrapper AABs; native Gradle AABs need host bundletool."
            ),
            missingToolchain(
                id = "clang_llvm",
                name = "Android NDK Clang / LLVM",
                category = "Native C/C++",
                version = "r27+ (Required)",
                source = "Not bundled (DCL prohibited)",
                license = "Apache-2.0 with LLVM Exception",
                abi = primaryAbi,
                api = api,
                kitDir = kitDir,
                note = "Native C/C++ .so compilation requires Android-compatible Clang/LLVM binaries (Play Policy forbids downloading executables)."
            ),
            missingToolchain(
                id = "cmake",
                name = "CMake Build Generator",
                category = "Native C/C++",
                version = "3.22+ (Required)",
                source = "Not bundled",
                license = "BSD-3-Clause",
                abi = primaryAbi,
                api = api,
                kitDir = kitDir,
                note = "Required to configure native CMakeLists.txt builds."
            ),
            missingToolchain(
                id = "ninja",
                name = "Ninja Build Runner",
                category = "Native C/C++",
                version = "1.11+ (Required)",
                source = "Not bundled",
                license = "Apache-2.0",
                abi = primaryAbi,
                api = api,
                kitDir = kitDir,
                note = "Required backend runner for Android CMake native builds."
            ),
            missingToolchain(
                id = "android_sysroot",
                name = "NDK Sysroot & Headers",
                category = "Native C/C++",
                version = "API 24–36 (Required)",
                source = "Not bundled",
                license = "Android NDK License",
                abi = primaryAbi,
                api = api,
                kitDir = kitDir,
                note = "Provides libc/libstdc++ headers and stub shared libraries for linking .so binaries."
            ),
            missingToolchain(
                id = "nodejs_runtime",
                name = "Node.js / npm Runtime",
                category = "Web Runtime",
                version = "20+ LTS (Required)",
                source = "Not bundled",
                license = "MIT",
                abi = primaryAbi,
                api = api,
                kitDir = kitDir,
                note = "Required to build Next.js/React/Vite projects offline; static prebuilt HTML/CSS/JS bundles work offline now."
            )
        )
    }

    private fun missingToolchain(
        id: String,
        name: String,
        category: String,
        version: String,
        source: String,
        license: String,
        abi: String,
        api: Int,
        kitDir: File,
        note: String
    ): ToolchainDescriptor {
        val candidate = File(kitDir, id)
        val installedPresent = candidate.exists() && candidate.listFiles()?.isNotEmpty() == true
        return ToolchainDescriptor(
            id = id,
            name = name,
            category = category,
            version = version,
            source = source,
            license = license,
            abi = abi,
            minAndroidApi = api.coerceAtLeast(24),
            status = ToolchainStatus.MISSING,
            sha256 = if (installedPresent) "unverified-local-folder" else "not-present",
            executableOnAndroid = false,
            installedPath = if (installedPresent) candidate.absolutePath else null,
            compatibilityNote = if (installedPresent) {
                "$note (Archive present in Offline Kit folder, but executable verification is blocked by Android W^X / Play Policy.)"
            } else note,
            testStatus = "NOT_AVAILABLE"
        )
    }
}

/**
 * Engine 07: Safe ProcessBuilder execution wrapper with ABI validation, secret redaction,
 * stdout/stderr capture, timeout enforcement, and coroutine cancellation cleanup.
 */
class RuntimeEngine {

    suspend fun executeCommand(
        command: List<String>,
        workingDir: File,
        envOverrides: Map<String, String> = emptyMap(),
        timeoutSeconds: Long = 30L
    ): RuntimeExecutionResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        if (command.isEmpty()) {
            return@withContext RuntimeExecutionResult(
                command = command,
                exitCode = -1,
                stdout = "",
                stderr = "",
                timedOut = false,
                cancelled = false,
                durationMs = 0L,
                failureReason = "Empty command rejected."
            )
        }
        val executable = command.first()
        val exeFile = File(executable)
        if (exeFile.isAbsolute && exeFile.exists()) {
            val abiProblem = checkElfAbiCompatibility(exeFile)
            if (abiProblem != null) {
                return@withContext RuntimeExecutionResult(
                    command = command,
                    exitCode = -2,
                    stdout = "",
                    stderr = abiProblem,
                    timedOut = false,
                    cancelled = false,
                    durationMs = System.currentTimeMillis() - started,
                    failureReason = abiProblem
                )
            }
            if (!exeFile.canExecute()) {
                val reason = "Binary is not executable under Android W^X / sandbox permissions: $executable"
                return@withContext RuntimeExecutionResult(
                    command = command,
                    exitCode = -3,
                    stdout = "",
                    stderr = reason,
                    timedOut = false,
                    cancelled = false,
                    durationMs = System.currentTimeMillis() - started,
                    failureReason = reason
                )
            }
        }

        val pb = ProcessBuilder(command).directory(workingDir)
        envOverrides.forEach { (k, v) -> pb.environment()[k] = v }

        val process = try {
            pb.start()
        } catch (t: Throwable) {
            return@withContext RuntimeExecutionResult(
                command = command,
                exitCode = -4,
                stdout = "",
                stderr = BuildSystemSecurity.redactSecrets(t.message ?: t.javaClass.simpleName),
                timedOut = false,
                cancelled = false,
                durationMs = System.currentTimeMillis() - started,
                failureReason = "Process launch refused: ${t.message ?: t.javaClass.simpleName}"
            )
        }

        val stdoutBuf = StringBuilder()
        val stderrBuf = StringBuilder()
        val outReader = Thread {
            runCatching { process.inputStream.bufferedReader().forEachLine { stdoutBuf.appendLine(it) } }
        }.apply { isDaemon = true; start() }
        val errReader = Thread {
            runCatching { process.errorStream.bufferedReader().forEachLine { stderrBuf.appendLine(it) } }
        }.apply { isDaemon = true; start() }

        var timedOut = false
        var cancelled = false
        val deadline = System.currentTimeMillis() + timeoutSeconds.coerceAtLeast(1L) * 1000L

        while (process.isAlive) {
            try {
                currentCoroutineContext().ensureActive()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                cancelled = true
                process.destroyForcibly()
                break
            }
            if (System.currentTimeMillis() >= deadline) {
                timedOut = true
                process.destroyForcibly()
                break
            }
            process.waitFor(100, TimeUnit.MILLISECONDS)
        }

        outReader.join(1000)
        errReader.join(1000)
        val exitCode = if (cancelled || timedOut) -1 else runCatching { process.exitValue() }.getOrDefault(-1)

        RuntimeExecutionResult(
            command = command,
            exitCode = exitCode,
            stdout = BuildSystemSecurity.redactSecrets(stdoutBuf.toString().trim()),
            stderr = BuildSystemSecurity.redactSecrets(stderrBuf.toString().trim()),
            timedOut = timedOut,
            cancelled = cancelled,
            durationMs = System.currentTimeMillis() - started,
            failureReason = when {
                cancelled -> "Cancelled by user/coroutine."
                timedOut -> "Command timed out after ${timeoutSeconds}s."
                exitCode != 0 -> "Exited with status $exitCode."
                else -> null
            }
        )
    }

    /**
     * Checks ELF magic and e_machine against the running device's supported ABIs.
     * Prevents attempting to run x86_64 host binaries on ARM64 Android devices.
     */
    fun checkElfAbiCompatibility(file: File): String? {
        if (!file.exists() || !file.isFile || file.length() < 20) return null
        val header = ByteArray(20)
        runCatching {
            file.inputStream().use { it.read(header) }
        }.getOrElse { return null }
        val isElf = header[0] == 0x7F.toByte() && header[1] == 'E'.code.toByte() &&
            header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte()
        if (!isElf) return null

        val eMachine = (header[18].toInt() and 0xFF) or ((header[19].toInt() and 0xFF) shl 8)
        val requiredAbi = when (eMachine) {
            183 -> "arm64-v8a"
            40 -> "armeabi-v7a"
            62 -> "x86_64"
            3 -> "x86"
            else -> "unknown-machine-$eMachine"
        }
        val supported = Build.SUPPORTED_ABIS?.toList().orEmpty()
        return if (supported.isNotEmpty() && requiredAbi !in supported) {
            "ABI mismatch: binary targets $requiredAbi, device supports ${supported.joinToString(", ")}."
        } else {
            null
        }
    }
}
