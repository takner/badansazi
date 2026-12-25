package tech.levian.body.engine

import java.time.Instant
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class LoadReferenceTest {
    private val now = Instant.parse("2026-05-16T18:00:00Z")
    private val web = StartProfile(null, null, null, HealthScreening(HealthAnswers(
        HealthTag.entries.associateWith { HealthAnswer.NO }, RedFlag.entries.associateWith { HealthAnswer.NO },
        HealthAnswer.NO, HealthAnswer.NO)))
    private val cycle = DeloadCause.TRAINING_WEEKS

    private data class Station(val name: String, val type: LoadType, val recent: Int, val earlier: Int = 35000,
        val negativeGrid: Boolean = false)

    // Independent oracle for these uniform grids. PRD 9.3, 9.4, 9.6 and the
    // signed BW examples Q/R. MUSCLES treats the assistance stack in reverse.
    private fun highest(s: Station, step: Int, days: Int, pain: Boolean, phase: String,
        entry: Int?, hard: Boolean, retained: Int?, unknown: Boolean): Int? {
        val floor = if (s.negativeGrid) -(120000 / step) * step else 0
        val bw = s.type == LoadType.BODYWEIGHT
        val machine = s.name == "assisted_pullup_machine"
        val limits = mutableListOf<Int>()
        fun drop(from: Int, percent: Int) {
            if (!bw) limits += from * (100 - percent) / 100
            else if (from >= floor) {
                val below = floor + (from - floor + step - 1) / step * step
                limits += maxOf(floor, below - step * (percent / 5))
            }
        }
        if (pain && !unknown) drop(s.recent, 10)
        if (phase != "none") {
            if (phase == "cycle" && !machine) {
                drop(s.earlier, 10)
                if (!unknown && s.recent >= floor) limits += s.recent
            } else if (!unknown) drop(s.recent, 10)
        }
        val prior = if (phase == "cycle" && !machine) minOf(s.earlier, s.recent) else s.recent
        if (days >= 14 && !unknown) drop(prior, when (days) { 14 -> 10; 28 -> 20; else -> 30 })
        if (entry != null && machine && hard) drop(entry, 5)
        if (entry == null && (unknown || s.recent < floor)) return null
        val raw = (limits + listOfNotNull(entry, retained)).min()
        if (raw < floor) return null
        val grid = floor + (raw - floor) / step * step
        return grid.takeUnless { it == 0 && s.type == LoadType.MACHINE_STACK }
    }

    @Test fun webLoadAndRampProduct() {
        val stations = listOf(
            Station("stack", LoadType.MACHINE_STACK, 5000),
            Station("plates", LoadType.PLATES_ADDED, 25000, 20000),
            Station("dumbbell", LoadType.PER_HAND, 12500),
            Station("weighted", LoadType.BODYWEIGHT, 15000),
            Station("unassisted", LoadType.BODYWEIGHT, 0),
            Station("band", LoadType.BODYWEIGHT, -5000),
            Station("signed", LoadType.BODYWEIGHT, -5000, negativeGrid = true),
            Station("assisted_pullup_machine", LoadType.BODYWEIGHT, -15000, -10000, true))
        var count = 0
        var ordinary = 0
        var digest = 1
        val lighter = mutableMapOf<String, Int>()
        for (s in stations) for (step in listOf(100, 3700, 4000, 5000, 10000)) {
            val machine = s.name == "assisted_pullup_machine"
            val gear = Equipment("gear", s.name, "", true, step,
                if (s.negativeGrid) -(120000 / step) * step else 0, if (machine) 0 else 120000)
            val lift = Exercise("lift", "", "", Muscle.BACK, BodyPosition.SEATED, s.type, s.name,
                8, 12, false, true, 1, emptySet(), emptyList(), emptyList(), YoutubeLink.Search(""))
            val slot = PlannedSlot(0, lift, gear.id, 2, null, 90, null, Reason(ReasonCode.PLANNED))
            fun record(id: Long, i: Int, grams: Int, at: Instant) = SetRecord(10 * id + i,
                SetPosition(id, 0, false, i, null), lift.id, gear.id, s.type, grams, listOf(12),
                SetRating.OK, 2, SetStatus.DONE, at)
            for (shape in listOf("present", "missing", "partial", "unknown"))
            for (pain in listOf("none", "returning", "repeat"))
            for (phase in listOf("none", "accepted", "cycle"))
            for (days in listOf(0, 14, 28, 60)) {
                val normal = days == 0 && pain == "none" && phase == "none"
                // Additional defensive case: a legacy record with no usable load.
                val unknown = shape == "unknown"
                if (unknown && normal) continue
                fun past(id: Long, grams: Int, indices: List<Int>): SessionSummary {
                    val at = now.minusSeconds((days + if (id == 1L) 4 else 0) * 86400L)
                    val sets = indices.map {
                        val set = record(id, it, grams, at)
                        if (unknown && id == 2L) set.copy(loadGrams = null) else set
                    }
                    val events = if (id == 2L && pain == "repeat") listOf(PainEvent(sets.first().position,
                        lift.id, BodyArea.SHOULDER, null, at)) else emptyList()
                    return SessionSummary(id, SessionType.UPPER_A, SessionVariant.FULL, SessionStatus.COMPLETED,
                        at, at, 2, sets, events, plannedSlots = listOf(slot),
                        deload = cycle.takeIf { phase == "cycle" && id == 2L })
                }
                val history = listOf(past(1, s.earlier, listOf(0, 1)), past(2, s.recent, when (shape) {
                    "missing" -> listOf(1); "partial" -> listOf(0); else -> listOf(0, 1)
                }))
                var plan = SessionPreview(SessionType.UPPER_A, SessionVariant.FULL, listOf(slot), emptyList(),
                    emptyList(), 45..60, deload = cycle.takeUnless { phase == "none" })
                fun reopen() {
                    val codec = SessionPreview.serializer()
                    plan = Json.decodeFromString(codec, Json.encodeToString(codec, plan))
                }
                var retained: Int? = null
                fun check(stage: String, entry: Int? = null, rating: SetRating = SetRating.OK) {
                    val records = entry?.let { listOf(record(3, 0, it, now).copy(rating = rating)) }.orEmpty()
                    val mode = if (s.type == LoadType.BODYWEIGHT) entry?.let(BodyweightMode::of) else null
                    val saved = plan.loadCeilings[lift.id]
                    val target = progressionTarget(plan.slots.single(), records.size, null, history, gear, now, true,
                        PainState(PainStatus.RETURNING).takeIf { pain == "returning" },
                        plan.deload, activeRecords = records, bodyweightMode = mode,
                        start = web, visitCeiling = saved)!!
                    val ramp = rampTargets(lift, target.loadGrams, gear)
                    count++
                    if (normal) {
                        ordinary++
                        val trace = listOf(target.loadGrams, target.reps, target.reason.code.name,
                            ramp.map { it.loadGrams to it.reps }).toString()
                        digest = 31 * digest + trace.hashCode()
                        assertNull(target.visitLimitGrams)
                        return
                    }
                    val max = highest(s, step, days, pain != "none", phase, entry, rating == SetRating.HARD, retained, unknown)
                    val label = "${s.name} $step $shape $pain $phase $days $stage"
                    for (load in listOf(target.loadGrams) + ramp.map { it.loadGrams }) {
                        if (load != null) assertTrue("$label $load exceeds $max", max != null && load <= max)
                    }
                    if (max != null && target.loadGrams != max) {
                        val key = "${s.name} $pain $phase $stage"
                        lighter[key] = (lighter[key] ?: 0) + 1
                    }
                    listOfNotNull(saved, target.visitLimitGrams, entry).minOrNull()?.let {
                        plan = plan.copy(loadCeilings = plan.loadCeilings + (lift.id to it))
                    }
                    retained = listOfNotNull(retained, entry).minOrNull()
                }
                check("first")
                val first = plan
                val manual = if (machine) 0 else 40000
                for (rating in listOf(SetRating.EASY, SetRating.OK, SetRating.HARD)) {
                    plan = first
                    retained = null
                    check(rating.name, manual, rating)
                }
                val beforeEdit = plan
                check("edit", if (machine) -35000 else 10000)
                // Undo branches from the original entry, since editing clears undo.
                plan = beforeEdit
                retained = manual
                check("undo")
                val other = slot.copy(exercise = lift.copy(id = "other"))
                plan = plan.copy(slots = listOf(other))
                reopen()
                assertNull(plan.loadCeilings[other.exercise.id])
                plan = plan.copy(slots = listOf(slot))
                check("swap back")
                reopen()
                check("reopen")
            }
        }
        assertEquals(45760, count)
        assertEquals(960, ordinary)
        // Captured from bfbc02e, including reps, reasons and every ramp step.
        assertEquals(466958214, digest)
        assertEquals(emptyMap<String, Int>(), lighter)
    }
}
