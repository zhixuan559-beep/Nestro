/* Adapted from Mika (https://github.com/wangzan101/Mika), Apache License 2.0. */
package app.nestro.phone.virtualdisplay.mika.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.NetworkInterface

/** NSD 发现启动失败（错误码不吞：FAILURE_MAX_LIMIT=4 等，调用方退避重试）。 */
class NsdDiscoveryException(val errorCode: Int) :
    IllegalStateException("NSD discovery failed: $errorCode")

/** 第十一轮配对修复：发现失败指数退避 4s→8s→16s→30s 封顶，不空转撞限流。纯函数，可单测。 */
internal fun nsdDiscoveryBackoffMs(attempt: Int): Long =
    when (attempt.coerceAtLeast(0)) {
        0 -> 4_000L
        1 -> 8_000L
        2 -> 16_000L
        else -> 30_000L
    }

/**
 * 用系统 mDNS(NsdManager)找本机 adbd 公布的端口。只认地址属于本机网卡的结果,
 * 同一局域网里别的手机也会公布同名服务。拿到端口后由调用方连 127.0.0.1。
 *
 * 第十一轮配对修复（Adrian 真机「配对破不了」首要嫌疑）：旧实现看门循环每约 4 秒
 * discoverServices→stopServiceDiscovery 全套重启，撞 Android NSD 的
 * FAILURE_MAX_LIMIT 后错误被吞成空列表，输码通知永远发不出来。
 * 现在配对等待走 [watchPorts] 长驻单次发现（整个窗口只启停一次），
 * 启动失败把 errorCode 往上抛由调用方退避；[findPorts] 一次性 API 保留给既有调用方，
 * 但同样不再吞错误。
 */
class NsdAdbServiceFinder(context: Context) : AdbServiceFinder {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private val resolveMutex = Mutex()

    /**
     * 长驻发现：discoverServices 只调一次，端口集变化才回调 [onPorts]，
     * 启动失败回调 [onError]（errorCode 原样）。返回的句柄 close 时停发现。
     */
    fun watchPorts(
        serviceType: String,
        onPorts: (List<Int>) -> Unit,
        onError: (Int) -> Unit
    ): AutoCloseable {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val portsByService = LinkedHashMap<String, Int>()
        val lock = Any()
        fun emit() {
            val ports = synchronized(lock) { portsByService.values.distinct() }
            onPorts(ports)
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                scope.launch {
                    val port = resolveMutex.withLock { resolve(info) } ?: return@launch
                    synchronized(lock) { portsByService[info.serviceName] = port }
                    emit()
                }
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                val removed = synchronized(lock) { portsByService.remove(info.serviceName) != null }
                if (removed) emit()
            }
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                onError(errorCode)
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        return AutoCloseable {
            runCatching { nsd.stopServiceDiscovery(listener) }
            scope.cancel()
        }
    }

    override suspend fun findPorts(serviceType: String, timeoutMs: Long): List<Int> {
        val services = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        var startError: Int? = null
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { services.trySend(info) }
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                startError = errorCode
                services.close()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        val ports = LinkedHashSet<Int>()
        try {
            withTimeoutOrNull(timeoutMs) {
                var settleUntil = Long.MAX_VALUE
                while (System.currentTimeMillis() < settleUntil) {
                    val info = withTimeoutOrNull((settleUntil - System.currentTimeMillis()).coerceAtMost(timeoutMs)) {
                        services.receiveCatching().getOrNull()
                    } ?: break
                    resolveMutex.withLock { resolve(info) }?.let {
                        ports += it
                        if (settleUntil == Long.MAX_VALUE) settleUntil = System.currentTimeMillis() + SETTLE_MS
                    }
                }
            }
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
        // 错误不吞：启动失败与「没发现」必须分得清，调用方才能退避。
        startError?.let { throw NsdDiscoveryException(it) }
        return ports.toList()
    }

    /**
     * 解析一条服务,是本机的就给出端口;解析失败或不是本机为 null。
     * 系统只允许一个进行中解析（调用方用 resolveMutex 串行化）；
     * 超时后多等一会儿让回调落定，避免下一条解析撞 FAILURE_ALREADY_ACTIVE。
     */
    private suspend fun resolve(info: NsdServiceInfo): Int? {
        val done = Channel<Int?>(1)
        @Suppress("DEPRECATION")
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { done.trySend(null) }
            override fun onServiceResolved(info: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                done.trySend(info.port.takeIf { isLocal(info.host) })
            }
        })
        return withTimeoutOrNull(RESOLVE_MS) { done.receive() }
            ?: withTimeoutOrNull(RESOLVE_SETTLE_MS) { done.receive() }
    }

    private fun isLocal(host: InetAddress?): Boolean {
        if (host == null) return false
        if (host.isLoopbackAddress) return true
        return runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence().any { nic -> nic.inetAddresses.asSequence().any { it == host } }
        }.getOrDefault(false)
    }

    private companion object {
        const val SETTLE_MS = 400L
        const val RESOLVE_MS = 1_500L
        const val RESOLVE_SETTLE_MS = 2_000L
    }
}
