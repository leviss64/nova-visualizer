package com.novamonitor.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.novamonitor.R
import com.novamonitor.ui.theme.LocalMotionLevel
import kotlinx.coroutines.delay

/** Shape que interpola entre dois polígonos do MaterialShapes. */
private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress)
        path.transform(android.graphics.Matrix().apply { setScale(size.width, size.height) })
        return Outline.Generic(path.asComposePath())
    }
}

/**
 * Marca do app (Nova em órbita) dentro de uma forma expressiva que muda:
 * sozinha quando [autoPlay], ou a cada [trigger] (toque).
 */
@Composable
fun MorphingOrbitMark(
    dimension: Dp,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = false,
    trigger: Int = 0,
    intervalMs: Long = 3600L,
) {
    val shapes = remember {
        listOf(
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Sunny,
            MaterialShapes.Flower,
            MaterialShapes.Gem,
            MaterialShapes.Pentagon,
        )
    }
    var index by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(1f) }
    // Intervalos curtos usam a mola rápida para o morfo acompanhar o ritmo.
    val spec = if (intervalMs <= 800L) {
        MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    } else {
        MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    }
    val off = LocalMotionLevel.current == "off"

    LaunchedEffect(trigger) {
        if (trigger > 0 && !off) {
            index += 1
            progress.snapTo(0f)
            progress.animateTo(1f, spec)
        }
    }
    LaunchedEffect(autoPlay, off) {
        if (autoPlay && !off) {
            while (true) {
                delay(intervalMs)
                index += 1
                progress.snapTo(0f)
                progress.animateTo(1f, spec)
            }
        }
    }

    val from = shapes[(index - 1).mod(shapes.size)]
    val to = shapes[index.mod(shapes.size)]
    val morph = remember(from, to) { Morph(from, to) }

    Box(modifier.size(dimension), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    rotationZ = (index - 1 + progress.value) * 90f
                    shape = MorphShape(morph, progress.value)
                    clip = true
                }
                .background(MaterialTheme.colorScheme.primaryContainer),
        )
        Icon(
            painterResource(R.drawable.ic_notificacao),
            contentDescription = null,
            modifier = Modifier.size(dimension * .66f),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}
