package com.anyshot.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.DeletionOutcome
import com.anyshot.app.data.PendingMediaOperation
import com.anyshot.app.service.ZeroBatteryEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lightweight translucent host that presents Android 11+ MediaStore trash/delete
 * confirmation dialogs triggered from non-Activity contexts (such as the Floating HUD),
 * then removes itself cleanly from Recents without interrupting the foreground app.
 */
class MediaConfirmationActivity : ComponentActivity() {

    private var screenshotIds: List<Long> = emptyList()
    private var operation: PendingMediaOperation? = null
    private var retentionDays: Int = 0

    private val confirmLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val approved = result.resultCode == Activity.RESULT_OK
        finalizeOutcome(approved)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sender: IntentSender? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_INTENT_SENDER, IntentSender::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_INTENT_SENDER)
        }
        screenshotIds = intent.getLongArrayExtra(EXTRA_SCREENSHOT_IDS)?.toList().orEmpty()
        operation = intent.getStringExtra(EXTRA_OPERATION)?.let { name ->
            runCatching { PendingMediaOperation.valueOf(name) }.getOrNull()
        }
        retentionDays = intent.getIntExtra(EXTRA_RETENTION_DAYS, 0)

        if (sender == null || screenshotIds.isEmpty() || operation == null) {
            finishCleanly()
            return
        }

        if (savedInstanceState == null) {
            runCatching {
                confirmLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }.onFailure {
                finishCleanly()
            }
        }
    }

    private fun finalizeOutcome(approved: Boolean) {
        val op = operation
        val ids = screenshotIds
        if (!approved || op == null || ids.isEmpty()) {
            finishCleanly()
            return
        }
        val app = application as ScreenshotApplication
        lifecycleScope.launch(Dispatchers.IO) {
            val toastText = when (op) {
                PendingMediaOperation.TRASH -> {
                    app.repository.markTrashedAfterConfirmation(ids, retentionDays)
                    val purgeAt = System.currentTimeMillis() + retentionDays.coerceAtLeast(1).toLong() * 86_400_000L
                    ids.forEach { id ->
                        ZeroBatteryEngine.scheduleDeletionAlarm(applicationContext, id, purgeAt)
                    }
                    "Moved to Trash"
                }
                PendingMediaOperation.DELETE_PERMANENT -> {
                    ids.forEach { id ->
                        ZeroBatteryEngine.cancelDeletionAlarm(applicationContext, id)
                        ZeroBatteryEngine.cancelReminderAlarm(applicationContext, id)
                        app.repository.markDeleted(id)
                    }
                    "Deleted permanently"
                }
                PendingMediaOperation.RESTORE -> {
                    app.repository.markRestoredAfterConfirmation(ids)
                    "Restored from Trash"
                }
                PendingMediaOperation.DELETE_ORIGINAL_AFTER_VAULT -> {
                    "Moved to Private Vault"
                }
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(applicationContext, toastText, Toast.LENGTH_SHORT).show()
                finishCleanly()
            }
        }
    }

    private fun finishCleanly() {
        if (isTaskRoot) {
            finishAndRemoveTask()
        } else {
            finish()
        }
    }

    companion object {
        private const val EXTRA_INTENT_SENDER = "extra_intent_sender"
        private const val EXTRA_SCREENSHOT_IDS = "extra_screenshot_ids"
        private const val EXTRA_OPERATION = "extra_operation"
        private const val EXTRA_RETENTION_DAYS = "extra_retention_days"

        fun createIntent(
            context: Context,
            outcome: DeletionOutcome.RequiresUserConfirmation,
            retentionDays: Int
        ): Intent {
            return Intent(context, MediaConfirmationActivity::class.java).apply {
                putExtra(EXTRA_INTENT_SENDER, outcome.intentSender)
                putExtra(EXTRA_SCREENSHOT_IDS, outcome.screenshotIds.toLongArray())
                putExtra(EXTRA_OPERATION, outcome.operation.name)
                putExtra(EXTRA_RETENTION_DAYS, retentionDays)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                        Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
        }
    }
}
