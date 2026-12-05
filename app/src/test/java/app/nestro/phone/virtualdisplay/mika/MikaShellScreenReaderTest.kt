package app.nestro.phone.virtualdisplay.mika

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 6 轮：shell 界面读取器（`uiautomator dump` XML → 快照）的纯函数测试，
 * 不依赖 Android 框架，跑在 JVM 单测里。
 */
class MikaShellScreenReaderTest {

    private fun wechatDump(fieldText: String = ""): String {
        // 仿微信聊天页：标题、输入框（聚焦）、发送按钮、一个密码字段。
        // 前面带一行 uiautomator 的提示行，验证解析器会跳过它。
        return "UI hierchary dumped to: /data/local/tmp/nestro_dump.xml\n" +
            "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>" +
            "<hierarchy rotation=\"0\">" +
            "<node index=\"0\" text=\"\" resource-id=\"\" class=\"android.widget.FrameLayout\" package=\"com.tencent.mm\" content-desc=\"\" checkable=\"false\" checked=\"false\" clickable=\"false\" enabled=\"true\" focusable=\"false\" focused=\"false\" scrollable=\"true\" long-clickable=\"false\" password=\"false\" selected=\"false\" bounds=\"[0,0][540,960]\">" +
            "<node index=\"0\" text=\"微信\" resource-id=\"com.tencent.mm:id/title\" class=\"android.widget.TextView\" package=\"com.tencent.mm\" content-desc=\"\" checkable=\"false\" checked=\"false\" clickable=\"false\" enabled=\"true\" focusable=\"false\" focused=\"false\" scrollable=\"false\" long-clickable=\"false\" password=\"false\" selected=\"false\" bounds=\"[0,0][540,100]\" />" +
            "<node index=\"1\" text=\"$fieldText\" resource-id=\"com.tencent.mm:id/input\" class=\"android.widget.EditText\" package=\"com.tencent.mm\" content-desc=\"消息输入框\" checkable=\"false\" checked=\"false\" clickable=\"true\" enabled=\"true\" focusable=\"true\" focused=\"true\" scrollable=\"false\" long-clickable=\"false\" password=\"false\" selected=\"false\" bounds=\"[0,800][400,900]\" />" +
            "<node index=\"2\" text=\"发送\" resource-id=\"com.tencent.mm:id/send\" class=\"android.widget.Button\" package=\"com.tencent.mm\" content-desc=\"\" checkable=\"false\" checked=\"false\" clickable=\"true\" enabled=\"true\" focusable=\"false\" focused=\"false\" scrollable=\"false\" long-clickable=\"false\" password=\"false\" selected=\"false\" bounds=\"[420,800][540,900]\" />" +
            "<node index=\"3\" text=\"secret\" resource-id=\"\" class=\"android.widget.EditText\" package=\"com.tencent.mm\" content-desc=\"\" checkable=\"false\" checked=\"false\" clickable=\"false\" enabled=\"true\" focusable=\"false\" focused=\"false\" scrollable=\"false\" long-clickable=\"false\" password=\"true\" selected=\"false\" bounds=\"[0,700][200,780]\" />" +
            "</node></hierarchy>"
    }

    @Test
    fun parseSkipsDumpPreambleAndFindsAllNodes() {
        val nodes = MikaShellScreenReader.parseHierarchy(wechatDump())
        assertEquals(5, nodes.size)
        assertTrue(nodes.any { it.text == "微信" })
        assertTrue(nodes.any { it.className == "android.widget.EditText" && !it.password })
        assertTrue(nodes.any { it.text == "发送" })
    }

    @Test
    fun parseReturnsEmptyWithoutHierarchy() {
        assertTrue(MikaShellScreenReader.parseHierarchy("not xml at all").isEmpty())
        assertTrue(MikaShellScreenReader.parseHierarchy("").isEmpty())
    }

    @Test
    fun snapshotAnnotatesCoordinatesAndHidesPasswords() {
        val nodes = MikaShellScreenReader.parseHierarchy(wechatDump())
        val snapshot = MikaShellScreenReader.formatSnapshot(nodes, 540, 960)
        // 标题中心 (270,50) -> [x=500,y=52]；发送中心 (480,850) -> [x=888,y=885]。
        assertTrue(snapshot.contains("微信 [x=500,y=52]"))
        assertTrue(snapshot.contains("发送 [x=888,y=885]"))
        assertFalse(snapshot.contains("secret"))
    }

    @Test
    fun emptySnapshotExplainsItself() {
        val snapshot = MikaShellScreenReader.formatSnapshot(emptyList(), 540, 960)
        assertEquals("当前页面没有可读取的文本。", snapshot)
    }

    @Test
    fun findByTextMatchesTextOrContentDescription() {
        val nodes = MikaShellScreenReader.parseHierarchy(wechatDump())
        assertEquals(1, MikaShellScreenReader.findByText(nodes, "发送").size)
        assertEquals(1, MikaShellScreenReader.findByText(nodes, "消息输入框").size)
        assertEquals(0, MikaShellScreenReader.findByText(nodes, "不存在").size)
        // 密码字段的文字不可见、不可点。
        assertEquals(0, MikaShellScreenReader.findByText(nodes, "secret").size)
    }

    @Test
    fun findEditableFieldMatchesLabelAndResourceId() {
        val nodes = MikaShellScreenReader.parseHierarchy(wechatDump())
        assertEquals(1, MikaShellScreenReader.findEditableFields(nodes, "消息输入框").size)
        assertEquals(1, MikaShellScreenReader.findEditableFields(nodes, "input").size)
        assertEquals(0, MikaShellScreenReader.findEditableFields(nodes, "发送").size)
    }

    @Test
    fun findNodeAtPointPicksDeepestNode() {
        val nodes = MikaShellScreenReader.parseHierarchy(wechatDump())
        val send = MikaShellScreenReader.findNodeAtPoint(nodes, 480, 850)
        assertNotNull(send)
        assertEquals("发送", send!!.text)
        val frame = MikaShellScreenReader.findNodeAtPoint(nodes, 539, 959)
        // 右下角不在任何子节点内：返回最外层的 FrameLayout 本身。
        assertNotNull(frame)
        assertEquals("android.widget.FrameLayout", frame!!.className)
    }

    @Test
    fun centerPermilleMatchesOldSnapshotFormat() {
        val nodes = MikaShellScreenReader.parseHierarchy(wechatDump())
        val send = nodes.first { it.text == "发送" }
        assertEquals(888 to 885, MikaShellScreenReader.centerPermille(send, 540, 960))
    }

    @Test
    fun findScrollableFindsScrollableContainer() {
        val nodes = MikaShellScreenReader.parseHierarchy(wechatDump())
        val scrollable = MikaShellScreenReader.findScrollable(nodes)
        assertNotNull(scrollable)
        assertEquals("android.widget.FrameLayout", scrollable!!.className)
    }

    @Test
    fun parseBoundsHandlesMalformedInput() {
        assertNull(MikaShellScreenReader.parseBounds(""))
        assertNull(MikaShellScreenReader.parseBounds("[0,0]"))
        assertNotNull(MikaShellScreenReader.parseBounds("[0,0][540,960]"))
    }
}
