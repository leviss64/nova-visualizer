package com.novamonitor.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.novamonitor.R
import com.novamonitor.ui.NovaViewModel
import com.novamonitor.ui.UpdateUi
import com.novamonitor.ui.components.BusyIndicator
import com.novamonitor.ui.components.CtaButton
import com.novamonitor.ui.components.NovaIcons
import com.novamonitor.ui.components.MorphingOrbitMark
import com.novamonitor.ui.components.PillSelector
import com.novamonitor.ui.components.SectionTitle
import com.novamonitor.ui.components.TempGauge
import com.novamonitor.util.findActivity
import com.novamonitor.util.isIgnoringBatteryOptimizations
import com.novamonitor.util.requestIgnoreBatteryOptimizations

/** Ajustes: aparência, conexão, monitoramento, registro e sobre. */
@Composable
fun SettingsScreen(vm: NovaViewModel) {
    val themeMode by vm.themeMode.collectAsStateWithLifecycle()
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val palette by vm.palette.collectAsStateWithLifecycle()
    val amoled by vm.amoled.collectAsStateWithLifecycle()
    val notifications by vm.notifications.collectAsStateWithLifecycle()
    val motion by vm.motion.collectAsStateWithLifecycle()
    val sourceMethod by vm.sourceMethod.collectAsStateWithLifecycle()
    val unit by vm.unit.collectAsStateWithLifecycle()
    val lang by vm.lang.collectAsStateWithLifecycle()
    val dockLabels by vm.dockLabels.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val folder by vm.saveFolder.collectAsStateWithLifecycle()
    val logs by vm.logs.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val autoUpdate by vm.autoUpdate.collectAsStateWithLifecycle()

    var aboutOpen by remember { mutableStateOf(false) }
    var pendingSource by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val activity = context.findActivity()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setSaveFolder(uri)
    }
    val version = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "2.0"
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineMediumEmphasized,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        item {
            SettingsGroup(R.string.settings_appearance) {
                SettingLabel(R.string.settings_theme)
                PillSelector(
                    options = listOf(
                        "system" to stringResource(R.string.theme_system),
                        "light" to stringResource(R.string.theme_light),
                        "dark" to stringResource(R.string.theme_dark),
                    ),
                    selected = themeMode,
                    onSelect = vm::setThemeMode,
                )
                Spacer(Modifier.height(10.dp))
                SettingLabel(R.string.settings_palette)
                PillSelector(
                    options = listOf(
                        "nova" to stringResource(R.string.palette_nova),
                        "dynamic" to stringResource(R.string.palette_dynamic),
                    ),
                    selected = palette,
                    onSelect = vm::setPalette,
                )
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    icon = NovaIcons.DarkMode,
                    title = stringResource(R.string.settings_amoled),
                    subtitle = stringResource(R.string.settings_amoled_desc),
                    checked = amoled && dark,
                    onChange = vm::setAmoled,
                    enabled = dark,
                )
                Spacer(Modifier.height(10.dp))
                SettingLabel(R.string.settings_motion)
                PillSelector(
                    options = listOf(
                        "full" to stringResource(R.string.motion_full),
                        "medium" to stringResource(R.string.motion_medium),
                        "fast" to stringResource(R.string.motion_fast),
                        "off" to stringResource(R.string.motion_off),
                    ),
                    selected = motion,
                    onSelect = vm::setMotion,
                )
                Spacer(Modifier.height(10.dp))
                SettingLabel(R.string.settings_unit)
                PillSelector(
                    options = listOf(
                        "c" to stringResource(R.string.unit_celsius),
                        "f" to stringResource(R.string.unit_fahrenheit),
                    ),
                    selected = unit,
                    onSelect = vm::setUnit,
                )
                Spacer(Modifier.height(10.dp))
                SettingLabel(R.string.settings_language)
                PillSelector(
                    options = listOf(
                        null to stringResource(R.string.language_system),
                        "pt" to stringResource(R.string.language_pt),
                        "en" to stringResource(R.string.language_en),
                        "es" to stringResource(R.string.language_es),
                    ),
                    selected = lang,
                    onSelect = {
                        vm.setLang(it)
                        activity?.recreate()
                    },
                )
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    icon = NovaIcons.Tune,
                    title = stringResource(R.string.settings_dock_labels),
                    subtitle = stringResource(R.string.settings_dock_labels_desc),
                    checked = dockLabels,
                    onChange = vm::setDockLabels,
                )
            }
        }

        item {
            SettingsGroup(R.string.settings_connection) {
                SettingRow(
                    icon = NovaIcons.Wifi,
                    title = stringResource(R.string.settings_console),
                    subtitle = if (conn.ip.isNotEmpty()) {
                        stringResource(R.string.settings_connected_to, conn.ip)
                    } else {
                        stringResource(R.string.settings_not_connected)
                    },
                )
                SettingRow(
                    icon = NovaIcons.Folder,
                    title = stringResource(R.string.settings_save_folder),
                    subtitle = folder ?: stringResource(R.string.settings_save_folder_default),
                    onClick = { folderPicker.launch(null) },
                )
                Spacer(Modifier.height(8.dp))
                CtaButton(
                    text = stringResource(R.string.action_disconnect),
                    onClick = { vm.disconnect() },
                    tonal = true,
                )
            }
        }

        item {
            SettingsGroup(R.string.settings_monitoring) {
                SwitchRow(
                    icon = NovaIcons.Notifications,
                    title = stringResource(R.string.settings_notifications),
                    subtitle = stringResource(R.string.settings_monitoring_note),
                    checked = notifications,
                    onChange = vm::setNotifications,
                )
                Spacer(Modifier.height(10.dp))
                BatteryRow()
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.settings_background_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                SettingLabel(R.string.source_label)
                PillSelector(
                    options = listOf(
                        "nova" to stringResource(R.string.source_nova),
                        "dashlaunch" to stringResource(R.string.source_dashlaunch),
                    ),
                    selected = sourceMethod,
                    onSelect = { if (it != sourceMethod) pendingSource = it },
                )
                Text(
                    stringResource(R.string.source_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SettingsGroup(R.string.settings_updates) {
                SwitchRow(
                    icon = NovaIcons.Refresh,
                    title = stringResource(R.string.settings_auto_update),
                    subtitle = stringResource(R.string.settings_auto_update_desc),
                    checked = autoUpdate,
                    onChange = vm::setAutoUpdate,
                )
                Spacer(Modifier.height(10.dp))
                UpdateBlock(
                    update = update,
                    version = version,
                    onCheck = { vm.checkUpdate(manual = true) },
                    onDownload = vm::downloadUpdate,
                    onInstall = vm::installUpdate,
                )
            }
        }

        item {
            LogsCard(
                logs = logs,
                onClear = vm::clearLogs,
                onSave = { vm.session.saveLogs() },
            )
        }

        item {
            AboutCard(version) { aboutOpen = true }
        }

        item {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text(
                        stringResource(R.string.settings_logout),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Text(
                        stringResource(R.string.settings_logout_desc),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { vm.logout() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text(stringResource(R.string.settings_logout))
                    }
                }
            }
        }
    }

    if (aboutOpen) {
        ModalBottomSheet(
            onDismissRequest = { aboutOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            AboutSheet(
                version = version,
                onGithub = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/leviss64/nova-visualizer"),
                            )
                        )
                    }
                },
                onReplay = {
                    aboutOpen = false
                    vm.requestWelcome()
                },
            )
        }
    }

    pendingSource?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSource = null },
            icon = { Icon(NovaIcons.Wifi, contentDescription = null) },
            title = { Text(stringResource(R.string.source_change_title)) },
            text = { Text(stringResource(R.string.source_change_body)) },
            confirmButton = {
                Button({
                    vm.setSourceMethod(target)
                    pendingSource = null
                    vm.session.disconnect()
                }) { Text(stringResource(R.string.source_change_restart)) }
            },
            dismissButton = {
                TextButton({
                    vm.setSourceMethod(target)
                    pendingSource = null
                }) { Text(stringResource(R.string.source_change_later)) }
            },
        )
    }
}

@Composable
private fun AboutCard(version: String, onOpen: () -> Unit) {
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MorphingOrbitMark(64.dp, autoPlay = true, intervalMs = 500L)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLargeEmphasized)
            Text(
                stringResource(R.string.settings_version, version) + " · " + stringResource(R.string.about_license),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.about_tagline),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AboutSheet(
    version: String,
    onGithub: () -> Unit,
    onReplay: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MorphingOrbitMark(88.dp, autoPlay = true, intervalMs = 500L)
        Spacer(Modifier.height(14.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmallEmphasized)
        Text(
            stringResource(R.string.settings_version, version) + " · " + stringResource(R.string.about_license),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.about_tagline),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Text(
                stringResource(R.string.about_built_with),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Spacer(Modifier.height(16.dp))
        CtaButton(stringResource(R.string.settings_github), onGithub, tonal = true)
        TextButton({ onReplay() }) { Text(stringResource(R.string.settings_replay_tour)) }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.about_made_by),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsGroup(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            SectionTitle(stringResource(title))
            content()
        }
    }
}

@Composable
private fun SettingLabel(@StringRes text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val row: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                subtitle?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(18.dp),
            color = Color.Transparent,
            modifier = Modifier.fillMaxWidth(),
        ) { row() }
    } else {
        Box(Modifier.fillMaxWidth()) { row() }
    }
}

/**
 * Uso irrestrito de bateria: sem isso o Android suspende a coleta em segundo
 * plano (Doze) e o gráfico para de ganhar pontos com a tela apagada.
 */
@Composable
private fun BatteryRow() {
    val context = LocalContext.current
    var exempt by remember { mutableStateOf(context.isIgnoringBatteryOptimizations()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        exempt = context.isIgnoringBatteryOptimizations()
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                NovaIcons.MonitorHeart,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_battery), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.settings_battery_desc),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        if (exempt) {
            Text(
                stringResource(R.string.settings_battery_granted),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            TextButton(onClick = { context.requestIgnoreBatteryOptimizations() }) {
                Text(stringResource(R.string.settings_battery_allow))
            }
        }
    }
}

@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun UpdateBlock(
    update: UpdateUi,
    version: String,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val info = update.info
    val error = update.error
    val available = info != null

    if (available) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "v${info.version}",
                style = MaterialTheme.typography.titleMediumEmphasized,
                modifier = Modifier.weight(1f),
            )
            Surface(shape = CircleShape, color = cs.primary, contentColor = cs.onPrimary) {
                Text(
                    stringResource(R.string.update_latest),
                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.update_found),
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
        )
        if (info.notes.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                info.notes.take(360),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (update.ready != null) {
            CtaButton(stringResource(R.string.update_install), onInstall)
        } else {
            CtaButton(
                stringResource(R.string.update_download),
                onDownload,
                loading = update.downloading,
            )
        }
        if (update.downloading) {
            Spacer(Modifier.height(8.dp))
            Text("${(update.progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
            TempGauge(
                fraction = update.progress,
                color = cs.primary,
                targetFraction = null,
                maxFraction = null,
            )
        }
    } else {
        if (error != null) {
            Text(
                stringResource(R.string.update_error, error),
                style = MaterialTheme.typography.bodySmall,
                color = cs.error,
            )
            Spacer(Modifier.height(8.dp))
        }
        CtaButton(
            text = stringResource(
                when {
                    error != null -> R.string.update_check_now
                    update.checked && update.manualChecked -> R.string.update_up_to_date
                    else -> R.string.update_check_now
                }
            ),
            onClick = onCheck,
            loading = update.checking,
            tonal = true,
        )
    }
}

@Composable
private fun LogsCard(logs: List<String>, onClear: () -> Unit, onSave: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            SectionTitle(
                stringResource(R.string.logs_title),
                action = {
                    Row {
                        IconButton(onClear) {
                            Icon(NovaIcons.Delete, contentDescription = stringResource(R.string.settings_clear_logs))
                        }
                        IconButton(onSave) {
                            Icon(NovaIcons.Save, contentDescription = stringResource(R.string.settings_save_logs))
                        }
                    }
                },
            )
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black,
                contentColor = Color(0xFFB8E6B8),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (logs.isEmpty()) stringResource(R.string.logs_empty) else logs.takeLast(12).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    maxLines = 24,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}
