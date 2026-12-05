package app.nestro.phone.virtualdisplay.mika

/**
 * 第 6 轮：Phone Agent 与虚拟屏之间的屏幕通道（米卡无线调试通道）。
 *
 * 生产实现是 [MikaVirtualDisplayController.Session]（经由 IMikaShell Binder 与
 * ADB shell exec）；测试用假实现（见 MikaExecutionChainTest）。
 * 无障碍服务删除后，点按/滑动/按键/输字/读屏全部只走这个接口——
 * 不再有任何执行原语依赖 AccessibilityService。
 */
interface MikaScreenChannel {
    val logicalWidth: Int
    val logicalHeight: Int

    /** `uiautomator dump` 的原始 XML（可能含前导提示行），失败时为 null。 */
    suspend fun dumpHierarchyXml(): String?

    /** 按千分比坐标（0..1000）点按虚拟屏。 */
    suspend fun tap(xPermille: Int, yPermille: Int): Boolean

    /** 按归一化坐标（0..1）滑动：点列 + 每点耗时。 */
    suspend fun swipe(points: List<Pair<Float, Float>>, durationMs: Long): Boolean

    /** 向虚拟屏注入单个按键（返回、回车、删除、粘贴等）。 */
    suspend fun pressKey(keyCode: Int): Boolean

    suspend fun pressBack(): Boolean
    suspend fun launchApp(packageName: String): Boolean
    suspend fun openUrl(rawUrl: String): Boolean
    suspend fun topTaskId(): Int
    suspend fun topTaskPackage(): String?
    suspend fun moveTopTaskToMain(): Boolean
    suspend fun moveTaskBack(taskId: Int): Boolean

    /**
     * 经 helper 向当前聚焦输入框注入纯 ASCII 文本。
     * 返回 1=全部送达、2=部分送达、0=失败（与 IMikaShell.injectAsciiText 一致）。
     */
    suspend fun typeAsciiText(taskId: Int, packageName: String, text: String): Int

    /** 经已配对的无线调试连接执行一条 shell 命令，返回标准输出。 */
    suspend fun execShell(command: String): String

    /** 最新一帧虚拟屏画面的 PNG 字节；无帧时为 null。 */
    fun latestFrameBytes(): ByteArray?
}
