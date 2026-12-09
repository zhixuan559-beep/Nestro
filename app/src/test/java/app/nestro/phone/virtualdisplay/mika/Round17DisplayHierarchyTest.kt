package app.nestro.phone.virtualdisplay.mika

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第17轮 1.6 纯逻辑断言：窗口按 displayId 过滤、节点转 XML 后
 * MikaShellScreenReader 能解析、dump 命令必带 displayId、启动返回码人话、
 * 首帧门两次无帧不放行。
 */
class Round17DisplayHierarchyTest {

    private fun node(
        text: String,
        bounds: IntArray = intArrayOf(0, 0, 540, 100),
        className: String = "android.widget.TextView",
        clickable: Boolean = false,
        password: Boolean = false,
        children: List<MikaHierarchyNode> = emptyList(),
    ) = MikaHierarchyNode(
        text = text,
        className = className,
        packageName = "com.tencent.mm",
        boundsLeft = bounds[0], boundsTop = bounds[1],
        boundsRight = bounds[2], boundsBottom = bounds[3],
        clickable = clickable,
        password = password,
        children = children,
    )

    @Test
    fun windowsFilteredByDisplayIdOnly() {
        val main = MikaWindowSnapshot(displayId = 0, root = node("主屏上的 Nestro"))
        val virtual = MikaWindowSnapshot(displayId = 7, root = node("微信"))
        val empty = MikaWindowSnapshot(displayId = 7, root = null)
        val windows = listOf(main, empty, virtual)

        assertEquals(listOf(virtual), MikaDisplayHierarchy.windowsOnDisplay(windows, 7))
        assertEquals(virtual, MikaDisplayHierarchy.topWindowOnDisplay(windows, 7))
        // 虚拟屏无窗口 → null，绝不退回主屏窗口冒充。
        assertNull(MikaDisplayHierarchy.topWindowOnDisplay(listOf(main), 7))
    }

    @Test
    fun nodeTreeToXmlParsesBackWithTextAndBounds() {
        val root = node(
            text = "",
            bounds = intArrayOf(0, 0, 540, 960),
            className = "android.widget.FrameLayout",
            children = listOf(
                node("微信", intArrayOf(0, 0, 540, 100)),
                node("张三", intArrayOf(0, 200, 540, 300), clickable = true),
                node("秘密<>&\"'", intArrayOf(0, 300, 540, 400), password = true),
            ),
        )
        val xml = MikaDisplayHierarchy.toHierarchyXml(root)
        val parsed = MikaShellScreenReader.parseHierarchy(xml)

        assertTrue(parsed.any { it.text == "微信" })
        val zhangsan = parsed.single { it.text == "张三" }
        assertEquals(MikaShellScreenReader.Bounds(0, 200, 540, 300), zhangsan.bounds)
        assertTrue(zhangsan.clickable)
        // 密码节点文字不进 XML。
        assertFalse(xml.contains("秘密"))
        assertTrue(parsed.none { it.displayText.contains("秘密") })
    }

    @Test
    fun dumpCommandAlwaysCarriesDisplayId() {
        val command = MikaDisplayHierarchy.dumpCommand(7)
        assertTrue(command.contains("uiautomator dump --display-id 7"))
        // 不许出现无参主屏 dump 兜底（旧根因）。
        assertFalse(command.contains("uiautomator dump /"))
        assertFalse(command.contains("uiautomator dump &&"))
    }

    @Test
    fun extractHierarchyRejectsNonHierarchyOutput() {
        assertNull(MikaDisplayHierarchy.extractHierarchy(null))
        assertNull(MikaDisplayHierarchy.extractHierarchy("ERROR: null root node"))
        assertEquals(
            "<hierarchy></hierarchy>",
            MikaDisplayHierarchy.extractHierarchy("UI hierchary dumped to: x\n<hierarchy></hierarchy>"),
        )
    }

    @Test
    fun launchCodesSpeakHumanChinese() {
        val inUse = MikaLaunchCode.humanMessage(MikaLaunchCode.IN_USE_ON_MAIN, "微信")
        assertTrue(inUse.contains("微信"))
        assertTrue(inUse.contains("主屏"))
        assertTrue(inUse.contains("切走"))
        assertTrue(MikaLaunchCode.humanMessage(MikaLaunchCode.NOT_FOUND, "微信").contains("没找到"))
        assertEquals("", MikaLaunchCode.humanMessage(MikaLaunchCode.OK, "微信"))
        for (code in listOf(
            MikaLaunchCode.IN_USE_ON_MAIN, MikaLaunchCode.NOT_FOUND,
            MikaLaunchCode.ERROR, MikaLaunchCode.IN_USE_BY_OTHER,
        )) {
            assertFalse(MikaLaunchCode.humanMessage(code, "微信").contains("无线调试"))
        }
    }

    @Test
    fun firstFrameGateNeverReleasesWithoutFrame() = runBlocking {
        // 两次都无帧 → null，不放行（旧版第二次结果被忽略的回归断言）。
        var rebuilds = 0
        val none = MikaFirstFrameGate.awaitOrRebuild(
            first = "first",
            hasFrame = { false },
            rebuild = { rebuilds++; "rebuilt" },
        )
        assertNull(none)
        assertEquals(1, rebuilds)

        // 重建后有帧 → 放行重建会话。
        val rebuilt = MikaFirstFrameGate.awaitOrRebuild(
            first = "first",
            hasFrame = { it == "rebuilt" },
            rebuild = { "rebuilt" },
        )
        assertEquals("rebuilt", rebuilt)

        // 首帧即到 → 不重建。
        var extraRebuilds = 0
        val first = MikaFirstFrameGate.awaitOrRebuild(
            first = "first",
            hasFrame = { true },
            rebuild = { extraRebuilds++; "rebuilt" },
        )
        assertEquals("first", first)
        assertEquals(0, extraRebuilds)

        // 重建失败 → null。
        assertNull(
            MikaFirstFrameGate.awaitOrRebuild<String>(
                first = "first",
                hasFrame = { false },
                rebuild = { null },
            )
        )
    }
}
