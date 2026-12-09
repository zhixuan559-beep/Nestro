package app.nestro.phone.virtualdisplay.mika

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import app.nestro.phone.virtualdisplay.mika.adb.AdbConnection
import app.nestro.phone.virtualdisplay.mika.adb.AdbIdentity
import app.nestro.phone.virtualdisplay.mika.adb.AdbMessage
import app.nestro.phone.virtualdisplay.mika.adb.AdbTls
import app.nestro.phone.virtualdisplay.mika.adb.KeyingMaterialExporter
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 第 6 轮仪器化验收：配对后建虚拟屏会话 → 注入点击/文本 → 截屏回传，整条链。
 *
 * - 配对握手本身由 JVM 单测 AdbPairingProtocolTest.pairSucceedsAgainstFakeServer 覆盖；
 * - 这里用本地假 adbd（FakeAdbd）验证 exec 通道能读回 `uiautomator dump`，
 *   再用假屏幕通道（FakeScreenChannel）驱动真实的 MikaPhoneAgentExecutionEnvironment，
 *   走完读屏 → 点按 → 输字（ASCII 与中文粘贴两条路）→ 截屏回传 → 撤销。
 * 不依赖真 adbd、真微信、真无线调试。
 */
class MikaExecutionChainTest {

    private lateinit var context: Context

    @Before
    fun grantTaskAuthorization() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences("nestro_local", Context.MODE_PRIVATE).edit()
            .putLong("phone_task_grant_until", System.currentTimeMillis() + 3_600_000L)
            .apply()
    }

    /** 仿微信聊天页的假屏幕通道：dump 由当前输入框内容动态生成，点按/按键/输字都会记下来。 */
    private class FakeScreenChannel(private val context: Context) : MikaScreenChannel {
        override val logicalWidth: Int = 540
        override val logicalHeight: Int = 960

        var fieldText: String = ""
        val taps = mutableListOf<Pair<Int, Int>>()
        val typedAscii = mutableListOf<String>()
        val swipes = mutableListOf<List<Pair<Float, Float>>>()
        val pressedKeys = mutableListOf<Int>()

        private val frameBytes: ByteArray by lazy {
            val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }

        fun dumpXml(): String =
            "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>" +
                "<hierarchy rotation=\"0\">" +
                "<node index=\"0\" text=\"\" resource-id=\"\" class=\"android.widget.FrameLayout\" package=\"com.tencent.mm\" content-desc=\"\" checkable=\"false\" checked=\"false\" clickable=\"false\" enabled=\"true\" focusable=\"false\" focused=\"false\" scrollable=\"true\" long-clickable=\"false\" password=\"false\" selected=\"false\" bounds=\"[0,0][540,960]\">" +
                "<node index=\"0\" text=\"微信\" resource-id=\"com.tencent.mm:id/title\" class=\"android.widget.TextView\" package=\"com.tencent.mm\" content-desc=\"\" checkable=\"false\" checked=\"false\" clickable=\"false\" enabled=\"true\" focusable=\"false\" focused=\"false\" scrollable=\"false\" long-clickable=\"false\" password=\"false\" selected=\"false\" bounds=\"[0,0][540,100]\" />" +
                "<node index=\"1\" text=\"$fieldText\" resource-id=\"com.tencent.mm:id/input\" class=\"android.widget.EditText\" package=\"com.tencent.mm\" content-desc=\"消息输入框\" checkable=\"false\" checked=\"false\" clickable=\"true\" enabled=\"true\" focusable=\"true\" focused=\"true\" scrollable=\"false\" long-clickable=\"false\" password=\"false\" selected=\"false\" bounds=\"[0,800][400,900]\" />" +
                "<node index=\"2\" text=\"发送\" resource-id=\"com.tencent.mm:id/send\" class=\"android.widget.Button\" package=\"com.tencent.mm\" content-desc=\"\" checkable=\"false\" checked=\"false\" clickable=\"true\" enabled=\"true\" focusable=\"false\" focused=\"false\" scrollable=\"false\" long-clickable=\"false\" password=\"false\" selected=\"false\" bounds=\"[420,800][540,900]\" />" +
                "</node></hierarchy>"

        override suspend fun dumpHierarchyXml(): String = dumpXml()

        override suspend fun tap(xPermille: Int, yPermille: Int): Boolean {
            taps += xPermille to yPermille
            return true
        }

        override suspend fun swipe(points: List<Pair<Float, Float>>, durationMs: Long): Boolean {
            swipes += points
            return true
        }

        override suspend fun pressKey(keyCode: Int): Boolean {
            pressedKeys += keyCode
            when (keyCode) {
                KeyEvent.KEYCODE_DEL -> if (fieldText.isNotEmpty()) fieldText = fieldText.dropLast(1)
                KeyEvent.KEYCODE_PASTE -> {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    fieldText += clip
                }
            }
            return true
        }

        override suspend fun pressBack(): Boolean = true
        override suspend fun launchAppCode(packageName: String): Int = MikaLaunchCode.OK
        override suspend fun openUrl(rawUrl: String): Boolean = true
        override suspend fun topTaskId(): Int = 42
        override suspend fun topTaskPackage(): String = "com.tencent.mm"
        override suspend fun moveTopTaskToMain(): Boolean = true
        override suspend fun moveTaskBack(taskId: Int): Boolean = true

        override suspend fun typeAsciiText(taskId: Int, packageName: String, text: String): Int {
            typedAscii += text
            fieldText += text
            return 1
        }

        /** 假目标应用收到粘贴：直接记为已填入（不读系统剪贴板——测试进程无前台窗口，API 30 上读不到）。 */
        override suspend fun pasteText(text: String): Boolean {
            pressedKeys += KeyEvent.KEYCODE_PASTE
            fieldText += text
            return true
        }

        override suspend fun execShell(command: String): String =
            if (command.contains("uiautomator")) dumpXml() else ""

        override fun latestFrameBytes(): ByteArray = frameBytes
    }

    @Test
    fun chainCaptureClickTypeScreenshotAndUndo() {
        val channel = FakeScreenChannel(context)
        val env = MikaPhoneAgentExecutionEnvironment(context, channel)

        // 读屏：快照含标题与发送按钮坐标。
        val snapshot = env.captureVisibleText()
        assertTrue(snapshot.contains("微信 [x=500,y=52]"))
        assertTrue(snapshot.contains("发送 [x=888,y=885]"))

        // 点按：按精确文字点输入框（非提交类目标），落到输入框中心。
        assertTrue(env.clickVisibleText("消息输入框"))
        assertEquals(listOf(370 to 885), channel.taps)

        // “发送”是提交类操作，按既有风控（旧无障碍服务同款门禁）必须由用户本人确认，Agent 不可代点。
        assertThrows(IllegalArgumentException::class.java) { env.clickVisibleText("发送") }

        // 输字（ASCII 路）：点输入框、清掉旧内容、注入、重新 dump 核验。
        assertTrue(env.setTextOnVisibleField("消息输入框", "hello"))
        assertEquals(listOf("hello"), channel.typedAscii)
        assertEquals("hello", channel.fieldText)
        assertTrue(env.verifyVisibleText("hello"))
        assertTrue(env.screenTextChanged(snapshot))

        // 截屏回传：最新一帧非空。
        val frame = env.latestFrameBytes()
        assertNotNull(frame)
        assertTrue(frame!!.isNotEmpty())

        // 撤销：恢复填字前（空）的值。
        assertTrue(env.canUndoLastTextEdit())
        assertTrue(env.undoLastTextEdit())
        assertEquals("", channel.fieldText)
        assertFalse(env.canUndoLastTextEdit())
    }

    @Test
    fun chainChineseInputGoesThroughClipboardPaste() {
        val channel = FakeScreenChannel(context)
        val env = MikaPhoneAgentExecutionEnvironment(context, channel)

        // 中文不走 injectAsciiText（只支持 ASCII），走剪贴板粘贴。
        assertTrue(env.setTextOnVisibleField("消息输入框", "你好"))
        assertTrue(channel.typedAscii.isEmpty())
        assertTrue(channel.pressedKeys.contains(KeyEvent.KEYCODE_PASTE))
        assertEquals("你好", channel.fieldText)
    }

    @Test
    fun chainScrollUsesSwipe() {
        val channel = FakeScreenChannel(context)
        val env = MikaPhoneAgentExecutionEnvironment(context, channel)

        assertTrue(env.scroll("forward"))
        assertEquals(1, channel.swipes.size)
        assertTrue(env.scroll("backward"))
        assertEquals(2, channel.swipes.size)
    }

    @Test
    fun execReadsDumpFromFakeAdbd() {
        val channel = FakeScreenChannel(context)
        val adbd = FakeAdbd(banner = "device::ro.product.name=test;", execOutput = channel.dumpXml())
        adbd.start()
        val clientTls = AdbTls(AdbIdentity.generate("test-client"), fixedExporter())
        AdbConnection.open("127.0.0.1", adbd.port, clientTls, timeoutMs = 10_000).use { conn ->
            assertEquals("device::ro.product.name=test;", conn.banner)
            val output = conn.exec("uiautomator dump /data/local/tmp/nestro_dump.xml && cat /data/local/tmp/nestro_dump.xml").readText()
            assertTrue(output.contains("<hierarchy"))
            assertTrue(output.contains("com.tencent.mm"))
        }
        adbd.join()
    }

    private companion object {
        val FIXED_EXPORTED: ByteArray = ByteArray(64) { it.toByte() }

        fun fixedExporter(): KeyingMaterialExporter =
            KeyingMaterialExporter { _, _, _ -> FIXED_EXPORTED.copyOf() }

        fun loopback(): InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    }

    /** 会走完 CNXN → STLS → TLS → CNXN 横幅 → OPEN/OKAY/WRTE/CLSE 的假 adbd（复刻 JVM 单测的同名假服务端）。 */
    private class FakeAdbd(private val banner: String, private val execOutput: String) {
        private val serverSocket = ServerSocket(0, 1, loopback())
        val port: Int = serverSocket.localPort
        private val serverTls = AdbTls(AdbIdentity.generate("test-adbd"), fixedExporter())
        private lateinit var worker: Thread

        @Volatile
        private var failure: Throwable? = null

        fun start() {
            worker = thread(name = "fake-adbd") {
                try {
                    serverSocket.use { ss ->
                        val plain = ss.accept()
                        plain.soTimeout = 10_000
                        val input = DataInputStream(plain.getInputStream())
                        val output = plain.getOutputStream()
                        val cnxn = AdbMessage.read(input) ?: return@thread
                        check(cnxn.command == AdbMessage.CNXN)
                        output.write(AdbMessage(AdbMessage.STLS, AdbMessage.STLS_VERSION, 0).encode())
                        output.flush()
                        val stls = AdbMessage.read(input) ?: return@thread
                        check(stls.command == AdbMessage.STLS)
                        val tlsSocket = serverTls.wrap(plain, InetSocketAddress("127.0.0.1", port), client = false)
                        tlsSocket.use {
                            val tlsInput = DataInputStream(it.inputStream)
                            val tlsOutput = it.outputStream
                            val bannerBytes = (banner + "\u0000").toByteArray(Charsets.UTF_8)
                            tlsOutput.write(AdbMessage(AdbMessage.CNXN, AdbMessage.VERSION, 4096, bannerBytes).encode())
                            tlsOutput.flush()
                            val open = AdbMessage.read(tlsInput) ?: return@thread
                            check(open.command == AdbMessage.OPEN)
                            val localId = open.arg0
                            val remoteId = 7
                            tlsOutput.write(AdbMessage(AdbMessage.OKAY, remoteId, localId).encode())
                            tlsOutput.flush()
                            tlsOutput.write(
                                AdbMessage(AdbMessage.WRTE, remoteId, localId, execOutput.toByteArray(Charsets.UTF_8)).encode(),
                            )
                            tlsOutput.flush()
                            val ack = AdbMessage.read(tlsInput) ?: return@thread
                            check(ack.command == AdbMessage.OKAY)
                            tlsOutput.write(AdbMessage(AdbMessage.CLSE, remoteId, localId).encode())
                            tlsOutput.flush()
                        }
                    }
                } catch (e: Throwable) {
                    failure = e
                }
            }
        }

        fun join() {
            worker.join(15_000)
            assertFalse("fake adbd thread still running", worker.isAlive)
            failure?.let { throw AssertionError("fake adbd failed", it) }
        }
    }
}
