package nl.redjeplant.core.check

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

// What earlier plant checks and the care log mean for the next check. The rules are in shared/user-db/README.md (Plant
// checks); the vectors in shared/conformance/checks/ hold for every app. A port of apps/web/src/lib/check/history.ts.

/** What was advised: a [ResultKind] by name, or [CHANGED] or [NOTHING_LEFT]; [causes] has the likeliest first. */
data class Advised(val result: String, val causes: List<String>) {
    companion object {
        const val CHANGED = "changed"
        const val NOTHING_LEFT = "nothing_left"
    }
}

/** How it went after the advice. */
enum class Outcome { better, same, unknown }

/** An answer to a question; both are names from the plant DB. */
data class Answer(val question: String, val answer: String)

data class PastCheck(
    val id: String,
    val symptom: String,
    val answers: List<Answer>,
    val advised: Advised,
    /** With the local offset; the first ten characters are the user's date. */
    val occurredAt: String,
    /** Null as long as nobody asked. */
    val outcome: Outcome?,
    val plantId: String,
)

object CheckHistory {
    private const val ASK_AFTER = 14L
    private const val ASK_UNTIL = 60L
    private const val COUNTS_FOR = 120L
    private const val MOVED_FOR = 21L

    /** Answers that show a cause itself: with one of these it is still there, also when the advice did not help. */
    private val SEEN = mapOf(
        "too_wet" to setOf(Answer("soil", "wet"), Answer("touch", "mushy"), Answer("roots", "mushy")),
        "too_dry" to setOf(Answer("soil", "dry"), Answer("touch", "wrinkled"), Answer("roots", "silver")),
        "too_dark" to setOf(Answer("light", "dark")),
        "too_sunny" to setOf(Answer("light", "sun")),
        "spider_mites" to setOf(Answer("pest", "web"), Answer("pest_kind", "web")),
        "sap_pests" to setOf(Answer("pest", "sticky")),
        "mealybugs" to setOf(Answer("pest_kind", "fluff")),
        "scale" to setOf(Answer("pest_kind", "bumps")),
        "aphids" to setOf(Answer("pest_kind", "lice")),
        "fungus_gnats" to setOf(Answer("pest_kind", "flies")),
        "box_moth" to setOf(Answer("pest_kind", "caterpillars"), Answer("caterpillars", "yes")),
        "eaten" to setOf(Answer("pest_kind", "holes"), Answer("spot_look", "holes")),
    )
    private val LIGHT = mapOf("full_sun" to "sun", "bright_indirect" to "bright", "partial_shade" to "half", "shade" to "dark")

    private fun daysSince(at: String, today: LocalDate) = ChronoUnit.DAYS.between(LocalDate.parse(at.take(10)), today)

    /** The advice for this result, now that some causes were tried and did not help. */
    fun review(result: Advised, symptom: String, answers: List<Answer>, past: List<PastCheck>, today: LocalDate): Advised {
        val tried = past
            .filter { it.symptom == symptom && it.outcome == Outcome.same && daysSince(it.occurredAt, today) <= COUNTS_FOR }
            // Of two causes, the advice was to start with the first.
            .flatMap { if (it.advised.result == ResultKind.two.name) it.advised.causes.take(1) else it.advised.causes }
            .filter { cause -> SEEN[cause].orEmpty().none { it in answers } }
            .toSet()
        val left = result.causes - tried
        val named = if (result.result == ResultKind.one.name) 1 else result.causes.size
        return when {
            result.result == ResultKind.feel_soil_first.name -> result.copy(causes = left)
            result.causes.take(named).none { it in tried } -> result.copy(causes = result.causes.take(named))
            left.isNotEmpty() -> Advised(Advised.CHANGED, left.take(named))
            else -> Advised(Advised.NOTHING_LEFT, emptyList())
        }
    }

    /** Answers that the app has already, per question. [events] are the types and moments of the care log. */
    fun known(light: String?, events: List<Pair<String, String>>, today: LocalDate): Map<String, String> {
        fun within(days: Long, vararg types: String) = events.any { (type, at) -> type in types && daysSince(at, today) <= days }
        val season = LocalDate.of(if (today.monthValue < 4) today.year - 1 else today.year, 4, 1)
        return buildMap {
            LIGHT[light]?.let { put("light", it) }
            if (within(MOVED_FOR, "moved", "repotted")) put("change", "moved")
            // Fresh soil counts as food.
            if (within(ChronoUnit.DAYS.between(season, today), "fertilised", "repotted")) put("fed", "season")
            if (within(0, "soil_wet")) put("soil", "wet")
        }
    }

    /** The last check, when it is time to ask how it went. */
    fun followUp(past: List<PastCheck>, today: LocalDate): PastCheck? =
        past.maxByOrNull { OffsetDateTime.parse(it.occurredAt).toInstant() }?.takeIf {
            it.outcome == null && it.advised.causes.isNotEmpty() && it.advised.result != ResultKind.feel_soil_first.name &&
                daysSince(it.occurredAt, today) in ASK_AFTER..ASK_UNTIL
        }
}
