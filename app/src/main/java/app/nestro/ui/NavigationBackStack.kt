package app.nestro.ui

/**
 * 第十一轮第 4 项：全应用逐层返回的导航栈纯逻辑。
 * 栈里存「来路页」：前进一层压一层，返回只弹一层落回上一层，
 * 不许再像以前那样任何页返回都直跳主界面。主界面是根层，回到根层栈清空。
 */
internal object NavigationBackStack {
    private val ROOT_PAGES = setOf("home", "chat")

    fun isRoot(page: String): Boolean = page in ROOT_PAGES

    /** 前进导航 from -> to 后的新栈。回到根层清栈；原地不动不压栈；连续重复来路不叠。 */
    fun record(stack: List<String>, from: String, to: String): List<String> {
        if (from == to) return stack
        if (isRoot(to)) return emptyList()
        if (stack.lastOrNull() == from) return stack
        return stack + from
    }

    /** 返回一层：返回（落点页, 新栈）；栈空返回 null，调用方落回根层。 */
    fun pop(stack: List<String>): Pair<String, List<String>>? {
        val target = stack.lastOrNull() ?: return null
        return target to stack.dropLast(1)
    }
}

/**
 * 模型配置三层的父层映射（第十一轮第 4 项）：
 * 预置/Key 页退回所属分类页，分类页退回模型第一层（null）。
 * 以前预置页返回直接跳到第一层，中间层被跳过。
 */
internal fun modelKeyPageParent(keyPage: String?): String? = when {
    keyPage == null -> null
    keyPage.startsWith("category:") -> null
    keyPage.startsWith("provider:") -> "category:language"
    keyPage.startsWith("voice-preset:") || keyPage == "voice" -> "category:voice"
    keyPage.startsWith("video-preset:") || keyPage == "video" -> "category:video"
    keyPage.startsWith("image-preset:") -> "category:image"
    else -> null
}
