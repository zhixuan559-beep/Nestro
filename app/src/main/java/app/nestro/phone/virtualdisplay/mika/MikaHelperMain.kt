/*
 * Nestro shell-UID helper entry, adapted from Mika's HelperProcess handoff model.
 * Mika: https://github.com/wangzan101/Mika (Apache-2.0).
 */
package app.nestro.phone.virtualdisplay.mika

import android.net.Uri
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import com.wangzan101.mika.shell.IMikaShell
import java.io.InputStream
import java.io.File
import java.io.InputStreamReader
import java.io.BufferedReader
import java.util.concurrent.CountDownLatch
import kotlin.system.exitProcess

object MikaHelperMain {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 4) exitProcess(2)
        val packageName = args[0]
        val appUid = args[1].toIntOrNull() ?: exitProcess(2)
        val certificatePin = args[2]
        val helperApkPath = args[3]
        val stdin = System::class.java.getField("in").get(null) as InputStream
        val nonce = runCatching { BufferedReader(InputStreamReader(stdin)).readLine()?.trim() }.getOrNull()
        runCatching { stdin.close() }
        if (nonce.isNullOrBlank() || Process.myUid() != MikaShellContext.SHELL_UID) exitProcess(2)

        Looper.prepareMainLooper()
        val shellContext = MikaShellContext.create()
        val service = MikaVirtualDisplayService(appUid)
        val worker = HandlerThread("nestro-mika-helper").apply { start() }
        Handler(worker.looper).post {
            var nextNonce: String? = nonce
            var retryDelay = RETRY_MS
            while (true) {
                when (val attempt = attach(shellContext, packageName, appUid, certificatePin, helperApkPath, service, nextNonce)) {
                    is AttachAttempt.Rejected -> {
                        if (attempt.reason in PERMANENT_REJECTIONS) {
                            Log.w(TAG, "helper exiting on permanent handoff rejection: " + attempt.reason)
                            exitProcess(0)
                        }
                        Thread.sleep(retryDelay)
                        retryDelay = (retryDelay * 2).coerceAtMost(MAX_RETRY_MS)
                        continue
                    }
                    is AttachAttempt.Accepted -> {
                        nextNonce = attempt.nextNonce
                        retryDelay = RETRY_MS
                        killOtherInstances(packageName)
                        val died = CountDownLatch(1)
                        try {
                            attempt.token.linkToDeath({ died.countDown() }, 0)
                            died.await()
                        } catch (_: Throwable) {
                            // App process death is the expected signal to release virtual displays.
                        }
                        runCatching { service.releaseAll() }
                        if (shouldExitForStoppedOrMissingApp(shellContext, packageName)) exitProcess(0)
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

    private fun attach(
        context: android.content.Context,
        packageName: String,
        appUid: Int,
        certificatePin: String,
        helperApkPath: String,
        service: IMikaShell,
        nonce: String?,
    ): AttachAttempt {
        return try {
            val identity = service.identity()
            if (identity.size < 2 || identity[0] != Process.myUid() || identity[1] != Process.myPid()) {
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
            val result = context.contentResolver.call(
                Uri.parse("content://$packageName.helper"), METHOD_ATTACH, null, extras
            ) ?: return AttachAttempt.Rejected(null)
            if (!result.getBoolean(KEY_ACCEPTED, false)) {
                val reason = result.getString(KEY_REASON)
                Log.w(TAG, "helper handoff rejected: " + (reason ?: "unknown"))
                return AttachAttempt.Rejected(reason)
            }
            val token = result.getBinder(KEY_TOKEN) ?: return AttachAttempt.Rejected("missing_token")
            val next = result.getString(KEY_NEXT)?.takeIf { it.isNotBlank() }
                ?: return AttachAttempt.Rejected("missing_next_nonce")
            AttachAttempt.Accepted(token, next)
        } catch (t: Throwable) {
            Log.w(TAG, "helper handoff retry: " + t.javaClass.simpleName)
            AttachAttempt.Rejected(null)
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
        val expectedName = "$packageName:helper"
        File("/proc").listFiles()?.forEach { entry ->
            val pid = entry.name.toIntOrNull() ?: return@forEach
            if (pid == currentPid) return@forEach
            val command = runCatching { File(entry, "cmdline").readBytes() }.getOrNull() ?: return@forEach
            val processName = String(command.takeWhile { it != 0.toByte() }.toByteArray())
            val fullCmdline = String(command).replace('\u0000', ' ')
            val isSameHelper = processName == expectedName ||
                (fullCmdline.contains("MikaHelperMain") && fullCmdline.contains(packageName))
            if (isSameHelper) runCatching { Process.killProcess(pid) }
        }
    }

    private const val TAG = "NestroMikaHelper"
    private const val RETRY_MS = 1_000L
    private const val MAX_RETRY_MS = 30_000L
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
    )
}