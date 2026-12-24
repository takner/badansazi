package tech.levian.body.data

import android.content.Context
import java.time.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.*
import tech.levian.body.contract.*
import tech.levian.body.engine.*
import tech.levian.body.model.*

internal class GymRepositories(private val store: GymStore, permissionCheck: () -> Boolean? = { null }) : OnboardingRepository, HealthRepository,
    EquipmentRepository, PlanRepository, SessionController by RoomSessions(store), HistoryRepository {
    constructor(db: GymDatabase, data: TrainingData, clock: Clock) : this(GymStore(db, data, clock))
    private val dao = store.dao
    val timer: RestTimer = StoredTimer(store)
    private val exercises = store.data.exercises.associateBy { it.id }
    val catalog = object : CatalogRepository {
        override fun exercise(id: String) = exercises[id]
        override fun media(id: String) = store.data.media[id] ?: ExerciseMedia.Placeholder
    }

    override val state = store.observe("ProfileRow", "ScreeningRow", "EquipmentRow", read = store::onboarding)
    override suspend fun save(step: OnboardingAnswer) = store.action(
        if (step is OnboardingAnswer.Health) StorageAction.HEALTH else StorageAction.ONBOARDING, Unit) {
        store.transaction {
            val profile = store.profile()
            when (step) {
                is OnboardingAnswer.Disclaimer -> dao.put(profile.copy(disclaimer = step.pack()))
                is OnboardingAnswer.Profile -> dao.put(profile.copy(profile = step.pack()))
                is OnboardingAnswer.Health -> store.save(store.screening().withAnswers(step.answers))
                is OnboardingAnswer.Gym -> {
                    dao.clearGear()
                    step.items.forEach { dao.put(EquipmentRow(it.id, it.pack())) }
                    dao.put(profile.copy(dumbbellMode = step.dumbbellMode))
                }
                is OnboardingAnswer.TrainingStyle -> dao.put(profile.copy(trainingStyle = step.pack()))
                is OnboardingAnswer.Schedule -> {
                    val previous = profile.schedule?.unpack<OnboardingAnswer.Schedule>()
                    if (step.copy(effectiveFrom = null) != previous?.copy(effectiveFrom = null)) {
                        store.saveSchedule(profile, step)
                    }
                }
            }
        }
        if (step is OnboardingAnswer.Gym) refreshGear()
    }

    override val screening = store.observe("ScreeningRow", read = store::screening)
    private val assessment = screening.map(store.data.healthRules::assess)
    override val gate = assessment.map { it.gate }.distinctUntilChanged()
    override val needsAssessment = assessment.map { it.needsAssessment }.distinctUntilChanged()
    override suspend fun update(answers: HealthAnswers) = save(OnboardingAnswer.Health(answers))
    override suspend fun setMovementLimits(limits: Set<BioTag>, fromSpecialist: Boolean, noteFa: String?) = store.guardedTransaction(StorageAction.HEALTH, Unit) {
        val screening = store.screening()
        val remaining = screening.limits.filter { it.fromSpecialist != fromSpecialist }
        store.save(screening.copy(limits = remaining + MovementLimits(limits, fromSpecialist, noteFa),
            specialistAssessmentCurrent = fromSpecialist || screening.specialistAssessmentCurrent))
    }
    override suspend fun confirmClearance(date: LocalDate) = store.guardedTransaction(StorageAction.HEALTH, Unit) {
        store.save(store.screening().copy(clearanceDate = date))
    }

    override val equipment = store.observe("EquipmentRow", read = store::gear)
    override suspend fun update(item: Equipment) = store.action(StorageAction.EQUIPMENT, Unit) {
        store.transaction { dao.put(EquipmentRow(item.id, item.pack())) }
        refreshGear()
    }

    override fun loadStep(equipmentId: String, fromGrams: Int, up: Boolean): Int? {
        val gear = gearSnapshot[equipmentId]?.takeIf { it.available } ?: return null
        if (!up) return roundDown(gear, fromGrams.toLong() - 1)
        return nextUp(gear, fromGrams)
    }
    @Volatile private var gearSnapshot = emptyMap<String, Equipment>()
    suspend fun initializeGear(context: Context) = store.action(StorageAction.EQUIPMENT, Unit) {
        store.transaction {
            val saved = store.gear().associateBy { it.id }
            val defaults = defaultGear(context, store.data)
            fun oldRange(item: Equipment) = item.copy(maxGrams = item.minGrams + item.stepGrams)
            // A confirmed gym has no per-field provenance in v1. Only upgrade the complete,
            // untouched factory set. A confirmed empty gym and any customized gym stay as saved.
            val factorySet = defaults.size == saved.size && defaults.all { saved[it.id] == oldRange(it) }
            if (store.profile().dumbbellMode == null || factorySet) {
                for (item in defaults) {
                    if (saved.isEmpty() || (oldRange(item) != item && saved[item.id] == oldRange(item))) {
                        dao.put(EquipmentRow(item.id, item.pack()))
                    }
                }
            }
        }
        refreshGear()
    }
    private val gearLock = Mutex()
    private suspend fun refreshGear() = gearLock.withLock {
        gearSnapshot = store.transaction { store.gear().associateBy { it.id } }
    }

    fun backup(context: Context, versionCode: Int, files: BackupFiles = SafFiles(context)) =
        GymBackup(context, store, versionCode, files) { staged ->
            val gear = staged.gym().gear().associate { it.id to it.item.unpack<Equipment>() }
            gearLock.withLock {
                store.transaction { replaceTables(store.db.openHelper.writableDatabase, staged.openHelper.readableDatabase) }
                gearSnapshot = gear
            }
        }

    @Volatile private var previewVariant: SessionVariant? = null
    private fun defaultVariant() = defaultVariant(store.profile().profile?.unpack<OnboardingAnswer.Profile>()?.durationMinutes
        ?: EngineConfig.fullMinutes.first)
    override val next = store.observe("ProfileRow", "ScreeningRow", "EquipmentRow", "Workout", "ExercisePain", "DeloadResponse", "ProgressSettings",
        "SetLog", "ActiveCursor", "PauseRow", "MoveRow", "AnswerRow", "LimitRow", daily = true, scheduleDeadline = true) {
        store.homePreview(defaultVariant())
    }
    override suspend fun answerDeload(offer: DeloadOffer, accept: Boolean) = store.guardedTransaction(StorageAction.PLAN, false) {
        if (dao.cursor() != null || store.deload().offer != offer) return@guardedTransaction false
        dao.insert(DeloadResponse(offer.afterSessionId, offer.cause, accept))
        true
    }
    override suspend fun preview(variant: SessionVariant) = store.guardedTransaction(StorageAction.PLAN, null) {
        previewVariant = variant
        store.preview(variant)
    }
    override suspend fun substitutes(type: SessionType, slotOrder: Int) = substitutes(type, slotOrder, emptyMap())
    override suspend fun substitutes(type: SessionType, slotOrder: Int, swaps: Map<Int, String>) = store.guardedTransaction(StorageAction.PLAN, emptyList()) {
        val activePlan = dao.cursor()?.let { dao.workout(it.sessionId).plan.unpack<SessionPreview>() }
        val base = activePlan ?: store.preview(previewVariant ?: defaultVariant())
        if (base == null || base.type != type) return@guardedTransaction emptyList()
        var current: SessionPreview = base
        val inputs = store.inputs()
        if (activePlan == null && swaps.isNotEmpty()) {
            for ((order, id) in swaps.toSortedMap()) {
                val replacement = store.planner.replacement(current, order, id, inputs) ?: continue
                current = current.copy(slots = current.slots.map {
                    if (it.order == order) store.adjusted(replacement, current.deload) else it
                })
            }
        }
        store.planner.substitutes(current, slotOrder, inputs)
    }
    private fun painInActiveSession(id: String) = dao.cursor()?.let { cursor ->
        dao.pain(cursor.sessionId).any { it.exerciseId == id }
    } == true
    override suspend fun answerStillInPain(exerciseId: String, yes: Boolean) = store.guardedTransaction(StorageAction.PAIN, Unit) {
        if (!painInActiveSession(exerciseId)) store.changePain(exerciseId) { it.answerStillInPain(yes) }
    }
    override suspend fun reactivateManually(exerciseId: String) = store.guardedTransaction(StorageAction.PAIN, Unit) {
        if (!painInActiveSession(exerciseId)) store.changePain(exerciseId) { it.reactivateManually() }
    }
    override val sessions = store.observe("Workout", "SetLog", "PainRow", read = store::history)
    override fun exercise(id: String) = with(store) { dao.exerciseLogs(id).map { rows -> rows.map(SetLog::record) }.recoverReads() }

    val storageFailures get() = store.storageFailures
    private val week = RoomWeek(store, permissionCheck)
    private val goals = RoomGoals(store)
    private val photos = RoomPhotos(store)
    fun container(backup: BackupService) = AppContainer(this, this, this, this, this, timer, this, catalog, backup, PendingUpdates,
        goals = goals, photos = photos, focus = goals, food = RoomFood(store), streak = week,
        reminders = week, storageFailures = storageFailures)
}

suspend fun openGym(context: Context, clock: Clock = DeviceClock): AppContainer =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        GymBackup.clearAbandonedStaging(context)
        val repositories = GymRepositories(GymStore(GymDatabase.open(context), TrainingData.load(context.assets), clock)) {
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            (android.os.Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED) && manager.areNotificationsEnabled() &&
                manager.getNotificationChannel("training_reminders")?.importance != android.app.NotificationManager.IMPORTANCE_NONE
        }
        repositories.initializeGear(context)
        @Suppress("DEPRECATION")
        val versionCode = context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        repositories.container(repositories.backup(context, versionCode))
    }

private object PendingUpdates : UpdateService {
    override suspend fun check() = UpdateCheck.Failed(UpdateFailure.UNAVAILABLE)
    override suspend fun download(info: UpdateInfo) = DownloadResult.Failed(UpdateFailure.UNAVAILABLE)
}

private object DeviceClock : Clock() {
    override fun instant(): Instant = Instant.now()
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = Clock.system(zone)
}
