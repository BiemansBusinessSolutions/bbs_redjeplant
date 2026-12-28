package nl.redjeplant.core.userdb

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.Base64

/**
 * The rows that go between devices (shared/user-db/README.md, Rows from another device), and a strict check of them. They are
 * untrusted: every value is checked before anything is written. A port of apps/web/src/lib/userdb/rows.ts; keep the two in step.
 */
internal object Rows {
    private const val MAX_TEXT = 2000
    private const val MAX_INTERVAL = 36_500L

    private val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val UTC = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{1,9})?Z")
    private val LOCAL = Regex("[0-9]{4}-[01][0-9]-[0-3][0-9]T[0-2][0-9]:[0-5][0-9]:[0-5][0-9](\\.[0-9]{1,9})?(Z|[+-][0-2][0-9]:[0-5][0-9])")
    private val DATE = Regex("[0-9]{4}-[01][0-9]-[0-3][0-9]")
    private val HLC = Regex("[0-9]{13}-[0-9a-f]{4}-${UUID.pattern}")

    private val CUTOUT = Regex("[A-Za-z0-9+/]{10923}=")

    /** Checks one value (never null) and returns it as it goes into the database, or null when it is invalid. */
    fun interface Check {
        operator fun invoke(value: JsonPrimitive): Any?
    }

    class Column(val name: String, val optional: Boolean, private val check: Check) {
        fun read(value: JsonPrimitive): Any? = check(value)
    }

    private fun string(valid: (String) -> Boolean) = Check { v -> v.content.takeIf { v.isString && valid(it) } }
    private fun oneOf(vararg values: String) = string { it in values }
    private fun parses(parse: () -> Any?): Boolean = runCatching(parse).isSuccess

    private val uuid = string(UUID::matches)
    private val utc = string(UTC::matches)
    private val text = string { it.length <= MAX_TEXT }

    // The shape alone lets month 19 through, and the app would get stuck on such a date.
    private val date = string { s -> DATE.matches(s) && parses { LocalDate.parse(s) } }
    private val local = string { s -> LOCAL.matches(s) && parses { OffsetDateTime.parse(s) } }

    /** The user chose or kept a rhythm at this moment: the app compares with it, so it must exist. */
    private val realUtc = string { s -> UTC.matches(s) && LOCAL.matches(s) && parses { OffsetDateTime.parse(s) } }
    private fun intUpTo(max: Long) = Check { v -> v.longOrNull?.takeIf { !v.isString && it in 1..max } }

    /** A name from a list that may grow; an app that does not know it draws what it would without one. */
    private val name = string(Regex("[a-z0-9_]{1,40}")::matches)

    // Lists of names as the JSON text that is in the database: ["too_wet"] and [["soil","wet"]], at most 20 long.
    private const val NAME = "\"[a-z0-9_]{1,40}\""
    private fun listOfNames(item: String, needed: Boolean) = string(Regex("\\[($item(,$item){0,19})${if (needed) "" else "?"}\\]")::matches)

    /** Base64 of 8192 bytes (shared/cutout/README.md). */
    private val cutout = Check { v -> v.content.takeIf { v.isString && CUTOUT.matches(it) }?.let(Base64.getDecoder()::decode) }

    private fun needed(name: String, check: Check) = Column(name, false, check)
    private fun optional(name: String, check: Check) = Column(name, true, check)
    private val record = listOf(
        needed("created_at", utc), needed("updated_at", utc), optional("deleted_at", utc), needed("hlc", string(HLC::matches)),
    )

    /** The tables in insert order, with their columns. */
    val TABLES: Map<String, List<Column>> = linkedMapOf(
        "plant" to listOf(
            needed("id", uuid), optional("species_id", uuid), optional("nickname", text), optional("location", text),
            optional("light_at_location", oneOf("full_sun", "bright_indirect", "partial_shade", "shade")), optional("acquired_on", date),
            optional("pot_colour", name), optional("pot_shape", name), optional("pot_decoration", name), optional("pot_decoration_colour", name),
            optional("pot_diameter_cm", intUpTo(200)), optional("height_cm", intUpTo(1000)), optional("drawing", text),
            optional("water_interval_days", intUpTo(3650)), optional("rhythm_since", realUtc), optional("shown_as", name),
        ) + record,
        "care_event" to listOf(
            needed("id", uuid), needed("plant_id", uuid),
            needed("type", oneOf("watered", "soil_wet", "fertilised", "repotted", "moved", "pruned", "pest_treated", "note")),
            needed("occurred_at", local), optional("note", text),
        ) + record,
        "reminder" to listOf(
            needed("id", uuid), needed("plant_id", uuid), needed("kind", oneOf("water", "fertilise", "repot")),
            needed("interval_days", intUpTo(MAX_INTERVAL)), needed("next_due_at", date),
        ) + record,
        // Its picture travels by itself, and lives in a table of its own.
        "photo" to listOf(needed("id", uuid), needed("plant_id", uuid), needed("width", intUpTo(2048)), needed("height", intUpTo(2048)), optional("cutout", cutout)) + record,
        "observation" to listOf(
            needed("id", uuid), needed("plant_id", uuid), needed("symptoms", listOfNames(NAME, true)), needed("source", oneOf("user", "photo")),
            needed("occurred_at", local), optional("answers", listOfNames("\\[$NAME,$NAME\\]", false)), optional("result", name),
            optional("causes", listOfNames(NAME, false)), optional("outcome", oneOf("better", "same", "unknown")),
        ) + record,
    )

    /** A row from another device, in the order of the columns, and what a newer app added to it. */
    class Row(val values: List<Any?>, val extra: JsonObject)

    /** Checks one row from another device (shared/sync/SPEC.md §5). Null when a value does not pass: a newer app may know what it means. */
    fun row(table: String, row: JsonObject): Row? {
        val columns = TABLES.getValue(table)
        val values = columns.map { column ->
            when (val value = row[column.name]) {
                null, is JsonNull -> if (column.optional) null else return null
                else -> (value as? JsonPrimitive)?.let(column::read) ?: return null
            }
        }
        return Row(values, JsonObject(row - columns.map { it.name }.toSet()))
    }
}
