package com.novamonitor.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.novamonitor.ui.MainTab

/**
 * Dock flutuante em pílula, no padrão do Orion: cada item tem sua pílula
 * animada, o rótulo da aba ativa expande e o ícone dá um "pop" de escala.
 */
@Composable
fun NovaDock(
    tabs: List<MainTab>,
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
    labels: Boolean = true,
) {
    Surface(
        modifier = modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
        shadowElevation = 8.dp,
    ) {
        Row(
            Modifier.padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val on = tab == selected
                val effectSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
                val sizeSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()

                val bg by animateColorAsState(
                    if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    effectSpec,
                    label = "dockbg",
                )
                val fg by animateColorAsState(
                    if (on) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    effectSpec,
                    label = "dockfg",
                )

                // Mesmo pop do Orion: o ícone entra em .7 e volta com a mola.
                val pop = remember { Animatable(1f) }
                val popSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                LaunchedEffect(on) {
                    if (on) {
                        pop.snapTo(.7f)
                        pop.animateTo(1f, popSpec)
                    }
                }

                Row(
                    Modifier
                        .springClickable(CircleShape) { onSelect(tab) }
                        .background(bg, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        tab.icon,
                        contentDescription = stringResource(tab.label),
                        tint = fg,
                        modifier = Modifier.size(22.dp).graphicsLayer {
                            scaleX = pop.value
                            scaleY = pop.value
                        },
                    )
                    AnimatedVisibility(
                        on && labels,
                        enter = expandHorizontally(MaterialTheme.motionScheme.fastEffectsSpec()) + fadeIn(),
                        exit = shrinkHorizontally(MaterialTheme.motionScheme.fastEffectsSpec()) + fadeOut(),
                    ) {
                        Text(
                            stringResource(tab.label),
                            Modifier.padding(start = 8.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = fg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
