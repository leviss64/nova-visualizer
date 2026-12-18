package com.novamonitor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.novamonitor.R
import com.novamonitor.util.findActivity
import com.novamonitor.util.isIgnoringBatteryOptimizations
import com.novamonitor.util.requestIgnoreBatteryOptimizations
import com.novamonitor.ui.components.NovaDock
import com.novamonitor.ui.components.UpdateDialog
import com.novamonitor.ui.onboarding.Onboarding
import com.novamonitor.ui.onboarding.WelcomeFlow
import com.novamonitor.ui.screens.BackupScreen
import com.novamonitor.ui.screens.CockpitScreen
import com.novamonitor.ui.screens.DashboardScreen
import com.novamonitor.ui.screens.FilesScreen
import com.novamonitor.ui.screens.LoginScreen
import com.novamonitor.ui.screens.SettingsScreen
import com.novamonitor.ui.theme.LocalMotionLevel
import com.novamonitor.ui.theme.NovaTheme
import kotlinx.coroutines.launch

/** Raiz: tema expressivo + alternância entre conexão e o app conectado. */
@Composable
fun NovaApp(vm: NovaViewModel = viewModel()) {
    val themeMode by vm.themeMode.collectAsStateWithLifecycle()
    val palette by vm.palette.collectAsStateWithLifecycle()
    val amoled by vm.amoled.collectAsStateWithLifecycle()
    val motion by vm.motion.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val version = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "2.0"
    }
    var showWelcome by remember { mutableStateOf(Onboarding.shouldShow(context, version)) }
    val firstBoot = remember { Onboarding.isFirstBoot(context) }
    val replay by vm.welcomeRequested.collectAsStateWithLifecycle()
    LaunchedEffect(replay) {
        if (replay) {
            showWelcome = true
            vm.consumeWelcome()
        }
    }
    NovaTheme(themeMode, palette, amoled, motion) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {            val level = LocalMotionLevel.current
            val cockpit by vm.cockpit.collectAsStateWithLifecycle()
            val immersive = LocalImmersive.current
            LaunchedEffect(cockpit) { immersive?.setCockpitMode(cockpit) }
            fun dur(base: Int) = when (level) {
                "medium" -> (base * .7f).toInt()
                "fast" -> (base * .4f).toInt()
                "off" -> 1
                else -> base
            }
            Box(Modifier.fillMaxSize()) {
                val conn by vm.conn.collectAsStateWithLifecycle()
                LaunchedEffect(conn.connected) {
                    if (!conn.connected && cockpit) vm.setCockpit(false)
                }
                // Pede o uso irrestrito de bateria uma vez por execução quando
                // conecta: sem ele o Android suspende a coleta em segundo plano.
                var askedBattery by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(conn.connected) {
                    if (conn.connected && !askedBattery && !context.isIgnoringBatteryOptimizations()) {
                        askedBattery = true
                        context.requestIgnoreBatteryOptimizations()
                    }
                }
                AnimatedContent(
                    targetState = cockpit && conn.connected,
                    transitionSpec = {
                        (fadeIn(tween(dur(240))) + scaleIn(initialScale = .94f)) togetherWith fadeOut(tween(dur(120)))
                    },
                    label = "cockpit",
                ) { inCockpit ->
                    if (inCockpit) {
                        CockpitScreen(vm)
                    } else {
                        AnimatedContent(
                            targetState = conn.connected,
                            transitionSpec = {
                                (fadeIn(tween(dur(450))) + scaleIn(initialScale = .96f)) togetherWith fadeOut(tween(dur(200)))
                            },
                            label = "root",
                        ) { connected ->
                            if (connected) MainScreen(vm) else LoginScreen(vm)
                        }
                    }
                }
                AnimatedVisibility(
                    visible = showWelcome,
                    enter = fadeIn(tween(dur(400))) + scaleIn(initialScale = .94f),
                    exit = fadeOut(tween(dur(200))) + scaleOut(targetScale = .96f),
                ) {
                    WelcomeFlow(version, firstBoot) {
                        Onboarding.markSeen(context, version)
                        showWelcome = false
                    }
                }
                val autoUpdate by vm.autoUpdate.collectAsStateWithLifecycle()
                val update by vm.update.collectAsStateWithLifecycle()
                var dismissedUpdate by remember { mutableStateOf<String?>(null) }
                val updateInfo = update.info
                if (!showWelcome && autoUpdate && updateInfo != null && updateInfo.version != dismissedUpdate) {
                    UpdateDialog(
                        update = update,
                        onDownload = vm::downloadUpdate,
                        onInstall = vm::installUpdate,
                        onDismiss = { dismissedUpdate = updateInfo.version },
                    )
                }
            }
        }
    }
}

@Composable
private fun MainScreen(vm: NovaViewModel) {
    // Abas arrastáveis para o lado, como no Orion: o dock e o pager
    // compartilham a mesma página.
    val pager = rememberPagerState(pageCount = { MainTab.entries.size })
    val scope = rememberCoroutineScope()
    val off = LocalMotionLevel.current == "off"
    // Cada aba mantém scroll, diálogos e seleção enquanto está fora de cena.
    val saved = rememberSaveableStateHolder()
    var navShown by rememberSaveable { mutableStateOf(true) }
    val current = MainTab.entries[pager.currentPage]
    val dockLabels by vm.dockLabels.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val message by vm.session.messages.collectAsStateWithLifecycle()

    LaunchedEffect(message) {
        val text = message
        if (text != null) {
            snackbar.showSnackbar(text)
            vm.session.clearMessage()
        }
    }

    LaunchedEffect(pager.currentPage) { navShown = true }

    // Voltar: fecha a aba atual antes de sair; na raiz pede confirmação.
    // Nas telas internas (ex.: pasta do FTP) o BackHandler delas assume.
    val context = LocalContext.current
    var confirmExit by rememberSaveable { mutableStateOf(false) }
    BackHandler {
        if (pager.currentPage != 0) {
            scope.launch {
                if (off) pager.scrollToPage(0) else pager.animateScrollToPage(0)
            }
        } else {
            confirmExit = true
        }
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text(stringResource(R.string.exit_title)) },
            text = { Text(stringResource(R.string.exit_message)) },
            confirmButton = {
                Button(onClick = {
                    confirmExit = false
                    vm.disconnect()
                    context.findActivity()?.finish()
                }) { Text(stringResource(R.string.exit_confirm)) }
            },
            dismissButton = {
                TextButton({ confirmExit = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    // O dock some ao rolar para baixo e volta ao rolar para cima.
    val hideOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -8f) navShown = false
                else if (available.y > 8f) navShown = true
                return Offset.Zero
            }
        }
    }

    Box(Modifier.fillMaxSize().nestedScroll(hideOnScroll)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            key = { it },
            // Com animações desligadas, a página assenta na hora.
            flingBehavior = if (off) {
                PagerDefaults.flingBehavior(state = pager, snapAnimationSpec = tween(1))
            } else {
                PagerDefaults.flingBehavior(state = pager)
            },
        ) { page ->
            saved.SaveableStateProvider(MainTab.entries[page].name) {
                when (MainTab.entries[page]) {
                    MainTab.DASHBOARD -> DashboardScreen(vm)
                    MainTab.FILES -> FilesScreen(vm)
                    MainTab.BACKUP -> BackupScreen(vm)
                    MainTab.SETTINGS -> SettingsScreen(vm)
                }
            }
        }
        AnimatedVisibility(
            visible = navShown,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } +
                fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = slideOutVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } +
                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
        ) {
            NovaDock(
                tabs = MainTab.entries.toList(),
                selected = current,
                onSelect = {
                    scope.launch {
                        if (off) pager.scrollToPage(it.ordinal) else pager.animateScrollToPage(it.ordinal)
                    }
                },
                labels = dockLabels,
            )
        }
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp),
        )
    }
}
