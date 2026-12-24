@file:OptIn(ExperimentalJsExport::class)

import android.content.Context
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.*
import tech.levian.body.data.*
import tech.levian.body.model.*

// Exercise the Android planner in Chrome without shipping a legacy start
// command in the app. The regular browser store owns all reads and writes
// other than opening a pre-upgrade session and querying the split preview.
@JsExport
fun splitStore(sql: dynamic, raw: dynamic, device: Int, zone: String?, now: dynamic): dynamic {
    val core = browserStore(sql, raw, device, zone, now)
    val dispatch = core.dispatch
    val db = GymDatabase(raw)
    val clock = Clock.fixed(Instant.parse(now()), ZoneOffset.UTC)
    val gym = GymRepositories(db, training, clock)
    db.deviceNumber = device
    db.millis = { clock.instant().toEpochMilli() }
    val scope = CoroutineScope(Dispatchers.Default)
    core.dispatch = { command: dynamic ->
        when (command.type as String) {
            "splitStart" -> scope.promise {
                db.lastId = (core.lastId() as Double).toLong()
                gym.save(OnboardingAnswer.Gym(defaultGear(Context(), training), DumbbellEntryMode.BOTH_HANDS))
                // Android still stores a weekly schedule. The web app no longer asks for one.
                gym.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY,
                    DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY), LocalTime.of(18, 0), true))
                val result = gym.start(SessionVariant.FULL, emptyMap(), false)
                core.resetId(db.lastId.toDouble())
                JSON.parse<dynamic>(result.pack())
            }
            "splitPreview" -> scope.promise {
                val plan = gym.preview(SessionVariant.FULL)
                json("type" to "Split", "serialized" to plan.pack())
            }
            else -> dispatch(command)
        }
    }
    return core
}
