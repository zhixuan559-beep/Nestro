/*
 * Launch command and certificate pinning for Nestro's Mika-compatible helper.
 * The nonce is returned separately so callers write it to the ADB exec stream,
 * never into process argv or logs.
 */
package app.nestro.phone.virtualdisplay.mika

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import java.security.MessageDigest

data class MikaHelperLaunchRequest(
    val command: String,
    val stdinLine: ByteArray,
    val statusPath: String,
    val logPath: String,
)

data class HelperDiagnosticPaths(
    val statusPath: String,
    val logPath: String,
)

object MikaHelperCommandFactory {
    private const val HELPER_MAIN_CLASS = "app.nestro.phone.virtualdisplay.mika.MikaHelperMain"

    fun create(context: Context): MikaHelperLaunchRequest {
        val app = context.applicationContext
        val packageName = app.packageName
        val apkPath = app.applicationInfo.sourceDir
            ?: error("Cannot locate installed base APK path")
        val classPath = buildClassPath(apkPath, app.applicationInfo.splitSourceDirs)
        val uid = Process.myUid()
        val certPin = certificatePin(app.packageManager, packageName)
            ?: error("Cannot read the installed app signing certificate")
        val nonce = MikaHelperHandoffProvider.issueLaunchNonce(app)
        val paths = helperDiagnosticPaths(packageName)
        val command = buildLaunchCommand(
            packageName = packageName,
            uid = uid,
            certPin = certPin,
            apkPath = apkPath,
            classPath = classPath,
            paths = paths,
        )
        return MikaHelperLaunchRequest(
            command = command,
            stdinLine = (nonce + "\n").toByteArray(Charsets.UTF_8),
            statusPath = paths.statusPath,
            logPath = paths.logPath,
        )
    }

    internal fun helperDiagnosticPaths(packageName: String): HelperDiagnosticPaths {
        val safe = packageName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "nestro" }
        return HelperDiagnosticPaths(
            statusPath = "/data/local/tmp/nestro_helper_${safe}.status",
            logPath = "/data/local/tmp/nestro_helper_${safe}.log",
        )
    }

    internal fun buildClassPath(sourceDir: String, splitSourceDirs: Array<String>?): String {
        val all = LinkedHashSet<String>()
        if (sourceDir.isNotBlank()) all += sourceDir
        splitSourceDirs?.forEach { split ->
            if (split.isNotBlank()) all += split
        }
        return all.joinToString(":")
    }

    internal fun buildLaunchCommand(
        packageName: String,
        uid: Int,
        certPin: String,
        apkPath: String,
        classPath: String,
        paths: HelperDiagnosticPaths,
    ): String {
        val processName = "$packageName:helper"
        // 同时设置 CLASSPATH 与 -Djava.class.path，并传入 statusPath 供助手记录阶段标记（绝不写入 nonce）。
        val helperArgs = "\"\$AP\" -Djava.class.path=" + quote(classPath) +
            " /system/bin --nice-name=" + quote(processName) + " " +
            HELPER_MAIN_CLASS + " " + quote(packageName) + " " + uid + " " +
            quote(certPin) + " " + quote(apkPath) + " " + quote(paths.statusPath)
        return "read n; export CLASSPATH=" + quote(classPath) +
            "; AP=/system/bin/app_process; [ -x \"\$AP\" ] || AP=app_process" +
            "; L=" + quote(paths.logPath) + "; S=" + quote(paths.statusPath) +
            "; (: > \"\$L\" && : > \"\$S\") 2>/dev/null || { L=/dev/null; S=/dev/null; }" +
            "; printf 'stage=shell_spawning\\n' > \"\$S\" 2>/dev/null" +
            "; (trap '' HUP; printf '%s\\n' \"\$n\" | (if command -v setsid >/dev/null 2>&1; then setsid " +
            helperArgs + "; else nohup " + helperArgs + "; fi) >> \"\$L\" 2>&1 &)" +
            "; printf 'LAUNCHED\\n'; read _"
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
        signatures.map { MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { b -> "%02x".format(b) } }
            .sorted().joinToString(",")
    }.getOrNull()

    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
}
