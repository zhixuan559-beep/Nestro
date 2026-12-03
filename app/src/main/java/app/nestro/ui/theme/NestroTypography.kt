package app.nestro.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 第四轮第 3 项③（字体美化，round4-rev 修正版效果图定版）＋第五轮第 7 项（与 Adrian
 * 2026-12-03 早重发的效果图 1000060078/79 一比一，实测字高反推）：
 * 全软件唯一的字阶来源。设置页、抽屉、主界面、资料页已接上；
 * 其余页（工作流、Agent 页、日历、共建工作台等）仍走 Material 默认字阶，后续逐屏再接。
 *
 * 字体：不打包字体文件。Android 系统默认无衬线字体渲染中文时走 Noto Sans CJK SC，
 * 与效果图 pin 的 "Noto Sans CJK SC" 同源（开源：github.com/notofonts/noto-cjk，
 * OFL；Android 系统自带即是该字体，打包 TTC 只增包体、无视觉收益，故不用）；
 * FontFamily.SansSerif 即系统默认无衬线。效果图「字体单薄」的根因是字重：
 * 系统 CJK 字体常不带 SemiBold（600）字重、回落偏细，故行名改用真 Bold（700）。
 * 字阶（390pt 宽效果图实测字高反推，2026-12-03）：
 * 大标题 28/700（字距 -0.5，设置页「设置」）、页标题 22/700（字距 -0.5）、
 * 行名 18/700、正文 16/400（行高 1.6）、次要 15/400（行高 26）、
 * 辅助值 15/500、组标签 13/600（字距 +0.5）、名字胶囊 16/600。
 * 卡片圆角 12dp、页边距 16dp（效果图实测：卡片 x 16..373、圆角约 12px、行高约 51px）。
 */
val NestroFontFamily: FontFamily = FontFamily.SansSerif

object NestroTypeScale {
    /** 大标题：设置页顶部「设置」（效果图实测约 28pt Bold）。 */
    val screenTitle: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    )

    /** 页标题：资料页头卡名字、空态标题。 */
    val pageTitle: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    )

    /** 行名：设置组行、抽屉行、第二层小标题（效果图实测约 18pt、真 Bold 才饱满）。 */
    val rowTitle: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold
    )

    /** 正文：长段落说明文字。 */
    val body: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 16.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 25.6.sp
    )

    /** 次要：页副标题、行下说明、灰色提示（效果图副标题两行行距约 26px）。 */
    val secondary: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 15.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 26.sp
    )

    /** 辅助值：行右侧的右值（如“DeepSeek”“纯白”，效果图实测约 15pt）。 */
    val value: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium
    )

    /** 组标签：设置页分组小标题（效果图实测约 13pt）。 */
    val groupLabel: TextStyle = TextStyle(
        fontFamily = NestroFontFamily,
        fontSize = 13.sp,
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
