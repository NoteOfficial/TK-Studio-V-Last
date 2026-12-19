package com.example

import com.example.data.LocalGitEngine
import com.example.data.ProjectTemplateScaffolder
import com.example.data.WorkflowBuilderEngine
import com.example.data.tkgit.TkGitBuildScaffolderEngine
import com.example.model.DownloadedArtifactRecord
import com.example.model.ProjectCreationOptions
import com.example.model.ProjectType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GitHubCloudBuildTest {

    @Test
    fun workflowBuilderGeneratesWrapperSafeGradle89YamlForAllAndroidTemplates() {
        val androidCi = WorkflowBuilderEngine.buildWorkflowYaml(
            template = WorkflowBuilderEngine.WorkflowTemplate.ANDROID_GRADLE,
            branch = "main",
            enablePushTrigger = true,
            enablePullRequest = true,
            includeTests = true
        )
        assertTrue(androidCi.contains("gradle-version: '8.9'"))
        assertTrue(androidCi.contains("gradle/wrapper/gradle-wrapper.jar"))
        assertTrue(androidCi.contains("chmod +x gradlew && ./gradlew assembleDebug bundleDebug"))
        assertTrue(androidCi.contains("else gradle assembleDebug bundleDebug"))
        assertTrue(androidCi.contains("app-debug-apk"))
        assertTrue(androidCi.contains("app-debug-aab"))
        assertTrue(WorkflowBuilderEngine.validateYaml(androidCi).isEmpty())
        assertTrue(WorkflowBuilderEngine.auditWorkflow(androidCi).isValid)

        val testCi = WorkflowBuilderEngine.buildWorkflowYaml(
            template = WorkflowBuilderEngine.WorkflowTemplate.KOTLIN_TEST_CI,
            branch = "main",
            enablePushTrigger = false,
            enablePullRequest = true
        )
        assertTrue(testCi.contains("gradle-version: '8.9'"))
        assertTrue(testCi.contains("gradle/wrapper/gradle-wrapper.jar"))
        assertTrue(WorkflowBuilderEngine.validateYaml(testCi).isEmpty())

        val releaseCi = WorkflowBuilderEngine.buildWorkflowYaml(
            template = WorkflowBuilderEngine.WorkflowTemplate.SIGNED_RELEASE,
            branch = "main",
            enablePushTrigger = false,
            enablePullRequest = false,
            enableTagRelease = true,
            includeTests = true,
            includeSigningSecretsOnRelease = true
        )
        assertTrue(releaseCi.contains("gradle-version: '8.9'"))
        assertTrue(releaseCi.contains("gradle/wrapper/gradle-wrapper.jar"))
        assertTrue(releaseCi.contains("assembleRelease bundleRelease"))
        assertTrue(releaseCi.contains("app-release-aab"))
        assertTrue(WorkflowBuilderEngine.validateYaml(releaseCi).isEmpty())
    }

    @Test
    fun javaAndKotlinProjectsAutoSetupGradleWorkflowAndLocalGit() {
        val root = Files.createTempDirectory("tk_auto_ci_").toFile()
        try {
            listOf(ProjectType.JAVA_ANDROID, ProjectType.ANDROID_KOTLIN).forEach { type ->
                val projDir = File(root, type.name.lowercase()).apply { mkdirs() }
                val res = ProjectTemplateScaffolder.scaffoldProject(
                    dir = projDir,
                    title = "Auto ${type.label}",
                    type = type,
                    packageId = "com.example.auto.${type.name.lowercase()}",
                    options = ProjectCreationOptions(includeCiWorkflow = true, includeUnitTests = true)
                )
                assertTrue(res.createdFiles.isNotEmpty())
                val missing = TkGitBuildScaffolderEngine.inspectMissingBuildFiles(projDir, type)
                assertTrue("Expected zero missing files for $type, got $missing", missing.isEmpty())

                val ciFile = File(projDir, ".github/workflows/tk_android_ci.yml")
                assertTrue(ciFile.exists())
                val ciContent = ciFile.readText()
                assertTrue(ciContent.contains("gradle/actions/setup-gradle@v4"))
                assertTrue(ciContent.contains("gradle-version: '8.9'"))

                val initRes = LocalGitEngine.initRepo(projDir, "main")
                assertTrue(initRes.isSuccess)
                val commitRes = LocalGitEngine.commitStaged(
                    projectDir = projDir,
                    message = "Initial ${type.label} scaffold with Gradle & CI",
                    authorName = "TK Studio",
                    authorEmail = "dev@tkstudio.local",
                    stageAllIfEmpty = true
                )
                assertTrue(commitRes.isSuccess)
                val status = LocalGitEngine.inspectStatus(projDir)
                assertTrue(status.initialized)
                assertEquals("main", status.currentBranch)
                assertTrue(status.stagedFiles.isEmpty())
                assertTrue(status.unstagedFiles.isEmpty())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun downloadedArtifactRecordTracksExtractedAabPathIndependently() {
        val apkRec = DownloadedArtifactRecord(
            id = 1L,
            name = "app-debug-apk",
            localPath = "/tmp/app-debug-apk_1.zip",
            sizeBytes = 1024L,
            sha256 = "abc123",
            downloadedAt = 100L,
            extractedDirPath = "/tmp/extracted_1",
            extractedApkPath = "/tmp/extracted_1/app-debug.apk",
            extractedAabPath = null
        )
        assertEquals("/tmp/extracted_1/app-debug.apk", apkRec.extractedApkPath)
        assertFalse(apkRec.extractedAabPath != null)

        val aabRec = apkRec.copy(
            id = 2L,
            name = "app-debug-aab",
            extractedApkPath = null,
            extractedAabPath = "/tmp/extracted_2/app-debug.aab"
        )
        assertEquals("/tmp/extracted_2/app-debug.aab", aabRec.extractedAabPath)
        assertFalse(aabRec.extractedApkPath != null)
    }
}
