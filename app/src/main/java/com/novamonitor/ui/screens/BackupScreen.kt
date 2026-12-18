package com.novamonitor.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.novamonitor.R
import com.novamonitor.session.BackupItem
import com.novamonitor.session.ErrorScope
import com.novamonitor.session.ProfileItem
import com.novamonitor.session.ProgressState
import com.novamonitor.ui.NovaViewModel
import com.novamonitor.ui.components.BusyIndicator
import com.novamonitor.ui.components.CtaButton
import com.novamonitor.ui.components.InfoBanner
import com.novamonitor.ui.components.NovaIcons
import com.novamonitor.ui.components.OperationProgressCard
import com.novamonitor.ui.components.SectionTitle
import com.novamonitor.ui.components.TempGauge

/** Backup dos perfis do console e restauração a partir do manifesto SHA-256. */
@Composable
fun BackupScreen(vm: NovaViewModel) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val sourceMethod by vm.sourceMethod.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val backups by vm.backups.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val folder by vm.saveFolder.collectAsStateWithLifecycle()
    val error = conn.error?.takeIf { conn.errorScope == ErrorScope.BACKUP }

    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var restoreTarget by remember { mutableStateOf<BackupItem?>(null) }
    var deleteTarget by remember { mutableStateOf<BackupItem?>(null) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setSaveFolder(uri)
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.backup_title),
                    style = MaterialTheme.typography.headlineMediumEmphasized,
                    modifier = Modifier.weight(1f),
                )
                if (conn.busy) BusyIndicator(Modifier.size(24.dp))
            }
        }
        if (sourceMethod == "dashlaunch") {
            item { InfoBanner(stringResource(R.string.ftp_unavailable_dashlaunch)) }
        }
        error?.let { message ->
            item {
                InfoBanner(
                    message,
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer,
                    icon = NovaIcons.Warning,
                )
            }
        }
        item {
            SaveFolderCard(folder) { folderPicker.launch(null) }
        }
        item {
            ProfilesCard(
                profiles = profiles,
                selected = selected,
                onToggle = { path ->
                    selected = if (path in selected) selected - path else selected + path
                },
                onFind = { vm.session.findProfiles() },
                onBackup = { vm.session.startBackups(selected.toList()) },
            )
        }
        item {
            BackupsCard(
                backups = backups,
                onFind = { vm.session.findBackups() },
                onRestore = { restoreTarget = it },
                onDelete = { deleteTarget = it },
            )
        }
        item {
            InfoBanner(
                stringResource(R.string.backup_manifest_note),
                container = MaterialTheme.colorScheme.secondaryContainer,
                content = MaterialTheme.colorScheme.onSecondaryContainer,
                icon = NovaIcons.CheckCircle,
            )
        }
    }

    // Progresso de backup/restauração no centro da tela, bloqueando o resto.
    progress?.let { p ->
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        ) {
            OperationProgressCard(p) { vm.cancel() }
        }
    }
    }

    restoreTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            icon = { Icon(NovaIcons.Upload, contentDescription = null) },
            title = { Text(stringResource(R.string.backup_restore_confirm_title)) },
            text = {
                Text(stringResource(R.string.backup_restore_confirm_body, target.origin))
            },
            confirmButton = {
                Button({
                    restoreTarget = null
                    vm.session.restoreBackup(target.id)
                }) { Text(stringResource(R.string.backup_restore)) }
            },
            dismissButton = {
                TextButton({ restoreTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            icon = { Icon(NovaIcons.Delete, contentDescription = null) },
            title = { Text(stringResource(R.string.backup_delete_confirm_title)) },
            text = { Text(stringResource(R.string.backup_delete_confirm_body, target.label)) },
            confirmButton = {
                Button(
                    onClick = {
                        deleteTarget = null
                        vm.session.deleteBackup(target.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(stringResource(R.string.backup_delete)) }
            },
            dismissButton = {
                TextButton({ deleteTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun SaveFolderCard(folder: String?, onChoose: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(NovaIcons.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.backup_save_folder), style = MaterialTheme.typography.titleSmall)
                Text(
                    folder ?: stringResource(R.string.settings_save_folder_default),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onChoose) { Text(stringResource(R.string.backup_choose_folder)) }
        }
    }
}

@Composable
private fun ProfilesCard(
    profiles: List<ProfileItem>?,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onFind: () -> Unit,
    onBackup: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            SectionTitle(
                stringResource(R.string.backup_profiles_title),
                subtitle = stringResource(R.string.backup_profiles_hint),
            )
            if (profiles == null) {
                CtaButton(stringResource(R.string.backup_find_profiles), onFind, tonal = true)
            } else {
                profiles.forEach { profile ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = profile.path in selected,
                            onCheckedChange = { onToggle(profile.path) },
                        )
                        Column(Modifier.weight(1f)) {
                            Text(profile.profile, style = MaterialTheme.typography.titleSmall)
                            Text(
                                profile.device,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.backup_selected, selected.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                CtaButton(
                    text = stringResource(R.string.backup_start),
                    onClick = onBackup,
                    enabled = selected.isNotEmpty(),
                )
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onFind) { Text(stringResource(R.string.backup_find_profiles)) }
            }
        }
    }
}

@Composable
private fun BackupsCard(
    backups: List<BackupItem>?,
    onFind: () -> Unit,
    onRestore: (BackupItem) -> Unit,
    onDelete: (BackupItem) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            SectionTitle(stringResource(R.string.backup_local_title))
            if (backups == null) {
                CtaButton(stringResource(R.string.backup_find_local), onFind, tonal = true)
            } else {
                backups.forEach { backup ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(38.dp)
                                .clip(MaterialShapes.Cookie6Sided.toShape())
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                NovaIcons.Cloud,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                backup.label,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(R.string.backup_origin, backup.origin),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton({ onRestore(backup) }) {
                            Icon(NovaIcons.Upload, contentDescription = stringResource(R.string.backup_restore))
                        }
                        IconButton({ onDelete(backup) }) {
                            Icon(
                                NovaIcons.Delete,
                                contentDescription = stringResource(R.string.backup_delete),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onFind) { Text(stringResource(R.string.backup_find_local)) }
            }
        }
    }
}

