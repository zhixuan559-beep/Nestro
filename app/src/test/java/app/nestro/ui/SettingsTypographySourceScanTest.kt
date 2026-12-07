package app.nestro.ui

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * 第十一轮第 5 项：设置子页排版防回退——已迁移文件不许再出现 MaterialTheme.typography，
 * 字阶只走 NestroTypeScale、与主设置页同一标准。
 */
class SettingsTypographySourceScanTest {

    private val migratedFiles = listOf(
        "ui/NestroApp.kt", "ui/NestroComponents.kt", "ui/ModelManagerPage.kt",
        "ui/ModelComparisonPage.kt", "ui/CapabilityDirectoryPage.kt",
        "ui/GeneratedPluginCenterPage.kt", "ui/AgentTaskCenterPage.kt",
        "ui/PhoneAgentPage.kt", "ui/AboutContent.kt", "ui/KnowledgePage.kt",
        "ui/ArtifactLibraryPage.kt", "ui/VoiceSystemPage.kt", "ui/ProfilePage.kt",
        "mcp/McpToolCenterPage.kt", "media/MediaEditorPage.kt",
        "media/MediaProviderSettingsCard.kt", "coworkbench/AiCoworkbenchPage.kt",
        "git/GitWorkbenchPage.kt", "calendar/CalendarPage.kt"
    )

    private fun sourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        repeat(5) {
            val current = dir ?: return@repeat
            val appModule = File(current, "src/main/java/app/nestro")
            if (appModule.isDirectory) return appModule
            val repoRoot = File(current, "app/src/main/java/app/nestro")
            if (repoRoot.isDirectory) return repoRoot
            dir = current.parentFile
        }
        fail("找不到源码根目录，user.dir=${System.getProperty("user.dir")}")
        error("unreachable")
    }

    @Test
    fun migratedSettingsPagesDoNotUseMaterialTypography() {
        val root = sourceRoot()
        val offenders = migratedFiles.filter { relative ->
            val file = File(root, relative)
            assertTrue("迁移清单文件不存在: $relative", file.isFile)
            file.readText().contains("MaterialTheme.typography")
        }
        assertTrue("以下文件字阶回退到 Material 默认: $offenders", offenders.isEmpty())
    }

    @Test
    fun sharedSettingsComponentsExistAndAreUsed() {
        val root = sourceRoot()
        val components = File(root, "ui/NestroComponents.kt").readText()
        listOf(
            "SettingsPageScaffold", "SettingsGroupLabel", "SettingsGroupCard",
            "SettingsGroupDivider", "SettingsGroupRow", "SettingsValueRow", "SettingsSwitchRow"
        ).forEach { name ->
            assertTrue("共享组件缺失: $name", components.contains("fun $name"))
        }
        // 主设置页与模型页、关于页确实在用共享卡，不是摆设。
        assertTrue(File(root, "ui/NestroApp.kt").readText().contains("SettingsGroupCard"))
        assertTrue(File(root, "ui/ModelManagerPage.kt").readText().contains("SettingsGroupCard"))
        assertTrue(File(root, "ui/AboutContent.kt").readText().contains("SettingsGroupCard"))
    }
}
