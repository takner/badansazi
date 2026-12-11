package tech.levian.body.data

import java.time.Instant
import tech.levian.body.contract.untilExpiry
import kotlinx.coroutines.flow.*
import tech.levian.body.contract.StorageAction
import tech.levian.body.contract.RestTimer
import tech.levian.body.model.TimerState

internal fun ActiveCursor?.timer(): TimerState {
    val kind = this?.timerKind ?: return TimerState.Idle
    return TimerState.Running(kind, Instant.parse(endsAt), Instant.parse(timerStartedAt))
}

internal class StoredTimer(private val store: GymStore) : RestTimer {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override val state = with(store) { dao.watchCursor().recoverReads() }
        .map { it.timer() }.distinctUntilChanged().flatMapLatest { it.untilExpiry(store.clock) }

    override suspend fun adjust(seconds: Int) = store.guardedTransaction(StorageAction.TIMER, Unit) {
        val cursor = store.dao.cursor() ?: return@guardedTransaction
        val now = store.clock.instant()
        if (cursor.running(now)) {
            val end = maxOf(now, Instant.parse(cursor.endsAt).plusSeconds(seconds.toLong()))
            store.dao.update(cursor.withoutUndo().copy(endsAt = end.toString()))
        }
    }
    override suspend fun skip() = store.guardedTransaction(StorageAction.TIMER, Unit) {
        val cursor = store.dao.cursor() ?: return@guardedTransaction
        store.dao.update(cursor.withoutUndo().copy(endsAt = null, timerKind = null, timerStartedAt = null))
    }
}
