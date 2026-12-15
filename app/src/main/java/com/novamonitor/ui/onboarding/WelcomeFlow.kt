package com.novamonitor.ui.onboarding

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.novamonitor.R
import com.novamonitor.ui.components.NovaIcons
import com.novamonitor.ui.theme.LocalMotionLevel
import kotlinx.coroutines.launch

/** Marca que a apresentação já foi vista para esta versão. */
object Onboarding {
    private const val PREFS = "nova_ui"
    private const val KEY_VERSION = "version_app"
    private const val KEY_FIRST = "first_boot_done"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isFirstBoot(context: Context): Boolean =
        !prefs(context).getBoolean(KEY_FIRST, false)

    /**
     * Mostra a apresentação no primeiro boot ou quando a versão instalada é
     * MAIOR que a última vista (ex.: guardado 2.0, instalou 2.1 → mostra e
     * regrava). Mesma versão ou downgrade não mostram nada, evitando falsos
     * positivos.
     */
    fun shouldShow(context: Context, version: String): Boolean {
        val stored = prefs(context).getString(KEY_VERSION, null) ?: return true
        return compareVersions(version, stored) > 0
    }

    fun markSeen(context: Context, version: String) {
        prefs(context).edit()
            .putString(KEY_VERSION, version)
            .putBoolean(KEY_FIRST, true)
            .apply()
    }

    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.split('.', '-', '+').map { it.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrNull(i) ?: 0) - (pb.getOrNull(i) ?: 0)
            if (d != 0) return d
        }
        return 0
    }
}

private data class TourPage(
    val icon: ImageVector,
    val title: String,
    val body: String?,
    val bullets: List<String>,
    val shapeIndex: Int,
)

/**
 * Boas-vindas + changelog + um tour por aba, com pager, dots animados e uma
 * forma expressiva girando atrás do ícone de cada página.
 */
@Composable
fun WelcomeFlow(version: String, firstBoot: Boolean = false, onDone: () -> Unit) {
    // Voltar age como "Pular": não fecha o app no meio da apresentação.
    androidx.activity.compose.BackHandler { onDone() }
    val pages = listOf(
        TourPage(
            icon = NovaIcons.MonitorHeart,
            title = stringResource(R.string.app_name),
            body = stringResource(R.string.welcome_body),
            bullets = emptyList(),
            shapeIndex = 0,
        ),
        TourPage(
            icon = NovaIcons.Star,
            title = if (firstBoot) stringResource(R.string.changelog_title_first)
            else stringResource(R.string.changelog_title, version),
            body = null,
            bullets = listOf(
                stringResource(R.string.changelog_native),
                stringResource(R.string.changelog_expressive),
                stringResource(R.string.changelog_cockpit),
                stringResource(R.string.changelog_themes),
                stringResource(R.string.changelog_languages),
                stringResource(R.string.changelog_monitor),
                stringResource(R.string.changelog_targets),
                stringResource(R.string.changelog_ftp),
                stringResource(R.string.changelog_updater),
                stringResource(R.string.changelog_notifications),
            ),
            shapeIndex = 1,
        ),
        TourPage(
            icon = NovaIcons.Dashboard,
            title = stringResource(R.string.nav_dashboard),
            body = stringResource(R.string.tour_painel_body),
            bullets = listOf(
                stringResource(R.string.tour_painel_1),
                stringResource(R.string.tour_painel_2),
                stringResource(R.string.tour_painel_3),
            ),
            shapeIndex = 2,
        ),
        TourPage(
            icon = NovaIcons.Folder,
            title = stringResource(R.string.nav_files),
            body = stringResource(R.string.tour_files_body),
            bullets = listOf(
                stringResource(R.string.tour_files_1),
                stringResource(R.string.tour_files_2),
                stringResource(R.string.tour_files_3),
            ),
            shapeIndex = 3,
        ),
        TourPage(
            icon = NovaIcons.Inventory2,
            title = stringResource(R.string.nav_backup),
            body = stringResource(R.string.tour_backup_body),
            bullets = listOf(
                stringResource(R.string.tour_backup_1),
                stringResource(R.string.tour_backup_2),
                stringResource(R.string.tour_backup_3),
            ),
            shapeIndex = 4,
        ),
        TourPage(
            icon = NovaIcons.Settings,
            title = stringResource(R.string.nav_settings),
            body = stringResource(R.string.tour_settings_body),
            bullets = listOf(
                stringResource(R.string.tour_settings_1),
                stringResource(R.string.tour_settings_2),
                stringResource(R.string.tour_settings_3),
                stringResource(R.string.tour_settings_4),
            ),
            shapeIndex = 5,
        ),
        TourPage(
            icon = NovaIcons.Speed,
            title = stringResource(R.string.cockpit_name),
            body = stringResource(R.string.tour_cockpit_body),
            bullets = listOf(
                stringResource(R.string.tour_cockpit_1),
                stringResource(R.string.tour_cockpit_2),
                stringResource(R.string.tour_cockpit_3),
            ),
            shapeIndex = 2,
        ),
        TourPage(
            icon = NovaIcons.CheckCircle,
            title = stringResource(R.string.welcome_done_title),
            body = stringResource(R.string.welcome_done_body),
            bullets = emptyList(),
            shapeIndex = 0,
        ),
    )
    val pager = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val off = LocalMotionLevel.current == "off"
    fun goTo(page: Int) {
        scope.launch {
            if (off) pager.scrollToPage(page) else pager.animateScrollToPage(page)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Consome toques fora dos controles: o formulário de trás não recebe nada.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Spacer(Modifier.weight(1f))
            if (pager.currentPage < pages.lastIndex) {
                TextButton({ onDone() }) { Text(stringResource(R.string.welcome_skip)) }
            }
        }

        HorizontalPager(
            pager,
            Modifier.weight(1f),
            flingBehavior = if (off) {
                PagerDefaults.flingBehavior(state = pager, snapAnimationSpec = tween(1))
            } else {
                PagerDefaults.flingBehavior(state = pager)
            },
        ) { index ->
            val page = pages[index]
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                TourHero(page.icon, page.shapeIndex)
                Spacer(Modifier.height(26.dp))
                Text(
                    page.title,
                    style = MaterialTheme.typography.headlineMediumEmphasized,
                    textAlign = TextAlign.Center,
                )
                page.body?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                if (page.bullets.isNotEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        page.bullets.forEach { bullet ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(24.dp).clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        NovaIcons.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    bullet,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PagerDots(pages.size, pager.currentPage)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (pager.currentPage > 0) {
                    TextButton({
                        goTo(pager.currentPage - 1)
                    }) { Text(stringResource(R.string.welcome_back)) }
                }
                Spacer(Modifier.weight(1f))
                val h = ButtonDefaults.MediumContainerHeight
                Button(
                    onClick = {
                        if (pager.currentPage == pages.lastIndex) onDone()
                        else goTo(pager.currentPage + 1)
                    },
                    shapes = ButtonDefaults.shapesFor(h),
                    contentPadding = ButtonDefaults.contentPaddingFor(h),
                ) {
                    Text(
                        if (pager.currentPage == pages.lastIndex) {
                            stringResource(R.string.welcome_start)
                        } else {
                            stringResource(R.string.welcome_next)
                        },
                        style = ButtonDefaults.textStyleFor(h),
                    )
                }
            }
        }
    }
}

/** Forma expressiva girando devagar, com o ícone no centro (que não gira). */
@Composable
private fun TourHero(icon: ImageVector, shapeIndex: Int) {
    val shapes = listOf(
        MaterialShapes.Cookie9Sided,
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Sunny,
        MaterialShapes.Flower,
        MaterialShapes.Gem,
        MaterialShapes.Pentagon,
    )
    val shape = shapes[shapeIndex % shapes.size].toShape()
    val off = LocalMotionLevel.current == "off"
    val rotation: Float
    val pulse: Float
    if (off) {
        rotation = 0f
        pulse = 1f
    } else {
        val transition = rememberInfiniteTransition(label = "hero")
        val r by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(18_000, easing = LinearEasing)),
            label = "rotation",
        )
        val p by transition.animateFloat(
            initialValue = 1f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(1_800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "pulse",
        )
        rotation = r
        pulse = p
    }
    Box(
        Modifier
            .size(168.dp)
            .graphicsLayer {
                rotationZ = rotation
                scaleX = pulse
                scaleY = pulse
            }
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(64.dp).graphicsLayer { rotationZ = -rotation },
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun PagerDots(count: Int, current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            val on = i == current
            val width by animateDpAsState(
                if (on) 22.dp else 8.dp,
                MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "dotW",
            )
            val color by animateColorAsState(
                if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "dotC",
            )
            Box(
                Modifier
                    .height(8.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}
