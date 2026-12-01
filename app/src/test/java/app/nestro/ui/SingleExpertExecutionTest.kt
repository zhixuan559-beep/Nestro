package app.nestro.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P0 #4：单 Agent 召唤必须走一次独立模型调用，而不是只在主对话里换个人设提示词。 */
class SingleExpertExecutionTest {
    @Test
    fun realEnabledExpertInTaskModeRunsIndependently() {
        assertTrue(shouldRunSingleExpertIndependently("文案 Agent", true, "", true))
    }

    @Test
    fun defaultAssistantIsNotAnExpert() {
        assertFalse(shouldRunSingleExpertIndependently("通用助手", true, "", true))
    }

    @Test
    fun teamSelectionDisablesSingleExpertCall() {
        assertFalse(shouldRunSingleExpertIndependently("文案 Agent", true, "team-1", true))
    }

    @Test
    fun taskModeOffOrDisabledExpertFallsBackToPromptInjection() {
        assertFalse(shouldRunSingleExpertIndependently("文案 Agent", false, "", true))
        assertFalse(shouldRunSingleExpertIndependently("文案 Agent", true, "", false))
    }

    @Test
    fun expertSystemContextJoinsNonBlankParts() {
        assertEquals(
            "你是文案 Agent。\n\n专属技能：标题。\n\n项目指令：先给大纲。",
            singleExpertSystemContext("你是文案 Agent。", "专属技能：标题。", "项目指令：先给大纲。")
        )
        assertEquals("你是文案 Agent。", singleExpertSystemContext("你是文案 Agent。", "", ""))
    }

    @Test
    fun resultSectionNamesExpertAndMarksIndependentCall() {
        val section = singleExpertResultSection("文案 Agent", "已写好三条标题。")
        assertTrue(section.contains("文案 Agent"))
        assertTrue(section.contains("独立模型调用"))
        assertTrue(section.contains("已写好三条标题。"))
        assertTrue(section.contains("整合、核验并交付"))
    }
}
