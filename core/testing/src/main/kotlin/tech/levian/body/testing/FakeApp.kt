package tech.levian.body.testing

import java.time.Clock
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.combine
import tech.levian.body.contract.PlanRepository
import tech.levian.body.contract.AppContainer
import tech.levian.body.model.*

/** Each selection gets an independent store. Production wiring belongs to app/di. */
fun fakeApp(scenario: FakeScenario = FakeScenario.UPPER_A, clock: Clock = Clock.systemDefaultZone()): AppContainer {
    val store = FakeStore(clock, scenario)
    val session = FakeSession(store)
    val timer = FakeTimer(store)
    if (scenario == FakeScenario.INTERRUPTED_SESSION || scenario == FakeScenario.SAVE_FAILURE) {
        // All fake actions commit synchronously. Seed the same transitions the UI will observe.
        runBlocking {
            session.start(SessionVariant.FULL, emptyMap())
            if (scenario == FakeScenario.INTERRUPTED_SESSION) {
                repeat(UpperA.warmupReps.size) {
                    val active = requireNotNull(store.state.value.session)
                    val target = requireNotNull(active.target)
                    session.logWarmup(requireNotNull(active.position), requireNotNull(target.loadGrams), target.reps)
                    timer.skip()
                }
                val active = requireNotNull(store.state.value.session)
                session.logSet(requireNotNull(active.position), requireNotNull(active.target?.loadGrams),
                    active.target?.reps ?: 8, SetRating.OK)
            }
        }
    }
    val goals = FakeGoals(store, scenario)
    val plan = FakePlan(store)
    val week = FakeWeek(store.clock, scenario, plan)
    val home = object : PlanRepository by plan {
        override val next = combine(plan.next, week.week) { preview, status ->
            if (WeekReason.MISSED in status.reasons) preview
            else preview?.copy(missedTrainingDate = null, missedWeek = null)
        }
    }
    return AppContainer(FakeOnboarding(store), FakeHealth(store), FakeEquipment(store), home,
        session, timer, FakeHistory(store), UpperA, FakeBackup(store), FakeUpdates,
        goals, FakePhotos(clock, scenario, store.read {
            it.screening.answers.conditions[HealthTag.EATING_DISORDER] == HealthAnswer.NO
        }), FakeFocus(scenario), food = FakeFood(store, scenario), streak = week, reminders = week)
}
