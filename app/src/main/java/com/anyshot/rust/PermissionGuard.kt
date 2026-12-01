package com.anyshot.rust

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.result.IntentSenderRequest
import androidx.core.content.ContextCompat

/**
 * Play-Safe permission & Android 13+ Restricted Settings helper.
 *
 * Avoids `MANAGE_EXTERNAL_STORAGE` by using scoped `READ_MEDIA_IMAGES` + `MediaStore.createTrashRequest`,
 * preventing Play Protect warnings and unnecessary restricted-permission friction.
 */
object PermissionGuard {

    fun requiredMediaPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasMediaPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, requiredMediaPermission()) ==
            PackageManager.PERMISSION_GRANTED

    fun canDrawOverlays(context: Context): Boolean =
        Settings.canDrawOverlays(context)

    /**
     * Play-Safe soft-delete via MediaStore.createTrashRequest (Android 11+ / API 30+).
     * Works without MANAGE_EXTERNAL_STORAGE.
     */
    fun buildPlaySafeTrashRequest(context: Context, uris: List<Uri>): IntentSenderRequest? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || uris.isEmpty()) return null
        val pendingIntent = MediaStore.createTrashRequest(context.contentResolver, uris, true)
        return IntentSenderRequest.Builder(pendingIntent.intentSender).build()
    }

    /**
     * Opens App Info so the user can tap (⋮ -> Allow restricted settings) ONLY if they opt into
     * optional sideloaded Accessibility features on Android 13+. Once granted on v3.0.0+,
     * all future in-place updates signed with the same persistent keystore preserve this grant.
     */
    fun openAppDetailsForRestrictedSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openOverlayPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
