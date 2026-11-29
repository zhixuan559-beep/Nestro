package app.nestro.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * P0 验收补：06 首开页（设计图 06-first-run）。
 * 名字为空/空白时回落默认「小轩」，其余原样去空格后保存。
 */
class FirstRunPageTest {
    @Test
    fun blankNameFallsBackToDefault() {
        assertEquals("小轩", firstRunAssistantName(""))
        assertEquals("小轩", firstRunAssistantName("   "))
    }

    @Test
    fun nonBlankNameIsTrimmed() {
        assertEquals("阿强", firstRunAssistantName("  阿强  "))
        assertEquals("小轩", firstRunAssistantName("小轩"))
    }
}
