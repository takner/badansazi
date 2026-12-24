package tech.levian.body.contract

import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import tech.levian.body.model.*

interface OnboardingRepository {
    val state: Flow<OnboardingState>                // current step + all saved answers
    suspend fun save(step: OnboardingAnswer)        // saved at each step (ONB-01)
}

interface HealthRepository {
    val screening: Flow<HealthScreening>            // saved answers, their source and clearance date
    val gate: Flow<TrainingGate>                    // Open | NeedsScreening | Blocked(redFlags) | NeedsSpecialistLimits(tags)
    val needsAssessment: Flow<Set<HealthTag>>       // HLT-09: no clusters, no load increase
    suspend fun update(answers: HealthAnswers)
    suspend fun setMovementLimits(limits: Set<BioTag>, fromSpecialist: Boolean, noteFa: String?)
    suspend fun confirmClearance(date: LocalDate)
}

interface EquipmentRepository {
    val equipment: Flow<List<Equipment>>
    suspend fun update(item: Equipment)
    fun loadStep(equipmentId: String, fromGrams: Int, up: Boolean): Int? // next available, or null
}

interface PlanRepository {
    /** Answer the offer from the current preview before starting. False means unavailable or stale. */
    suspend fun answerDeload(offer: DeloadOffer, accept: Boolean): Boolean = false
    /** Follow-up for a prior pain event. Repeated pain requires explicit manual reactivation. */
    suspend fun answerStillInPain(exerciseId: String, yes: Boolean) {}
    suspend fun reactivateManually(exerciseId: String) {}
    val next: Flow<SessionPreview?>                 // null while the gate is not Open
    suspend fun preview(variant: SessionVariant): SessionPreview?
    /** Alternatives for the active session or most recently previewed variant. Orders stay
     * stable when preceding slots have been removed. An unavailable slot returns an empty list. */
    suspend fun substitutes(type: SessionType, slotOrder: Int): List<Exercise>
    /** Alternatives taking uncommitted preview swaps into account so re-swapping stays accurate. */
    suspend fun substitutes(type: SessionType, slotOrder: Int, swaps: Map<Int, String>): List<Exercise> =
        substitutes(type, slotOrder)
}

interface SessionController {
    /** Optional at the first work set. Logging a manually entered load always remains available. */
    suspend fun answerDrop(at: SetPosition, question: DropQuestion, choice: DropChoice): LogResult = LogResult.Failed(LogFailure.WRONG_ACTION)
    val active: Flow<ActiveSession?>                // everything the session screen renders
    suspend fun start(variant: SessionVariant, swaps: Map<Int, String>, confirmedSameDay: Boolean = false): StartResult
    /** Copy the token from the last render. A retry of a committed token returns AlreadyLogged.
     * Other out-of-date tokens return StalePosition. Neither changes the next set. */
    suspend fun logSet(at: SetPosition, loadGrams: Int, reps: Int, rating: SetRating): LogResult
    suspend fun logWarmup(at: SetPosition, loadGrams: Int, reps: Int): LogResult      // no rating
    /** The first part establishes the load for the whole cluster. Later parts use the same grams. */
    suspend fun logClusterPart(at: SetPosition, loadGrams: Int, reps: Int): LogResult // first or middle part only
    /** Last part: saves its reps and the rating of the whole cluster in one transaction. */
    suspend fun finishCluster(at: SetPosition, loadGrams: Int, reps: Int, rating: SetRating): LogResult
    /** Pass active.undoPosition while the rest timer is running. Restores the previous cursor,
     * pending cluster reps and timer together. Editing or skipping rest ends the undo window. */
    suspend fun undo(at: SetPosition): LogResult
    /** Edit a completed working set in the active session. Supply one rep count per original part. */
    suspend fun editSet(setId: Long, loadGrams: Int, reps: List<Int>, rating: SetRating): LogResult
    suspend fun deleteSet(setId: Long): LogResult
    /** Stops this exercise. A stale token does nothing and returns an empty list. For a
     * recorded event use the new active.position with swap or skipSlot, even if no substitute exists. */
    suspend fun reportPain(at: SetPosition, area: BodyArea, noteFa: String?): List<Exercise> // allowed substitutes
    suspend fun swap(at: SetPosition, exerciseId: String): LogResult
    suspend fun skipSlot(at: SetPosition): LogResult
    /** Call after start. Repeating finish returns the same summary until another session starts. */
    suspend fun finish(): SessionSummary?
}

enum class StorageAction { ONBOARDING, HEALTH, EQUIPMENT, PAIN, FINISH, TIMER, PLAN, READ }
enum class RestAvailability { AVAILABLE, NOTIFICATIONS_DISABLED, START_RESTRICTED }
data class FeedbackSettings(val sound: Boolean, val vibration: Boolean)

interface RestAlerts {
    val availability: Flow<RestAvailability>
    val settings: Flow<FeedbackSettings>
    fun setSound(enabled: Boolean)
    fun setVibration(enabled: Boolean)
    fun enableNotifications()
}

interface RestTimer {
    val state: Flow<TimerState>                     // Idle | Running(kind, endsAt) | Finished(kind)
    suspend fun adjust(seconds: Int)
    suspend fun skip()
}

interface HistoryRepository {
    val sessions: Flow<List<SessionSummary>>
    fun exercise(id: String): Flow<List<SetRecord>>
}

interface CatalogRepository {
    fun exercise(id: String): Exercise?
    fun media(id: String): ExerciseMedia            // Animated(path, sourceNote, releaseReady, posterPath) | Placeholder
}

interface BackupService {
    val reminderDue: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    /** target is the fresh document returned by ACTION_CREATE_DOCUMENT. */
    suspend fun export(target: String, password: CharArray, includePhotos: Boolean): BackupResult
    suspend fun inspect(source: String, password: CharArray): InspectResult // counts and dates
    suspend fun restore(source: String, password: CharArray): RestoreResult // after the preview
}

interface UpdateService {
    val automaticChecks: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setAutomaticChecks(enabled: Boolean) {}
    /** Latest check this process, including a quiet check when the app was opened. */
    val latestCheck: Flow<UpdateCheck?> get() = kotlinx.coroutines.flow.flowOf(null)
    /** Read again on resume after visiting Android settings. */
    fun installPermission(): InstallPermission = InstallPermission.UNAVAILABLE
    fun openInstallSettings(): Boolean = false
    /** Only a previously downloaded, verified private APK can be handed off. */
    suspend fun install(info: UpdateInfo): InstallerResult = InstallerResult.UNAVAILABLE
    suspend fun check(): UpdateCheck                // UpToDate | Available(info) | Offline | Failed
    suspend fun download(info: UpdateInfo): DownloadResult  // Verified(path) | HashMismatch | Failed
}

/** The only dependency passed to AppRoot. UI code can use this in previews and tests. */
data class AppContainer(
    val onboarding: OnboardingRepository, val health: HealthRepository,
    val equipment: EquipmentRepository, val plan: PlanRepository, val session: SessionController,
    val timer: RestTimer, val history: HistoryRepository, val catalog: CatalogRepository,
    val backup: BackupService, val updates: UpdateService,
    val goals: GoalRepository, val photos: PhotoRepository, val focus: FocusRepository,
    val food: FoodRepository, val streak: StreakRepository, val reminders: ReminderRepository,
    val storageFailures: Flow<StorageAction> = kotlinx.coroutines.flow.emptyFlow(),
    val restAlerts: RestAlerts? = null,
    /** Navigate to Active when this notification entry matches the persisted active session. */
    val requestedActiveSessionId: Long? = null,
)
