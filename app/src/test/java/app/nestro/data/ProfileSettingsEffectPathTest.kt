package app.nestro.data

import app.nestro.model.ModelApiProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第十一轮第 7 项：资料页每项设置必须真进生效路径。
 * 这里断言请求拼装层：Temperature/最大输出 Token 对 Anthropic/Gemini 原生协议
 * 也进请求体（此前 nativeBody 丢 Temperature），角色/挂载技能进系统上下文。
 */
class ProfileSettingsEffectPathTest {
    private val history = listOf(ChatMessage("m1", "user", "你好"))

    @Test fun anthropicBodyCarriesProfileTemperatureAndMaxTokens() {
        val config = ModelConfig(
            baseUrl = "https://api.anthropic.com", model = "claude-test", apiKey = "k",
            protocol = ModelApiProtocol.ANTHROPIC_MESSAGES
        )
        val body = OpenAiClient.nativeBody(config, history, "你是严谨的助手", temperature = 0.3, maxTokens = 1234)
        assertEquals(0.3, body.getDouble("temperature"), 0.0001)
        assertEquals(1234, body.getInt("max_tokens"))
        assertEquals("你是严谨的助手", body.getString("system"))
    }

    @Test fun geminiBodyCarriesProfileTemperatureAndMaxTokens() {
        val config = ModelConfig(
            baseUrl = "https://generativelanguage.googleapis.com", model = "gemini-test", apiKey = "k",
            protocol = ModelApiProtocol.GEMINI_GENERATE_CONTENT
        )
        val body = OpenAiClient.nativeBody(config, history, "角色要求", temperature = 1.5, maxTokens = 777)
        val generation = body.getJSONObject("generationConfig")
        assertEquals(1.5, generation.getDouble("temperature"), 0.0001)
        assertEquals(777, generation.getInt("maxOutputTokens"))
        assertTrue(body.getJSONObject("systemInstruction").toString().contains("角色要求"))
    }

    @Test fun unsetTemperatureStaysOutOfNativeBody() {
        val config = ModelConfig(
            baseUrl = "https://api.anthropic.com", model = "claude-test", apiKey = "k",
            protocol = ModelApiProtocol.ANTHROPIC_MESSAGES
        )
        val body = OpenAiClient.nativeBody(config, history, "", temperature = null, maxTokens = null)
        assertFalse(body.has("temperature"))
        assertEquals(2048, body.getInt("max_tokens"))
    }

    @Test fun mountedSkillsEnterSystemContext() {
        val profile = ExpertProfile(skillNames = listOf("写作"))
        val context = ExpertProfileCodec.skillContext(profile, mapOf("写作" to "先列提纲再成文"), emptySet())
        assertTrue(context.contains("先列提纲再成文"))
    }
}
