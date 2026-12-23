package nl.redjeplant.core

import nl.redjeplant.core.care.CareEngine
import nl.redjeplant.core.care.CareEventInput
import nl.redjeplant.core.care.PlantAdvice
import nl.redjeplant.core.care.Reminders
import nl.redjeplant.core.care.Thirst
import nl.redjeplant.core.care.Tip
import nl.redjeplant.core.plantdb.CareProfile
import nl.redjeplant.core.userdb.PlantLook
import nl.redjeplant.core.userdb.PlantRow
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.ReminderRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** Mirrors apps/web/test/advice.test.ts, thirst.test.ts and pwa-reminders.test.ts. */
class PlantAdviceTest {
    private val moist = CareProfile(
        waterNeed = "high", soilMoisture = "moist", light = "bright_indirect", tempMinC = 15, tempMaxC = 28,
        humidity = "high", repotIntervalMonths = 12, fertilizeWeeks = 2, toxicityPets = "none", toxicityChildren = "none",
        category = "indoor", hardiness = "tender", difficulty = "easy", confidence = "high",
    )
    private val weekly = moist.copy(waterNeed = "medium")
    private val rules = Shared.dir.resolve("care-rules/rules").listFiles()!!.sorted().flatMap { CareEngine.parseRules(it.readText()) }
    private val today = LocalDate.parse("2026-12-22")

    private fun advice(day: String, vararg events: Pair<String, String>, profile: CareProfile = moist) =
        PlantAdvice.of(profile, events.map { CareEventInput(it.first, it.second) }, LocalDate.parse(day), rules)

    @Test
    fun ranksTheRulesInSummer() =
        assertEquals("water.thirsty.moist_pref", advice("2026-07-09", "watered" to "2026-07-01T09:00:00+02:00").urgent.first().ruleId)

    @Test
    fun saysToWaterLessInWinter() {
        val a = advice("2026-12-16", "watered" to "2026-12-01T09:00:00+01:00")
        assertTrue(a.urgent.isEmpty())
        assertTrue(Tip("advice.water.winter") in a.tips)
    }

    @Test
    fun saysWhenRepottingIsDue() =
        assertEquals(listOf("repot.due"), advice("2026-12-16", "repotted" to "2025-11-01T10:00:00+01:00").urgent.map { it.ruleId })

    @Test
    fun givesTheFeedingTipOnlyInTheGrowingSeason() {
        assertTrue(Tip("advice.feed.every_weeks", 2) in advice("2026-05-01").tips)
        assertTrue(Tip("advice.feed.rest") in advice("2026-12-16").tips)
        assertTrue(advice("2026-05-01", profile = moist.copy(fertilizeWeeks = null)).tips.none { it.key.startsWith("advice.feed") })
    }

    @Test
    fun saysWholeYearsInYears() {
        fun repot(months: Int) = advice("2026-12-16", profile = moist.copy(repotIntervalMonths = months)).tips.last()
        assertEquals(Tip("advice.repot.every_year"), repot(12))
        assertEquals(Tip("advice.repot.every_years", 3), repot(36))
        assertEquals(Tip("advice.repot.every_months", 18), repot(18))
    }

    @Test
    fun suggestsIntervals() {
        assertEquals(7, Reminders.suggestInterval(ReminderKind.water, weekly))
        assertEquals(14, Reminders.suggestInterval(ReminderKind.water, weekly.copy(waterNeed = "low")))
        assertEquals(4, Reminders.suggestInterval(ReminderKind.water, moist))
        assertEquals(14, Reminders.suggestInterval(ReminderKind.fertilise, moist))
        assertNull(Reminders.suggestInterval(ReminderKind.fertilise, moist.copy(fertilizeWeeks = null)))
        assertEquals(360, Reminders.suggestInterval(ReminderKind.repot, moist))
        assertNull(Reminders.suggestInterval(ReminderKind.water, null))
    }

    private fun reminder(due: String, interval: Int = 30) = ReminderRow(due, "p", ReminderKind.water, interval, LocalDate.parse(due))

    private fun plant(watered: String?, wet: String? = null, own: Int? = null, light: String? = null) = PlantRow(
        "p", null, null, null, "2026-12-01T00:00:00.000Z", watered, null, null, PlantLook(light = light), wet, own,
    )

    @Test
    fun thirstGoesByThePlaceUnlessTheOwnerChoseARhythm() {
        val last = "2026-12-20T10:00:00+01:00"
        assertEquals(9, Thirst.of(plant(last, light = "shade"), weekly, null, today).days)
        assertEquals(2, Thirst.of(plant(last, own = 4, light = "shade"), weekly, null, today).days)
    }

    @Test
    fun thirstWaitsWhenTheSoilWasStillWet() =
        assertEquals(Thirst(2, 0.0, true), Thirst.of(plant("2026-12-10T10:00:00+01:00", "2026-12-22T09:00:00+01:00"), weekly, null, today))

    @Test
    fun doesNotCallAPlantThirstyBeforeItsOwnRhythm() {
        val events = listOf(CareEventInput("watered", "2026-07-01T09:00:00+02:00"))
        assertTrue(PlantAdvice.of(moist, events, LocalDate.parse("2026-07-09"), rules, notThirsty = true).urgent.isEmpty())
    }

    @Test
    fun dueIncludesTodayAndOverdue() {
        val rows = listOf("2026-12-21", "2026-12-22", "2026-12-23").map { reminder(it) }
        assertEquals(rows.take(2), Reminders.due(rows, today))
    }

    @Test
    fun checksOnceADayAtTheSameClockTime() {
        val nine = LocalTime.of(9, 0)
        fun next(now: String) = Reminders.nextCheck(ZonedDateTime.parse("$now[Europe/Amsterdam]"), nine).toOffsetDateTime().toString()
        assertEquals("2026-12-22T09:00+01:00", next("2026-12-22T08:59:00+01:00"))
        assertEquals("2026-12-23T09:00+01:00", next("2026-12-22T09:00:00+01:00"))
        // The night the clock goes forward: still nine o'clock.
        assertEquals("2027-03-28T09:00+02:00", next("2027-03-27T10:00:00+01:00"))
    }

    @Test
    fun thirstCountsDownThenDroops() {
        fun at(last: String) = Thirst.of(plant("${last}T10:00:00+01:00"), weekly, null, today)
        assertEquals(Thirst(5, 0.0), at("2026-12-20"))
        assertEquals(Thirst(0, 0.4), at("2026-12-15"))
        assertTrue(at("2026-12-11").droop > 0.4)
        assertEquals(0.85, at("2026-06-01").droop, 0.0)
    }

    @Test
    fun thirstFollowsTheReminder() =
        assertEquals(Thirst(3, 0.0), Thirst.of(plant("2026-12-01T10:00:00+01:00"), weekly, reminder("2026-12-25"), today))

    @Test
    fun thirstIsUnknownWithoutARhythm() {
        assertEquals(Thirst(null, 0.0), Thirst.of(plant(null), weekly, null, today))
        assertEquals(Thirst(null, 0.0), Thirst.of(plant("2026-12-01T10:00:00+01:00"), null, null, today))
    }
}
