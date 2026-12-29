package com.anyshot.app.service

internal object ScreenshotPopupPolicy {
    private val systemUiHosts = setOf(
        "com.android.systemui", "com.huawei.systemui", "com.miui.systemui"
    )
    private val hosts = systemUiHosts + setOf(
        "com.oplus.screenshot", "com.coloros.screenshot", "com.samsung.android.app.smartcapture",
        "com.miui.screenshot", "com.vivo.screenshot", "com.motorola.screenshot"
    )
    const val DISMISS_BUTTON = "screenshot_dismiss_button"
    private val closeLabels = setOf("dismiss screenshot", "close screenshot")
    val closeIds = setOf(
        "screenshot_dismiss", DISMISS_BUTTON, "global_screenshot_dismiss",
        "global_screenshot_dismiss_button", "screenshot_close", "screenshot_close_button"
    )
    val previewIds = setOf(
        "screenshot_static", "screenshot_preview", "screenshot_shelf",
        "global_screenshot", "global_screenshot_preview", "screenshot_preview_container"
    )

    enum class Target { CLOSE, PREVIEW, IGNORE }

    fun accepts(pkg: String) = pkg in hosts

    fun isSystemUi(pkg: String) = pkg in systemUiHosts

    fun classify(pkg: String, resource: String?, description: CharSequence?): Target {
        if (!accepts(pkg)) return Target.IGNORE
        if (resource != null && !resource.startsWith("$pkg:id/")) return Target.IGNORE
        val id = resource?.substringAfter(":id/")
        return when {
            id in closeIds -> Target.CLOSE
            id in previewIds -> Target.PREVIEW
            id == null && description?.toString()?.trim()?.lowercase() in closeLabels -> Target.CLOSE
            else -> Target.IGNORE
        }
    }
}

/** Tracks real window-add events only. Repeated content updates must never rearm Back. */
internal class PreviewBackGuard {
    private val openings = mutableMapOf<Int, Long>()

    fun added(id: Int, time: Long) {
        openings.entries.removeAll { time - it.value > 500 }
        if (id >= 0) openings.putIfAbsent(id, time)
    }

    fun removed(id: Int) { openings.remove(id) }

    fun isFresh(id: Int, now: Long): Boolean {
        val opened = openings[id] ?: return false
        return now - opened in 0L..500L
    }

    fun hasFresh(now: Long): Boolean {
        openings.entries.removeAll { now - it.value > 500L }
        return openings.isNotEmpty()
    }

    fun claim(id: Int, now: Long, focused: Boolean, active: Boolean): Boolean {
        if (!focused || !active || !isFresh(id, now)) return false
        openings.remove(id)
        return true
    }
}
