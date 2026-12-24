package nl.redjeplant.core.draw

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// What makes a pot somebody: its face, the legs of the plant that sits in it, and what it does when it is looked after.
// A port of apps/web/src/lib/draw/life.ts that writes the same SVG text; keep the two in step (shared/drawings/README.md).

/** What happens to a plant while people watch, by the care event that was logged, and how long it takes. */
enum class Act(val milliseconds: Int, internal val happy: Int) {
    watered(4000, 2100), fertilised(4000, 2100), repotted(7200, 5300), pruned(5200, 3500), pest_treated(4600, 2800);

    companion object {
        fun of(careEvent: String): Act? = entries.find { it.name == careEvent }

        /** How much larger the pot is after repotting. */
        const val NEW_POT = 1.16
    }
}

/** A moment of an [act]: [ms] milliseconds after it started. */
data class Moment(val act: Act, val ms: Double)

/** `SAD` is thirsty, `UPSET` does not want to be up in the air. */
internal enum class Mood { SMILE, SAD, UPSET, GRIN }

/** A leg from the hip: degrees of the thigh, and of the shin from there. Positive is to the left. */
data class Leg(val thigh: Double, val shin: Double)

/** Both legs, the left one first. */
data class Legs(val left: Leg, val right: Leg) {
    companion object {
        /** When nothing happens: a little apart. */
        val REST = Legs(Leg(13.0, -9.0), Leg(-13.0, 9.0))
    }
}

/** Where the legs come out of the pot. */
class Seat(val y: Double, val apart: Double, val size: Double)

internal class Pose(
    val mood: Mood,
    val legs: Legs,
    /** Where the eyes look: -1 to 1. */
    val lookX: Double = 0.0,
    val lookY: Double = 0.0,
    /** 1 when the legs stick out of the pot, 0 when they are pulled in. */
    val out: Double = 1.0,
    /** How far the plant is out of its pot, and how it swings there. */
    val lift: Double = 0.0,
    val swing: Double = 0.0,
    /** The leaves: how they lean, and how high they stand. */
    val lean: Double = 0.0,
    val stretch: Double = 1.0,
    /** The old pot goes to 0, then the new one comes from 0. */
    val pot: Double = 1.0,
    val renewed: Boolean = false,
    /** 0 is the place of the plant in the old pot, 1 in the new one. */
    val settled: Double = 0.0,
)

/** From 0 to 1 between two times, slow at both ends. */
private fun between(ms: Double, from: Double, to: Double): Double {
    val t = min(1.0, max(0.0, (ms - from) / (to - from)))
    return t * t * (3 - 2 * t)
}

private fun between(ms: Double, from: Int, to: Int) = between(ms, from.toDouble(), to.toDouble())

/** From 0 to 1 and back, with a while at 1. */
private fun during(ms: Double, from: Int, to: Int, edge: Int) = between(ms, from, from + edge) * (1 - between(ms, to - edge, to))

/** Swings to and fro: [per] times a second. */
private fun wave(ms: Double, per: Double) = sin((ms / 1000) * per * 2 * Math.PI)

/** From 0 to 1, a little over it, and back to 1. */
private fun spring(ms: Double, from: Int, to: Int): Double {
    val t = min(1.0, max(0.0, (ms - from) / (to - from)))
    return if (t == 0.0 || t == 1.0) t else 1 - cos(t * 9.5) * ((1 - t) * (1 - t))
}

/** How much of its thirst a plant still has: water makes it stand up. */
internal fun Moment.thirstLeft(): Double = if (act == Act.watered) 1 - between(ms, 1200, 2500) else 1.0

internal fun Moment.pose(): Pose {
    val end = act.milliseconds
    val joy = during(ms, act.happy, end, 300)
    val kick = wave(ms, 2.6) * 34 * joy
    fun legs(thigh: Double, shin: Double, both: Double = 0.0) = Legs(
        Leg(Legs.REST.left.thigh + both + thigh, Legs.REST.left.shin + shin), Leg(Legs.REST.right.thigh - both + thigh, Legs.REST.right.shin + shin),
    )
    val glad = if (ms >= act.happy && ms < end - 250) Mood.GRIN else Mood.SMILE
    return when (act) {
        // It sees the can coming.
        Act.watered, Act.fertilised -> Pose(
            mood = if (ms < 1500) Mood.SAD else glad, legs = legs(kick, -kick * 0.7, 10 * joy),
            lean = wave(ms, 2.6) * 2.4 * joy, stretch = 1 + 0.025 * abs(wave(ms, 2.6)) * joy,
        )
        Act.pest_treated -> {
            val shake = during(ms, 350, 2500, 250)
            Pose(
                mood = if (ms < 2500) Mood.UPSET else glad, legs = legs(kick - wave(ms, 5.0) * 20 * shake, wave(ms, 5.0) * 16 * shake, 10 * joy),
                lean = wave(ms, 5.0) * 11 * shake + wave(ms, 2.6) * 2.4 * joy, stretch = 1 - 0.05 * abs(wave(ms, 5.0)) * shake,
            )
        }
        Act.pruned -> {
            val cut = between(ms, 900, 3000)
            val fluff = spring(ms, 3300, 4200)
            Pose(
                mood = glad, legs = legs(kick + wave(ms, 0.9) * 9 * (1 - joy), -kick * 0.7, 10 * joy),
                lookX = if (ms >= 700 && ms < 3200) max(-1.0, min(1.0, 1 - ((ms - 800) / 2100) * 2)) else 0.0, lookY = -1 * during(ms, 500, 3500, 200),
                lean = wave(ms, 2.6) * 4.5 * joy, stretch = 1 - 0.1 * cut + 0.1 * fluff,
            )
        }
        Act.repotted -> {
            val up = between(ms, 500, 1300)
            val down = between(ms, 3500, 4100)
            val air = during(ms, 700, 4000, 350)
            val kicking = wave(ms, 3.4) * 46 * air
            val landing = during(ms, 4050, 4400, 140)
            Pose(
                mood = if (ms > 350 && ms < 4250) Mood.UPSET else glad,
                // In the air every leg goes its own way.
                legs = if (air > 0) {
                    Legs(
                        Leg(12 + kicking, -14 - wave(ms + 90, 3.4) * 40 * air),
                        Leg(-12 + wave(ms + 40, 3.4) * 46 * air, 14 - wave(ms + 130, 3.4) * 40 * air),
                    )
                } else {
                    legs(kick, -kick * 0.7, 10 * joy)
                },
                // Afterwards it looks around: left, right, and then it likes it.
                lookX = -during(ms, 4450, 4900, 130) + during(ms, 4870, 5320, 130),
                out = if (ms < 2500) 1 - between(ms, 250, 500) else spring(ms, 4150, 4600),
                lift = up * (1 - down), swing = wave(ms, 0.9) * 7 * air, lean = wave(ms, 1.8) * 3 * air + wave(ms, 2.6) * 2.4 * joy,
                stretch = 1 - 0.07 * landing, pot = if (ms < 2350) 1 - between(ms, 1650, 2000) else spring(ms, 2350, 3000),
                renewed = ms >= 2350, settled = down,
            )
        }
    }
}

private fun line(d: String, colour: String, width: String) =
    "<path d=\"$d\" stroke=\"$colour\" stroke-width=\"$width\" stroke-linecap=\"round\" fill=\"none\"/>"

/** A face around its middle, on a pot of 112 wide. */
internal fun face(mood: Mood, ink: String, lookX: Double = 0.0, lookY: Double = 0.0): String {
    fun eye(x: Int) = "<circle cx=\"${n(x + lookX * 8)}\" cy=\"${n(-4 + lookY * 6)}\" r=\"4.6\" fill=\"$ink\"/>"
    return when (mood) {
        Mood.SMILE -> eye(-17) + eye(17) + line("M${n(-10 + lookX * 5)} 8q10 11 20 0", ink, "4.5")
        Mood.SAD -> line("M-22 -4q5 5 10 0M12 -4q5 5 10 0", ink, "4") + line("M-9 17q9 -9 18 0", ink, "4.5")
        Mood.UPSET -> eye(-17) + eye(17) + line("M-25 -12L-13 -17M25 -12L13 -17", ink, "3.6") + line("M-12 20q12 -15 24 0", ink, "4.8")
        Mood.GRIN -> line("M-23 -3q6 -9 12 0M11 -3q6 -9 12 0", ink, "4.4") +
            "<path d=\"M-13 6H13Q12 21 0 21Q-12 21 -13 6z\" fill=\"$ink\" stroke=\"$ink\" stroke-width=\"3\" stroke-linejoin=\"round\"/><path d=\"M-6 17Q0 11 6 17Q0 21 -6 17z\" fill=\"#FF8A8A\"/>"
    }
}

private const val SKIN = "#3FB673"
private const val FOOT = "#2B9A5E"

/** Both legs, sticking out of the pot at this seat. */
fun Seat.legs(pose: Legs, out: Double = 1.0): String {
    fun one(side: Int, leg: Leg) =
        "<g transform=\"translate(${n(150 + side * apart)} ${n(y)})scale(${n3(size * min(1.0, 0.4 + out))} ${n3(size * out)})\">" +
            "<g class=\"thigh\" transform=\"rotate(${n(leg.thigh)})\">${line("M0 0V14", SKIN, "8")}" +
            "<g class=\"shin\" transform=\"translate(0 14)rotate(${n(leg.shin)})\">${line("M0 0V14", SKIN, "8")}" +
            "<ellipse cx=\"${side * 4}\" cy=\"17\" rx=\"9\" ry=\"6\" fill=\"$FOOT\"/></g></g></g>"
    return if (out > 0) "<g class=\"legs\">${one(-1, pose.left)}${one(1, pose.right)}</g>" else ""
}

/** The roots with the soil around them, from the middle of its top. It is as deep as 54. */
internal val ROOTS = "<path d=\"M-41 -6H41C43 24 26 54 0 55C-26 54 -43 24 -41 -6z\" fill=\"#7A4A30\"/>" +
    line("M-31 8q4 14 -2 24M30 4q-6 12 2 26M-14 40q8 2 10 12M17 38q-8 4 -6 12", "#A06A48", "3.4")

/** Where things are on the drawing, for what happens around it. */
internal class Place(
    /** The top of the pot, and the middle of its face. */
    val top: Double,
    val face: Double,
    /** Size of the pot; 1 is 112 wide. */
    val size: Double,
    /** Leaves to sit on, and places to cut from left to right. */
    val leaves: List<Spot>,
    val ends: List<Spot>,
)

private const val X = 150.0

private fun at(x: Double, y: Double, turn: Double, size: Double, inner: String) =
    "<g transform=\"translate(${n(x)} ${n(y)})rotate(${n(turn)})scale(${n3(size)})\">$inner</g>"

/** Little stars that fly from the face. */
private fun stars(ms: Double, from: Int, to: Int, place: Place) = buildString {
    var k = 0
    while (from + k * 80 < to - 700) {
        val t = (ms - from - k * 80) / 950
        if (t > 0 && t < 1) {
            val a = rad(((k * 137) % 230) - 205.0)
            val far = 34 * place.size + 92 * (1 - (1 - t) * (1 - t))
            append(
                at(
                    X + cos(a) * far, place.face + sin(a) * far + 26 * t * t, k * 40 + t * 120, sin(Math.PI * t) * (if (k % 3 != 0) 0.75 else 1.1),
                    "<path d=\"M0 -17L4.7 -5.6L17 -5L7.4 2.8L10.6 15L0 8.2L-10.6 15L-7.4 2.8L-17 -5L-4.7 -5.6z\" fill=\"#FFC933\" stroke=\"#F5A300\" stroke-width=\"3\" stroke-linejoin=\"round\"/>",
                ),
            )
        }
        k++
    }
}

// The end of the spout is at (0, 0), so that the water starts there.
private const val CAN = "<g transform=\"translate(104 4)\"><path d=\"M26 -20C62 -34 64 30 26 26\" fill=\"none\" stroke=\"#C93A1B\" stroke-width=\"9\" stroke-linecap=\"round\"/>" +
    "<path d=\"M-28 22L-84 -14\" stroke=\"#C93A1B\" stroke-width=\"12\"/>" +
    "<path d=\"M-100 -9L-84 -29L-76 -23L-92 -2z\" fill=\"#FF5A36\" stroke=\"#FF5A36\" stroke-width=\"4\" stroke-linejoin=\"round\"/>" +
    "<path d=\"M-32 -26H32L28 36Q27 42 21 42H-21Q-27 42 -28 36z\" fill=\"#FF5A36\"/>" +
    "<ellipse cx=\"0\" cy=\"-26\" rx=\"32\" ry=\"7\" fill=\"#7E1F0C\"/></g>"
private const val BOTTLE = "<g transform=\"translate(50 0)\"><path d=\"M-30 -13H-44Q-49 -13 -49 -8V8Q-49 13 -44 13H-30z\" fill=\"#17603B\"/>" +
    "<path d=\"M-32 -12Q-18 -13 -12 -27Q-10 -31 -5 -31H46Q54 -31 54 -23V23Q54 31 46 31H-5Q-10 31 -12 27Q-18 13 -32 12z\" fill=\"#F5A300\"/>" +
    "<rect x=\"2\" y=\"-31\" width=\"36\" height=\"62\" fill=\"#FFF3E0\"/><path d=\"M20 18C6 10 6 -8 20 -18C34 -8 34 10 20 18z\" fill=\"#1F8451\"/>" +
    "<path d=\"M20 16V-8\" stroke=\"#F5A300\" stroke-width=\"3\" stroke-linecap=\"round\"/></g>"

/** Something is poured into the pot from the right. */
private fun pour(ms: Double, food: Boolean, place: Place) = buildString {
    val top = place.top
    val here = between(ms, 0, 600) * (1 - between(ms, 2900, 3500))
    val tilt = between(ms, 500, 950) * (1 - between(ms, 2500, 2850))
    val x = (if (food) 212 else 205) + (1 - here) * 120
    val y = top - 74 - (1 - here) * 70
    val from = 900
    val gap = if (food) 55 else 28
    // Drops one after the other, so close that water is a stream. Food falls in grains.
    var k = 0
    while (from + k * gap < 2600) {
        val t = (ms - from - k * gap) / 420
        if (t > 0 && t < 1) {
            val px = x - 2 - 40 * t + (if (food) ((k * 7) % 11) - 5 else 0)
            val py = y + 4 + (top - y - 2) * (0.25 * t + 0.75 * t * t)
            append(
                if (food) {
                    "<circle cx=\"${n(px)}\" cy=\"${n(py)}\" r=\"${if (k % 2 != 0) 5.4 else 4.2}\" fill=\"${if (k % 3 != 0) "#FFC933" else "#FF7A29"}\"/>"
                } else {
                    "<circle cx=\"${n(px)}\" cy=\"${n(py)}\" r=\"${n(6 - 1.6 * t)}\" fill=\"#4FA8F0\"/>"
                },
            )
        }
        k++
    }
    if (!food) for (j in 0 until 9) {
        val t = (ms - from - 420 - j * 170) / 380
        if (t <= 0 || t >= 1) continue
        append(
            "<circle cx=\"${n(x - 42 + (if (j % 2 != 0) 1 else -1) * (6 + 22 * t))}\" cy=\"${n(top - 2 - 60 * t * (1 - t) + 10 * t * t)}\"" +
                " r=\"${n(3.6 * (1 - t * 0.6))}\" fill=\"#8CCBFA\"/>",
        )
    }
    if (here > 0) append(at(x, y, if (food) tilt * -48 else 12 - tilt * 44, min(1.0, 0.3 + here), if (food) BOTTLE else CAN))
}

/** Small spots on the leaves that are shaken off and fall away. */
private fun bugs(ms: Double, place: Place, lean: Double) = buildString {
    val leaves = place.leaves
    if (leaves.isEmpty()) return@buildString
    for (k in 0 until 18) {
        val leaf = leaves[(k * 7) % leaves.size]
        val x = leaf.x + ((k * 13) % 17) - 8
        val y = leaf.y + ((k * 5) % 13) - 6
        val t = (ms - 650 - k * 85) / 1000
        val a = rad(lean)
        val side = if (k % 2 != 0) 1 else -1
        val p = if (t <= 0) {
            Spot(X + (x - X) * cos(a) - (y - place.top) * sin(a), place.top + (x - X) * sin(a) + (y - place.top) * cos(a))
        } else {
            Spot(x + side * (70 + ((k * 31) % 60)) * t, y - 150 * t + 420 * t * t)
        }
        if (p.y > 456) continue
        append(
            at(
                p.x, p.y, if (t <= 0) k * 50.0 else k * 50 + side * 500 * t, between(ms, 0, 300),
                "<path d=\"M-6 -4L6 4M-6 4L6 -4M0 -6V6\" stroke=\"#5A3420\" stroke-width=\"1.8\" stroke-linecap=\"round\"/><ellipse cx=\"0\" cy=\"0\" rx=\"4.6\" ry=\"3.8\" fill=\"#8A4B12\"/>",
            ),
        )
    }
}

/** Shoots that stick out are cut off one by one, from right to left. */
private fun haircut(ms: Double, place: Place) = buildString {
    val shoots = place.ends.reversed()
    val step = 520
    shoots.forEachIndexed { k, end ->
        val cut = 1000 + k * step
        val t = max(0.0, (ms - cut) / 1000)
        val y = end.y + 24 * t * -1 + 430 * t * t
        if (y > 456) return@forEachIndexed
        val turn = (end.x - X) * 0.35 + (if (k % 2 != 0) -1 else 1) * 260 * t
        append(
            at(
                end.x + (if (k % 2 != 0) -34 else 34) * t, y, turn, between(ms, 0, 450) * 1.15,
                "<path d=\"M0 6C-3 -8 3 -18 0 -32\" stroke=\"#78AB35\" stroke-width=\"4\" stroke-linecap=\"round\" fill=\"none\"/>" +
                    "<path d=\"M0 -26C-15 -32 -15 -48 0 -58C15 -48 15 -32 0 -26z\" fill=\"#A9D45C\"/><path d=\"M0 -12C8 -22 20 -22 26 -18C20 -8 10 -6 0 -12z\" fill=\"#8FC043\"/>",
            ),
        )
        // Snippets fly from the scissors.
        for (j in 0 until 3) {
            val s = (ms - cut) / 700
            if (s > 0 && s < 1) {
                append(at(end.x + (j - 1) * 46 * s, end.y - 50 * s + 190 * s * s, j * 70 + 300 * s, 1 - s * 0.4, "<path d=\"M-6 0Q0 -6 6 0Q0 6 -6 0z\" fill=\"#8FC043\"/>"))
            }
        }
    }
    // The scissors go from one shoot to the next, and close there.
    val here = between(ms, 350, 850) * (1 - between(ms, 3000, 3500))
    if (here <= 0 || shoots.isEmpty()) return@buildString
    val path = max(0.0, min(shoots.size - 1.0, (ms - 1000) / step))
    val i = max(0, min(shoots.size - 2, floor(path).toInt()))
    val a = shoots[i]
    val b = shoots.getOrNull(i + 1) ?: shoots[0]
    val k = between(path - i, 0.25, 1.0)
    val closing = abs(cos((path % 1) * Math.PI))
    val beat = if (ms < 1000) 1.0 else if (ms > 1000 + (shoots.size - 1) * step + 200) 0.4 else if (closing < 0.5) 1.0 else 1 - closing
    val open = 6 + 24 * beat
    fun blade(s: Int) = "<g transform=\"rotate(${n(s * open)})\"><path d=\"M0 0L-52 ${-4 * s}Q-30 ${7 * s} 0 ${7 * s}z\" fill=\"#C9D3E0\"/>" +
        "<path d=\"M0 0L-52 ${-4 * s}L0 ${-3 * s}z\" fill=\"#8FA0B8\"/><path d=\"M0 0L22 ${-9 * s}\" stroke=\"#F0442E\" stroke-width=\"8\" stroke-linecap=\"round\"/>" +
        "<ellipse cx=\"38\" cy=\"${-15 * s}\" rx=\"16\" ry=\"11\" fill=\"none\" stroke=\"#F0442E\" stroke-width=\"8\"/></g>"
    append(
        at(
            a.x + (b.x - a.x) * k + 34 + (1 - here) * 130, a.y + (b.y - a.y) * k - 4 - (1 - here) * 60, 8.0, 0.95,
            "${blade(1)}${blade(-1)}<circle cx=\"0\" cy=\"0\" r=\"4\" fill=\"#5A6A80\"/>",
        ),
    )
}

/** On a photo nobody knows where the leaves and the pot are: this is where they usually are. */
private val ON_PHOTO = Place(
    top = 270.0, face = 330.0, size = 1.0, ends = listOf(Spot(78.0, 110.0), Spot(126.0, 62.0), Spot(176.0, 58.0), Spot(224.0, 104.0)),
    leaves = List(16) { k -> Spot(150 + cos(k * 2.4) * 22 * sqrt(k.toDouble()), 160 + sin(k * 2.4) * 24 * sqrt(k.toDouble())) },
)

/** What happens in front of a photo, and how the photo itself moves (in units of the drawing). */
class PhotoMoment(val scene: String, val up: Double, val turn: Double, val stretch: Double)

/** The same for a plant that is shown as a photo. */
fun Moment.onPhoto(): PhotoMoment = pose().let { PhotoMoment(around(ON_PHOTO), it.lift * 44, it.swing + it.lean * 0.6, it.stretch) }

/** What happens in front of the plant. */
internal fun Moment.around(place: Place): String {
    val joy = if (ms > act.happy) stars(ms, act.happy, act.milliseconds, place) else ""
    return when (act) {
        Act.watered -> pour(ms, false, place)
        Act.fertilised -> pour(ms, true, place)
        Act.pest_treated -> bugs(ms, place, pose().lean)
        Act.pruned -> haircut(ms, place)
        Act.repotted -> ""
    } + joy
}
