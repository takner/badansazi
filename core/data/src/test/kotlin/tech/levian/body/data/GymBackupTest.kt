package tech.levian.body.data

import android.net.Uri
import androidx.room.withTransaction
import java.io.*
import java.time.*
import java.util.zip.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class GymBackupTest {
    private val context = RuntimeEnvironment.getApplication()
    private val clock = Clock.fixed(Instant.parse("2025-05-01T10:00:00Z"), ZoneOffset.UTC)
    private val name = "backup-test.db"
    private val uri = Uri.parse("content://test.documents/document/backup.bsbak")
    private val password get() = "synthetic-fixture".toCharArray()
    private var bytes = ByteArray(0)
    private lateinit var db: GymDatabase
    private lateinit var gym: GymRepositories
    private lateinit var backup: GymBackup

    private fun open() {
        db = GymDatabase.open(context, name)
        gym = GymRepositories(db, TrainingData.load(context.assets), clock)
        backup = gym.backup(context, 15)
    }
    @Before fun setup() {
        context.deleteDatabase(name)
        open()
        val resolver = shadowOf(context.contentResolver)
        resolver.registerInputStreamSupplier(uri) { bytes.inputStream() }
        resolver.registerOutputStreamSupplier(uri) {
            object : ByteArrayOutputStream() {
                override fun close() { bytes = toByteArray() }
            }
        }
    }
    @After fun close() { db.close() }

    private suspend fun start() {
        gym.save(OnboardingAnswer.Disclaimer(clock.instant()))
        gym.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 28, Experience.INTERMEDIATE, 55))
        gym.update(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
            RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO))
        gym.save(OnboardingAnswer.Gym(defaultGear(context, TrainingData.load(context.assets)), DumbbellEntryMode.PER_HAND))
        gym.save(OnboardingAnswer.TrainingStyle(true, true))
        gym.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.THURSDAY), LocalTime.NOON, true))
        assertTrue(gym.start(SessionVariant.FULL, emptyMap()) is StartResult.Started)
    }
    private suspend fun active() = requireNotNull(gym.active.first())

    private suspend fun photo() {
        val jpeg = requireNotNull(javaClass.getResourceAsStream("/fixtures/rotated-camera.jpg")).use { it.readBytes() }
        val photos = gym.container(backup).photos
        assertEquals(SaveResult.SAVED, photos.save(jpeg, PhotoPose.FRONT, null))
    }

    private suspend fun export(photos: Boolean = false): BackupInfo {
        val result = backup.export(uri.toString(), password, photos)
        assertTrue(result.toString(), result is BackupResult.Exported)
        return (result as BackupResult.Exported).info
    }

    /** Compare every application column, including hidden receipts, typed JSON and photo bytes. */
    private suspend fun contents() = db.withTransaction {
        backupTables.associateWith { table ->
            db.openHelper.readableDatabase.query("SELECT * FROM $table ORDER BY rowid").use { rows ->
                buildList {
                    while (rows.moveToNext()) add(rows.columnNames.indices.map { i ->
                        if (rows.getType(i) == android.database.Cursor.FIELD_TYPE_BLOB) sha256().digest(rows.getBlob(i)).hex()
                        else rows.getString(i)
                    })
                }
            }
        }
    }

    @Test fun safRoundTripToFreshInstallRestoresEveryTableAndActiveCluster() = runBlocking {
        start()
        gym.setMovementLimits(setOf(BioTag.OVERHEAD), false, null)
        gym.skipSlot(active().position!!)
        gym.reportPain(active().position!!, BodyArea.OTHER, null)
        gym.finish()
        assertTrue(gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true) is StartResult.Started)
        while (active().position?.isWarmup == true) {
            val point = active().position!!
            assertEquals(LogResult.Saved(point), gym.logWarmup(point, 12_500, 8))
            gym.timer.skip()
        }
        val first = active().position!!
        assertEquals(LogResult.Saved(first), gym.logSet(first, 22_500, 8, SetRating.OK))
        gym.timer.skip()
        val logged = requireNotNull(active().position)
        assertEquals(LogResult.Saved(logged), gym.logSet(logged, 22_500, 8, SetRating.OK))
        val session = active()
        val timer = gym.timer.state.first()
        val app = gym.container(backup)
        app.goals.save(GoalDraft(GoalDirection.GAIN, arm = Span(320, 340)), false)
        app.goals.addMeasurement(MeasureKind.ARM, 331, clock.instant())
        app.focus.setFocus(setOf(Muscle.BACK))
        photo()
        val info = export(true)
        assertEquals(2, info.setCount) // Two finished working sets alongside skips and warm-ups.
        assertEquals(2, info.sessionCount)
        assertTrue(info.photosIncluded)
        assertEquals(1, info.photoCount)
        val expected = contents()
        db.close()
        context.deleteDatabase(name)
        open()
        val fresh = contents()
        assertEquals(InspectResult.Valid(info), backup.inspect(uri.toString(), password))
        assertEquals(fresh, contents())
        assertEquals(RestoreResult.Restored(info), backup.restore(uri.toString(), password))
        assertEquals(expected, contents())
        assertEquals(22_500, gym.loadStep("barbell", 20_000, true))
        db.close()
        open()
        assertEquals(session, active())
        assertEquals(timer, gym.timer.state.first())
        assertEquals(LogResult.AlreadyLogged(logged), gym.logSet(logged, 22_500, 8, SetRating.OK))
        assertEquals(LogResult.Saved(logged), gym.undo(logged))
    }

    @Test fun positiveClusterPartRequiresPendingDataExceptWhileDecidingAfterPain() = runBlocking {
        start()
        // 0.3 and 0.4 share the same schema six archive writer.
        suspend fun roundTrip(versionCode: Int) {
            backup = gym.backup(context, versionCode)
            val expected = active()
            val info = export()
            assertEquals(InspectResult.Valid(info), backup.inspect(uri.toString(), password))
            assertEquals(RestoreResult.Restored(info), backup.restore(uri.toString(), password))
            assertEquals(expected, active())
        }
        roundTrip(4)
        val store = GymStore(db, TrainingData.load(context.assets), clock)
        store.transaction {
            val cursor = store.dao.cursor()!!
            val row = store.dao.workout(cursor.sessionId)
            val plan = row.plan.unpack<SessionPreview>()
            val first = plan.slots.first().copy(clusterPattern = listOf(2, 2, 2), intraClusterSeconds = 20)
            store.dao.update(row.copy(plan = plan.copy(slots = listOf(first) + plan.slots.drop(1)).pack()))
            val at = SetPosition(row.id, first.order, false, 0, 2)
            store.dao.update(cursor.copy(position = at.pack(), pendingLoad = 40000, pendingReps = listOf(2, 1).pack()))
        }
        roundTrip(3)
        assertEquals(listOf(2, 1), active().pendingClusterReps)
        gym.reportPain(active().position!!, BodyArea.WRIST, null)
        roundTrip(3)
        assertTrue(active().awaitingPainDecision)
        store.transaction { store.dao.update(store.dao.cursor()!!.copy(awaitingPain = false)) }
        export()
        assertEquals(InspectResult.Failed(BackupFailure.CORRUPT), backup.inspect(uri.toString(), password))
        assertEquals(RestoreResult.Failed(BackupFailure.CORRUPT), backup.restore(uri.toString(), password))
    }

    @Test fun schemaSixRestoresFoodOverridesLogsPausesMovesAndOptInSettings() = runBlocking {
        start()
        gym.finish()
        val nextClock = Clock.offset(clock, Duration.ofDays(7))
        val store = GymStore(db, TrainingData.load(context.assets), nextClock)
        val food = RoomFood(store)
        val reminders = RoomWeek(store) { true }
        val date = LocalDate.now(nextClock)
        val profile = FoodProfile(LocalTime.NOON, LocalTime.of(21, 0), listOf(LocalTime.NOON, LocalTime.of(20, 0)),
            LocalTime.of(7, 0), emptySet(), emptySet(), null, false, null, null, null)
        assertEquals(SaveResult.SAVED, food.save(profile))
        assertEquals(SaveResult.SAVED, food.choose(DayChoice.KeepPlan,date))
        val dish = food.today.first()!!.meals.first().alternatives.first()
        assertEquals(SaveResult.SAVED, food.replace(0,dish.id,date))
        assertEquals(SaveResult.SAVED, food.addLog(date,0,dish.id,null))
        assertEquals(SaveResult.SAVED, reminders.save(ReminderSettings(setOf(ReminderKind.TRAINING_DAY),LocalTime.of(9,0))))
        assertNotNull(reminders.claim())
        assertEquals(SaveResult.SAVED, reminders.moveSession(date.plusDays(1)))
        assertEquals(SaveResult.SAVED, reminders.addPause(PauseDraft(PauseKind.TRAVEL,date.plusDays(3),date.plusDays(4))))
        val info = export()
        val expected = contents()
        db.close()
        context.deleteDatabase(name)
        open()
        assertEquals(InspectResult.Valid(info),backup.inspect(uri.toString(),password))
        assertEquals(RestoreResult.Restored(info),backup.restore(uri.toString(),password))
        assertEquals(expected,contents())
    }

    @Test fun fatigueOfferRequiresConsentAndRestoresItsSavedAnswer() = runBlocking {
        start()
        gym.finish()
        gym.save(OnboardingAnswer.TrainingStyle(true, false))
        val plan = requireNotNull(gym.preview(SessionVariant.SHORT))
        // Four comparable completed sessions. In the last one all three exercises regress.
        db.withTransaction {
            for (days in 4 downTo 1) {
                val time = clock.instant().minus(Duration.ofDays(days.toLong())).toString()
                val id = db.gym().insert(Workout(startedAt = time, endedAt = time, type = plan.type,
                    variant = plan.variant, status = SessionStatus.COMPLETED, plan = plan.pack(),
                    plannedWorkSets = plan.slots.sumOf { it.plannedSets }))
                for (slot in plan.slots) repeat(slot.plannedSets) { index ->
                    val point = SetPosition(id, slot.order, false, index, null)
                    db.gym().insert(SetLog(sessionId = id, token = point.pack(), exerciseId = slot.exercise.id,
                        equipmentId = slot.equipmentId, loadType = slot.exercise.loadType, loadGrams = 40000,
                        reps = listOf(if (days == 1) 8 else 10).pack(), rating = SetRating.HARD,
                        estimatedRir = 1, status = SetStatus.DONE, loggedAt = time))
                }
            }
        }
        val preview = requireNotNull(gym.preview(SessionVariant.FULL))
        assertNull(preview.deload)
        val offer = requireNotNull(preview.deloadOffer)
        assertEquals(DeloadCause.HARD_SETS_AND_REGRESSIONS, offer.cause)
        assertFalse(gym.answerDeload(offer.copy(afterSessionId = -1), true))
        val before = export()
        val withoutAnswer = bytes
        assertTrue(gym.answerDeload(offer, false))
        assertNull(gym.preview(SessionVariant.FULL)!!.deloadOffer)
        assertNull(gym.preview(SessionVariant.FULL)!!.deload)
        assertFalse(gym.answerDeload(offer, true))

        bytes = withoutAnswer
        assertEquals(InspectResult.Valid(before), backup.inspect(uri.toString(), password))
        assertEquals(RestoreResult.Restored(before), backup.restore(uri.toString(), password))
        assertTrue(gym.answerDeload(offer, true))
        val info = export()
        db.close()
        context.deleteDatabase(name)
        open()
        assertEquals(InspectResult.Valid(info), backup.inspect(uri.toString(), password))
        assertEquals(RestoreResult.Restored(info), backup.restore(uri.toString(), password))
        val lighter = gym.preview(SessionVariant.FULL)!!
        assertEquals(offer.cause, lighter.deload)
        assertNull(lighter.deloadOffer)
        assertTrue(lighter.slots.all { it.plannedSets == 2 })
        assertTrue(gym.start(SessionVariant.FULL, emptyMap(), confirmedSameDay = true) is StartResult.Started)
        assertEquals(lighter, active().preview)
    }

    @Test fun wrongPasswordTruncationAndChangedBytesPreserveEveryRow() = runBlocking {
        start()
        export()
        gym.finish()
        val before = contents()
        val original = bytes
        suspend fun reject(cause: BackupFailure, pass: CharArray) {
            assertEquals(InspectResult.Failed(cause), backup.inspect(uri.toString(), pass))
            assertEquals(RestoreResult.Failed(cause), backup.restore(uri.toString(), pass))
            assertEquals(before, contents())
        }
        reject(BackupFailure.WRONG_PASSWORD, "different".toCharArray())
        bytes = original.copyOf(original.size - 10)
        reject(BackupFailure.CORRUPT, password)
        bytes = original.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        reject(BackupFailure.CORRUPT, password)
        bytes = original.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }
        reject(BackupFailure.CORRUPT, password)
    }

    @Test fun shippedVersionOneOpensAndRestores() = shippedFixture("v01", 3, 1, versionTwoTables)
    @Test fun shippedVersionTwoOpensAndRestores() = shippedFixture("v02", 5, 2, versionFiveTables)

    private fun shippedFixture(tag: String, schema: Int, appVersion: Int, tables: List<String>) = runBlocking {
        db.close()
        val file = context.getDatabasePath(name)
        context.deleteDatabase(name)
        javaClass.getResourceAsStream("/fixtures/shipped-$tag.db")!!.use { input ->
            file.outputStream().use(input::copyTo)
        }
        val original = android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null,
            android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { old ->
            assertEquals(schema, old.version)
            tables.associateWith { table ->
                old.rawQuery("SELECT * FROM `$table` ORDER BY rowid", null).use { rows ->
                    buildList { while (rows.moveToNext()) add(rows.columnNames.indices.map { i ->
                        if (rows.getType(i) == android.database.Cursor.FIELD_TYPE_BLOB) sha256().digest(rows.getBlob(i)).hex()
                        else rows.getString(i)
                    }) }
                }
            }
        }
        suspend fun verify() {
            assertEquals(original + (backupTables - original.keys).associateWith { emptyList<List<String>>() }, contents())
            val completed = gym.sessions.first().single()
            assertEquals(SessionStatus.COMPLETED, completed.status)
            assertTrue(completed.doneWorkSets > 0)
            assertEquals(BodyArea.WRIST, completed.painEvents.single().area)
            assertEquals(setOf(BioTag.OVERHEAD), gym.screening.first().limits.single().tags)
            assertEquals(7_500, active().records.single().loadGrams)
            assertTrue(gym.timer.state.first() is TimerState.Running)
        }
        open()
        verify()
        db.close()
        context.deleteDatabase(name)
        open()
        bytes = javaClass.getResourceAsStream("/fixtures/shipped-$tag.bsbak")!!.use { it.readBytes() }
        val info = (backup.inspect(uri.toString(), password) as InspectResult.Valid).info
        assertEquals(schema, info.schemaVersion)
        assertEquals(appVersion, info.appVersionCode)
        assertEquals(RestoreResult.Restored(info), backup.restore(uri.toString(), password))
        db.close()
        open()
        verify()
    }

    private fun fixture(version: Int) = javaClass.getResourceAsStream("/fixtures/v$version.bsbak")!!.use { it.readBytes() }

    @Test fun independentlyEncodedFixturesFromEverySchemaRestoreAfterPreviewOnly() = runBlocking {
        for (version in 1..GYM_VERSION) {
            bytes = fixture(version)
            assertEquals(RestoreResult.Failed(BackupFailure.PREVIEW_REQUIRED), backup.restore(uri.toString(), password))
            val result = backup.inspect(uri.toString(), password)
            assertTrue(result.toString(), result is InspectResult.Valid)
            val info = (result as InspectResult.Valid).info
            assertEquals(version, info.schemaVersion)
            assertEquals(RestoreResult.Restored(info), backup.restore(uri.toString(), password))
            assertEquals(HealthAnswer.UNKNOWN, gym.screening.first().answers.currentPain)
            assertEquals(22_500, gym.loadStep("fixture", 20_000, true))
        }
    }

    @Test fun schemaFourBackupWithCameraMetadataRestoresSanitizedPhotoAndThumbnail() = runBlocking {
        bytes = javaClass.getResourceAsStream("/fixtures/v4-photo.bsbak")!!.use { it.readBytes() }
        val info = (backup.inspect(uri.toString(), password) as InspectResult.Valid).info
        assertEquals(4, info.schemaVersion)
        assertTrue(info.photosIncluded)
        assertEquals(RestoreResult.Restored(info), backup.restore(uri.toString(), password))
        val photos = gym.container(backup).photos
        assertTrue(PhotoCodec.isStoredJpeg(photos.full(2), PhotoCodec.maxEdge))
        assertTrue(PhotoCodec.isStoredJpeg(photos.thumbnail(2), PhotoCodec.thumbEdge))
    }

    private fun rewriteArchive(change: (String, ByteArray) -> ByteArray) {
        val input = File.createTempFile("input", ".zip", context.cacheDir)
        val output = File.createTempFile("output", ".zip", context.cacheDir)
        try {
            BackupCrypto.decrypt(bytes.inputStream(), input, password)
            ZipFile(input).use { src ->
                ZipOutputStream(output.outputStream()).use { dst ->
                    for (entry in src.entries()) {
                        dst.putNextEntry(ZipEntry(entry.name))
                        dst.write(change(entry.name, src.getInputStream(entry).use { it.readBytes() }))
                        dst.closeEntry()
                    }
                }
            }
            val encrypted = ByteArrayOutputStream()
            BackupCrypto.encrypt(output, encrypted, password)
            bytes = encrypted.toByteArray()
        } finally { input.delete(); output.delete() }
    }

    @Test fun newerSchemaDamagedManifestAndDifferentValidDocumentCannotReplaceData() = runBlocking {
        start()
        val before = contents()
        bytes = fixture(1)
        assertTrue(backup.inspect(uri.toString(), password) is InspectResult.Valid)
        bytes = fixture(2)
        assertEquals(RestoreResult.Failed(BackupFailure.PREVIEW_REQUIRED), backup.restore(uri.toString(), password))
        rewriteArchive { name, data ->
            if (name == "manifest.json") data.decodeToString().replace("\"schemaVersion\": 2", "\"schemaVersion\": 999").toByteArray()
            else data
        }
        assertEquals(RestoreResult.Failed(BackupFailure.NEWER_SCHEMA), backup.restore(uri.toString(), password))
        bytes = fixture(1)
        rewriteArchive { name, data ->
            if (name == "data/AnswerRow.json") data.decodeToString().replace("currentPain", "replacement").toByteArray() else data
        }
        assertEquals(RestoreResult.Failed(BackupFailure.CORRUPT), backup.restore(uri.toString(), password))
        assertEquals(before, contents())
    }

    @Test fun validEncryptionAndMatchingManifestCannotHideInvalidNestedData() = runBlocking {
        start()
        val before = contents()
        bytes = fixture(1)
        val entryName = "data/EquipmentRow.json"
        // Change the equipment payload while keeping its row, SQL types and manifest hash consistent.
        val row = """[["id","item"],["fixture","{}"]]""".toByteArray()
        rewriteArchive { name, data ->
            when (name) {
                entryName -> row
                "manifest.json" -> org.json.JSONObject(data.decodeToString()).apply {
                    getJSONObject("sha256").put(entryName, sha256().digest(row).hex())
                }.toString().toByteArray()
                else -> data
            }
        }
        assertEquals(InspectResult.Failed(BackupFailure.CORRUPT), backup.inspect(uri.toString(), password))
        assertEquals(RestoreResult.Failed(BackupFailure.CORRUPT), backup.restore(uri.toString(), password))
        assertEquals(before, contents())
    }

    @Test fun noSpaceDuringReplacementRollsBackAndTheSamePreviewCanBeRetried() = runBlocking {
        start()
        repeat(12) { photo() }
        val info = export(true)
        db.close()
        context.deleteDatabase(name)
        open()
        gym.save(OnboardingAnswer.TrainingStyle(false, false))
        val before = contents()
        assertEquals(InspectResult.Valid(info), backup.inspect(uri.toString(), password))
        val sql = db.openHelper.writableDatabase
        val pages = sql.query("PRAGMA page_count").use { it.moveToFirst(); it.getLong(0) }
        db.withTransaction {
            sql.query("PRAGMA max_page_count=$pages").use { it.moveToFirst(); assertEquals(pages, it.getLong(0)) }
        }
        assertEquals(RestoreResult.Failed(BackupFailure.NO_SPACE), backup.restore(uri.toString(), password))
        assertEquals(before, contents())
        db.withTransaction { sql.query("PRAGMA max_page_count=1073741823").use { it.moveToFirst() } }
        assertEquals(RestoreResult.Restored(info), backup.restore(uri.toString(), password))
    }

    @Test fun noSpaceOnExportDeletesPartialDocumentAndKeepsReminder() = runBlocking {
        start()
        repeat(7) {
            gym.finish()
            gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true)
        }
        assertTrue(backup.reminderDue.first())
        var deleted = false
        val failing = gym.backup(context, 1, object : BackupFiles {
            override fun read(name: String): InputStream = error("unexpected read")
            override fun write(name: String) = object : OutputStream() {
                override fun write(b: Int) { throw IOException("ENOSPC") }
            }
            override fun delete(name: String) { deleted = true }
        })
        assertEquals(BackupResult.Failed(BackupFailure.NO_SPACE), failing.export(uri.toString(), password, true))
        assertTrue(deleted)
        assertTrue(backup.reminderDue.first())
        photo()
        val info = export(false)
        assertFalse(info.photosIncluded)
        assertEquals(0, info.photoCount)
        assertFalse(backup.reminderDue.first())
        assertEquals(InspectResult.Valid(info), backup.inspect(uri.toString(), password))
        assertEquals(RestoreResult.Restored(info), backup.restore(uri.toString(), password))
        assertTrue(contents().getValue("PhotoPart").isEmpty())
    }
}
