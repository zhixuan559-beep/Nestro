package app.nestro.data

/**
 * 第十一轮第 10 项：小轩回复去机械词。真机截图里问它能干啥，回复夹「信号信号」
 * 这类内部/机械词汇——生成侧清洗是最后一道防线（系统提示里也已明说不许）。
 * 只删机械用法：独立成行的「信号」、重复的「信号信号」、行首内部模式头；
 * 正常句子里的单个「信号」（如「手机信号不好」）保留，不误伤正文。
 */
internal fun cleanAssistantReplyText(text: String): String {
    var cleaned = stripInternalModeHeader(text)
    // 重复机械词整段删（含中间可能的标点/空格），如「信号信号」「信号，信号」。
    cleaned = cleaned.replace(Regex("""信号[\s，,、]*信号"""), "")
    // 独立成行的机械词整行删。
    cleaned = cleaned.lines()
        .filterNot { line -> line.trim().trim('：', ':', '。', '，', ',') in MECHANICAL_STANDALONE_LINES }
        .joinToString("\n")
    // 行首机械词前缀（如「信号：我能帮你…」）剥掉前缀留正文。
    cleaned = cleaned.replace(Regex("""(?m)^\s*(信号|通道|链路|模块|调度)\s*[：:]\s*"""), "")
    // 清洗留下的多余空行与行首尾空格收干净。
    cleaned = cleaned.replace(Regex("""\n{3,}"""), "\n\n")
    return cleaned.trim()
}

private val MECHANICAL_STANDALONE_LINES = setOf("信号", "通道", "链路", "模块", "调度", "DIRECT", "TOOL")
