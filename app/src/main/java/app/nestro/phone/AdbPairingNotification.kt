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
import app.nestro.phone.virtualdisplay.mika.ConnectFailure
import app.nestro.phone.virtualdisplay.mika.ConnectFailureException
import app.nestro.phone.virtualdisplay.mika.ConnectFailureReason
import app.nestro.phone.virtualdisplay.mika.ConnectOutcome
import app.nestro.phone.virtualdisplay.mika.ConnectStage
import app.nestro.phone.virtualdisplay.mika.MikaVirtualDisplayController
import app.nestro.phone.virtualdisplay.mika.adb.AdbConnectionException
import app.nestro.phone.virtualdisplay.mika.adb.AdbKeyUnreadableException
import app.nestro.phone.virtualdisplay.mika.adb.AdbPairingException
import app.nestro.phone.virtualdisplay.mika.adb.NsdDiscoveryException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
/** 配对与连接链路的单一实时状态快照（UI、看门服务与持久化共用）。 */
data class AdbPairingSnapshot(
    val paired: Boolean = false,
    val discoveredPort: Int? = null,
    val inProgress: Boolean = false,
    val stageMessage: String = "",
    val lastError: String? = null,
    val failedStage: String? = null,
    val failureReason: String? = null,
    val attempt: Int = 0,
    val maxAttempts: Int = 0,
    val lastPairedAtMillis: Long = 0L,
)

internal class StepTimeoutException(val stage: String) :
    RuntimeException("step '$stage' timed out")

/**
 * 第十一轮/第十三轮配对修复：配对完成共享状态与持久化源——
 * `pair()` 成功即立刻持久化「已配对」（哪怕随后连接助手/建屏失败也保留，重启不丢）；
 * 主界面横幅、设置页、手机控制页统一读这个状态源。
 */
object AdbPairingState {
    private const val PREFS_NAME = "nestro_local"
    private const val KEY_PAIRED = "adb_pairing_paired"
    private const val KEY_PAIRED_PORT = "adb_pairing_last_port"
    private const val KEY_LAST_ERROR = "adb_pairing_last_error"
    private const val KEY_FAILED_STAGE = "adb_pairing_failed_stage"
    private const val KEY_FAILURE_REASON = "adb_pairing_failure_reason"
    private const val KEY_PAIRED_AT = "adb_pairing_paired_at"

    private val lock = Any()
    private val _snapshot = MutableStateFlow(AdbPairingSnapshot())
    val snapshot: StateFlow<AdbPairingSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var loadedFromPrefs = false

    @Volatile
    private var appContext: Context? = null

    private val _pairingSeq = AtomicLong(0L)
    val pairingSeq: Long get() = _pairingSeq.get()

    var paired: Boolean
        get() = _snapshot.value.paired
        set(value) {
            synchronized(lock) {
                if (value) _pairingSeq.incrementAndGet()
                _snapshot.value = _snapshot.value.copy(
                    paired = value,
                    lastError = if (value) _snapshot.value.lastError else null,
                    failedStage = if (value) _snapshot.value.failedStage else null,
                    failureReason = if (value) _snapshot.value.failureReason else null,
                )
                appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()?.apply {
                    putBoolean(KEY_PAIRED, value)
                    if (!value) {
                        remove(KEY_LAST_ERROR)
                        remove(KEY_FAILED_STAGE)
                        remove(KEY_FAILURE_REASON)
                        remove(KEY_PAIRED_AT)
                    }
                }?.commit()
            }
        }

    /**
     * 第12轮：看门服务发现到的配对端口（页面只读它，不再自己跑 NSD 与看门抢名额）。
     * null = 还没发现配对页；服务停/配对完成时清掉。
     */
    var discoveredPort: Int?
        get() = _snapshot.value.discoveredPort
        set(value) {
            synchronized(lock) {
                _snapshot.value = _snapshot.value.copy(discoveredPort = value)
            }
        }

    /** 进程重启后从 SharedPreferences 恢复已配对状态与上次连接失败原因（幂等）。 */
    fun ensureLoaded(context: Context): AdbPairingSnapshot {
        val app = context.applicationContext
        synchronized(lock) {
            appContext = app
            if (loadedFromPrefs) return _snapshot.value
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedPaired = prefs.getBoolean(KEY_PAIRED, false)
            val savedError = prefs.getString(KEY_LAST_ERROR, null)
            val savedStage = prefs.getString(KEY_FAILED_STAGE, null)
            val savedReason = prefs.getString(KEY_FAILURE_REASON, null)
            val savedAt = prefs.getLong(KEY_PAIRED_AT, 0L)
            loadedFromPrefs = true
            val current = _snapshot.value
            val merged = current.copy(
                paired = current.paired || savedPaired,
                lastError = current.lastError ?: savedError,
                failedStage = current.failedStage ?: savedStage,
                failureReason = current.failureReason ?: savedReason,
                lastPairedAtMillis = if (current.lastPairedAtMillis > 0L) current.lastPairedAtMillis else savedAt,
            )
            _snapshot.value = merged
            return merged
        }
    }

    fun isPaired(context: Context): Boolean = ensureLoaded(context).paired

    fun markInProgress(stageMessage: String, attempt: Int = 0, maxAttempts: Int = 0) {
        synchronized(lock) {
            _snapshot.value = _snapshot.value.copy(
                inProgress = true,
                stageMessage = stageMessage,
                attempt = attempt,
                maxAttempts = maxAttempts,
                lastError = null,
                failedStage = null,
                failureReason = null,
            )
        }
    }

    /** `pair()` 成功即立刻持久化「已配对」状态，防止后续连接失败或进程重启丢掉配对成果。 */
    fun markPaired(context: Context, port: Int? = null) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        synchronized(lock) {
            appContext = app
            loadedFromPrefs = true
            _pairingSeq.incrementAndGet()
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
                putBoolean(KEY_PAIRED, true)
                putLong(KEY_PAIRED_AT, now)
                remove(KEY_LAST_ERROR)
                remove(KEY_FAILED_STAGE)
                remove(KEY_FAILURE_REASON)
                if (port != null && port in 1..65535) putInt(KEY_PAIRED_PORT, port)
            }.commit()
            _snapshot.value = _snapshot.value.copy(
                paired = true,
                discoveredPort = null,
                attempt = 0,
                maxAttempts = 0,
                lastError = null,
                failedStage = null,
                failureReason = null,
                lastPairedAtMillis = now,
            )
        }
    }

    fun markConnected(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            appContext = app
            loadedFromPrefs = true
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_PAIRED, true)
                .remove(KEY_LAST_ERROR)
                .remove(KEY_FAILED_STAGE)
                .remove(KEY_FAILURE_REASON)
                .commit()
            _snapshot.value = _snapshot.value.copy(
                paired = true,
                discoveredPort = null,
                inProgress = false,
                stageMessage = "",
                attempt = 0,
                maxAttempts = 0,
                lastError = null,
                failedStage = null,
                failureReason = null,
            )
        }
    }

    /** 已配对但后续连接/建屏/激活失败：保留 `paired = true`，记录具体卡住的步骤和原因。 */
    fun markConnectionFailed(
        context: Context,
        stage: String,
        errorMessage: String,
        reason: String? = null,
    ) {
        val app = context.applicationContext
        synchronized(lock) {
            appContext = app
            loadedFromPrefs = true
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
                putBoolean(KEY_PAIRED, true)
                putString(KEY_LAST_ERROR, errorMessage)
                putString(KEY_FAILED_STAGE, stage)
                if (reason != null) putString(KEY_FAILURE_REASON, reason) else remove(KEY_FAILURE_REASON)
            }.commit()
            _snapshot.value = _snapshot.value.copy(
                paired = true,
                inProgress = false,
                stageMessage = "",
                attempt = 0,
                maxAttempts = 0,
                lastError = errorMessage,
                failedStage = stage,
                failureReason = reason,
            )
        }
    }

    /** 配对阶段本身失败：若此前未配对则保持未配对，写明失败步骤和原因。 */
    fun markPairingFailed(context: Context, stage: String, errorMessage: String) {
        val app = context.applicationContext
        synchronized(lock) {
            appContext = app
            loadedFromPrefs = true
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_LAST_ERROR, errorMessage)
                .putString(KEY_FAILED_STAGE, stage)
                .remove(KEY_FAILURE_REASON)
                .commit()
            _snapshot.value = _snapshot.value.copy(
                inProgress = false,
                stageMessage = "",
                attempt = 0,
                maxAttempts = 0,
                lastError = errorMessage,
                failedStage = stage,
                failureReason = null,
            )
        }
    }

    fun reset(context: Context? = null) {
        synchronized(lock) {
            if (context != null) {
                val app = context.applicationContext
                appContext = app
                app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .remove(KEY_PAIRED)
                    .remove(KEY_PAIRED_PORT)
                    .remove(KEY_LAST_ERROR)
                    .remove(KEY_FAILED_STAGE)
                    .remove(KEY_FAILURE_REASON)
                    .remove(KEY_PAIRED_AT)
                    .commit()
                loadedFromPrefs = true
            } else {
                loadedFromPrefs = false
            }
            _snapshot.value = AdbPairingSnapshot()
        }
    }

    internal fun reloadFromPrefsForTest(context: Context) {
        synchronized(lock) {
            loadedFromPrefs = false
            _snapshot.value = AdbPairingSnapshot()
        }
        ensureLoaded(context)
    }
}

object AdbPairingNotification {
    // 第12轮：换新渠道 id——旧渠道建过后重要性改不动（用户/系统调低过就永远不弹横幅），
    // 新渠道以 IMPORTANCE_HIGH 重建，保证输码通知能弹出来。
    const val CHANNEL_ID = "adb_pairing_v2"
    // 看门服务低调保活与配对中进度通知走独立 LOW 渠道，避免与 4101 高优输码通知同渠道双 Ongoing 堆叠。
    const val STATUS_CHANNEL_ID = "adb_pairing_status"
    const val ACTION_SUBMIT_CODE = "app.nestro.action.SUBMIT_PAIRING_CODE"
    const val EXTRA_PORT = "pairing_port"
    const val REMOTE_INPUT_KEY = "pairing_code"

    const val NOTIFICATION_ID_SEARCHING = 4100
    const val NOTIFICATION_ID_ENTRY = 4101
    const val NOTIFICATION_ID_PROGRESS = 4102
    const val NOTIFICATION_ID_RESULT = 4103

    const val STAGE_VALIDATE_CODE = "validate_code"
    const val STAGE_DISCOVER_PORT = "discover_port"
    const val STAGE_PAIR = "pair"
    const val STAGE_CONNECT_HELPER = "connect_helper"
    const val STAGE_CREATE_SESSION = "create_session"
    const val STAGE_ACTIVATE = "activate"

    /** 运行时通知权限是否已给（Android 13 以下安装即有）。 */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(
            context.applicationContext,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** 通知总开关、运行时权限与高优配对渠道是否都可用（渠道未被关闭）。 */
    fun notificationsEnabled(context: Context): Boolean {
        val app = context.applicationContext
        val hasPerm = hasNotificationPermission(app)
        val appEnabled = NotificationManagerCompat.from(app).areNotificationsEnabled()
        val channelImportance = if (Build.VERSION.SDK_INT >= 26) {
            (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .getNotificationChannel(CHANNEL_ID)?.importance
        } else {
            null
        }
        return isNotificationsAndChannelHealthy(
            sdkInt = Build.VERSION.SDK_INT,
            hasPostPermission = hasPerm,
            areNotificationsEnabled = appEnabled,
            channelImportance = channelImportance,
        )
    }

    /** 配对通知渠道是否已被用户/系统降级或关闭（importance < IMPORTANCE_HIGH）。 */
    fun isPairingChannelDegraded(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val manager = context.applicationContext
            .getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = manager.getNotificationChannel(CHANNEL_ID) ?: return false
        return isChannelDegraded(Build.VERSION.SDK_INT, channel.importance)
    }

    internal fun isNotificationsAndChannelHealthy(
        sdkInt: Int,
        hasPostPermission: Boolean,
        areNotificationsEnabled: Boolean,
        channelImportance: Int?,
    ): Boolean {
        if (sdkInt >= 33 && !hasPostPermission) return false
        if (!areNotificationsEnabled) return false
        if (sdkInt >= 26 && channelImportance == NotificationManager.IMPORTANCE_NONE) return false
        return true
    }

    internal fun isChannelDegraded(sdkInt: Int, channelImportance: Int?): Boolean =
        sdkInt >= 26 && channelImportance != null && channelImportance < NotificationManager.IMPORTANCE_HIGH

    /** 六位纯数字才算有效码；带空格、不足 6 位、含字母的一律作废（不发配对请求）。 */
    fun normalizePairingCode(raw: CharSequence?): String? {
        val digits = raw?.toString()?.filter(Char::isDigit).orEmpty()
        return digits.takeIf { it.length == 6 }
    }

    internal fun codeEntryPendingIntentFlags(sdkInt: Int = Build.VERSION.SDK_INT): Int {
        val mutableFlag = if (sdkInt >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
    }

    internal fun resolveInitialPairingPort(
        hintedPort: Int?,
        discoveredPort: Int? = AdbPairingState.discoveredPort,
    ): Int? = hintedPort?.takeIf { it in 1..65535 } ?: discoveredPort?.takeIf { it in 1..65535 }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "配对通知", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "无线调试配对时，在通知栏里输入六位配对码"
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    private fun ensureStatusChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(STATUS_CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(STATUS_CHANNEL_ID, "配对服务状态", NotificationManager.IMPORTANCE_LOW).apply {
                description = "等待无线调试配对页及后台配对进度提示"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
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
     * 4100/4101 用不同 requestCode 防 EXTRA_PORT 互相覆盖；targetSdk 35 下 RemoteInput
     * 必须配合显式 Intent + FLAG_MUTABLE 才能把用户输入写回 Intent。
     */
    internal fun codeEntryAction(
        context: Context,
        pairingPort: Int,
        requestCode: Int = NOTIFICATION_ID_ENTRY,
    ): NotificationCompat.Action {
        val app = context.applicationContext
        val serviceIntent = Intent(app, AdbPairingService::class.java)
            .setAction(ACTION_SUBMIT_CODE)
            .putExtra(EXTRA_PORT, pairingPort)
        val submitPending = PendingIntent.getForegroundService(
            app, requestCode, serviceIntent,
            codeEntryPendingIntentFlags()
        )
        val remoteInput = RemoteInput.Builder(REMOTE_INPUT_KEY)
            .setLabel("六位配对码")
            .build()
        return NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send, "输入六位配对码", submitPending
        ).addRemoteInput(remoteInput).build()
    }

    /**
     * 配对输码通知：唯一高优常驻（Ongoing）输码通知。端口抄进 PendingIntent——服务被杀时
     * 用户正在输码也不丢（Shizuku 同款做法）；未知端口时先传 -1，服务收到码后优先读
     * AdbPairingState.discoveredPort 或再发现一次。
     */
    fun buildCodeEntryNotification(context: Context, pairingPort: Int): Notification {
        val app = context.applicationContext
        ensureChannel(app)
        val submitAction = codeEntryAction(app, pairingPort, requestCode = NOTIFICATION_ID_ENTRY)
        val summary = if (pairingPort in 1..65535) {
            "配对页（端口 $pairingPort）保持开着，下拉通知栏点「输入六位配对码」直接回复；没弹出可分屏回 Nestro 手输。"
        } else {
            "去无线调试点「使用配对码配对设备」并保持页面开着，下拉通知栏点「输入六位配对码」直接回复（或分屏回 Nestro 手输）。"
        }
        return NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("在通知里输配对码")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentIntent(openAppPendingIntent(app))
            .addAction(submitAction)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setOngoing(true)
            .setAutoCancel(false)
            // 第12轮：不许 onlyAlertOnce——端口更新或重按「打开配对页」时都要重新弹横幅，
            // Samsung One UI 上静默更新等于没弹。
            .setOnlyAlertOnce(false)
            .build()
    }

    /** 发（或更新）配对输码通知；通知权限/总开关/渠道关闭时返回 false，页面改走引导。 */
    fun postCodeEntryNotification(context: Context, pairingPort: Int): Boolean {
        val app = context.applicationContext
        // POST_NOTIFICATIONS 是 Android 13+ 的运行时权限；lint 只认同方法内的显式检查，
        // 跨方法的 notificationsEnabled() 守卫它看不到，故这里 inline 再查一次
        //（CalendarReminderScheduler 同款写法）。
        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                app, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        if (!canNotify) return false
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return false
        ensureChannel(app)
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .getNotificationChannel(CHANNEL_ID)
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        NotificationManagerCompat.from(app)
            .notify(NOTIFICATION_ID_ENTRY, buildCodeEntryNotification(app, pairingPort))
        return true
    }

    fun cancelCodeEntry(context: Context) {
        NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID_ENTRY)
    }

    /** 配对结果通知：成功/失败都说人话，明确卡在哪一步与下一步怎么办；每次都触发弹窗提醒。 */
    fun postResultNotification(
        context: Context,
        success: Boolean,
        message: String,
        title: String? = null,
    ) {
        // 同 postCodeEntryNotification：notify() 前同方法内显式查权限，lint 才认。
        val app = context.applicationContext
        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                app, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        if (!canNotify) return
        ensureChannel(app)
        val resolvedTitle = title ?: if (success) "配对成功，已连接" else "配对没成功"
        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle(resolvedTitle)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openAppPendingIntent(app))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(app).notify(NOTIFICATION_ID_RESULT, notification)
    }

    /** 失败提示（配对阶段本身未完成）：说明卡在哪一步以及下一步怎么办。 */
    internal fun humanizePairingFailure(stage: String, t: Throwable?): String {
        val cause = unwrapCause(t)
        if (t is StepTimeoutException || cause is TimeoutCancellationException) {
            return when (stage) {
                STAGE_DISCOVER_PORT ->
                    "查找配对端口超时：确认无线调试已开且停留在「使用配对码配对设备」弹窗，再试一次（也可回 Nestro 手动填端口）。"
                else ->
                    "配对请求超时：配对弹窗可能已关闭或端口已变化。回无线调试重新点「使用配对码配对设备」，再输一次新码。"
            }
        }
        return when ((cause as? AdbPairingException)?.reason) {
            AdbPairingException.Reason.WRONG_CODE ->
                "配对码不对或已过期：回无线调试重新点「使用配对码配对设备」，用新码再输一次。"
            AdbPairingException.Reason.CONNECT_FAILED, AdbPairingException.Reason.TLS_FAILED ->
                if (stage == STAGE_DISCOVER_PORT) {
                    "没找到配对端口：确认「使用配对码配对设备」弹窗还开着，再点通知或回 Nestro 手动输端口配对。"
                } else {
                    "配对连不上：确认「使用配对码配对设备」弹窗还开着且码没输错，回无线调试看一眼再试。"
                }
            AdbPairingException.Reason.NOT_LOCAL ->
                "配对只能连这台手机自己，换了网络或代理可能被拦：确认只连本机 Wi-Fi 再试一次。"
            AdbPairingException.Reason.PROTOCOL, null ->
                "配对握手没成功：回无线调试看一眼弹窗和配对码有没有刷新，再试一次。"
        }
    }

    /** 失败提示（已配对，后续连接/建屏/激活失败）：明确告知卡在哪步、为什么及下一步怎么办。 */
    internal fun humanizeConnectionFailure(stage: String, t: Throwable?): String =
        classifyConnectionFailure(stage, t).toUserMessage()

    internal fun classifyConnectionFailure(stage: String, t: Throwable?): ConnectFailure {
        val cause = unwrapCause(t)
        if (cause is ConnectFailureException) return cause.failure
        val timedOut = t is StepTimeoutException || cause is TimeoutCancellationException
        if (cause is AdbKeyUnreadableException) {
            return ConnectFailure(ConnectStage.TLS_HANDSHAKE, ConnectFailureReason.KEY_UNREADABLE, cause.message, cause)
        }
        if (cause is NsdDiscoveryException) {
            return ConnectFailure(ConnectStage.DISCOVER_PORT, ConnectFailureReason.NSD_DISCOVERY_ERROR, cause.message, cause)
        }
        if (cause is AdbConnectionException) {
            return when (cause.reason) {
                AdbConnectionException.Reason.UNAUTHORIZED ->
                    ConnectFailure(ConnectStage.TLS_HANDSHAKE, ConnectFailureReason.UNAUTHORIZED, cause.message, cause)
                AdbConnectionException.Reason.TLS_FAILED ->
                    ConnectFailure(ConnectStage.TLS_HANDSHAKE, ConnectFailureReason.TLS_HANDSHAKE_FAILED, cause.message, cause)
                AdbConnectionException.Reason.NOT_LOCAL,
                AdbConnectionException.Reason.CONNECT_FAILED,
                AdbConnectionException.Reason.PROTOCOL ->
                    ConnectFailure(ConnectStage.TCP_CONNECT, ConnectFailureReason.TCP_CONNECT_FAILED, cause.message, cause)
            }
        }
        val mappedStage = when (stage) {
            ConnectStage.DISCOVER_PORT.id -> ConnectStage.DISCOVER_PORT
            ConnectStage.TCP_CONNECT.id -> ConnectStage.TCP_CONNECT
            ConnectStage.TLS_HANDSHAKE.id -> ConnectStage.TLS_HANDSHAKE
            STAGE_CREATE_SESSION, ConnectStage.CREATE_SESSION.id -> ConnectStage.CREATE_SESSION
            STAGE_ACTIVATE, ConnectStage.ACTIVATE.id -> ConnectStage.ACTIVATE
            else -> ConnectStage.LAUNCH_HELPER
        }
        if (timedOut) {
            val timeoutReason = when (mappedStage) {
                ConnectStage.CREATE_SESSION -> ConnectFailureReason.SESSION_TIMEOUT
                ConnectStage.ACTIVATE -> ConnectFailureReason.ACTIVATE_TIMEOUT
                else -> ConnectFailureReason.TIMED_OUT
            }
            return ConnectFailure(mappedStage, timeoutReason, cause?.message, t)
        }
        val msg = cause?.message.orEmpty()
        if (msg.contains("No local wireless-debugging connect port", ignoreCase = true)) {
            return ConnectFailure(ConnectStage.DISCOVER_PORT, ConnectFailureReason.PORT_NOT_FOUND, msg, cause)
        }
        return ConnectFailure(mappedStage, ConnectFailureReason.UNEXPECTED, msg.ifBlank { null }, t)
    }

    private fun unwrapCause(t: Throwable?): Throwable? {
        var cur = t
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is ConnectFailureException ||
                cur is AdbPairingException ||
                cur is AdbConnectionException ||
                cur is AdbKeyUnreadableException ||
                cur is NsdDiscoveryException ||
                cur is TimeoutCancellationException
            ) {
                return cur
            }
            cur = cur.cause
            depth++
        }
        return t
    }

    /**
     * 看门服务前台保活通知（4100）：走独立低打扰渠道 STATUS_CHANNEL_ID、非 ongoing、
     * FOREGROUND_SERVICE_IMMEDIATE，避免与 4101 高优输码通知同渠道双 Ongoing 堆叠折叠。
     */
    fun buildSearchingNotification(context: Context, discoveryBusy: Boolean = false): Notification {
        val app = context.applicationContext
        ensureStatusChannel(app)
        val body = if (discoveryBusy) {
            "发现服务忙，正在重试；配对页保持开着别关"
        } else {
            "正在后台守候配对页；也可以直接点下面按钮输入六位配对码"
        }
        return NotificationCompat.Builder(app, STATUS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("配对监听运行中")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppPendingIntent(app))
            .addAction(codeEntryAction(app, -1, requestCode = NOTIFICATION_ID_SEARCHING))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(false)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    internal fun buildProgressNotification(context: Context): Notification {
        val app = context.applicationContext
        ensureStatusChannel(app)
        return NotificationCompat.Builder(app, STATUS_CHANNEL_ID)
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
    private val attemptSeqCounter = AtomicInteger(0)
    private val resultPostedForAttempt = AtomicBoolean(false)
    @Volatile private var activePairJob: Job? = null
    @Volatile private var activeStartId: Int = -1
    @Volatile private var currentStage: String = AdbPairingNotification.STAGE_PAIR

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // startForegroundService 的 5 秒义务从启动那刻起算（同看门服务 #2180 教训）：
        // onCreate 立刻挂前台，不等 onStartCommand——action 不对早退、启动后紧接着
        // stopService、主线程忙导致 onStartCommand 迟到，都会撞 RemoteServiceException 崩进程。
        enterForeground()
    }

    private fun enterForeground() {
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
    }

    override fun onDestroy() {
        activePairJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onTimeout(startId: Int, fgsType: Int) {
        val alreadyPaired = AdbPairingState.isPaired(this)
        val msg = if (alreadyPaired) {
            val m = "已配对成功，但系统短时服务达到时限导致连接中断：回 Nestro 手机控制页点「连接重试」，不用再输码。"
            AdbPairingState.markConnectionFailed(this, AdbPairingNotification.STAGE_CONNECT_HELPER, m)
            m
        } else {
            val m = "配对服务超时未完成：回无线调试确认配对弹窗还开着，重新输一次六位配对码。"
            AdbPairingState.markPairingFailed(this, currentStage, m)
            m
        }
        postResultOnce(
            success = false,
            title = if (alreadyPaired) "已配对，但连接没完成" else "配对没成功",
            message = msg,
        )
        activePairJob?.cancel()
        cleanupProgressAndStop(startId)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 每条路径先挂前台再判 action：本次 start 若是 startForegroundService，
        // 义务必须由本次调用满足，早退也不能例外。
        enterForeground()
        if (intent?.action != AdbPairingNotification.ACTION_SUBMIT_CODE) {
            if (activePairJob?.isActive == true) {
                stopSelf(startId)
            } else {
                cleanupProgressAndStop(startId)
            }
            return START_NOT_STICKY
        }
        AdbPairingState.ensureLoaded(this)
        val code = AdbPairingNotification.normalizePairingCode(
            RemoteInput.getResultsFromIntent(intent)?.getCharSequence(AdbPairingNotification.REMOTE_INPUT_KEY)
        )
        val hintedPort = intent.getIntExtra(AdbPairingNotification.EXTRA_PORT, -1)
            .takeIf { it in 1..65535 }
        if (code == null) {
            val msg = "没收到配对码，重新输一次六位数字。"
            AdbPairingState.markPairingFailed(this, AdbPairingNotification.STAGE_VALIDATE_CODE, msg)
            AdbPairingNotification.postResultNotification(this, false, msg, title = "配对没成功")
            cleanupProgressAndStop(startId)
            return START_NOT_STICKY
        }

        val myAttempt = attemptSeqCounter.incrementAndGet()
        activeStartId = startId
        resultPostedForAttempt.set(false)
        currentStage = AdbPairingNotification.STAGE_PAIR
        activePairJob?.cancel()
        val backend = testBackend ?: ControllerPairingBackend(
            (applicationContext as NestroApplication).mikaVirtualDisplayController
        )
        val timeouts = testTimeouts ?: PairingTimeouts()
        activePairJob = serviceScope.launch {
            try {
                val result = withTimeout(timeouts.totalChainMs) {
                    pairWithCandidates(backend, timeouts, hintedPort, code) { stage ->
                        currentStage = stage
                    }
                }
                withContext(NonCancellable) {
                    if (result.connected) {
                        AdbPairingNotification.cancelCodeEntry(this@AdbPairingService)
                        AdbPairingWatchdogService.stop(this@AdbPairingService)
                        postResultOnce(
                            success = true,
                            title = "配对成功，已连接",
                            message = result.message,
                        )
                    } else {
                        AdbPairingNotification.cancelCodeEntry(this@AdbPairingService)
                        AdbPairingWatchdogService.stop(this@AdbPairingService)
                        postResultOnce(
                            success = false,
                            title = "已配对，但连接没完成",
                            message = result.message,
                        )
                    }
                }
            } catch (t: Throwable) {
                withContext(NonCancellable) {
                    val isLatest = attemptSeqCounter.get() == myAttempt
                    if (!isLatest) return@withContext
                    val stage = (t as? StageException)?.stage ?: currentStage
                    val failure = (t as? StageException)?.cause ?: t
                    val alreadyPaired = AdbPairingState.isPaired(this@AdbPairingService)
                    if (alreadyPaired && (t is TimeoutCancellationException || failure is ConnectFailureException)) {
                        val classified = AdbPairingNotification.classifyConnectionFailure(stage, failure)
                        val msg = classified.toUserMessage()
                        AdbPairingState.markConnectionFailed(
                            this@AdbPairingService,
                            classified.stage.id,
                            msg,
                            classified.reason.name,
                        )
                        postResultOnce(success = false, title = "已配对，但连接没完成", message = msg)
                    } else if (t !is CancellationException || t is TimeoutCancellationException) {
                        val msg = AdbPairingNotification.humanizePairingFailure(stage, failure)
                        AdbPairingState.markPairingFailed(this@AdbPairingService, stage, msg)
                        postResultOnce(success = false, title = "配对没成功", message = msg)
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    if (attemptSeqCounter.get() == myAttempt) {
                        cleanupProgressAndStop(startId)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun postResultOnce(success: Boolean, title: String, message: String) {
        if (resultPostedForAttempt.compareAndSet(false, true)) {
            AdbPairingNotification.postResultNotification(
                this,
                success = success,
                message = message,
                title = title,
            )
        }
    }

    private fun cleanupProgressAndStop(startId: Int) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        NotificationManagerCompat.from(this).cancel(AdbPairingNotification.NOTIFICATION_ID_PROGRESS)
        stopSelf(startId)
    }

    private data class PairingResult(
        val paired: Boolean,
        val connected: Boolean,
        val failedStage: String?,
        val message: String,
    )

    private class StageException(val stage: String, override val cause: Throwable) : RuntimeException(cause)

    /**
     * 第十一/十三轮配对修复：
     * 1. 先用通知里抄的端口直接配（零额外发现，不与看门长驻发现并发）；失败（非码错）才再发现端口重试。
     * 2. 每一步（发现/pair/connectHelper/createSession/activate）均用 withTimeoutOrNull 有界超时，不许无声挂死。
     * 3. pair() 成功即立刻持久化「已配对」、撤 4101 并停看门服务；后续连接/建屏/激活失败单独落定为
     *    「已配对但连接失败」并保留已配对状态，界面直接给「连接重试」，不再要求重输码。
     */
    private suspend fun pairWithCandidates(
        backend: PairingBackend,
        timeouts: PairingTimeouts,
        hintedPort: Int?,
        code: String,
        onStageChanged: (String) -> Unit,
    ): PairingResult {
        var lastFailure: Throwable? = null
        var lastStage: String = AdbPairingNotification.STAGE_PAIR

        suspend fun tryPort(port: Int): PairingResult? {
            onStageChanged(AdbPairingNotification.STAGE_PAIR)
            AdbPairingState.markInProgress("正在与本机无线调试配对（端口 $port）…")
            try {
                withTimeoutOrNull(timeouts.pairMs) {
                    backend.pair(port, code)
                    true
                } ?: throw StepTimeoutException(AdbPairingNotification.STAGE_PAIR)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                lastFailure = t
                lastStage = AdbPairingNotification.STAGE_PAIR
                return null
            }

            // 已配对：立刻持久化「已配对」、撤掉输码通知、停看门服务。
            AdbPairingState.markPaired(this@AdbPairingService, port)
            AdbPairingNotification.cancelCodeEntry(this@AdbPairingService)
            AdbPairingWatchdogService.stop(this@AdbPairingService)

            var connectStage = AdbPairingNotification.STAGE_CONNECT_HELPER
            var activeFailureStage = ConnectStage.LAUNCH_HELPER
            return try {
                onStageChanged(connectStage)
                AdbPairingState.markInProgress("已配对，正在连接无线调试助手…")
                val helperOutcome = withTimeoutOrNull(timeouts.connectHelperMs) {
                    backend.connectHelperResult()
                }
                when (helperOutcome) {
                    null -> throw ConnectFailureException(
                        ConnectFailure(
                            stage = activeFailureStage,
                            reason = ConnectFailureReason.TIMED_OUT,
                        )
                    )
                    is ConnectOutcome.Failure -> {
                        activeFailureStage = helperOutcome.failure.stage
                        connectStage = helperOutcome.failure.stage.id
                        throw ConnectFailureException(helperOutcome.failure)
                    }
                    ConnectOutcome.Success -> Unit
                }

                connectStage = AdbPairingNotification.STAGE_CREATE_SESSION
                activeFailureStage = ConnectStage.CREATE_SESSION
                onStageChanged(connectStage)
                AdbPairingState.markInProgress("助手已连上，正在创建虚拟屏…")
                val sessionOutcome = withTimeoutOrNull(timeouts.createSessionMs) {
                    backend.createSessionResult(width = 540, height = 960, densityDpi = 420)
                }
                when (sessionOutcome) {
                    null -> throw ConnectFailureException(
                        ConnectFailure(
                            stage = ConnectStage.CREATE_SESSION,
                            reason = ConnectFailureReason.SESSION_TIMEOUT,
                        )
                    )
                    is ConnectOutcome.Failure -> throw ConnectFailureException(sessionOutcome.failure)
                    ConnectOutcome.Success -> Unit
                }

                connectStage = AdbPairingNotification.STAGE_ACTIVATE
                activeFailureStage = ConnectStage.ACTIVATE
                onStageChanged(connectStage)
                AdbPairingState.markInProgress("正在激活手机控制环境…")
                val activateOutcome = withTimeoutOrNull(timeouts.activateMs) {
                    backend.activatePhoneAgentResult()
                }
                when (activateOutcome) {
                    null -> throw ConnectFailureException(
                        ConnectFailure(
                            stage = ConnectStage.ACTIVATE,
                            reason = ConnectFailureReason.ACTIVATE_TIMEOUT,
                        )
                    )
                    is ConnectOutcome.Failure -> throw ConnectFailureException(activateOutcome.failure)
                    ConnectOutcome.Success -> Unit
                }

                val prefs = applicationContext.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
                if (!PhoneAgentGrantStore.hasValidGrant(prefs)) PhoneAgentGrantStore.grantSession(prefs)
                AdbPairingState.markConnected(this@AdbPairingService)
                PairingResult(
                    paired = true,
                    connected = true,
                    failedStage = null,
                    message = "配对成功，已连接：虚拟屏已就绪，可以直接派活。",
                )
            } catch (cancelled: CancellationException) {
                val classified = AdbPairingNotification.classifyConnectionFailure(connectStage, cancelled)
                val msg = classified.toUserMessage()
                AdbPairingState.markConnectionFailed(
                    this@AdbPairingService,
                    classified.stage.id,
                    msg,
                    classified.reason.name,
                )
                throw cancelled
            } catch (t: Throwable) {
                val classified = AdbPairingNotification.classifyConnectionFailure(connectStage, t)
                val msg = classified.toUserMessage()
                AdbPairingState.markConnectionFailed(
                    this@AdbPairingService,
                    classified.stage.id,
                    msg,
                    classified.reason.name,
                )
                PairingResult(
                    paired = true,
                    connected = false,
                    failedStage = classified.stage.id,
                    message = msg,
                )
            }
        }

        val initialPort = AdbPairingNotification.resolveInitialPairingPort(hintedPort)
        if (initialPort != null) {
            tryPort(initialPort)?.let { return it }
            if ((lastFailure as? AdbPairingException)?.reason == AdbPairingException.Reason.WRONG_CODE) {
                throw StageException(lastStage, lastFailure!!)
            }
        }
        onStageChanged(AdbPairingNotification.STAGE_DISCOVER_PORT)
        AdbPairingState.markInProgress("正在查找无线调试配对端口…")
        val discovered = runCatching {
            withTimeoutOrNull(timeouts.discoveryMs) {
                backend.findPairingPorts(timeouts.discoveryMs)
            } ?: throw StepTimeoutException(AdbPairingNotification.STAGE_DISCOVER_PORT)
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            lastFailure = lastFailure ?: err
            lastStage = AdbPairingNotification.STAGE_DISCOVER_PORT
            emptyList()
        }
        val candidates = discovered.filter { it != initialPort }
        if (initialPort == null && candidates.isEmpty()) {
            throw StageException(
                AdbPairingNotification.STAGE_DISCOVER_PORT,
                lastFailure ?: AdbPairingException(
                    AdbPairingException.Reason.CONNECT_FAILED,
                    "no pairing port discovered",
                ),
            )
        }
        for (port in candidates) {
            tryPort(port)?.let { return it }
            if ((lastFailure as? AdbPairingException)?.reason == AdbPairingException.Reason.WRONG_CODE) break
        }
        throw StageException(
            lastStage,
            lastFailure ?: AdbPairingException(
                AdbPairingException.Reason.CONNECT_FAILED,
                "pairing failed without a reported cause",
            ),
        )
    }

    /** 兼容旧调用的失败文案入口。 */
    internal fun humanizePairingFailure(t: Throwable?): String =
        AdbPairingNotification.humanizePairingFailure(AdbPairingNotification.STAGE_PAIR, t)

    internal interface PairingBackend {
        suspend fun findPairingPorts(timeoutMs: Long): List<Int>
        suspend fun pair(port: Int, code: String)
        suspend fun connectHelper(): Boolean
        suspend fun createSession(width: Int, height: Int, densityDpi: Int)
        suspend fun activatePhoneAgent(): Boolean

        suspend fun connectHelperResult(): ConnectOutcome =
            if (connectHelper()) ConnectOutcome.Success
            else ConnectOutcome.Failure(
                ConnectFailure(ConnectStage.LAUNCH_HELPER, ConnectFailureReason.HELPER_EXEC_FAILED)
            )

        suspend fun createSessionResult(width: Int, height: Int, densityDpi: Int): ConnectOutcome {
            return try {
                createSession(width, height, densityDpi)
                ConnectOutcome.Success
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                ConnectOutcome.Failure(
                    AdbPairingNotification.classifyConnectionFailure(
                        AdbPairingNotification.STAGE_CREATE_SESSION,
                        t,
                    )
                )
            }
        }

        suspend fun activatePhoneAgentResult(): ConnectOutcome =
            if (activatePhoneAgent()) ConnectOutcome.Success
            else ConnectOutcome.Failure(
                ConnectFailure(ConnectStage.ACTIVATE, ConnectFailureReason.ACTIVATE_NO_SESSION)
            )
    }

    internal data class PairingTimeouts(
        val discoveryMs: Long = 3_000L,
        val pairMs: Long = 12_000L,
        // 与 launchHelperResult 内部 28 秒分级预算对齐：管线不先于内部诊断截断，
        // 否则最深失败原因还没落定就被笼统超时盖掉（整链总时限仍远低于 shortService 180s 上限）。
        val connectHelperMs: Long = 28_000L,
        val createSessionMs: Long = 10_000L,
        val activateMs: Long = 5_000L,
        // 整链总时限 65 秒，远低于 Android 14+ shortService 的 180 秒上限，留出充裕的发结果通知时间。
        val totalChainMs: Long = 65_000L,
    )

    private class ControllerPairingBackend(
        private val controller: MikaVirtualDisplayController,
    ) : PairingBackend {
        override suspend fun findPairingPorts(timeoutMs: Long): List<Int> =
            controller.findPairingPorts(timeoutMs)

        override suspend fun pair(port: Int, code: String) {
            controller.pair(port, code)
        }

        override suspend fun connectHelper(): Boolean = controller.connectHelper()

        override suspend fun connectHelperResult(): ConnectOutcome = controller.connectHelperResult()

        override suspend fun createSession(width: Int, height: Int, densityDpi: Int) {
            controller.createSession(width, height, densityDpi)
        }

        override suspend fun createSessionResult(width: Int, height: Int, densityDpi: Int): ConnectOutcome =
            when (val outcome = controller.createSessionResult(width, height, densityDpi)) {
                is MikaVirtualDisplayController.SessionCreateOutcome.Created -> ConnectOutcome.Success
                is MikaVirtualDisplayController.SessionCreateOutcome.Failed -> ConnectOutcome.Failure(outcome.failure)
            }

        override suspend fun activatePhoneAgent(): Boolean = controller.activatePhoneAgent()

        override suspend fun activatePhoneAgentResult(): ConnectOutcome = controller.activatePhoneAgentResult()
    }

    companion object {
        @Volatile
        internal var testBackend: PairingBackend? = null

        @Volatile
        internal var testTimeouts: PairingTimeouts? = null
    }
}
