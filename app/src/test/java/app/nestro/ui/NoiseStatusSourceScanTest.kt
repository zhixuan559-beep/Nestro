package app.nestro.ui

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * 第十一轮第 9 项：正常状态不播报，只有异常才说话。
 * 源码扫描守住已删的噪音提示不许回来；发送按钮生成中与发送箭头同款黑圆。
 */
class NoiseStatusSourceScanTest {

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
    fun ambientNoiseStatusesStayDeleted() {
        val source = File(sourceRoot(), "ui/NestroApp.kt").readText()
        // 注释里提旧文案不算播报；只查真正赋值给 status 的噪音。
        val bannedAssignments = listOf(
            "status = \"模型已就绪\"",
            "本地保存\"",
            "语音已转写好",
            "status = \"已停止生成\"",
            "status = \"正在停止…\"",
        )
        bannedAssignments.forEach { banned ->
            assertTrue("噪音提示回来了: $banned", !source.contains(banned))
        }
    }

    @Test
    fun busySendButtonIsSameBlackCircleAsSendArrow() {
        val source = File(sourceRoot(), "ui/NestroApp.kt").readText()
        assertTrue(source.contains("Icons.Filled.Stop, contentDescription = \"停止生成\", tint = Bg"))
        assertTrue(!source.contains("Icons.Outlined.Stop, contentDescription = \"停止生成\""))
    }
}
