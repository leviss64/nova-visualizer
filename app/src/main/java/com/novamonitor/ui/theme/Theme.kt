package com.novamonitor.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.graphics.ColorUtils
import com.novamonitor.util.findActivity

/** Paleta escolhida: "nova" (padrão espacial) ou "dynamic" (Material You). */
val LocalAppPalette = staticCompositionLocalOf { "nova" }

/** Nível de animação: "full", "medium", "fast" ou "off". */
val LocalMotionLevel = staticCompositionLocalOf { "full" }

/** Esquema de movimento "desligado": tudo instantâneo. */
private object InstantMotion : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = snap()
}

/** Esquema de movimento "rápido": as mesmas transições, em menos tempo. */
private object FastMotion : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = tween(180)
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = tween(110)
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = tween(260)
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = tween(140)
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = tween(90)
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = tween(200)
}

/**
 * Tema do app: Material 3 Expressive com a paleta Nova (espacial) ou o
 * Material You (Android 12+), e o esquema de movimento expressivo.
 */
@Composable
fun NovaTheme(
    themeMode: String,
    palette: String,
    amoled: Boolean = false,
    motion: String = "full",
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val baseScheme: ColorScheme = when {
        palette == "dynamic" && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> NovaDarkScheme
        else -> NovaLightScheme
    }
    val scheme = if (amoled && dark) baseScheme.amoled() else baseScheme

    // Os ícones das barras do sistema seguem o tema do app, não o do aparelho.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalAppPalette provides palette,
        LocalMotionLevel provides motion,
    ) {
        val motionScheme = when (motion) {
            "medium" -> MotionScheme.standard()
            "fast" -> FastMotion
            "off" -> InstantMotion
            else -> MotionScheme.expressive()
        }
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = motionScheme,
            typography = NovaTypography,
            shapes = NovaShapes,
            content = content,
        )
    }
}

/**
 * Preto puro (AMOLED): zera as superfícies mantendo as cores de destaque
 * da paleta escolhida.
 */
private fun ColorScheme.amoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF101010),
    surfaceContainerHigh = Color(0xFF161616),
    surfaceContainerHighest = Color(0xFF1D1D1D),
    surfaceVariant = Color(0xFF1D1D1D),
    surfaceBright = Color(0xFF2A2A2A),
)

/**
 * Par de cores tonais (container + conteúdo) a partir de um acento livre:
 * preserva o matiz do sensor e garante contraste no claro e no escuro.
 */
@Composable
fun tonal(color: Color): Pair<Color, Color> {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color.toArgb(), hsl)
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val container = Color.hsl(
        hsl[0],
        (hsl[1] * .7f).coerceAtMost(.75f),
        if (light) .88f else .26f,
    )
    val content = Color.hsl(
        hsl[0],
        hsl[1].coerceAtMost(.8f),
        if (light) .3f else .82f,
    )
    return container to content
}
