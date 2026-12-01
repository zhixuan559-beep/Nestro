package app.nestro.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutContentTest {

    @Test
    fun feedbackEmailIsWanersInbox() {
        assertEquals("adrian-muse-2112@muse.ai", AboutContent.FEEDBACK_EMAIL)
    }

    @Test
    fun developerDocsUrlPointsAtRepoDocsGuide() {
        assertEquals(
            "https://github.com/zhixuan559-beep/Nestro/blob/main/docs/DEVELOPER_GUIDE.md",
            AboutContent.DEVELOPER_DOCS_URL
        )
    }

    @Test
    fun disclaimerHasFiveItemsAndMentionsLocalOnlyData() {
        assertEquals(5, AboutContent.disclaimerItems.size)
        assertTrue(AboutContent.disclaimerItems.all { it.isNotBlank() })
        assertTrue(AboutContent.disclaimerItems[3].contains("本机处理与保存数据"))
        assertTrue(AboutContent.disclaimerItems[0].contains("仅供参考"))
    }

    @Test
    fun licenseHasFourItemsAndForbidsCommercialUseWithoutWrittenApproval() {
        assertEquals(4, AboutContent.licenseItems.size)
        assertTrue(AboutContent.licenseItems.all { it.isNotBlank() })
        assertTrue(AboutContent.licenseItems[0].contains("基于 Nestro 二次开发"))
        assertTrue(AboutContent.licenseItems[1].contains("非商用"))
        assertTrue(AboutContent.licenseItems[3].contains("书面授权"))
    }

    @Test
    fun introAndNotesAreNonBlank() {
        assertTrue(AboutContent.DISCLAIMER_INTRO.contains("自备并填写自己的模型服务 Key"))
        assertTrue(AboutContent.DEVELOPER_DOCS_INTRO.contains("Agent / 技能 / MCP"))
        assertTrue(AboutContent.FEEDBACK_INTRO.contains("写信告诉我们"))
        assertTrue(AboutContent.FEEDBACK_NOTE.contains("逐封阅读"))
    }
}
