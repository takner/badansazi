package tech.levian.body.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import java.time.Instant
import kotlinx.coroutines.launch
import tech.levian.body.contract.AppContainer
import tech.levian.body.model.*
import tech.levian.body.ui.format.errorMessageRes
import tech.levian.body.ui.session.*
import tech.levian.body.ui.theme.BadansaziTheme

private sealed interface AppScreen {
    data object Home : AppScreen
    data class Preview(val variant: SessionVariant) : AppScreen
    data object Active : AppScreen
    data class Summary(val summary: SessionSummary) : AppScreen
}

/**
 * Root Compose UI wired against AppContainer.
 * Connects Home <-> Session Preview <-> Active Session <-> Session Summary.
 * B3 expands Home and Onboarding on top of this shell.
 */
@Composable
fun AppRoot(
    dependencies: AppContainer,
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    nowProvider: () -> Instant = Instant::now,
    armingDelayMs: Long = 400L,
    reduceMotion: Boolean? = null,
) {
    BadansaziTheme(darkTheme = darkTheme) {
        AppRootContent(
            dependencies = dependencies,
            nowProvider = nowProvider,
            armingDelayMs = armingDelayMs,
            reduceMotion = reduceMotion,
        )
    }
}

@Composable
private fun AppRootContent(
    dependencies: AppContainer,
    nowProvider: () -> Instant,
    armingDelayMs: Long,
    reduceMotion: Boolean?,
) {
    val scope = rememberCoroutineScope()

    val gate by dependencies.health.gate.collectAsState(initial = null)
    val active by dependencies.session.active.collectAsState(initial = null)
    val timerState by dependencies.timer.state.collectAsState(initial = TimerState.Idle)
    val nextPreview by dependencies.plan.next.collectAsState(initial = null)
    val equipment by dependencies.equipment.equipment.collectAsState(initial = emptyList())
    val onboarding by dependencies.onboarding.state.collectAsState(initial = OnboardingState())
    val historySessions by dependencies.history.sessions.collectAsState(initial = emptyList())

    val dumbbellMode = onboarding.gym?.dumbbellMode ?: DumbbellEntryMode.PER_HAND

    var screen by remember { mutableStateOf<AppScreen>(AppScreen.Home) }
    var previewModel by remember { mutableStateOf<SessionPreview?>(null) }
    var previewSwaps by remember { mutableStateOf<Map<Int, Exercise>>(emptyMap()) }
    var previewSwapTarget by remember { mutableStateOf<Pair<PlannedSlot, List<Exercise>>?>(null) }
    var previewErrorRes by remember { mutableStateOf<Int?>(null) }

    // Keep preview synced whenever user switches variant
    LaunchedEffect(screen, nextPreview) {
        val current = screen
        if (current is AppScreen.Preview) {
            previewModel = dependencies.plan.preview(current.variant) ?: nextPreview
        }
    }

    // If session disappears while on Active screen (e.g. finished externally), return to Home
    LaunchedEffect(active, screen) {
        if (screen is AppScreen.Active && active == null) {
            screen = AppScreen.Home
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (val current = screen) {
            AppScreen.Home -> {
                HomeScreen(
                    gate = gate,
                    activeSession = active,
                    timerState = timerState,
                    preview = nextPreview,
                    historyCount = historySessions.size,
                    nowProvider = nowProvider,
                    onResumeSession = { screen = AppScreen.Active },
                    onFinishActiveSession = {
                        scope.launch {
                            val summary = dependencies.session.finish()
                            screen = AppScreen.Summary(summary)
                        }
                    },
                    onOpenPreview = { variant ->
                        previewSwaps = emptyMap()
                        previewErrorRes = null
                        screen = AppScreen.Preview(variant)
                    },
                )
            }

            is AppScreen.Preview -> {
                val preview = previewModel ?: nextPreview
                if (preview != null) {
                    SessionPreviewScreen(
                        preview = preview,
                        swaps = previewSwaps,
                        equipment = equipment,
                        dumbbellMode = dumbbellMode,
                        errorMessage = previewErrorRes?.let { stringResource(it) },
                        exerciseName = { id -> dependencies.catalog.exercise(id)?.nameFa ?: id },
                        equipmentName = { type -> equipment.firstOrNull { it.type == type }?.nameFa ?: type },
                        onSelectVariant = { variant ->
                            previewSwaps = emptyMap()
                            previewErrorRes = null
                            screen = AppScreen.Preview(variant)
                        },
                        onRequestSwap = { slot ->
                            scope.launch {
                                val subs = dependencies.plan.substitutes(preview.type, slot.order)
                                previewSwapTarget = slot to subs
                            }
                        },
                        onStart = {
                            scope.launch {
                                val swapIds = previewSwaps.mapValues { it.value.id }
                                when (val result = dependencies.session.start(preview.variant, swapIds)) {
                                    is StartResult.Started, is StartResult.AlreadyActive -> {
                                        previewErrorRes = null
                                        screen = AppScreen.Active
                                    }
                                    else -> {
                                        previewErrorRes = result.errorMessageRes()
                                    }
                                }
                            }
                        },
                        onBack = { screen = AppScreen.Home },
                    )

                    previewSwapTarget?.let { (slot, candidates) ->
                        SubstitutePickerSheet(
                            originalExerciseName = slot.exercise.nameFa,
                            substitutes = candidates,
                            dumbbellMode = dumbbellMode,
                            allowSkipSlot = false,
                            onSelect = { chosen ->
                                previewSwaps = previewSwaps + (slot.order to chosen)
                                previewSwapTarget = null
                            },
                            onSkipSlot = { previewSwapTarget = null },
                            onDismiss = { previewSwapTarget = null },
                        )
                    }
                }
            }

            AppScreen.Active -> {
                val session = active
                if (session != null) {
                    ActiveSessionScreen(
                        dependencies = dependencies,
                        active = session,
                        timerState = timerState,
                        equipment = equipment,
                        dumbbellMode = dumbbellMode,
                        nowProvider = nowProvider,
                        armingDelayMs = armingDelayMs,
                        reduceMotion = reduceMotion,
                        onGoHome = { screen = AppScreen.Home },
                        onSessionFinished = { summary -> screen = AppScreen.Summary(summary) },
                    )
                }
            }

            is AppScreen.Summary -> {
                SessionSummaryScreen(
                    summary = current.summary,
                    dumbbellMode = dumbbellMode,
                    exerciseLookup = dependencies.catalog::exercise,
                    equipmentLookup = { id -> equipment.firstOrNull { it.id == id } },
                    onBackHome = { screen = AppScreen.Home },
                )
            }
        }
    }
}
