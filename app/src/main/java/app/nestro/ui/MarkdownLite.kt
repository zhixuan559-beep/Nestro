package app.nestro.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * 第十一轮第 10 项：回复排版轻渲染。真机截图里 ** 星号原样露出（Markdown 没渲染），
 * 不许把标记符号甩给用户。只做聊天里真用得上的：**粗体**、# 标题、- 列表、反引号代码；
 * 其余裸星号去掉。纯函数，输出保证不含 "**"。
 */
private val HEADING_REGEX = Regex("""^(#{1,6})\s+(.*)$""")
private val BULLET_REGEX = Regex("""^(\s*)[-*]\s+(.*)$""")
private val INLINE_ITALIC_REGEX = Regex("""\*([^*]+)\*""")

internal fun renderMarkdownLite(text: String): AnnotatedString = buildAnnotatedString {
    val lines = text.replace("\r\n", "\n").split("\n")
    lines.forEachIndexed { index, rawLine ->
        if (index > 0) append("\n")
        var line = rawLine
        var boldLine = false
        val heading = HEADING_REGEX.find(line.trimStart())
        if (heading != null) {
            line = heading.groupValues[2]
            boldLine = true
        } else {
            val bullet = BULLET_REGEX.find(line)
            if (bullet != null) line = bullet.groupValues[1] + "• " + bullet.groupValues[2]
        }
        appendInlineMarkdown(line, boldLine)
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendInlineMarkdown(
    line: String,
    boldLine: Boolean,
) {
    // 先拆 **粗体**，段内再去反引号与裸星号。
    val parts = line.split("**")
    parts.forEachIndexed { index, part ->
        val cleaned = part.replace("`", "")
            .replace(INLINE_ITALIC_REGEX, "$1")
        if (cleaned.isEmpty()) return@forEachIndexed
        if (boldLine || index % 2 == 1) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(cleaned) }
        } else {
            append(cleaned)
        }
    }
}
