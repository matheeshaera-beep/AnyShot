package com.anyshot.xposed

/**
 * Plain runtime status holder with ZERO Xposed API references.
 * Safe to load in the AnyShot app process even when LSPosed is not installed or
 * not enabled for AnyShot. [SystemUiScreenshotHook] hooks [isHookActive] to return
 * true when LSPosed loads this module into the AnyShot process.
 */
object XposedHookStatus {
    @JvmStatic
    fun isHookActive(): Boolean = false
}
