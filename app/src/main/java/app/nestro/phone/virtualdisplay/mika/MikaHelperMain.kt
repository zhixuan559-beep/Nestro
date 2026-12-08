/*
 * Nestro shell-UID helper entry, adapted from Mika's HelperProcess handoff model.
 * Mika: https://github.com/wangzan101/Mika (Apache-2.0).
 */
package app.nestro.phone.virtualdisplay.mika

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.wangzan101.mika.shell.IMikaShell
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.exitProcess

object MikaHelperMain {
    private val stageHistory = ArrayList<String>(24)
    private val stageLock = Any()
    private val ipcExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "nestro-helper-ipc").apply { isDaemon = true }
    }

    /**
     * 交接调用超时后被放弃的在途调用仍可能迟到成功（provider 已接受并轮换口令）。
     * 迟到成功必须留在这里供 worker 消费，否则下一次重试会吃 bad_nonce 把
     * 已被接受的助手判死退出——慢交接永远不收敛。
     */
    private val lateAccepted = AtomicReference<AttachAttempt.Accepted?>(null)

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 4) exitProcess(2)
        val packageName = args[0]
        val appUid = args[1].toIntOrNull() ?: exitProcess(2)
        val certificatePin = args[2]
        val helperApkPath = args[3]
        val statusFile = args.getOrNull(4)?.takeIf { it.isNotBlank() }

        recordStage(statusFile, "main_entered")
        val stdin = System::class.java.getField("in").get(null) as InputStream
        val nonce = runCatching { BufferedReader(InputStreamReader(stdin)).readLine()?.trim() }.getOrNull()
        runCatching { stdin.close() }
        if (nonce.isNullOrBlank()) {
            recordStage(statusFile, "exit_bad_stdin")
            exitProcess(2)
        }
        if (Process.myUid() != MikaShellContext.SHELL_UID) {
            recordStage(statusFile, "exit_not_shell_uid", "uid=${Process.myUid()}")
            exitProcess(2)
        }
        recordStage(statusFile, "stdin_ok")

        val shellContext: android.content.Context
        val service: MikaVirtualDisplayService
        try {
            if (Looper.getMainLooper() == null) {
                Looper.prepareMainLooper()
            }
            recordStage(statusFile, "looper_ok")
            shellContext = MikaShellContext.create()
            recordStage(statusFile, "context_ok")
            service = MikaVirtualDisplayService(appUid)
            recordStage(statusFile, "service_ok")
        } catch (t: Throwable) {
            recordStage(statusFile, "init_failed", summarizeThrowable(t))
            Log.e(TAG, "helper initialization failed", t)
            exitProcess(3)
        }

        val worker = HandlerThread("nestro-mika-helper").apply { start() }
        Handler(worker.looper).post {
            var nextNonce: String? = nonce
            var retryDelay = INITIAL_RETRY_MS
            var identityUnavailableCount = 0
            while (true) {
                when (
                    val attempt = lateAccepted.getAndSet(null) ?: attachBounded(
                        context = shellContext,
                        packageName = packageName,
                        appUid = appUid,
                        certificatePin = certificatePin,
                        helperApkPath = helperApkPath,
                        service = service,
                        nonce = nextNonce,
                        statusFile = statusFile,
                    )
                ) {
                    is AttachAttempt.Rejected -> {
                        val reason = attempt.reason
                        if (reason == "identity_unavailable") {
                            identityUnavailableCount++
                        } else {
                            identityUnavailableCount = 0
                        }
                        var fatal = reason in PERMANENT_REJECTIONS ||
                            (reason == "identity_unavailable" && identityUnavailableCount >= 2)
                        if (fatal && (reason == "bad_nonce" || reason == "no_pending_nonce")) {
                            // 口令可能已被自己那次超时的在途调用消费并接受：先等迟到成功，
                            // 等到了就转入已接受路径，绝不把已接受的助手判死。
                            val graceDeadline = SystemClock.uptimeMillis() + LATE_ACCEPT_GRACE_MS
                            while (SystemClock.uptimeMillis() < graceDeadline) {
                                if (lateAccepted.get() != null) break
                                Thread.sleep(100L)
                            }
                            if (lateAccepted.get() != null) fatal = false
                        }
                        if (fatal) {
                            recordStage(statusFile, "exited_rejected", reason)
                            Log.w(TAG, "helper exiting on permanent handoff rejection: " + reason)
                            exitProcess(0)
                        }
                        Thread.sleep(retryDelay)
                        retryDelay = (retryDelay * 2).coerceAtMost(MAX_RETRY_MS)
                        continue
                    }
                    is AttachAttempt.Accepted -> {
                        nextNonce = attempt.nextNonce
                        retryDelay = INITIAL_RETRY_MS
                        identityUnavailableCount = 0
                        recordStage(statusFile, "accepted")
                        killOtherInstances(packageName)
                        val died = CountDownLatch(1)
                        try {
                            attempt.token.linkToDeath({ died.countDown() }, 0)
                            died.await()
                        } catch (_: Throwable) {
                            // App process death is the expected signal to release virtual displays.
                        }
                        runCatching { service.releaseAll() }
                        if (shouldExitForStoppedOrMissingApp(shellContext, packageName)) {
                            recordStage(statusFile, "exited_app_stopped")
                            exitProcess(0)
                        }
                        recordStage(statusFile, "app_died_reattach")
                        Thread.sleep(retryDelay)
                    }
                }
            }
        }
        Looper.loop()
    }

    private sealed interface AttachAttempt {
        data class Accepted(val token: IBinder, val nextNonce: String) : AttachAttempt
        data class Rejected(val reason: String?) : AttachAttempt
    }

    private fun attachBounded(
        context: android.content.Context,
        packageName: String,
        appUid: Int,
        certificatePin: String,
        helperApkPath: String,
        service: IMikaShell,
        nonce: String?,
        statusFile: String?,
    ): AttachAttempt {
        val future = ipcExecutor.submit<AttachAttempt> {
            attach(
                context = context,
                packageName = packageName,
                appUid = appUid,
                certificatePin = certificatePin,
                helperApkPath = helperApkPath,
                service = service,
                nonce = nonce,
                statusFile = statusFile,
            )
        }
        return try {
            val result = future.get(ATTACH_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            // 正常返回的接受结果由 worker 直接消费，清掉槽位免得下一轮重复消费；
            // 只有超时被放弃的在途调用才把迟到成功留在槽位里。
            if (result is AttachAttempt.Accepted) lateAccepted.compareAndSet(result, null)
            result
        } catch (_: TimeoutException) {
            future.cancel(true)
            lateAccepted.getAndSet(null)?.let { return it }
            recordStage(statusFile, "attach_call_timeout")
            Log.w(TAG, "helper handoff call timed out after ${ATTACH_CALL_TIMEOUT_MS}ms")
            AttachAttempt.Rejected(null)
        } catch (t: Throwable) {
            val real = unwrapInvocation(t)
            recordStage(statusFile, "attach_error", summarizeThrowable(real))
            Log.w(TAG, "helper handoff retry: " + real.javaClass.simpleName)
            AttachAttempt.Rejected(null)
        }
    }

    private fun attach(
        context: android.content.Context,
        packageName: String,
        appUid: Int,
        certificatePin: String,
        helperApkPath: String,
        service: IMikaShell,
        nonce: String?,
        statusFile: String?,
    ): AttachAttempt {
        return try {
            val identity = service.identity()
            if (identity.size < 2 || identity[0] != Process.myUid() || identity[1] != Process.myPid()) {
                recordStage(statusFile, "rejected", "identity_mismatch")
                return AttachAttempt.Rejected("identity_mismatch")
            }
            val extras = Bundle().apply {
                putString(KEY_NONCE, nonce)
                putBinder(KEY_BINDER, service.asBinder())
                putInt(KEY_UID, identity[0])
                putInt(KEY_PID, identity[1])
                putString(KEY_APK, helperApkPath)
                putString(KEY_PACKAGE, packageName)
                putInt(KEY_APP_UID, appUid)
                putString(KEY_CERT, certificatePin)
            }
            val result = invokeHandoffProvider(context, packageName, appUid, extras, statusFile)
            if (result == null) {
                recordStage(statusFile, "provider_null_reply")
                return AttachAttempt.Rejected(null)
            }
            if (!result.getBoolean(KEY_ACCEPTED, false)) {
                val reason = result.getString(KEY_REASON)
                recordStage(statusFile, "rejected", reason ?: "unknown")
                Log.w(TAG, "helper handoff rejected: " + (reason ?: "unknown"))
                return AttachAttempt.Rejected(reason)
            }
            val token = result.getBinder(KEY_TOKEN) ?: run {
                recordStage(statusFile, "rejected", "missing_token")
                return AttachAttempt.Rejected("missing_token")
            }
            val next = result.getString(KEY_NEXT)?.takeIf { it.isNotBlank() }
                ?: run {
                    recordStage(statusFile, "rejected", "missing_next_nonce")
                    return AttachAttempt.Rejected("missing_next_nonce")
                }
            AttachAttempt.Accepted(token, next).also { lateAccepted.set(it) }
        } catch (t: Throwable) {
            val real = unwrapInvocation(t)
            recordStage(statusFile, "attach_error", summarizeThrowable(real))
            Log.w(TAG, "helper handoff retry: " + real.javaClass.simpleName, real)
            AttachAttempt.Rejected(null)
        }
    }

    /**
     * 主路径走 AMS `getContentProviderExternal` + `IContentProvider.call`（同 AOSP `content` 与 Shizuku 做法）：
     * 独立 `app_process` 中的合成 `ActivityThread` 未向 AMS 注册 `ProcessRecord`，直接调
     * `context.contentResolver.call` 在 AOSP 会带出未注册 `mAppThread` 触发 `Unable to find app for caller`
     * 及 `android` 包名校验异常。仅在外部反射方法缺失时退回 `contentResolver.call`。
     */
    @SuppressLint("PrivateApi")
    private fun invokeHandoffProvider(
        context: android.content.Context,
        packageName: String,
        appUid: Int,
        extras: Bundle,
        statusFile: String?,
    ): Bundle? {
        recordStage(statusFile, "acquiring_provider")
        val authority = "$packageName.helper"
        try {
            val am = activityManager()
            val token = Binder()
            val preferredUserId = (appUid / PER_USER_RANGE).coerceAtLeast(0)
            val userIds = if (preferredUserId == 0) listOf(0) else listOf(preferredUserId, 0)
            var acquiredUserId = preferredUserId
            var holder: Any? = null
            var lastExternalError: Throwable? = null
            for (userId in userIds) {
                val attemptHolder = try {
                    acquireExternalProviderHolder(am, authority, userId, token)
                } catch (t: Throwable) {
                    val real = unwrapInvocation(t)
                    if (real is NoSuchMethodException || real is ClassNotFoundException) throw real
                    lastExternalError = real
                    null
                }
                if (attemptHolder != null) {
                    val prov = runCatching { attemptHolder.javaClass.getField("provider").get(attemptHolder) }.getOrNull()
                    if (prov != null) {
                        holder = attemptHolder
                        acquiredUserId = userId
                        break
                    }
                    releaseExternalProvider(am, authority, token, userId)
                }
            }
            val provider = holder?.let { it.javaClass.getField("provider").get(it) }
                ?: run {
                    if (lastExternalError != null) throw lastExternalError
                    return null
                }
            try {
                recordStage(statusFile, "calling_provider")
                return invokeIContentProviderCall(provider, authority, extras)
            } finally {
                releaseExternalProvider(am, authority, token, acquiredUserId)
            }
        } catch (err: NoSuchMethodException) {
            recordStage(statusFile, "calling_provider_fallback", err.message)
            return context.contentResolver.call(Uri.parse("content://$authority"), METHOD_ATTACH, null, extras)
        } catch (err: ClassNotFoundException) {
            recordStage(statusFile, "calling_provider_fallback", err.message)
            return context.contentResolver.call(Uri.parse("content://$authority"), METHOD_ATTACH, null, extras)
        }
    }

    @SuppressLint("PrivateApi")
    private fun activityManager(): Any {
        val amClass = Class.forName("android.app.ActivityManager")
        runCatching { amClass.getMethod("getService").invoke(null) }.getOrNull()?.let { return it }
        val amNative = Class.forName("android.app.ActivityManagerNative")
        return amNative.getMethod("getDefault").invoke(null)!!
    }

    private fun acquireExternalProviderHolder(
        am: Any,
        authority: String,
        userId: Int,
        token: IBinder,
    ): Any? = try {
        am.javaClass.getMethod(
            "getContentProviderExternal",
            String::class.java,
            Int::class.javaPrimitiveType,
            IBinder::class.java,
            String::class.java,
        ).invoke(am, authority, userId, token, TAG)
    } catch (_: NoSuchMethodException) {
        am.javaClass.getMethod(
            "getContentProviderExternal",
            String::class.java,
            Int::class.javaPrimitiveType,
            IBinder::class.java,
        ).invoke(am, authority, userId, token)
    }

    private fun releaseExternalProvider(am: Any, authority: String, token: IBinder, userId: Int) {
        runCatching {
            am.javaClass.getMethod(
                "removeContentProviderExternalAsUser",
                String::class.java,
                IBinder::class.java,
                Int::class.javaPrimitiveType,
            ).invoke(am, authority, token, userId)
        }.onFailure {
            runCatching {
                am.javaClass.getMethod(
                    "removeContentProviderExternal",
                    String::class.java,
                    IBinder::class.java,
                ).invoke(am, authority, token)
            }
        }
    }

    private fun invokeIContentProviderCall(provider: Any, authority: String, extras: Bundle): Bundle? {
        val methods = provider.javaClass.methods.filter { it.name == "call" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val attrMethod = methods.firstOrNull { m ->
                val p = m.parameterTypes
                p.size == 5 &&
                    p[0].name == "android.content.AttributionSource" &&
                    p[1] == String::class.java &&
                    p[2] == String::class.java &&
                    p[3] == String::class.java &&
                    p[4] == Bundle::class.java
            }
            if (attrMethod != null) {
                val attr = AttributionSource.Builder(MikaShellContext.SHELL_UID)
                    .setPackageName(MikaShellContext.SHELL_PACKAGE)
                    .build()
                return attrMethod.invoke(provider, attr, authority, METHOD_ATTACH, null, extras) as? Bundle
            }
        }
        val sixArg = methods.firstOrNull { m ->
            val p = m.parameterTypes
            p.size == 6 && (0..4).all { p[it] == String::class.java } && p[5] == Bundle::class.java
        }
        if (sixArg != null) {
            return sixArg.invoke(provider, MikaShellContext.SHELL_PACKAGE, null, authority, METHOD_ATTACH, null, extras) as? Bundle
        }
        val fiveArg = methods.firstOrNull { m ->
            val p = m.parameterTypes
            p.size == 5 && (0..3).all { p[it] == String::class.java } && p[4] == Bundle::class.java
        }
        if (fiveArg != null) {
            return fiveArg.invoke(provider, MikaShellContext.SHELL_PACKAGE, authority, METHOD_ATTACH, null, extras) as? Bundle
        }
        val fourArg = methods.firstOrNull { m ->
            val p = m.parameterTypes
            p.size == 4 && (0..2).all { p[it] == String::class.java } && p[3] == Bundle::class.java
        }
        if (fourArg != null) {
            return fourArg.invoke(provider, MikaShellContext.SHELL_PACKAGE, METHOD_ATTACH, null, extras) as? Bundle
        }
        throw NoSuchMethodException("No compatible IContentProvider.call overload on ${provider.javaClass.name}")
    }

    private fun unwrapInvocation(t: Throwable): Throwable {
        var cur = t
        var depth = 0
        while (cur is InvocationTargetException && cur.targetException != null && depth < 4) {
            cur = cur.targetException!!
            depth++
        }
        return cur
    }

    private fun summarizeThrowable(t: Throwable): String {
        val msg = t.message?.replace('\n', ' ')?.replace('\r', ' ')?.trim().orEmpty()
        return if (msg.isBlank()) t.javaClass.simpleName else "${t.javaClass.simpleName}:${msg.take(140)}"
    }

    private fun recordStage(statusFile: String?, stage: String, detail: String? = null) {
        if (statusFile.isNullOrBlank()) return
        val safeDetail = detail?.replace('\n', ' ')?.replace('\r', ' ')?.take(160)
        val line = buildString {
            append("pid=").append(Process.myPid())
            append(" ts=").append(SystemClock.uptimeMillis())
            append(" stage=").append(stage)
            if (!safeDetail.isNullOrBlank()) {
                append(" detail=").append(safeDetail)
            }
        }
        runCatching {
            val content = synchronized(stageLock) {
                stageHistory += line
                while (stageHistory.size > MAX_STATUS_LINES) {
                    stageHistory.removeAt(0)
                }
                stageHistory.joinToString("\n", postfix = "\n")
            }
            File(statusFile).writeText(content, Charsets.UTF_8)
        }
    }

    private fun shouldExitForStoppedOrMissingApp(context: android.content.Context, packageName: String): Boolean = try {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        info.flags and ApplicationInfo.FLAG_STOPPED != 0
    } catch (_: PackageManager.NameNotFoundException) {
        true
    } catch (t: Throwable) {
        Log.w(TAG, "cannot inspect app stop state; keeping helper alive", t)
        false
    }

    /** Keep only the most recently accepted helper for this app package. */
    private fun killOtherInstances(packageName: String) {
        val currentPid = Process.myPid()
        File("/proc").listFiles()?.forEach { entry ->
            val pid = entry.name.toIntOrNull() ?: return@forEach
            if (pid == currentPid) return@forEach
            val command = runCatching { File(entry, "cmdline").readBytes() }.getOrNull() ?: return@forEach
            if (isMatchingHelperCmdline(command, packageName)) {
                runCatching { Process.killProcess(pid) }
            }
        }
    }

    /** 精确匹配当前应用包名的助手进程命令行（支持单元测试）。 */
    internal fun isMatchingHelperCmdline(cmdlineBytes: ByteArray, packageName: String): Boolean {
        if (cmdlineBytes.isEmpty() || packageName.isBlank()) return false
        val tokens = cmdlineBytes.toString(Charsets.UTF_8)
            .split('\u0000')
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        val expectedProcessName = "$packageName:helper"
        if (tokens[0] == expectedProcessName) return true
        val mainIndex = tokens.indexOfFirst {
            it == HELPER_MAIN_CLASS || it.endsWith(".MikaHelperMain")
        }
        return mainIndex >= 0 && tokens.getOrNull(mainIndex + 1) == packageName
    }

    private const val TAG = "NestroMikaHelper"
    private const val HELPER_MAIN_CLASS = "app.nestro.phone.virtualdisplay.mika.MikaHelperMain"
    private const val PER_USER_RANGE = 100_000
    private const val INITIAL_RETRY_MS = 250L
    private const val MAX_RETRY_MS = 15_000L
    private const val ATTACH_CALL_TIMEOUT_MS = 4_000L
    private const val LATE_ACCEPT_GRACE_MS = 6_000L
    private const val MAX_STATUS_LINES = 24
    private const val METHOD_ATTACH = "attach"
    private const val KEY_NONCE = "nonce"
    private const val KEY_BINDER = "binder"
    private const val KEY_UID = "uid"
    private const val KEY_PID = "pid"
    private const val KEY_APK = "apk"
    private const val KEY_PACKAGE = "package"
    private const val KEY_APP_UID = "appUid"
    private const val KEY_CERT = "cert"
    private const val KEY_ACCEPTED = "accepted"
    private const val KEY_NEXT = "next"
    private const val KEY_TOKEN = "token"
    private const val KEY_REASON = "reason"
    private val PERMANENT_REJECTIONS = setOf(
        "stale_apk",
        "certificate_mismatch",
        "app_identity_mismatch",
        "caller_not_shell",
        "bad_nonce",
        "no_pending_nonce",
        "missing_package",
        "missing_cert",
        "missing_binder",
        "missing_token",
        "missing_next_nonce",
        "invalid_binder",
        "dead_binder",
        "identity_mismatch",
        "identity_security_error",
        "binder_process_mismatch",
    )
}