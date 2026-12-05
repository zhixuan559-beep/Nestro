package app.nestro.phone.virtualdisplay.mika

import app.nestro.phone.PhoneAgentCoordinates
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * 虚拟屏界面读取：`uiautomator dump` 的 XML 层级 → 文本快照。
 *
 * 第 6 轮：无障碍服务整套删除后，虚拟屏内的节点不再走 AccessibilityNodeInfo，
 * 改走 shell 通道 `uiautomator dump`（见 MikaVirtualDisplayController.Session.dumpHierarchyXml）。
 * 本文件是纯函数（无 Android 依赖），JVM 单测可直接验证。
 *
 * 已知口径（真机验收时核对）：`uiautomator dump` 以当前活动窗口为准，
 * 虚拟屏应用处于前台时应为虚拟屏的层级；若返回的是主屏层级，
 * 解析结果会与虚拟屏实际画面不符——真机微信验收就是验证这一点的关口。
 */
object MikaShellScreenReader {

    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom
        fun area(): Long = (right - left).toLong() * (bottom - top)
    }

    data class Node(
        val text: String,
        val contentDescription: String,
        val resourceId: String,
        val className: String,
        val packageName: String,
        val bounds: Bounds?,
        val clickable: Boolean,
        val editable: Boolean,
        val scrollable: Boolean,
        val password: Boolean,
        val focused: Boolean,
        val enabled: Boolean,
    ) {
        /** 节点可读的显示文字：文本优先，内容描述兜底；密码字段永不输出文字。 */
        val displayText: String get() = if (password) "" else text.ifBlank { contentDescription }
    }

    private val BOUNDS_REGEX = Regex("""\[(\d+),(\d+)]\[(\d+),(\d+)]""")

    fun parseBounds(raw: String): Bounds? {
        val match = BOUNDS_REGEX.find(raw.trim()) ?: return null
        val (left, top, right, bottom) = match.destructured
        return Bounds(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
    }

    /**
     * 解析 uiautomator dump 的 XML。`raw` 可能是 `uiautomator dump … && cat …` 的
     * 混合输出（前面带一行 "UI hierchary dumped to: …"），先截到 `<hierarchy` 再解析。
     * 多窗口时优先取含 focused 节点的那个窗口子树；没有 focused 节点时全取。
     */
    fun parseHierarchy(raw: String): List<Node> {
        val start = raw.indexOf("<hierarchy")
        if (start < 0) return emptyList()
        val xml = raw.substring(start)
        val document = runCatching {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = false
            // dump 输出是本机生成的固定结构，不解析外部实体。
            runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        }.getOrNull() ?: return emptyList()
        val root = document.documentElement ?: return emptyList()
        val windows = (0 until root.childNodes.length)
            .mapNotNull { root.childNodes.item(it) as? Element }
            .filter { it.tagName == "node" }
        if (windows.isEmpty()) return emptyList()
        val parsed = windows.map { collect(it) }
        val focusedWindows = parsed.filter { window -> window.any { it.focused } }
        val selected = focusedWindows.ifEmpty { parsed }.flatten()
        return selected
    }

    private fun collect(element: Element): List<Node> {
        val node = readNode(element)
        val children = (0 until element.childNodes.length)
            .mapNotNull { element.childNodes.item(it) as? Element }
            .filter { it.tagName == "node" }
            .flatMap { collect(it) }
        return listOf(node) + children
    }

    private fun readNode(element: Element): Node {
        val attr = { name: String -> element.getAttribute(name).orEmpty() }
        val className = attr("class")
        return Node(
            text = attr("text").trim(),
            contentDescription = attr("content-desc").trim(),
            resourceId = attr("resource-id").trim(),
            className = className,
            packageName = attr("package"),
            bounds = parseBounds(attr("bounds")),
            clickable = attr("clickable") == "true",
            editable = className.substringAfterLast('.') == "EditText" ||
                className.endsWith("EditText"),
            scrollable = attr("scrollable") == "true",
            password = attr("password") == "true",
            focused = attr("focused") == "true",
            enabled = attr("enabled") != "false",
        )
    }

    /**
     * 格式化为模型可读的快照：每行一个可见节点的文字，行尾标注中心点千分比坐标
     * （与旧的无障碍快照格式一致，模型继续用 click_at 点按）。
     * 密码节点不输出；无文字节点不输出；最多 120 行。
     */
    fun formatSnapshot(nodes: List<Node>, displayWidth: Int, displayHeight: Int): String {
        val lines = mutableListOf<String>()
        for (node in nodes) {
            if (lines.size >= 120) break
            val value = node.displayText.trim().take(180)
            if (value.isBlank()) continue
            val bounds = node.bounds
            val annotated = if (bounds != null) {
                val center = PhoneAgentCoordinates.centerPermille(
                    bounds.left, bounds.top, bounds.right, bounds.bottom, displayWidth, displayHeight
                )
                if (center != null) "$value ${PhoneAgentCoordinates.suffix(center.first, center.second)}" else value
            } else value
            lines += annotated
        }
        return lines.joinToString("\n").ifBlank { "当前页面没有可读取的文本。" }
    }

    /** 按精确文字匹配（文本或内容描述，忽略大小写）：与旧 clickVisibleText 的匹配口径一致。 */
    fun findByText(nodes: List<Node>, exactText: String): List<Node> {
        val normalized = exactText.trim()
        if (normalized.isBlank()) return emptyList()
        return nodes.filter {
            !it.password && it.bounds != null &&
                (it.text.equals(normalized, ignoreCase = true) ||
                    it.contentDescription.equals(normalized, ignoreCase = true))
        }
    }

    /**
     * 按标签找唯一可编辑输入框：标签匹配输入框自身的文本/内容描述/resource-id 尾段，
     * 或匹配某个可见标签节点、再取其后代里的可编辑框（旧 visit/collectEditable 的口径）。
     */
    fun findEditableFields(nodes: List<Node>, label: String): List<Node> {
        val normalized = label.trim()
        if (normalized.isBlank()) return emptyList()
        val direct = nodes.filter { it.editable && !it.password && it.bounds != null && matchesLabel(it, normalized) }
        if (direct.isNotEmpty()) return direct.distinctBy { it.bounds }
        // 标签节点本身不可编辑：取其子树里的可编辑框。parseHierarchy 已把层级拍平，
        // 用包名+类名无法重建父子关系，退回“标签后出现”的启发式：取标签节点之后
        // 第一个同窗口内的可编辑框。
        val labelIndex = nodes.indexOfFirst {
            !it.password && (it.text.equals(normalized, ignoreCase = true) ||
                it.contentDescription.equals(normalized, ignoreCase = true))
        }
        if (labelIndex < 0) return emptyList()
        return nodes.drop(labelIndex + 1)
            .filter { it.editable && !it.password && it.bounds != null }
            .take(1)
    }

    private fun matchesLabel(node: Node, label: String): Boolean {
        if (node.text.equals(label, ignoreCase = true)) return true
        if (node.contentDescription.equals(label, ignoreCase = true)) return true
        val idTail = node.resourceId.substringAfterLast('/').substringAfterLast(':')
        return idTail.isNotBlank() && idTail.equals(label, ignoreCase = true)
    }

    /** 目标点处最深（面积最小）的可见节点，仅用于点按前的安全核查。 */
    fun findNodeAtPoint(nodes: List<Node>, x: Int, y: Int): Node? =
        nodes.filter { it.bounds?.contains(x, y) == true && !it.password }
            .minByOrNull { it.bounds?.area() ?: Long.MAX_VALUE }

    fun findScrollable(nodes: List<Node>): Node? =
        nodes.firstOrNull { it.scrollable && it.bounds != null }

    fun centerPermille(node: Node, displayWidth: Int, displayHeight: Int): Pair<Int, Int>? {
        val bounds = node.bounds ?: return null
        return PhoneAgentCoordinates.centerPermille(
            bounds.left, bounds.top, bounds.right, bounds.bottom, displayWidth, displayHeight
        )
    }
}
