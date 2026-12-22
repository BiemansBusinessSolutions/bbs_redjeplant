package nl.redjeplant.core.care

import nl.redjeplant.core.plantdb.CareProfile
import java.time.LocalDate

/** A general care tip: an i18n key, and the number its text needs, if any. */
data class Tip(val key: String, val number: Int? = null)

/**
 * Care advice for one plant: the care engine's ranked rules, plus tips from the species' profile.
 * An empty [urgent] means nothing needs doing now.
 */
data class PlantAdvice(val urgent: List<Advice>, val tips: List<Tip>) {
    companion object {
        /** A port of apps/web/src/lib/advice/advice.ts; keep the two in step. */
        fun of(profile: CareProfile, events: List<CareEventInput>, today: LocalDate, rules: List<Rule>): PlantAdvice {
            val facts = FactsComputer.compute(
                FactsInput(
                    CareProfileInput(profile.waterNeed, profile.soilMoisture, profile.light, profile.repotIntervalMonths),
                    events,
                    symptoms = emptyList(),
                    today,
                ),
            )
            val tips = buildList {
                add(Tip("advice.water.${profile.soilMoisture}"))
                if (facts.season == Season.winter) add(Tip("advice.water.winter"))
                add(Tip("advice.light.${profile.light}"))
                profile.fertilizeWeeks?.let { weeks ->
                    val growing = facts.season == Season.spring || facts.season == Season.summer
                    add(if (growing) Tip("advice.feed.every_weeks", weeks) else Tip("advice.feed.rest"))
                }
                val months = profile.repotIntervalMonths
                add(
                    when {
                        months == 12 -> Tip("advice.repot.every_year")
                        months % 12 == 0 -> Tip("advice.repot.every_years", months / 12)
                        else -> Tip("advice.repot.every_months", months)
                    },
                )
            }
            return PlantAdvice(CareEngine.evaluate(facts, rules), tips)
        }
    }
}
