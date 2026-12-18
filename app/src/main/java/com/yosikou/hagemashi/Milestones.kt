package com.yosikou.hagemashi

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import org.json.JSONObject

internal enum class GoalDirection { LOSE, GAIN }
// Celebration size in the user's unit. Pounds use round steps of about the same size.
internal enum class MilestoneStep(val kg: Double, val lb: Double) { HALF(0.5, 1.0), ONE(1.0, 2.0), TWO(2.0, 4.0), OFF(0.0, 0.0);
    fun sizeKg(unit: WeightUnit): Double = if (unit == WeightUnit.KG) kg else lb * POUND_KG
}
internal const val POUND_KG = 0.45359237
internal enum class Situation { NONE, GOAL_REACHED, HALFWAY, STEP, KEEP_STREAK, WELCOME_BACK, PLATEAU, MISSED;
    val celebration: Boolean get() = this in setOf(GOAL_REACHED, HALFWAY, STEP, KEEP_STREAK)
}

// What has already been said for the current goal. Everything here only suppresses repeats.
// Celebrated progress is kept in kilograms so that changing the step size or the unit never repeats or skips a mark.
internal data class EncouragementState(val key: String = "", val baseline: Double? = null, val celebratedKg: Double = 0.0,
    val halfway: Boolean = false, val reached: Boolean = false, val keepSince: LocalDate? = null, val keepCelebrated: Int = 0,
    val plateauOn: LocalDate? = null, val missedLevel: Int = 0, val welcomedOn: LocalDate? = null,
    val welcomePending: Boolean = false, val direction: GoalDirection? = null, val keepChecked: LocalDate? = null)

internal data class DailyWeight(val day: LocalDate, val kg: Double)
internal data class WeightSummary(val days: List<DailyWeight>, val average: Double?, val baseline: Double?, val direction: GoalDirection?,
    val keep: Boolean, val goal: Double?, val progress: Double?, val ratio: Double?, val eta: LocalDate?, val lastDay: LocalDate?)
internal data class SituationResult(val situation: Situation, val amountKg: Double? = null, val days: Int = 0,
    val summary: WeightSummary, val next: EncouragementState)

internal const val PLATEAU_DAYS = 14
internal const val PLATEAU_RANGE_KG = 0.5
internal const val PLATEAU_REPEAT_DAYS = 7L
internal const val MISSED_FIRST_DAYS = 3L
internal const val MISSED_SECOND_DAYS = 7L
internal const val KEEP_RANGE_KG = 1.0
internal const val KEEP_STREAK_DAYS = 30

// One value per local day: the latest measurement of that day.
internal fun dailyWeights(samples: List<HealthSample>, zone: ZoneId): List<DailyWeight> =
    samples.filter { it.value.isFinite() && it.value > 0 }.groupBy { it.measuredAt.atZone(zone).toLocalDate() }
        .map { (day, values) -> DailyWeight(day, values.maxBy { it.measuredAt }.value) }.sortedBy { it.day }

// A seven-day mean smooths single-night swings (water, constipation). Needs at least three days.
internal fun sevenDayAverage(days: List<DailyWeight>, on: LocalDate): Double? {
    val window = days.filter { !it.day.isAfter(on) && it.day.isAfter(on.minusDays(7)) }
    return if (window.size < 3) null else window.sumOf { it.kg } / window.size
}

// The direction is not part of the key: saving the direction that was already inferred must not restart the celebrations.
internal fun goalKey(cfg: AppSettings): String = listOf(cfg.goal.orEmpty(), if (cfg.maintaining) "KEEP" else "TARGET", cfg.goalCycle.toString()).joinToString("|")

internal fun weightSummary(cfg: AppSettings, samples: List<HealthSample>, zone: ZoneId, state: EncouragementState?, today: LocalDate): WeightSummary {
    val days = dailyWeights(samples, zone).filter { !it.day.isAfter(today) }
    val goal = cfg.goal?.toDoubleOrNull()
    val last = days.lastOrNull()
    val average = last?.let { sevenDayAverage(days, it.day) }
    val stored = state?.takeIf { it.key == goalKey(cfg) }?.baseline
    val baseline = stored ?: days.asSequence().mapNotNull { sevenDayAverage(days, it.day) }.firstOrNull()
    val keep = cfg.maintaining
    val direction = if (keep || goal == null) null else cfg.goalDirection ?: (baseline ?: average)?.let { if (it >= goal) GoalDirection.LOSE else GoalDirection.GAIN }
    val progress = if (average != null && baseline != null && direction != null) {
        if (direction == GoalDirection.LOSE) baseline - average else average - baseline
    } else null
    val total = if (goal != null && baseline != null && direction != null) {
        if (direction == GoalDirection.LOSE) baseline - goal else goal - baseline
    } else null
    val ratio = if (progress != null && total != null && total > 0) (progress / total).coerceIn(0.0, 1.0) else null
    // A simple pace: the change of the seven-day mean over the last two weeks.
    val eta = if (last != null && average != null && goal != null && direction != null && ratio != null && ratio < 1.0) {
        sevenDayAverage(days, last.day.minusDays(14))?.let { earlier ->
            val perDay = (if (direction == GoalDirection.LOSE) earlier - average else average - earlier) / 14.0
            val remaining = if (direction == GoalDirection.LOSE) average - goal else goal - average
            if (perDay > 0.005 && remaining > 0) (remaining / perDay).takeIf { it < 730 }?.let { last.day.plusDays(Math.ceil(it).toLong()) } else null
        }
    } else null
    return WeightSummary(days, average, baseline, direction, keep, goal, progress, ratio, eta, last?.day)
}

// Picks at most one message per generation. Priority: goal > halfway > step > keep streak > welcome back > plateau > missed.
internal fun evaluateSituation(cfg: AppSettings, samples: List<HealthSample>, zone: ZoneId, today: LocalDate, previous: EncouragementState): SituationResult {
    val key = goalKey(cfg)
    fun fresh(from: EncouragementState) = EncouragementState(key = key, missedLevel = from.missedLevel, welcomedOn = from.welcomedOn, welcomePending = from.welcomePending)
    var s = if (previous.key == key) previous else fresh(previous)
    var summary = weightSummary(cfg, samples, zone, s, today)
    // A real change of direction for the same goal (for example from losing to gaining back) starts a new record.
    if (s.direction != null && summary.direction != null && s.direction != summary.direction) { s = fresh(s); summary = weightSummary(cfg, samples, zone, s, today) }
    if (summary.direction != null && s.direction != summary.direction) s = s.copy(direction = summary.direction)
    if (s.baseline == null && summary.baseline != null) s = s.copy(baseline = summary.baseline)
    val last = summary.lastDay ?: return SituationResult(Situation.NONE, summary = summary, next = s)
    val gap = ChronoUnit.DAYS.between(last, today)
    val fresh = gap <= 1
    // A return is detected from the measurements themselves, so it is welcomed even when no reminder was sent during the break.
    val previousDay = summary.days.dropLast(1).lastOrNull()?.day
    val returnGap = previousDay?.let { ChronoUnit.DAYS.between(it, last) } ?: 0L
    val returning = fresh && (s.welcomePending || (s.welcomedOn != last && (returnGap >= MISSED_FIRST_DAYS || s.missedLevel > 0)))
    val average = summary.average
    val goal = summary.goal
    // A celebration on the day of return keeps the welcome for the next message instead of dropping it.
    fun result(kind: Situation, amount: Double? = null, days: Int = 0): SituationResult {
        if (kind.celebration && returning) s = s.copy(welcomePending = true, welcomedOn = last)
        return SituationResult(kind, amount, days, summary, s)
    }
    if (fresh && average != null && goal != null) {
        if (summary.keep) {
            // Every seven-day mean since the streak began must stay in range; any breach restarts it.
            var since = s.keepSince ?: last
            var celebrated = s.keepCelebrated
            val firstDay = summary.days.first().day
            // Days that can no longer be read (older than the history) cannot be checked, so the streak restarts there.
            if (s.keepSince != null && since.isBefore(firstDay) && s.keepChecked.let { it == null || it.isBefore(firstDay.minusDays(1)) }) { since = firstDay; celebrated = 0 }
            // Every calendar day's seven-day mean since the streak began must stay in range; any breach restarts it.
            var day = maxOf(since, firstDay)
            while (!day.isAfter(today)) {
                val mean = sevenDayAverage(summary.days, day)
                if (mean != null && kotlin.math.abs(mean - goal) > KEEP_RANGE_KG + 1e-9) { since = day.plusDays(1); celebrated = 0 }
                day = day.plusDays(1)
            }
            if (!since.isAfter(today) && kotlin.math.abs(average - goal) <= KEEP_RANGE_KG + 1e-9) {
                s = s.copy(keepSince = since, keepCelebrated = celebrated, keepChecked = today)
                val rounds = (ChronoUnit.DAYS.between(since, today).toInt() + 1) / KEEP_STREAK_DAYS
                if (rounds > s.keepCelebrated) { s = s.copy(keepCelebrated = rounds); return result(Situation.KEEP_STREAK, days = rounds * KEEP_STREAK_DAYS) }
            } else s = s.copy(keepSince = null, keepCelebrated = 0, keepChecked = today)
        } else if (summary.direction != null && summary.progress != null && summary.baseline != null) {
            val progress = summary.progress
            val stepKg = cfg.milestoneStep.sizeKg(cfg.weightUnit)
            val mark = if (stepKg > 0 && progress > 0) Math.floor(progress / stepKg + 1e-9) * stepKg else 0.0
            val reached = if (summary.direction == GoalDirection.LOSE) average <= goal else average >= goal
            val total = if (summary.direction == GoalDirection.LOSE) summary.baseline - goal else goal - summary.baseline
            if (reached && !s.reached) {
                s = s.copy(reached = true, halfway = true, celebratedKg = maxOf(s.celebratedKg, mark))
                return result(Situation.GOAL_REACHED, progress)
            }
            if (!reached && total > 0 && progress >= total / 2 && !s.halfway) {
                s = s.copy(halfway = true, celebratedKg = maxOf(s.celebratedKg, mark))
                return result(Situation.HALFWAY, progress)
            }
            if (mark > s.celebratedKg + 1e-6) {
                s = s.copy(celebratedKg = mark)
                return result(Situation.STEP, mark)
            }
        }
    }
    if (returning) { s = s.copy(missedLevel = 0, welcomedOn = last, welcomePending = false); return result(Situation.WELCOME_BACK, days = returnGap.toInt()) }
    if (fresh && !summary.keep && !s.reached) {
        // Fourteen days of history whose seven-day means stay within the range. Raw day-to-day swings do not count.
        val windowStart = today.minusDays(PLATEAU_DAYS - 1L)
        val window = summary.days.filter { !it.day.isBefore(windowStart) }
        val means = window.mapNotNull { sevenDayAverage(summary.days, it.day) }
        val spansTwoWeeks = window.firstOrNull()?.day?.let { !it.isAfter(windowStart.plusDays(1)) } == true
        val due = s.plateauOn?.let { !it.isAfter(today.minusDays(PLATEAU_REPEAT_DAYS)) } ?: true
        if (window.size >= 5 && means.size >= 5 && spansTwoWeeks && due && means.max() - means.min() <= PLATEAU_RANGE_KG + 1e-9) {
            s = s.copy(plateauOn = today)
            return result(Situation.PLATEAU, days = PLATEAU_DAYS)
        }
    }
    // Only on the third and the seventh day without a measurement.
    if (gap == MISSED_SECOND_DAYS && s.missedLevel < MISSED_SECOND_DAYS) { s = s.copy(missedLevel = MISSED_SECOND_DAYS.toInt()); return result(Situation.MISSED, days = gap.toInt()) }
    if (gap == MISSED_FIRST_DAYS && s.missedLevel < MISSED_FIRST_DAYS) { s = s.copy(missedLevel = MISSED_FIRST_DAYS.toInt()); return result(Situation.MISSED, days = gap.toInt()) }
    return result(Situation.NONE)
}

internal fun encodeEncouragementState(value: EncouragementState): JSONObject = JSONObject().put("schema", 1).put("key", value.key)
    .put("baseline", value.baseline ?: JSONObject.NULL).put("celebratedKg", value.celebratedKg).put("halfway", value.halfway).put("reached", value.reached)
    .put("keepSince", value.keepSince?.toString() ?: JSONObject.NULL).put("keepCelebrated", value.keepCelebrated)
    .put("plateauOn", value.plateauOn?.toString() ?: JSONObject.NULL).put("missedLevel", value.missedLevel)
    .put("welcomedOn", value.welcomedOn?.toString() ?: JSONObject.NULL)
    .put("welcomePending", value.welcomePending).put("direction", value.direction?.name ?: JSONObject.NULL)
    .put("keepChecked", value.keepChecked?.toString() ?: JSONObject.NULL)
internal fun decodeEncouragementState(json: JSONObject): EncouragementState = try {
    if (json.optInt("schema") != 1) EncouragementState() else EncouragementState(json.optString("key"),
        if (json.isNull("baseline")) null else json.getDouble("baseline").takeIf { it.isFinite() && it > 0 },
        json.optDouble("celebratedKg", 0.0).takeIf { it.isFinite() && it >= 0 } ?: 0.0, json.optBoolean("halfway"), json.optBoolean("reached"),
        json.optString("keepSince").takeUnless { json.isNull("keepSince") || it.isEmpty() }?.let(LocalDate::parse), json.optInt("keepCelebrated").coerceAtLeast(0),
        json.optString("plateauOn").takeUnless { json.isNull("plateauOn") || it.isEmpty() }?.let(LocalDate::parse), json.optInt("missedLevel").coerceAtLeast(0),
        json.optString("welcomedOn").takeUnless { json.isNull("welcomedOn") || it.isEmpty() }?.let(LocalDate::parse),
        json.optBoolean("welcomePending"),
        json.optString("direction").takeUnless { json.isNull("direction") || it.isEmpty() }?.let { v -> GoalDirection.entries.firstOrNull { it.name == v } },
        json.optString("keepChecked").takeUnless { json.isNull("keepChecked") || it.isEmpty() }?.let(LocalDate::parse))
} catch (_: Exception) { EncouragementState() }

// Kept with the active app data, but never exported: a restore simply starts the reminders afresh.
internal class EncouragementStateStore(private val context: android.content.Context) {
    private fun vault(active: android.content.Context) = CredentialVault(active, "encouragement-state.v1", "hagemashi.encouragement.v1")
    fun read(): EncouragementState = AppDataRoot.access(context) { active ->
        synchronized(lock) { runCatching { decodeEncouragementState(vault(active).read()) }.getOrDefault(EncouragementState()) }
    }
    // Compare-and-set so that a slower generation never rewinds a newer record.
    fun commit(expected: EncouragementState?, next: EncouragementState?) {
        if (expected == null || next == null || expected == next) return
        AppDataRoot.access(context) { active -> synchronized(lock) {
            val current = runCatching { decodeEncouragementState(vault(active).read()) }.getOrDefault(EncouragementState())
            if (current == expected) runCatching { vault(active).write(encodeEncouragementState(next)) }
        } }
    }
    companion object { private val lock = Any() }
}
