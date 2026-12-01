package app.nestro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExpertCatalogRulesTest {
    @Test fun rejectsInvalidDefinitions() {
        assertEquals("Agent 角色指令必须为 1 到 8000 个字符", ExpertCatalogRules.validateDefinition("研究员", " ", "", emptyList()))
        assertEquals("Agent 名称必须为 1 到 40 个字符", ExpertCatalogRules.validateDefinition(" ", "分析任务", "", emptyList()))
        assertEquals("Agent 角色指令必须为 1 到 8000 个字符", ExpertCatalogRules.validateDefinition("研究员", "指令".repeat(8001), "", emptyList()))
    }

    @Test fun rejectsDuplicatesAndAllowsRenamingFormerBuiltinNames() {
        assertEquals("已存在同名 Agent，请更换名称", ExpertCatalogRules.validateDefinition("研究员", "分析任务", "", listOf("研究员")))
        // 预置 Agent 已全部删除（2026-11-30 第三轮第 3 项）：旧名字如今只是普通名字，改名不再受限。
        assertNull(ExpertCatalogRules.validateDefinition("新名字", "分析任务", "文案官", listOf("文案官")))
        assertNull(ExpertCatalogRules.validateDefinition("文案官", "更新后的角色要求", "文案官", listOf("文案官")))
    }

    @Test fun rejectsCaseInsensitiveDuplicateExpertNames() {
        assertEquals(
            "已存在同名 Agent，请更换名称",
            ExpertCatalogRules.validateDefinition("analyst", "分析任务", "", listOf("Analyst"))
        )
        assertNull(
            ExpertCatalogRules.validateDefinition("ANALYST", "更新角色要求", "Analyst", listOf("Analyst"))
        )
    }

    @Test fun selectedExpertRestoresOnlyWhenItStillExistsAndIsEnabled() {
        val profiles = mapOf("研究员" to ExpertProfile(enabled = true), "停用 Agent" to ExpertProfile(enabled = false))
        assertEquals("研究员", ExpertCatalogRules.resolveSelection("研究员", listOf("研究员", "停用 Agent"), profiles))
        assertEquals("通用助手", ExpertCatalogRules.resolveSelection("停用 Agent", listOf("研究员", "停用 Agent"), profiles))
        assertEquals("通用助手", ExpertCatalogRules.resolveSelection("已删除", listOf("研究员"), profiles))
        assertEquals("通用助手", ExpertCatalogRules.resolveSelection("通用助手", listOf("研究员"), profiles))
    }

    @Test fun renamingExpertUpdatesWorkflowReferences() {
        val workflow = WorkflowDefinition(name = "写作流程", description = "测试 Agent 重命名", steps = listOf(WorkflowStep(kind = WorkflowStepKind.EXPERT, title = "写作", targetId = "旧 Agent", instruction = "按 Agent 角色执行")))
        val renamed = ExpertCatalogRules.renameWorkflowReferences(listOf(workflow), "旧 Agent", "新 Agent")
        assertEquals("新 Agent", renamed.single().steps.single().targetId)
    }
}
