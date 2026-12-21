package nl.redjeplant.core.userdb

/**
 * The hybrid logical clock behind each record's `hlc` (shared/ids/SPEC.md):
 * `<unix_ms 13 digits>-<counter 4 hex>-<device id>`, strictly increasing per device, also across restarts.
 * A port of apps/web/src/lib/userdb/ids.ts.
 */
class HlcClock(private val deviceId: String, last: String? = null, private val now: () -> Long = System::currentTimeMillis) {
    private var ms = 0L
    private var counter = -1

    init {
        if (last != null) parse(last).let { (m, c) -> ms = m; counter = c }
    }

    /** Moves the clock up to [hlc] (e.g. after an import), so the next tick sorts above it. */
    fun observe(hlc: String) {
        val (m, c) = parse(hlc)
        if (m > ms || (m == ms && c > counter)) {
            ms = m
            counter = c
        }
    }

    fun tick(): String {
        val t = now()
        when {
            t > ms -> { ms = t; counter = 0 }
            counter >= 0xffff -> { ms += 1; counter = 0 }
            else -> counter += 1
        }
        return "%013d-%04x-%s".format(ms, counter, deviceId)
    }

    private fun parse(hlc: String): Pair<Long, Int> {
        val parts = hlc.split('-')
        return parts[0].toLong() to parts.getOrElse(1) { "0" }.toInt(16)
    }
}
