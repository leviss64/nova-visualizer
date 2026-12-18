package com.novamonitor.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.novamonitor.R
import com.novamonitor.data.HistorySnapshot
import com.novamonitor.data.UiSettings
import com.novamonitor.model.GameStat
import com.novamonitor.model.MonitorState
import com.novamonitor.model.MonitorSource
import com.novamonitor.model.Sensor
import com.novamonitor.ui.ImmersiveController
import com.novamonitor.ui.LocalImmersive
import com.novamonitor.ui.NovaViewModel
import com.novamonitor.ui.components.GameCard
import com.novamonitor.ui.components.ErrorBanner
import com.novamonitor.ui.components.HistoryChart
import com.novamonitor.ui.components.InfoBanner
import com.novamonitor.ui.components.MemoryCard
import com.novamonitor.ui.components.MorphingOrbitMark
import com.novamonitor.ui.components.NovaIcons
import com.novamonitor.ui.components.SectionTitle
import com.novamonitor.ui.components.SensorCard
import com.novamonitor.ui.components.StatusPill
import com.novamonitor.ui.components.accent
import com.novamonitor.ui.components.chartColor
import com.novamonitor.ui.components.springClickable
import com.novamonitor.ui.components.labelRes
import com.novamonitor.ui.components.shortLabelRes
import com.novamonitor.util.toDisplay
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val HISTORY_WINDOWS = listOf(
    300L to R.string.window_5m,
    900L to R.string.window_15m,
    1800L to R.string.window_30m,
    3600L to R.string.window_1h,
    7200L to R.string.window_2h,
)

/** Aba de monitoramento: temperaturas, jogo, RAM, histórico e ranking. */
@Composable
fun DashboardScreen(vm: NovaViewModel) {
    val state by vm.monitorState.collectAsStateWithLifecycle()
    val unit by vm.unit.collectAsStateWithLifecycle()
    val window by vm.historyWindow.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val end by vm.historyEnd.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val targetsRaw by vm.sensorTargets.collectAsStateWithLifecycle()
    val userTargets = remember(targetsRaw) { UiSettings.parseTargets(targetsRaw) }

    LaunchedEffect(window, end) { vm.loadHistory() }
    LaunchedEffect(Unit) {
        while (true) {
            vm.loadHistory()
            delay(1000)
        }
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { DashboardHeader(state, onCockpit = { vm.setCockpit(true) }) }
        state.error?.let { error -> item { ErrorBanner(error) } }
        item { GameCard(state.game, index = 0) }
        item { SensorGrid(state, unit, userTargets, vm::setSensorTarget) }
        if (state.memory != null) item { MemoryCard(state.memory, index = 2) }
        item {
            HistorySection(
                history = history,
                window = window,
                end = end,
                unit = unit,
                onWindow = vm::setHistoryWindow,
                onShift = vm::shiftHistory,
                onPan = vm::panHistory,
                onLive = vm::goLive,
                onClearHistory = vm::clearHistory,
                onClearGames = vm::clearGames,
            )
        }
        item { GamesSection(state.games, unit) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}


@Composable
private fun DashboardHeader(state: MonitorState, onCockpit: () -> Unit) {
    val context = LocalContext.current
    var taps by remember { mutableIntStateOf(0) }
    val appName = stringResource(R.string.app_name)
    val version = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "2.0"
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .semantics { contentDescription = appName }
                .springClickable(CircleShape) { taps++ },
            contentAlignment = Alignment.Center,
        ) {
            MorphingOrbitMark(
                dimension = 42.dp,
                trigger = taps,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLargeEmphasized,
                maxLines = 1,
            )
            Text(
                "v$version · " + stringResource(
                    if (state.source == MonitorSource.DASHLAUNCH) R.string.source_badge_dashlaunch
                    else R.string.source_badge_aurora
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .65f),
                fontStyle = FontStyle.Italic,
                maxLines = 1,
            )
        }
        StatusPill(state.online, state.starting)
        Spacer(Modifier.width(6.dp))
        FilledTonalIconButton(
            onClick = onCockpit,
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(NovaIcons.Speed, contentDescription = stringResource(R.string.cockpit_enter))
        }
    }
}

@Composable
private fun SensorGrid(
    state: MonitorState,
    unit: String,
    userTargets: Map<Sensor, Double>,
    onTargetChange: (Sensor, Double?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(listOf(Sensor.CPU, Sensor.GPU), listOf(Sensor.MEMORY, Sensor.CASE)).forEach { row ->
            Row(
                Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { sensor ->
                    SensorCard(
                        sensor = sensor,
                        value = state.temps?.get(sensor),
                        max = state.max?.get(sensor),
                        range = state.stats[sensor],
                        unit = unit,
                        index = Sensor.entries.indexOf(sensor),
                        modifier = Modifier.weight(1f),
                        userTarget = userTargets[sensor],
                        onTargetChange = { onTargetChange(sensor, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistorySection(
    history: HistorySnapshot?,
    window: Long,
    end: Long,
    unit: String,
    onWindow: (Long) -> Unit,
    onShift: (Int) -> Unit,
    onPan: (Long) -> Unit,
    onLive: () -> Unit,
    onClearHistory: () -> Unit,
    onClearGames: () -> Unit,
) {
    var clearMenu by remember { mutableStateOf(false) }
    var pendingClear by remember { mutableStateOf<ClearTarget?>(null) }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.history_title),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    modifier = Modifier.weight(1f),
                )
                if (end != 0L) {
                    FilledTonalButton(onClick = onLive) {
                        Icon(NovaIcons.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.live))
                    }
                }
                Box {
                    IconButton({ clearMenu = true }) {
                        Icon(NovaIcons.Delete, contentDescription = stringResource(R.string.history_clear))
                    }
                    DropdownMenu(expanded = clearMenu, onDismissRequest = { clearMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.clear_temps)) },
                            leadingIcon = { Icon(NovaIcons.History, contentDescription = null) },
                            onClick = {
                                clearMenu = false
                                pendingClear = ClearTarget.TEMPS
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.clear_games)) },
                            leadingIcon = { Icon(NovaIcons.EmojiEvents, contentDescription = null) },
                            onClick = {
                                clearMenu = false
                                pendingClear = ClearTarget.GAMES
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HISTORY_WINDOWS.forEach { (seconds, label) ->
                    WindowChip(stringResource(label), seconds == window) { onWindow(seconds) }
                }
            }
            Spacer(Modifier.height(8.dp))
            HistoryChart(
                points = history?.points ?: emptyList(),
                windowSec = window,
                unit = unit,
                live = end == 0L,
                end = end,
                onPanSeconds = onPan,
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FlowRow(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Sensor.entries.forEach { sensor ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(width = 10.dp, height = 3.dp).clip(CircleShape).background(sensor.chartColor()))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(sensor.shortLabelRes()),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                IconButton({ onShift(-1) }) {
                    Icon(NovaIcons.ChevronLeft, contentDescription = stringResource(R.string.history_previous))
                }
                IconButton({ onShift(1) }) {
                    Icon(NovaIcons.ChevronRight, contentDescription = stringResource(R.string.history_next))
                }
            }
        }
    }
    when (pendingClear) {
        ClearTarget.TEMPS -> AlertDialog(
            onDismissRequest = { pendingClear = null },
            icon = { Icon(NovaIcons.Delete, contentDescription = null) },
            title = { Text(stringResource(R.string.history_clear_title)) },
            text = { Text(stringResource(R.string.history_clear_message)) },
            confirmButton = {
                Button({
                    pendingClear = null
                    onClearHistory()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton({ pendingClear = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
        ClearTarget.GAMES -> AlertDialog(
            onDismissRequest = { pendingClear = null },
            icon = { Icon(NovaIcons.EmojiEvents, contentDescription = null) },
            title = { Text(stringResource(R.string.games_clear_title)) },
            text = { Text(stringResource(R.string.games_clear_message)) },
            confirmButton = {
                Button({
                    pendingClear = null
                    onClearGames()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton({ pendingClear = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
        null -> Unit
    }
}

private enum class ClearTarget { TEMPS, GAMES }

@Composable
private fun WindowChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "chip",
    )
    Surface(onClick = onClick, shape = CircleShape, color = bg) {
        Text(
            label,
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}

@Composable
private fun GamesSection(games: List<GameStat>, unit: String) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            SectionTitle(stringResource(R.string.hottest_games))
            if (games.isEmpty()) {
                Text(
                    stringResource(R.string.no_games),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            games.forEachIndexed { index, game ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(36.dp)
                            .clip(MaterialShapes.Cookie6Sided.toShape())
                            .background(MaterialTheme.colorScheme.tertiaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            game.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${game.minutes.roundToInt()} min",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        stringResource(
                            R.string.game_avg,
                            "${game.avgCpu.toDisplay(unit)}°",
                            "${game.avgGpu.toDisplay(unit)}°",
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}
