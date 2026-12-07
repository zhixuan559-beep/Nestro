/* Adapted from Mika (https://github.com/wangzan101/Mika), Apache License 2.0. */
package app.nestro.phone.virtualdisplay.mika.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.NetworkInterface

/** NSD 发现启动失败（错误码不吞：FAILURE_MAX_LIMIT=4 等，调用方退避重试）。 */
class NsdDiscoveryException(val errorCode: Int) :
    IllegalStateException("NSD discovery failed: $errorCode")

/**
 * 第12轮：配对服务广播地址是否算「本机」。旧判定只认网卡枚举精确相等——
 * 手机开 VPN/隧道时配对服务可能广播在隧道接口（Adrian 真机 172.19.0.1），
 * 枚举漏掉该接口就把本机服务滤掉、通知不弹。放宽为：回环/本机任一接口地址/
 * 私网或链路本地地址都认（配对最终连 127.0.0.1，误认邻居设备也只会配对失败，
 * 不会连错机器）。纯函数，可单测。
 */
internal fun isAcceptablePairingHost(host: InetAddress?, localAddresses: () -> List<InetAddress>): Boolean {
    if (host == null) return false
    if (host.isLoopbackAddress || host.isSiteLocalAddress || host.isLinkLocalAddress) return true
    return localAddresses().any { it == host }
}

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
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(NsdManager::class.java)
    private val resolveMutex = Mutex()

    /**
     * 第12轮：mDNS 是组播，Samsung 等机型在没有 MulticastLock 时会过滤组播包，
     * NSD 发现静默无结果（真机配对页开着、通知却不弹的嫌疑之一）。
     * 发现期间持有组播锁，引用计数、发现结束释放。
     */
    private val multicastLock: WifiManager.MulticastLock? = runCatching {
        (appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createMulticastLock("nestro-adb-pairing")
            .apply { setReferenceCounted(true) }
    }.getOrNull()

    private fun acquireMulticast() { runCatching { multicastLock?.acquire() } }
    private fun releaseMulticast() {
        runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
    }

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
                    // 第12轮：解析失败不许一次定生死——配对页还开着就重试几次，
                    // 旧实现解析撞 ALREADY_ACTIVE/超时即丢弃，通知永远不发。
                    var port: Int? = null
                    var attempt = 0
                    while (port == null && attempt < RESOLVE_ATTEMPTS) {
                        if (attempt > 0) delay(RESOLVE_RETRY_MS)
                        port = resolveMutex.withLock { resolve(info) }
                        attempt++
                    }
                    val found = port ?: return@launch
                    synchronized(lock) { portsByService[info.serviceName] = found }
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
        acquireMulticast()
        nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        return AutoCloseable {
            runCatching { nsd.stopServiceDiscovery(listener) }
            releaseMulticast()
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
        acquireMulticast()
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
            releaseMulticast()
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

    private fun isLocal(host: InetAddress?): Boolean = isAcceptablePairingHost(host) {
        runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .flatMap { nic -> nic.inetAddresses.asSequence() }.toList()
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val RESOLVE_ATTEMPTS = 4
        const val RESOLVE_RETRY_MS = 800L
        const val SETTLE_MS = 400L
        const val RESOLVE_MS = 1_500L
        const val RESOLVE_SETTLE_MS = 2_000L
    }
}
