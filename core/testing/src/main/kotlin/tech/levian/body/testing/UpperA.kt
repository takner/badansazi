package tech.levian.body.testing

import tech.levian.body.contract.CatalogRepository
import tech.levian.body.model.*
import tech.levian.body.model.BioTag.*
import tech.levian.body.model.BodyPosition.*
import tech.levian.body.model.LoadType.*
import tech.levian.body.model.Muscle.*

/** Only the first session and its substitutes. A2 owns the reviewed production catalog. */
internal object UpperA : CatalogRepository {
    val pattern = listOf(2, 2, 2)
    val warmupReps = listOf(8, 5, 3)
    val warmupPercent = listOf(40, 60, 80)
    const val intraRest = 20
    const val interRest = 150
    const val warmupRest = 60
    val rir = mapOf(SetRating.EASY to 4, SetRating.OK to 2, SetRating.HARD to 1)

    private fun lift(
        id: String, fa: String, muscle: Muscle, position: BodyPosition, load: LoadType, gear: String,
        reps: IntRange, tags: Set<BioTag> = emptySet(), sub: String? = null,
        cluster: Boolean = false, bench: Boolean = false, hands: Int = 1,
        autoLoad: Boolean = true, cues: List<String>,
    ) = Exercise(
        id, fa, id.replace('_', ' '), muscle, position, load, gear, reps.first, reps.last,
        cluster, autoLoad, hands, tags, listOfNotNull(sub), cues,
        YoutubeLink.Search("https://www.youtube.com/results?search_query=" + id.replace('_', '+')),
        if (bench) setOf(gear, "bench") else setOf(gear),
    )

    private val press = listOf("پشت را به تکیه‌گاه بچسبان.", "وزنه را با کنترل پایین بیاور.")
    private val row = listOf("تنه را ثابت نگه دار.", "آرنج را با کنترل به عقب ببر.")
    private val curl = listOf("آرنج را نزدیک بدن نگه دار.", "حرکت را آرام برگردان.")
    private val knees = listOf("تنه را تاب نده.", "زانوها را با کنترل پایین بیاور.")
    val originals = listOf(
        lift("barbell_bench_press", "پرس سینه هالتر", CHEST, LYING_ON_BENCH, TOTAL, "barbell",
            6..10, setOf(HIGH_BRACING), "dumbbell_bench_press", cluster = true, bench = true, cues = press),
        lift("chest_supported_row", "روئینگ دمبل با تکیهٔ سینه", BACK, SUPPORTED, PER_HAND, "dumbbell",
            8..12, sub = "one_arm_dumbbell_row", bench = true, hands = 2, cues = row),
        lift("seated_dumbbell_shoulder_press", "پرس سرشانه دمبل نشسته", SHOULDERS, SEATED, PER_HAND, "dumbbell",
            8..12, setOf(OVERHEAD, AXIAL), "machine_shoulder_press", bench = true, hands = 2, cues = press),
        lift("lat_pulldown", "لت سیم‌کش از جلو", BACK, SEATED, MACHINE_STACK, "cable",
            8..12, setOf(OVERHEAD), "pull_up", cluster = true, cues = row),
        lift("cable_triceps_pushdown", "پشت‌بازو سیم‌کش", TRICEPS, STANDING, MACHINE_STACK, "cable",
            10..15, sub = "overhead_cable_triceps_extension", cues = curl),
        lift("dumbbell_curl", "جلوبازو دمبل ایستاده", BICEPS, STANDING, PER_HAND, "dumbbell",
            10..15, sub = "cable_curl", hands = 2, cues = curl),
        lift("hanging_knee_raise", "بالاآوردن زانو آویزان", CORE, HANGING, BODYWEIGHT, "pullup_bar",
            8..15, setOf(GRIP, OVERHEAD, SPINAL_FLEXION), "captains_chair_knee_raise", autoLoad = false, cues = knees),
    )
    val catalog = originals + listOf(
        lift("dumbbell_bench_press", "پرس سینه دمبل", CHEST, LYING_ON_BENCH, PER_HAND, "dumbbell",
            8..12, cluster = true, bench = true, hands = 2, cues = press),
        lift("one_arm_dumbbell_row", "روئینگ تک‌دمبل", BACK, SUPPORTED, PER_HAND, "dumbbell", 8..12, bench = true, cues = row),
        lift("machine_shoulder_press", "پرس سرشانه دستگاه", SHOULDERS, SEATED, MACHINE_STACK, "shoulder_machine",
            8..12, setOf(OVERHEAD), cues = press),
        lift("pull_up", "بارفیکس", BACK, HANGING, BODYWEIGHT, "pullup_bar", 6..10, setOf(GRIP, OVERHEAD), cluster = true, cues = row),
        lift("overhead_cable_triceps_extension", "پشت‌بازو سیم‌کش بالای سر", TRICEPS, STANDING, MACHINE_STACK,
            "cable", 10..15, setOf(OVERHEAD), cues = curl),
        lift("cable_curl", "جلوبازو سیم‌کش", BICEPS, STANDING, MACHINE_STACK, "cable", 10..15, cues = curl),
        lift("captains_chair_knee_raise", "بالاآوردن زانو روی دستگاه", CORE, SUPPORTED, BODYWEIGHT,
            "captains_chair", 8..15, setOf(SPINAL_FLEXION), autoLoad = false, cues = knees),
        lift("dumbbell_lateral_raise", "نشر جانب دمبل", SHOULDERS, STANDING, PER_HAND, "dumbbell", 10..15,
            hands = 2, cues = listOf("تنه را تاب نده.", "دمبل‌ها را با کنترل پایین بیاور.")),
        lift("seated_cable_row", "روئینگ سیم‌کش نشسته", BACK, SEATED, MACHINE_STACK, "cable", 8..12, cues = row),
        lift("pallof_press", "پالوف پرس ایستاده", CORE, STANDING, MACHINE_STACK, "cable", 8..15,
            cues = listOf("تنه را ثابت نگه دار.", "دست‌ها را با کنترل برگردان.")),
    )
    private val lowerKeyLifts = listOf(
        lift("barbell_back_squat", "اسکوات هالتر", QUADS, STANDING, TOTAL, "barbell", 6..10,
            setOf(AXIAL, DEEP_KNEE, HIGH_BRACING), cluster = true,
            cues = listOf("میله را روی بخش بالایی پشت قرار بده.", "زانوها را هم‌جهت با پنجه‌ها خم کن."))
            .copy(requiredEquipmentTypes = setOf("barbell", "rack")),
        lift("barbell_deadlift", "ددلیفت هالتر", GLUTES, STANDING, TOTAL, "barbell", 6..10,
            setOf(HIP_HINGE, AXIAL, GRIP, HIGH_BRACING), cluster = true,
            cues = listOf("میله را نزدیک ساق‌ها قرار بده.", "لگن و شانه‌ها را با هم بالا بیاور.")),
    )
    override fun exercise(id: String) = catalog.find { it.id == id } ?: lowerKeyLifts.find { it.id == id }
    override fun media(id: String) = ExerciseMedia.Placeholder

    fun slot(order: Int, exercise: Exercise, equipmentId: String, variant: SessionVariant, clusters: Boolean): PlannedSlot {
        val short = variant == SessionVariant.SHORT
        val clustered = order == 0 && clusters && exercise.clusterEligible
        val sets = when {
            clustered && !short -> 4
            short && order > 0 -> 2
            else -> 3
        }
        val reason = when {
            exercise != originals[order] -> Reason(ReasonCode.SUBSTITUTED, listOf(ReasonArg.ExerciseId(originals[order].id)))
            short -> Reason(ReasonCode.SHORT_SESSION)
            else -> Reason(ReasonCode.PLANNED)
        }
        return PlannedSlot(order, exercise, equipmentId, sets, pattern.takeIf { clustered },
            when { clustered -> interRest; order < 4 -> 90; else -> 60 },
            intraRest.takeIf { clustered }, reason)
    }
}
