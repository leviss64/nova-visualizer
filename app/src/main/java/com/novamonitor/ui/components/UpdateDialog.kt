package com.novamonitor.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.novamonitor.R
import com.novamonitor.ui.UpdateUi

/** Diálogo de atualização disponível, aberto automaticamente ao iniciar. */
@Composable
fun UpdateDialog(
    update: UpdateUi,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val info = update.info ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(NovaIcons.Refresh, contentDescription = null) },
        title = { Text(stringResource(R.string.update_dialog_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.update_available, info.version),
                    fontWeight = FontWeight.SemiBold,
                )
                if (info.notes.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        info.notes.take(500),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (update.downloading) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${(update.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                    )
                    TempGauge(
                        fraction = update.progress,
                        color = MaterialTheme.colorScheme.primary,
                        targetFraction = null,
                        maxFraction = null,
                    )
                }
                val error = update.error
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            if (update.ready != null) {
                Button(onClick = onInstall) { Text(stringResource(R.string.update_install)) }
            } else {
                Button(onClick = onDownload, enabled = !update.downloading) {
                    Text(
                        if (update.downloading) "${(update.progress * 100).toInt()}%"
                        else stringResource(R.string.update_download)
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.update_later)) }
        },
    )
}
