package app.nestro.phone

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import app.nestro.NestroApplication
import app.nestro.phone.virtualdisplay.mika.adb.nsdDiscoveryBackoffMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

/**
 * 第 10 轮：配对看门前台服务（2026-12-07 真机回归第 9 轮，命门）。
 *
 * 病根：第 9 轮把「发现配对端口 + 发输码通知」写在手机控制页 UI 层；配对端口只在
 * 用户身处系统设置、配对弹窗开着时才广播，那时应用已退后台，UI 循环停跑，通知
 * 永远发不出来。Shizuku 原设计是两段服务，第 9 轮只搬了收到码的后半段
 * （AdbPairingService），漏了发现 + 发通知的前半段——本服务补上这一段。
 *
 * 启动时机：用户在应用内点「打开配对页」那一刻（应用还在前台，合规启动）。
 * 服务在后台持续 mDNS 发现 _adb-tls-pairing，一发现端口立刻由服务发输码通知；
 * 配对完成、约 5 分钟超时或用户取消后自停。守约 5 分钟超过 shortService 的
 * 3 分钟上限，故用 specialUse；AdbPairingService 保持 shortService 不动。
 */
class AdbPairingWatchdogService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watchJob: Job? = null
    private var paired = false
    private var foregroundBusyState: Boolean? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        // 第十一轮修复（CI #2180 崩溃）：startForegroundService 的 5 秒义务从启动那刻起算，
        // onCreate 里立刻挂前台，不等 onStartCommand 排到——主线程忙时 onStartCommand
        // 迟到或紧接着 stopService，都会撞 RemoteServiceException 把进程崩掉。
        enterForeground()
    }

    override fun onDestroy() {
        isRunning = false
        foregroundBusyState = null
        AdbPairingState.discoveredPort = null
        if (!AdbPairingState.isPaired(this)) AdbPairingNotification.cancelCodeEntry(this)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // onCreate 已挂前台，这里再确认一次「正在等配对页」常驻通知。
        enterForeground()
        // 重复 start 只更新状态，不另开第二遍发现循环。
        if (watchJob?.isActive != true) {
            watchJob = serviceScope.launch { watchLoop() }
        }
        return START_NOT_STICKY
    }

    /**
     * 第十一轮配对修复：长驻单次 NSD 发现守满整个窗口，不再每约 4 秒重启
     * （旧节奏撞 FAILURE_MAX_LIMIT 且错误被吞，输码通知永远发不出来）。
     * 发现启动失败：等待通知透一句「发现服务忙，正在重试」，指数退避后再启。
     * 成功判定分层：AdbPairingState.paired（已配对）或 helperConnected（助手已连）任一成立即停。
     */
    private suspend fun watchLoop() {
        val controller = (applicationContext as NestroApplication).mikaVirtualDisplayController
        val deadline = System.currentTimeMillis() + WATCH_TIMEOUT_MS
        val portTracker = WatchPortTracker()
        var backoffAttempt = 0
        AdbPairingState.ensureLoaded(this)
        val initialPairingSeq = AdbPairingState.pairingSeq
        val wasAlreadyPaired = AdbPairingState.paired

        fun pairingDone(): Boolean =
            AdbPairingState.pairingSeq != initialPairingSeq ||
                (!wasAlreadyPaired && AdbPairingState.paired) ||
                controller.helperConnected

        while (serviceScope.isActive && System.currentTimeMillis() < deadline && !pairingDone()) {
            val events = Channel<WatchEvent>(Channel.UNLIMITED)
            val discovery = runCatching {
                testDiscoveryStarter?.invoke(
                    { ports -> events.trySend(WatchEvent.Ports(ports)) },
                    { errorCode -> events.trySend(WatchEvent.Error(errorCode)) }
                ) ?: controller.watchPairingPorts(
                    onPorts = { ports -> events.trySend(WatchEvent.Ports(ports)) },
                    onError = { errorCode -> events.trySend(WatchEvent.Error(errorCode)) }
                )
            }.getOrElse { _ ->
                events.trySend(WatchEvent.Error(-1))
                null
            }
            var discoveryFailed = false
            try {
                while (serviceScope.isActive && System.currentTimeMillis() < deadline && !pairingDone()) {
                    val event = withTimeoutOrNull(POLL_INTERVAL_MS) {
                        events.receiveCatching().getOrNull()
                    } ?: continue
                    when (event) {
                        is WatchEvent.Ports -> {
                            // 配对刚成功时迟到的发现事件不许把 4101 输码通知复活：
                            // AdbPairingService 已撤通知并停看门，这里再发会留僵尸通知（CI #2214）。
                            if (pairingDone()) break
                            backoffAttempt = 0
                            val update = portTracker.onPorts(event.ports)
                            // 第12轮：发现结果发布给页面读，页面不再自己跑 NSD 抢名额。
                            AdbPairingState.discoveredPort = update.discoveredPort
                            for (port in update.portsToNotify) {
                                // 输码通知只由服务发（应用退后台也发得出来），新端口到达即覆盖重发。
                                if (!AdbPairingNotification.postCodeEntryNotification(this, port)) {
                                    portTracker.clearPostedOnFailure(port)
                                }
                            }
                        }
                        is WatchEvent.Error -> {
                            discoveryFailed = true
                            break
                        }
                    }
                }
            } finally {
                discovery?.close()
            }
            if (discoveryFailed && !pairingDone() && System.currentTimeMillis() < deadline) {
                // 错误不吞、不空转：通知透一句，退避后再启发现。
                enterForeground(discoveryBusy = true)
                delay(nsdDiscoveryBackoffMs(backoffAttempt))
                backoffAttempt++
                enterForeground(discoveryBusy = false)
            }
        }
        paired = pairingDone()
        // 未配对成功就撤掉输码通知，不留僵尸通知；配对成功由 AdbPairingService 撤。
        if (!paired) AdbPairingNotification.cancelCodeEntry(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        // 已摘前台：清幂等标记，实例被复用再 start 时必须重新 startForeground，
        // 不许被同状态守卫跳过（新一份 FGS 义务无人满足会崩进程）。
        foregroundBusyState = null
        stopSelf()
    }

    private fun enterForeground(discoveryBusy: Boolean = false) {
        // 同状态不重复挂：通知已改成会弹横幅/响铃，onCreate+onStartCommand 连挂两次会连弹两遍。
        if (foregroundBusyState == discoveryBusy) return
        foregroundBusyState = discoveryBusy
        val searching = AdbPairingNotification.buildSearchingNotification(this, discoveryBusy)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                AdbPairingNotification.NOTIFICATION_ID_SEARCHING, searching,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(AdbPairingNotification.NOTIFICATION_ID_SEARCHING, searching)
        }
    }

    private sealed interface WatchEvent {
        data class Ports(val ports: List<Int>) : WatchEvent
        data class Error(val errorCode: Int) : WatchEvent
    }

    internal class WatchPortTracker {
        private val seenPorts = LinkedHashSet<Int>()
        private var postedPort: Int? = null

        data class Update(
            val discoveredPort: Int?,
            val portsToNotify: List<Int>,
        )

        fun onPorts(rawPorts: List<Int>): Update {
            val validPorts = rawPorts.filter { it in 1..65535 }.distinct()
            if (validPorts.isEmpty()) {
                seenPorts.clear()
                postedPort = null
                return Update(discoveredPort = null, portsToNotify = emptyList())
            }
            seenPorts.retainAll(validPorts.toSet())
            val newPorts = validPorts.filter { it !in seenPorts }
            seenPorts.addAll(newPorts)
            val nextPort = when {
                newPorts.isNotEmpty() -> newPorts.last()
                postedPort != null && postedPort in validPorts -> postedPort!!
                else -> validPorts.last()
            }
            val toNotify = when {
                newPorts.isNotEmpty() -> newPorts
                nextPort != postedPort -> listOf(nextPort)
                else -> emptyList()
            }
            if (toNotify.isNotEmpty()) {
                postedPort = toNotify.last()
            }
            return Update(discoveredPort = nextPort, portsToNotify = toNotify)
        }

        fun clearPostedOnFailure(port: Int) {
            if (postedPort == port) postedPort = null
            seenPorts.remove(port)
        }
    }

    companion object {
        private const val WATCH_TIMEOUT_MS = 5 * 60 * 1_000L
        private const val POLL_INTERVAL_MS = 1_000L

        @Volatile
        var isRunning: Boolean = false
            private set

        /**
         * 测试钩子：非 null 时用它代替真实长驻发现。入参是 (onPorts, onError)，
         * 返回句柄；测试可断言发现只启动一次、端口变化覆盖通知、错误退避不空转。
         */
        @Volatile
        var testDiscoveryStarter: (((List<Int>) -> Unit, (Int) -> Unit) -> AutoCloseable)? = null

        /**
         * 在应用前台时启动看门服务。Android 12+ 后台启动前台服务会抛
         * ForegroundServiceStartNotAllowedException，按 Shizuku 做法 fallback
         * 到普通 startService，绝不崩溃。
         *
         * [promptCodeEntry] 为 true（点「打开配对页」）时，立刻主动发/更新 4101 高优输码通知，
         * 即使看门服务已在运行也不被 enterForeground 幂等跳过吞掉。
         */
        fun start(context: Context, promptCodeEntry: Boolean = false) {
            val app = context.applicationContext
            if (promptCodeEntry) {
                AdbPairingNotification.postCodeEntryNotification(
                    app,
                    AdbPairingState.discoveredPort ?: -1
                )
            }
            val intent = Intent(app, AdbPairingWatchdogService::class.java)
            // 已在运行=已在前台：普通 startService 续命即可，不再新建一份
            // startForegroundService 义务——紧接着 stop 时那份义务无人满足会崩进程（#2180）。
            if (isRunning) {
                runCatching { app.startService(intent) }
                return
            }
            runCatching { ContextCompat.startForegroundService(app, intent) }
                .onFailure { failure ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        failure is ForegroundServiceStartNotAllowedException
                    ) {
                        runCatching { app.startService(intent) }
                    }
                }
        }

        fun stop(context: Context) {
            runCatching {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, AdbPairingWatchdogService::class.java)
                )
            }
        }
    }
}
