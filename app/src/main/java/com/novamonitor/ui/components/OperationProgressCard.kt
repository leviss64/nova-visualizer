package com.novamonitor.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.novamonitor.R
import com.novamonitor.session.ProgressState

/**
 * Card de progresso de uma operação (download, upload, backup, restauração),
 * compartilhado entre as telas de Arquivos e Backup.
 */
@Composable
fun OperationProgressCard(
    progress: ProgressState,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit,
) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (progress.totalBytes <= 0) {
                    BusyIndicator(Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    progress.title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (progress.totalBytes > 0) {
                    Text(
                        stringResource(
                            R.string.transfer_progress,
                            (progress.doneBytes * 100 / progress.totalBytes).toInt(),
                        ),
                        style = MaterialTheme.typography.labelMedium.tabular(),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                progress.current,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            TempGauge(
                fraction = if (progress.totalBytes > 0) {
                    progress.doneBytes.toFloat() / progress.totalBytes
                } else {
                    0f
                },
                color = MaterialTheme.colorScheme.primary,
                targetFraction = null,
                maxFraction = null,
            )
            if (progress.fileCount > 0) {
                Text(
                    stringResource(R.string.transfer_files, progress.fileIndex + 1, progress.fileCount),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    }
}
