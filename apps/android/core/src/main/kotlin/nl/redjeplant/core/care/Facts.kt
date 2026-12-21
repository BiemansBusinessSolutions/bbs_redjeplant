package nl.redjeplant.core.care

import java.time.LocalDate

enum class Season { winter, spring, summer, autumn }

/** The care-profile fields the care engine reads (values as in shared/plant-db/schema.sql). */
data class CareProfileInput(
    val waterNeed: String,
    val soilMoisture: String,
    val light: String,
    val repotIntervalMonths: Int,
)

/** A care event; [occurredAt] is RFC 3339 with the user's local offset, e.g. 2026-01-30T20:00:00+01:00. */
data class CareEventInput(val type: String, val occurredAt: String)

data class FactsInput(
    val profile: CareProfileInput,
    val events: List<CareEventInput>,
    val symptoms: List<String>,
    /** Local calendar date. */
    val today: LocalDate,
)

/** The facts object of shared/care-rules/facts.schema.json. */
data class Facts(
    val daysSinceWatered: Int?,
    val daysSinceFertilised: Int?,
    val daysSinceRepotted: Int?,
    val season: Season,
    val waterNeed: String,
    val soilMoisturePref: String,
    val lightPref: String,
    val repotIntervalMonths: Int,
    val symptoms: List<String>,
) {
    /** The facts as JsonLogic data, with the snake_case keys rules use. Numbers are doubles, as in JSON. */
    fun toLogicData(): Map<String, Any?> = mapOf(
        "days_since_watered" to daysSinceWatered?.toDouble(),
        "days_since_fertilised" to daysSinceFertilised?.toDouble(),
        "days_since_repotted" to daysSinceRepotted?.toDouble(),
        "season" to season.name,
        "water_need" to waterNeed,
        "soil_moisture_pref" to soilMoisturePref,
        "light_pref" to lightPref,
        "repot_interval_months" to repotIntervalMonths.toDouble(),
        "symptoms" to symptoms,
    )
}

/** Computes facts per shared/care-rules/README.md §1. */
object FactsComputer {
    fun compute(input: FactsInput): Facts = Facts(
        daysSinceWatered = daysSince(input, "watered"),
        daysSinceFertilised = daysSince(input, "fertilised"),
        daysSinceRepotted = daysSince(input, "repotted"),
        season = seasonOf(input.today),
        waterNeed = input.profile.waterNeed,
        soilMoisturePref = input.profile.soilMoisture,
        lightPref = input.profile.light,
        repotIntervalMonths = input.profile.repotIntervalMonths,
        symptoms = input.symptoms.toSortedSet().toList(),
    )

    /** The local date of an event: the date as written in its own offset, never converted to UTC. */
    fun localDate(occurredAt: String): LocalDate = LocalDate.parse(occurredAt.substring(0, 10))

    fun seasonOf(today: LocalDate): Season = when (today.monthValue) {
        12, 1, 2 -> Season.winter
        3, 4, 5 -> Season.spring
        6, 7, 8 -> Season.summer
        else -> Season.autumn
    }

    private fun daysSince(input: FactsInput, type: String): Int? {
        val today = input.today.toEpochDay()
        val latest = input.events.asSequence()
            .filter { it.type == type }
            .map { localDate(it.occurredAt).toEpochDay() }
            .filter { it <= today }
            .maxOrNull() ?: return null
        return (today - latest).toInt()
    }
}
