package app.nestro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第十一轮第 11 项：默认技能首开可见可调用，每条带来源与许可证。 */
class DefaultSkillCatalogTest {
    @Test fun everyDefaultSkillHasSourceAndLicenseNote() {
        assertEquals(DEFAULT_SKILLS.keys, DEFAULT_SKILL_SOURCES.keys)
        DEFAULT_SKILL_SOURCES.forEach { (name, source) ->
            assertTrue("$name 缺来源", source.startsWith("来源："))
            assertTrue(
                "$name 来源须注明许可证或内置",
                source.contains("MIT") || source.contains("CC0") || source.contains("Nestro 内置")
            )
        }
    }

    @Test fun firstBatchCoversWritingVideoOfficeAndMore() {
        listOf("小红书笔记", "公众号长文", "视频脚本分镜", "周报生成", "会议纪要", "翻译润色", "简历优化")
            .forEach { name ->
                assertTrue("缺默认技能 $name", DEFAULT_SKILLS[name]?.isNotBlank() == true)
            }
        assertTrue(DEFAULT_SKILLS.size >= 12)
    }
}
