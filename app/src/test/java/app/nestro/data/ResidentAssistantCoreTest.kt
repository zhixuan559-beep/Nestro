package app.nestro.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第五轮：出厂常驻核——只留骨架与方法，绝不带任何私人内容。 */
class ResidentAssistantCoreTest {
    @Test
    fun blankNameFallsBackToDefaultAssistantName() {
        val core = ResidentAssistantCore.build("")
        assertTrue(core.contains("小轩"))
        assertTrue(core.contains("你是小轩"))
    }

    @Test
    fun customNameReplacesDefaultName() {
        val core = ResidentAssistantCore.build("阿文")
        assertTrue(core.contains("你是阿文"))
        assertFalse(core.contains("小轩"))
    }

    @Test
    fun coreCarriesIdentityRelationshipAndCapabilities() {
        val core = ResidentAssistantCore.build("小轩")
        assertTrue(core.contains("私人 AI 助手"))
        assertTrue(core.contains("长期陪伴"))
        assertTrue(core.contains("记住"))
        assertTrue(core.contains("操作手机"))
    }

    @Test
    fun coreCarriesPlainSpeakingRules() {
        val core = ResidentAssistantCore.build("小轩")
        assertTrue(core.contains("直接说事"))
        assertTrue(core.contains("不说模板开场白"))
        assertTrue(core.contains("不复述用户的话"))
        assertTrue(core.contains("不反复确认"))
        assertTrue(core.contains("只报结果和关键节点"))
    }

    @Test
    fun coreCarriesExecuteToTheEndRule() {
        val core = ResidentAssistantCore.build("小轩")
        assertTrue(core.contains("自己办到底"))
        assertTrue(core.contains("中途不追问"))
        assertTrue(core.contains("要付款"))
        assertTrue(core.contains("缺关键信息"))
        assertTrue(core.contains("权限没给"))
    }

    @Test
    fun coreAdmitsNotKnowingInsteadOfMakingThingsUp() {
        val core = ResidentAssistantCore.build("小轩")
        assertTrue(core.contains("不知道就说不知道"))
        assertTrue(core.contains("不编"))
    }

    @Test
    fun coreContainsNoPrivateContent() {
        val core = ResidentAssistantCore.build("小轩")
        assertFalse(core.contains("Adrian"))
        assertFalse(core.contains("婉儿"))
        assertFalse(core.contains("zhixuan"))
        assertFalse(core.contains("gmail"))
        assertFalse(core.contains("微信"))
        assertFalse(core.contains("支付宝"))
        assertFalse(core.contains("http"))
    }

    @Test
    fun coreStaysCompactForEveryRequestPrefix() {
        // 每次请求都前置，须保持短小（系统上下文另有 12000 字上限）。
        assertTrue(ResidentAssistantCore.build("小轩").length < 1000)
    }
}
