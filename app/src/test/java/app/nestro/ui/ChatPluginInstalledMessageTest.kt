package app.nestro.ui

import app.nestro.data.GeneratedPluginInput
import app.nestro.data.GeneratedPluginPackage
import app.nestro.data.GeneratedPluginStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P0 #3：聊天一句话自创技能安装后，对话里的确认必须说清它已是可调用的工具。 */
class ChatPluginInstalledMessageTest {
    private fun plugin() = GeneratedPluginPackage(
        id = "media.video-brief",
        name = "视频简报",
        version = "0.1.0",
        description = "先分析素材，再写简报。",
        inputs = listOf(GeneratedPluginInput("source", true, "原始视频素材引用")),
        steps = listOf(
            GeneratedPluginStep("inspect", "media.inspect", mapOf("source" to "\${input.source}"), "metadata")
        ),
        outputDescription = "视频简报文本"
    )

    @Test
    fun installedMessageNamesSkillAndToolId() {
        val message = chatPluginInstalledMessage(plugin())
        assertTrue(message.contains("视频简报"))
        assertTrue(message.contains("plugin.media.video-brief"))
        assertTrue(message.contains("下次派活可以直接调用"))
    }

    @Test
    fun installedMessagePointsToPluginCenterForManagement() {
        val message = chatPluginInstalledMessage(plugin())
        assertTrue(message.contains("插件中心"))
        assertEquals(
            "已安装并启用「视频简报」，下次派活可以直接调用它（工具 plugin.media.video-brief，插件中心可停用或卸载）。",
            message
        )
    }
}
