package tech.levian.body.testing

import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import tech.levian.body.contract.*
import tech.levian.body.model.*

internal fun TimerState.runningAt(now: Instant) = this is TimerState.Running && endsAt.isAfter(now)

internal class FakeTimer(private val store: FakeStore) : RestTimer {
    @OptIn(ExperimentalCoroutinesApi::class)
    override val state = store.read { it.timer }.transformLatest { timer ->
        if (timer is TimerState.Running) {
            val remaining = Duration.between(store.clock.instant(), timer.endsAt)
            if (!remaining.isNegative && !remaining.isZero) {
                emit(timer)
                delay(remaining.toMillis().coerceAtLeast(1))
            }
            emit(TimerState.Finished(timer.kind))
        } else emit(timer)
    }
    override suspend fun adjust(seconds: Int) = store.transaction {
        val timer = it.timer
        val now = store.clock.instant()
        if (timer is TimerState.Running && timer.runningAt(now)) {
            val end = timer.endsAt.plusSeconds(seconds.toLong())
            store.state.value = if (end.isAfter(now)) it.copy(timer = timer.copy(endsAt = end))
                else it.copy(timer = TimerState.Finished(timer.kind), undo = null, session = it.session?.copy(undoPosition = null))
        }
    }
    override suspend fun skip() = store.transaction {
        store.state.value = it.copy(timer = TimerState.Idle, undo = null, session = it.session?.copy(undoPosition = null))
    }
}

internal class FakeHistory(store: FakeStore) : HistoryRepository {
    private val snapshots = store.state
    override val sessions = store.read { it.history }
    override fun exercise(id: String) = snapshots.map { state ->
        (state.session?.records.orEmpty() + state.history.flatMap { it.records })
            .filter { it.exerciseId == id && it.status == SetStatus.DONE }.sortedByDescending { it.loggedAt }
    }.distinctUntilChanged()
}

/** Synthetic snapshots keyed by the picker's target. No files, keys or photos leave memory. */
internal class FakeBackup(private val store: FakeStore) : BackupService {
    private data class Entry(val snapshot: Snapshot, val info: BackupInfo, val verifier: ByteArray)
    private val files = mutableMapOf<String, Entry>()
    private var inspected: Entry? = null
    private val baseline = MutableStateFlow(0)
    override val reminderDue = combine(store.read { it.history.size }, baseline) { sessions, saved ->
        sessions - saved >= 7
    }.distinctUntilChanged()
    private fun verifier(password: CharArray): ByteArray {
        val hash = MessageDigest.getInstance("SHA-256")
        for (c in password) {
            hash.update((c.code shr 8).toByte())
            hash.update(c.code.toByte())
        }
        return hash.digest()
    }

    override suspend fun export(target: String, password: CharArray, includePhotos: Boolean): BackupResult = store.transaction {
        if (target.isBlank()) return@transaction BackupResult.Failed(BackupFailure.FILE_UNAVAILABLE)
        if (password.isEmpty()) return@transaction BackupResult.Failed(BackupFailure.EMPTY_PASSWORD)
        val info = BackupInfo(store.clock.instant(), it.history.size + (if (it.session == null) 0 else 1),
            it.history.sumOf { session -> session.records.size } + it.session?.records.orEmpty().size, 0, 1, 1)
        files[target] = Entry(it, info, verifier(password))
        baseline.value = it.history.size
        BackupResult.Exported(info)
    }
    private fun inspectEntry(source: String, password: CharArray): InspectResult {
        val file = files[source] ?: return InspectResult.Failed(BackupFailure.FILE_UNAVAILABLE)
        return if (MessageDigest.isEqual(file.verifier, verifier(password))) InspectResult.Valid(file.info)
        else InspectResult.Failed(BackupFailure.WRONG_PASSWORD)
    }
    override suspend fun inspect(source: String, password: CharArray) = store.transaction {
        inspectEntry(source, password).also { result -> inspected = files[source].takeIf { result is InspectResult.Valid } }
    }
    override suspend fun restore(source: String, password: CharArray) = store.transaction {
        when (val result = inspectEntry(source, password)) {
            is InspectResult.Failed -> RestoreResult.Failed(result.cause)
            is InspectResult.Valid -> {
                val file = files.getValue(source)
                if (file !== inspected) return@transaction RestoreResult.Failed(BackupFailure.PREVIEW_REQUIRED)
                inspected = null
                baseline.value = file.snapshot.history.size
                store.state.value = file.snapshot
                RestoreResult.Restored(result.info)
            }
        }
    }
}

internal object FakeUpdates : UpdateService {
    override suspend fun check() = UpdateCheck.Offline
    override suspend fun download(info: UpdateInfo) = DownloadResult.Failed(UpdateFailure.NETWORK)
}
