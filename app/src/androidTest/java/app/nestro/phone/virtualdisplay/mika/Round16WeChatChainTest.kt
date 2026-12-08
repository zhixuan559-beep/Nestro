package app.nestro.phone.virtualdisplay.mika

import android.content.Context
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 第16轮 1.5 操作整链仪器化断言（模拟微信场景假环境，不依赖真微信/真无线调试）：
 * 打开微信 → 读聊天列表 → 点第一人 → 输入「你好」→ 未确认不发送 →
 * 用户确认后才发送；执行中掉线注入 → 自动重连 → 从当前步续跑；
 * 重连失败只说中文人话。真人发送保留用户确认：Agent 点「发送」仍被风控拦截。
 */
class Round16WeChatChainTest {

    private lateinit var context: Context

    @Before
    fun grantTaskAuthorization() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences("nestro_local", Context.MODE_PRIVATE).edit()
            .putLong("phone_task_grant_until", System.currentTimeMillis() + 3_600_000L)
            .apply()
    }

    private enum class Screen { HOME, CHAT_LIST, CHAT }

    /** 仿微信假屏幕通道：三屏切换，点按落点决定去向；dropped 时读屏全断（模拟无线调试掉线）。 */
    private class FakeWeChatChannel : MikaScreenChannel {
        override val logicalWidth: Int = 540
        override val logicalHeight: Int = 960

        var screen: Screen = Screen.HOME
        var fieldText: String = ""
        var sentText: String? = null
        var dropped: Boolean = false
        val launchedPackages = mutableListOf<String>()
        val taps = mutableListOf<Pair<Int, Int>>()

        private fun node(
            text: String,
            desc: String = "",
            className: String = "android.widget.TextView",
            clickable: Boolean = false,
            bounds: String
        ): String =
            "<node index=\"0\" text=\"$text\" resource-id=\"\" class=\"$className\" " +
                "package=\"com.tencent.mm\" content-desc=\"$desc\" checkable=\"false\" checked=\"false\" " +
                "clickable=\"$clickable\" enabled=\"true\" focusable=\"false\" focused=\"false\" " +
                "scrollable=\"false\" long-clickable=\"false\" password=\"false\" bounds=\"$bounds\" />"

        private fun hierarchy(children: String): String =
            "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>" +
                "<hierarchy rotation=\"0\">" +
                "<node index=\"0\" text=\"\" resource-id=\"\" class=\"android.widget.FrameLayout\" " +
                "package=\"com.tencent.mm\" content-desc=\"\" checkable=\"false\" checked=\"false\" " +
                "clickable=\"false\" enabled=\"true\" focusable=\"false\" focused=\"false\" " +
                "scrollable=\"false\" long-clickable=\"false\" password=\"false\" bounds=\"[0,0][540,960]\">" +
                children +
                "</node></hierarchy>"

        fun dumpXml(): String = when (screen) {
            Screen.HOME -> hierarchy(node("桌面", bounds = "[0,0][540,100]"))
            Screen.CHAT_LIST -> hierarchy(
                node("微信", bounds = "[0,0][540,100]") +
                    node("张三", clickable = true, bounds = "[0,200][540,300]") +
                    node("李四", clickable = true, bounds = "[0,300][540,400]")
            )
            Screen.CHAT -> hierarchy(
                node("张三", bounds = "[0,0][540,100]") +
                    node(
                        fieldText, desc = "消息输入框", className = "android.widget.EditText",
                        clickable = true, bounds = "[20,820][400,880]"
                    ) +
                    node(
                        "发送", className = "android.widget.Button",
                        clickable = true, bounds = "[440,820][520,880]"
                    )
            )
        }

        override suspend fun dumpHierarchyXml(): String? = if (dropped) null else dumpXml()

        override suspend fun tap(xPermille: Int, yPermille: Int): Boolean {
            if (dropped) return false
            taps += xPermille to yPermille
            val x = xPermille * logicalWidth / 1000
            val y = yPermille * logicalHeight / 1000
            when (screen) {
                Screen.CHAT_LIST -> if (y in 200..300) screen = Screen.CHAT
                Screen.CHAT -> if (x in 440..520 && y in 820..880) {
                    sentText = fieldText
                    fieldText = ""
                }
                Screen.HOME -> Unit
            }
            return true
        }

        override suspend fun swipe(points: List<Pair<Float, Float>>, durationMs: Long): Boolean = true
        override suspend fun pressKey(keyCode: Int): Boolean {
            if (keyCode == KeyEvent.KEYCODE_DEL && fieldText.isNotEmpty()) {
                fieldText = fieldText.dropLast(1)
            }
            return true
        }
        override suspend fun pressBack(): Boolean = true
        override suspend fun launchApp(packageName: String): Boolean {
            launchedPackages += packageName
            if (packageName == "com.tencent.mm") screen = Screen.CHAT_LIST
            return true
        }
        override suspend fun openUrl(rawUrl: String): Boolean = true
        override suspend fun topTaskId(): Int = 42
        override suspend fun topTaskPackage(): String = "com.tencent.mm"
        override suspend fun moveTopTaskToMain(): Boolean = true
        override suspend fun moveTaskBack(taskId: Int): Boolean = true
        override suspend fun typeAsciiText(taskId: Int, packageName: String, text: String): Int {
            fieldText += text
            return 1
        }
        override suspend fun pasteText(text: String): Boolean {
            fieldText += text
            return true
        }
        override suspend fun execShell(command: String): String = ""
        override fun latestFrameBytes(): ByteArray? = null
    }

    @Test
    fun weChatChainOpenReadClickTypeAndSendOnlyAfterUserConfirm() = runBlocking {
        val channel = FakeWeChatChannel()
        val env = MikaPhoneAgentExecutionEnvironment(context, channel)

        // 打开微信 → 读聊天列表。
        assertTrue(env.launchPackage("com.tencent.mm"))
        assertEquals(listOf("com.tencent.mm"), channel.launchedPackages)
        val list = env.captureVisibleText()
        assertTrue(list.contains("张三"))
        assertTrue(list.contains("李四"))

        // 点第一人 → 进聊天页。
        assertTrue(env.clickVisibleText("张三"))
        assertEquals(Screen.CHAT, channel.screen)

        // 输入「你好」→ 字段核验通过，但未确认绝不发送。
        assertTrue(env.setTextOnVisibleField("消息输入框", "你好"))
        assertEquals("你好", channel.fieldText)
        assertNull(channel.sentText)

        // Agent 代点「发送」被风控拦截（真人发送保留用户确认）。
        val blocked = runCatching { env.clickVisibleText("发送") }
        assertTrue(blocked.isFailure)
        assertNull(channel.sentText)

        // 用户确认后本人点发送（通道直点发送钮中心）→ 真发送。
        assertTrue(channel.tap(888, 885))
        assertEquals("你好", channel.sentText)
    }

    @Test
    fun dropInjectedAutoReconnectsAndContinuesCurrentStep() = runBlocking {
        val channel = FakeWeChatChannel()
        var reconnectCalls = 0
        val env = MikaPhoneAgentExecutionEnvironment(context, channel) {
            reconnectCalls++
            channel.dropped = false
            channel
        }
        assertTrue(env.launchPackage("com.tencent.mm"))
        assertTrue(env.captureVisibleText().contains("张三"))

        // 执行中掉线：读屏断 → 自动重连一次 → 从当前步续跑（点第一人成功）。
        channel.dropped = true
        assertTrue(
            app.nestro.phone.PhoneAgentRecoveryPolicy.isScreenUnreadable(env.captureVisibleText())
        )
        assertNull(env.ensureChannelReady())
        assertEquals(1, reconnectCalls)
        assertTrue(env.captureVisibleText().contains("张三"))
        assertTrue(env.clickVisibleText("张三"))
        assertEquals(Screen.CHAT, channel.screen)
    }

    @Test
    fun reconnectFailureSpeaksHumanChineseOnly() = runBlocking {
        val channel = FakeWeChatChannel()
        val env = MikaPhoneAgentExecutionEnvironment(context, channel) { null }
        channel.dropped = true
        val reason = env.ensureChannelReady()
        assertTrue(reason != null)
        assertTrue(reason!!.contains("无线调试"))
        assertTrue(reason.contains("继续"))
        assertFalse(reason.contains("status="))
        assertFalse(reason.contains("Prepare failed"))
    }
}
