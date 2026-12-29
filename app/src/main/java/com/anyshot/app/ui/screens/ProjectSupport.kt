package com.anyshot.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.anyshot.app.R
import com.anyshot.app.ui.components.ExpressiveGroupedCard
import com.anyshot.app.ui.components.GroupedCardPosition
import com.anyshot.app.ui.components.NativeSectionLabel

private const val REPOSITORY = "https://github.com/matheeshaera-beep/AnyShot"
private const val COFFEE = "https://buymeacoffee.com/matheeshaex"

private fun Context.openProjectLink(url: String): Boolean =
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Toast.makeText(this, R.string.support_link_error, Toast.LENGTH_SHORT).show() }
        .isSuccess

@Composable
internal fun ProjectSupportSection() {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        NativeSectionLabel(stringResource(R.string.support_section))
        ExpressiveGroupedCard(GroupedCardPosition.TOP, Modifier.clickable { context.openProjectLink(REPOSITORY) }) {
            Image(
                painterResource(R.drawable.anyshot_banner),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.BottomCenter,
                modifier = Modifier.fillMaxWidth().aspectRatio(3.4f).clip(MaterialTheme.shapes.medium)
            )
            Spacer(Modifier.height(12.dp))
            ProjectLink(stringResource(R.string.support_project))
            Text(
                stringResource(R.string.support_details),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ExpressiveGroupedCard(GroupedCardPosition.MIDDLE, Modifier.clickable {
            context.openProjectLink("$REPOSITORY/issues/new")
        }) {
            ProjectLink(stringResource(R.string.support_report))
        }
        ExpressiveGroupedCard(
            GroupedCardPosition.BOTTOM,
            Modifier.clickable {
                if (context.openProjectLink(COFFEE)) SupportPreferences(context).disable()
            },
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ) {
            ProjectLink(stringResource(R.string.support_coffee))
        }
    }
}

@Composable
private fun ProjectLink(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 24.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(painterResource(R.drawable.ic_ui_arrow_diag), contentDescription = null)
    }
}

@Composable
internal fun DonationReminder(regularLaunch: Boolean, available: Boolean) {
    val context = LocalContext.current
    val preferences = remember(context) { SupportPreferences(context) }
    var checked by rememberSaveable { mutableStateOf(false) }
    var visible by rememberSaveable { mutableStateOf(false) }

    // Evaluate only at entry so consuming a shortcut or closing setup cannot trigger a prompt.
    LaunchedEffect(Unit) {
        if (!checked) {
            checked = true
            visible = regularLaunch && available && preferences.recordLaunch()
        }
    }
    if (!visible) return
    if (!available || !regularLaunch) {
        LaunchedEffect(Unit) { visible = false }
        return
    }
    AlertDialog(
        onDismissRequest = { visible = false },
        title = { Text(stringResource(R.string.support_title)) },
        text = { Text(stringResource(R.string.support_message)) },
        confirmButton = {
            Button(onClick = {
                if (context.openProjectLink(COFFEE)) {
                    preferences.disable()
                    visible = false
                }
            }) { Text(stringResource(R.string.support_coffee)) }
        },
        dismissButton = {
            TextButton(onClick = {
                preferences.disable()
                visible = false
            }) { Text(stringResource(R.string.support_never)) }
            TextButton(onClick = { visible = false }) { Text(stringResource(R.string.support_later)) }
        }
    )
}
