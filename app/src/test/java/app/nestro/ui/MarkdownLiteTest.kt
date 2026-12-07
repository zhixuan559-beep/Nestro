package app.nestro.ui

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第十一轮第 10 项：回复排版渲染，** 星号不许裸露。 */
class MarkdownLiteTest {
    @Test fun boldMarkersRenderAsBoldNotStars() {
        val rendered = renderMarkdownLite("我能**写东西**和查资料")
        assertEquals("我能写东西和查资料", rendered.text)
        assertFalse(rendered.text.contains("**"))
        assertTrue(rendered.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    }

    @Test fun headingAndBulletRenderClean() {
        val rendered = renderMarkdownLite("## 我能干的事\n- 陪你聊天\n- 操作手机")
        assertFalse(rendered.text.contains("#"))
        assertFalse(rendered.text.contains("**"))
        assertTrue(rendered.text.contains("• 陪你聊天"))
        assertTrue(rendered.text.contains("我能干的事"))
    }

    @Test fun plainTextUnchanged() {
        assertEquals("今天天气不错。", renderMarkdownLite("今天天气不错。").text)
    }
}
