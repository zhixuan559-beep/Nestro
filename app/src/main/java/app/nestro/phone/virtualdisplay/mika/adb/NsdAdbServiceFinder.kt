/* Adapted from Mika (https://github.com/wangzan101/Mika), Apache License 2.0. */
package app.nestro.phone.virtualdisplay.mika.adb

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.RequiresApi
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
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** NSD 发现启动失败（错误码不吞：FAILURE_MAX_LIMIT=4 等，调用方退避重试）。 */
class NsdDiscoveryException(val errorCode: Int) :
    IllegalStateException("NSD discovery failed: $errorCode")

internal sealed interface ResolveOutcome {
    data class Resolved(val port: Int, val hosts: List<InetAddress> = emptyList()) : ResolveOutcome
    data object RejectedNonLocal : ResolveOutcome
    data class Failed(val errorCode: Int = NsdManager.FAILURE_INTERNAL_ERROR) : ResolveOutcome
}

data class AdbServiceEndpoint(
    val port: Int,
    val hosts: List<InetAddress> = emptyList(),
    val hasConfirmedLocalInterface: Boolean = false,
)

internal suspend fun resolveWithRetries(
    attempts: Int = NsdAdbServiceFinder.DEFAULT_RESOLVE_ATTEMPTS,
    retryDelayMs: Long = NsdAdbServiceFinder.DEFAULT_RESOLVE_RETRY_MS,
    resolveOnce: suspend () -> ResolveOutcome,
): ResolveOutcome {
    var lastFailure = ResolveOutcome.Failed()
    for (attempt in 0 until attempts) {
        if (attempt > 0) delay(retryDelayMs)
        when (val outcome = resolveOnce()) {
            is ResolveOutcome.Resolved -> return outcome
            is ResolveOutcome.RejectedNonLocal -> return outcome
            is ResolveOutcome.Failed -> lastFailure = outcome
        }
    }
    return lastFailure
}

/**
 * watchPorts 的服务发现/解析/错误上报协调器（泛型以便 JVM 单测不碰 Android NsdServiceInfo stub）。
 * 连续 resolve 失败达上限后通过 [onError] 上报，由上层 watchLoop 退避重启 discoverServices，绝不静默挂死。
 */
internal class NsdWatchCoordinator<T>(
    private val scope: CoroutineScope,
    private val serviceNameOf: (T) -> String,
    private val onPorts: (List<Int>) -> Unit,
    private val onError: (Int) -> Unit,
    private val resolveOnce: suspend (T) -> ResolveOutcome,
    private val resolveAttempts: Int = NsdAdbServiceFinder.DEFAULT_RESOLVE_ATTEMPTS,
    private val retryDelayMs: Long = NsdAdbServiceFinder.DEFAULT_RESOLVE_RETRY_MS,
    private val resolveMutex: Mutex = Mutex(),
) {
    private val portsByService = LinkedHashMap<String, Int>()
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val errorReported = AtomicBoolean(false)

    fun onServiceFound(service: T) {
        if (closed.get()) return
        val name = serviceNameOf(service)
        scope.launch {
            val outcome = resolveWithRetries(resolveAttempts, retryDelayMs) {
                resolveMutex.withLock { resolveOnce(service) }
            }
            if (closed.get()) return@launch
            when (outcome) {
                is ResolveOutcome.Resolved -> {
                    synchronized(lock) {
                        portsByService.remove(name)
                        portsByService[name] = outcome.port
                    }
                    emit()
                }
                is ResolveOutcome.RejectedNonLocal -> Unit
                is ResolveOutcome.Failed -> reportError(outcome.errorCode)
            }
        }
    }

    fun onServiceLost(serviceName: String) {
        if (closed.get()) return
        val removed = synchronized(lock) { portsByService.remove(serviceName) != null }
        if (removed) emit()
    }

    fun reportError(errorCode: Int) {
        if (!closed.get() && errorReported.compareAndSet(false, true)) {
            onError(errorCode)
        }
    }

    fun close() {
        closed.set(true)
    }

    private fun emit() {
        val ports = synchronized(lock) { portsByService.values.distinct() }
        onPorts(ports)
    }
}

/**
 * 第12轮：配对服务广播地址是否算「本机」。旧判定只认网卡枚举精确相等——
 * 手机开 VPN/隧道时配对服务可能广播在隧道接口（Adrian 真机 172.19.0.1），
 * 枚举漏掉该接口就把本机服务滤掉、通知不弹。放宽为：回环/本机任一接口地址/
 * 私网、链路本地、CGNAT(100.64/10)、Fake-IP(198.18/15)、IPv6 ULA(fc00::/7) 都认
 * （配对最终连 127.0.0.1，误认邻居设备也只会配对失败，不会连错机器）。纯函数，可单测。
 */
internal fun isAcceptablePairingHost(host: InetAddress?, localAddresses: () -> List<InetAddress>): Boolean {
    if (host == null) return false
    if (isPrivateOrTunnelHost(host)) return true
    return localAddresses().any { it == host }
}

private fun isPrivateOrTunnelHost(host: InetAddress): Boolean {
    if (host.isLoopbackAddress || host.isSiteLocalAddress || host.isLinkLocalAddress) return true
    val bytes = host.address
    return when (bytes.size) {
        4 -> {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // CGNAT 100.64.0.0/10
            (b0 == 100 && (b1 and 0xC0) == 64) ||
                // Fake-IP / RFC 2544 198.18.0.0/15
                (b0 == 198 && (b1 and 0xFE) == 18)
        }
        16 -> {
            val b0 = bytes[0].toInt() and 0xFF
            // IPv6 ULA fc00::/7
            (b0 and 0xFE) == 0xFC
        }
        else -> false
    }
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
 * 启动失败或连续解析失败把 errorCode 往上抛由调用方退避重启；
 * [findPorts] 一次性 API 保留给既有调用方，但同样不再吞错误。
 */
class NsdAdbServiceFinder(context: Context) : AdbServiceFinder {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(NsdManager::class.java)
    private val resolveMutex = Mutex()
    private val directExecutor = Executor { runnable -> runnable.run() }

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
     * 启动失败或连续解析失败回调 [onError]。返回的句柄 close 时停发现。
     */
    fun watchPorts(
        serviceType: String,
        onPorts: (List<Int>) -> Unit,
        onError: (Int) -> Unit
    ): AutoCloseable {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val coordinator = NsdWatchCoordinator<NsdServiceInfo>(
            scope = scope,
            serviceNameOf = { it.serviceName },
            onPorts = onPorts,
            onError = onError,
            resolveOnce = ::resolve,
            resolveMutex = resolveMutex,
        )
        val usingWifiNetwork = AtomicBoolean(false)
        val closed = AtomicBoolean(false)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                coordinator.onServiceFound(info)
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                coordinator.onServiceLost(info.serviceName)
            }
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (usingWifiNetwork.compareAndSet(true, false) && !closed.get()) {
                    val fallbackStarted = runCatching {
                        nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, this)
                    }.isSuccess
                    if (fallbackStarted) return
                }
                coordinator.reportError(errorCode)
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        acquireMulticast()
        runCatching {
            startDiscovery(serviceType, listener, usingWifiNetwork, forceGlobalFallback = false)
        }.onFailure {
            coordinator.reportError(NsdManager.FAILURE_INTERNAL_ERROR)
        }
        return AutoCloseable {
            closed.set(true)
            coordinator.close()
            runCatching { nsd.stopServiceDiscovery(listener) }
            releaseMulticast()
            scope.cancel()
        }
    }

    override suspend fun findPorts(serviceType: String, timeoutMs: Long): List<Int> =
        findEndpoints(serviceType, timeoutMs).map { it.port }

    /**
     * 发现本机 adbd 公布的服务端点（保留解析出的本机 host 地址供多接口建连）。
     * - [forceGlobalFallback] 为 true 时跳过单网口 Wi-Fi 绑定，走全局 NSD 发现（绕过部分 VPN/多接口静默丢包）。
     * - 启动失败抛 [NsdDiscoveryException]，不吞错误。
     */
    suspend fun findEndpoints(
        serviceType: String,
        timeoutMs: Long,
        forceGlobalFallback: Boolean = false,
    ): List<AdbServiceEndpoint> {
        val services = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        var startError: Int? = null
        val usingWifiNetwork = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { services.trySend(info) }
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (usingWifiNetwork.compareAndSet(true, false) && !finished.get()) {
                    val fallbackStarted = runCatching {
                        nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, this)
                    }.isSuccess
                    if (fallbackStarted) return
                }
                startError = errorCode
                services.close()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        acquireMulticast()
        runCatching {
            startDiscovery(serviceType, listener, usingWifiNetwork, forceGlobalFallback)
        }.onFailure {
            startError = NsdManager.FAILURE_INTERNAL_ERROR
            services.close()
        }
        val localAddrs = localInterfaceAddresses()
        val endpointsByPort = LinkedHashMap<Int, Pair<LinkedHashSet<InetAddress>, Boolean>>()
        try {
            withTimeoutOrNull(timeoutMs) {
                var settleUntil = Long.MAX_VALUE
                while (System.currentTimeMillis() < settleUntil) {
                    val remaining = (settleUntil - System.currentTimeMillis()).coerceAtMost(timeoutMs)
                    if (remaining <= 0L) break
                    val info = withTimeoutOrNull(remaining) {
                        services.receiveCatching().getOrNull()
                    } ?: break
                    val outcome = resolveWithRetries(
                        attempts = FIND_RESOLVE_ATTEMPTS,
                        retryDelayMs = FIND_RESOLVE_RETRY_MS,
                    ) {
                        resolveMutex.withLock { resolve(info) }
                    }
                    if (outcome is ResolveOutcome.Resolved) {
                        val confirmed = outcome.hosts.any { host ->
                            host.isLoopbackAddress || localAddrs.any { local -> local.address.contentEquals(host.address) }
                        }
                        val existing = endpointsByPort[outcome.port]
                        if (existing == null) {
                            endpointsByPort[outcome.port] = LinkedHashSet(outcome.hosts) to confirmed
                        } else {
                            existing.first.addAll(outcome.hosts)
                            if (confirmed && !existing.second) {
                                endpointsByPort[outcome.port] = existing.first to true
                            }
                        }
                        val window = if (confirmed) SETTLE_MS else UNCONFIRMED_SETTLE_MS
                        val nextSettle = System.currentTimeMillis() + window
                        if (settleUntil == Long.MAX_VALUE || confirmed) {
                            settleUntil = minOf(settleUntil, nextSettle)
                        }
                    }
                }
            }
        } finally {
            finished.set(true)
            runCatching { nsd.stopServiceDiscovery(listener) }
            releaseMulticast()
        }
        // 错误不吞：启动失败与「没发现」必须分得清，调用方才能退避。
        startError?.let { throw NsdDiscoveryException(it) }
        val all = endpointsByPort.entries.map { (port, pair) ->
            AdbServiceEndpoint(
                port = port,
                hosts = pair.first.toList(),
                hasConfirmedLocalInterface = pair.second,
            )
        }
        // 已确认命中本机网卡的端点优先，新发现的在同组内排前（覆盖旧的 mDNS 残留端口）。
        val confirmed = all.filter { it.hasConfirmedLocalInterface }.reversed()
        val unconfirmed = all.filterNot { it.hasConfirmedLocalInterface }.reversed()
        return confirmed + unconfirmed
    }

    /**
     * API 33+ 优先把发现绑定到非 VPN 的物理 Wi-Fi Network（绕过 tun0 对 mDNS 的干扰）；
     * 无 Wi-Fi Network、低版本、显式要求全局兜底或绑定失败时回退全局 discoverServices。
     */
    private fun startDiscovery(
        serviceType: String,
        listener: NsdManager.DiscoveryListener,
        usingWifiNetwork: AtomicBoolean,
        forceGlobalFallback: Boolean,
    ) {
        if (!forceGlobalFallback && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val wifiNetwork = findWifiNetwork()
            if (wifiNetwork != null) {
                usingWifiNetwork.set(true)
                val boundStarted = runCatching {
                    nsd.discoverServices(
                        serviceType,
                        NsdManager.PROTOCOL_DNS_SD,
                        wifiNetwork,
                        directExecutor,
                        listener
                    )
                }.isSuccess
                if (boundStarted) return
                usingWifiNetwork.set(false)
            }
        }
        usingWifiNetwork.set(false)
        nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    private fun findWifiNetwork(): Network? {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return null
        val active = cm.activeNetwork
        val candidates = buildList {
            if (active != null) add(active)
            @Suppress("DEPRECATION")
            runCatching { cm.allNetworks }.getOrNull()?.forEach { network ->
                if (network != active) add(network)
            }
        }
        return candidates.firstOrNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
    }

    private suspend fun resolve(info: NsdServiceInfo): ResolveOutcome =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            resolveWithServiceInfoCallback(info)
        } else {
            resolveLegacy(info)
        }

    /**
     * API 34+ 使用 registerServiceInfoCallback：超时或协程取消时通过 unregisterServiceInfoCallback
     * 精确取消底层请求，直接读取 hostAddresses，不再撞 legacy resolveService 的 ALREADY_ACTIVE。
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private suspend fun resolveWithServiceInfoCallback(info: NsdServiceInfo): ResolveOutcome {
        val done = Channel<ResolveOutcome>(1)
        val registered = AtomicBoolean(false)
        val sawNonLocalHost = AtomicBoolean(false)
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                registered.set(false)
                done.trySend(ResolveOutcome.Failed(errorCode))
            }

            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                val port = serviceInfo.port
                val hosts = serviceInfo.hostAddresses
                val accepted = hosts.filter(::isLocal)
                if (port in 1..65535 && accepted.isNotEmpty()) {
                    done.trySend(ResolveOutcome.Resolved(port, accepted))
                } else if (hosts.isNotEmpty()) {
                    sawNonLocalHost.set(true)
                }
            }

            override fun onServiceLost() {
                done.trySend(ResolveOutcome.Failed())
            }

            override fun onServiceInfoCallbackUnregistered() {
                registered.set(false)
                done.trySend(ResolveOutcome.Failed())
            }
        }
        registered.set(true)
        val registerAttempt = runCatching {
            nsd.registerServiceInfoCallback(info, directExecutor, callback)
        }
        if (registerAttempt.isFailure) {
            registered.set(false)
            return ResolveOutcome.Failed()
        }
        return try {
            withTimeoutOrNull(RESOLVE_MS) { done.receive() }
                ?: if (sawNonLocalHost.get()) ResolveOutcome.RejectedNonLocal else ResolveOutcome.Failed()
        } finally {
            if (registered.compareAndSet(true, false)) {
                runCatching { nsd.unregisterServiceInfoCallback(callback) }
            }
        }
    }

    /**
     * API < 34 回退：系统只允许一个进行中解析（调用方用 resolveMutex 串行化）；
     * 超时后多等一会儿让回调落定，避免下一条解析撞 FAILURE_ALREADY_ACTIVE。
     */
    private suspend fun resolveLegacy(info: NsdServiceInfo): ResolveOutcome {
        val done = Channel<ResolveOutcome>(1)
        @Suppress("DEPRECATION")
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                done.trySend(ResolveOutcome.Failed(errorCode))
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                val host = info.host
                @Suppress("DEPRECATION")
                val port = info.port
                val outcome = when {
                    port !in 1..65535 -> ResolveOutcome.Failed()
                    isLocal(host) -> ResolveOutcome.Resolved(port, listOfNotNull(host))
                    host != null -> ResolveOutcome.RejectedNonLocal
                    else -> ResolveOutcome.Failed()
                }
                done.trySend(outcome)
            }
        })
        return withTimeoutOrNull(RESOLVE_MS) { done.receive() }
            ?: withTimeoutOrNull(RESOLVE_SETTLE_MS) { done.receive() }
            ?: ResolveOutcome.Failed()
    }

    private fun localInterfaceAddresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .flatMap { nic -> nic.inetAddresses.asSequence() }.toList()
    }.getOrDefault(emptyList())

    private fun isLocal(host: InetAddress?): Boolean = isAcceptablePairingHost(host, ::localInterfaceAddresses)

    internal companion object {
        const val DEFAULT_RESOLVE_ATTEMPTS = 4
        const val DEFAULT_RESOLVE_RETRY_MS = 800L
        const val FIND_RESOLVE_ATTEMPTS = 2
        const val FIND_RESOLVE_RETRY_MS = 250L
        const val SETTLE_MS = 600L
        const val UNCONFIRMED_SETTLE_MS = 1_200L
        const val RESOLVE_MS = 1_500L
        const val RESOLVE_SETTLE_MS = 2_000L
    }
}
