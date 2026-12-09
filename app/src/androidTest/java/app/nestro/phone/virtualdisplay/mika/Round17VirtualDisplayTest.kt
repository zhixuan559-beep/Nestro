package app.nestro.phone.virtualdisplay.mika

import android.content.ComponentName
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Surface
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第17轮 1.6 仪器化断言（假 shell，不依赖真助手/真微信）：
 * 建会话必在虚拟屏启动占位页出真帧；占位页已在 manifest 注册且不导出。
 * 真机出帧/微信整链由 Adrian 真机验，这里只锁接线不回退。
 */
class Round17VirtualDisplayTest {

    private class FakeShell : MikaVirtualDisplayShell {
        val startedComponents = mutableListOf<Triple<Int, String, String>>()
        var releasedDisplayId: Int? = null

        override fun createDisplay(surface: Surface, width: Int, height: Int, dpi: Int): Int = 7
        override fun resizeDisplay(
            displayId: Int, surface: Surface, width: Int, height: Int, dpi: Int,
        ): Boolean = true
        override fun releaseDisplay(displayId: Int) { releasedDisplayId = displayId }
        override fun startApp(displayId: Int, packageName: String): Int = MikaLaunchCode.OK
        override fun startView(
            displayId: Int, action: String?, uri: String?, packageName: String?,
        ): Int = MikaLaunchCode.OK
        override fun topTaskId(displayId: Int): Int = -1
        override fun moveTask(taskId: Int, displayId: Int): Boolean = true
        override fun displayOfTask(taskId: Int): Int = 7
        override fun packageOfTask(taskId: Int): String? = null
        override fun injectKey(displayId: Int, keyCode: Int): Boolean = true
        override fun injectTap(displayId: Int, x: Int, y: Int): Boolean = true
        override fun injectStroke(
            displayId: Int, xs: IntArray, ys: IntArray, times: LongArray,
        ): Boolean = true
        override fun injectAsciiText(
            displayId: Int, taskId: Int, packageName: String, text: String,
        ): Int = 1
        override fun watchMainScreen(windowMs: Int): Int = 0
        override fun mainArrivals(sinceUptimeMs: Long): Bundle = Bundle()
        override fun finishDisplay(displayId: Int, keep: Array<String>, close: Array<String>) = Unit
        override fun startComponent(displayId: Int, packageName: String, className: String): Int {
            startedComponents += Triple(displayId, packageName, className)
            return MikaLaunchCode.OK
        }
        override fun dumpHierarchyOnDisplay(displayId: Int): String? = null
    }

    @Test
    fun sessionCreateLaunchesPlaceholderOnVirtualDisplay() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val shell = FakeShell()
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val display = MikaAgentDisplay(shell, 540, 960, 420, displayManager)
        val controller = MikaVirtualDisplayController(context)
        try {
            val session = controller.Session(shell, display)
            // 建会话立刻占位：目标屏 = 虚拟屏 id，组件 = 自家占位页。
            assertEquals(1, shell.startedComponents.size)
            val (displayId, packageName, className) = shell.startedComponents.single()
            assertEquals(7, displayId)
            assertEquals(context.packageName, packageName)
            assertEquals(VirtualDisplayPlaceholderActivity.CLASS_NAME, className)
            assertEquals(7, session.displayId)
        } finally {
            display.release()
        }
        assertEquals(7, shell.releasedDisplayId)
    }

    @Test
    fun placeholderActivityRegisteredAndNotExported() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getActivityInfo(
            ComponentName(context, VirtualDisplayPlaceholderActivity::class.java),
            0,
        )
        assertFalse(info.exported)
        assertTrue(info.name.endsWith("VirtualDisplayPlaceholderActivity"))
    }
}
