package app.nestro.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 第四轮第 3 项③（字体美化，round4-rev 修正版效果图定版）：
 * 全软件唯一的字阶来源。设置页、抽屉、主界面、资料页已接上；
 * 其余页（工作流、Agent 页、日历、共建工作台等）仍走 Material 默认字阶，后续逐屏再接。
 *
 * 字体：不打包字体文件。Android 系统默认无衬线字体渲染中文时走 Noto Sans CJK SC，
 * 与效果图 pin 的 "Noto Sans CJK SC" 同源；FontFamily.SansSerif 即系统默认无衬线。
 * 字阶（效果图 round4-04-settings / round4-02-drawer 图注）：
 * 页标题 22/700（字距 -0.5）、行名 17/600、正文 16/400（行高 1.6）、
 * 次要 15/400（行高 1.6）、辅助值 13/500、组标签 12/600（字距 +0.5）、名字胶囊 16/600。
 */
val NestroFontFamily: FontFamily = FontFamily.SansSerif

object NestroTypeScale {
    /** 页标题：设置/资料页顶部大标题。 */
    val pageTitle: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    )

    /** 行名：设置组行、抽屉行、第二层小标题。 */
    val rowTitle: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold
    )

    /** 正文：长段落说明文字。 */
    val body: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 16.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 25.6.sp
    )

    /** 次要：页副标题、行下说明、灰色提示。 */
    val secondary: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 15.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 24.sp
    )

    /** 辅助值：行右侧的右值（如“DeepSeek”“纯白”）。 */
    val value: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium
    )

    /** 组标签：设置页分组小标题。 */
    val groupLabel: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp
    )

    /** 名字胶囊：顶栏主助手名字。 */
    val nameCapsule: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold
    )
}
