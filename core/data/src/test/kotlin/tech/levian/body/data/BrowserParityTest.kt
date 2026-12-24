package tech.levian.body.data

import androidx.room.Room
import androidx.room.withTransaction
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.model.*
import java.time.Clock
import java.time.ZoneOffset
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowserParityTest {
    @Test fun writeFullSessionRows() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, GymDatabase::class.java).build()
        val folder = File(requireNotNull(System.getProperty("parityOutput"))).apply { mkdirs() }
        try {
            val data = TrainingData.load(context.assets)
            val instant = Instant.parse("2026-12-20T12:00:00Z")
            val gym = GymRepositories(db, data, Clock.fixed(instant, ZoneOffset.UTC))
            gym.save(OnboardingAnswer.Disclaimer(instant))
            gym.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 30, Experience.INTERMEDIATE, 60))
            gym.update(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
                RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO))
            gym.save(OnboardingAnswer.Gym(defaultGear(context, data), DumbbellEntryMode.BOTH_HANDS))
            gym.save(OnboardingAnswer.TrainingStyle(true, false))
            gym.save(OnboardingAnswer.Schedule(setOf(java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.MONDAY,
                java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.THURSDAY), java.time.LocalTime.of(18, 0), true))
            check(gym.start(SessionVariant.FULL, emptyMap(), false) is StartResult.Started)
            suspend fun active() = requireNotNull(gym.active.first())
            suspend fun point() = requireNotNull(active().position)
            suspend fun log() {
                val at = point()
                val exercise = active().currentSlot!!.exercise
                val grams = if (exercise.loadType == LoadType.PER_HAND && exercise.implementCount == 2) 10000 else 20000
                val reps = active().target!!.reps
                check((if (at.isWarmup) gym.logWarmup(at, grams, reps)
                    else gym.logSet(at, grams, reps, SetRating.OK)) is LogResult.Saved)
            }
            while (point().isWarmup) { log(); gym.timer.skip() }
            log()
            check(gym.undo(active().undoPosition!!) is LogResult.Saved)
            log()
            gym.timer.adjust(30)
            val last = active().records.last()
            check(gym.editSet(last.id, 25000, last.reps, SetRating.OK) is LogResult.Saved)
            gym.timer.skip()
            val swap = gym.substitutes(active().preview.type, point().slotOrder).first()
            check(gym.swap(point(), swap.id) is LogResult.Saved)
            gym.reportPain(point(), BodyArea.SHOULDER, null)
            repeat(2) { check(gym.skipSlot(point()) is LogResult.Saved) }
            while (active().position != null) { log(); gym.timer.skip() }
            check(gym.finish()?.status == SessionStatus.COMPLETED)
            db.withTransaction {
                val result = backupTables.associateWith { table ->
                    db.openHelper.readableDatabase.query("SELECT * FROM $table ORDER BY rowid").use { c ->
                        buildList {
                            while (c.moveToNext()) add(c.columnNames.mapIndexed { i, name ->
                                name to if (c.isNull(i)) null else c.getString(i)
                            }.toMap())
                        }
                    }
                }.filterValues { it.isNotEmpty() }
                File(folder, "session.json").writeText(result.pack())
            }
        } finally { db.close() }
    }

    @Test fun writeHealthMatrix() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, GymDatabase::class.java).build()
        val folder = File(requireNotNull(System.getProperty("parityOutput"))).apply { mkdirs() }
        try {
            val training = TrainingData.load(context.assets)
            val gym = GymRepositories(db, training, Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC))
            gym.save(OnboardingAnswer.Gym(defaultGear(context, training), DumbbellEntryMode.PER_HAND))
            val no = HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
                RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO)
            val cases = mutableListOf<Map<String, String>>()
            suspend fun checkCase(answers: HealthAnswers, tags: Set<BioTag> = emptySet(), specialist: Boolean = false) {
                gym.update(answers)
                gym.setMovementLimits(tags, specialist, null)
                val plan = gym.preview(SessionVariant.FULL)
                val alternatives = plan?.slots.orEmpty().associate { slot ->
                    slot.order to gym.substitutes(plan!!.type, slot.order).map { it.id }
                }
                cases += mapOf("answers" to answers.pack(), "tags" to tags.pack(), "specialist" to specialist.pack(),
                    "gate" to gym.gate.first().pack(), "plan" to plan.pack(), "alternatives" to alternatives.pack(),
                    "notices" to training.healthRules.assess(gym.screening.first()).notices.map { it.name }.pack())
            }
            checkCase(no)
            BioTag.entries.forEach { checkCase(no, setOf(it)) }
            for (answer in HealthAnswer.entries) {
                RedFlag.entries.forEach { checkCase(no.copy(redFlags = no.redFlags + (it to answer))) }
                HealthTag.entries.forEach {
                    val answers = no.copy(conditions = no.conditions + (it to answer))
                    checkCase(answers)
                    checkCase(answers, setOf(BioTag.OVERHEAD), true)
                }
                checkCase(no.copy(currentPain = answer))
                checkCase(no.copy(relatedSurgery = answer))
            }
            File(folder, "health.json").writeText(cases.pack())
        } finally { db.close() }
    }

    @Test fun writeAndroidReference() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, GymDatabase::class.java).build()
        val folder = File(requireNotNull(System.getProperty("parityOutput"))).apply { mkdirs() }
        try {
            val trace = parityTrace(db, TrainingData.load(context.assets)) {
                val archive = File(folder, "synthetic.zip")
                try {
                    db.withTransaction {
                        val sql = db.openHelper.writableDatabase
                        sql.execSQL("SAVEPOINT web_fixture")
                        try {
                            // Span multiple authenticated records, including rows without a web screen.
                            val random = kotlin.random.Random(90210)
                            repeat(120) {
                                val note = buildString { repeat(900) { append(random.nextInt(33, 127).toChar()) } }
                                db.days().insert(MealEntry(date = "2026-03-21", meal = 1, dishId = null, dishName = null, note = note))
                            }
                            db.days().insert(ReminderSent("2026-03-21", "BACKUP"))
                            val store = GymStore(db, TrainingData.load(context.assets), Clock.system(ZoneOffset.UTC))
                            check(RoomGoals(store).save(GoalDraft(GoalDirection.GAIN, arm = Span(300, 340)), true) == SaveResult.SAVED)
                            val jpeg = javaClass.getResourceAsStream("/fixtures/rotated-camera.jpg")!!.use { it.readBytes() }
                            val images = PhotoCodec.prepare(jpeg)!!
                            store.progress.insert(Photo(908, "2026-03-21T01:00:00Z", "SIDE", "web-private-marker.jpg", null))
                            sql.writeImages(908, images)
                            fun export(name: String) {
                                BackupArchive(sql).write(archive, Instant.parse("2026-03-21T02:00:00Z"),
                                    3, true, db.gym().closedCount())
                                File(folder, name).outputStream().use {
                                    BackupCrypto.encrypt(archive, it, "synthetic-fixture".toCharArray())
                                }
                            }
                            export("cluster.bsbak")
                            sql.execSQL("SAVEPOINT assisted")
                            val machine = machineGear(context, store.data).single { it.type == "assisted_pullup_machine" }
                            store.dao.put(EquipmentRow(machine.id, machine.pack()))
                            val lift = store.data.exercises.single { it.id == "assisted_pull_up" }
                            val goal = GoalDraft(GoalDirection.GAIN, keyLifts = mapOf(lift.id to Span(-30000, -10000)))
                            check(RoomGoals(store).save(goal, true) == SaveResult.SAVED)
                            val assisted = PlannedSlot(0, lift, machine.id, 3, null, 90, null, Reason(ReasonCode.PLANNED), lift.muscle)
                            val plan = SessionPreview(SessionType.UPPER_A, SessionVariant.FULL, listOf(assisted),
                                emptyList(), emptyList(), 55..70)
                            val at = "2026-03-19T10:00:00Z"
                            val assistedId = store.dao.insert(Workout(startedAt = at, endedAt = at, type = plan.type,
                                variant = plan.variant, status = SessionStatus.COMPLETED, plan = plan.pack(), plannedWorkSets = 3))
                            repeat(3) { index ->
                                val token = SetPosition(assistedId, 0, false, index, null).pack()
                                store.dao.insert(SetLog(sessionId = assistedId, token = token, exerciseId = lift.id,
                                    equipmentId = machine.id, loadType = lift.loadType, loadGrams = -20000, reps = "[10]",
                                    rating = SetRating.OK, estimatedRir = 2, status = SetStatus.DONE, loggedAt = at))
                                store.dao.put(LogReceipt(assistedId, token))
                            }
                            export("assisted.bsbak")
                            sql.execSQL("ROLLBACK TO assisted")
                            sql.execSQL("RELEASE assisted")
                            sql.execSQL("SAVEPOINT history")
                            val first = db.gym().completed().first()
                            val sets = db.gym().sets(first.id)
                            repeat(300 - db.gym().closedCount() - 1) { i ->
                                val time = Instant.parse(first.startedAt).minusSeconds((i + 1) * 210000L).toString()
                                val id = db.gym().insert(first.copy(id = 0, startedAt = time, endedAt = time))
                                for (record in sets) {
                                    val token = record.token.unpack<SetPosition>().copy(sessionId = id).pack()
                                    db.gym().insert(record.copy(id = 0, sessionId = id, token = token, loggedAt = time))
                                    db.gym().put(LogReceipt(id, token))
                                }
                            }
                            // Benchmark a regular work set with the full two years of comparable lifts.
                            sql.execSQL("DELETE FROM Workout WHERE status='ACTIVE'")
                            val session = db.gym().insert(first.copy(id = 0, startedAt = "2026-03-21T01:59:00Z",
                                endedAt = null, status = SessionStatus.ACTIVE))
                            val slot = first.plan.unpack<SessionPreview>().slots.first()
                            db.gym().insert(ActiveCursor(sessionId = session,
                                position = SetPosition(session, slot.order, false, 0, null).pack()))
                            export("history.bsbak")
                            sql.execSQL("ROLLBACK TO history")
                            sql.execSQL("RELEASE history")
                            db.gym().put(EquipmentRow("invalid", "{}"))
                            export("invalid-nested.bsbak")
                        } finally {
                            sql.execSQL("ROLLBACK TO web_fixture")
                            sql.execSQL("RELEASE web_fixture")
                        }
                    }
                } finally { archive.delete() }
            }
            File(folder, "trace.json").writeText(trace.pack())
        } finally { db.close() }
    }
}
