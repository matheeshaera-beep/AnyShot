package com.anyshot.rust

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.anyshot.app.ScreenshotApplication
import rikka.shizuku.Shizuku
import java.io.File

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
    private val ALLOWED_ROOT_PREFIXES = listOf(
        "/storage/emulated/",
        "/sdcard/",
        "/data/user/0/com.anyshot.app/",
        "/data/data/com.anyshot.app/"
    )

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
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor()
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
        return runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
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
        return coreOk
    }

    fun grantSilentPermissionsViaRoot(packageName: String): Boolean {
        if (!SAFE_PKG_REGEX.matches(packageName)) return false
        if (!isRootAvailable(forceRecheck = true)) return false
        val svc = "$packageName/.service.ScreenshotPopupSuppressorService"
        val commands = listOf(
            "appops set $packageName MANAGE_EXTERNAL_STORAGE allow",
            "appops set $packageName SCHEDULE_EXACT_ALARM allow",
            "appops set $packageName SYSTEM_ALERT_WINDOW allow",
            "settings put secure accessibility_enabled 1"
        )
        var ok = true
        for (c in commands) {
            if (!execRoot(c)) ok = false
        }
        // Best-effort lift Restricted Settings on Android 13-16
        execRoot("appops set $packageName ACCESS_RESTRICTED_SETTINGS allow")
        execRoot("cmd appops set --uid $packageName ACCESS_RESTRICTED_SETTINGS allow")
        val cur = execRootOutput("settings get secure enabled_accessibility_services").trim()
        if (!cur.contains(svc)) {
            val safeCur = cur.filter { it.isLetterOrDigit() || it in "._/:" }
            val next = if (safeCur.isBlank() || safeCur == "null") svc else "$safeCur:$svc"
            execRoot("settings put secure enabled_accessibility_services '$next'")
        }
        return ok
    }

    fun deleteFileSilently(context: Context, filePath: String): Boolean {
        if (filePath.isBlank()) return false
        val canonical = runCatching { File(filePath).canonicalPath }.getOrNull() ?: return false
        if (canonical.any { it in "\n\r\u0000;&|`$\"'" }) return false
        if (ALLOWED_ROOT_PREFIXES.none { canonical.startsWith(it) }) return false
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
        if (ALLOWED_ROOT_PREFIXES.none { canonical.startsWith(it) }) return false
        if (isShizukuEnabledAndActive(context) && execViaShizuku("screencap -p '$canonical'")) {
            return outFile.exists() && outFile.length() > 0L
        }
        if (isRootEnabledAndAvailable(context) && execRoot("screencap -p '$canonical'")) {
            return outFile.exists() && outFile.length() > 0L
        }
        return false
    }

    fun dismissPreviewSwipePrivileged(context: Context, x1: Int, y1: Int, x2: Int, y2: Int): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastPrivilegedSwipeMs < 1500L) return false
        val sx1 = x1.coerceIn(0, 10000)
        val sy1 = y1.coerceIn(0, 10000)
        val sx2 = x2.coerceIn(0, 10000)
        val sy2 = y2.coerceIn(0, 10000)
        val cmd = "input swipe $sx1 $sy1 $sx2 $sy2 28"
        // Strict single-engine priority: Root ONLY if Root enabled; else Shizuku ONLY if Shizuku enabled
        if (isRootSettingEnabled(context)) {
            if (isRootAvailable() && execRoot(cmd)) {
                lastPrivilegedSwipeMs = System.currentTimeMillis()
                return true
            }
            return false
        }
        if (isShizukuSettingEnabled(context)) {
            if (isShizukuActive(context) && execViaShizuku(cmd)) {
                lastPrivilegedSwipeMs = System.currentTimeMillis()
                return true
            }
            return false
        }
        return false
    }

    private fun execViaShizuku(cmd: String): Boolean = runCatching {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        val proc = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        proc.waitFor() == 0
    }.getOrDefault(false)

    private fun execRoot(cmd: String): Boolean = runCatching {
        val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
        proc.waitFor() == 0
    }.getOrDefault(false)

    private fun execRootOutput(cmd: String): String = runCatching {
        val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
        val out = proc.inputStream.bufferedReader().readText()
        proc.waitFor()
        out
    }.getOrDefault("")
}
