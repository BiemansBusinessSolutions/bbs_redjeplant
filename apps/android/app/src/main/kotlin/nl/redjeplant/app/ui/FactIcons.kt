package nl.redjeplant.app.ui

import androidx.annotation.DrawableRes
import nl.redjeplant.app.R

/** The icons of shared/icons/facts.json for plant-DB values. Explicit, so resource shrinking keeps them. */
object FactIcons {
    private val map: Map<String, Int> = mapOf(
        "pets.none" to R.drawable.fact_pets_none,
        "pets.mild" to R.drawable.fact_pets_mild,
        "pets.toxic" to R.drawable.fact_pets_toxic,
        "pets.unknown" to R.drawable.fact_pets_unknown,
        "people.none" to R.drawable.fact_people_none,
        "people.mild" to R.drawable.fact_people_mild,
        "people.toxic" to R.drawable.fact_people_toxic,
        "people.unknown" to R.drawable.fact_people_unknown,
        "light.full_sun" to R.drawable.fact_light_full_sun,
        "light.bright_indirect" to R.drawable.fact_light_bright_indirect,
        "light.partial_shade" to R.drawable.fact_light_partial_shade,
        "light.shade" to R.drawable.fact_light_shade,
        "water.low" to R.drawable.fact_water_low,
        "water.medium" to R.drawable.fact_water_medium,
        "water.high" to R.drawable.fact_water_high,
    )

    @DrawableRes
    fun of(fact: String, value: String): Int = map.getValue("$fact.$value")
}
