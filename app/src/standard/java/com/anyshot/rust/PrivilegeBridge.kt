package com.anyshot.rust

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Standard-edition no-op implementation of [PrivilegeBridge].
 * Contains zero `su` shell invocations, zero Shizuku binder references, and zero
 * privileged shell reflection so non-power users get a clean APK without root/Shizuku code.
 */
object PrivilegeBridge {
    const val SHIZUKU_PERMISSION_REQUEST_CODE = 4109

    private val _shizukuBinderState = MutableStateFlow(false)
    val shizukuBinderState: StateFlow<Boolean> = _shizukuBinderState.asStateFlow()

    fun registerShizukuLifecycle() = Unit

    fun registerShizukuPermissionResultListener(onResult: (granted: Boolean) -> Unit): () -> Unit = {}

    fun onShizukuBinderReceived() = Unit

    fun onShizukuBinderDead() = Unit

    fun invalidateRootCache() = Unit

    fun isRootSettingEnabled(context: Context): Boolean = false

    fun isShizukuSettingEnabled(context: Context): Boolean = false

    fun isShizukuEnabledAndActive(context: Context): Boolean = false

    fun isRootEnabledAndAvailable(context: Context): Boolean = false

    fun isRootAvailable(forceRecheck: Boolean = false): Boolean = false

    suspend fun checkRootAvailable(forceRecheck: Boolean = false): Boolean = false

    fun isShizukuInstalled(context: Context): Boolean = false

    fun isShizukuBinderAlive(): Boolean = false

    fun isShizukuActive(context: Context): Boolean = false

    fun requestShizukuPermission(context: Context): Boolean = false

    fun openShizukuApp(context: Context): Boolean = false

    fun grantSilentPermissionsViaShizuku(context: Context, packageName: String): Boolean = false

    fun grantSilentPermissionsViaRoot(packageName: String): Boolean = false

    fun deleteFileSilently(context: Context, filePath: String): Boolean = false

    fun captureScreenSilentlyViaPrivilege(context: Context, outFile: File): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun dismissSystemScreenshotPopupPrivileged(context: Context): Boolean = false
}
