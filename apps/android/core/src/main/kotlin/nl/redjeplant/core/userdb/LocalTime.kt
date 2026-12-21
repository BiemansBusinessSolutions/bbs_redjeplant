package nl.redjeplant.core.userdb

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Timestamps per shared/user-db/README.md: record timestamps are UTC with milliseconds; moments the user
 * experienced keep the local offset of that moment and are never converted to UTC.
 */
object LocalTime {
    private val UTC_MILLIS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
    private val LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")

    /** `2026-12-15T10:33:00.000Z` */
    fun utc(instant: Instant): String = UTC_MILLIS.format(instant.atOffset(ZoneOffset.UTC))

    /** `2026-01-30T00:30:00+01:00`: the wall-clock time in [zone] with that moment's offset. */
    fun local(instant: Instant, zone: ZoneId): String = LOCAL.format(instant.atZone(zone).truncatedTo(ChronoUnit.SECONDS))

    /** The local date of a stored moment: its first 10 characters, as written. */
    fun dateOf(occurredAt: String): LocalDate = LocalDate.parse(occurredAt.substring(0, 10))

    /** The wall-clock date and time as written, ignoring the offset (to show what the user experienced). */
    fun asWritten(occurredAt: String): java.time.LocalDateTime = OffsetDateTime.parse(occurredAt).toLocalDateTime()
}
