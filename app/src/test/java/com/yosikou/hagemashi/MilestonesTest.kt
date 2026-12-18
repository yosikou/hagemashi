package com.yosikou.hagemashi

import java.time.LocalDate
import java.time.ZoneOffset
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MilestonesTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 18)
    private fun at(day: LocalDate) = day.atTime(7, 0).toInstant(zone)
    private fun series(vararg kg: Double, lastDay: LocalDate = today) =
        kg.mapIndexed { i, v -> HealthSample(v, at(lastDay.minusDays((kg.size - 1 - i).toLong())), "scale") }
    private fun cfg(goal: String? = "60", direction: GoalDirection? = GoalDirection.LOSE, step: MilestoneStep = MilestoneStep.ONE, keep: Boolean = false) =
        AppSettings(personas = emptyList(), goal = goal, goalDirection = direction, milestoneStep = step, maintaining = keep)
    private fun started(c: AppSettings, baseline: Double) = EncouragementState(key = goalKey(c), baseline = baseline)

    @Test fun sevenDayAverageNeedsThreeDaysAndUsesLatestPerDay() {
        val two = dailyWeights(series(70.0, 71.0), zone)
        assertNull(sevenDayAverage(two, today))
        val sameDay = listOf(HealthSample(80.0, at(today), "a"), HealthSample(70.0, at(today).plusSeconds(60), "a"))
        assertEquals(70.0, dailyWeights(sameDay, zone).single().kg, 1e-9)
        assertEquals(70.0, sevenDayAverage(dailyWeights(series(71.0, 70.0, 69.0), zone), today)!!, 1e-9)
    }

    @Test fun stepIsCelebratedOnceAndNotRepeated() {
        val c = cfg()
        val samples = series(69.0, 69.0, 69.0, 68.9, 68.9, 68.9, 68.9)
        val first = evaluateSituation(c, samples, zone, today, started(c, 70.0))
        assertEquals(Situation.STEP, first.situation)
        assertEquals(1.0, first.amountKg!!, 1e-9)
        assertEquals(Situation.NONE, evaluateSituation(c, samples, zone, today, first.next!!).situation)
    }

    @Test fun offStepNeverCelebratesSmallSteps() {
        val c = cfg(step = MilestoneStep.OFF)
        val samples = series(68.0, 68.0, 68.0, 68.0, 68.0, 68.0, 68.0)
        assertEquals(Situation.NONE, evaluateSituation(c, samples, zone, today, started(c, 70.0)).situation)
    }

    @Test fun halfwayAndGoalTakePriorityOverSteps() {
        val c = cfg(goal = "66")
        val half = evaluateSituation(c, series(68.0, 68.0, 68.0, 68.0), zone, today, started(c, 70.0))
        assertEquals(Situation.HALFWAY, half.situation)
        val goal = evaluateSituation(c, series(65.9, 65.9, 65.9, 65.9), zone, today, half.next!!)
        assertEquals(Situation.GOAL_REACHED, goal.situation)
        assertEquals(Situation.NONE, evaluateSituation(c, series(65.9, 65.9, 65.9, 65.9), zone, today, goal.next!!).situation)
    }

    @Test fun gainDirectionCountsUpward() {
        val c = cfg(goal = "55", direction = GoalDirection.GAIN)
        val result = evaluateSituation(c, series(51.0, 51.0, 51.0, 51.0), zone, today, started(c, 50.0))
        assertEquals(Situation.STEP, result.situation)
        assertEquals(GoalDirection.GAIN, result.summary!!.direction)
    }

    @Test fun directionIsInferredForExistingUsers() {
        val summary = weightSummary(cfg(goal = "80", direction = null), series(70.0, 70.0, 70.0), zone, null, today)
        assertEquals(GoalDirection.GAIN, summary.direction)
    }

    @Test fun missedOnThirdAndSeventhDayThenWelcomeBack() {
        val c = cfg()
        var state = started(c, 70.0)
        val samples = series(70.0, 70.0, 70.0, lastDay = today.minusDays(10))
        fun on(day: LocalDate, list: List<HealthSample> = samples) = evaluateSituation(c, list, zone, day, state).also { state = it.next!! }
        assertEquals(Situation.NONE, on(today.minusDays(8)).situation)
        assertEquals(Situation.MISSED, on(today.minusDays(7)).situation)
        assertEquals(Situation.NONE, on(today.minusDays(6)).situation)
        assertEquals(Situation.MISSED, on(today.minusDays(3)).situation)
        assertEquals(Situation.NONE, on(today.minusDays(2)).situation)
        val back = samples + HealthSample(70.0, at(today), "scale")
        assertEquals(Situation.WELCOME_BACK, on(today, back).situation)
        assertEquals(Situation.NONE, on(today, back).situation)
    }

    @Test fun plateauNeedsTwoFlatWeeksAndRepeatsWeekly() {
        val c = cfg()
        val flat = series(*DoubleArray(14) { if (it % 2 == 0) 70.0 else 70.4 })
        var state = started(c, 70.2)
        val first = evaluateSituation(c, flat, zone, today, state)
        assertEquals(Situation.PLATEAU, first.situation)
        state = first.next!!
        val nextDay = flat + HealthSample(70.2, at(today.plusDays(1)), "scale")
        assertEquals(Situation.NONE, evaluateSituation(c, nextDay, zone, today.plusDays(1), state).situation)
        val moving = series(*DoubleArray(14) { 71.0 - it * 0.1 })
        assertNotEquals(Situation.PLATEAU, evaluateSituation(c, moving, zone, today, started(c, 71.0)).situation)
    }

    @Test fun keepCelebratesEveryThirtyDaysWithinOneKilogram() {
        val c = cfg(goal = "60", direction = null, keep = true)
        val since = today.minusDays(29)
        val state = EncouragementState(key = goalKey(c), keepSince = since)
        val result = evaluateSituation(c, series(*DoubleArray(30) { 60.5 }), zone, today, state)
        assertEquals(Situation.KEEP_STREAK, result.situation)
        assertEquals(Situation.NONE, evaluateSituation(c, series(*DoubleArray(30) { 60.5 }), zone, today, result.next!!).situation)
        val outside = evaluateSituation(c, series(62.0, 62.0, 62.0), zone, today, state)
        assertEquals(Situation.NONE, outside.situation)
        assertNull(outside.next!!.keepSince)
    }

    @Test fun changingTheGoalStartsAFreshRecord() {
        val c = cfg()
        val old = EncouragementState(key = "other", baseline = 90.0, celebratedKg = 5.0, reached = true, missedLevel = 3)
        val next = evaluateSituation(c, series(70.0, 70.0, 70.0), zone, today, old).next!!
        assertEquals(goalKey(c), next.key)
        assertEquals(70.0, next.baseline!!, 1e-9)
        assertFalse(next.reached)
    }

    @Test fun poundUsersGetAboutTwoPounds() {
        assertEquals(2 * POUND_KG, MilestoneStep.ONE.sizeKg(WeightUnit.LB), 1e-9)
        assertEquals(1.0, MilestoneStep.ONE.sizeKg(WeightUnit.KG), 1e-9)
    }

    @Test fun stateRoundTripsAndToleratesBrokenInput() {
        val state = EncouragementState("k", 70.5, 2.0, true, false, today, 1, today.minusDays(3), 3, today.minusDays(1), true, GoalDirection.GAIN, today)
        assertEquals(state, decodeEncouragementState(JSONObject(encodeEncouragementState(state).toString())))
        assertEquals(EncouragementState(), decodeEncouragementState(JSONObject("{\"schema\":1,\"keepSince\":\"bad\"}")))
        assertEquals(EncouragementState(), decodeEncouragementState(JSONObject("{\"schema\":2}")))
    }

    @Test fun changingStepSizeNeitherRepeatsNorSkipsMarks() {
        val one = cfg()
        val samples = series(68.0, 68.0, 68.0, 68.0)
        val first = evaluateSituation(one, samples, zone, today, started(one, 70.0))
        assertEquals(Situation.STEP, first.situation)
        val half = one.copy(milestoneStep = MilestoneStep.HALF)
        assertEquals(Situation.NONE, evaluateSituation(half, samples, zone, today, first.next!!).situation)
        val further = evaluateSituation(half, series(67.5, 67.5, 67.5, 67.5), zone, today, first.next!!)
        assertEquals(Situation.STEP, further.situation)
        assertEquals(2.5, further.amountKg!!, 1e-9)
    }

    @Test fun welcomeBackWithoutAnEarlierReminderAndAfterACelebration() {
        val c = cfg()
        val back = series(70.0, 70.0, 70.0, lastDay = today.minusDays(6)) + HealthSample(70.0, at(today), "scale")
        val result = evaluateSituation(c, back, zone, today, started(c, 70.0))
        assertEquals(Situation.WELCOME_BACK, result.situation)
        assertEquals(Situation.NONE, evaluateSituation(c, back, zone, today, result.next!!).situation)
        val celebrating = series(69.0, 69.0, 69.0, 69.0, lastDay = today.minusDays(4)) + HealthSample(68.9, at(today), "scale")
        val first = evaluateSituation(c, celebrating, zone, today, started(c, 70.0))
        assertEquals(Situation.STEP, first.situation)
        assertEquals(Situation.WELCOME_BACK, evaluateSituation(c, celebrating, zone, today, first.next!!).situation)
    }

    @Test fun missedOnlyOnTheExactDays() {
        val c = cfg()
        val samples = series(70.0, 70.0, 70.0, lastDay = today.minusDays(5))
        assertEquals(Situation.NONE, evaluateSituation(c, samples, zone, today, started(c, 70.0)).situation)
    }

    @Test fun keepStreakRestartsAfterABreachBetweenGenerations() {
        val c = cfg(goal = "60", direction = null, keep = true)
        val samples = series(*DoubleArray(30) { i -> if (i in 5..15) 63.0 else 60.2 })
        val state = EncouragementState(key = goalKey(c), keepSince = today.minusDays(29))
        val result = evaluateSituation(c, samples, zone, today, state)
        assertEquals(Situation.NONE, result.situation)
        assertTrue(result.next!!.keepSince!!.isAfter(today.minusDays(20)))
    }

    @Test fun plateauNeedsFullHistoryButIgnoresDailySwings() {
        val c = cfg()
        val short = series(*DoubleArray(11) { 70.0 })
        assertNotEquals(Situation.PLATEAU, evaluateSituation(c, short, zone, today, started(c, 70.0)).situation)
        val swinging = series(*DoubleArray(20) { if (it % 2 == 0) 69.6 else 70.4 })
        assertEquals(Situation.PLATEAU, evaluateSituation(c, swinging, zone, today, started(c, 70.0)).situation)
    }

    @Test fun savingTheInferredDirectionKeepsTheRecord() {
        assertEquals(goalKey(cfg(direction = null)), goalKey(cfg(direction = GoalDirection.LOSE)))
        assertNotEquals(goalKey(cfg()), goalKey(cfg(keep = true)))
    }

    @Test fun pendingWelcomeSurvivesTheNextMeasurement() {
        val c = cfg()
        val celebrating = series(69.0, 69.0, 69.0, 69.0, lastDay = today.minusDays(5)) + HealthSample(68.9, at(today.minusDays(1)), "scale")
        val first = evaluateSituation(c, celebrating, zone, today.minusDays(1), started(c, 70.0))
        assertEquals(Situation.STEP, first.situation)
        val nextDay = celebrating + HealthSample(68.9, at(today), "scale")
        val welcome = evaluateSituation(c, nextDay, zone, today, first.next!!)
        assertEquals(Situation.WELCOME_BACK, welcome.situation)
        assertEquals(Situation.NONE, evaluateSituation(c, nextDay, zone, today, welcome.next!!).situation)
    }

    @Test fun keepStreakRestartsWhenTheGapCannotBeChecked() {
        val c = cfg(goal = "60", direction = null, keep = true)
        val samples = series(*DoubleArray(20) { 60.2 })
        val unchecked = EncouragementState(key = goalKey(c), keepSince = today.minusDays(60), keepChecked = today.minusDays(40))
        val result = evaluateSituation(c, samples, zone, today, unchecked)
        assertEquals(Situation.NONE, result.situation)
        assertEquals(today.minusDays(19), result.next!!.keepSince)
        val checked = unchecked.copy(keepChecked = today.minusDays(20))
        assertEquals(Situation.KEEP_STREAK, evaluateSituation(c, samples, zone, today, checked).situation)
    }

    @Test fun realDirectionChangeStartsANewRecord() {
        val lose = cfg(goal = "70")
        val reached = evaluateSituation(lose, series(69.9, 69.9, 69.9), zone, today, started(lose, 75.0))
        assertEquals(Situation.GOAL_REACHED, reached.situation)
        val gain = cfg(goal = "70", direction = GoalDirection.GAIN)
        val restart = evaluateSituation(gain, series(65.0, 65.0, 65.0), zone, today, reached.next!!)
        assertFalse(restart.next!!.reached)
        assertEquals(65.0, restart.next!!.baseline!!, 1e-9)
        assertEquals(GoalDirection.GAIN, restart.next!!.direction)
    }
}
