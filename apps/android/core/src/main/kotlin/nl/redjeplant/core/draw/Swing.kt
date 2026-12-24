package nl.redjeplant.core.draw

import kotlin.math.abs
import kotlin.math.min

/**
 * One pair of legs on springs: they swing along when somebody scrolls, like those of children on a swing. A port of
 * apps/web/src/lib/draw/swing.ts. [pace] is how fast they swing; [side] is 1 or -1: which way they go first.
 */
class Swing(private val pace: Double, private val side: Int) {
    /** How far the legs are apart and how far they both hang to one side, in degrees, and how fast that changes. */
    private var open = 0.0
    private var opening = 0.0
    private var aside = 0.0
    private var going = 0.0

    /** [speed]: how fast the page goes up, in dp per second. When it comes down the legs fly up. */
    fun step(speed: Double, seconds: Double) {
        val wide = if (speed < 0) min(80.0, -speed / 22) else min(34.0, speed / 50)
        val far = side * (speed / 45).coerceIn(-40.0, 40.0)
        val k = pace * pace
        val brake = 0.26 * pace
        var left = seconds
        while (left > 0) {
            val dt = min(left, 1.0 / 120)
            opening += (k * (wide - open) - brake * opening) * dt
            open += opening * dt
            going += (k * (far - aside) - brake * going) * dt
            aside += going * dt
            left -= 1.0 / 120
        }
    }

    val still: Boolean get() = abs(open) + abs(aside) < 0.4 && abs(opening) + abs(going) < 4

    val legs: Legs
        get() {
            val apart = open.coerceIn(-22.0, 112.0)
            // The feet come after.
            val shins = (opening * 0.06).coerceIn(-65.0, 65.0)
            val both = (going * 0.06).coerceIn(-45.0, 45.0)
            val (left, right) = Legs.REST
            return Legs(Leg(left.thigh + apart + aside, left.shin - shins - both), Leg(right.thigh - apart + aside, right.shin + shins - both))
        }

    companion object {
        /** Not all in step. */
        fun pairs() = listOf(Swing(13.0, 1), Swing(15.0, -1), Swing(11.5, -1), Swing(14.0, 1))
    }
}
