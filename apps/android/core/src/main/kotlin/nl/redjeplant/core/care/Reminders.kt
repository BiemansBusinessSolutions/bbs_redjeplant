package nl.redjeplant.core.care

import nl.redjeplant.core.plantdb.CareProfile
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.ReminderRow
import java.time.LocalDate
import java.time.LocalTime as TimeOfDay
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** What is due and the suggested interval (shared/user-db/README.md, Reminders). */
object Reminders {
    /** The suggested interval in days, or null when the profile gives none. */
    fun suggestInterval(kind: ReminderKind, profile: CareProfile?): Int? = when {
        profile == null -> null
        kind == ReminderKind.water -> when (profile.waterNeed) {
            "low" -> 14
            "medium" -> 7
            "high" -> 4
            else -> error("unknown water need ${profile.waterNeed}")
        }
        kind == ReminderKind.fertilise -> profile.fertilizeWeeks?.let { it * 7 }
        else -> profile.repotIntervalMonths * 30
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
 * When a plant wants water again. The rhythm is the owner's water reminder, or else the interval suggested for
 * the species. It is an estimate: the soil decides.
 *
 * @property days days until it wants water: 0 is today, negative is late, null is unknown.
 * @property droop for the drawing: 0 is upright, 1 hangs over the edge of the pot.
 */
data class Thirst(val days: Int?, val droop: Double) {
    companion object {
        /** A port of apps/web/src/lib/plants/thirst.ts; keep the two in step. */
        fun of(lastWateredAt: String?, profile: CareProfile?, reminder: ReminderRow?, today: LocalDate): Thirst {
            val interval = reminder?.intervalDays ?: Reminders.suggestInterval(ReminderKind.water, profile)
            val days = when {
                reminder != null -> daysBetween(today, reminder.nextDueAt)
                lastWateredAt != null && interval != null -> interval - daysBetween(LocalTime.dateOf(lastWateredAt), today)
                else -> null
            }
            if (days == null || days > 0) return Thirst(days, 0.0)
            // Due today: it starts to hang. One interval late: as far as it goes.
            return Thirst(days, minOf(0.85, 0.4 + 0.45 * -days / (interval ?: 7)))
        }

        private fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()
    }
}
