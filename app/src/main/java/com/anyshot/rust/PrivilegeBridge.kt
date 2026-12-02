package com.anyshot.rust

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.service.ScreenshotPopupSuppressorService
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Hardened on-demand Root (su) & Shizuku (API 13.1.5) privilege helper.
 * - Strictly opt-in: when useRootAccess or useShizukuAccess is disabled in Settings,
 *   ZERO su processes or Shizuku binder calls are ever executed (0% battery, zero errors).
 * - Grants ACCESS_RESTRICTED_SETTINGS along with MANAGE_EXTERNAL_STORAGE / SCHEDULE_EXACT_ALARM /
 *   SYSTEM_ALERT_WINDOW so sideloaded updates never re-trigger Restricted Settings friction.
 */
object PrivilegeBridge {
    private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
    const val SHIZUKU_PERMISSION_REQUEST_CODE = 4109
    private val SAFE_PKG_REGEX = Regex("^[a-zA-Z0-9._]{3,128}$")
    private val ALLOWED_IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp")
    private val BASE_ALLOWED_ROOT_PREFIXES = listOf(
        "/storage/emulated/",
        "/sdcard/"
    )

    private fun isAllowedPrivilegedPath(context: Context, canonical: String): Boolean {
        if (BASE_ALLOWED_ROOT_PREFIXES.any { canonical.startsWith(it) }) return true
        val appDataCanonical = runCatching { File(context.applicationInfo.dataDir).canonicalPath }.getOrNull()
        if (!appDataCanonical.isNullOrBlank()) {
            val prefix = if (appDataCanonical.endsWith("/")) appDataCanonical else "$appDataCanonical/"
            if (canonical.startsWith(prefix)) return true
        }
        return false
    }

    @Volatile
    private var cachedRootAvailable: Boolean? = null

    @Volatile
    private var lastPrivilegedSwipeMs: Long = 0L

    fun isRootSettingEnabled(context: Context): Boolean {
        val app = context.applicationContext as? ScreenshotApplication ?: return false
        return app.userPreferences.settings.value.useRootAccess
    }

    fun isShizukuSettingEnabled(context: Context): Boolean {
        val app = context.applicationContext as? ScreenshotApplication ?: return false
        return app.userPreferences.settings.value.useShizukuAccess
    }

    fun isShizukuEnabledAndActive(context: Context): Boolean {
        if (!isShizukuSettingEnabled(context)) return false
        return isShizukuActive(context)
    }

    fun isRootEnabledAndAvailable(context: Context): Boolean {
        if (!isRootSettingEnabled(context)) return false
        return isRootAvailable()
    }

    fun isRootAvailable(forceRecheck: Boolean = false): Boolean {
        if (!forceRecheck) cachedRootAvailable?.let { return it }
        val available = runCatching {
            val out = execRootOutput("id", timeoutMs = 4_000L)
            out.contains("uid=0")
        }.getOrDefault(false)
        cachedRootAvailable = available
        return available
    }

    fun isShizukuInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(SHIZUKU_PKG, 0)
        true
    }.getOrDefault(false)

    fun isShizukuBinderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun isShizukuActive(context: Context): Boolean {
        if (!isShizukuInstalled(context)) return false
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            runCatching { ShizukuProvider.requestBinderForNonProviderProcess(context.applicationContext) }
            return false
        }
        return runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun requestShizukuPermission(context: Context): Boolean {
        if (isShizukuBinderAlive()) {
            if (runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)) {
                return true
            }
            return runCatching {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
                true
            }.getOrDefault(false)
        }
        return openShizukuApp(context)
    }

    fun openShizukuApp(context: Context): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PKG)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun grantSilentPermissionsViaShizuku(context: Context, packageName: String): Boolean {
        if (!SAFE_PKG_REGEX.matches(packageName) || !isShizukuActive(context)) return false
        val coreCmds = listOf(
            "appops set $packageName MANAGE_EXTERNAL_STORAGE allow",
            "appops set $packageName SCHEDULE_EXACT_ALARM allow",
            "appops set $packageName SYSTEM_ALERT_WINDOW allow"
        )
        val coreOk = coreCmds.all { execViaShizuku(it) }
        // Lift Android 13-16 Restricted Settings best-effort so Accessibility/permissions never prompt repeatedly
        execViaShizuku("appops set $packageName ACCESS_RESTRICTED_SETTINGS allow")
        execViaShizuku("cmd appops set --uid $packageName ACCESS_RESTRICTED_SETTINGS allow")
        // Safely enable lightweight Accessibility overlay host so floating bar renders over Settings, Quick Settings & Lock Screen
        enableAccessibilityServiceSafely(packageName, useRoot = false)
        return coreOk
    }

    fun grantSilentPermissionsViaRoot(packageName: String): Boolean {
        if (!SAFE_PKG_REGEX.matches(packageName)) return false
        if (!isRootAvailable(forceRecheck = true)) return false
        val commands = listOf(
            "appops set $packageName MANAGE_EXTERNAL_STORAGE allow",
            "appops set $packageName SCHEDULE_EXACT_ALARM allow",
            "appops set $packageName SYSTEM_ALERT_WINDOW allow"
        )
        var ok = true
        for (c in commands) {
            if (!execRoot(c)) ok = false
        }
        // Best-effort lift Restricted Settings on Android 13-16
        execRoot("appops set $packageName ACCESS_RESTRICTED_SETTINGS allow")
        execRoot("cmd appops set --uid $packageName ACCESS_RESTRICTED_SETTINGS allow")
        enableAccessibilityServiceSafely(packageName, useRoot = true)
        return ok
    }

    fun deleteFileSilently(context: Context, filePath: String): Boolean {
        if (filePath.isBlank()) return false
        val canonical = runCatching { File(filePath).canonicalPath }.getOrNull() ?: return false
        if (canonical.any { it in "\n\r\u0000;&|`$\"'" }) return false
        if (!isAllowedPrivilegedPath(context, canonical)) return false
        val ext = canonical.substringAfterLast('.', "").lowercase()
        if (ext !in ALLOWED_IMAGE_EXTS) return false
        if (isShizukuEnabledAndActive(context) && execViaShizuku("rm -f -- '$canonical'")) {
            return !File(canonical).exists()
        }
        if (isRootEnabledAndAvailable(context) && execRoot("rm -f -- '$canonical'")) {
            return !File(canonical).exists()
        }
        return false
    }

    fun captureScreenSilentlyViaPrivilege(context: Context, outFile: File): Boolean {
        val canonical = runCatching { outFile.canonicalPath }.getOrNull() ?: return false
        if (canonical.any { it in "\n\r\u0000;&|`$\"'" }) return false
        if (!isAllowedPrivilegedPath(context, canonical)) return false
        if (isShizukuEnabledAndActive(context) && execViaShizuku("screencap -p '$canonical'")) {
            return outFile.exists() && outFile.length() > 0L
        }
        if (isRootEnabledAndAvailable(context) && execRoot("screencap -p '$canonical'")) {
            return outFile.exists() && outFile.length() > 0L
        }
        return false
    }

    private fun enableAccessibilityServiceSafely(packageName: String, useRoot: Boolean) {
        val fullSvc = ComponentName(packageName, ScreenshotPopupSuppressorService::class.java.name).flattenToString()
        val shortSvc = "$packageName/.service.ScreenshotPopupSuppressorService"
        val (readOk, rawCur) = if (useRoot) {
            execRootOutputResult("settings get secure enabled_accessibility_services", timeoutMs = 4_000L)
        } else {
            execViaShizukuOutputResult("settings get secure enabled_accessibility_services", timeoutMs = 4_000L)
        }
        // CRITICAL: Never overwrite enabled_accessibility_services if reading it failed/timed out!
        if (!readOk) return
        val cur = rawCur.trim()
        if (cur.contains(fullSvc) || cur.contains(shortSvc)) {
            if (useRoot) execRoot("settings put secure accessibility_enabled 1")
            else execViaShizuku("settings put secure accessibility_enabled 1")
            return
        }
        val cleanCur = cur.filter { it.isLetterOrDigit() || it in "._/:$-" }
        val next = if (cleanCur.isBlank() || cleanCur == "null") fullSvc else "$cleanCur:$fullSvc"
        if (useRoot) {
            execRoot("settings put secure accessibility_enabled 1")
            execRoot("settings put secure enabled_accessibility_services '$next'")
        } else {
            execViaShizuku("settings put secure accessibility_enabled 1")
            execViaShizuku("settings put secure enabled_accessibility_services '$next'")
        }
    }

    /**
     * Dismisses stock SystemUI ScreenshotUI / ScreenshotShelf via pure IPC
     * (`ACTION_CLOSE_SYSTEM_DIALOGS` targeted strictly to `com.android.systemui`).
     * Zero touch injection = zero stray clicks or swipes on underlying apps.
     * Falls back cleanly from Root -> Shizuku if Root is enabled but unavailable.
     */
    fun dismissSystemScreenshotPopupPrivileged(context: Context): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastPrivilegedSwipeMs < 900L) return false

        val rootEnabled = isRootSettingEnabled(context)
        val shizukuEnabled = isShizukuSettingEnabled(context)
        if (!rootEnabled && !shizukuEnabled) return false

        val cmd = "am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS -p com.android.systemui"
        if (rootEnabled && isRootAvailable() && execRoot(cmd, timeoutMs = 2_000L)) {
            lastPrivilegedSwipeMs = System.currentTimeMillis()
            return true
        }
        if (shizukuEnabled && isShizukuActive(context) && execViaShizuku(cmd, timeoutMs = 2_000L)) {
            lastPrivilegedSwipeMs = System.currentTimeMillis()
            return true
        }
        return false
    }

    private fun awaitProcess(proc: Process, timeoutMs: Long, captureStdout: Boolean): Pair<Boolean, String> {
        val stdoutBuf = StringBuilder()
        val outThread = Thread {
            runCatching {
                proc.inputStream.bufferedReader().use { reader ->
                    if (captureStdout) {
                        stdoutBuf.append(reader.readText())
                    } else {
                        val buf = CharArray(1024)
                        while (reader.read(buf) != -1) { /* drain */ }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        val errThread = Thread {
            runCatching {
                proc.errorStream.bufferedReader().use { reader ->
                    val buf = CharArray(1024)
                    while (reader.read(buf) != -1) { /* drain */ }
                }
            }
        }.apply { isDaemon = true; start() }

        val finished = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        } else {
            val deadline = System.currentTimeMillis() + timeoutMs
            var done = false
            while (System.currentTimeMillis() < deadline) {
                try {
                    proc.exitValue()
                    done = true
                    break
                } catch (_: IllegalThreadStateException) {
                    Thread.sleep(25L)
                }
            }
            done
        }

        if (!finished) {
            runCatching { proc.destroyForcibly() }
            runCatching { outThread.join(200L) }
            runCatching { errThread.join(200L) }
            return false to ""
        }
        runCatching { outThread.join(500L) }
        runCatching { errThread.join(500L) }
        val exitOk = runCatching { proc.exitValue() == 0 }.getOrDefault(false)
        return exitOk to stdoutBuf.toString()
    }

    private val shizukuNewProcessMethod by lazy {
        runCatching {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            ).apply { isAccessible = true }
        }.getOrNull()
    }

    private fun execViaShizuku(cmd: String, timeoutMs: Long = 8_000L): Boolean = runCatching {
        val method = shizukuNewProcessMethod ?: return false
        val proc = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        awaitProcess(proc, timeoutMs, captureStdout = false).first
    }.getOrDefault(false)

    private fun execViaShizukuOutputResult(cmd: String, timeoutMs: Long = 4_000L): Pair<Boolean, String> = runCatching {
        val method = shizukuNewProcessMethod ?: return false to ""
        val proc = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        awaitProcess(proc, timeoutMs, captureStdout = true)
    }.getOrDefault(false to "")

    private fun execRoot(cmd: String, timeoutMs: Long = 8_000L): Boolean = runCatching {
        val proc = ProcessBuilder("su", "-c", cmd).start()
        awaitProcess(proc, timeoutMs, captureStdout = false).first
    }.getOrDefault(false)

    private fun execRootOutputResult(cmd: String, timeoutMs: Long = 8_000L): Pair<Boolean, String> = runCatching {
        val proc = ProcessBuilder("su", "-c", cmd).start()
        awaitProcess(proc, timeoutMs, captureStdout = true)
    }.getOrDefault(false to "")

    private fun execRootOutput(cmd: String, timeoutMs: Long = 8_000L): String {
        val (ok, out) = execRootOutputResult(cmd, timeoutMs)
        return if (ok) out else ""
    }
}
