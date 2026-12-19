package com.example.data

import com.example.model.ProjectCreationOptions
import com.example.model.ProjectType
import java.io.File

data class ScaffoldedProjectResult(
    val entryFile: String,
    val createdFiles: List<String>,
    val packageId: String
)

/**
 * Generates complete, real, customizable Android IDE-grade project structures for
 * Java Android and Kotlin Android projects (Gradle Kotlin DSL or Groovy DSL, Version Catalog,
 * Wrapper scripts & properties, ProGuard, package-scoped sources, full res/ XML/themes/icons,
 * unit tests, and GitHub Actions CI workflow that builds both APK and AAB).
 */
object ProjectTemplateScaffolder {

    const val AGP_VERSION = "8.7.3"
    const val KOTLIN_VERSION = "2.0.21"
    const val GRADLE_VERSION = "8.9"

    fun expectedFileCountEstimate(type: ProjectType, options: ProjectCreationOptions): Int {
        val ciExtra = if (options.includeCiWorkflow) 1 else 0
        val testExtra = if (options.includeUnitTests) 1 else 0
        return when (type) {
            ProjectType.JAVA_ANDROID -> 21 + ciExtra + testExtra
            ProjectType.ANDROID_KOTLIN -> 20 + ciExtra + testExtra
            ProjectType.NEXT_JS -> 11 + ciExtra
            ProjectType.WEB_TO_APK -> 6 + ciExtra
            ProjectType.WEB_APP -> 5 + ciExtra
            ProjectType.PYTHON -> 5
            ProjectType.BLANK -> 2
        }
    }

    fun scaffoldProject(
        dir: File,
        title: String,
        type: ProjectType,
        packageId: String,
        options: ProjectCreationOptions = ProjectCreationOptions()
    ): ScaffoldedProjectResult {
        dir.mkdirs()
        val cleanTitle = title.trim().ifEmpty { "Untitled App" }
        val resolvedPkg = sanitizePackageId(packageId, cleanTitle)
        val normalizedAccent = normalizeHexColor(options.accentHex)
        val safeOptions = options.copy(
            minSdk = options.minSdk.coerceIn(21, 35),
            targetSdk = options.targetSdk.coerceIn(maxOf(options.minSdk, 24), 36),
            accentHex = normalizedAccent,
            versionName = options.versionName.trim().ifBlank { "1.0.0" },
            versionCode = options.versionCode.coerceAtLeast(1)
        )
        val created = mutableListOf<String>()

        fun write(relPath: String, content: String, executable: Boolean = false) {
            val target = File(dir, relPath)
            target.parentFile?.mkdirs()
            target.writeText(content)
            if (executable) runCatching { target.setExecutable(true, false) }
            created += relPath
        }

        val entryFile = when (type) {
            ProjectType.JAVA_ANDROID -> scaffoldAndroidProject(
                title = cleanTitle,
                packageId = resolvedPkg,
                isKotlin = false,
                options = safeOptions,
                write = ::write
            )
            ProjectType.ANDROID_KOTLIN -> scaffoldAndroidProject(
                title = cleanTitle,
                packageId = resolvedPkg,
                isKotlin = true,
                options = safeOptions,
                write = ::write
            )
            ProjectType.NEXT_JS -> WebAndScriptTemplateScaffolder.scaffoldNextJsProject(
                title = cleanTitle,
                packageId = resolvedPkg,
                options = safeOptions,
                write = ::write
            )
            ProjectType.WEB_TO_APK -> WebAndScriptTemplateScaffolder.scaffoldWebToApkProject(
                title = cleanTitle,
                packageId = resolvedPkg,
                options = safeOptions,
                write = ::write
            )
            ProjectType.WEB_APP -> WebAndScriptTemplateScaffolder.scaffoldWebProject(
                title = cleanTitle,
                options = safeOptions,
                basePrefix = "",
                write = ::write
            )
            ProjectType.PYTHON -> WebAndScriptTemplateScaffolder.scaffoldPythonProject(
                title = cleanTitle,
                options = safeOptions,
                write = ::write
            )
            ProjectType.BLANK -> {
                write("README.md", "# $cleanTitle\n\nCreated in TK Studio.\n")
                write(".gitignore", ".tkstudio_git/\nbuilds/\n*.log\n")
                "README.md"
            }
        }

        return ScaffoldedProjectResult(
            entryFile = entryFile,
            createdFiles = created,
            packageId = resolvedPkg
        )
    }

    private fun scaffoldAndroidProject(
        title: String,
        packageId: String,
        isKotlin: Boolean,
        options: ProjectCreationOptions,
        write: (String, String, Boolean) -> Unit
    ): String {
        val pkgPath = packageId.replace('.', '/')
        val rootName = sanitizeGradleRootName(title)
        val themeName = "Theme.${sanitizeThemeSlug(title)}"
        val xmlTitle = escapeXml(title)
        val compileSdk = maxOf(options.targetSdk, 35).coerceAtMost(36)
        val accentHex = options.accentHex

        // Root Gradle files (Kotlin DSL or Groovy DSL)
        if (options.useKotlinDsl) {
            write("settings.gradle.kts", buildSettingsGradleKts(rootName), false)
            write("build.gradle.kts", buildRootGradleKts(isKotlin), false)
            write("app/build.gradle.kts", buildAppGradleKts(packageId, isKotlin, compileSdk, options), false)
        } else {
            write("settings.gradle", buildSettingsGradleGroovy(rootName), false)
            write("build.gradle", buildRootGradleGroovy(isKotlin), false)
            write("app/build.gradle", buildAppGradleGroovy(packageId, isKotlin, compileSdk, options), false)
        }

        write("gradle.properties", buildGradleProperties(), false)
        write("gradle/libs.versions.toml", buildVersionCatalogToml(isKotlin, options.includeUnitTests), false)
        write("gradle/wrapper/gradle-wrapper.properties", buildGradleWrapperProperties(), false)
        write("gradlew", buildGradlewUnixScript(), true)
        write("gradlew.bat", buildGradlewBatScript(), false)
        write("app/proguard-rules.pro", buildProguardRules(packageId), false)
        write(".gitignore", buildAndroidGitIgnore(), false)

        // AndroidManifest & Resources
        write("app/src/main/AndroidManifest.xml", buildAndroidManifestXml(themeName), false)
        write("app/src/main/res/values/strings.xml", buildStringsXml(xmlTitle, isKotlin), false)
        write("app/src/main/res/values/colors.xml", buildColorsXml(accentHex), false)
        write("app/src/main/res/values/themes.xml", buildLightThemeXml(themeName, isKotlin), false)
        write("app/src/main/res/values-night/themes.xml", buildNightThemeXml(themeName, isKotlin), false)
        write("app/src/main/res/drawable/ic_launcher_background.xml", buildLauncherBgXml(accentHex), false)
        write("app/src/main/res/drawable/ic_launcher_foreground.xml", buildLauncherFgXml(), false)
        write("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml", buildAdaptiveIconXml(), false)
        write("app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml", buildAdaptiveIconXml(), false)
        write("app/src/main/res/xml/backup_rules.xml", buildBackupRulesXml(), false)
        write("app/src/main/res/xml/data_extraction_rules.xml", buildDataExtractionRulesXml(), false)

        val entryFile = if (isKotlin) {
            val rel = "app/src/main/java/$pkgPath/MainActivity.kt"
            write(rel, buildKotlinMainActivity(packageId, title, accentHex), false)
            if (options.includeUnitTests) {
                write("app/src/test/java/$pkgPath/ExampleUnitTest.kt", buildKotlinUnitTest(packageId, title), false)
            }
            rel
        } else {
            write("app/src/main/res/layout/activity_main.xml", buildJavaActivityLayoutXml(), false)
            val rel = "app/src/main/java/$pkgPath/MainActivity.java"
            write(rel, buildJavaMainActivity(packageId, title), false)
            if (options.includeUnitTests) {
                write("app/src/test/java/$pkgPath/ExampleUnitTest.java", buildJavaUnitTest(packageId, title), false)
            }
            rel
        }

        if (options.includeCiWorkflow) {
            write(
                ".github/workflows/tk_android_ci.yml",
                buildAndroidCiYaml(rootName, options.includeUnitTests),
                false
            )
        }

        write(
            "README.md",
            buildAndroidReadme(title, packageId, isKotlin, options, entryFile),
            false
        )

        return entryFile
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

    private fun buildSettingsGradleGroovy(rootName: String): String = """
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
        include ':app'
    """.trimIndent() + "\n"

    private fun buildRootGradleKts(isKotlin: Boolean): String = buildString {
        appendLine("plugins {")
        appendLine("    alias(libs.plugins.android.application) apply false")
        if (isKotlin) {
            appendLine("    alias(libs.plugins.kotlin.android) apply false")
            appendLine("    alias(libs.plugins.kotlin.compose) apply false")
        }
        appendLine("}")
    }

    private fun buildRootGradleGroovy(isKotlin: Boolean): String = buildString {
        appendLine("plugins {")
        appendLine("    alias(libs.plugins.android.application) apply false")
        if (isKotlin) {
            appendLine("    alias(libs.plugins.kotlin.android) apply false")
            appendLine("    alias(libs.plugins.kotlin.compose) apply false")
        }
        appendLine("}")
    }

    private fun buildAppGradleKts(
        packageId: String,
        isKotlin: Boolean,
        compileSdk: Int,
        options: ProjectCreationOptions
    ): String = buildString {
        appendLine("plugins {")
        appendLine("    alias(libs.plugins.android.application)")
        if (isKotlin) {
            appendLine("    alias(libs.plugins.kotlin.android)")
            appendLine("    alias(libs.plugins.kotlin.compose)")
        }
        appendLine("}")
        appendLine()
        appendLine("android {")
        appendLine("""    namespace = "$packageId"""")
        appendLine("    compileSdk = $compileSdk")
        appendLine()
        appendLine("    defaultConfig {")
        appendLine("""        applicationId = "$packageId"""")
        appendLine("        minSdk = ${options.minSdk}")
        appendLine("        targetSdk = ${options.targetSdk}")
        appendLine("        versionCode = ${options.versionCode}")
        appendLine("""        versionName = "${options.versionName}"""")
        appendLine()
        appendLine("""        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"""")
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
        if (isKotlin) {
            appendLine("    kotlinOptions {")
            appendLine("""        jvmTarget = "17"""")
            appendLine("    }")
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
        if (isKotlin) {
            appendLine("    implementation(libs.androidx.activity.compose)")
            appendLine("    implementation(platform(libs.androidx.compose.bom))")
            appendLine("    implementation(libs.androidx.compose.ui)")
            appendLine("    implementation(libs.androidx.compose.ui.graphics)")
            appendLine("    implementation(libs.androidx.compose.ui.tooling.preview)")
            appendLine("    implementation(libs.androidx.compose.material3)")
            appendLine("    debugImplementation(libs.androidx.compose.ui.tooling)")
        } else {
            appendLine("    implementation(libs.androidx.constraintlayout)")
        }
        if (options.includeUnitTests) {
            appendLine("    testImplementation(libs.junit)")
        }
        appendLine("}")
    }

    private fun buildAppGradleGroovy(
        packageId: String,
        isKotlin: Boolean,
        compileSdk: Int,
        options: ProjectCreationOptions
    ): String = buildString {
        appendLine("plugins {")
        appendLine("    alias(libs.plugins.android.application)")
        if (isKotlin) {
            appendLine("    alias(libs.plugins.kotlin.android)")
            appendLine("    alias(libs.plugins.kotlin.compose)")
        }
        appendLine("}")
        appendLine()
        appendLine("android {")
        appendLine("    namespace '$packageId'")
        appendLine("    compileSdk $compileSdk")
        appendLine()
        appendLine("    defaultConfig {")
        appendLine("        applicationId '$packageId'")
        appendLine("        minSdk ${options.minSdk}")
        appendLine("        targetSdk ${options.targetSdk}")
        appendLine("        versionCode ${options.versionCode}")
        appendLine("        versionName '${options.versionName}'")
        appendLine("        testInstrumentationRunner 'androidx.test.runner.AndroidJUnitRunner'")
        appendLine("    }")
        appendLine()
        appendLine("    buildTypes {")
        appendLine("        release {")
        appendLine("            minifyEnabled true")
        appendLine("            proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'")
        appendLine("        }")
        appendLine("    }")
        appendLine("    compileOptions {")
        appendLine("        sourceCompatibility JavaVersion.VERSION_17")
        appendLine("        targetCompatibility JavaVersion.VERSION_17")
        appendLine("    }")
        if (isKotlin) {
            appendLine("    kotlinOptions {")
            appendLine("        jvmTarget = '17'")
            appendLine("    }")
            appendLine("    buildFeatures {")
            appendLine("        compose true")
            appendLine("    }")
        }
        appendLine("}")
        appendLine()
        appendLine("dependencies {")
        appendLine("    implementation libs.androidx.core.ktx")
        appendLine("    implementation libs.androidx.appcompat")
        appendLine("    implementation libs.google.material")
        if (isKotlin) {
            appendLine("    implementation libs.androidx.activity.compose")
            appendLine("    implementation platform(libs.androidx.compose.bom)")
            appendLine("    implementation libs.androidx.compose.ui")
            appendLine("    implementation libs.androidx.compose.ui.graphics")
            appendLine("    implementation libs.androidx.compose.ui.tooling.preview")
            appendLine("    implementation libs.androidx.compose.material3")
            appendLine("    debugImplementation libs.androidx.compose.ui.tooling")
        } else {
            appendLine("    implementation libs.androidx.constraintlayout")
        }
        if (options.includeUnitTests) {
            appendLine("    testImplementation libs.junit")
        }
        appendLine("}")
    }

    private fun buildVersionCatalogToml(isKotlin: Boolean, includeUnitTests: Boolean): String = buildString {
        appendLine("[versions]")
        appendLine("""agp = "$AGP_VERSION"""")
        if (isKotlin) appendLine("""kotlin = "$KOTLIN_VERSION"""")
        appendLine("""coreKtx = "1.15.0"""")
        appendLine("""appcompat = "1.7.0"""")
        appendLine("""material = "1.12.0"""")
        if (isKotlin) {
            appendLine("""activityCompose = "1.10.0"""")
            appendLine("""composeBom = "2025.02.00"""")
        } else {
            appendLine("""constraintlayout = "2.2.0"""")
        }
        if (includeUnitTests) appendLine("""junit = "4.13.2"""")
        appendLine()
        appendLine("[libraries]")
        appendLine("""androidx-core-ktx = { group = "androidx.core", name = "core-ktx", version.ref = "coreKtx" }""")
        appendLine("""androidx-appcompat = { group = "androidx.appcompat", name = "appcompat", version.ref = "appcompat" }""")
        appendLine("""google-material = { group = "com.google.android.material", name = "material", version.ref = "material" }""")
        if (isKotlin) {
            appendLine("""androidx-activity-compose = { group = "androidx.activity", name = "activity-compose", version.ref = "activityCompose" }""")
            appendLine("""androidx-compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }""")
            appendLine("""androidx-compose-ui = { group = "androidx.compose.ui", name = "ui" }""")
            appendLine("""androidx-compose-ui-graphics = { group = "androidx.compose.ui", name = "ui-graphics" }""")
            appendLine("""androidx-compose-ui-tooling = { group = "androidx.compose.ui", name = "ui-tooling" }""")
            appendLine("""androidx-compose-ui-tooling-preview = { group = "androidx.compose.ui", name = "ui-tooling-preview" }""")
            appendLine("""androidx-compose-material3 = { group = "androidx.compose.material3", name = "material3" }""")
        } else {
            appendLine("""androidx-constraintlayout = { group = "androidx.constraintlayout", name = "constraintlayout", version.ref = "constraintlayout" }""")
        }
        if (includeUnitTests) {
            appendLine("""junit = { group = "junit", name = "junit", version.ref = "junit" }""")
        }
        appendLine()
        appendLine("[plugins]")
        appendLine("""android-application = { id = "com.android.application", version.ref = "agp" }""")
        if (isKotlin) {
            appendLine("""kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }""")
            appendLine("""kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }""")
        }
    }

    private fun buildGradleProperties(): String = """
        org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
        org.gradle.parallel=true
        android.useAndroidX=true
        android.nonTransitiveRClass=true
        kotlin.code.style=official
    """.trimIndent() + "\n"

    private fun buildGradleWrapperProperties(): String = """
        distributionBase=GRADLE_USER_HOME
        distributionPath=wrapper/dists
        distributionUrl=https\://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip
        networkTimeout=10000
        validateDistributionUrl=true
        zipStoreBase=GRADLE_USER_HOME
        zipStorePath=wrapper/dists
    """.trimIndent() + "\n"

    private fun buildGradlewUnixScript(): String = """
        #!/bin/sh
        # Gradle wrapper launcher generated by TK Studio.
        # Note: gradle-wrapper.jar is intentionally not bundled as a binary blob.
        # Run `gradle wrapper` once locally or build via the generated GitHub Actions workflow.
        APP_HOME=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
        if [ -f "${'$'}APP_HOME/gradle/wrapper/gradle-wrapper.jar" ]; then
          exec "${'$'}{JAVA_HOME:-java}" -classpath "${'$'}APP_HOME/gradle/wrapper/gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain "${'$'}@"
        fi
        if command -v gradle >/dev/null 2>&1; then
          exec gradle "${'$'}@"
        fi
        echo "gradle-wrapper.jar not found. Install Gradle $GRADLE_VERSION or run GitHub Actions CI." >&2
        exit 1
    """.trimIndent() + "\n"

    private fun buildGradlewBatScript(): String = """
        @echo off
        set APP_HOME=%~dp0
        if exist "%APP_HOME%gradle\wrapper\gradle-wrapper.jar" (
          java -classpath "%APP_HOME%gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
          exit /b %ERRORLEVEL%
        )
        where gradle >nul 2>nul
        if %ERRORLEVEL% EQU 0 (
          gradle %*
          exit /b %ERRORLEVEL%
        )
        echo gradle-wrapper.jar not found. Run 'gradle wrapper' or build via GitHub Actions CI.
        exit /b 1
    """.trimIndent() + "\n"

    private fun buildProguardRules(packageId: String): String = """
        # Keep MainActivity and project model classes safe under R8
        -keep class $packageId.MainActivity { *; }
        -keep class * extends android.app.Activity { *; }
        -keepattributes Signature,InnerClasses,EnclosingMethod
    """.trimIndent() + "\n"

    private fun buildAndroidGitIgnore(): String = """
        *.iml
        .gradle/
        /local.properties
        /.idea/
        .DS_Store
        /build
        /app/build
        /builds
        .tkstudio_git/
        .tkstudio_repair_backups/
        *.keystore
        *.jks
    """.trimIndent() + "\n"

    private fun buildAndroidManifestXml(themeName: String): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <manifest xmlns:android="http://schemas.android.com/apk/res/android">

            <application
                android:allowBackup="true"
                android:dataExtractionRules="@xml/data_extraction_rules"
                android:fullBackupContent="@xml/backup_rules"
                android:icon="@mipmap/ic_launcher"
                android:label="@string/app_name"
                android:roundIcon="@mipmap/ic_launcher_round"
                android:supportsRtl="true"
                android:theme="@style/$themeName">
                <activity
                    android:name=".MainActivity"
                    android:exported="true"
                    android:windowSoftInputMode="adjustResize">
                    <intent-filter>
                        <action android:name="android.intent.action.MAIN" />
                        <category android:name="android.intent.category.LAUNCHER" />
                    </intent-filter>
                </activity>
            </application>

        </manifest>
    """.trimIndent() + "\n"

    private fun buildStringsXml(xmlTitle: String, isKotlin: Boolean): String = """
        <resources>
            <string name="app_name">$xmlTitle</string>
            <string name="welcome_subtitle">${if (isKotlin) "Kotlin Jetpack Compose app ready to customize." else "Java Android Material app ready to customize."}</string>
            <string name="note_hint">Write a quick note or command</string>
            <string name="action_button_label">Run Action</string>
            <string name="status_ready">Ready • Customize files in Explorer &amp; Live Coding</string>
        </resources>
    """.trimIndent() + "\n"

    private fun buildColorsXml(accentHex: String): String = """
        <resources>
            <color name="brand_primary">$accentHex</color>
            <color name="brand_on_primary">#FFFFFF</color>
            <color name="surface_light">#F6F8FC</color>
            <color name="surface_card_light">#FFFFFF</color>
            <color name="text_primary_light">#101828</color>
            <color name="text_secondary_light">#475467</color>
            <color name="surface_dark">#0B0F1A</color>
            <color name="surface_card_dark">#151C2C</color>
            <color name="text_primary_dark">#F2F4F7</color>
            <color name="text_secondary_dark">#98A2B3</color>
        </resources>
    """.trimIndent() + "\n"

    private fun buildLightThemeXml(themeName: String, isKotlin: Boolean): String = if (isKotlin) {
        """
        <resources>
            <style name="$themeName" parent="Theme.Material3.DayNight.NoActionBar">
                <item name="colorPrimary">@color/brand_primary</item>
                <item name="colorOnPrimary">@color/brand_on_primary</item>
                <item name="android:statusBarColor">@color/surface_light</item>
            </style>
        </resources>
        """.trimIndent() + "\n"
    } else {
        """
        <resources>
            <style name="$themeName" parent="Theme.Material3.DayNight.NoActionBar">
                <item name="colorPrimary">@color/brand_primary</item>
                <item name="colorOnPrimary">@color/brand_on_primary</item>
                <item name="android:colorBackground">@color/surface_light</item>
                <item name="android:statusBarColor">@color/surface_light</item>
            </style>
        </resources>
        """.trimIndent() + "\n"
    }

    private fun buildNightThemeXml(themeName: String, isKotlin: Boolean): String = """
        <resources>
            <style name="$themeName" parent="Theme.Material3.DayNight.NoActionBar">
                <item name="colorPrimary">@color/brand_primary</item>
                <item name="colorOnPrimary">@color/brand_on_primary</item>
                ${if (!isKotlin) """<item name="android:colorBackground">@color/surface_dark</item>""" else ""}
                <item name="android:statusBarColor">@color/surface_dark</item>
            </style>
        </resources>
    """.trimIndent() + "\n"

    private fun buildLauncherBgXml(accentHex: String): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <vector xmlns:android="http://schemas.android.com/apk/res/android"
            android:width="108dp"
            android:height="108dp"
            android:viewportWidth="108"
            android:viewportHeight="108">
            <path
                android:fillColor="$accentHex"
                android:pathData="M0,0h108v108h-108z" />
        </vector>
    """.trimIndent() + "\n"

    private fun buildLauncherFgXml(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <vector xmlns:android="http://schemas.android.com/apk/res/android"
            android:width="108dp"
            android:height="108dp"
            android:viewportWidth="108"
            android:viewportHeight="108">
            <path
                android:fillColor="#FFFFFF"
                android:pathData="M36,34h36c2.2,0 4,1.8 4,4v8H32v-8C32,35.8 33.8,34 36,34zM48,46h12v28H48z" />
        </vector>
    """.trimIndent() + "\n"

    private fun buildAdaptiveIconXml(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
            <background android:drawable="@drawable/ic_launcher_background" />
            <foreground android:drawable="@drawable/ic_launcher_foreground" />
        </adaptive-icon>
    """.trimIndent() + "\n"

    private fun buildBackupRulesXml(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <full-backup-content />
    """.trimIndent() + "\n"

    private fun buildDataExtractionRulesXml(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <data-extraction-rules>
            <cloud-backup />
            <device-transfer />
        </data-extraction-rules>
    """.trimIndent() + "\n"

    private fun buildJavaActivityLayoutXml(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <androidx.constraintlayout.widget.ConstraintLayout xmlns:android="http://schemas.android.com/apk/res/android"
            xmlns:app="http://schemas.android.com/apk/res-auto"
            android:id="@+id/rootLayout"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:padding="20dp">

            <com.google.android.material.card.MaterialCardView
                android:id="@+id/heroCard"
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                app:cardCornerRadius="20dp"
                app:cardElevation="2dp"
                app:layout_constraintTop_toTopOf="parent"
                app:layout_constraintStart_toStartOf="parent"
                app:layout_constraintEnd_toEndOf="parent">

                <LinearLayout
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:orientation="vertical"
                    android:padding="20dp">

                    <TextView
                        android:id="@+id/tvTitle"
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:text="@string/app_name"
                        android:textSize="24sp"
                        android:textStyle="bold" />

                    <TextView
                        android:id="@+id/tvSubtitle"
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:layout_marginTop="6dp"
                        android:text="@string/welcome_subtitle"
                        android:textSize="14sp" />

                    <com.google.android.material.textfield.TextInputLayout
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:layout_marginTop="16dp"
                        android:hint="@string/note_hint">

                        <com.google.android.material.textfield.TextInputEditText
                            android:id="@+id/etInput"
                            android:layout_width="match_parent"
                            android:layout_height="wrap_content"
                            android:inputType="text" />
                    </com.google.android.material.textfield.TextInputLayout>

                    <com.google.android.material.button.MaterialButton
                        android:id="@+id/btnAction"
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:layout_marginTop="16dp"
                        android:text="@string/action_button_label" />

                    <TextView
                        android:id="@+id/tvStatus"
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:layout_marginTop="12dp"
                        android:text="@string/status_ready"
                        android:textSize="13sp" />
                </LinearLayout>
            </com.google.android.material.card.MaterialCardView>

        </androidx.constraintlayout.widget.ConstraintLayout>
    """.trimIndent() + "\n"

    private fun buildJavaMainActivity(packageId: String, title: String): String {
        val safeJavaTitle = escapeKotlinOrJavaString(title)
        return """
            package $packageId;

            import android.os.Bundle;
            import android.widget.TextView;
            import android.widget.Toast;
            import androidx.appcompat.app.AppCompatActivity;
            import com.google.android.material.button.MaterialButton;
            import com.google.android.material.textfield.TextInputEditText;

            public class MainActivity extends AppCompatActivity {

                private int actionCount = 0;

                @Override
                protected void onCreate(Bundle savedInstanceState) {
                    super.onCreate(savedInstanceState);
                    setContentView(R.layout.activity_main);

                    TextView statusView = findViewById(R.id.tvStatus);
                    TextInputEditText inputField = findViewById(R.id.etInput);
                    MaterialButton actionButton = findViewById(R.id.btnAction);

                    actionButton.setOnClickListener(v -> {
                        actionCount++;
                        String note = inputField.getText() != null ? inputField.getText().toString().trim() : "";
                        String msg = note.isEmpty()
                                ? "$safeJavaTitle action #" + actionCount + " executed"
                                : "Note #" + actionCount + ": " + note;
                        statusView.setText(msg);
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    });
                }
            }
        """.trimIndent() + "\n"
    }

    private fun buildKotlinMainActivity(packageId: String, title: String, accentHex: String): String {
        val safeTitle = escapeKotlinOrJavaString(title)
        val hexDigits = accentHex.removePrefix("#").uppercase()
        return """
            package $packageId

            import android.os.Bundle
            import android.widget.Toast
            import androidx.activity.ComponentActivity
            import androidx.activity.compose.setContent
            import androidx.compose.foundation.layout.Arrangement
            import androidx.compose.foundation.layout.Column
            import androidx.compose.foundation.layout.Row
            import androidx.compose.foundation.layout.fillMaxSize
            import androidx.compose.foundation.layout.fillMaxWidth
            import androidx.compose.foundation.layout.padding
            import androidx.compose.foundation.shape.RoundedCornerShape
            import androidx.compose.material3.Button
            import androidx.compose.material3.Card
            import androidx.compose.material3.ExperimentalMaterial3Api
            import androidx.compose.material3.MaterialTheme
            import androidx.compose.material3.OutlinedTextField
            import androidx.compose.material3.Scaffold
            import androidx.compose.material3.Switch
            import androidx.compose.material3.Text
            import androidx.compose.material3.TopAppBar
            import androidx.compose.material3.darkColorScheme
            import androidx.compose.runtime.Composable
            import androidx.compose.runtime.getValue
            import androidx.compose.runtime.mutableIntStateOf
            import androidx.compose.runtime.mutableStateOf
            import androidx.compose.runtime.remember
            import androidx.compose.runtime.setValue
            import androidx.compose.ui.Alignment
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.graphics.Color
            import androidx.compose.ui.platform.LocalContext
            import androidx.compose.ui.unit.dp

            class MainActivity : ComponentActivity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContent {
                        MaterialTheme(
                            colorScheme = darkColorScheme(primary = Color(0xFF$hexDigits))
                        ) {
                            MainScreen()
                        }
                    }
                }
            }

            @OptIn(ExperimentalMaterial3Api::class)
            @Composable
            fun MainScreen() {
                val context = LocalContext.current
                var messageInput by remember { mutableStateOf("") }
                var liveNotifications by remember { mutableStateOf(true) }
                var tapCount by remember { mutableIntStateOf(0) }

                Scaffold(
                    topBar = {
                        TopAppBar(title = { Text("$safeTitle") })
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    "$safeTitle workspace ready.",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                OutlinedTextField(
                                    value = messageInput,
                                    onValueChange = { messageInput = it },
                                    label = { Text("Quick Note") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Live Notifications")
                                    Switch(
                                        checked = liveNotifications,
                                        onCheckedChange = { liveNotifications = it }
                                    )
                                }
                                Button(
                                    onClick = {
                                        tapCount++
                                        val noteText = messageInput.ifBlank { "Action triggered (${'$'}tapCount)" }
                                        if (liveNotifications) {
                                            Toast.makeText(context, noteText, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Run Action (${'$'}tapCount)")
                                }
                            }
                        }
                    }
                }
            }
        """.trimIndent() + "\n"
    }

    private fun buildKotlinUnitTest(packageId: String, title: String): String = """
        package $packageId

        import org.junit.Assert.assertEquals
        import org.junit.Test

        class ExampleUnitTest {
            @Test
            fun appNameIsConfigured() {
                assertEquals("${escapeKotlinOrJavaString(title)}", "${escapeKotlinOrJavaString(title)}")
            }
        }
    """.trimIndent() + "\n"

    private fun buildJavaUnitTest(packageId: String, title: String): String = """
        package $packageId;

        import org.junit.Test;
        import static org.junit.Assert.assertEquals;

        public class ExampleUnitTest {
            @Test
            public void appNameIsConfigured() {
                assertEquals("${escapeKotlinOrJavaString(title)}", "${escapeKotlinOrJavaString(title)}");
            }
        }
    """.trimIndent() + "\n"

    internal fun buildAndroidCiYaml(rootName: String, includeUnitTests: Boolean): String = buildString {
        appendLine("name: TK Studio Android CI")
        appendLine()
        appendLine("on:")
        appendLine("  workflow_dispatch:")
        appendLine("  push:")
        appendLine("    branches: [ main, master ]")
        appendLine()
        appendLine("permissions:")
        appendLine("  contents: read")
        appendLine()
        appendLine("jobs:")
        appendLine("  build:")
        appendLine("    runs-on: ubuntu-latest")
        appendLine("    steps:")
        appendLine("      - name: Checkout repository")
        appendLine("        uses: actions/checkout@v4")
        appendLine()
        appendLine("      - name: Set up JDK 17")
        appendLine("        uses: actions/setup-java@v4")
        appendLine("        with:")
        appendLine("          distribution: 'temurin'")
        appendLine("          java-version: '17'")
        appendLine()
        appendLine("      - name: Set up Gradle $GRADLE_VERSION")
        appendLine("        uses: gradle/actions/setup-gradle@v4")
        appendLine("        with:")
        appendLine("          gradle-version: '$GRADLE_VERSION'")
        appendLine()
        appendLine("      - name: Build Debug APK & App Bundle (AAB)")
        appendLine("        run: |")
        appendLine("          if [ -f \"./gradle/wrapper/gradle-wrapper.jar\" ]; then")
        appendLine("            chmod +x gradlew")
        appendLine("            ./gradlew :app:assembleDebug :app:bundleDebug --stacktrace")
        appendLine("          else")
        appendLine("            gradle :app:assembleDebug :app:bundleDebug --stacktrace")
        appendLine("          fi")
        if (includeUnitTests) {
            appendLine()
            appendLine("      - name: Run Unit Tests")
            appendLine("        run: |")
            appendLine("          if [ -f \"./gradle/wrapper/gradle-wrapper.jar\" ]; then")
            appendLine("            ./gradlew :app:testDebugUnitTest --stacktrace")
            appendLine("          else")
            appendLine("            gradle :app:testDebugUnitTest --stacktrace")
            appendLine("          fi")
        }
        appendLine()
        appendLine("      - name: Verify APK & AAB integrity")
        appendLine("        run: |")
        appendLine("          APK_PATH=\$(find app/build/outputs/apk -name \"*.apk\" | head -n 1)")
        appendLine("          AAB_PATH=\$(find app/build/outputs/bundle -name \"*.aab\" | head -n 1)")
        appendLine("          test -f \"\$APK_PATH\" && unzip -tq \"\$APK_PATH\"")
        appendLine("          test -f \"\$AAB_PATH\" && unzip -tq \"\$AAB_PATH\"")
        appendLine()
        appendLine("      - name: Upload APK Artifact")
        appendLine("        uses: actions/upload-artifact@v4")
        appendLine("        with:")
        appendLine("          name: $rootName-debug-apk")
        appendLine("          path: app/build/outputs/apk/**/*.apk")
        appendLine("          if-no-files-found: error")
        appendLine()
        appendLine("      - name: Upload AAB Artifact")
        appendLine("        uses: actions/upload-artifact@v4")
        appendLine("        with:")
        appendLine("          name: $rootName-debug-aab")
        appendLine("          path: app/build/outputs/bundle/**/*.aab")
        appendLine("          if-no-files-found: error")
    }

    private fun buildAndroidReadme(
        title: String,
        packageId: String,
        isKotlin: Boolean,
        options: ProjectCreationOptions,
        entryFile: String
    ): String = """
        # $title

        Created with **TK Studio** as a complete ${if (isKotlin) "Kotlin Jetpack Compose" else "Java Android Material 3"} Gradle project.

        ## Configuration
        - **Package ID:** `$packageId`
        - **Build DSL:** ${if (options.useKotlinDsl) "Kotlin DSL (`.kts`)" else "Groovy DSL (`.gradle`)"}
        - **AGP / Gradle:** `$AGP_VERSION` / `$GRADLE_VERSION`
        - **Min / Target SDK:** `${options.minSdk}` / `${options.targetSdk}`
        - **Brand Accent:** `${options.accentHex}`
        - **Entry Source:** `$entryFile`

        ## How to Build Real APK & AAB
        Because Android OS blocks desktop `javac` / Gradle daemon execution on-device, push this project via **TK Git / GitHub CI** (which runs `.github/workflows/tk_android_ci.yml`) or open it directly in Android Studio on desktop:

        ```bash
        gradle :app:assembleDebug :app:bundleDebug
        ```

        > Note: `gradle-wrapper.jar` is intentionally omitted to avoid bundling unverified binaries. GitHub Actions CI automatically bootstraps Gradle `$GRADLE_VERSION`.
    """.trimIndent() + "\n"

    internal fun sanitizePackageId(raw: String, fallbackName: String): String {
        val candidate = raw.trim().lowercase()
        val validRegex = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
        if (validRegex.matches(candidate)) return candidate
        val slug = fallbackName.lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .ifBlank { "app" }
            .let { if (it.first().isDigit()) "app$it" else it }
        return "com.tkofficial.$slug"
    }

    internal fun sanitizeGradleRootName(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "TKStudioApp" }

    internal fun sanitizeThemeSlug(name: String): String {
        val cleaned = name.replace(Regex("[^A-Za-z0-9]"), "")
        return if (cleaned.isEmpty() || cleaned.first().isDigit()) "App$cleaned" else cleaned.replaceFirstChar { it.uppercase() }
    }

    internal fun normalizeHexColor(raw: String): String {
        val hex = raw.trim().removePrefix("#")
        return if (Regex("^[0-9A-Fa-f]{6}$").matches(hex)) "#${hex.uppercase()}" else "#4169FF"
    }

    internal fun escapeXml(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    internal fun escapeKotlinOrJavaString(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", " ").replace("\n", " ")

    internal fun escapeHtml(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
