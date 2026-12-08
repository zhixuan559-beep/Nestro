/*
 * Nestro handoff endpoint for the Mika-compatible shell helper.
 * Accepts only uid 2000 and verifies Binder identity, installed APK path,
 * signing-certificate pin and a one-use nonce before retaining the Binder.
 */
package app.nestro.phone.virtualdisplay.mika

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Process
import android.util.Log
import com.wangzan101.mika.shell.IMikaShell
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * 助手握手一次性口令环（纯逻辑，可 JVM 单测）：
 * - 保留当前已连接助手的轮换 sessionNonce（供应用进程重启后已存活助手重附）；
 * - 维护有界滑动窗口 pendingLaunches（最多 6 条、TTL 120s），使慢启动的在途助手
 *   不会被下一次重试新发的 launch nonce 误杀为 bad_nonce；
 * - 任一有效口令握手通过后立即作废全部待用 launch nonce，防止并发重放。
 */
internal class PendingNonceRing(
    private val maxPending: Int = MAX_PENDING_LAUNCH_NONCES,
    private val ttlMs: Long = PENDING_LAUNCH_NONCE_TTL_MS,
) {
    data class PendingLaunch(val nonce: String, val issuedAtMs: Long)

    sealed interface VerifyResult {
        data object Accepted : VerifyResult
        data object NoPendingNonce : VerifyResult
        data object BadNonce : VerifyResult
    }

    private var sessionNonce: String? = null
    private val pendingLaunches = ArrayDeque<PendingLaunch>()

    fun loadFrom(encoded: String?, legacySingleNonce: String?, nowMs: Long) {
        sessionNonce = null
        pendingLaunches.clear()
        if (!encoded.isNullOrBlank()) {
            encoded.lineSequence().forEach { line ->
                when {
                    line.startsWith("S:") -> {
                        val value = line.removePrefix("S:").trim()
                        if (value.isNotBlank()) sessionNonce = value
                    }
                    line.startsWith("P:") -> {
                        val rest = line.removePrefix("P:")
                        val sep = rest.indexOf(':')
                        if (sep > 0) {
                            val ts = rest.substring(0, sep).toLongOrNull()
                            val value = rest.substring(sep + 1).trim()
                            if (ts != null && value.isNotBlank() && !isExpired(ts, nowMs)) {
                                pendingLaunches.addLast(PendingLaunch(value, ts))
                            }
                        }
                    }
                }
            }
            trimToCapacity()
            return
        }
        if (!legacySingleNonce.isNullOrBlank()) {
            sessionNonce = legacySingleNonce
        }
    }

    fun issueLaunch(nonce: String, nowMs: Long) {
        pruneExpired(nowMs)
        pendingLaunches.addLast(PendingLaunch(nonce, nowMs))
        trimToCapacity()
    }

    fun verifyCandidate(presented: String?, nowMs: Long): VerifyResult {
        pruneExpired(nowMs)
        if (sessionNonce == null && pendingLaunches.isEmpty()) return VerifyResult.NoPendingNonce
        val candidate = presented.orEmpty()
        if (candidate.isEmpty()) return VerifyResult.BadNonce
        val candidateBytes = candidate.toByteArray(Charsets.UTF_8)
        var matched = false
        sessionNonce?.let { expected ->
            if (MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), candidateBytes)) {
                matched = true
            }
        }
        for (entry in pendingLaunches) {
            if (MessageDigest.isEqual(entry.nonce.toByteArray(Charsets.UTF_8), candidateBytes)) {
                matched = true
            }
        }
        return if (matched) VerifyResult.Accepted else VerifyResult.BadNonce
    }

    fun previewAcceptEncoded(nextSessionNonce: String, nowMs: Long): String {
        val copy = PendingNonceRing(maxPending, ttlMs)
        copy.sessionNonce = nextSessionNonce
        return copy.encode(nowMs)
    }

    fun commitAccept(nextSessionNonce: String, nowMs: Long) {
        pendingLaunches.clear()
        sessionNonce = nextSessionNonce
        pruneExpired(nowMs)
    }

    fun clearAll() {
        sessionNonce = null
        pendingLaunches.clear()
    }

    fun encode(nowMs: Long): String {
        pruneExpired(nowMs)
        val lines = ArrayList<String>(1 + pendingLaunches.size)
        sessionNonce?.let { lines += "S:$it" }
        pendingLaunches.forEach { lines += "P:${it.issuedAtMs}:${it.nonce}" }
        return lines.joinToString("\n")
    }

    internal fun pendingCount(nowMs: Long): Int {
        pruneExpired(nowMs)
        return pendingLaunches.size
    }

    internal fun activeSessionNonce(): String? = sessionNonce

    private fun pruneExpired(nowMs: Long) {
        while (pendingLaunches.isNotEmpty() && isExpired(pendingLaunches.first().issuedAtMs, nowMs)) {
            pendingLaunches.removeFirst()
        }
    }

    private fun trimToCapacity() {
        while (pendingLaunches.size > maxPending) {
            pendingLaunches.removeFirst()
        }
    }

    private fun isExpired(issuedAtMs: Long, nowMs: Long): Boolean =
        nowMs - issuedAtMs > ttlMs || issuedAtMs > nowMs + ttlMs

    companion object {
        const val MAX_PENDING_LAUNCH_NONCES = 6
        const val PENDING_LAUNCH_NONCE_TTL_MS = 120_000L
    }
}

class MikaHelperHandoffProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != METHOD_ATTACH) return Bundle().apply { putBoolean(KEY_ACCEPTED, false) }
        val ctx = context?.applicationContext ?: return null
        val callerUid = Binder.getCallingUid()
        val callerPid = Binder.getCallingPid()
        if (callerUid != SHELL_UID) return reject("caller_not_shell")
        val packageName = extras?.getString(KEY_PACKAGE) ?: return reject("missing_package")
        val appUid = extras.getInt(KEY_APP_UID, -1)
        val expectedCert = extras.getString(KEY_CERT) ?: return reject("missing_cert")
        val helperApk = extras.getString(KEY_APK)
        val nonce = extras.getString(KEY_NONCE)
        val binder = extras.getBinder(KEY_BINDER) ?: return reject("missing_binder")
        if (packageName != ctx.packageName || appUid != Process.myUid()) return reject("app_identity_mismatch")
        if (helperApk != ctx.applicationInfo.sourceDir) return reject("stale_apk")
        if (certificatePin(ctx.packageManager, packageName) != expectedCert) return reject("certificate_mismatch")
        val shell = IMikaShell.Stub.asInterface(binder) ?: return reject("invalid_binder")
        val identity = runCatching { shell.identity() }.getOrElse { err ->
            Log.w(TAG, "shell.identity() failed during handoff: ${err.javaClass.simpleName}", err)
            val reason = when (err) {
                is DeadObjectException -> "dead_binder"
                is SecurityException -> "identity_security_error"
                else -> "identity_unavailable"
            }
            return reject(reason)
        }
        if (identity.size < 2 || identity[0] != callerUid || identity[1] != callerPid) {
            return reject("binder_process_mismatch")
        }
        synchronized(lock) {
            val nowMs = System.currentTimeMillis()
            val prefs = ctx.getSharedPreferences(PREFS, 0)
            val ring = loadRingLocked(prefs, nowMs)
            when (ring.verifyCandidate(nonce, nowMs)) {
                PendingNonceRing.VerifyResult.NoPendingNonce -> return reject("no_pending_nonce")
                PendingNonceRing.VerifyResult.BadNonce -> return reject("bad_nonce")
                PendingNonceRing.VerifyResult.Accepted -> Unit
            }
            val deathRecipient = IBinder.DeathRecipient {
                val cleared = synchronized(lock) {
                    if (_shell.value?.asBinder() === binder) {
                        _shell.value = null
                        true
                    } else {
                        false
                    }
                }
                if (cleared) {
                    shellDropListeners.forEach { listener -> runCatching { listener() } }
                }
            }
            val linked = runCatching { binder.linkToDeath(deathRecipient, 0); true }.getOrDefault(false)
            if (!linked) return reject("dead_binder")
            val next = randomNonce()
            val nextEncoded = ring.previewAcceptEncoded(next, nowMs)
            val persisted = prefs.edit()
                .putString(KEY_NONCE_RING, nextEncoded)
                .putString(KEY_NONCE_STORE, next)
                .commit()
            if (!persisted) {
                runCatching { binder.unlinkToDeath(deathRecipient, 0) }
                return reject("nonce_rotation_persist_failed")
            }
            ring.commitAccept(next, nowMs)
            lastRejectionReason = null
            _shell.value = shell
            return Bundle().apply {
                putBoolean(KEY_ACCEPTED, true)
                putString(KEY_NEXT, next)
                putBinder(KEY_TOKEN, appProcessToken)
            }
        }
    }

    private fun reject(reason: String) = Bundle().apply {
        Log.w(TAG, "helper handoff rejected: " + reason)
        val activeBinder = _shell.value?.asBinder()
        val hasLiveShell = activeBinder != null && activeBinder.isBinderAlive
        if (!hasLiveShell) {
            lastRejectionReason = reason
            lastRejectionSeq.incrementAndGet()
        }
        putBoolean(KEY_ACCEPTED, false)
        putString(KEY_REASON, reason)
    }

    private fun certificatePin(pm: PackageManager, packageName: String): String? = runCatching {
        val info = if (android.os.Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        }
        val signatures = if (android.os.Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { it.toByteArray() }
        } ?: return null
        signatures.map { bytes ->
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        }.sorted().joinToString(",")
    }.getOrNull()

    companion object {
        private const val TAG = "NestroMikaHandoff"
        private const val SHELL_UID = 2000
        private const val METHOD_ATTACH = "attach"
        private const val PREFS = "nestro_mika_helper"
        private const val KEY_NONCE_STORE = "nonce"
        private const val KEY_NONCE_RING = "nonce_ring_v1"
        private const val KEY_ACCEPTED = "accepted"
        private const val KEY_NEXT = "next"
        private const val KEY_TOKEN = "token"
        private const val KEY_REASON = "reason"
        private const val KEY_NONCE = "nonce"
        private const val KEY_BINDER = "binder"
        private const val KEY_APK = "apk"
        private const val KEY_PACKAGE = "package"
        private const val KEY_APP_UID = "appUid"
        private const val KEY_CERT = "cert"
        private val lock = Any()
        private val appProcessToken = Binder()
        private val nonceRing = PendingNonceRing()
        private val _shell = MutableStateFlow<IMikaShell?>(null)
        val shell: StateFlow<IMikaShell?> = _shell.asStateFlow()
        private val shellDropListeners = CopyOnWriteArrayList<() -> Unit>()
        private val lastRejectionSeq = AtomicLong(0L)

        @Volatile
        var lastRejectionReason: String? = null
            private set

        internal fun currentRejectionSeq(): Long = lastRejectionSeq.get()

        fun registerShellDropListener(listener: () -> Unit) {
            shellDropListeners += listener
        }

        fun forceClearStaleBinder(expected: IMikaShell? = null) {
            synchronized(lock) {
                if (expected == null || _shell.value === expected) {
                    _shell.value = null
                }
            }
        }

        fun issueLaunchNonce(context: android.content.Context): String = synchronized(lock) {
            lastRejectionReason = null
            val nowMs = System.currentTimeMillis()
            val prefs = context.applicationContext.getSharedPreferences(PREFS, 0)
            val ring = loadRingLocked(prefs, nowMs)
            val nonce = randomNonce()
            ring.issueLaunch(nonce, nowMs)
            check(
                prefs.edit()
                    .putString(KEY_NONCE_RING, ring.encode(nowMs))
                    .putString(KEY_NONCE_STORE, nonce)
                    .commit()
            ) { "Unable to persist helper launch nonce" }
            nonce
        }

        fun clearAllNonces(context: android.content.Context) {
            synchronized(lock) {
                lastRejectionReason = null
                nonceRing.clearAll()
                context.applicationContext.getSharedPreferences(PREFS, 0).edit()
                    .remove(KEY_NONCE_RING)
                    .remove(KEY_NONCE_STORE)
                    .commit()
            }
        }

        private fun loadRingLocked(
            prefs: android.content.SharedPreferences,
            nowMs: Long,
        ): PendingNonceRing {
            val encoded = prefs.getString(KEY_NONCE_RING, null)
            val legacy = prefs.getString(KEY_NONCE_STORE, null)
            nonceRing.loadFrom(encoded, legacy, nowMs)
            return nonceRing
        }

        private fun randomNonce(): String = ByteArray(32).also(SecureRandom()::nextBytes)
            .joinToString("") { "%02x".format(it) }
    }
}
