/*
 * Nestro wireless-debugging transport for the Mika-compatible shell helper.
 * ADB pairing, TLS transport and NSD discovery are adapted from Mika (Apache-2.0).
 */
package app.nestro.phone.virtualdisplay.mika

import android.content.Context
import android.os.Build
import android.util.Log
import app.nestro.phone.virtualdisplay.mika.adb.AdbConnection
import app.nestro.phone.virtualdisplay.mika.adb.AdbPairing
import app.nestro.phone.virtualdisplay.mika.adb.AdbServiceTypes
import app.nestro.phone.virtualdisplay.mika.adb.AndroidAdb
import app.nestro.phone.virtualdisplay.mika.adb.NsdAdbServiceFinder
import app.nestro.phone.virtualdisplay.mika.adb.AdbPeerInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MikaAdbManager(context: Context) {
    private val app = context.applicationContext
    private val finder = NsdAdbServiceFinder(app)

    val shell = MikaHelperHandoffProvider.shell

    suspend fun findPairingPorts(timeoutMs: Long = 3_000L): List<Int> =
        finder.findPorts(AdbServiceTypes.PAIRING, timeoutMs)

    suspend fun findConnectionPorts(timeoutMs: Long = 3_000L): List<Int> =
        finder.findPorts(AdbServiceTypes.CONNECT, timeoutMs)

    /** 第十一轮配对修复：配对等待长驻单次发现，不再每约 4 秒重启撞 FAILURE_MAX_LIMIT。 */
    fun watchPairingPorts(
        onPorts: (List<Int>) -> Unit,
        onError: (Int) -> Unit
    ): AutoCloseable = finder.watchPorts(AdbServiceTypes.PAIRING, onPorts, onError)

    /**
     * 第 8 轮：对已发现的连接端口做一次真实建连探测（TLS + ADB 握手），只问通不通。
     * 未配对的设备握手会失败，探测返回 false——正好说明 ADB 还没连通，不当作已满足。
     */
    suspend fun probeConnectPort(port: Int): Boolean = withContext(Dispatchers.IO) {
        require(port in 1..65535)
        runCatching {
            val tls = AndroidAdb.tls(AndroidAdb.identity(app))
            AdbConnection.open("127.0.0.1", port, tls).use { true }
        }.getOrDefault(false)
    }

    suspend fun pair(pairingPort: Int, pairingCode: String, timeoutMs: Long = PAIR_TIMEOUT_MS): AdbPeerInfo =
        withTimeout(timeoutMs) {
            withContext(Dispatchers.IO) {
                check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { "Wireless ADB TLS pairing requires Android 10 or later" }
                require(pairingPort in 1..65535)
                require(pairingCode.matches(Regex("[0-9]{6}")))
                val activeSocket = AtomicReference<Closeable?>(null)
                suspendCancellableCoroutine { continuation ->
                    continuation.invokeOnCancellation {
                        runCatching { activeSocket.getAndSet(null)?.close() }
                    }
                    try {
                        val identity = AndroidAdb.pairingIdentity(app)
                        val info = AdbPairing(AndroidAdb.tls(identity)).pair(
                            host = "127.0.0.1",
                            port = pairingPort,
                            code = pairingCode,
                            timeoutMs = timeoutMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                            onSocketOpened = { socket -> activeSocket.set(socket) }
                        )
                        if (continuation.isActive) continuation.resume(info)
                    } catch (t: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(t)
                    } finally {
                        activeSocket.set(null)
                    }
                }
            }
        }

    /** Launch the shell-UID helper through the already paired local adbd service. */
    suspend fun launchHelper(timeoutMs: Long = CONNECT_TIMEOUT_MS): Boolean = withTimeout(timeoutMs) {
        withContext(Dispatchers.IO) {
            val existing = shell.value
            if (existing != null) {
                if (existing.asBinder().isBinderAlive) return@withContext true
                withTimeoutOrNull(BINDER_DEATH_SETTLE_MS) { shell.first { it == null } }
                if (shell.value != null) throw IOException("The previous helper Binder has not detached yet")
            }
            check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { "Isolated shell helper requires Android 12 or later" }
            val candidates = connectPortCandidates()
            if (candidates.isEmpty()) throw IOException("No local wireless-debugging connect port was found")
            val request = MikaHelperCommandFactory.create(app)
            val activeSocket = AtomicReference<Closeable?>(null)
            val activeConnection = AtomicReference<AdbConnection?>(null)
            val cancelHook = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    runCatching { activeConnection.getAndSet(null)?.close() }
                    runCatching { activeSocket.getAndSet(null)?.close() }
                }
            }
            var lastFailure: Throwable? = null
            try {
                for (port in candidates) {
                    ensureActive()
                    val before = shell.value
                    try {
                        val tls = AndroidAdb.tls(AndroidAdb.identity(app))
                        val connection = AdbConnection.open(
                            host = "127.0.0.1",
                            port = port,
                            tls = tls,
                            timeoutMs = CONNECT_SOCKET_TIMEOUT_MS,
                            onSocketOpened = { activeSocket.set(it) }
                        )
                        activeConnection.set(connection)
                        connection.use { conn ->
                            val stream = conn.exec(request.command)
                            try {
                                stream.write(request.stdinLine)
                                val attached = withTimeoutOrNull(HANDOFF_TIMEOUT_MS) {
                                    shell.first { current -> current != null && current !== before }
                                }
                                if (attached != null) return@withContext true
                            } finally {
                                runCatching { stream.close() }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (t: Throwable) {
                        lastFailure = t
                        Log.w(TAG, "helper launch failed on local ADB port " + port, t)
                    } finally {
                        activeConnection.set(null)
                        activeSocket.set(null)
                    }
                }
                throw IOException("Unable to start or attach the isolated phone helper", lastFailure)
            } finally {
                cancelHook?.dispose()
            }
        }
    }

    /**
     * 第 6 轮：经已配对的无线调试连接执行一条 shell 命令并返回标准输出。
     * 屏幕读取（`uiautomator dump`）与中文兜底输入都走这里。
     * 命令经 `sh -c` 执行；readText 会等到命令退出、对端关闭流为止，
     * 超时用 withTimeoutOrNull 兜底（极端情况下底层的阻塞读可能多占一个 IO 线程，
     * 命令本身已退出时不影响结果）。
     */
    suspend fun execShellCommand(command: String, timeoutMs: Long = 15_000L): String = withContext(Dispatchers.IO) {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { "Shell helper requires Android 12 or later" }
        val candidates = connectPortCandidates()
        if (candidates.isEmpty()) throw IOException("No local wireless-debugging connect port was found")
        var lastFailure: Throwable? = null
        for (port in candidates) {
            try {
                val tls = AndroidAdb.tls(AndroidAdb.identity(app))
                AdbConnection.open("127.0.0.1", port, tls).use { connection ->
                    val stream = connection.exec("sh -c " + shellQuote(command))
                    try {
                        return@withContext withTimeoutOrNull(timeoutMs) { stream.readText() }
                            ?: throw IOException("shell command timed out after ${timeoutMs}ms")
                    } finally {
                        runCatching { stream.close() }
                    }
                }
            } catch (t: Throwable) {
                lastFailure = t
                Log.w(TAG, "shell exec failed on local ADB port " + port, t)
            }
        }
        throw IOException("Unable to run shell command over wireless debugging", lastFailure)
    }

    /** NSD 发现的连接端口 + 系统 TLS 端口（与 launchHelper 共用同一候选集）。 */
    private suspend fun connectPortCandidates(): List<Int> {
        // 发现失败不吞给配对链，但连接候选还有系统 TLS 端口兜底，这里降级为空集继续试。
        val discovered = runCatching { finder.findPorts(AdbServiceTypes.CONNECT, 3_000L) }.getOrDefault(emptyList())
        return (discovered + (systemTlsPort()?.let(::listOf) ?: emptyList())).distinct()
    }

    private fun shellQuote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    fun adapterOrNull(): MikaAidlShellAdapter? = shell.value?.let(::MikaAidlShellAdapter)

    private fun systemTlsPort(): Int? = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            .invoke(null, "service.adb.tls.port") as? String
    }.getOrNull()?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }

    private companion object {
        const val TAG = "NestroMikaAdb"
        const val PAIR_TIMEOUT_MS = 12_000L
        const val CONNECT_TIMEOUT_MS = 18_000L
        const val CONNECT_SOCKET_TIMEOUT_MS = 5_000
        const val HANDOFF_TIMEOUT_MS = 8_000L
        const val BINDER_DEATH_SETTLE_MS = 2_000L
    }
}
