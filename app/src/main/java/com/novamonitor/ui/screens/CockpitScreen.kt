package com.novamonitor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.novamonitor.R
import com.novamonitor.data.HistorySnapshot
import com.novamonitor.model.GameStat
import com.novamonitor.model.MemoryInfo
import com.novamonitor.model.MinMax
import com.novamonitor.model.Sensor
import com.novamonitor.session.ConsoleConn
import com.novamonitor.ui.NovaViewModel
import com.novamonitor.ui.components.HistoryChart
import com.novamonitor.ui.components.NovaIcons
import com.novamonitor.ui.components.NovaOrbitMark
import com.novamonitor.ui.components.StatusPill
import com.novamonitor.ui.components.TempGauge
import com.novamonitor.ui.components.accent
import com.novamonitor.ui.components.labelRes
import com.novamonitor.ui.components.reference
import com.novamonitor.ui.components.tabular
import com.novamonitor.ui.theme.tonal
import com.novamonitor.util.toDisplay
import com.novamonitor.util.toDisplayText
import com.novamonitor.util.unitSymbol
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Modo Cockpit: painel horizontal pensado para celulares antigos usados como
 * painel de desempenho. A tela fica sempre acesa (ver ImmersiveController) e o
 * layout se organiza em duas colunas: temperaturas + gráfico à esquerda, jogo,
 * memória, ranking e conexão à direita.
 */
@Composable
fun CockpitScreen(vm: NovaViewModel) {
    val state by vm.monitorState.collectAsStateWithLifecycle()
    val unit by vm.unit.collectAsStateWithLifecycle()
    val window by vm.historyWindow.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val end by vm.historyEnd.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val version = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "2.0"
    }

    BackHandler { vm.setCockpit(false) }

    LaunchedEffect(window, end) { vm.loadHistory() }
    LaunchedEffect(Unit) {
        while (true) {
            vm.loadHistory()
            delay(1000)
        }
    }

    val time by produceState("") {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            value = fmt.format(Date())
            delay(1000)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            NovaOrbitMark(32.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    "${stringResource(R.string.cockpit_name)} · v$version",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f),
                    fontStyle = FontStyle.Italic,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(time, style = MaterialTheme.typography.displaySmallEmphasized.tabular())
            Spacer(Modifier.width(12.dp))
            StatusPill(state.online, state.starting)
            Spacer(Modifier.width(6.dp))
            FilledTonalIconButton(
                onClick = { vm.setCockpit(false) },
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(NovaIcons.Close, contentDescription = stringResource(R.string.cockpit_exit))
            }
        }

        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sensor.entries.forEach { sensor ->
                        CockpitSensor(
                            sensor = sensor,
                            value = state.temps?.get(sensor),
                            max = state.max?.get(sensor),
                            range = state.stats[sensor],
                            unit = unit,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                CockpitChart(
                    history = history,
                    window = window,
                    end = end,
                    unit = unit,
                    live = end == 0L,
                    onWindow = vm::setHistoryWindow,
                    onPan = vm::panHistory,
                    modifier = Modifier.weight(1f),
                )
            }
            Column(Modifier.weight(.7f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CockpitGame(state.game)
                // Sem leitura de RAM (modo DashLaunch) o bloco não tem o que mostrar.
                state.memory?.let { CockpitMemory(it) }
                CockpitGames(state.games, unit, Modifier.weight(1f))
                CockpitConnection(conn, online = state.online)
            }
        }
    }
}

@Composable
private fun CockpitSensor(
    sensor: Sensor,
    value: Double?,
    max: Double?,
    range: MinMax?,
    unit: String,
    modifier: Modifier = Modifier,
) {
    val accent = sensor.accent()
    val (container, content) = tonal(accent)
    val valueV = value?.takeIf { it.isFinite() }
    val maxV = max?.takeIf { it.isFinite() } ?: range?.max?.takeIf { it.isFinite() }
    val lo = 15.0
    val hi = maxV?.let { it + 6 } ?: sensor.reference().scaleMax
    fun frac(v: Double) = ((v - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat()
    val hot = valueV != null && maxV != null && valueV >= maxV - 5

    Surface(modifier, shape = RoundedCornerShape(22.dp), color = container, contentColor = content) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(sensor.labelRes()),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "${valueV?.toDisplay(unit) ?: "–"}${unitSymbol(unit)}",
                style = MaterialTheme.typography.headlineMediumEmphasized.tabular(),
                maxLines = 1,
            )
            Spacer(Modifier.height(6.dp))
            TempGauge(
                fraction = valueV?.let(::frac) ?: 0f,
                color = if (hot) MaterialTheme.colorScheme.error else accent,
                targetFraction = null,
                maxFraction = maxV?.let(::frac),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                maxV?.let { stringResource(R.string.temp_max, it.toDisplayText(unit)) } ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = content.copy(alpha = .72f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CockpitChart(
    history: HistorySnapshot?,
    window: Long,
    end: Long,
    unit: String,
    live: Boolean,
    onWindow: (Long) -> Unit,
    onPan: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.history_title),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    modifier = Modifier.weight(1f),
                )
                listOf(
                    300L to R.string.window_5m,
                    900L to R.string.window_15m,
                    3600L to R.string.window_1h,
                    7200L to R.string.window_2h,
                ).forEach { (sec, label) ->
                    val on = sec == window
                    TextButton({ onWindow(sec) }) {
                        Text(
                            stringResource(label),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (on) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            HistoryChart(
                points = history?.points ?: emptyList(),
                windowSec = window,
                unit = unit,
                live = live,
                modifier = Modifier.fillMaxWidth(),
                chartHeight = 140.dp,
                end = end,
                onPanSeconds = onPan,
            )
        }
    }
}

@Composable
private fun CockpitGame(game: String) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.tertiaryContainer,
        contentColor = cs.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(NovaIcons.SportsEsports, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                if (game.isEmpty()) stringResource(R.string.no_game)
                else stringResource(R.string.now_playing, game),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CockpitMemory(memory: MemoryInfo) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.secondaryContainer,
        contentColor = cs.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(stringResource(R.string.memory_title), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "${stringResource(R.string.memory_used)} ${memory.used / 1048576} MB",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                )
                Text(
                    "${stringResource(R.string.memory_free)} ${memory.free / 1048576} MB",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                )
            }
            Spacer(Modifier.height(6.dp))
            TempGauge(
                fraction = if (memory.total > 0) memory.used.toFloat() / memory.total else 0f,
                color = cs.primary,
                targetFraction = null,
                maxFraction = null,
            )
        }
    }
}

@Composable
private fun CockpitGames(games: List<GameStat>, unit: String, modifier: Modifier = Modifier) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(stringResource(R.string.hottest_games), style = MaterialTheme.typography.titleSmallEmphasized)
            Spacer(Modifier.height(6.dp))
            if (games.isEmpty()) {
                Text(
                    stringResource(R.string.no_games),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            games.take(4).forEachIndexed { i, g ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(18.dp),
                    )
                    Text(
                        g.name,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${g.avgCpu.toDisplay(unit)}°",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CockpitConnection(conn: ConsoleConn, online: Boolean) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // O indicador segue a conexão de monitoramento (vale no Aurora e no
            // DashLaunch), não o FTP - no DashLaunch não há FTP e ele aparecia
            // como "desconectado" mesmo online.
            Icon(
                if (online) NovaIcons.Wifi else NovaIcons.WifiOff,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (online) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    conn.ftpPaused -> stringResource(R.string.ftp_paused_title)
                    online -> conn.ip.ifEmpty { stringResource(R.string.status_online) }
                    else -> stringResource(R.string.status_offline)
                },
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
