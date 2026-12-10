package tech.levian.body.platform

import java.time.*
import org.junit.Assert.assertTrue
import tech.levian.body.contract.AppContainer
import tech.levian.body.model.*

internal suspend fun startTestWorkout(app: AppContainer) {
    app.onboarding.save(OnboardingAnswer.Disclaimer(Instant.EPOCH))
    app.onboarding.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 30, Experience.BEGINNER, 45))
    app.health.update(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
        RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO))
    val gear = listOf("rack", "bench", "barbell").map { Equipment(it, it, it, true, 2500, 0, 40000) }
    app.onboarding.save(OnboardingAnswer.Gym(gear, DumbbellEntryMode.PER_HAND))
    app.onboarding.save(OnboardingAnswer.TrainingStyle(true, true))
    app.onboarding.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.MONDAY), LocalTime.NOON, true))
    assertTrue(app.session.start(SessionVariant.FULL, emptyMap()) is StartResult.Started)
}
