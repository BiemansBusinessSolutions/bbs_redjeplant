package nl.redjeplant.app.ui

import androidx.annotation.StringRes
import nl.redjeplant.app.R
import nl.redjeplant.core.plantdb.Lang
import java.util.Locale

/** Plant-DB enum values and care-advice keys to string resources. Explicit, so resource shrinking keeps them. */
object Labels {
    private val map: Map<String, Int> = mapOf(
        "soil_moisture.dry_between" to R.string.soil_moisture_dry_between,
        "soil_moisture.slightly_moist" to R.string.soil_moisture_slightly_moist,
        "soil_moisture.moist" to R.string.soil_moisture_moist,
        "light.full_sun" to R.string.light_full_sun,
        "light.bright_indirect" to R.string.light_bright_indirect,
        "light.partial_shade" to R.string.light_partial_shade,
        "light.shade" to R.string.light_shade,
        "humidity.low" to R.string.humidity_low,
        "humidity.medium" to R.string.humidity_medium,
        "humidity.high" to R.string.humidity_high,
        "category.indoor" to R.string.category_indoor,
        "category.outdoor" to R.string.category_outdoor,
        "category.both" to R.string.category_both,
        "hardiness.hardy" to R.string.hardiness_hardy,
        "hardiness.half_hardy" to R.string.hardiness_half_hardy,
        "hardiness.tender" to R.string.hardiness_tender,
        "confidence.high" to R.string.confidence_high,
        "confidence.medium" to R.string.confidence_medium,
        "confidence.low" to R.string.confidence_low,
        "care_event.watered" to R.string.care_event_watered,
        "care_event.fertilised" to R.string.care_event_fertilised,
        "care_event.repotted" to R.string.care_event_repotted,
        "care_event.moved" to R.string.care_event_moved,
        "care_event.pruned" to R.string.care_event_pruned,
        "care_event.pest_treated" to R.string.care_event_pest_treated,
        "care_event.note" to R.string.care_event_note,
        "filter.indoor" to R.string.filter_indoor,
        "filter.outdoor" to R.string.filter_outdoor,
        "filter.dry" to R.string.filter_dry,
        "filter.petsafe" to R.string.filter_petsafe,
        "filter.easy" to R.string.filter_easy,
        "species.toxic_to_pets.none" to R.string.species_toxic_to_pets_none,
        "species.toxic_to_pets.mild" to R.string.species_toxic_to_pets_mild,
        "species.toxic_to_pets.toxic" to R.string.species_toxic_to_pets_toxic,
        "species.toxic_to_pets.unknown" to R.string.species_toxic_to_pets_unknown,
        "species.toxic_to_children.none" to R.string.species_toxic_to_children_none,
        "species.toxic_to_children.mild" to R.string.species_toxic_to_children_mild,
        "species.toxic_to_children.toxic" to R.string.species_toxic_to_children_toxic,
        "species.toxic_to_children.unknown" to R.string.species_toxic_to_children_unknown,
        "toxicity.none" to R.string.toxicity_none,
        "toxicity.mild" to R.string.toxicity_mild,
        "toxicity.toxic" to R.string.toxicity_toxic,
        "toxicity.unknown" to R.string.toxicity_unknown,
        "advice.water.dry_between" to R.string.advice_water_dry_between,
        "advice.water.slightly_moist" to R.string.advice_water_slightly_moist,
        "advice.water.moist" to R.string.advice_water_moist,
        "advice.water.winter" to R.string.advice_water_winter,
        "advice.light.full_sun" to R.string.advice_light_full_sun,
        "advice.light.bright_indirect" to R.string.advice_light_bright_indirect,
        "advice.light.partial_shade" to R.string.advice_light_partial_shade,
        "advice.light.shade" to R.string.advice_light_shade,
        "advice.feed.every_weeks" to R.string.advice_feed_every_weeks,
        "advice.feed.rest" to R.string.advice_feed_rest,
        "advice.repot.every_months" to R.string.advice_repot_every_months,
        "advice.repot.every_year" to R.string.advice_repot_every_year,
        "advice.repot.every_years" to R.string.advice_repot_every_years,
        "reminders.kind.water" to R.string.reminders_kind_water,
        "reminders.kind.fertilise" to R.string.reminders_kind_fertilise,
        "reminders.kind.repot" to R.string.reminders_kind_repot,
        "reminders.task.water" to R.string.reminders_task_water,
        "reminders.task.fertilise" to R.string.reminders_task_fertilise,
        "reminders.task.repot" to R.string.reminders_task_repot,
        "cause.thirsty" to R.string.cause_thirsty,
        "cause.overwatered" to R.string.cause_overwatered,
        "cause.repot_due" to R.string.cause_repot_due,
        "action.water_thoroughly" to R.string.action_water_thoroughly,
        "action.let_soil_dry" to R.string.action_let_soil_dry,
        "action.check_drainage" to R.string.action_check_drainage,
        "action.repot" to R.string.action_repot,
    )

    @StringRes
    fun of(kind: String, value: String): Int = of("$kind.$value")

    /** The string for an i18n key as shared/ and the core module use it, such as `cause.thirsty`. */
    @StringRes
    fun of(key: String): Int = map[key] ?: error("no label for $key")

    /** The plant-DB language for the current UI locale: Dutch first, English otherwise. */
    fun lang(locale: Locale = Locale.getDefault()): Lang = if (locale.language == "nl") Lang.nl else Lang.en
}
