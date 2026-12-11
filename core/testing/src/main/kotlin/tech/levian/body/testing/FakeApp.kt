package tech.levian.body.testing

import java.time.Clock
import kotlinx.coroutines.runBlocking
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
                session.logClusterPart(requireNotNull(active.position), requireNotNull(active.target?.loadGrams), 2)
            }
        }
    }
    val goals = FakeGoals(store, scenario)
    val week = FakeWeek(store.clock, scenario)
    return AppContainer(FakeOnboarding(store), FakeHealth(store), FakeEquipment(store), FakePlan(store),
        session, timer, FakeHistory(store), UpperA, FakeBackup(store), FakeUpdates,
        goals, FakePhotos(clock, scenario, store.read {
            it.screening.answers.conditions[HealthTag.EATING_DISORDER] == HealthAnswer.NO
        }), FakeFocus(scenario), food = FakeFood(store, scenario), streak = week, reminders = week)
}
