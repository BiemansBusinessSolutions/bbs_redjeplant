package nl.redjeplant.core.draw

import kotlin.math.abs
import kotlin.math.sign
import nl.redjeplant.core.draw.PlantDrawer.Companion.X

/** Cacti and living stones: they have a body instead of leaves, which gets thinner when it is thirsty. */
internal fun cactus(kind: String, colour: String, dark: String, thorn: String, rim: Double, droop: Double): String {
    val thin = 1 - droop * 0.16
    val body = CactusParts(colour, dark, thorn, rim, thin)
    return when (kind) {
        "ball" -> body.ball(X, rim - 66, 80)
        "column" -> body.column(X - 34, 40, 130) + body.column(X + 36, 36, 96) + body.column(X, 58, 236)
        "candle" -> body.candle()
        "star" -> body.star()
        "cluster" -> body.cluster()
        "paddles" -> body.paddles(droop)
        "stones" -> body.stones()
        else -> error("unknown cactus $kind")
    }
}

private class CactusParts(val colour: String, val dark: String, val thorn: String, val rim: Double, val thin: Double) {
    private val base = raw(rim)

    private fun thorns(d: String, c: String = thorn) =
        "<path d=\"$d\" stroke=\"$c\" stroke-width=\"2.6\" stroke-linecap=\"round\" fill=\"none\"/>"

    fun column(x: Double, w: Int, h: Int): String {
        val hw = (w / 2.0) * thin
        val ribs = StringBuilder()
        val spines = StringBuilder()
        for (u in doubleArrayOf(-0.5, 0.0, 0.5)) {
            ribs.append("M${n(x + u * hw * 1.1)} ${base}V${n(rim - h + 14 + abs(u) * 14)}")
            for (y in 16 until h - 16 step 22) spines.append("M${n(x + u * hw * 1.1 - 5)} ${n(rim - y - 4)}l5 4l5-4")
        }
        return "<path d=\"M${n(x - hw)} ${base}V${n(rim - h + hw)}a${n(hw)} ${n(hw)} 0 0 1 ${n(2 * hw)} 0V${base}z\" fill=\"$colour\"/>" +
            "<path d=\"$ribs\" stroke=\"$dark\" stroke-width=\"5\" stroke-linecap=\"round\" fill=\"none\"/>${thorns(spines.toString())}"
    }

    fun ball(cx: Double, cy: Double, r: Int): String {
        val rx = r * thin
        val ribs = StringBuilder()
        val spines = StringBuilder()
        for (u in doubleArrayOf(-0.72, -0.38, 0.0, 0.38, 0.72)) {
            ribs.append("M${n(cx)} ${n(cy - r)}Q${n(cx + u * rx * 1.9)} ${n(cy)} ${n(cx + u * rx * 0.6)} ${n(cy + r)}")
            for (v in doubleArrayOf(-0.6, -0.25, 0.1, 0.45)) {
                val x = cx + u * rx * cos(v * 1.1) * 1.06
                val y = cy + v * r
                spines.append("M${n(x - 6)} ${n(y - 6)}l6 6l6-6M${n(x)} ${n(y - 8)}v8")
            }
        }
        return "<ellipse cx=\"${n(cx)}\" cy=\"${n(cy)}\" rx=\"${n(rx)}\" ry=\"${n(r)}\" fill=\"$colour\"/>" +
            "<path d=\"$ribs\" stroke=\"$dark\" stroke-width=\"4\" fill=\"none\"/>${thorns(spines.toString())}"
    }

    fun candle(): String = listOf(Triple(-46, 26, 120), Triple(46, 26, 142), Triple(-24, 30, 206), Triple(25, 28, 178), Triple(0, 32, 258))
        .joinToString("") { (dx, w, h) ->
            val x = X + dx
            val hw = (w / 2.0) * thin
            val bits = StringBuilder()
            val sides = StringBuilder()
            for (y in 20 until h - 10 step 26) {
                bits.append("M${n(x - 5)} ${raw(rim - y)}l5-9l5 9")
                sides.append("M${n(x - hw)} ${raw(rim - y)}l-6-3M${n(x + hw)} ${raw(rim - y)}l6-3")
            }
            val tops = listOf(-1, 1).joinToString("") { s ->
                listOf(30, 70).joinToString("") { y ->
                    "<path d=\"M${n(x + s * hw)} ${raw(rim - h + y - 14)}q${s * 14}-14 ${s * 11}-26q${-s * 14} 6 ${-s * 11} 26\" fill=\"$thorn\"/>"
                }
            }
            "${thorns(sides.toString(), "#7A3B2E")}$tops" +
                "<path d=\"M${n(x - hw)} ${base}V${raw(rim - h + 12)}L${raw(x)} ${raw(rim - h)}L${n(x + hw)} ${raw(rim - h + 12)}V${base}z\" fill=\"$colour\"/>" +
                "<path d=\"$bits\" stroke=\"$dark\" stroke-width=\"4\" fill=\"none\"/>"
        }

    fun star(): String {
        val r = 74
        val cy = rim - 58
        val d = StringBuilder()
        val ribs = StringBuilder()
        val dots = StringBuilder()
        for (i in 0 until 5) {
            val a = rad(-90.0 + i * 72)
            val b = rad(-90.0 + i * 72 + 36)
            val next = a + rad(72.0)
            d.append("${if (i > 0) "L" else "M"}${n(X + cos(a) * r * thin)} ${n(cy + sin(a) * r)}")
            d.append("Q${n(X + cos(b) * r * 0.62)} ${n(cy + sin(b) * r * 0.62)} ${n(X + cos(next) * r * thin)} ${n(cy + sin(next) * r)}")
            ribs.append("M150 ${raw(cy)}L${n(X + cos(a) * r * 0.9 * thin)} ${n(cy + sin(a) * r * 0.9)}")
            for (k in doubleArrayOf(0.32, 0.55, 0.78)) {
                dots.append("<circle cx=\"${n(X + cos(a + 0.28) * r * k * 0.84)}\" cy=\"${n(cy + sin(a + 0.28) * r * k * 0.84)}\" r=\"2.6\" fill=\"$thorn\"/>")
            }
        }
        return "<path d=\"${d}z\" fill=\"$colour\"/><path d=\"$ribs\" stroke=\"$dark\" stroke-width=\"4\" stroke-linecap=\"round\"/>" +
            "$dots<circle cx=\"150\" cy=\"${raw(cy)}\" r=\"13\" fill=\"#FFC933\"/>"
    }

    fun cluster(): String = listOf(Triple(-44, 96, 34), Triple(42, 104, 34), Triple(-16, 150, 38), Triple(22, 128, 36), Triple(2, 82, 38))
        .joinToString("") { (dx, h, w) ->
            val x = X + dx
            val hw = (w / 2.0) * thin
            val d = StringBuilder()
            for (y in 8 until h - 6 step 13) for (u in doubleArrayOf(-0.55, 0.0, 0.55)) {
                d.append("M${n(x + u * hw - 4)} ${n(rim - y - 3 - (if (u != 0.0) 0 else 6))}l4 4l4-4")
            }
            "<rect x=\"${n(x - hw)}\" y=\"${raw(rim - h)}\" width=\"${n(2 * hw)}\" height=\"$h\" rx=\"${n(hw)}\" fill=\"$colour\" stroke=\"$dark\" stroke-width=\"2\"/>" +
                thorns(d.toString())
        }

    private class Paddle(val x: Double, val y: Double, val turn: Int, val size: Double)

    fun paddles(droop: Double): String = listOf(
        Paddle(X, rim + 4, 0, 1.15), Paddle(X - 22, rim - 92, -30, 0.92), Paddle(X + 24, rim - 88, 34, 0.86),
        Paddle(X + 2, rim - 110, 3, 0.98), Paddle(X - 66, rim - 164, -20, 0.6), Paddle(X + 14, rim - 200, 14, 0.62),
    ).mapIndexed { i, p ->
        val angle = p.turn + p.turn.sign * droop * 34
        val spots = StringBuilder()
        for (v in 14 until 96 step 16) for (u in intArrayOf(-18, -6, 6, 18)) {
            spots.append("<circle cx=\"${u + (if (v % 32 != 0) 4 else -2)}\" cy=\"${-v}\" r=\"2.8\"/>")
        }
        "<g transform=\"translate(${raw(p.x)} ${raw(p.y)})rotate(${n(angle)})scale(${raw(p.size)})\">" +
            "<path d=\"M0 0C-30-6-36-36-34-60C-32-90-14-102 0-104C14-102 32-90 34-60C36-36 30-6 0 0z\" fill=\"${if (i % 2 != 0) dark else colour}\"/>" +
            "<g fill=\"$thorn\">$spots</g></g>"
    }.joinToString("")

    fun stones(): String = listOf(Triple(-34, 30, colour), Triple(34, 32, dark), Triple(0, 38, colour)).mapIndexed { i, (dx, k, c) ->
        val x = X + dx
        val y = rim - k * 0.55
        val ground = raw(rim + 2)
        "<path d=\"M${raw(x - k)} ${ground}C${raw(x - k * 1.1)} ${n(y - k)} ${raw(x - k * 0.2)} ${n(y - k * 0.9)} ${raw(x)} ${n(y - k * 0.42)}" +
            "C${raw(x + k * 0.2)} ${n(y - k * 0.9)} ${raw(x + k * 1.1)} ${n(y - k)} ${raw(x + k)} ${ground}z\" fill=\"$c\"/>" +
            "<path d=\"M${raw(x - k * 0.7)} ${n(y - k * 0.36)}l8 6l-3 8M${raw(x + k * 0.36)} ${n(y - k * 0.42)}l7 7l6-3\" stroke=\"$thorn\" stroke-width=\"3.4\" stroke-linecap=\"round\" fill=\"none\"/>" +
            (if (i == 2) "<g transform=\"translate(${raw(x)} ${n(y - k * 0.55)})scale(.44)\">${flower("daisy", "#FFFFFF", "#FFC933", "#FFC933")}</g>" else "")
    }.joinToString("")
}
