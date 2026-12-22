package nl.redjeplant.core.care

import nl.redjeplant.core.plantdb.CareProfile
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.userdb.CareEventRow
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.PlantLook
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlin.math.roundToInt

/**
 * The interval we suggest for one plant.
 *
 * @property base the interval of its species.
 * @property large whether the plant is large (or small) for its pot; null is neither, or not filled in.
 */
data class Rhythm(val days: Int, val base: Int, val large: Boolean?)

/** Another rhythm to offer: a longer or a shorter one. */
data class RhythmOffer(val longer: Boolean, val days: Int)

/**
 * How often and how much to water a plant of your own (shared/user-db/README.md, Watering). All of it is an estimate that
 * only suggests: the soil and the user decide. A port of apps/web/src/lib/plants/watering.ts; keep the two in step.
 */
object Watering {
    /** Soil that is still wet is asked about again after this many days. */
    const val WET_DAYS = 2L

    private val BASE_DAYS = mapOf("low" to 14, "medium" to 7, "high" to 4)

    /** Percentages: how much longer (or shorter) the soil stays wet than in a light spot. */
    private val LIGHT = mapOf("full_sun" to 75, "bright_indirect" to 100, "partial_shade" to 125, "shade" to 150)

    /** From dark to light. */
    private val LIGHT_ORDER = listOf("shade", "partial_shade", "bright_indirect", "full_sun")

    fun baseDays(waterNeed: String): Int = BASE_DAYS.getValue(waterNeed)

    fun suggest(waterNeed: String, look: PlantLook): Rhythm {
        val base = baseDays(waterNeed)
        val height = look.heightCm
        val pot = look.potDiameterCm
        val large = when {
            height == null || pot == null -> null
            height > 3 * pot -> true
            2 * height < 3 * pot -> false
            else -> null
        }
        val size = when (large) { true -> 80; false -> 120; null -> 100 }
        return Rhythm((base * (LIGHT[look.light] ?: 100) * size + 5000) / 10_000, base, large)
    }

    /** Whether the plant stands at least two steps darker than its species likes. */
    fun tooDark(needs: String, stands: String?): Boolean = stands != null && LIGHT_ORDER.indexOf(needs) - LIGHT_ORDER.indexOf(stands) >= 2

    /** A guess at the millilitres for one watering, or null when a guess makes no sense. */
    fun amount(species: Species?, potDiameterCm: Int?): Int? =
        species?.care?.let { amount(species.scientificName, species.family, it, potDiameterCm) }

    fun amount(name: String, family: String?, care: CareProfile, potDiameterCm: Int?): Int? {
        if (potDiameterCm == null || potDiameterCm > 21 || care.category == "outdoor") return null
        // Orchids stand in bark and air plants in nothing at all.
        if (family == "Orchidaceae" || name.startsWith("Tillandsia")) return null
        // The soil in a pot of the usual shape, 90% full; a share of it in water.
        val soil = 0.527 * 0.9 * potDiameterCm * potDiameterCm * potDiameterCm
        val ml = soil * if (care.soilMoisture == "dry_between") 0.2 else 0.15
        val step = if (ml < 100) 25 else 50
        return maxOf(25, (ml / step).roundToInt() * step)
    }

    /** The latest "still wet" counts as long as the plant got no water after it. */
    fun wetSince(lastWateredAt: String?, lastWetAt: String?): Boolean =
        lastWetAt != null && (lastWateredAt == null || instant(lastWetAt) > instant(lastWateredAt))

    /** The local date the plant wants water, or null when nothing was logged. */
    fun due(lastWateredAt: String?, lastWetAt: String?, intervalDays: Int): LocalDate? {
        val next = lastWateredAt?.let { LocalTime.dateOf(it).plusDays(intervalDays.toLong()) }
        val again = lastWetAt?.takeIf { wetSince(lastWateredAt, it) }?.let { LocalTime.dateOf(it).plusDays(WET_DAYS) }
        return listOfNotNull(next, again).maxOrNull()
    }

    private class Cycle(val length: Int, val wet: List<Int>)

    /**
     * A longer rhythm after "still wet" twice in a row when water was due, a shorter one after watering clearly early twice in
     * a row. [since] is when the user last chose or kept a rhythm.
     */
    fun offer(events: List<CareEventRow>, intervalDays: Int, since: String?): RhythmOffer? {
        val from = since?.let(::instant)
        val log = events.filter { it.type == "watered" || it.type == "soil_wet" }
            .filter { from == null || instant(it.occurredAt) > from }.sortedBy { instant(it.occurredAt) }

        // Per watering: the days until the next one, and after how many days the soil was still wet.
        val cycles = mutableListOf<Cycle>()
        var start: Long? = null
        var wet = mutableListOf<Int>()
        for (e in log) {
            val day = LocalTime.dateOf(e.occurredAt).toEpochDay()
            val days = start?.let { (day - it).toInt() }
            if (e.type == "watered") {
                if (days == 0) continue
                if (days != null) cycles += Cycle(days, wet)
                start = day
                wet = mutableListOf()
            } else if (days != null && days >= intervalDays && days !in wet) {
                wet += days
            }
        }

        val stillWet = wet + cycles.takeLastWhile { it.wet.isNotEmpty() }.flatMap { it.wet }
        if (stillWet.size >= 2) {
            val longer = maxOf((intervalDays * 12 + 5) / 10, intervalDays + 1, stillWet.max())
            return RhythmOffer(true, minOf(longer, intervalDays * 2))
        }

        // From every other day it does not get shorter.
        val early = cycles.takeLast(2)
        if (intervalDays > 2 && early.size == 2 && wet.isEmpty() && early.all { it.wet.isEmpty() && it.length * 5 <= intervalDays * 4 }) {
            return RhythmOffer(false, maxOf(2, (early.sumOf { it.length } + 1) / 2))
        }
        return null
    }

    private fun instant(at: String) = OffsetDateTime.parse(at).toInstant()
}
