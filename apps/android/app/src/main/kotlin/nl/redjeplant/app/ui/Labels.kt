package nl.redjeplant.app.ui

import androidx.annotation.StringRes
import nl.redjeplant.app.R
import nl.redjeplant.core.plantdb.Lang
import java.util.Locale

/** Plant-DB enum values to string resources. Explicit, so resource shrinking keeps them. */
object Labels {
    private val map: Map<String, Int> = mapOf(
        "water_need.low" to R.string.water_need_low,
        "water_need.medium" to R.string.water_need_medium,
        "water_need.high" to R.string.water_need_high,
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
        "toxicity.none" to R.string.toxicity_none,
        "toxicity.mild" to R.string.toxicity_mild,
        "toxicity.toxic" to R.string.toxicity_toxic,
        "toxicity.unknown" to R.string.toxicity_unknown,
        "category.indoor" to R.string.category_indoor,
        "category.outdoor" to R.string.category_outdoor,
        "category.both" to R.string.category_both,
        "hardiness.hardy" to R.string.hardiness_hardy,
        "hardiness.half_hardy" to R.string.hardiness_half_hardy,
        "hardiness.tender" to R.string.hardiness_tender,
        "difficulty.easy" to R.string.difficulty_easy,
        "difficulty.medium" to R.string.difficulty_medium,
        "difficulty.hard" to R.string.difficulty_hard,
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
    )

    @StringRes
    fun of(kind: String, value: String): Int = map["$kind.$value"] ?: error("no label for $kind.$value")

    /** The plant-DB language for the current UI locale: Dutch first, English otherwise. */
    fun lang(locale: Locale = Locale.getDefault()): Lang = if (locale.language == "nl") Lang.nl else Lang.en
}
