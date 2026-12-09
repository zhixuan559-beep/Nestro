package app.nestro.phone.virtualdisplay.mika

/*
 * 第17轮：虚拟屏真画面 + 按屏读屏的纯逻辑（无 Android 依赖，JVM 单测直验）。
 * 根因回顾：空虚拟屏无窗口不出帧；旧 dump 不带 display 读的是主屏层级，
 * 探活恒成功、微信列表永远读不到。本文件收口三件纯事：
 * 窗口按 displayId 过滤、节点树转与 MikaShellScreenReader 兼容的 XML、
 * 带 displayId 的 dump 命令构造；外加启动返回码人话与首帧门。
 * 作者：婉儿自写（大肥鱼 DeepSeek 出稿回空后接手）。
 */

/** 助手侧 AccessibilityNodeInfo 的纯快照（转换在 MikaVirtualDisplayService）。 */
data class MikaHierarchyNode(
    val text: String = "",
    val contentDescription: String = "",
    val resourceId: String = "",
    val className: String = "",
    val packageName: String = "",
    val boundsLeft: Int = 0,
    val boundsTop: Int = 0,
    val boundsRight: Int = 0,
    val boundsBottom: Int = 0,
    val clickable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    val focusable: Boolean = false,
    val focused: Boolean = false,
    val scrollable: Boolean = false,
    val longClickable: Boolean = false,
    val password: Boolean = false,
    val selected: Boolean = false,
    val children: List<MikaHierarchyNode> = emptyList(),
)

/** 一个无障碍窗口的纯快照：所在屏 + 根节点（无根为 null）。 */
data class MikaWindowSnapshot(
    val displayId: Int,
    val root: MikaHierarchyNode?,
)

object MikaDisplayHierarchy {

    /** 只留目标虚拟屏上、且有根节点的窗口，保序（系统返回即 z 序，最上层在前）。 */
    fun windowsOnDisplay(
        windows: List<MikaWindowSnapshot>,
        displayId: Int,
    ): List<MikaWindowSnapshot> =
        windows.filter { it.displayId == displayId && it.root != null }

    /**
     * 目标屏最上层窗口。只读这一扇：占位页在微信底下时不混进快照，
     * 与 `uiautomator dump` 单层级口径一致。无窗口（占位未起）返回 null，
     * 调用方走恢复，绝不拿主屏层级冒充。
     */
    fun topWindowOnDisplay(
        windows: List<MikaWindowSnapshot>,
        displayId: Int,
    ): MikaWindowSnapshot? = windowsOnDisplay(windows, displayId).firstOrNull()

    /** 节点树 → uiautomator dump 兼容 XML，MikaShellScreenReader 直接解析。 */
    fun toHierarchyXml(root: MikaHierarchyNode): String {
        val out = StringBuilder()
        out.append("<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>")
        out.append("<hierarchy rotation=\"0\">")
        appendNode(out, root, index = 0)
        out.append("</hierarchy>")
        return out.toString()
    }

    private fun appendNode(out: StringBuilder, node: MikaHierarchyNode, index: Int) {
        out.append("<node")
        attr(out, "index", index.toString())
        // 密码节点永不输出文字（与 MikaShellScreenReader.displayText 同口径）。
        attr(out, "text", if (node.password) "" else node.text)
        attr(out, "resource-id", node.resourceId)
        attr(out, "class", node.className)
        attr(out, "package", node.packageName)
        attr(out, "content-desc", node.contentDescription)
        attr(out, "checkable", node.checkable.toString())
        attr(out, "checked", node.checked.toString())
        attr(out, "clickable", node.clickable.toString())
        attr(out, "enabled", node.enabled.toString())
        attr(out, "focusable", node.focusable.toString())
        attr(out, "focused", node.focused.toString())
        attr(out, "scrollable", node.scrollable.toString())
        attr(out, "long-clickable", node.longClickable.toString())
        attr(out, "password", node.password.toString())
        attr(out, "selected", node.selected.toString())
        attr(
            out, "bounds",
            "[${node.boundsLeft},${node.boundsTop}][${node.boundsRight},${node.boundsBottom}]",
        )
        if (node.children.isEmpty()) {
            out.append(" />")
            return
        }
        out.append('>')
        node.children.forEachIndexed { childIndex, child -> appendNode(out, child, childIndex) }
        out.append("</node>")
    }

    private fun attr(out: StringBuilder, name: String, value: String) {
        out.append(' ').append(name).append("=\"").append(escapeXml(value)).append('"')
    }

    /** 属性转义：& < > " ' 全转，非法控制字符直接去掉，避免整棵 XML 解析失败。 */
    fun escapeXml(value: String): String {
        val out = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&apos;")
                '\t', '\n', '\r' -> out.append(ch)
                else -> if (ch.code >= 0x20) out.append(ch)
            }
        }
        return out.toString()
    }

    /**
     * shell 兜底读屏命令：必须带 --display-id 读虚拟屏。
     * 绝不构造不带 display 的主屏 dump——那正是第17轮修掉的假探活根因。
     */
    fun dumpCommand(displayId: Int): String {
        require(displayId >= 0) { "displayId 无效" }
        val file = "/data/local/tmp/nestro_dump_$displayId.xml"
        return "uiautomator dump --display-id $displayId $file && cat $file"
    }

    /** 从混合输出里截出层级 XML；没有就是失败（null），不冒充。 */
    fun extractHierarchy(raw: String?): String? {
        if (raw.isNullOrEmpty()) return null
        val start = raw.indexOf("<hierarchy")
        return if (start < 0) null else raw.substring(start)
    }
}

/** 助手 startApp/startView 返回码（与 MikaVirtualDisplayService 同源常量）。 */
object MikaLaunchCode {
    const val OK = 0
    const val IN_USE_ON_MAIN = 1
    const val NOT_FOUND = 2
    const val ERROR = 3
    const val INVALID_LINK = 6
    const val IN_USE_BY_OTHER = 7

    /**
     * 启动失败说人话（第17轮③）：只说用户能照做的下一步，不说机制名。
     * IN_USE_ON_MAIN 必须明说应用在主屏开着、先切走——旧版只报
     * 「目标未匹配或动作未成功」，用户根本不知道卡在哪。
     */
    fun humanMessage(code: Int, appLabel: String): String {
        val label = appLabel.trim().ifBlank { "这个应用" }
        return when (code) {
            OK -> ""
            IN_USE_ON_MAIN -> "${label}正在你手机主屏上开着，先切走或关掉它，再点继续"
            NOT_FOUND -> "没找到这个应用"
            IN_USE_BY_OTHER -> "${label}正在别处开着，先关掉它，再点继续"
            else -> "这个应用没打开成功，点继续重试"
        }
    }
}

/**
 * 首帧门（第17轮①）：等首帧 → 无帧重建一次 → 再等。
 * 两次都无帧必须返回 null 不放行——旧版第二次 await 结果被忽略，
 * 无画面也放行，小窗就一直「等待虚拟屏画面…」。
 */
object MikaFirstFrameGate {
    suspend fun <T> awaitOrRebuild(
        first: T,
        hasFrame: suspend (T) -> Boolean,
        rebuild: suspend () -> T?,
    ): T? {
        if (hasFrame(first)) return first
        val rebuilt = rebuild() ?: return null
        return if (hasFrame(rebuilt)) rebuilt else null
    }
}
