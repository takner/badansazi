package tech.levian.body.data

import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.room.withTransaction
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProgressStorageTest {
    private val context = RuntimeEnvironment.getApplication()
    private val name = "progress-test.db"
    private val clock = Clock.fixed(Instant.parse("2026-05-15T12:00:00Z"), ZoneOffset.UTC)
    private val db = GymDatabase.open(context, name)
    private val store = GymStore(db, TrainingData.load(context.assets), clock)
    private val goals = RoomGoals(store)
    private val photos = RoomPhotos(store)
    private val jpeg get() = javaClass.getResourceAsStream("/fixtures/rotated-camera.jpg")!!.use { it.readBytes() }

    @After fun close() { db.close(); context.deleteDatabase(name) }

    @Test fun rotatesRealTwelveMegapixelCameraInputAndStripsMetadataFromBothImages() = runBlocking {
        assertEquals(SaveResult.SAVED, photos.save(jpeg, PhotoPose.SIDE, null))
        val id = photos.photos.first().single().id
        for ((bytes, maxEdge) in listOf(photos.full(id)!! to PhotoCodec.maxEdge, photos.thumbnail(id)!! to PhotoCodec.thumbEdge)) {
            assertTrue(PhotoCodec.isStoredJpeg(bytes, maxEdge))
            val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertTrue(image.height > image.width)
            assertTrue(Color.red(image.getPixel(image.width / 2, image.height / 4)) > 230)
            assertTrue(Color.blue(image.getPixel(image.width / 2, image.height * 3 / 4)) > 230)
            image.recycle()
        }
        assertEquals(SaveResult.INVALID_INPUT, photos.save(byteArrayOf(1, 2, 3), PhotoPose.FRONT, null))
        db.withTransaction {
            db.openHelper.writableDatabase.execSQL("""CREATE TRIGGER fail_thumb BEFORE INSERT ON PhotoThumb
                BEGIN SELECT RAISE(ABORT, 'simulated thumbnail write failure'); END""")
        }
        assertEquals(SaveResult.UNAVAILABLE, photos.save(jpeg, PhotoPose.BACK, null))
        assertEquals(listOf(id), photos.photos.first().map { it.id })
        assertEquals(1, db.withTransaction { db.openHelper.readableDatabase.query("SELECT COUNT(DISTINCT photoId) FROM PhotoPart")
            .use { it.moveToFirst(); it.getInt(0) } })
    }

    private fun noiseJpeg(side: Int): ByteArray {
        // Deterministic photographic noise produces a substantial compressed payload in each SQLite row group.
        val bitmap = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888)
        val random = java.util.Random(17)
        bitmap.setPixels(IntArray(side * side) { random.nextInt() or Color.BLACK }, 0, side, 0, 0, side, side)
        val input = java.io.ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, input)
        bitmap.recycle()
        return input.toByteArray()
    }

    @Test fun singleAndBulkDeleteRemoveKnownPayloadFromRawDatabaseWalAndRollbackJournal() = runBlocking {
        val input = noiseJpeg(400)
        for (all in listOf(false, true)) {
            assertEquals(SaveResult.SAVED, photos.save(input, PhotoPose.SIDE, null))
            val id = photos.photos.first().single().id
            // Use a contiguous interior slice of the entropy stream that fits on one SQLite page.
            val markers = listOf(photos.full(id)!!, photos.thumbnail(id)!!).map { it.copyOfRange(it.size / 2, it.size / 2 + 64) }
            val path = context.getDatabasePath(name)
            val files = listOf(path, File(path.path + "-wal"), File(path.path + "-journal"))
            fun onDisk(marker: ByteArray) = files.filter(File::exists).any { file ->
                file.readBytes().toString(Charsets.ISO_8859_1).contains(marker.toString(Charsets.ISO_8859_1))
            }
            assertTrue(markers.all { it.distinct().size > 16 && onDisk(it) })
            assertEquals(SaveResult.SAVED, if (all) photos.deleteAll() else photos.delete(id))
            val remaining = files.filter(File::exists).associate { file ->
                val contents = file.readBytes().toString(Charsets.ISO_8859_1)
                file.name to markers.map { contents.indexOf(it.toString(Charsets.ISO_8859_1)) }
            }
            val modes = store.transaction {
                listOf("journal_mode", "secure_delete", "foreign_keys").associateWith { pragma ->
                    db.openHelper.writableDatabase.query("PRAGMA $pragma").use { it.moveToFirst(); it.getString(0) }
                }
            }
            assertTrue("after deleteAll=$all: $remaining, $modes", markers.none(::onDisk))
            assertNull(photos.full(id))
            assertNull(photos.thumbnail(id))
        }
    }

    @Test fun healthDefaultsMeasurementsComparisonsAndFocusSurviveReopen() = runBlocking {
        val now = clock.instant()
        val draft = GoalDraft(GoalDirection.GAIN, arm = Span(300, 340))
        assertEquals(SaveResult.SAVED, goals.save(draft, false))
        goals.save(draft.copy(arm = Span(320, 340)), false)
        assertEquals(300, goals.goal.first()!!.arm!!.start)
        goals.save(draft.copy(arm = Span(320, 340)), true)
        goals.addMeasurement(MeasureKind.ARM, 330, now)
        assertEquals(SaveResult.SAVED, goals.setFocus(setOf(Muscle.CHEST, Muscle.BACK)))
        assertEquals(SaveResult.INVALID_INPUT, goals.setFocus(setOf(Muscle.CHEST, Muscle.CORE, Muscle.BACK)))
        val gym = GymRepositories(store)
        val images = PhotoCodec.prepare(jpeg)!!
        store.transaction {
            for ((id, days) in listOf(1L to 42L, 2L to 28L, 3L to 20L, 4L to 0L)) {
                store.progress.insert(Photo(id, now.minus(Duration.ofDays(days)).toString(), "FRONT", "$id.jpg", null))
                db.openHelper.writableDatabase.writeImages(id, images)
            }
        }
        for (answer in listOf(HealthAnswer.YES, HealthAnswer.UNKNOWN, HealthAnswer.NO)) {
            gym.update(store.transaction { store.screening().answers }.copy(conditions = mapOf(HealthTag.EATING_DISORDER to answer)))
            val hidden = answer != HealthAnswer.NO
            assertEquals(hidden, goals.report.first()!!.numbersHidden)
            assertEquals(!hidden, goals.numbersVisible.first())
            assertEquals(if (hidden) null else 2L, photos.comparison.first()?.earlier?.id)
        }
        assertEquals(SaveResult.INVALID_INPUT, photos.setComparisonDays(13))
        photos.setComparisonDays(42)
        goals.setNumbersVisible(true)
        gym.update(HealthAnswers(conditions = mapOf(HealthTag.EATING_DISORDER to HealthAnswer.UNKNOWN)))
        assertNull(photos.comparison.first())
        assertEquals(SaveResult.SAVED, photos.setComparisonReminderEnabled(true))
        db.close()
        val reopened = GymDatabase.open(context, name)
        try {
            val session = GymStore(reopened, store.data, clock)
            val restored = RoomGoals(session)
            assertEquals(50.0, restored.report.first()!!.indicators.single().progress!! * 100, 0.001)
            assertEquals(setOf(Muscle.CHEST, Muscle.BACK), restored.focus.first())
            assertEquals(1L, RoomPhotos(session).comparison.first()!!.earlier.id)
            val measurement = restored.measurements(MeasureKind.ARM).first().single()
            assertEquals(SaveResult.SAVED, restored.deleteMeasurement(measurement.id))
            assertNull(restored.report.first()!!.indicators.single().current)
        } finally { reopened.close() }
    }

    @Test fun everyOfferedKeyLiftCanBeSavedEvenIfItCannotBeClustered() = runBlocking {
        val gym = GymRepositories(store)
        gym.update(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
            RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO))
        gym.save(OnboardingAnswer.Gym(defaultGear(context, store.data), DumbbellEntryMode.PER_HAND))
        gym.setMovementLimits(setOf(BioTag.DEEP_KNEE), false, null)
        val targets = goals.availableKeyLifts.first().associate { it.exerciseId to Span(10000, 20000) }
        assertTrue("dumbbell_step_up" in targets)
        val draft = GoalDraft(GoalDirection.GAIN, keyLifts = targets)
        assertEquals(SaveResult.SAVED, goals.save(draft, false))
        assertEquals(targets, goals.goal.first()!!.keyLifts)
        gym.setMovementLimits(emptySet(), false, null)
        assertEquals(SaveResult.SAVED, goals.save(draft, false))
        assertEquals(SaveResult.INVALID_INPUT, goals.save(draft.copy(keyLifts = mapOf("dumbbell_curl" to Span(1, 2))), false))
    }

    @Test fun exampleKUsesCurrentKeyStationsAndOffersTheAllowedSubstituteItsOwnGoal() = runBlocking {
        val repositories = GymRepositories(store)
        repositories.update(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
            RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO))
        val gear = defaultGear(context, store.data)
        repositories.save(OnboardingAnswer.Gym(gear, DumbbellEntryMode.PER_HAND))
        val targets = mapOf("barbell_bench_press" to Span(70000, 85000), "barbell_back_squat" to Span(90000, 110000),
            "pull_up" to Span(0, 10000), "barbell_deadlift" to Span(110000, 130000))
        val loads = mapOf("barbell_bench_press" to 75000, "barbell_back_squat" to 100000,
            "pull_up" to 4000, "barbell_deadlift" to 115000)
        val now = clock.instant()
        val draft = GoalDraft(GoalDirection.CUT, Span(84000, 80000), waist = Span(920, 860), keyLifts = targets)
        assertEquals(SaveResult.SAVED, goals.save(draft, false))
        repeat(3) { goals.addMeasurement(MeasureKind.WEIGHT, 82400, now.minus(Duration.ofDays(it.toLong()))) }
        goals.addMeasurement(MeasureKind.WAIST, 890, now)
        fun record(plan: SessionPreview, grams: Int) {
            val slot = plan.slots.first()
            val id = store.dao.insert(Workout(startedAt = now.toString(), endedAt = now.toString(), type = plan.type,
                variant = plan.variant, status = SessionStatus.COMPLETED, plan = plan.pack(),
                plannedWorkSets = plan.slots.sumOf { it.plannedSets }))
            repeat(slot.plannedSets) { index ->
                val at = SetPosition(id, 0, false, index, null)
                store.dao.insert(SetLog(sessionId = id, token = at.pack(), exerciseId = slot.exercise.id,
                    equipmentId = slot.equipmentId, loadType = slot.exercise.loadType, loadGrams = grams,
                    reps = listOf(slot.exercise.repMin).pack(), rating = SetRating.OK, estimatedRir = 2,
                    status = SetStatus.DONE, loggedAt = now.toString()))
            }
        }
        store.transaction {
            for (type in splitCycle) {
                val plan = store.planner.preview(type, SessionVariant.FULL, store.inputs())!!
                record(plan, loads.getValue(plan.slots.first().exercise.id))
            }
        }
        assertEquals(41, goals.report.first()!!.overallPercent)
        val before = goals.report.first()
        val history = store.transaction { store.history() }
        store.transaction {
            val speed = Extra("speed", ExtraKind.SPEED, "machine_chest_press", 3, reps = 5,
                loadGrams = 15000, state = ExtraState.DONE)
            store.dao.put(ExtraRow(history.first().id, speed.id, speed.pack(), false, now.toString()))
        }
        assertEquals(before, goals.report.first())
        assertEquals(history, store.transaction { store.history() })
        val bench = gear.single { it.id == "barbell" }
        repositories.update(bench.copy(available = false))
        val replacement = store.transaction {
            store.planner.preview(SessionType.UPPER_A, SessionVariant.FULL, store.inputs())!!
        }
        val key = replacement.slots.first().exercise.id
        assertTrue(goals.availableKeyLifts.first().any { it.exerciseId == key })
        assertFalse(goals.report.first()!!.lifts.any { it.lift?.exerciseId == "barbell_bench_press" })
        goals.save(draft.copy(keyLifts = mapOf(key to Span(10000, 20000))), false)
        store.transaction { record(replacement, 12500) }
        assertEquals(0.25, goals.report.first()!!.lifts.single().progress!!, 0.0001)
        repositories.update(store.transaction { store.screening().answers }.copy(currentPain = HealthAnswer.UNKNOWN))
        assertTrue(goals.report.first()!!.lifts.isEmpty())
    }

    @Test fun threeHundredPhotosKeepGalleryAndWorkoutReadsIndependentOfBlobSize() = runBlocking(Dispatchers.IO) {
        val images = PhotoCodec.prepare(noiseJpeg(1000))!!
        suspend fun medianMicros(read: suspend () -> Unit): Long {
            repeat(5) { read() }
            return List(31) { val start = System.nanoTime(); read(); (System.nanoTime() - start) / 1000 }.sorted()[15]
        }
        val gym = GymRepositories(store)
        gym.save(OnboardingAnswer.Disclaimer(clock.instant()))
        gym.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 27, Experience.INTERMEDIATE, 55))
        gym.update(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
            RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO))
        gym.save(OnboardingAnswer.Gym(defaultGear(context, store.data), DumbbellEntryMode.PER_HAND))
        gym.save(OnboardingAnswer.TrainingStyle(true, true))
        gym.save(OnboardingAnswer.Schedule(setOf(java.time.DayOfWeek.FRIDAY), java.time.LocalTime.NOON, true))
        assertTrue(gym.start(SessionVariant.FULL, emptyMap()) is StartResult.Started)
        suspend fun workout() { assertNotNull(gym.active.first()?.target) }
        val before = medianMicros { workout() }
        store.transaction {
            repeat(300) {
                val id = it + 1L
                store.progress.insert(Photo(id, clock.instant().toString(), "FRONT", "$id.jpg", null))
                db.openHelper.writableDatabase.writeImages(id, images)
            }
        }
        val after = medianMicros { workout() }
        val gallery = medianMicros { assertEquals(300, photos.photos.first().size) }
        val thumb = medianMicros { assertArrayEquals(images.thumb, photos.thumbnail(150)) }
        println("300-photo benchmark: DB=${context.getDatabasePath(name).length()} bytes; full=${images.full.size} bytes; " +
            "median of 31 warm reads (us): workoutBefore=$before workoutAfter=$after gallery=$gallery thumbnail=$thumb")
    }
}
