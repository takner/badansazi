package tech.levian.body.data

import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import tech.levian.body.contract.StorageAction
import tech.levian.body.contract.RestTimer
import tech.levian.body.model.TimerState

internal class StoredTimer(private val store: GymStore) : RestTimer {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override val state = with(store) { dao.watchCursor().recoverReads() }.map { Triple(it?.timerKind, it?.endsAt, it?.timerStartedAt) }.distinctUntilChanged()
        .transformLatest { (kind, end, start) ->
            if (kind == null || end == null || start == null) {
                emit(TimerState.Idle)
            } else {
                val deadline = Instant.parse(end)
                if (deadline > store.clock.instant()) {
                    emit(TimerState.Running(kind, deadline, Instant.parse(start)))
                    while (deadline > store.clock.instant()) {
                        delay(Duration.between(store.clock.instant(), deadline).toMillis().coerceIn(1, 1000))
                    }
                }
                emit(TimerState.Finished(kind))
            }
        }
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
