package app.nestro.phone

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import app.nestro.MainActivity
import app.nestro.NestroApplication
import app.nestro.phone.virtualdisplay.mika.adb.AdbPairingException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 第 9 轮：配对码输码不离开系统配对页（2026-12-06 真机回归第 8 轮问题 1，命门）。
 *
 * 真实约束：系统无线调试的配对码只在设置里的配对弹窗停留前台时有效，用户一切走、
 * 弹窗一关，码立即作废。第八轮「切回应用输码」在真机上永远配不上。
 *
 * 机制来源（动手前已调研，见进度日志）：Mika 官方设置指南的主路径与 Shizuku
 * 的 AdbPairingService 是同一套做法——前台短时服务 + 通知栏 RemoteInput 输码：
 * 配对端口由 mDNS 自动发现（用户不输端口），配对码只放内存、用完即弃；用户拉下
 * 通知栏输码，设置配对弹窗一直在前台（拉通知栏只暂停设置 Activity，不销毁弹窗），
 * 配对在后台服务里完成，全程不用切回应用。通知被关时向导降级为分屏手动输入。
 *
 * 本文件只负责「码在哪输、输完谁去配」；底层配对协议（TLS + SPAKE2）与端口发现
 * 沿用 MikaAdbManager / AdbPairing，不动。
 */
/** 第十一轮配对修复：配对完成共享状态位——pair() 成功即「已配对」，与「助手已连」分开。 */
object AdbPairingState {
    @Volatile
    var paired: Boolean = false

    /**
     * 第12轮：看门服务发现到的配对端口（页面只读它，不再自己跑 NSD 与看门抢名额）。
     * null = 还没发现配对页；服务停/配对完成时清掉。
     */
    @Volatile
    var discoveredPort: Int? = null
}

object AdbPairingNotification {
    // 第12轮：换新渠道 id——旧渠道建过后重要性改不动（用户/系统调低过就永远不弹横幅），
    // 新渠道以 IMPORTANCE_HIGH 重建，保证输码通知能弹出来。
    const val CHANNEL_ID = "adb_pairing_v2"
    const val ACTION_SUBMIT_CODE = "app.nestro.action.SUBMIT_PAIRING_CODE"
    const val EXTRA_PORT = "pairing_port"
    const val REMOTE_INPUT_KEY = "pairing_code"

    const val NOTIFICATION_ID_SEARCHING = 4100
    const val NOTIFICATION_ID_ENTRY = 4101
    const val NOTIFICATION_ID_PROGRESS = 4102
    const val NOTIFICATION_ID_RESULT = 4103

    /** 通知权限是否已给（Android 13 以下安装即有）。没给就发不出配对通知，页面改走开权限引导。 */
    fun notificationsEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(
            context.applicationContext,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** 六位纯数字才算有效码；带空格、不足 6 位、含字母的一律作废（不发配对请求）。 */
    fun normalizePairingCode(raw: CharSequence?): String? {
        val digits = raw?.toString()?.filter(Char::isDigit).orEmpty()
        return digits.takeIf { it.length == 6 }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null && existing.importance >= NotificationManager.IMPORTANCE_HIGH) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "配对通知", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "无线调试配对时，在通知栏里输入六位配对码"
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context.applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context.applicationContext, NOTIFICATION_ID_ENTRY, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * 输码动作（RemoteInput）：端口已知就抄进 PendingIntent，未知传 -1——
     * AdbPairingService 收到码后会自己再发现端口（pairWithCandidates）。
     */
    internal fun codeEntryAction(context: Context, pairingPort: Int): NotificationCompat.Action {
        val app = context.applicationContext
        val serviceIntent = Intent(app, AdbPairingService::class.java)
            .setAction(ACTION_SUBMIT_CODE)
            .putExtra(EXTRA_PORT, pairingPort)
        val submitPending = PendingIntent.getForegroundService(
            app, NOTIFICATION_ID_ENTRY, serviceIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val remoteInput = RemoteInput.Builder(REMOTE_INPUT_KEY)
            .setLabel("六位配对码")
            .build()
        return NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send, "输入六位配对码", submitPending
        ).addRemoteInput(remoteInput).build()
    }

    /**
     * 配对输码通知：带 RemoteInput 的常驻通知。端口抄进 PendingIntent——服务被杀时
     * 用户正在输码也不丢（Shizuku 同款做法）；服务收到码后若该端口已失效，会再发现一次。
     */
    fun buildCodeEntryNotification(context: Context, pairingPort: Int): Notification {
        val app = context.applicationContext
        ensureChannel(app)
        val submitAction = codeEntryAction(app, pairingPort)
        return NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("在通知里输配对码")
            .setContentText("配对页保持开着，下拉通知栏，在这条通知里输入六位码")
            .setStyle(NotificationCompat.BigTextStyle().bigText("配对页保持开着别关，下拉通知栏，在这条通知里输入上面显示的六位码，不用切回 Nestro，配对在后台自己完成。"))
            .setContentIntent(openAppPendingIntent(app))
            .addAction(submitAction)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setOngoing(true)
            .setAutoCancel(false)
            // 第12轮：不许 onlyAlertOnce——端口更新重发时也要重新弹横幅，
            // Samsung One UI 上静默更新等于没弹。
            .setOnlyAlertOnce(false)
            .build()
    }

    /** 发（或更新）配对输码通知；通知没权限时返回 false，页面改走开权限引导。 */
    fun postCodeEntryNotification(context: Context, pairingPort: Int): Boolean {
        // POST_NOTIFICATIONS 是 Android 13+ 的运行时权限；lint 只认同方法内的显式检查，
        // 跨方法的 notificationsEnabled() 守卫它看不到，故这里 inline 再查一次
        //（CalendarReminderScheduler 同款写法）。
        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context.applicationContext, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        if (!canNotify) return false
        NotificationManagerCompat.from(context.applicationContext)
            .notify(NOTIFICATION_ID_ENTRY, buildCodeEntryNotification(context, pairingPort))
        return true
    }

    fun cancelCodeEntry(context: Context) {
        NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID_ENTRY)
    }

    /** 配对结果通知：成功/失败都说人话，不含错误码。 */
    fun postResultNotification(context: Context, success: Boolean, message: String) {
        // 同 postCodeEntryNotification：notify() 前同方法内显式查权限，lint 才认。
        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context.applicationContext, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        if (!canNotify) return
        val app = context.applicationContext
        ensureChannel(app)
        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle(if (success) "已配对" else "配对没成功")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openAppPendingIntent(app))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(app).notify(NOTIFICATION_ID_RESULT, notification)
    }

    /**
     * 第 10 轮：看门服务的前台通知——点「打开配对页」时先挂上，告诉用户去开配对页；
     * 发现端口后服务再发带 RemoteInput 的输码通知（NOTIFICATION_ID_ENTRY）。
     */
    fun buildSearchingNotification(context: Context, discoveryBusy: Boolean = false): Notification {
        val app = context.applicationContext
        ensureChannel(app)
        return NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("正在等配对页…")
            .setContentText(
                if (discoveryBusy) "发现服务忙，正在重试；配对页保持开着别关"
                else "去无线调试点「使用配对码配对设备」，保持那个页面开着，输码通知马上就来"
            )
            .setStyle(NotificationCompat.BigTextStyle().bigText("去无线调试点「使用配对码配对设备」，保持那个页面开着别关；找到配对页后这里会发一条能输码的通知，下拉通知栏输六位码就行，不用切回 Nestro。"))
            .setContentIntent(openAppPendingIntent(app))
            // 第12轮命门：等待通知从点「打开配对页」那刻就带输码入口且高优先级弹横幅——
            // 不等 NSD 发现成功才有处输码。发现慢/失败时用户下拉通知栏照样能输，
            // 服务收到码后自己再发现端口。发现成功后另发一条输码通知重新提醒。
            .addAction(codeEntryAction(app, -1))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .build()
    }

    internal fun buildProgressNotification(context: Context): Notification {
        val app = context.applicationContext
        ensureChannel(app)
        return NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("正在配对…")
            .setContentText("配对码已收到，正在连接")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }
}

/**
 * 收到通知栏配对码后在后台完成配对的短时前台服务（Shizuku AdbPairingService 同款形态）。
 * 服务只在「码已收到」后才启动，活一般不到一分钟：发现端口 → 配对 → 连助手 →
 * 建虚拟屏会话 → 激活 → 发本次任务授权 → 成功/失败通知 → 自停。
 * 等用户输码的漫长阶段不在服务里——输码通知是普通常驻通知，不占前台服务 3 分钟上限。
 */
class AdbPairingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != AdbPairingNotification.ACTION_SUBMIT_CODE) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val code = AdbPairingNotification.normalizePairingCode(
            RemoteInput.getResultsFromIntent(intent)?.getCharSequence(AdbPairingNotification.REMOTE_INPUT_KEY)
        )
        val hintedPort = intent.getIntExtra(AdbPairingNotification.EXTRA_PORT, -1)
            .takeIf { it in 1..65535 }
        val progress = AdbPairingNotification.buildProgressNotification(this)
        // FOREGROUND_SERVICE_TYPE_SHORT_SERVICE 是 API 34 才有的类型；29 只够三参
        // startForeground 本身，34 以下传这个类型位是错的，走两参旧版。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                AdbPairingNotification.NOTIFICATION_ID_PROGRESS, progress,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(AdbPairingNotification.NOTIFICATION_ID_PROGRESS, progress)
        }
        if (code == null) {
            AdbPairingNotification.postResultNotification(this, false, "没收到配对码，重新输一次六位数字。")
            stopSelf(startId)
            return START_NOT_STICKY
        }
        serviceScope.launch {
            val outcome = runCatching { pairWithCandidates(hintedPort, code) }
            stopForeground(STOP_FOREGROUND_REMOVE)
            if (outcome.isSuccess) {
                AdbPairingNotification.cancelCodeEntry(this@AdbPairingService)
                val message = if (outcome.getOrThrow() == PairingOutcome.PAIRED_ONLY) {
                    "已配对，助手没连上：回 Nestro 里点连接就行，不用再输码。"
                } else {
                    "已配对，助手已连，可以直接派活。"
                }
                AdbPairingNotification.postResultNotification(this@AdbPairingService, true, message)
            } else {
                AdbPairingNotification.postResultNotification(
                    this@AdbPairingService, false, humanizePairingFailure(outcome.exceptionOrNull())
                )
            }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private enum class PairingOutcome { PAIRED_AND_CONNECTED, PAIRED_ONLY }

    /**
     * 第十一轮配对修复：先用通知里抄的端口直接配（零额外发现，不与看门长驻发现并发）；
     * 只有该端口连不上才再发现一次挨个试。码错（WRONG_CODE）不再试别的端口。
     * pair() 成功即「已配对」：撤输码通知、置共享状态让看门服务停；之后连助手/建会话
     * 失败单独报「已配对，助手没连上」，不再让用户重输已作废的码。
     */
    private suspend fun pairWithCandidates(hintedPort: Int?, code: String): PairingOutcome {
        val app = applicationContext as NestroApplication
        val controller = app.mikaVirtualDisplayController
        var lastFailure: Throwable? = null

        suspend fun tryPort(port: Int): PairingOutcome? {
            try {
                controller.pair(port, code)
            } catch (t: Throwable) {
                lastFailure = t
                return null
            }
            // 已配对：从这里起失败都不再是「配对失败」。
            AdbPairingState.paired = true
            AdbPairingNotification.cancelCodeEntry(this@AdbPairingService)
            return try {
                controller.connectHelper()
                controller.createSession(width = 540, height = 960, densityDpi = 420)
                controller.activatePhoneAgent()
                val prefs = applicationContext.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
                if (!PhoneAgentGrantStore.hasValidGrant(prefs)) PhoneAgentGrantStore.grantSession(prefs)
                PairingOutcome.PAIRED_AND_CONNECTED
            } catch (t: Throwable) {
                PairingOutcome.PAIRED_ONLY
            }
        }

        if (hintedPort != null) {
            tryPort(hintedPort)?.let { return it }
            if ((lastFailure as? AdbPairingException)?.reason == AdbPairingException.Reason.WRONG_CODE) {
                throw lastFailure!!
            }
        }
        val discovered = runCatching { controller.findPairingPorts(3_000L) }.getOrDefault(emptyList())
        val candidates = discovered.filter { it != hintedPort }
        if (hintedPort == null && candidates.isEmpty()) throw AdbPairingException(
            AdbPairingException.Reason.CONNECT_FAILED, "no pairing port discovered"
        )
        for (port in candidates) {
            tryPort(port)?.let { return it }
            if ((lastFailure as? AdbPairingException)?.reason == AdbPairingException.Reason.WRONG_CODE) break
        }
        throw lastFailure ?: AdbPairingException(
            AdbPairingException.Reason.CONNECT_FAILED, "pairing failed without a reported cause"
        )
    }

    /** 配对失败只说人话：码不对、配对页关了、没连上三种，不甩原始错误码。 */
    internal fun humanizePairingFailure(t: Throwable?): String = when ((t as? AdbPairingException)?.reason) {
        AdbPairingException.Reason.WRONG_CODE ->
            "配对码不对或已过期：回无线调试重新点「使用配对码配对设备」，用新码再输一次。"
        AdbPairingException.Reason.CONNECT_FAILED, AdbPairingException.Reason.TLS_FAILED ->
            "没连上：配对页是不是还开着，码有没有输错。回无线调试看一眼，重新输一次。"
        AdbPairingException.Reason.NOT_LOCAL ->
            "配对只能连这台手机自己，换了网络就连不上：确认连着 Wi-Fi 再试一次。"
        AdbPairingException.Reason.PROTOCOL, null ->
            "配对没成功，再试一次；不行就回配对页看一眼码有没有换。"
    }
}
