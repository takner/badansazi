# Contracts between workers (P1)

Owner of this file: Lead. Task A1 turns it into code in `:core:model`
(`tech.levian.body.model` and `tech.levian.body.contract`). After that the code is the
source of truth for syntax and this file for intent. Propose changes in a PR under
**Needs from others**. The sketches below have not been compiled; A1 may fix syntax and
naming slips, but must list every change in meaning.

## Module graph

```
:core:model    pure Kotlin. Types and contracts. kotlinx-coroutines-core is allowed for Flow.
:core:engine   pure Kotlin -> :core:model
:core:data     Android     -> :core:model, :core:engine   (implements the contracts)
:core:testing  pure Kotlin -> :core:model                 (fakes, synthetic fixtures)
:app           Android     -> all; the UI imports only model + contract packages
```

`app/di/` is the only place that chooses between fakes and real implementations. Debug
builds have a switch, so Worker B can run every screen before the data layer exists.

## Conventions

- Load: `Int` grams. Assistance on bodyweight lifts is negative. Never format a load
  without its `LoadType` label.
- Dumbbell loads are always stored per hand. `DumbbellEntryMode` (PER_HAND, BOTH_HANDS) is a
  display and input preference only; with `implementCount == 1` both modes show one dumbbell.
- Timer deadlines: wall-clock `Instant`, so they survive process death.
- Engine output never contains Persian text. It returns a `Reason` with typed arguments;
  the UI maps each code to one string resource.
- Contracts expose `Flow` for state and `suspend` functions for actions. Expected failures
  are returned as values, not thrown.

## Model types

```kotlin
enum class SessionType { UPPER_A, LOWER_A, UPPER_B, LOWER_B }
enum class SessionVariant { FULL, SHORT }
enum class SessionStatus { ACTIVE, COMPLETED, INCOMPLETE }
enum class SetStatus { DONE, SKIPPED, SKIPPED_PAIN }
enum class LoadType { PER_HAND, TOTAL, PLATES_ADDED, MACHINE_STACK, BODYWEIGHT }
enum class SetRating { EASY, OK, HARD }            // estimated RIR lives in EngineConfig
enum class TimerKind { REST, CLUSTER_INTRA, CLUSTER_INTER }
enum class Muscle { CHEST, BACK, SHOULDERS, BICEPS, TRICEPS, QUADS, HAMSTRINGS, GLUTES, CALVES, CORE }
enum class BodyPosition { STANDING, SEATED, LYING_ON_BENCH, LYING_ON_MACHINE, HANGING, SUPPORTED }
enum class BodyArea { NECK, SHOULDER, ELBOW, WRIST, CHEST, UPPER_BACK, LOWER_BACK, HIP, KNEE, ANKLE, OTHER }
enum class BioTag { AXIAL, OVERHEAD, DEEP_KNEE, HIP_HINGE, GRIP, SHOULDER_EXTENSION, HIGH_BRACING, SPINAL_FLEXION, FLOOR_CONTACT }
enum class HealthAnswer { YES, NO, UNKNOWN }      // UNKNOWN is stored and shown as such
// HealthTag and RedFlag: exactly the rows of PRD 9.7 and HLT-06.
// Movement limits chosen by the owner (HLT-07) are a Set<BioTag>.

data class Reason(val code: ReasonCode, val args: List<ReasonArg> = emptyList())

data class Exercise(
    val id: String, val nameFa: String, val nameEn: String,
    val primaryMuscle: Muscle, val bodyPosition: BodyPosition,
    val loadType: LoadType, val equipmentType: String,
    val repMin: Int, val repMax: Int, val clusterEligible: Boolean, val autoLoad: Boolean,
    val implementCount: Int,                        // dumbbells held: 1 or 2
    val tags: Set<BioTag>, val substitutes: List<String>, val cuesFa: List<String>,
    val youtube: YoutubeLink,                       // Verified(videoId) or Search(url)
)

data class SetTarget(
    val loadGrams: Int?,                            // null = calibration, the owner enters it
    val reps: Int, val clusterPattern: List<Int>?,  // [2,2,2], or null for a normal set
    val reason: Reason,
)

data class SessionPreview(
    val type: SessionType, val variant: SessionVariant,
    val slots: List<PlannedSlot>, val removed: List<RemovedSlot>, // each with a Reason
    val healthNotices: List<HealthNotice>,
)
```

```kotlin
/** The exact place an action refers to. The UI copies it from the ActiveSession it rendered. */
data class SetPosition(
    val sessionId: Long, val slotOrder: Int, val isWarmup: Boolean, val setIndex: Int,
    val clusterPart: Int?,                          // 0..2 in a cluster, null for a normal set
)
// LogResult: Saved(position) | AlreadyLogged(position) | StalePosition(current) | Failed(cause)
```

## Contracts used by the UI

```kotlin
interface OnboardingRepository {
    val state: Flow<OnboardingState>                // current step + all saved answers
    suspend fun save(step: OnboardingAnswer)        // saved at each step (ONB-01)
}

interface HealthRepository {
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
    val next: Flow<SessionPreview?>                 // null while the gate is not Open
    suspend fun preview(variant: SessionVariant): SessionPreview?
    suspend fun substitutes(type: SessionType, slotOrder: Int): List<Exercise>
}

interface SessionController {
    val active: Flow<ActiveSession?>                // everything the session screen renders
    suspend fun start(variant: SessionVariant, swaps: Map<Int, String>): StartResult
    suspend fun logSet(at: SetPosition, loadGrams: Int, reps: Int, rating: SetRating): LogResult
    suspend fun logWarmup(at: SetPosition, loadGrams: Int, reps: Int): LogResult      // no rating
    suspend fun logClusterPart(at: SetPosition, loadGrams: Int, reps: Int): LogResult // «زدم», not the last part
    /** Last part: saves its reps and the rating of the whole cluster in one transaction. */
    suspend fun finishCluster(at: SetPosition, loadGrams: Int, reps: Int, rating: SetRating): LogResult
    suspend fun undo(at: SetPosition): LogResult    // only the latest logged position
    suspend fun editSet(setId: Long, loadGrams: Int, reps: List<Int>, rating: SetRating): LogResult
    suspend fun deleteSet(setId: Long): LogResult
    suspend fun reportPain(at: SetPosition, area: BodyArea, noteFa: String?): List<Exercise> // allowed substitutes
    suspend fun swap(at: SetPosition, exerciseId: String): LogResult
    suspend fun skipSlot(at: SetPosition): LogResult
    suspend fun finish(): SessionSummary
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
    fun media(id: String): ExerciseMedia            // Animated(path, sourceNote, releaseReady) | Placeholder
}

interface BackupService {
    suspend fun export(target: String, password: CharArray, includePhotos: Boolean): BackupResult
    suspend fun inspect(source: String, password: CharArray): InspectResult // counts and dates
    suspend fun restore(source: String, password: CharArray): RestoreResult // after the preview
}

interface UpdateService {
    suspend fun check(): UpdateCheck                // UpToDate | Available(info) | Offline | Failed
    suspend fun download(info: UpdateInfo): DownloadResult  // Verified(path) | HashMismatch | Failed
}
```

## Guarantees the implementation must give

1. A `LogResult.Saved` is returned only after the Room transaction commits. The UI shows a
   set as logged only then.
2. Logging a set and the new position and timer deadline are written in one transaction.
3. Every session action carries the `SetPosition` it was rendered for. A repeat for a logged
   position returns `AlreadyLogged`; any other position that is not current returns
   `StalePosition`. Neither writes anything, and an action is never redirected to the current
   position. A double tap therefore cannot create a set or fill the next cluster part.
4. `substitutes`, `reportPain` and `PlanRepository` never return an exercise excluded by a
   health tag, `FLOOR_CONTACT`, missing equipment or pain suspension.
5. `start` re-checks the health gate and refuses when it is not `Open`. While the health rules
   are `UNREVIEWED`, any YES or UNKNOWN condition keeps the gate closed until specialist
   limits are recorded (PRD HLT-10).
6. `restore` changes nothing unless the whole file has been validated.

## Version 0.2: goal, measurements, photos, muscle focus

The sketch fixes meaning; D1 may improve names and must list every change.

```kotlin
enum class GoalDirection { CUT, MAINTAIN, GAIN }
enum class MeasureKind { WEIGHT, WAIST, ARM }          // grams for WEIGHT, millimetres otherwise
enum class PhotoPose { FRONT, SIDE, BACK }

data class Measurement(val id: Long, val kind: MeasureKind, val value: Int, val at: Instant)
data class Goal(                                        // every target is optional and chosen by the owner
    val direction: GoalDirection, val weight: Span?, val maintainToleranceGrams: Int?,
    val waist: Span?, val arm: Span?, val keyLifts: Map<String, Span>, val createdAt: Instant,
)
data class Span(val start: Int, val target: Int)
/** One indicator. progress is null when there is not enough data; never guess. */
data class Indicator(val kind: IndicatorKind, val current: Int?, val span: Span?, val progress: Double?,
    val state: IndicatorState, val samples: Int, val measuredAt: Instant?)
// IndicatorState: OK | NOT_ENOUGH_DATA | STALE | OPPOSITE_DIRECTION | PASSED_TARGET | IN_RANGE | OUT_OF_RANGE
data class GoalReport(val indicators: List<Indicator>, val lifts: List<Indicator>,
    val overallPercent: Int?, val weights: Map<IndicatorKind, Double>, val numbersHidden: Boolean)

interface GoalRepository {
    val goal: Flow<Goal?>
    val report: Flow<GoalReport?>
    /** resetStart is true only after the owner confirmed it explicitly (GOL-01). */
    suspend fun save(goal: GoalDraft, resetStart: Boolean): SaveResult
    fun measurements(kind: MeasureKind): Flow<List<Measurement>>
    suspend fun addMeasurement(kind: MeasureKind, value: Int, at: Instant): SaveResult
    suspend fun deleteMeasurement(id: Long): SaveResult
    /** Eating-disorder history hides numbers by default; only the owner turns them on. */
    suspend fun setNumbersVisible(visible: Boolean): SaveResult
}

data class PhotoInfo(val id: Long, val pose: PhotoPose, val takenAt: Instant, val sessionId: Long?)
interface PhotoRepository {
    val photos: Flow<List<PhotoInfo>>
    val comparison: Flow<PhotoComparison?>              // due pair per PHO-04, or null
    suspend fun save(jpeg: ByteArray, pose: PhotoPose, sessionId: Long?): SaveResult
    suspend fun full(id: Long): ByteArray?
    suspend fun thumbnail(id: Long): ByteArray?
    suspend fun delete(id: Long): SaveResult
    suspend fun deleteAll(): SaveResult
    suspend fun setComparisonDays(days: Int): SaveResult    // 14..42, default 28
}
interface FocusRepository {
    val focus: Flow<Set<Muscle>>                        // at most 2, chosen by the owner
    suspend fun setFocus(muscles: Set<Muscle>): SaveResult
}
```

Guarantees:

1. Photos stay in the app's private storage, never in MediaStore, logs, notifications or the
   recents screen. All metadata, including location, is removed before saving. No network code
   can reach them. A backup contains them only when the owner includes them.
2. Deleting a photo removes the original and the thumbnail from disk, including free database
   pages (`secure_delete`).
3. The app never derives anything from a photo and no text claims an amount of muscle or fat.
4. Every displayed number can be recomputed from stored records and carries its date and count.
5. An update from version 0.1 keeps every session, set, answer and setting. A backup made with
   0.1 restores in 0.2.

## Version 0.3: food, streak and reminders

The sketch fixes meaning; F1 may improve names and must list every change.

```kotlin
enum class Allergen { DAIRY, EGG, GLUTEN, PEANUT, TREE_NUT, SOY, FISH, SHELLFISH, SESAME }
enum class MealMoment { BEFORE_TRAINING, AFTER_TRAINING, REGULAR }
enum class DayShape { INSIDE_WINDOW, FASTED, AFTER_WINDOW, REST_DAY }      // PRD 9.10
data class FoodProfile(                                                    // all entered by the owner
    val windowStart: LocalTime, val windowEnd: LocalTime, val meals: List<LocalTime>, // 2; a third only on request
    val allergens: Set<Allergen>, val dislikes: Set<String>, val available: Set<String>?, // null = not limited
    val shakeProteinGrams: Int?, val dailyProteinTargetGrams: Int?,        // null = never shown, never guessed
)
/** grams of protein exist only when every counted ingredient has an amount and a source. */
data class Dish(val id: String, val nameFa: String, val portions: List<Portion>, val protein: Estimate?)
data class MealPlan(val at: LocalTime, val moment: MealMoment, val dish: Dish?, val alternatives: List<Dish>,
    val reason: Reason, val targetShareGrams: Int?)
data class FoodDay(val date: LocalDate, val shape: DayShape, val meals: List<MealPlan>,
    val choices: List<DayChoice>, val referral: Boolean, val reviewed: Boolean)
// DayChoice: MoveWindow | MoveMeal | MoveTraining | KeepPlan. Offered, never applied by the app.

interface FoodRepository {
    val profile: Flow<FoodProfile?>
    val today: Flow<FoodDay?>
    val catalog: Flow<List<FoodItem>>                  // for likes and available foods
    suspend fun save(profile: FoodProfile): SaveResult
    suspend fun choose(choice: DayChoice, date: LocalDate): SaveResult
    suspend fun replace(meal: Int, dishId: String, date: LocalDate): SaveResult
    fun log(from: LocalDate): Flow<List<MealLog>>
    suspend fun addLog(date: LocalDate, meal: Int, dishId: String?, noteFa: String?): SaveResult
    suspend fun deleteLog(id: Long): SaveResult
}

data class WeekStatus(val done: Int, val required: Int, val daysLeft: Int, val streakWeeks: Int,
    val shields: Int, val debt: Map<Muscle, Int>, val pausedUntil: LocalDate?)
interface StreakRepository {
    val week: Flow<WeekStatus?>
    val pauses: Flow<List<Pause>>                       // ILLNESS, INJURY, TRAVEL with first and last day
    suspend fun addPause(pause: PauseDraft): SaveResult
    suspend fun endPause(id: Long, lastDay: LocalDate): SaveResult
}

enum class ReminderKind { TRAINING_DAY, MISSED, WEEK_AT_RISK, PHOTO, BACKUP }
interface ReminderRepository {
    val settings: Flow<ReminderSettings>                // each kind on or off, quiet hours, lock-screen detail
    val permission: Flow<Boolean>
    suspend fun save(settings: ReminderSettings): SaveResult
    /** Moves the pending session to another day of the same week. It is counted once. */
    suspend fun moveSession(to: LocalDate): SaveResult
}
```

Guarantees:

1. Allergens and dislikes are hard filters on dishes, every ingredient and every alternative.
   An ingredient whose allergens are not known counts as containing all of them. When nothing is
   left, the plan says so; a filter is never loosened.
2. No calorie or protein target is derived from body data. A nutrition number is shown only with
   a source and the word «تخمینی».
3. With a condition of PRD NUT-06 answered YES or UNKNOWN there is no number, no fasting timing
   and no window advice; the referral text and the plain meal log remain.
4. The app never tells the owner to break a fast or to eat outside the window, and never judges a
   logged meal. There are no reminders about eating or body weight.
5. A reminder is written at the moment it is shown, from stored data. It is not shown when a
   session was done, is running, during a pause, in quiet hours, above two per day, or while the
   health gate is closed. The lock screen shows only a general training reminder by default.
6. Reminders survive a restart, an update, a time-zone change and a clock change, and need no
   exact-alarm permission.
7. Updates from 0.1 and 0.2 and backups made with them keep everything.
8. Every value a screen reads is filled by the real repository. A test proves it for each field.
