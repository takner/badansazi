package tech.levian.body.contract

import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import tech.levian.body.model.ActiveSession
import tech.levian.body.model.TimerState

/** Recheck wall time after sleep or a clock change. A new cursor cancels the old deadline. */
fun TimerState.untilExpiry(clock: Clock): Flow<TimerState> = flow {
    val timer = this@untilExpiry
    if (timer !is TimerState.Running) {
        emit(timer)
        return@flow
    }
    if (timer.endsAt > clock.instant()) {
        emit(timer)
        while (timer.endsAt > clock.instant()) {
            delay(Duration.between(clock.instant(), timer.endsAt).toMillis().coerceIn(1, 1000))
        }
    }
    emit(TimerState.Finished(timer.kind))
}

@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<ActiveSession?>.withRestExpiry(clock: Clock): Flow<ActiveSession?> = flatMapLatest { session ->
    if (session == null) flowOf(null)
    else session.timer.untilExpiry(clock).map { timer ->
        session.copy(timer = timer, undoPosition = session.undoPosition.takeIf { timer is TimerState.Running })
    }
}
