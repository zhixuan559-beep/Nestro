package app.nestro.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.nestro.ui.theme.NestroFontFamily
import app.nestro.ui.theme.NestroTypeScale
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 第四轮第 3 项③：集中字阶（round4-rev 修正版）逐档锁定——
 * 大标题 28/700（字距 -0.5）、页标题 22/700（字距 -0.5）、行名 18/700、
 * 正文 16/400（行高 1.6）、次要 15/400（行高 26）、辅助值 15/500、
 * 组标签 13/600（字距 +0.5）、名字胶囊 16/600。
 * 第五轮第 7 项：按 Adrian 2026-12-03 早重发的效果图（1000060078/79）实测字高重定——
 * 行名 17/600 → 18/700（系统 CJK 常无 600 字重、回落偏细是「字体单薄」根因）、
 * 辅助值 13 → 15、组标签 12 → 13、次要行高 24 → 26、新增大标题 28/700。
 * 字阶改了这里先红，不许各页私自拼字号。
 */
class NestroTypographyTest {

    @Test
    fun fontFamilyIsSystemSansSerif() {
        assertEquals(FontFamily.SansSerif, NestroFontFamily)
        assertEquals(FontFamily.SansSerif, NestroTypeScale.screenTitle.fontFamily)
        assertEquals(FontFamily.SansSerif, NestroTypeScale.pageTitle.fontFamily)
        assertEquals(FontFamily.SansSerif, NestroTypeScale.rowTitle.fontFamily)
        assertEquals(FontFamily.SansSerif, NestroTypeScale.body.fontFamily)
        assertEquals(FontFamily.SansSerif, NestroTypeScale.secondary.fontFamily)
        assertEquals(FontFamily.SansSerif, NestroTypeScale.value.fontFamily)
        assertEquals(FontFamily.SansSerif, NestroTypeScale.groupLabel.fontFamily)
        assertEquals(FontFamily.SansSerif, NestroTypeScale.nameCapsule.fontFamily)
    }

    @Test
    fun screenTitleIs28BoldWithTightTracking() {
        val style = NestroTypeScale.screenTitle
        assertEquals(28.sp, style.fontSize)
        assertEquals(FontWeight.Bold, style.fontWeight)
        assertEquals((-0.5).sp, style.letterSpacing)
    }

    @Test
    fun pageTitleIs22BoldWithTightTracking() {
        val style = NestroTypeScale.pageTitle
        assertEquals(22.sp, style.fontSize)
        assertEquals(FontWeight.Bold, style.fontWeight)
        assertEquals((-0.5).sp, style.letterSpacing)
    }

    @Test
    fun rowTitleIs18Bold() {
        val style = NestroTypeScale.rowTitle
        assertEquals(18.sp, style.fontSize)
        assertEquals(FontWeight.Bold, style.fontWeight)
    }

    @Test
    fun bodyIs16RegularWithLooseLineHeight() {
        val style = NestroTypeScale.body
        assertEquals(16.sp, style.fontSize)
        assertEquals(FontWeight.Normal, style.fontWeight)
        assertEquals(25.6.sp, style.lineHeight)
    }

    @Test
    fun secondaryIs15RegularWithLooseLineHeight() {
        val style = NestroTypeScale.secondary
        assertEquals(15.sp, style.fontSize)
        assertEquals(FontWeight.Normal, style.fontWeight)
        assertEquals(26.sp, style.lineHeight)
    }

    @Test
    fun valueIs15Medium() {
        val style = NestroTypeScale.value
        assertEquals(15.sp, style.fontSize)
        assertEquals(FontWeight.Medium, style.fontWeight)
    }

    @Test
    fun groupLabelIs13SemiBoldWithWideTracking() {
        val style = NestroTypeScale.groupLabel
        assertEquals(13.sp, style.fontSize)
        assertEquals(FontWeight.SemiBold, style.fontWeight)
        assertEquals(0.5.sp, style.letterSpacing)
    }

    @Test
    fun nameCapsuleIs16SemiBold() {
        val style = NestroTypeScale.nameCapsule
        assertEquals(16.sp, style.fontSize)
        assertEquals(FontWeight.SemiBold, style.fontWeight)
    }
}
