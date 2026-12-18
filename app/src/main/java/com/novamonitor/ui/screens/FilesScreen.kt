package com.novamonitor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.novamonitor.R
import com.novamonitor.data.FtpClient
import com.novamonitor.session.ErrorScope
import com.novamonitor.session.ProgressState
import com.novamonitor.ui.NovaViewModel
import com.novamonitor.ui.components.BusyIndicator
import com.novamonitor.ui.components.CtaButton
import com.novamonitor.ui.components.InfoBanner
import com.novamonitor.ui.components.NovaIcons
import com.novamonitor.ui.components.OperationProgressCard
import com.novamonitor.ui.components.TempGauge
import com.novamonitor.ui.theme.LocalMotionLevel

private sealed interface FileDialog {
    data object NewFolder : FileDialog
    data class Rename(val path: String, val oldName: String) : FileDialog
    data class Delete(val path: String, val name: String, val isDir: Boolean) : FileDialog
}

/** Navegador FTP do console: listar, baixar, enviar, copiar/mover, apagar. */
@Composable
fun FilesScreen(vm: NovaViewModel) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val sourceMethod by vm.sourceMethod.collectAsStateWithLifecycle()
    val state by vm.files.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val clipboard by vm.clipboard.collectAsStateWithLifecycle()

    var selected by remember { mutableStateOf<FtpClient.Entry?>(null) }
    var dialog by remember { mutableStateOf<FileDialog?>(null) }
    var fabOpen by remember { mutableStateOf(false) }
    // O ícone de "+" gira 45° ao abrir o menu, virando um "x" (fechar).
    val fabRotation by animateFloatAsState(
        if (fabOpen) 45f else 0f,
        MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "fab",
    )
    val ptr = rememberPullToRefreshState()

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.session.upload(uris)
    }

    // Voltar dentro do FTP sobe uma pasta em vez de fechar o app.
    BackHandler(enabled = state.path != "/") { vm.session.goUp() }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        FilesHeader(
            path = state.path,
            busy = conn.busy,
            onPath = { vm.session.list(it) },
        )

        if (sourceMethod == "dashlaunch") {
            InfoBanner(
                stringResource(R.string.ftp_unavailable_dashlaunch),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        conn.error?.takeIf { conn.errorScope == ErrorScope.FILES }?.let { message ->
            InfoBanner(
                message,
                Modifier.padding(horizontal = 16.dp),
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                icon = NovaIcons.Warning,
            )
        }
        progress?.let {
            OperationProgressCard(it, Modifier.padding(horizontal = 16.dp), onCancel = vm::cancel)
        }
        clipboard?.let {
            ClipboardBar(it.path.substringAfterLast('/'), onPaste = { vm.session.paste() })
        }

        Box(Modifier.weight(1f)) {
            if (conn.ftpPaused) {
                PausedFtpState(
                    Modifier.align(Alignment.Center),
                    onRetry = { vm.session.retryFtp() },
                )
            } else {
            PullToRefreshBox(
                isRefreshing = conn.busy,
                onRefresh = { vm.session.refresh() },
                state = ptr,
                modifier = Modifier.fillMaxSize(),
                indicator = {
                    NovaPtrIndicator(ptr, conn.busy, Modifier.align(Alignment.TopCenter))
                },
            ) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 152.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(state.items, key = { "${it.name}-${it.isDirectory}" }) { entry ->
                        FileRow(
                            entry = entry,
                            onClick = {
                                if (entry.isDirectory) {
                                    vm.session.list(joinPath(state.path, entry.name))
                                } else {
                                    selected = entry
                                }
                            },
                            onMenu = { selected = entry },
                        )
                    }
                    if (state.items.isEmpty() && !conn.busy) {
                        item { EmptyFolder() }
                    }
                }
            }
            if (fabOpen) {
                // Toque fora fecha o menu do FAB.
                Box(
                    Modifier.matchParentSize().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { fabOpen = false }
                )
            }
            FloatingActionButtonMenu(
                expanded = fabOpen,
                button = {
                    val fabContainer = MaterialTheme.colorScheme.primaryContainer
                    ToggleFloatingActionButton(
                        checked = fabOpen,
                        onCheckedChange = { fabOpen = it },
                        containerColor = { fabContainer },
                    ) {
                        Icon(
                            NovaIcons.Add,
                            contentDescription = stringResource(R.string.action_new_folder),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.graphicsLayer { rotationZ = fabRotation },
                        )
                    }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 104.dp),
            ) {
                FloatingActionButtonMenuItem(
                    onClick = {
                        fabOpen = false
                        uploadLauncher.launch(arrayOf("*/*"))
                    },
                    icon = { Icon(NovaIcons.Upload, contentDescription = null) },
                    text = { Text(stringResource(R.string.action_upload)) },
                )
                FloatingActionButtonMenuItem(
                    onClick = {
                        fabOpen = false
                        dialog = FileDialog.NewFolder
                    },
                    icon = { Icon(NovaIcons.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.action_new_folder)) },
                )
            }
            }
        }
    }

    selected?.let { entry ->
        val path = joinPath(state.path, entry.name)
        ModalBottomSheet(
            onDismissRequest = { selected = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp)
                            .clip(if (entry.isDirectory) MaterialShapes.Cookie9Sided.toShape() else CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (entry.isDirectory) NovaIcons.Folder else NovaIcons.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(entry.name, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (entry.isDirectory) stringResource(R.string.action_open) else humanSize(entry.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (entry.isDirectory) {
                    SheetAction(NovaIcons.FolderOpen, stringResource(R.string.action_open)) {
                        selected = null
                        vm.session.list(path)
                    }
                } else {
                    SheetAction(NovaIcons.Download, stringResource(R.string.action_download)) {
                        selected = null
                        vm.session.download(entry)
                    }
                }
                SheetAction(NovaIcons.Edit, stringResource(R.string.action_rename)) {
                    dialog = FileDialog.Rename(path, entry.name)
                    selected = null
                }
                SheetAction(NovaIcons.ContentCopy, stringResource(R.string.action_copy)) {
                    vm.session.copyToClipboard(path, entry.isDirectory, cut = false)
                    selected = null
                }
                SheetAction(NovaIcons.ArrowForward, stringResource(R.string.action_move)) {
                    vm.session.copyToClipboard(path, entry.isDirectory, cut = true)
                    selected = null
                }
                SheetAction(NovaIcons.Delete, stringResource(R.string.action_delete), danger = true) {
                    dialog = FileDialog.Delete(path, entry.name, entry.isDirectory)
                    selected = null
                }
            }
        }
    }

    when (val d = dialog) {
        FileDialog.NewFolder -> TextDialog(
            title = stringResource(R.string.dialog_new_folder_title),
            label = stringResource(R.string.dialog_new_folder_label),
            confirm = stringResource(R.string.action_confirm),
            onDismiss = { dialog = null },
            onConfirm = { name ->
                dialog = null
                vm.session.newFolder(name)
            },
        )
        is FileDialog.Rename -> TextDialog(
            title = stringResource(R.string.dialog_rename_title),
            label = stringResource(R.string.dialog_rename_label),
            initial = d.oldName,
            confirm = stringResource(R.string.action_save),
            onDismiss = { dialog = null },
            onConfirm = { name ->
                dialog = null
                vm.session.rename(d.path, name)
            },
        )
        is FileDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(NovaIcons.Delete, contentDescription = null) },
            title = { Text(stringResource(R.string.dialog_delete_title)) },
            text = {
                Text(
                    stringResource(
                        if (d.isDir) R.string.dialog_delete_folder_message else R.string.dialog_delete_message,
                        d.name,
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        dialog = null
                        vm.session.delete(d.path, d.isDir)
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton({ dialog = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
        null -> Unit
    }
}

@Composable
private fun FilesHeader(
    path: String,
    busy: Boolean,
    onPath: (String) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.files_title),
                style = MaterialTheme.typography.headlineMediumEmphasized,
                modifier = Modifier.weight(1f),
            )
            if (busy) BusyIndicator(Modifier.size(24.dp))
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PathChip("/") { onPath("/") }
            path.trim('/').split('/').filter { it.isNotEmpty() }.let { parts ->
                var acc = ""
                parts.forEach { part ->
                    acc += "/$part"
                    val target = acc
                    Text("/", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                    PathChip(part) { onPath(target) }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun PathChip(text: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(
            text,
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}

@Composable
private fun FileRow(entry: FtpClient.Entry, onClick: () -> Unit, onMenu: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(42.dp)
                    .clip(if (entry.isDirectory) MaterialShapes.Cookie9Sided.toShape() else CircleShape)
                    .background(
                        if (entry.isDirectory) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (entry.isDirectory) NovaIcons.Folder else NovaIcons.Description,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = if (entry.isDirectory) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (entry.isDirectory) stringResource(R.string.action_open) else humanSize(entry.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onMenu) {
                Icon(NovaIcons.MoreVert, contentDescription = stringResource(R.string.more_options))
            }
        }
    }
}

@Composable
private fun SheetAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon, contentDescription = null,
                tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(14.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ClipboardBar(name: String, onPaste: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(NovaIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.clipboard_waiting, name),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton({ onPaste() }) { Text(stringResource(R.string.action_paste)) }
        }
    }
}

@Composable
private fun EmptyFolder() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(88.dp)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                NovaIcons.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(38.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(stringResource(R.string.files_empty), style = MaterialTheme.typography.titleMediumEmphasized)
    }
}

/** Tela amigável de FTP pausado enquanto um jogo roda. */
@Composable
private fun PausedFtpState(modifier: Modifier = Modifier, onRetry: () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(120.dp)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.tertiaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                NovaIcons.SportsEsports,
                contentDescription = null,
                modifier = Modifier.size(52.dp),
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.ftp_paused_title),
            style = MaterialTheme.typography.headlineSmallEmphasized,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.ftp_paused_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        CtaButton(
            text = stringResource(R.string.action_retry),
            onClick = onRetry,
            modifier = Modifier.widthIn(max = 280.dp),
        )
    }
}

@Composable
private fun TextDialog(
    title: String,
    label: String,
    confirm: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
            )
        },
        confirmButton = {
            Button(onClick = { if (text.isNotBlank()) onConfirm(text.trim()) }, enabled = text.isNotBlank()) {
                Text(confirm)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private fun joinPath(dir: String, name: String): String =
    (if (dir.endsWith("/")) dir else "$dir/") + name

/**
 * Indicador do pull-to-refresh: seta circular que aparece e gira conforme o
 * gesto, e continua girando enquanto o diretório é atualizado.
 */
@Composable
private fun NovaPtrIndicator(
    state: PullToRefreshState,
    refreshing: Boolean,
    modifier: Modifier = Modifier,
) {
    val fraction = state.distanceFraction
    if (fraction <= 0f && !refreshing) return
    val off = LocalMotionLevel.current == "off"
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(refreshing, off) {
        if (refreshing && !off) {
            while (true) withFrameMillis { now = it }
        }
    }
    Box(
        modifier
            .padding(top = 10.dp)
            .size(56.dp)
            .graphicsLayer {
                val f = if (refreshing) 1f else fraction.coerceIn(0f, 1.2f)
                alpha = f.coerceIn(0f, 1f)
                translationY = (f.coerceAtMost(1f) - 1f) * 44.dp.toPx()
                scaleX = .6f + .4f * f.coerceAtMost(1.1f)
                scaleY = scaleX
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = when {
                        off -> 0f
                        refreshing -> (now % 900L) / 900f * 360f
                        else -> fraction * 270f
                    }
                }
                .background(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialShapes.Cookie9Sided.toShape(),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                NovaIcons.Refresh,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

private fun humanSize(bytes: Long): String = when {
    bytes < 0 -> "–"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
}
