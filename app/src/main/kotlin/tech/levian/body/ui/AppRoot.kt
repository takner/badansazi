package tech.levian.body.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.contract.AppContainer
import tech.levian.body.contract.StorageAction
import tech.levian.body.model.*
import tech.levian.body.ui.format.errorMessageRes
import tech.levian.body.ui.format.messageRes
import tech.levian.body.ui.health.HealthManagementScreen
import tech.levian.body.ui.health.HealthTab
import tech.levian.body.ui.onboarding.EquipmentEditorScreen
import tech.levian.body.ui.onboarding.OnboardingWizardScreen
import tech.levian.body.ui.session.*
import tech.levian.body.ui.theme.BadansaziTheme
import tech.levian.body.ui.theme.BadansaziThemeTokens

private sealed interface AppScreen {
    data object Home : AppScreen
    data class Preview(val variant: SessionVariant) : AppScreen
    data object Active : AppScreen
    data class Summary(val summary: SessionSummary) : AppScreen
    data class Health(val tab: HealthTab, val fromSpecialist: Boolean) : AppScreen
    data object Equipment : AppScreen
}

/**
 * Root Compose UI wired against AppContainer.
 * Connects Onboarding <-> Home <-> Health/Limits <-> Equipment <-> Preview <-> Active Session <-> Summary.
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
    val screening by dependencies.health.screening.collectAsState(initial = HealthScreening(HealthAnswers()))
    val active by dependencies.session.active.collectAsState(initial = null)
    val timerState by dependencies.timer.state.collectAsState(initial = TimerState.Idle)
    val nextPreview by dependencies.plan.next.collectAsState(initial = null)
    val equipment by dependencies.equipment.equipment.collectAsState(initial = emptyList())
    val onboarding by dependencies.onboarding.state.collectAsState(initial = null)
    val historySessions by dependencies.history.sessions.collectAsState(initial = emptyList())

    val today = remember(nowProvider) {
        nowProvider().atZone(ZoneId.systemDefault()).toLocalDate()
    }

    val currentOnboarding = onboarding ?: return
    val dumbbellMode = currentOnboarding.gym?.dumbbellMode ?: DumbbellEntryMode.PER_HAND

    var screen by remember { mutableStateOf<AppScreen>(AppScreen.Home) }
    var previewModel by remember { mutableStateOf<SessionPreview?>(null) }
    var previewSwaps by remember { mutableStateOf<Map<Int, Exercise>>(emptyMap()) }
    var previewSwapTarget by remember { mutableStateOf<Pair<PlannedSlot, List<Exercise>>?>(null) }
    var previewErrorRes by remember { mutableStateOf<Int?>(null) }
    var homeFinishErrorRes by remember { mutableStateOf<Int?>(null) }
    var storageFailure by remember { mutableStateOf<StorageAction?>(null) }

    LaunchedEffect(dependencies.storageFailures) {
        dependencies.storageFailures.collect { action ->
            storageFailure = action
        }
    }

    // Keep preview synced whenever user switches variant or underlying plan updates
    LaunchedEffect(screen, nextPreview) {
        val current = screen
        if (current is AppScreen.Preview) {
            previewModel = dependencies.plan.preview(current.variant) ?: nextPreview
        }
    }

    // If session disappears while on Active screen, return to Home
    LaunchedEffect(active, screen) {
        if (screen is AppScreen.Active && active == null) {
            screen = AppScreen.Home
        }
    }

    // While onboarding is incomplete, show OnboardingWizard (unless user opened specialist limits from closed gate)
    val inOnboarding = currentOnboarding.currentStep != OnboardingStep.COMPLETE
    val colors = BadansaziThemeTokens.colors

    Surface(
        color = colors.bg,
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (inOnboarding && screen !is AppScreen.Health) {
                OnboardingWizardScreen(
                    state = currentOnboarding,
                    gate = gate ?: TrainingGate.NeedsScreening,
                    screening = screening,
                    equipment = equipment,
                    nowProvider = nowProvider,
                    today = today,
                    onSaveStep = { step ->
                        scope.launch { dependencies.onboarding.save(step) }
                    },
                    onConfirmClearance = { date ->
                        scope.launch { dependencies.health.confirmClearance(date) }
                    },
                    onOpenSpecialistLimits = {
                        screen = AppScreen.Health(tab = HealthTab.LIMITS, fromSpecialist = true)
                    },
                )
            } else {
                when (val current = screen) {
                    AppScreen.Home -> {
                        val finishFromHome: () -> Unit = {
                            scope.launch {
                                val summary = dependencies.session.finish()
                                if (summary != null) {
                                    homeFinishErrorRes = null
                                    screen = AppScreen.Summary(summary)
                                } else {
                                    homeFinishErrorRes = R.string.session_finish_failed
                                }
                            }
                        }
                        HomeScreen(
                            gate = gate,
                            screening = screening,
                            onboarding = currentOnboarding,
                            activeSession = active,
                            timerState = timerState,
                            preview = nextPreview,
                            historyCount = historySessions.size,
                            nowProvider = nowProvider,
                            onResumeSession = {
                                homeFinishErrorRes = null
                                screen = AppScreen.Active
                            },
                            onFinishActiveSession = finishFromHome,
                            finishErrorRes = homeFinishErrorRes,
                            onRetryFinish = finishFromHome,
                            onOpenPreview = { variant ->
                                previewSwaps = emptyMap()
                                previewErrorRes = null
                                screen = AppScreen.Preview(variant)
                            },
                            onConfirmClearance = {
                                scope.launch { dependencies.health.confirmClearance(today) }
                            },
                            onOpenHealth = { fromSpecialist ->
                                screen = AppScreen.Health(tab = HealthTab.LIMITS, fromSpecialist = fromSpecialist)
                            },
                            onOpenHealthQuestionnaire = {
                                screen = AppScreen.Health(tab = HealthTab.QUESTIONNAIRE, fromSpecialist = false)
                            },
                            onOpenEquipment = { screen = AppScreen.Equipment },
                        )
                    }

                    is AppScreen.Health -> {
                        HealthManagementScreen(
                            gate = gate ?: TrainingGate.NeedsScreening,
                            screening = screening,
                            initialTab = current.tab,
                            initialFromSpecialist = current.fromSpecialist,
                            today = today,
                            onUpdateAnswers = { updated ->
                                scope.launch { dependencies.health.update(updated) }
                            },
                            onSaveMovementLimits = { tags, fromSpec, note ->
                                scope.launch { dependencies.health.setMovementLimits(tags, fromSpec, note) }
                            },
                            onConfirmClearance = { date ->
                                scope.launch { dependencies.health.confirmClearance(date) }
                            },
                            onBack = { screen = AppScreen.Home },
                        )
                    }

                    AppScreen.Equipment -> {
                        EquipmentEditorScreen(
                            initialItems = equipment,
                            initialDumbbellMode = dumbbellMode,
                            onSave = { updatedItems, updatedMode ->
                                scope.launch {
                                    updatedItems.forEach { item ->
                                        dependencies.equipment.update(item)
                                    }
                                    dependencies.onboarding.save(OnboardingAnswer.Gym(updatedItems, updatedMode))
                                    screen = AppScreen.Home
                                }
                            },
                            onBack = { screen = AppScreen.Home },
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
                                onAnswerStillInPain = { exerciseId, yes ->
                                    scope.launch {
                                        dependencies.plan.answerStillInPain(exerciseId, yes)
                                        previewModel = dependencies.plan.preview(current.variant) ?: nextPreview
                                    }
                                },
                                onReactivateManually = { exerciseId ->
                                    scope.launch {
                                        dependencies.plan.reactivateManually(exerciseId)
                                        previewModel = dependencies.plan.preview(current.variant) ?: nextPreview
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

            // Calm storage failure overlay banner (never loses context, clearly explains what to do)
            storageFailure?.let { action ->
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .displayCutoutPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.painBg)
                        .border(1.5.dp, colors.painBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("storage_failure_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(action.messageRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.painInk,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        onClick = { storageFailure = null },
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .testTag("dismiss_storage_failure_button"),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.bgElev,
                        border = BorderStroke(1.dp, colors.painBorder),
                    ) {
                        Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.dismiss_banner),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.painInk,
                            )
                        }
                    }
                }
            }
        }
    }
}
