package tech.levian.body.ui

import android.content.Context
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.first
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.flowWithLifecycle
import kotlinx.coroutines.flow.flow
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.contract.AppContainer
import tech.levian.body.contract.StorageAction
import tech.levian.body.engine.foodReferral
import tech.levian.body.model.*
import tech.levian.body.ui.backup.BackupScreen
import tech.levian.body.ui.exercise.ExerciseDetailScreen
import tech.levian.body.ui.food.FoodSetupScreen
import tech.levian.body.ui.food.FoodTodayScreen
import tech.levian.body.ui.format.errorMessageRes
import tech.levian.body.ui.format.messageRes
import tech.levian.body.ui.goals.GoalReportScreen
import tech.levian.body.ui.goals.GoalSetupScreen
import tech.levian.body.ui.goals.MeasurementsScreen
import tech.levian.body.ui.goals.QuickWeightSheet
import tech.levian.body.ui.health.HealthManagementScreen
import tech.levian.body.ui.health.HealthTab
import tech.levian.body.ui.history.HistoryScreen
import tech.levian.body.ui.onboarding.EquipmentEditorScreen
import tech.levian.body.ui.onboarding.OnboardingWizardScreen
import tech.levian.body.ui.photos.PhotoCameraScreen
import tech.levian.body.ui.photos.PhotoComparisonScreen
import tech.levian.body.ui.photos.PhotoGalleryScreen
import tech.levian.body.ui.session.*
import tech.levian.body.ui.settings.SettingsScreen
import tech.levian.body.ui.theme.BadansaziTheme
import tech.levian.body.ui.theme.BadansaziThemeTokens
import tech.levian.body.ui.updates.UpdateScreen
import tech.levian.body.ui.week.MoveSessionScreen
import tech.levian.body.ui.week.ReminderSettingsScreen
import tech.levian.body.ui.week.StreakScreen

object AppRoutes {
    const val EXTRA_ROUTE = "tech.levian.body.ROUTE"
    const val HOME = "home"
    const val MOVE_SESSION = "move_session"
    const val SHORT_SESSION = "short_session"
    const val REMINDERS = "reminders"
    const val STREAK = "streak"
    const val FOOD = "food"
    const val PHOTOS = "photos"
    const val BACKUP = "backup"
}

enum class AppRoute(val wireName: String) {
    HOME(AppRoutes.HOME),
    MOVE_SESSION(AppRoutes.MOVE_SESSION),
    SHORT_SESSION(AppRoutes.SHORT_SESSION),
    REMINDERS(AppRoutes.REMINDERS),
    STREAK(AppRoutes.STREAK),
    FOOD(AppRoutes.FOOD),
    PHOTOS(AppRoutes.PHOTOS),
    BACKUP(AppRoutes.BACKUP);

    companion object {
        fun fromWireName(value: String?): AppRoute? = entries.firstOrNull { it.wireName == value }
    }
}

private const val UI_PREFS_NAME = "badansazi_ui_prefs"
private const val KEY_REMINDER_OFFER_SEEN = "reminder_offer_seen"
private const val KEY_THEME_MODE = "theme_mode"

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/** One external delivery. Repeated taps on the same route are distinct entries. */
class AppEntry(val route: AppRoute, val requestedActiveSessionId: Long? = null)

private sealed interface AppScreen {
    data object Home : AppScreen
    data class Preview(val variant: SessionVariant) : AppScreen
    data class Active(val sessionId: Long) : AppScreen
    data class Summary(val summary: SessionSummary, val fromHistory: Boolean = false) : AppScreen
    data class Health(val tab: HealthTab, val fromSpecialist: Boolean) : AppScreen
    data object Equipment : AppScreen
    data object History : AppScreen
    data object Settings : AppScreen
    data class Backup(val restoreOnly: Boolean = false) : AppScreen
    data object Updates : AppScreen
    data class ExerciseDetail(val exerciseId: String) : AppScreen
    data object GoalReport : AppScreen
    data object GoalSetup : AppScreen
    data class Measurements(val initialKind: MeasureKind = MeasureKind.WEIGHT) : AppScreen
    data object PhotoGallery : AppScreen
    data class PhotoCamera(
        val sessionId: Long? = null,
        val initialPose: PhotoPose = PhotoPose.FRONT,
        val mandatoryForStart: Boolean = false,
    ) : AppScreen
    data class PhotoComparison(val earlierId: Long, val laterId: Long) : AppScreen
    data object FoodToday : AppScreen
    data object FoodSetup : AppScreen
    data object Streak : AppScreen
    data object MoveSession : AppScreen
    data object Reminders : AppScreen
}

// Notification destinations contain no user data. Restore the destination without replaying the intent.
private val entryScreens = mapOf(
    AppRoutes.MOVE_SESSION to AppScreen.MoveSession,
    AppRoutes.SHORT_SESSION to AppScreen.Preview(SessionVariant.SHORT),
    AppRoutes.REMINDERS to AppScreen.Reminders,
    AppRoutes.STREAK to AppScreen.Streak,
    AppRoutes.FOOD to AppScreen.FoodToday,
    "food_setup" to AppScreen.FoodSetup,
    AppRoutes.PHOTOS to AppScreen.PhotoGallery,
    AppRoutes.BACKUP to AppScreen.Backup(),
)
private val stackSaver = Saver<List<AppScreen>, String>(
    save = { stack ->
        when (val screen = stack.last()) {
            is AppScreen.Active -> "active/${screen.sessionId}"
            else -> entryScreens.entries.find { it.value == screen }?.key ?: AppRoutes.HOME
        }
    },
    restore = { key ->
        val active = key.substringAfter("active/", "").toLongOrNull()?.let(AppScreen::Active)
        listOfNotNull(AppScreen.Home, active ?: entryScreens[key])
    },
)

/**
 * Root Compose UI wired against AppContainer.
 * Home stays the centre with Settings and History one tap away; Back always navigates naturally
 * and never loses a running session.
 */
@Composable
fun AppRoot(
    dependencies: AppContainer,
    darkTheme: Boolean? = null,
    nowProvider: () -> Instant = Instant::now,
    armingDelayMs: Long = 400L,
    reduceMotion: Boolean? = null,
    zoneId: ZoneId = ZoneId.systemDefault(),
    initialRoute: AppRoute? = null,
    entry: AppEntry? = null,
    onEntryConsumed: (AppEntry) -> Unit = {},
    cameraPreviewOverride: (@Composable (
        isFrontCamera: Boolean,
        registerCapture: (((ByteArray?) -> Unit) -> Unit) -> Unit,
    ) -> Unit)? = null,
    initialCameraPermissionGranted: Boolean? = null,
) {
    val context = LocalContext.current
    val uiPrefs = remember(context) { context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE) }
    var themeMode by remember(uiPrefs) {
        val saved = uiPrefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        mutableStateOf(ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.SYSTEM)
    }
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val resolvedDark = darkTheme ?: when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val id = dependencies.requestedActiveSessionId
    val initialEntry = remember(initialRoute, id) {
        (initialRoute ?: id?.let { AppRoute.SHORT_SESSION })?.let { AppEntry(it, id) }
    }
    var initialConsumed by rememberSaveable(initialRoute, id) { mutableStateOf(false) }
    BadansaziTheme(darkTheme = resolvedDark) {
        AppRootContent(
            dependencies = dependencies,
            nowProvider = nowProvider,
            armingDelayMs = armingDelayMs,
            reduceMotion = reduceMotion,
            zoneId = zoneId,
            themeMode = themeMode,
            onSetThemeMode = { mode ->
                themeMode = mode
                uiPrefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
            },
            entry = entry ?: initialEntry?.takeUnless { initialConsumed },
            onEntryConsumed = { consumed ->
                initialConsumed = true
                onEntryConsumed(consumed)
            },
            cameraPreviewOverride = cameraPreviewOverride,
            initialCameraPermissionGranted = initialCameraPermissionGranted,
        )
    }
}

@Composable
private fun AppRootContent(
    dependencies: AppContainer,
    nowProvider: () -> Instant,
    armingDelayMs: Long,
    reduceMotion: Boolean?,
    zoneId: ZoneId,
    themeMode: ThemeMode,
    onSetThemeMode: (ThemeMode) -> Unit,
    entry: AppEntry?,
    onEntryConsumed: (AppEntry) -> Unit,
    cameraPreviewOverride: (@Composable (
        isFrontCamera: Boolean,
        registerCapture: (((ByteArray?) -> Unit) -> Unit) -> Unit,
    ) -> Unit)?,
    initialCameraPermissionGranted: Boolean?,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val gate by dependencies.health.gate.collectAsState(initial = null)
    val screening by dependencies.health.screening.collectAsState(initial = HealthScreening(HealthAnswers()))
    val active by dependencies.session.active.collectAsState(initial = null)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val nextPreview by remember(dependencies.plan, lifecycle) {
        dependencies.plan.next.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
    }.collectAsState(initial = null)
    val equipment by dependencies.equipment.equipment.collectAsState(initial = emptyList())
    val onboarding by dependencies.onboarding.state.collectAsState(initial = null)
    val historySessions by dependencies.history.sessions.collectAsState(initial = emptyList())
    val backupReminderDue by dependencies.backup.reminderDue.collectAsState(initial = false)
    val latestUpdateCheck by dependencies.updates.latestCheck.collectAsState(initial = null)
    val availableUpdate = (latestUpdateCheck as? UpdateCheck.Available)?.info
    val keyLifts by dependencies.goals.availableKeyLifts.collectAsState(initial = emptyList())
    val currentGoal by dependencies.goals.goal.collectAsState(initial = null)
    val numbersVisible by dependencies.goals.numbersVisible.collectAsState(initial = false)
    val currentGoalReport by dependencies.goals.report.collectAsState(initial = null)
    val weightMeasurements by remember(dependencies.goals) {
        dependencies.goals.measurements(MeasureKind.WEIGHT)
    }.collectAsState(initial = emptyList())
    val waistMeasurements by remember(dependencies.goals) {
        dependencies.goals.measurements(MeasureKind.WAIST)
    }.collectAsState(initial = emptyList())
    val armMeasurements by remember(dependencies.goals) {
        dependencies.goals.measurements(MeasureKind.ARM)
    }.collectAsState(initial = emptyList())
    val photos by dependencies.photos.photos.collectAsState(initial = emptyList())
    val dueComparison by dependencies.photos.comparison.collectAsState(initial = null)
    val comparisonDays by dependencies.photos.comparisonDays.collectAsState(initial = 28)
    val focusMuscles by dependencies.focus.focus.collectAsState(initial = emptySet())
    val foodProfile by dependencies.food.profile.collectAsState(initial = null)
    val foodToday by dependencies.food.today.collectAsState(initial = null)
    val foodCatalog by dependencies.food.catalog.collectAsState(initial = emptyList())
    val weekStatus by dependencies.streak.week.collectAsState(initial = null)
    val weekPauses by dependencies.streak.pauses.collectAsState(initial = emptyList())
    val reminderSettings by dependencies.reminders.settings.collectAsState(initial = ReminderSettings())
    val reminderPermission by dependencies.reminders.permission.collectAsState(initial = null)

    val uiPrefs = remember(context) { context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE) }
    var reminderOfferSeen by remember(uiPrefs) {
        mutableStateOf(uiPrefs.getBoolean(KEY_REMINDER_OFFER_SEEN, false))
    }
    fun markReminderOfferSeen() {
        reminderOfferSeen = true
        uiPrefs.edit().putBoolean(KEY_REMINDER_OFFER_SEEN, true).apply()
    }

    val today by remember(nowProvider, zoneId, lifecycle) {
        flow {
            while (true) {
                val now = nowProvider()
                val date = now.atZone(zoneId).toLocalDate()
                emit(date)
                val midnight = date.plusDays(1).atStartOfDay(zoneId).toInstant()
                kotlinx.coroutines.delay(Duration.between(now, midnight).toMillis().coerceAtLeast(1))
            }
        }.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
    }.collectAsState(initial = nowProvider().atZone(zoneId).toLocalDate())

    val foodDate = foodToday?.date ?: today
    val todayFoodLogs by remember(dependencies.food, foodDate) {
        dependencies.food.log(foodDate)
    }.collectAsState(initial = emptyList())

    val currentOnboarding = onboarding ?: return
    val dumbbellMode = currentOnboarding.gym?.dumbbellMode ?: DumbbellEntryMode.PER_HAND

    var backStack by rememberSaveable(stateSaver = stackSaver) { mutableStateOf<List<AppScreen>>(listOf(AppScreen.Home)) }
    val currentScreen = backStack.last()

    fun push(dest: AppScreen) {
        if (backStack.lastOrNull() != dest) {
            backStack = backStack + dest
        }
    }

    fun pop() {
        if (backStack.size > 1) {
            backStack = backStack.dropLast(1)
        }
    }

    fun replaceTop(dest: AppScreen) {
        backStack = if (backStack.size <= 1) {
            listOf(AppScreen.Home, dest)
        } else {
            backStack.dropLast(1) + dest
        }
    }

    var previewModel by remember { mutableStateOf<SessionPreview?>(null) }
    var previewSwaps by remember { mutableStateOf<Map<Int, Exercise>>(emptyMap()) }
    var previewSwapTarget by remember { mutableStateOf<Pair<PlannedSlot, List<Exercise>>?>(null) }
    var previewErrorRes by remember { mutableStateOf<Int?>(null) }
    var startPhotoTaken by remember { mutableStateOf(false) }
    var pendingStartConfirmSameDay by remember { mutableStateOf(false) }
    var confirmSecondOnPreview by remember { mutableStateOf(false) }
    var homeFinishErrorRes by remember { mutableStateOf<Int?>(null) }
    var storageFailure by remember { mutableStateOf<StorageAction?>(null) }

    LaunchedEffect(dependencies.storageFailures) {
        dependencies.storageFailures.collect { action ->
            storageFailure = action
        }
    }

    // Keep preview synced whenever user switches variant or underlying plan updates
    LaunchedEffect(currentScreen, nextPreview) {
        if (currentScreen is AppScreen.Preview) {
            previewModel = dependencies.plan.preview(currentScreen.variant) ?: nextPreview
        }
    }

    val activeScreen = backStack.filterIsInstance<AppScreen.Active>().lastOrNull()
    LaunchedEffect(activeScreen, dependencies.session) {
        if (activeScreen != null) {
            dependencies.session.active.filter { it?.id != activeScreen.sessionId }.take(1).collect {
                backStack = backStack - activeScreen
            }
        }
    }

    // While onboarding is incomplete, show OnboardingWizard (unless user opened specialist limits from closed gate)
    val inOnboarding = currentOnboarding.currentStep != OnboardingStep.COMPLETE

    LaunchedEffect(entry, inOnboarding) {
        if (entry == null || inOnboarding) return@LaunchedEffect
        val target = when (entry.route) {
            AppRoute.SHORT_SESSION -> {
                val running = dependencies.session.active.first()
                when {
                    dependencies.health.gate.first() != TrainingGate.Open -> null
                    entry.requestedActiveSessionId != null ->
                        running?.takeIf { it.id == entry.requestedActiveSessionId }?.let { AppScreen.Active(it.id) }
                    running != null -> AppScreen.Active(running.id)
                    else -> AppScreen.Preview(SessionVariant.SHORT)
                }
            }
            AppRoute.FOOD -> if (dependencies.food.profile.first() == null) AppScreen.FoodSetup else AppScreen.FoodToday
            else -> entryScreens[entry.route.wireName]
        }
        previewSwaps = emptyMap()
        previewSwapTarget = null
        previewErrorRes = null
        startPhotoTaken = false
        confirmSecondOnPreview = false
        backStack = listOfNotNull(AppScreen.Home, target)
        onEntryConsumed(entry)
    }

    BackHandler(
        enabled = backStack.size > 1,
    ) {
        if (previewSwapTarget != null) {
            previewSwapTarget = null
        } else {
            pop()
        }
    }

    val colors = BadansaziThemeTokens.colors

    Surface(
        color = colors.bg,
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (inOnboarding && currentScreen !is AppScreen.Health && currentScreen !is AppScreen.Backup) {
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
                    onRestoreBackup = { push(AppScreen.Backup(restoreOnly = true)) },
                    onOpenSpecialistLimits = {
                        push(AppScreen.Health(tab = HealthTab.LIMITS, fromSpecialist = true))
                    },
                )
            } else {
                when (currentScreen) {
                    AppScreen.Home -> {
                        val session = active
                        var confirmFinish by remember(session?.id) { mutableStateOf(false) }
                        var showQuickWeightSheet by remember { mutableStateOf(false) }
                        val finishFromHome: () -> Unit = {
                            scope.launch {
                                val summary = dependencies.session.finish()
                                if (summary != null) {
                                    homeFinishErrorRes = null
                                    push(AppScreen.Summary(summary, fromHistory = false))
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
                            timerState = active?.timer ?: TimerState.Idle,
                            preview = nextPreview,
                            historyCount = historySessions.size,
                            nowProvider = nowProvider,
                            onResumeSession = {
                                homeFinishErrorRes = null
                                session?.let { push(AppScreen.Active(it.id)) }
                            },
                            onFinishActiveSession = {
                                if (session?.hasUnfinishedWork == true) confirmFinish = true else finishFromHome()
                            },
                            finishErrorRes = homeFinishErrorRes,
                            onRetryFinish = finishFromHome,
                            onOpenPreview = { variant ->
                                previewModel = null
                                previewSwaps = emptyMap()
                                previewErrorRes = null
                                startPhotoTaken = false
                                confirmSecondOnPreview = false
                                push(AppScreen.Preview(variant))
                            },
                            onConfirmClearance = {
                                scope.launch { dependencies.health.confirmClearance(today) }
                            },
                            onOpenHealth = { fromSpecialist ->
                                push(AppScreen.Health(tab = HealthTab.LIMITS, fromSpecialist = fromSpecialist))
                            },
                            onOpenHealthQuestionnaire = {
                                push(AppScreen.Health(tab = HealthTab.QUESTIONNAIRE, fromSpecialist = false))
                            },
                            onOpenEquipment = { push(AppScreen.Equipment) },
                            onOpenHistory = { push(AppScreen.History) },
                            onOpenSettings = { push(AppScreen.Settings) },
                            onOpenBackup = { push(AppScreen.Backup()) },
                            onOpenUpdates = { push(AppScreen.Updates) },
                            goal = currentGoal,
                            goalReport = currentGoalReport,
                            numbersVisible = numbersVisible,
                            onOpenGoalReport = { push(AppScreen.GoalReport) },
                            onOpenGoalSetup = { push(AppScreen.GoalSetup) },
                            onQuickAddWeight = { showQuickWeightSheet = true },
                            photoCount = photos.size,
                            dueComparison = dueComparison,
                            comparisonDays = comparisonDays,
                            focusMuscles = focusMuscles,
                            onOpenPhotoGallery = { push(AppScreen.PhotoGallery) },
                            onOpenPhotoCamera = { push(AppScreen.PhotoCamera()) },
                            foodDay = foodToday,
                            onOpenFoodToday = { push(AppScreen.FoodToday) },
                            onOpenFoodSetup = { push(AppScreen.FoodSetup) },
                            weekStatus = weekStatus,
                            onOpenStreak = { push(AppScreen.Streak) },
                            onOpenMoveSession = { push(AppScreen.MoveSession) },
                            backupReminderDue = backupReminderDue,
                            availableUpdate = availableUpdate,
                        )
                        if (confirmFinish && session != null) {
                            FinishSessionConfirmSheet(session, onConfirm = {
                                confirmFinish = false
                                finishFromHome()
                            }, onDismiss = { confirmFinish = false })
                        }
                        if (showQuickWeightSheet) {
                            QuickWeightSheet(
                                latestWeight = weightMeasurements.firstOrNull(),
                                zoneId = zoneId,
                                onSaveWeight = { grams ->
                                    dependencies.goals.addMeasurement(MeasureKind.WEIGHT, grams, nowProvider())
                                },
                                onOpenFullMeasurements = {
                                    push(AppScreen.Measurements(MeasureKind.WEIGHT))
                                },
                                onDismiss = { showQuickWeightSheet = false },
                            )
                        }
                    }

                    is AppScreen.Health -> {
                        HealthManagementScreen(
                            gate = gate ?: TrainingGate.NeedsScreening,
                            screening = screening,
                            initialTab = currentScreen.tab,
                            initialFromSpecialist = currentScreen.fromSpecialist,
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
                            onBack = ::pop,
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
                                    pop()
                                }
                            },
                            onBack = ::pop,
                        )
                    }

                    is AppScreen.Preview -> {
                        val preview = previewModel ?: nextPreview
                        if (preview != null) {
                            fun launchSessionStart(confirmed: Boolean) {
                                // Hard gate: never allow starting a workout until the start photo is taken.
                                if (!startPhotoTaken) {
                                    pendingStartConfirmSameDay = confirmed
                                    push(AppScreen.PhotoCamera(mandatoryForStart = true))
                                    return
                                }
                                scope.launch {
                                    val swaps = previewSwaps.mapValues { it.value.id }
                                    when (val result = dependencies.session.start(currentScreen.variant, swaps, confirmed)) {
                                        is StartResult.Started -> {
                                            startPhotoTaken = false
                                            confirmSecondOnPreview = false
                                            replaceTop(AppScreen.Active(result.sessionId))
                                        }
                                        is StartResult.AlreadyActive -> {
                                            startPhotoTaken = false
                                            confirmSecondOnPreview = false
                                            replaceTop(AppScreen.Active(result.sessionId))
                                        }
                                        StartResult.ConfirmSameDay -> confirmSecondOnPreview = true
                                        else -> previewErrorRes = result.errorMessageRes()
                                    }
                                }
                            }
                            if (confirmSecondOnPreview) {
                                AlertDialog(
                                    onDismissRequest = { confirmSecondOnPreview = false },
                                    text = { Text(stringResource(R.string.second_session_question)) },
                                    confirmButton = {
                                        TextButton(
                                            onClick = {
                                                confirmSecondOnPreview = false
                                                launchSessionStart(true)
                                            },
                                            modifier = Modifier.testTag("confirm_second_session"),
                                        ) {
                                            Text(stringResource(R.string.second_session_confirm))
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { confirmSecondOnPreview = false }) {
                                            Text(stringResource(R.string.cancel))
                                        }
                                    },
                                )
                            }
                            SessionPreviewScreen(
                                preview = preview,
                                swaps = previewSwaps,
                                equipment = equipment,
                                dumbbellMode = dumbbellMode,
                                startPhotoTaken = startPhotoTaken,
                                errorMessage = previewErrorRes?.let { stringResource(it) },
                                exerciseName = { id -> dependencies.catalog.exercise(id)?.nameFa ?: id },
                                equipmentName = { type -> equipment.firstOrNull { it.type == type }?.nameFa ?: type },
                                onSelectVariant = { variant ->
                                    previewSwaps = emptyMap()
                                    previewErrorRes = null
                                    replaceTop(AppScreen.Preview(variant))
                                },
                                onRequestSwap = { slot ->
                                    scope.launch {
                                        val swapIds = previewSwaps.mapValues { it.value.id }
                                        val subs = dependencies.plan.substitutes(preview.type, slot.order, swapIds)
                                        previewSwapTarget = slot to subs
                                    }
                                },
                                onTakeStartPhoto = {
                                    pendingStartConfirmSameDay = false
                                    push(AppScreen.PhotoCamera(mandatoryForStart = true))
                                },
                                onAnswerDeload = { offer, accept ->
                                    scope.launch {
                                        previewErrorRes = if (dependencies.plan.answerDeload(offer, accept)) null else R.string.choice_failed
                                        previewModel = dependencies.plan.preview(currentScreen.variant)
                                    }
                                },
                                onAnswerStillInPain = { exerciseId, yes ->
                                    scope.launch {
                                        dependencies.plan.answerStillInPain(exerciseId, yes)
                                        previewModel = dependencies.plan.preview(currentScreen.variant) ?: nextPreview
                                    }
                                },
                                onReactivateManually = { exerciseId ->
                                    scope.launch {
                                        dependencies.plan.reactivateManually(exerciseId)
                                        previewModel = dependencies.plan.preview(currentScreen.variant) ?: nextPreview
                                    }
                                },
                                onOpenExercise = { exerciseId -> push(AppScreen.ExerciseDetail(exerciseId)) },
                                onStart = { launchSessionStart(false) },
                                onBack = ::pop,
                            )

                            previewSwapTarget?.let { (slot, candidates) ->
                                SubstitutePickerSheet(
                                    originalExerciseName = slot.exercise.nameFa,
                                    muscle = slot.exercise.primaryMuscle,
                                    substitutes = candidates,
                                    equipment = equipment,
                                    dumbbellMode = dumbbellMode,
                                    allowSkipSlot = false,
                                    onSelect = { chosen ->
                                        val baseSlot = preview.slots.firstOrNull { it.order == slot.order }
                                        previewSwaps = if (baseSlot?.exercise?.id == chosen.id) {
                                            previewSwaps - slot.order
                                        } else {
                                            previewSwaps + (slot.order to chosen)
                                        }
                                        previewSwapTarget = null
                                    },
                                    onSkipSlot = { previewSwapTarget = null },
                                    onDismiss = { previewSwapTarget = null },
                                )
                            }
                        }
                    }

                    is AppScreen.Active -> {
                        val session = active?.takeIf { it.id == currentScreen.sessionId }
                        if (session != null) {
                            ActiveSessionScreen(
                                dependencies = dependencies,
                                active = session,
                                timerState = session.timer,
                                equipment = equipment,
                                dumbbellMode = dumbbellMode,
                                nowProvider = nowProvider,
                                armingDelayMs = armingDelayMs,
                                reduceMotion = reduceMotion,
                                onGoHome = ::pop,
                                onOpenExercise = { exerciseId -> push(AppScreen.ExerciseDetail(exerciseId)) },
                                onSessionFinished = { summary ->
                                    replaceTop(AppScreen.Summary(summary, fromHistory = false))
                                },
                            )
                        }
                    }

                    is AppScreen.Summary -> {
                        val completedIds = remember(historySessions, currentScreen.summary) {
                            buildSet {
                                historySessions.filter { it.status == SessionStatus.COMPLETED }.forEach { add(it.id) }
                                if (currentScreen.summary.status == SessionStatus.COMPLETED) add(currentScreen.summary.id)
                            }
                        }
                        val shouldOfferReminders = !currentScreen.fromHistory &&
                            currentScreen.summary.status == SessionStatus.COMPLETED &&
                            completedIds.size == 2 &&
                            reminderSettings.enabled.isEmpty() &&
                            !reminderOfferSeen
                        SessionSummaryScreen(
                            summary = currentScreen.summary,
                            dumbbellMode = dumbbellMode,
                            exerciseLookup = dependencies.catalog::exercise,
                            equipmentLookup = { id -> equipment.firstOrNull { it.id == id } },
                            backButtonTextRes = if (currentScreen.fromHistory) {
                                R.string.summary_back_history
                            } else {
                                R.string.summary_back_home
                            },
                            onOpenExercise = { exerciseId -> push(AppScreen.ExerciseDetail(exerciseId)) },
                            goal = currentGoal,
                            goalReport = currentGoalReport,
                            showGoalReport = !currentScreen.fromHistory,
                            zoneId = zoneId,
                            onSetNumbersVisible = { visible -> dependencies.goals.setNumbersVisible(visible) },
                            onOpenGoalReport = { push(AppScreen.GoalReport) },
                            onOpenGoalSetup = { push(AppScreen.GoalSetup) },
                            showPhotoOffer = !currentScreen.fromHistory && numbersVisible,
                            onTakeSessionPhoto = { push(AppScreen.PhotoCamera(sessionId = currentScreen.summary.id)) },
                            showReminderOffer = shouldOfferReminders,
                            onOpenReminders = {
                                markReminderOfferSeen()
                                push(AppScreen.Reminders)
                            },
                            onDismissReminderOffer = ::markReminderOfferSeen,
                            onBackHome = ::pop,
                        )
                    }

                    AppScreen.History -> {
                        HistoryScreen(
                            sessions = historySessions,
                            zoneId = zoneId,
                            onOpenSession = { summary ->
                                push(AppScreen.Summary(summary, fromHistory = true))
                            },
                            onBack = ::pop,
                        )
                    }

                    AppScreen.Settings -> {
                        SettingsScreen(
                            onboarding = currentOnboarding,
                            restAlerts = dependencies.restAlerts,
                            backupReminderDue = backupReminderDue,
                            themeMode = themeMode,
                            onSelectThemeMode = onSetThemeMode,
                            onSaveDumbbellMode = { mode ->
                                scope.launch {
                                    dependencies.onboarding.save(OnboardingAnswer.Gym(equipment, mode))
                                }
                            },
                            onSaveStyle = { style ->
                                scope.launch {
                                    dependencies.onboarding.save(style)
                                }
                            },
                            onSaveSchedule = { schedule ->
                                scope.launch {
                                    dependencies.onboarding.save(schedule)
                                }
                            },
                            onOpenEquipment = { push(AppScreen.Equipment) },
                            onOpenHealth = {
                                push(AppScreen.Health(tab = HealthTab.LIMITS, fromSpecialist = false))
                            },
                            onOpenFoodSetup = { push(AppScreen.FoodSetup) },
                            onOpenReminders = { push(AppScreen.Reminders) },
                            onOpenStreak = { push(AppScreen.Streak) },
                            onOpenBackup = { push(AppScreen.Backup()) },
                            onOpenUpdates = { push(AppScreen.Updates) },
                            onBack = ::pop,
                        )
                    }

                    is AppScreen.Backup -> {
                        BackupScreen(
                            backup = dependencies.backup,
                            restoreOnly = currentScreen.restoreOnly,
                            onRestored = { if (currentScreen.restoreOnly) backStack = listOf(AppScreen.Home) },
                            zoneId = zoneId,
                            onBack = ::pop,
                        )
                    }

                    AppScreen.Updates -> {
                        UpdateScreen(
                            updates = dependencies.updates,
                            zoneId = zoneId,
                            onBack = ::pop,
                        )
                    }

                    is AppScreen.ExerciseDetail -> {
                        val exerciseHistory by remember(currentScreen.exerciseId) {
                            dependencies.history.exercise(currentScreen.exerciseId)
                        }.collectAsState(initial = emptyList())
                        ExerciseDetailScreen(
                            exercise = dependencies.catalog.exercise(currentScreen.exerciseId),
                            media = dependencies.catalog.media(currentScreen.exerciseId),
                            history = exerciseHistory,
                            equipment = equipment,
                            dumbbellMode = dumbbellMode,
                            reduceMotion = reduceMotion,
                            zoneId = zoneId,
                            onBack = ::pop,
                        )
                    }

                    AppScreen.GoalReport -> {
                        GoalReportScreen(
                            goal = currentGoal,
                            report = currentGoalReport,
                            dumbbellMode = dumbbellMode,
                            zoneId = zoneId,
                            exerciseLookup = dependencies.catalog::exercise,
                            equipmentLookup = { id -> equipment.firstOrNull { it.id == id } },
                            onSetNumbersVisible = { visible -> dependencies.goals.setNumbersVisible(visible) },
                            onOpenGoalSetup = { push(AppScreen.GoalSetup) },
                            onOpenMeasurements = { kind -> push(AppScreen.Measurements(kind)) },
                            onBack = ::pop,
                        )
                    }

                    AppScreen.GoalSetup -> {
                        GoalSetupScreen(
                            existingGoal = currentGoal,
                            availableKeyLifts = keyLifts,
                            latestWeightGrams = weightMeasurements.firstOrNull()?.value,
                            latestWaistMm = waistMeasurements.firstOrNull()?.value,
                            latestArmMm = armMeasurements.firstOrNull()?.value,
                            exerciseLookup = dependencies.catalog::exercise,
                            onSaveGoal = { draft, resetStart -> dependencies.goals.save(draft, resetStart) },
                            onSaved = {
                                if (backStack.any { it is AppScreen.GoalReport }) {
                                    pop()
                                } else {
                                    replaceTop(AppScreen.GoalReport)
                                }
                            },
                            onBack = ::pop,
                        )
                    }

                    is AppScreen.Measurements -> {
                        MeasurementsScreen(
                            initialKind = currentScreen.initialKind,
                            weights = weightMeasurements,
                            waists = waistMeasurements,
                            arms = armMeasurements,
                            zoneId = zoneId,
                            nowProvider = nowProvider,
                            onAddMeasurement = { kind, value, at ->
                                dependencies.goals.addMeasurement(kind, value, at)
                            },
                            onDeleteMeasurement = { id -> dependencies.goals.deleteMeasurement(id) },
                            onBack = ::pop,
                        )
                    }

                    AppScreen.PhotoGallery -> {
                        PhotoGalleryScreen(
                            photoRepository = dependencies.photos,
                            photos = photos,
                            dueComparison = dueComparison,
                            comparisonDays = comparisonDays,
                            zoneId = zoneId,
                            onOpenCamera = { pose -> push(AppScreen.PhotoCamera(initialPose = pose)) },
                            onOpenComparison = { earlierId, laterId ->
                                push(AppScreen.PhotoComparison(earlierId, laterId))
                            },
                            onBack = ::pop,
                        )
                    }

                    is AppScreen.PhotoCamera -> {
                        PhotoCameraScreen(
                            photoRepository = dependencies.photos,
                            existingPhotos = photos,
                            sessionId = currentScreen.sessionId,
                            initialPose = currentScreen.initialPose,
                            today = today,
                            zoneId = zoneId,
                            mandatoryForStart = currentScreen.mandatoryForStart,
                            initialPermissionGranted = initialCameraPermissionGranted,
                            cameraPreviewOverride = cameraPreviewOverride,
                            onSaved = {
                                if (currentScreen.mandatoryForStart) {
                                    startPhotoTaken = true
                                    val previewScreen = backStack.filterIsInstance<AppScreen.Preview>().lastOrNull()
                                    pop()
                                    if (previewScreen != null) {
                                        scope.launch {
                                            val swaps = previewSwaps.mapValues { it.value.id }
                                            when (val result = dependencies.session.start(
                                                previewScreen.variant,
                                                swaps,
                                                pendingStartConfirmSameDay,
                                            )) {
                                                is StartResult.Started -> {
                                                    startPhotoTaken = false
                                                    confirmSecondOnPreview = false
                                                    replaceTop(AppScreen.Active(result.sessionId))
                                                }
                                                is StartResult.AlreadyActive -> {
                                                    startPhotoTaken = false
                                                    confirmSecondOnPreview = false
                                                    replaceTop(AppScreen.Active(result.sessionId))
                                                }
                                                StartResult.ConfirmSameDay -> confirmSecondOnPreview = true
                                                else -> previewErrorRes = result.errorMessageRes()
                                            }
                                        }
                                    }
                                } else if (backStack.any { it is AppScreen.PhotoGallery }) {
                                    pop()
                                } else {
                                    replaceTop(AppScreen.PhotoGallery)
                                }
                            },
                            onBack = ::pop,
                        )
                    }

                    is AppScreen.PhotoComparison -> {
                        PhotoComparisonScreen(
                            photoRepository = dependencies.photos,
                            allPhotos = photos,
                            initialEarlierId = currentScreen.earlierId,
                            initialLaterId = currentScreen.laterId,
                            savedFocus = focusMuscles,
                            zoneId = zoneId,
                            onSaveFocus = { chosen -> dependencies.focus.setFocus(chosen) },
                            onBack = ::pop,
                        )
                    }

                    AppScreen.FoodToday -> {
                        FoodTodayScreen(
                            todayDate = today,
                            profile = foodProfile,
                            day = foodToday,
                            todayLogs = todayFoodLogs.filter { it.date == foodDate },
                            onChooseDayOption = { choice, date -> dependencies.food.choose(choice, date) },
                            onReplaceMeal = { meal, dishId, date -> dependencies.food.replace(meal, dishId, date) },
                            onAddLog = { date, meal, dishId, note -> dependencies.food.addLog(date, meal, dishId, note) },
                            onDeleteLog = { id -> dependencies.food.deleteLog(id) },
                            onOpenSetup = { push(AppScreen.FoodSetup) },
                            onBack = ::pop,
                        )
                    }

                    AppScreen.FoodSetup -> {
                        FoodSetupScreen(
                            existingProfile = foodProfile,
                            referral = foodReferral(screening.answers.conditions),
                            catalog = foodCatalog,
                            scheduleTrainingTime = currentOnboarding.schedule?.time,
                            onSaveProfile = { updated -> dependencies.food.save(updated) },
                            onSaved = {
                                if (backStack.any { it is AppScreen.FoodToday }) {
                                    pop()
                                } else {
                                    replaceTop(AppScreen.FoodToday)
                                }
                            },
                            onBack = ::pop,
                        )
                    }

                    AppScreen.Streak -> {
                        StreakScreen(
                            weekStatus = weekStatus,
                            pauses = weekPauses,
                            today = today,
                            onAddPause = { draft -> dependencies.streak.addPause(draft) },
                            onEndPause = { id, lastDay -> dependencies.streak.endPause(id, lastDay) },
                            onOpenMoveSession = { push(AppScreen.MoveSession) },
                            onBack = ::pop,
                        )
                    }

                    AppScreen.MoveSession -> {
                        MoveSessionScreen(
                            weekStatus = weekStatus,
                            pauses = weekPauses,
                            canStartShortSession = gate == TrainingGate.Open && active == null,
                            onMoveSession = { to -> dependencies.reminders.moveSession(to) },
                            onStartShortSession = {
                                previewModel = null
                                previewSwaps = emptyMap()
                                previewErrorRes = null
                                startPhotoTaken = false
                                confirmSecondOnPreview = false
                                replaceTop(AppScreen.Preview(SessionVariant.SHORT))
                            },
                            onBack = ::pop,
                        )
                    }

                    AppScreen.Reminders -> {
                        ReminderSettingsScreen(
                            settings = reminderSettings,
                            permission = reminderPermission,
                            defaultTrainingTime = currentOnboarding.schedule?.time ?: LocalTime.of(18, 0),
                            examples = dependencies.reminders.examples.collectAsState(initial = emptyMap()).value,
                            restAlerts = dependencies.restAlerts,
                            onSave = { updated -> dependencies.reminders.save(updated) },
                            onBack = ::pop,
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
