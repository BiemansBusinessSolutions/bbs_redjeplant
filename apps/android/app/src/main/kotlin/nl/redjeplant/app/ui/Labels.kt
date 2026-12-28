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
        "care_event.watered" to R.string.care_event_watered,
        "care_event.soil_wet" to R.string.care_event_soil_wet,
        "care_event.fertilised" to R.string.care_event_fertilised,
        "care_event.repotted" to R.string.care_event_repotted,
        "care_event.moved" to R.string.care_event_moved,
        "care_event.pruned" to R.string.care_event_pruned,
        "care_event.pest_treated" to R.string.care_event_pest_treated,
        "check.outcome.better" to R.string.check_outcome_better,
        "check.outcome.same" to R.string.check_outcome_same,
        "check.outcome.unknown" to R.string.check_outcome_unknown,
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
        "look.tab.pot" to R.string.look_tab_pot,
        "look.tab.size" to R.string.look_tab_size,
        "look.tab.photo" to R.string.look_tab_photo,
        "look.tab.drawing" to R.string.look_tab_drawing,
        "look.tab.name" to R.string.look_tab_name,
        "rhythm.light.full_sun" to R.string.rhythm_light_full_sun,
        "rhythm.light.partial_shade" to R.string.rhythm_light_partial_shade,
        "rhythm.light.shade" to R.string.rhythm_light_shade,
        "look.light.unknown" to R.string.look_light_unknown,
        "look.light.full_sun" to R.string.look_light_full_sun,
        "look.light.bright_indirect" to R.string.look_light_bright_indirect,
        "look.light.partial_shade" to R.string.look_light_partial_shade,
        "look.light.shade" to R.string.look_light_shade,
        "look.colour.orange" to R.string.look_colour_orange,
        "look.colour.blue" to R.string.look_colour_blue,
        "look.colour.white" to R.string.look_colour_white,
        "look.colour.yellow" to R.string.look_colour_yellow,
        "look.colour.pink" to R.string.look_colour_pink,
        "look.colour.green" to R.string.look_colour_green,
        "look.colour.lilac" to R.string.look_colour_lilac,
        "look.colour.sky" to R.string.look_colour_sky,
        "look.colour.terracotta" to R.string.look_colour_terracotta,
        "look.colour.cream" to R.string.look_colour_cream,
        "look.shape.classic" to R.string.look_shape_classic,
        "look.shape.round" to R.string.look_shape_round,
        "look.shape.square" to R.string.look_shape_square,
        "look.shape.belly" to R.string.look_shape_belly,
        "look.decoration.none" to R.string.look_decoration_none,
        "look.decoration.heart" to R.string.look_decoration_heart,
        "look.decoration.star" to R.string.look_decoration_star,
        "look.decoration.dots" to R.string.look_decoration_dots,
        "look.decoration.stripes" to R.string.look_decoration_stripes,
        "look.decoration.zigzag" to R.string.look_decoration_zigzag,
    )

    @StringRes
    fun of(kind: String, value: String): Int = of("$kind.$value")

    /** The string for an i18n key as shared/ and the core module use it, such as `cause.thirsty`. */
    @StringRes
    fun of(key: String): Int = map[key] ?: error("no label for $key")

    /** The plant-DB language for the current UI locale, English for a language the app does not have. */
    fun lang(locale: Locale = Locale.getDefault()): Lang = Lang.entries.find { it.name == locale.language } ?: Lang.en

    /** A label inside a sentence. German nouns keep their capital. */
    fun inSentence(label: String): String = if (lang() == Lang.de) label else label.replaceFirstChar { it.lowercase() }
}
