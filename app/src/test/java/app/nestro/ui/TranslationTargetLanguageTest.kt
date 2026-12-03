package app.nestro.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationTargetLanguageTest {
    @Test
    fun chineseTextTranslatesToEnglish() {
        assertEquals("英文", translationTargetLanguage("帮我点一杯奶茶"))
        assertEquals("英文", translationTargetLanguage("Hello 你好"))
    }

    @Test
    fun nonChineseTextTranslatesToChinese() {
        assertEquals("中文", translationTargetLanguage("Order a cup of milk tea, please."))
        assertEquals("中文", translationTargetLanguage(""))
        assertEquals("中文", translationTargetLanguage("12345 !@#"))
    }
}
