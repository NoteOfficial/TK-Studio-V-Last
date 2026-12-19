package com.example.data.tkgit

import com.example.model.ProjectMetadata
import com.example.model.ProjectType
import java.io.File

data class TkGitScaffoldResult(
    val createdFiles: List<String>,
    val repairedFiles: List<String>,
    val skippedFiles: List<String>,
    val backupDirPath: String?,
    val summary: String
)

/**
 * Generates real, compatible Android Gradle Kotlin DSL + Version Catalog + Wrapper + ProGuard +
 * GitHub Actions CI (.apk + .aab + .dex.zip) build files on demand inside TK Git projects.
 * Always backs up any modified/overwritten files into `.tkstudio_repair_backups/`.
 */
object TkGitBuildScaffolderEngine {

    private val ignoredDirs = setOf(
        ".git", ".tkstudio_git", ".tkstudio_repair_backups", ".gradle",
        "build", "builds", ".idea", "node_modules", ".next"
    )

    fun inspectMissingBuildFiles(projectDir: File, projectType: ProjectType): List<String> {
        if (!projectDir.exists() || !projectDir.isDirectory) return emptyList()
        val isWebOrScriptOnly = projectType in setOf(
            ProjectType.WEB_APP,
            ProjectType.WEB_TO_APK,
            ProjectType.NEXT_JS,
            ProjectType.PYTHON
        )
        val missing = mutableListOf<String>()
        if (!isWebOrScriptOnly) {
            if (!File(projectDir, "settings.gradle.kts").exists() && !File(projectDir, "settings.gradle").exists()) {
                missing += "settings.gradle.kts"
            }
            if (!File(projectDir, "build.gradle.kts").exists() && !File(projectDir, "build.gradle").exists()) {
                missing += "build.gradle.kts"
            }
            if (!File(projectDir, "app/build.gradle.kts").exists() && !File(projectDir, "app/build.gradle").exists()) {
                missing += "app/build.gradle.kts"
            }
            if (!File(projectDir, "gradle/libs.versions.toml").exists()) {
                missing += "gradle/libs.versions.toml"
            }
            if (!File(projectDir, "gradle/wrapper/gradle-wrapper.properties").exists()) {
                missing += "gradle/wrapper/gradle-wrapper.properties"
            }
            if (!File(projectDir, "gradle.properties").exists()) {
                missing += "gradle.properties"
            }
            if (!File(projectDir, "app/proguard-rules.pro").exists()) {
                missing += "app/proguard-rules.pro"
            }
            if (!File(projectDir, "app/src/main/res/values/strings.xml").exists()) {
                missing += "app/src/main/res/values/strings.xml"
            }
            if (!File(projectDir, "app/src/main/AndroidManifest.xml").exists() &&
                !File(projectDir, "AndroidManifest.xml").exists()
            ) {
                missing += "app/src/main/AndroidManifest.xml"
            }
        }
        if (!File(projectDir, ".github/workflows/tk_android_ci.yml").exists()) {
            missing += ".github/workflows/tk_android_ci.yml"
        }
        return missing
    }

    fun scaffoldProjectBuildFiles(
        projectDir: File,
        project: ProjectMetadata,
        overwriteExisting: Boolean = false
    ): TkGitScaffoldResult {
        require(projectDir.exists() && projectDir.isDirectory) {
            "Project directory does not exist: ${projectDir.absolutePath}"
        }

        val sourceFiles = projectDir.walkTopDown()
            .onEnter { it.name !in ignoredDirs }
            .filter { it.isFile && it.extension.lowercase() in setOf("kt", "java") }
            .toList()
        val combinedSource = sourceFiles.take(60).joinToString("\n") { f ->
            runCatching { f.readText() }.getOrDefault("")
        }

        val usesCompose = combinedSource.contains("import androidx.compose.")
        val usesRoom = combinedSource.contains("import androidx.room.")
        val usesOkHttp = combinedSource.contains("import okhttp3.")
        val hasKotlin = sourceFiles.any { it.extension.equals("kt", true) } || project.type == ProjectType.ANDROID_KOTLIN
        val isWebOrScript = project.type in setOf(
            ProjectType.WEB_APP,
            ProjectType.WEB_TO_APK,
            ProjectType.NEXT_JS,
            ProjectType.PYTHON
        )

        val pkgId = sanitizePackageId(project.packageId, project.name)
        val safeRootName = project.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "TKStudioApp" }
        val escapedTitle = escapeXml(project.name.ifBlank { "TK Studio App" })

        val created = mutableListOf<String>()
        val repaired = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val backupDir = File(projectDir, ".tkstudio_repair_backups/scaffold_${System.currentTimeMillis()}")
        var createdBackup = false

        fun writeManagedFile(relPath: String, content: String, altExistsPath: String? = null) {
            val target = File(projectDir, relPath)
            val altExists = altExistsPath != null && File(projectDir, altExistsPath).exists()
            if ((target.exists() || altExists) && !overwriteExisting) {
                skipped += relPath
                return
            }
            if (target.exists() && overwriteExisting) {
                backupDir.mkdirs()
                createdBackup = true
                val bakTarget = File(backupDir, relPath)
                bakTarget.parentFile?.mkdirs()
                target.copyTo(bakTarget, overwrite = true)
                repaired += relPath
            } else {
                created += relPath
            }
            target.parentFile?.mkdirs()
            target.writeText(content)
        }

        if (!isWebOrScript) {
            writeManagedFile(
                relPath = "settings.gradle.kts",
                altExistsPath = "settings.gradle",
                content = buildSettingsGradleKts(safeRootName)
            )
            writeManagedFile(
                relPath = "build.gradle.kts",
                altExistsPath = "build.gradle",
                content = buildRootGradleKts(hasKotlin = hasKotlin, usesCompose = usesCompose)
            )
            writeManagedFile(
                relPath = "gradle/libs.versions.toml",
                content = buildVersionCatalogToml(
                    hasKotlin = hasKotlin,
                    usesCompose = usesCompose,
                    usesRoom = usesRoom,
                    usesOkHttp = usesOkHttp
                )
            )
            writeManagedFile(
                relPath = "gradle/wrapper/gradle-wrapper.properties",
                content = buildGradleWrapperProperties()
            )
            writeManagedFile(
                relPath = "gradle.properties",
                content = buildGradleProperties()
            )
            writeManagedFile(
                relPath = "app/build.gradle.kts",
                altExistsPath = "app/build.gradle",
                content = buildAppGradleKts(
                    packageId = pkgId,
                    hasKotlin = hasKotlin,
                    usesCompose = usesCompose,
                    usesRoom = usesRoom,
                    usesOkHttp = usesOkHttp
                )
            )
            writeManagedFile(
                relPath = "app/proguard-rules.pro",
                content = buildProguardRules()
            )
            writeManagedFile(
                relPath = "app/src/main/res/values/strings.xml",
                content = """
                <resources>
                    <string name="app_name">$escapedTitle</string>
                </resources>
                """.trimIndent() + "\n"
            )

            val mainManifest = File(projectDir, "app/src/main/AndroidManifest.xml")
            val rootManifest = File(projectDir, "AndroidManifest.xml")
            if (!mainManifest.exists() && !rootManifest.exists()) {
                writeManagedFile(
                    relPath = "app/src/main/AndroidManifest.xml",
                    content = buildAndroidManifestXml(pkgId)
                )
            } else {
                val manifestTarget = if (mainManifest.exists()) mainManifest else rootManifest
                val relM = manifestTarget.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                val orig = runCatching { manifestTarget.readText() }.getOrDefault("")
                if (orig.contains("<activity") && !orig.contains("android:exported")) {
                    backupDir.mkdirs()
                    createdBackup = true
                    val bak = File(backupDir, relM)
                    bak.parentFile?.mkdirs()
                    manifestTarget.copyTo(bak, overwrite = true)
                    manifestTarget.writeText(orig.replaceFirst("<activity", "<activity\n            android:exported=\"true\""))
                    repaired += relM
                }
            }
        }

        val isTkStudioSelf = pkgId == "com.tkofficial.tkstudio" ||
            project.name.replace("_", " ").contains("tk studio", ignoreCase = true)

        writeManagedFile(
            relPath = ".github/workflows/tk_android_ci.yml",
            content = buildGitHubActionsCiYaml(
                projectName = safeRootName,
                isWebProject = isWebOrScript,
                includeDualApkAndAab = isTkStudioSelf && !isWebOrScript
            )
        )

        val summary = buildString {
            append("Added ${created.size} build/CI file(s)")
            if (repaired.isNotEmpty()) append(", repaired ${repaired.size}")
            if (skipped.isNotEmpty()) append(", kept ${skipped.size} existing")
        }
        return TkGitScaffoldResult(
            createdFiles = created,
            repairedFiles = repaired,
            skippedFiles = skipped,
            backupDirPath = if (createdBackup) backupDir.absolutePath else null,
            summary = summary
        )
    }

    private fun buildSettingsGradleKts(rootName: String): String = """
        pluginManagement {
            repositories {
                google {
                    content {
                        includeGroupByRegex("com\\.android.*")
                        includeGroupByRegex("com\\.google.*")
                        includeGroupByRegex("androidx.*")
                    }
                }
                mavenCentral()
                gradlePluginPortal()
            }
        }
        dependencyResolutionManagement {
            repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
            repositories {
                google()
                mavenCentral()
            }
        }

        rootProject.name = "$rootName"
        include(":app")
    """.trimIndent() + "\n"

    private fun buildRootGradleKts(hasKotlin: Boolean, usesCompose: Boolean): String = buildString {
        appendLine("plugins {")
        appendLine("    alias(libs.plugins.android.application) apply false")
        if (hasKotlin) {
            appendLine("    alias(libs.plugins.kotlin.android) apply false")
        }
        if (usesCompose) {
            appendLine("    alias(libs.plugins.kotlin.compose) apply false")
        }
        appendLine("}")
    }

    private fun buildVersionCatalogToml(
        hasKotlin: Boolean,
        usesCompose: Boolean,
        usesRoom: Boolean,
        usesOkHttp: Boolean
    ): String = buildString {
        appendLine("[versions]")
        appendLine("""agp = "8.7.3"""")
        if (hasKotlin) appendLine("""kotlin = "2.0.21"""")
        appendLine("""coreKtx = "1.15.0"""")
        appendLine("""appcompat = "1.7.0"""")
        appendLine("""material = "1.12.0"""")
        if (usesCompose) {
            appendLine("""activityCompose = "1.10.0"""")
            appendLine("""composeBom = "2025.02.00"""")
        }
        if (usesRoom) appendLine("""room = "2.6.1"""")
        if (usesOkHttp) appendLine("""okhttp = "4.12.0"""")
        appendLine()
        appendLine("[libraries]")
        appendLine("""androidx-core-ktx = { group = "androidx.core", name = "core-ktx", version.ref = "coreKtx" }""")
        appendLine("""androidx-appcompat = { group = "androidx.appcompat", name = "appcompat", version.ref = "appcompat" }""")
        appendLine("""google-material = { group = "com.google.android.material", name = "material", version.ref = "material" }""")
        if (usesCompose) {
            appendLine("""androidx-activity-compose = { group = "androidx.activity", name = "activity-compose", version.ref = "activityCompose" }""")
            appendLine("""androidx-compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }""")
            appendLine("""androidx-compose-ui = { group = "androidx.compose.ui", name = "ui" }""")
            appendLine("""androidx-compose-material3 = { group = "androidx.compose.material3", name = "material3" }""")
        }
        if (usesRoom) {
            appendLine("""androidx-room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }""")
        }
        if (usesOkHttp) {
            appendLine("""okhttp-core = { group = "com.squareup.okhttp3", name = "okhttp", version.ref = "okhttp" }""")
        }
        appendLine()
        appendLine("[plugins]")
        appendLine("""android-application = { id = "com.android.application", version.ref = "agp" }""")
        if (hasKotlin) {
            appendLine("""kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }""")
        }
        if (usesCompose) {
            appendLine("""kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }""")
        }
    }

    private fun buildGradleWrapperProperties(): String = """
        distributionBase=GRADLE_USER_HOME
        distributionPath=wrapper/dists
        distributionUrl=https\://services.gradle.org/distributions/gradle-8.9-bin.zip
        networkTimeout=10000
        validateDistributionUrl=true
        zipStoreBase=GRADLE_USER_HOME
        zipStorePath=wrapper/dists
    """.trimIndent() + "\n"

    private fun buildGradleProperties(): String = """
        org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
        org.gradle.parallel=true
        android.useAndroidX=true
        android.nonTransitiveRClass=true
        kotlin.code.style=official
    """.trimIndent() + "\n"

    private fun buildAppGradleKts(
        packageId: String,
        hasKotlin: Boolean,
        usesCompose: Boolean,
        usesRoom: Boolean,
        usesOkHttp: Boolean
    ): String = buildString {
        appendLine("plugins {")
        appendLine("    alias(libs.plugins.android.application)")
        if (hasKotlin) appendLine("    alias(libs.plugins.kotlin.android)")
        if (usesCompose) appendLine("    alias(libs.plugins.kotlin.compose)")
        appendLine("}")
        appendLine()
        appendLine("android {")
        appendLine("""    namespace = "$packageId"""")
        appendLine("    compileSdk = 35")
        appendLine()
        appendLine("    defaultConfig {")
        appendLine("""        applicationId = "$packageId"""")
        appendLine("        minSdk = 24")
        appendLine("        targetSdk = 35")
        appendLine("        versionCode = 1")
        appendLine("""        versionName = "1.0.0"""")
        appendLine("    }")
        appendLine()
        appendLine("    buildTypes {")
        appendLine("        release {")
        appendLine("            isMinifyEnabled = true")
        appendLine("""            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")""")
        appendLine("        }")
        appendLine("    }")
        appendLine("    compileOptions {")
        appendLine("        sourceCompatibility = JavaVersion.VERSION_17")
        appendLine("        targetCompatibility = JavaVersion.VERSION_17")
        appendLine("    }")
        if (hasKotlin) {
            appendLine("    kotlinOptions {")
            appendLine("""        jvmTarget = "17"""")
            appendLine("    }")
        }
        if (usesCompose) {
            appendLine("    buildFeatures {")
            appendLine("        compose = true")
            appendLine("    }")
        }
        appendLine("}")
        appendLine()
        appendLine("dependencies {")
        appendLine("    implementation(libs.androidx.core.ktx)")
        appendLine("    implementation(libs.androidx.appcompat)")
        appendLine("    implementation(libs.google.material)")
        if (usesCompose) {
            appendLine("    implementation(libs.androidx.activity.compose)")
            appendLine("    implementation(platform(libs.androidx.compose.bom))")
            appendLine("    implementation(libs.androidx.compose.ui)")
            appendLine("    implementation(libs.androidx.compose.material3)")
        }
        if (usesRoom) appendLine("    implementation(libs.androidx.room.runtime)")
        if (usesOkHttp) appendLine("    implementation(libs.okhttp.core)")
        appendLine("}")
    }

    private fun buildProguardRules(): String = """
        # Keep MainActivity & public model serialization safe under R8
        -keep class * extends android.app.Activity { *; }
        -keepattributes Signature,InnerClasses,EnclosingMethod
    """.trimIndent() + "\n"

    private fun buildAndroidManifestXml(packageId: String): String = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android">
            <application
                android:allowBackup="false"
                android:label="@string/app_name">
                <activity
                    android:name=".MainActivity"
                    android:exported="true">
                    <intent-filter>
                        <action android:name="android.intent.action.MAIN" />
                        <category android:name="android.intent.category.LAUNCHER" />
                    </intent-filter>
                </activity>
            </application>
        </manifest>
    """.trimIndent() + "\n"

    private fun buildGitHubActionsCiYaml(
        projectName: String,
        isWebProject: Boolean,
        includeDualApkAndAab: Boolean = false
    ): String {
        val safeArtifactName = projectName.lowercase()
            .replace(Regex("[^a-z0-9._-]+"), "-")
            .trim('-')
            .ifBlank { "app" }
        return if (isWebProject && !includeDualApkAndAab) {
            """
            name: TK Studio Web Validation CI

            on:
              workflow_dispatch:
              push:
                branches: [ main, master ]

            permissions:
              contents: read

            jobs:
              validate:
                runs-on: ubuntu-latest
                steps:
                  - name: Checkout repository
                    uses: actions/checkout@v4

                  - name: Validate JSON and Static Web Files
                    run: |
                      find . -name "*.json" -not -path "./.git/*" -not -path "./node_modules/*" -exec python3 -m json.tool {} > /dev/null \;
                      echo "Web/Script workspace validated cleanly."
            """.trimIndent() + "\n"
        } else if (includeDualApkAndAab) {
            """
            name: TK Studio Android CI

            on:
              workflow_dispatch:
              push:
                branches: [ main, master ]

            permissions:
              contents: read

            jobs:
              build-aab-and-apk:
                runs-on: ubuntu-latest
                steps:
                  - name: Checkout repository
                    uses: actions/checkout@v4

                  - name: Set up JDK 21
                    uses: actions/setup-java@v4
                    with:
                      distribution: 'temurin'
                      java-version: '21'
                      cache: 'gradle'

                  - name: Set up Gradle 8.9
                    uses: gradle/actions/setup-gradle@v4
                    with:
                      gradle-version: '8.9'

                  - name: Ensure Gradle Wrapper Executable
                    if: hashFiles('gradlew') != ''
                    run: chmod +x gradlew

                  - name: Build Android App Bundle (AAB) & Debug APK
                    run: |
                      if [ -f "./gradle/wrapper/gradle-wrapper.jar" ]; then
                        ./gradlew :app:bundleDebug :app:assembleDebug --stacktrace
                      else
                        gradle :app:bundleDebug :app:assembleDebug --stacktrace
                      fi

                  - name: Verify Signed App Bundle (AAB) & APK
                    run: |
                      AAB_PATH=${'$'}(find app/build/outputs/bundle -name "*.aab" | head -n 1)
                      test -f "${'$'}AAB_PATH"
                      unzip -tq "${'$'}AAB_PATH"
                      jarsigner -verify "${'$'}AAB_PATH"
                      APK_PATH=${'$'}(find app/build/outputs/apk -name "*.apk" | head -n 1)
                      test -f "${'$'}APK_PATH"
                      unzip -tq "${'$'}APK_PATH"

                  - name: Upload TK Studio App Bundle (AAB)
                    uses: actions/upload-artifact@v4
                    with:
                      name: ${safeArtifactName}-debug-aab
                      path: app/build/outputs/bundle/**/*.aab
                      if-no-files-found: error

                  - name: Upload TK Studio Debug APK
                    uses: actions/upload-artifact@v4
                    with:
                      name: ${safeArtifactName}-debug-apk
                      path: app/build/outputs/apk/**/*.apk
                      if-no-files-found: error
            """.trimIndent() + "\n"
        } else {
            """
            name: TK Studio Android CI

            on:
              workflow_dispatch:
              push:
                branches: [ main, master ]

            permissions:
              contents: read

            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - name: Checkout repository
                    uses: actions/checkout@v4

                  - name: Set up JDK 17
                    uses: actions/setup-java@v4
                    with:
                      distribution: 'temurin'
                      java-version: '17'

                  - name: Set up Gradle 8.9
                    uses: gradle/actions/setup-gradle@v4
                    with:
                      gradle-version: '8.9'

                  - name: Build Debug & Release APK + AAB
                    run: |
                      if [ -f "./gradle/wrapper/gradle-wrapper.jar" ]; then
                        chmod +x gradlew
                        ./gradlew :app:assembleDebug :app:bundleDebug --stacktrace
                      else
                        gradle :app:assembleDebug :app:bundleDebug --stacktrace
                      fi

                  - name: Package DEX Inspection Bundle (.dex.zip)
                    run: |
                      mkdir -p dist_dex
                      APK_PATH=$(find app/build/outputs/apk -name "*.apk" | head -n 1)
                      if [ -n "${'$'}APK_PATH" ]; then
                        unzip -j "${'$'}APK_PATH" "classes*.dex" -d dist_dex || true
                        (cd dist_dex && zip -r "../${safeArtifactName}_dex_bundle.zip" .)
                      fi

                  - name: Upload APK, AAB & DEX Bundle Artifacts
                    uses: actions/upload-artifact@v4
                    with:
                      name: ${safeArtifactName}-android-artifacts
                      path: |
                        app/build/outputs/apk/**/*.apk
                        app/build/outputs/bundle/**/*.aab
                        *dex_bundle.zip
            """.trimIndent() + "\n"
        }
    }

    private fun sanitizePackageId(raw: String, fallbackProjectName: String): String {
        val candidate = raw.trim().lowercase()
        val validRegex = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
        if (validRegex.matches(candidate) && candidate != "com.tkofficial.webapp" && candidate != "com.tkofficial.app") {
            return candidate
        }
        val slug = fallbackProjectName.lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .ifBlank { "app" }
            .let { if (it.first().isDigit()) "app$it" else it }
        return if (validRegex.matches(candidate)) candidate else "com.tkofficial.$slug"
    }

    private fun escapeXml(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
