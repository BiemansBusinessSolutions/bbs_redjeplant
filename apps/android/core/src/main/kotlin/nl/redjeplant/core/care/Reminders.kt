package nl.redjeplant.core.care

import nl.redjeplant.core.plantdb.CareProfile
import nl.redjeplant.core.userdb.PlantLook
import nl.redjeplant.core.userdb.PlantRow
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.ReminderRow
import java.time.LocalDate
import java.time.LocalTime as TimeOfDay
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** What is due and the suggested interval (shared/user-db/README.md, Reminders). */
object Reminders {
    /** The suggested interval in days for this species, or null when the profile gives none. */
    fun suggestInterval(kind: ReminderKind, profile: CareProfile?): Int? = when {
        profile == null -> null
        kind == ReminderKind.water -> Watering.baseDays(profile.waterNeed)
        kind == ReminderKind.fertilise -> profile.fertilizeWeeks?.let { it * 7 }
        else -> profile.repotIntervalMonths * 30
    }

    private fun suggestion(kind: ReminderKind, profile: CareProfile?, look: PlantLook): Int? =
        if (kind == ReminderKind.water && profile != null) Watering.suggest(profile.waterNeed, look).days else suggestInterval(kind, profile)

    /**
     * The days of each of the [reminders] once [plant], until now of the species of [was], is of the species of [now]: a suggestion
     * follows the species, a choice of the user stays (shared/user-db/README.md, Another species). [look] is how the plant looks now.
     */
    fun afterSpecies(plant: PlantRow, was: CareProfile?, reminders: List<ReminderRow>, now: CareProfile?, look: PlantLook): Map<ReminderKind, Int> =
        reminders.associate { (_, _, kind, days) ->
            val chosen = days != suggestion(kind, was, plant.look) || (kind == ReminderKind.water && plant.waterIntervalDays != null)
            kind to if (chosen) days else suggestion(kind, now, look) ?: days
        }

    /** Reminders due on or before [today]. */
    fun due(reminders: List<ReminderRow>, today: LocalDate): List<ReminderRow> = reminders.filter { it.nextDueAt <= today }

    /** The first moment after [now] at which it is [at] on the user's clock. */
    fun nextCheck(now: ZonedDateTime, at: TimeOfDay): ZonedDateTime {
        val today = now.toLocalDate().atTime(at).atZone(now.zone)
        return if (today > now) today else now.toLocalDate().plusDays(1).atTime(at).atZone(now.zone)
    }
}

/**
 * When a plant wants water again. The rhythm is the owner's water reminder, or the rhythm they chose, or else what we
 * suggest for this plant. It is an estimate: the soil decides.
 *
 * @property days days until it wants water: 0 is today, negative is late, null is unknown.
 * @property wet the soil was still wet; in [days] the user feels it again.
 * @property droop for the drawing: 0 is upright, 1 hangs over the edge of the pot.
 */
data class Thirst(val days: Int?, val droop: Double, val wet: Boolean = false) {
    /** Whether it wants water today, or already did. */
    val now: Boolean get() = days != null && days <= 0

    companion object {
        /** A port of apps/web/src/lib/plants/thirst.ts; keep the two in step. */
        fun of(plant: PlantRow, profile: CareProfile?, reminder: ReminderRow?, today: LocalDate): Thirst {
            val interval = interval(plant, profile, reminder)
            val due = reminder?.nextDueAt ?: interval?.let { Watering.due(plant.lastWateredAt, plant.lastWetAt, it) } ?: return Thirst(null, 0.0)
            val days = ChronoUnit.DAYS.between(today, due).toInt()
            if (days > 0) return Thirst(days, 0.0, Watering.wetSince(plant.lastWateredAt, plant.lastWetAt))
            // Due today: it starts to hang. One interval late: as far as it goes.
            return Thirst(days, minOf(0.85, 0.4 + 0.45 * -days / (interval ?: 7)))
        }

        /** The days between waterings that count for this plant, or null when there is nothing to go by. */
        fun interval(plant: PlantRow, profile: CareProfile?, reminder: ReminderRow?): Int? =
            reminder?.intervalDays ?: plant.waterIntervalDays ?: profile?.let { Watering.suggest(it.waterNeed, plant.look).days }
    }
}
