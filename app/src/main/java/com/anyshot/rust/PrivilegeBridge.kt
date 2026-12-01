package com.anyshot.rust

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.io.File

/**
 * Hardened on-demand Root (su) & Shizuku (API 13.1.5) privilege helper.
 * - Zero idle battery: runs no background daemon or polling loop.
 * - Direct Shizuku permission popup via Shizuku.requestPermission() + appears in Shizuku Authorized Apps.
 * - Can dismiss the default SystemUI screenshot popup via Shizuku or Root without Accessibility enabled.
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

    /**
     * Triggers Shizuku's native Allow/Deny permission popup directly (or opens Shizuku if binder isn't started).
     */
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
        val cmds = listOf(
            "appops set $packageName MANAGE_EXTERNAL_STORAGE allow",
            "appops set $packageName SCHEDULE_EXACT_ALARM allow",
            "appops set $packageName SYSTEM_ALERT_WINDOW allow"
        )
        return cmds.all { execViaShizuku(it) }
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
        if (isShizukuActive(context) && execViaShizuku("rm -f -- '$canonical'")) {
            return !File(canonical).exists()
        }
        if (isRootAvailable() && execRoot("rm -f -- '$canonical'")) {
            return !File(canonical).exists()
        }
        return false
    }

    fun deleteFileSilentlyViaRoot(filePath: String): Boolean {
        if (filePath.isBlank() || !isRootAvailable()) return false
        val canonical = runCatching { File(filePath).canonicalPath }.getOrNull() ?: return false
        if (canonical.any { it in "\n\r\u0000;&|`$\"'" }) return false
        if (ALLOWED_ROOT_PREFIXES.none { canonical.startsWith(it) }) return false
        val ext = canonical.substringAfterLast('.', "").lowercase()
        if (ext !in ALLOWED_IMAGE_EXTS) return false
        return execRoot("rm -f -- '$canonical'") && !File(canonical).exists()
    }

    /**
     * Dismisses ONLY the Pixel/Android SystemUI screenshot preview card via Shizuku (no Accessibility needed!) or Root.
     */
    fun dismissPreviewSwipePrivileged(context: Context, x1: Int, y1: Int, x2: Int, y2: Int): Boolean {
        val sx1 = x1.coerceIn(0, 10000)
        val sy1 = y1.coerceIn(0, 10000)
        val sx2 = x2.coerceIn(0, 10000)
        val sy2 = y2.coerceIn(0, 10000)
        val cmd = "input swipe $sx1 $sy1 $sx2 $sy2 28"
        if (isShizukuActive(context)) {
            if (execViaShizuku(cmd)) return true
        }
        if (isRootAvailable()) {
            if (execRoot(cmd)) return true
        }
        return false
    }

    fun dismissPreviewSwipeViaRoot(x1: Int, y1: Int, x2: Int, y2: Int): Boolean {
        if (!isRootAvailable()) return false
        val sx1 = x1.coerceIn(0, 10000)
        val sy1 = y1.coerceIn(0, 10000)
        val sx2 = x2.coerceIn(0, 10000)
        val sy2 = y2.coerceIn(0, 10000)
        return execRoot("input swipe $sx1 $sy1 $sx2 $sy2 28")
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
