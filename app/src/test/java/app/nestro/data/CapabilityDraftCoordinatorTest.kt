package app.nestro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityDraftCoordinatorTest {
    @Test
    fun generatesExpertDraftWithExistingNamesAndParsesStrictDefinition() {
        var observedSystem = ""
        val coordinator = CapabilityDraftCoordinator(
            CapabilityDraftTransport { _, history, systemPrompt, _ ->
                assertEquals("创建一个擅长研究的 Agent", history.single().content)
                observedSystem = systemPrompt
                """{"name":"研究 Agent","prompt":"${"具体执行规则".repeat(20)}"}"""
            }
        )
        val result = coordinator.generate(
            kind = "expert",
            prompt = "创建一个擅长研究的 Agent",
            existingNames = "写作 Agent、运营 Agent",
            modelConfigs = emptyList(),
            onUsage = { _, _, _ -> }
        )
        assertEquals("研究 Agent", result.first)
        assertTrue(result.second.length >= 80)
        assertTrue(observedSystem.contains("AI Agent"))
        assertTrue(observedSystem.contains("写作 Agent、运营 Agent"))
    }

    @Test
    fun rejectsNegatedCreationIntentAndInvalidGeneratedDefinition() {
        assertFalse(isCreationIntent("不要创建 Agent", "Agent"))
        assertTrue(isCreationIntent("帮我设计一个 Agent", "Agent"))
        val invalid = runCatching { parseGeneratedDefinition("""{"name":"x","prompt":"太短"}""") }
        assertTrue(invalid.isFailure)
    }
}
