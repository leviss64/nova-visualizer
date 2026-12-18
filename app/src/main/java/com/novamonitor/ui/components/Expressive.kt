package com.novamonitor.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.novamonitor.R
import com.novamonitor.model.MonitorError
import com.novamonitor.ui.theme.LocalMotionLevel
import kotlinx.coroutines.delay

/**
 * Números de largura fixa (tabular): temperaturas ao vivo não "tremem" de
 * largura a cada atualização de segundo.
 */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** Escala de "squash" ao tocar, com a mola espacial rápida do Material Expressive. */@Composable
fun Modifier.springClickable(
    shape: Shape = RoundedCornerShape(24.dp),
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "press",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clip(shape)
        .clickable(
            interactionSource = interaction,
            indication = ripple(),
            enabled = enabled,
            onClick = onClick,
        )
}

/** Entrada com fade + subida, escalonada por [index]. Roda uma vez por item. */
@Composable
fun Modifier.reveal(index: Int = 0): Modifier {
    // Com animações desligadas, nada de fade/atraso escalonado.
    if (LocalMotionLevel.current == "off") return this
    var done by rememberSaveable { mutableStateOf(false) }
    if (done) return this
    val progress = remember { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        delay(index.coerceIn(0, 8) * 45L)
        progress.animateTo(1f, spec)
        done = true
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 24.dp.toPx()
    }
}

/** Marca do app (Nova em órbita), o mesmo desenho do ícone da notificação. */
@Composable
fun NovaOrbitMark(
    dimension: Dp = 40.dp,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primary,
    tint: Color = MaterialTheme.colorScheme.onPrimary,
) {
    Box(
        modifier.size(dimension).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_notificacao),
            contentDescription = null,
            modifier = Modifier.size(dimension * .74f),
            tint = tint,
        )
    }
}

/** Pílula de estado da conexão (conectando / online / offline). */
@Composable
fun StatusPill(online: Boolean, starting: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val container by animateColorAsState(
        when {
            starting -> cs.surfaceContainerHighest
            online -> cs.tertiaryContainer
            else -> cs.errorContainer
        },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "pill",
    )
    val content = when {
        starting -> cs.onSurfaceVariant
        online -> cs.onTertiaryContainer
        else -> cs.onErrorContainer
    }
    val dot = when {
        starting -> cs.outline
        online -> cs.tertiary
        else -> cs.error
    }
    val label = when {
        starting -> R.string.status_connecting
        online -> R.string.status_online
        else -> R.string.status_offline
    }
    Surface(modifier, shape = CircleShape, color = container, contentColor = content) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** Título de seção com subtítulo e ação opcional à direita. */
@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        action?.invoke()
    }
}

/** Indicador de atividade: com animações desligadas, um ícone estático. */
@Composable
fun BusyIndicator(modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    if (LocalMotionLevel.current == "off") {
        Icon(NovaIcons.Refresh, contentDescription = null, modifier = modifier, tint = color)
    } else {
        LoadingIndicator(modifier, color = color)
    }
}

/** Botão principal do Material Expressive (altura média, forma que morfa). */
@Composable
fun CtaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    tonal: Boolean = false,
) {
    val h = ButtonDefaults.MediumContainerHeight
    val content: @Composable RowScope.() -> Unit = {
        if (loading) {
            BusyIndicator(Modifier.size(ButtonDefaults.iconSizeFor(h)), color = LocalContentColor.current)
            Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(h)))
        }
        Text(text, style = ButtonDefaults.textStyleFor(h), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val m = modifier.fillMaxWidth().heightIn(min = h)
    if (tonal) {
        FilledTonalButton(
            onClick = onClick,
            modifier = m,
            enabled = enabled && !loading,
            shapes = ButtonDefaults.shapesFor(h),
            contentPadding = ButtonDefaults.contentPaddingFor(h),
            content = content,
        )
    } else {
        Button(
            onClick = onClick,
            modifier = m,
            enabled = enabled && !loading,
            shapes = ButtonDefaults.shapesFor(h),
            contentPadding = ButtonDefaults.contentPaddingFor(h),
            content = content,
        )
    }
}

/** Seletor segmentado em pílula, usado em Ajustes. */
@Composable
fun <T> PillSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            val bg by animateColorAsState(
                if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "sel",
            )
            val fg by animateColorAsState(
                if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "selfg",
            )
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(bg)
                    .clickable { onSelect(value) }
                    .heightIn(min = 48.dp)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Texto traduzido de um erro do monitoramento. */
@Composable
fun MonitorError.displayText(): String = when (this) {
    MonitorError.Searching -> stringResource(R.string.notif_searching)
    MonitorError.ConsoleNotFound -> stringResource(R.string.error_console_not_found)
    MonitorError.NoConnection -> stringResource(R.string.notif_no_connection)
    MonitorError.NoResponse -> stringResource(R.string.error_no_response)
    MonitorError.InvalidToken -> stringResource(R.string.error_invalid_token)
    MonitorError.BadCredentials -> stringResource(R.string.error_bad_credentials)
    is MonitorError.Http -> stringResource(R.string.error_http, code)
    is MonitorError.Generic -> text ?: stringResource(R.string.error_generic)
}

/** Faixa informativa tonal (dica, aviso, FTP pausado). */
@Composable
fun InfoBanner(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.tertiaryContainer,
    content: Color = MaterialTheme.colorScheme.onTertiaryContainer,
    icon: ImageVector = NovaIcons.Info,
    action: (@Composable () -> Unit)? = null,
) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = container,
        contentColor = content,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            action?.invoke()
        }
    }
}

/** Faixa de erro com o ícone de alerta. */
@Composable
fun ErrorBanner(error: MonitorError, modifier: Modifier = Modifier) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(NovaIcons.Warning, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(error.displayText(), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
