package nl.redjeplant.core.draw

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/** A place on the drawing, in its own units (300 by 400). */
data class Spot(val x: Double, val y: Double)

/** Places on the drawing for the facts to point at. */
data class PlantSpots(val leafLeft: Spot, val leafRight: Spot, val lowLeft: Spot, val potLeft: Spot, val potRight: Spot)

/**
 * A drawn plant of 300 by 400 as flat SVG. [defs] are the leaves and flowers by id, the same text for every droop. The
 * legs stand apart, so that they can swing while the rest stands still: [seat] is where they are, or null when they are
 * not in a pot now.
 */
class Drawing internal constructor(val defs: Map<String, String>, private val plant: String, private val legs: String, private val front: String, val seat: Seat?) {
    /** The same text as the web app's drawPlant: the inside of an `<svg viewBox="0 0 300 400">`. */
    fun svg(): String = "<defs>${defs.entries.joinToString("") { "<g id=\"${it.key}\">${it.value}</g>" }}</defs>${body()}"

    /** The drawing without its [defs]. */
    fun body(withLegs: Boolean = true): String = if (withLegs) plant + legs + front else plant + front
}

/**
 * Draws [recipe]. [droop] is 0 for a well watered plant and 1 for one that hangs over the edge of its pot. Its face is sad
 * then, and also when something else is wrong with it ([sad]). [moment] is what happens to it now.
 */
fun drawPlant(recipe: Recipe, droop: Double = 0.0, pot: Pot = Pot("#FF5A36", 0), sad: Boolean = false, moment: Moment? = null): Drawing =
    PlantDrawer(recipe, droop * (moment?.thirstLeft() ?: 1.0)).draw(pot, recipe.scale, sad, moment)

/** The colour of what stands on this pot. Without a choice, or when it would not show, another one than the face has. */
fun decorationColour(pot: String, chosen: String? = null): String {
    if (chosen != null && chosen != pot) return chosen
    val light = brightness(pot)
    return if (light < 128) "#FFC933" else if (light < 190) "#F3E3C8" else "#FF5A36"
}

/** From 0 for black to 255 for white. */
private fun brightness(colour: String): Double {
    val (r, g, b) = listOf(1, 3, 5).map { colour.substring(it, it + 2).toInt(16) }
    return (299 * r + 587 * g + 114 * b) / 1000.0
}

fun plantSpots(recipe: Recipe): PlantSpots = PlantDrawer(recipe, 0.0).spots()

/**
 * Draws a whole plant: a pot, and one or more layers of growth in it. A port of apps/web/src/lib/draw/plant.ts that
 * writes the same SVG text; keep the two in step (shared/drawings/README.md).
 */
internal class PlantDrawer(private val recipe: Recipe, private val droop: Double) {
    private class Point(val x: Double, val y: Double, var a: Double)

    private val defs = LinkedHashMap<String, String>()
    private var part = 0
    private val hanging = recipe.layers.any { it.grow == "trail" }
    private val rim = if (hanging) RIM - 118 else RIM
    private val out = StringBuilder()
    private val over = StringBuilder()

    /** How far the drawing reaches: sideways from the middle, and up from the bottom. */
    private var side = 0.0
    private var top = 400.0

    /** Where leaves are, for the lines that point at them. */
    private val greens = ArrayList<Spot>()

    init {
        for (layer in recipe.layers) {
            when (layer.grow) {
                "stalks" -> stalks(layer)
                "branches" -> branches(layer)
                "blades" -> blades(layer)
                "fronds" -> fronds(layer)
                "crown" -> crown(layer)
                "trunk" -> trunk(layer)
                "trail" -> trail(layer)
                "climb" -> climb(layer)
                "rosette" -> rosette(layer)
                "spray" -> spray(layer)
                "centre" -> centre(layer)
                "cactus" -> cactusLayer(layer)
                else -> error("unknown way of growing ${layer.grow}")
            }
        }
    }

    fun fit(): Double = min(1.0, min(146 / side, (rim - 6) / max(1.0, rim - top)))

    /** A pot of one size, and where the plant is in it. */
    private class PotShape(val markup: String, val y: Double, val middle: Double, val unit: Double, val size: Double)

    private val usual = if (hanging) 72 else 90
    private val bottom = rim + usual

    private fun potOf(pot: Pot, potScale: Double, scale: Double): PotShape {
        val w = (if (hanging) 92 else 112) * potScale
        val h = usual * potScale
        val y = bottom - h
        val c = pot.colour
        val body = when (pot.shape) {
            1 -> "<path d=\"M${n(X - w / 2)} ${n(y)}h${n(w)}v${n(h * 0.45)}a${n(w / 2)} ${n(h * 0.55)} 0 0 1 ${n(-w)} 0z\" fill=\"$c\"/>"
            2 -> "<rect x=\"${n(X - w / 2)}\" y=\"${n(y)}\" width=\"${n(w)}\" height=\"${n(h)}\" rx=\"7\" fill=\"$c\"/>"
            3 -> "<path d=\"M${n(X - w * 0.42)} ${n(y)}h${n(w * 0.84)}c${n(w * 0.22)} ${n(h * 0.35)} ${n(w * 0.12)} ${n(h * 0.8)} ${n(-w * 0.14)} ${n(h)}" +
                "h${n(-w * 0.56)}c${n(-w * 0.26)} ${n(-h * 0.2)} ${n(-w * 0.36)} ${n(-h * 0.65)} ${n(-w * 0.14)} ${n(-h)}z\" fill=\"$c\"/>"
            else -> "<path d=\"M${n(X - w / 2)} ${n(y + 6 * potScale)}h${n(w)}l${n(-w * 0.13)} ${n(h - 6 * potScale)}h${n(-w * 0.74)}z\" fill=\"$c\"/>"
        }
        val edge = if (pot.shape != 0) "" else
            "<rect x=\"${n(X - w * 0.55)}\" y=\"${n(y - 2 * potScale)}\" width=\"${n(w * 1.1)}\" height=\"${n(19 * potScale)}\" rx=\"4\" fill=\"$c\"/>"
        val middle = y + h * when (pot.shape) { 0 -> 0.6; 1 -> 0.42; else -> 0.52 }
        val picture = pot.decoration?.let {
            "<clipPath id=\"ppot\">$body</clipPath><g clip-path=\"url(#ppot)\"><g transform=\"translate(150 ${n(middle)})scale(${n3(w / 112)})\">" +
                "${decoration(it, decorationColour(c, pot.decorationColour))}</g></g>"
        }.orEmpty()
        // A larger pot starts higher, which leaves less room above it.
        return PotShape(body + edge + picture, y, middle, w / 112, scale * min(pot.growth, (y - 6) / (rim - 6)))
    }

    fun draw(pot: Pot, scale: Double, sad: Boolean, moment: Moment?): Drawing {
        val ink = if (brightness(pot.colour) < 128) "#FFF3E0" else "#2A1240"
        val now = moment?.pose()
        val lift = now?.lift ?: 0.0
        val first = potOf(pot, pot.scale, scale)
        val second = if (now != null && (now.renewed || now.settled != 0.0)) potOf(pot, pot.scale * Act.NEW_POT, scale) else first
        fun mix(a: Double, b: Double) = a + (b - a) * (now?.settled ?: 0.0)
        val y = mix(first.y, second.y)
        val unit = mix(first.unit, second.unit)
        val size = mix(first.size, second.size)
        // In the air the plant swings around its roots, face and all.
        val turned = if (now != null && lift != 0.0) "<g transform=\"translate(0 ${n(-(lift * LIFT))})rotate(${n(now.swing)} 150 ${n(y)})\">" else ""
        fun inAir(inner: String) = if (turned.isNotEmpty() && inner.isNotEmpty()) "$turned$inner</g>" else inner
        val pose = if (now != null && (now.lean != 0.0 || now.stretch != 1.0)) {
            "rotate(${n(now.lean)})scale(${n3(size * (2 - now.stretch))} ${n3(size * now.stretch)})"
        } else {
            "scale(${n3(size)})"
        }
        fun sized(inner: String) = if (inner.isEmpty()) "" else
            inAir("<g class=\"growth\"><g transform=\"translate(150 ${n(y)})${pose}translate(-150 ${raw(-rim)})\">$inner</g></g>")
        val thePot = if (now?.renewed == true) second else first
        val potPath = when {
            now == null || now.pot == 1.0 -> thePot.markup
            now.pot > 0 -> "<g transform=\"translate(150 ${n(bottom)})scale(${n3(now.pot)})translate(-150 ${n(-bottom)})\">${thePot.markup}</g>"
            else -> ""
        }
        val roots = if (now == null || lift == 0.0) "" else
            inAir("${Seat(y + 48 * unit, 17 * unit, unit).legs(now.legs)}<g transform=\"translate(150 ${n(y)})scale(${n3(unit)})\">$ROOTS</g>")
        val seat = if (recipe.layers.isEmpty() || lift != 0.0) null else
            Seat(y + usual * 0.79 * (unit / (if (hanging) 92.0 / 112 else 1.0)), 29 * unit, unit)
        // On the roots the face sits a little higher than on the pot.
        val low = mix(first.middle, second.middle)
        val faceY = low + (y + 22 * unit - low) * lift
        val mood = now?.mood ?: if (sad || droop > 0.2) Mood.SAD else Mood.SMILE
        val look = inAir(
            "<g class=\"face\" transform=\"translate(150 ${n(faceY)})scale(${n3(unit)})\">" +
                "${face(mood, if (lift > 0.5) "#FFF3E0" else ink, now?.lookX ?: 0.0, now?.lookY ?: 0.0)}</g>",
        )
        val stool = if (!hanging) "" else
            "<path d=\"M${raw(X - 48)} ${raw(rim + usual + 4)}H${raw(X + 48)}M${raw(X - 34)} ${raw(rim + usual + 6)}L${raw(X - 46)} 396" +
                "M${raw(X + 34)} ${raw(rim + usual + 6)}L${raw(X + 46)} 396\" stroke=\"currentColor\" stroke-width=\"8\" stroke-linecap=\"round\" fill=\"none\"/>"
        val scene = moment?.around(place(y, faceY, unit, size)).orEmpty()
        return Drawing(
            defs, "$stool${sized(out.toString())}$roots$potPath${sized(over.toString())}", seat?.legs(now?.legs ?: Legs.REST, now?.out ?: 1.0).orEmpty(), look + scene, seat,
        )
    }

    /** Where things are for what happens around the plant. */
    private fun place(top: Double, face: Double, unit: Double, size: Double): Place {
        val leaves = greens.ifEmpty { listOf(Spot(X - 26, rim - 58), Spot(X + 26, rim - 40)) }.map { Spot(X + (it.x - X) * size, top + (it.y - rim) * size) }
        fun far(p: Spot, angle: Int) = (p.x - X) * sin(rad(angle.toDouble())) - (p.y - top) * cos(rad(angle.toDouble()))
        // The outermost leaves in four directions, away from each other.
        val ends = ArrayList<Spot>()
        for (angle in intArrayOf(-52, 52, -16, 16)) {
            val free = leaves.filter { q -> ends.all { p -> abs(p.x - q.x) > 24 } }
            if (free.isNotEmpty()) ends += free.reduce { p, q -> if (far(q, angle) > far(p, angle)) q else p }
        }
        return Place(top, face, unit, leaves, ends.sortedBy { it.x })
    }

    /** What stands on a pot of 112 wide, around its face. */
    private fun decoration(kind: String, colour: String): String {
        fun line(d: String) = "<path d=\"$d\" stroke=\"$colour\" stroke-width=\"7\" stroke-linecap=\"round\" fill=\"none\"/>"
        return when (kind) {
            "heart" -> strewn("M0 20C-26 2 -20 -16 -9 -16C-3 -16 0 -11 0 -8C0 -11 3 -16 9 -16C20 -16 26 2 0 20z", colour)
            "star" -> strewn("M0 -21L5.3 -7.3L20 -6.5L8.6 2.8L12.3 17L0 9L-12.3 17L-8.6 2.8L-20 -6.5L-5.3 -7.3z", colour, " stroke=\"$colour\" stroke-width=\"3\" stroke-linejoin=\"round\"")
            "dots" -> listOf(-44 to -26, -22 to -26, 0 to -26, 22 to -26, 44 to -26, -38 to -9, 38 to -9, -38 to 11, 38 to 11, -11 to 31, 11 to 31)
                .joinToString("") { (x, y) -> "<circle cx=\"$x\" cy=\"$y\" r=\"5\" fill=\"$colour\"/>" }
            "stripes" -> line("M-64 -24H64M-64 31H64")
            "zigzag" -> "<path d=\"M-72 -18l12 -12l12 12l12 -12l12 12l12 -12l12 12l12 -12l12 12l12 -12l12 12l12 -12l12 12" +
                "M-72 36l12 -10l12 10l12 -10l12 10l12 -10l12 10l12 -10l12 10l12 -10l12 10l12 -10l12 10\" stroke=\"$colour\" stroke-width=\"5\" stroke-linejoin=\"round\" fill=\"none\"/>"
            else -> error("unknown decoration $kind")
        }
    }

    /** Large ones beside the face, small ones above it. */
    private fun strewn(d: String, colour: String, extra: String = "") = listOf(
        listOf(-37, -4, -14, 0.56), listOf(37, -4, 14, 0.56), listOf(-20, -26, 8, 0.42), listOf(20, -26, -8, 0.42), listOf(0, -29, 0, 0.32),
    ).joinToString("") { (x, y, turn, size) -> "<path d=\"$d\" transform=\"translate($x $y)rotate($turn)scale($size)\" fill=\"$colour\"$extra/>" }

    /** A leaf high on the left, one on the right, one low on the left; and the pot. */
    fun spots(): PlantSpots {
        val scale = fit()
        val seen = greens.ifEmpty { listOf(Spot(X - 26, rim - 58), Spot(X + 26, rim - 40)) }
            .map { Spot(X + (it.x - X) * scale, rim + (it.y - rim) * scale) }
        fun best(score: (Spot) -> Double) = seen.reduce { a, b -> if (score(b) > score(a)) b else a }
        val pot = if (hanging) 36 else 44
        return PlantSpots(
            leafLeft = best { -it.x * 0.7 - it.y - (if (it.x > X) 60 else 0) },
            leafRight = best { it.x * 0.7 - it.y - (if (it.x < X) 60 else 0) },
            lowLeft = best { -abs(it.x - (X - 45)) - abs(it.y - (rim - 70)) },
            potLeft = Spot(X - pot, rim + 34),
            potRight = Spot(X + pot, rim + 34),
        )
    }

    // --- Parts ---

    private fun define(name: String, make: (String) -> String): String {
        val id = "p$name"
        if (id !in defs) defs[id] = make("${id}c")
        return id
    }

    private fun leaves(l: Leaf): (Int) -> String {
        val k = part++
        return { i ->
            val c = i % l.colours.size
            define("l$k-$c") { id -> leaf(l.shape, l.colours[c], l.patternColour ?: "rgb(255 255 255/.3)", l.pattern, id) }
        }
    }

    private fun bloomOf(f: Flower): () -> String {
        val k = part++
        return { define("f$k") { flower(f.shape, f.a, f.b, f.c) } }
    }

    private fun reach(x: Double, y: Double) {
        side = max(side, abs(x - X))
        top = min(top, y)
    }

    private fun place(id: String, x: Double, y: Double, r: Double, s: Double): String {
        reach(x + sin(rad(r)) * 92 * s, y - cos(rad(r)) * 92 * s)
        greens += Spot(x + sin(rad(r)) * 45 * s, y - cos(rad(r)) * 45 * s)
        return "<use href=\"#$id\" transform=\"translate(${n(x)} ${n(y)})rotate(${n(r)})scale(${n2(s)})\"/>"
    }

    /** A bent line: starts at an angle from upright and keeps bending outwards. */
    private fun spine(x0: Double, y0: Double, angle: Double, length: Double, bend: Double, steps: Int = 10): List<Point> {
        var x = x0
        var y = y0
        val points = ArrayList<Point>(steps + 1)
        points += Point(x, y, angle)
        for (i in 1..steps) {
            val a = angle + bend * pow(i.toDouble() / steps, 1.4)
            x += (sin(rad(a)) * length) / steps
            y -= (cos(rad(a)) * length) / steps
            points += Point(x, y, a)
        }
        return points
    }

    private fun polyline(points: List<Point>) = buildString {
        points.forEachIndexed { i, p -> append(if (i > 0) 'L' else 'M').append(n(p.x)).append(' ').append(n(p.y)) }
    }

    /** A leaf-shaped ribbon around a spine. */
    private fun ribbon(points: List<Point>, width: Double, blunt: Boolean = false, scale: Double = 1.0): String {
        fun side(s: Int) = points.mapIndexed { i, p ->
            val t = i.toDouble() / (points.size - 1)
            val w = (width / 2) * scale *
                (if (blunt) min(1.0, (0.55 + t) * min(1.0, (1 - t) * 4 + 0.35)) else (0.55 + 1.6 * t) * (1 - pow(t, 2.2)))
            "${n(p.x + s * cos(rad(p.a)) * w)} ${n(p.y + s * sin(rad(p.a)) * w)}"
        }
        return "M${side(-1).joinToString("L")}L${side(1).reversed().joinToString("L")}z"
    }

    private fun stroke(d: String, colour: String, width: Number, join: Boolean = false) =
        "<path d=\"$d\" fill=\"none\" stroke=\"$colour\" stroke-width=\"${raw(width)}\" stroke-linecap=\"round\"${if (join) " stroke-linejoin=\"round\"" else ""}/>"

    /** -1 to 1 for the [i]th of [count]. */
    private fun across(i: Int, count: Int, alone: Double = 0.0) = if (count == 1) alone else (2.0 * i) / (count - 1) - 1

    /** The order from the edges to the middle, so that the middle lies on top. */
    private fun fromTheEdges(count: Int, alone: Double = 0.0): List<Pair<Double, Int>> =
        (0 until count).map { across(it, count, alone) to it }.sortedByDescending { abs(it.first) }

    private fun outwards(u: Double, middle: Int = 1): Double = if (u == 0.0) middle.toDouble() else sign(u)

    // --- Ways of growing ---

    /** Leaves that each stand on their own stalk, straight from the pot. */
    private fun stalks(layer: Layer) {
        val leaf = layer.leaf?.let(::leaves)
        val bloom = layer.flower?.let(::bloomOf)
        val count = layer.count("count")
        val size = layer.num("size")
        var order = fromTheEdges(count, alone = 0.06)
        if (bloom == null && count >= 7) order = order.sortedBy { it.second % 3 == 1 }
        val lengths = if (bloom != null) listOf(1.0, 0.88) else if (count < 7) listOf(1.0, 0.76) else listOf(1.0, 0.56, 0.8)
        for ((u, i) in order) {
            val s = outwards(u)
            val len = layer.num("height") * (1 - 0.4 * pow(abs(u), 1.4)) * lengths[i % lengths.size]
            val p = spine(X + u * (if (layer.has("y")) 3 else 16), layer.num("y", rim), u * layer.num("spread"), len, s * (16 + droop * 105), 8)
            val tip = p.last()
            out.append(stroke(polyline(p), layer.text("stem"), layer.num("width", 4)))
            if (leaf != null) out.append(place(leaf(i), tip.x, tip.y, tip.a + s * (6 + droop * 24), size))
            if (bloom != null) out.append(place(bloom(), tip.x, tip.y, tip.a, size))
        }
    }

    /** Branches with leaves along them, and a flower or fruit at the end. */
    private fun branches(layer: Layer) {
        val leaf = leaves(layer.leaf!!)
        val bloom = layer.flower?.let(::bloomOf)
        val count = layer.count("count")
        val per = layer.count("per")
        val size = layer.num("size")
        val from = layer.num("from", 0.22)
        val tops = StringBuilder()
        for (i in 0 until count) {
            val u = across(i, count)
            val s = outwards(u, middle = if (i % 2 != 0) 1 else -1)
            val len = layer.num("height") * (1 - 0.3 * pow(abs(u), 1.6)) * (if (i % 2 != 0) 0.8 else 1.0)
            val p = spine(X + u * 24, rim, u * layer.num("spread"), len, s * (8 + droop * 100), 12)
            out.append(stroke(polyline(p), layer.text("stem"), layer.num("width", 4), join = true))
            for (j in 0 until per) {
                val t = from + ((1 - from) * j) / per
                val q = p[min(p.size - 1, Math.round(t * (p.size - 1)).toInt())]
                val side = if (j % 2 != 0) 1 else -1
                out.append(place(leaf(i + j), q.x, q.y, q.a + side * (58 - 20 * t) + s * droop * 40, size * (1.05 - 0.3 * t)))
            }
            val tip = p.last()
            if (bloom != null) tops.append(place(bloom(), tip.x, tip.y, tip.a, layer.num("bloom", 0.5)))
            else out.append(place(leaf(i), tip.x, tip.y, tip.a, size * 0.85))
        }
        out.append(tops)
    }

    /** Long leaves from the base or from the top of a trunk: swords, grass, straps. */
    private fun blades(layer: Layer) {
        val count = layer.count("count")
        val width = layer.num("width")
        val arch = layer.num("arch")
        val blunt = layer.flag("blunt")
        val colours = layer.texts("colours")
        val edge = layer.textOrNull("edge")
        for ((u, i) in fromTheEdges(count)) {
            val len = layer.num("length") * (1 - 0.3 * pow(abs(u), 1.5)) * (if (i % 2 != 0) 0.84 else 1.0)
            val p = spine(
                X + u * (if (layer.has("y")) 3.0 else min(34.0, width * count * 0.16)), layer.num("y", rim), u * layer.num("spread"), len,
                outwards(u) * (arch * (0.4 + 0.6 * abs(u)) + droop * (if (arch > 30) 60 else 44)), 12,
            )
            for (q in p) reach(q.x, q.y)
            greens += p[Math.round(p.size * 0.6).toInt()].let { Spot(it.x, it.y) }
            val c = colours[i % colours.size]
            layer.textOrNull("teeth")?.let {
                out.append("<path d=\"${ribbon(p, width + 7, blunt)}\" fill=\"none\" stroke=\"$it\" stroke-width=\"3\" stroke-dasharray=\"3 8\"/>")
            }
            out.append("<path d=\"${ribbon(p, width, blunt)}\" fill=\"${edge ?: c}\"/>")
            if (edge != null) out.append("<path d=\"${ribbon(p, width, blunt, 0.68)}\" fill=\"$c\"/>")
            layer.textOrNull("middle")?.let { out.append("<path d=\"${ribbon(p, width, blunt, 0.34)}\" fill=\"$it\"/>") }
            layer.textOrNull("bands")?.let { out.append(bands(p, len, width, if (edge != null) 0.66 else 0.92, blunt, it)) }
        }
    }

    private fun bands(p: List<Point>, len: Double, width: Double, inner: Double, blunt: Boolean, colour: String): String {
        val dense = spine(p[0].x, p[0].y, p[0].a, len, p.last().a - p[0].a, Math.round(len / 15).toInt())
        val d = StringBuilder()
        for (j in 1 until dense.size - 1) {
            val q = dense[j]
            val t = j.toDouble() / (dense.size - 1)
            val w = (width / 2) * inner * (if (blunt) 0.95 else (0.55 + 1.6 * t) * (1 - pow(t, 2.2))) - 1.5
            if (w < 2) continue
            val cx = cos(rad(q.a))
            val sy = sin(rad(q.a))
            val lift = if (j % 2 != 0) 5 else -4
            d.append("M${n(q.x - cx * w)} ${n(q.y - sy * w)}Q${n(q.x - cx * w * 0.4)} ${n(q.y - sy * w * 0.4 - lift)} ${n(q.x)} ${n(q.y)}T${n(q.x + cx * w)} ${n(q.y + sy * w)}")
        }
        return "<path d=\"$d\" fill=\"none\" stroke=\"$colour\" stroke-width=\"4.5\"/>"
    }

    /** Feathered leaves: palms and ferns. */
    private fun fronds(layer: Layer) {
        val pairs = layer.count("pairs")
        val colours = layer.texts("colours")
        val w = layer.num("wide", 6)
        for ((u, i) in fromTheEdges(layer.count("count"))) {
            val s = outwards(u)
            val len = layer.num("length") * (1 - 0.22 * abs(u)) * (if (i % 2 != 0) 0.86 else 1.0)
            val p = spine(
                X + u * (if (layer.has("y")) 2 else 18), layer.num("y", rim), u * layer.num("spread"), len,
                s * (layer.num("arch") * (0.35 + 0.65 * abs(u)) + droop * 62), pairs + 3,
            )
            for (q in p) reach(q.x, q.y)
            greens += p[Math.round(p.size * 0.6).toInt()].let { Spot(it.x, it.y) }
            val c = colours[i % colours.size]
            val d = StringBuilder()
            for (j in 3 until p.size) {
                val t = (j - 3).toDouble() / pairs
                val l = layer.num("leaflet") * (if (layer.flag("taper")) sin(Math.PI * (0.22 + 0.74 * t)) else 1 - 0.42 * t)
                val q = p[j]
                for (side in intArrayOf(-1, 1)) {
                    val a = q.a + side * (72 - 34 * t) + s * droop * 30
                    val dx = sin(rad(a)) * l
                    val dy = -cos(rad(a)) * l
                    val nx = cos(rad(a)) * w
                    val ny = sin(rad(a)) * w
                    d.append("M${n(q.x)} ${n(q.y)}q${n(dx * 0.4 - nx)} ${n(dy * 0.4 - ny)} ${n(dx)} ${n(dy)}q${n(-dx * 0.6 + nx)} ${n(-dy * 0.6 + ny)} ${n(-dx)} ${n(-dy)}")
                }
            }
            out.append(stroke(polyline(p), c, 3.5)).append("<path d=\"$d\" fill=\"$c\"/>")
        }
    }

    /** A crown full of leaves, on a trunk or straight on the pot. */
    private fun crown(layer: Layer) {
        val leaf = leaves(layer.leaf!!)
        val bloom = layer.flower?.let(::bloomOf)
        val rx = layer.num("rx")
        val fullRy = layer.num("ry")
        val ry = fullRy * (1 - droop * 0.12)
        val cy = layer.num("y") + droop * fullRy * 0.2
        val cone = layer.textOrNull("shape") == "cone"
        val back = layer.text("back")
        val x = raw(X)
        out.append(
            if (cone) {
                "<path d=\"M$x ${n(cy - ry)}C${n(X + rx * 0.62)} ${n(cy - ry * 0.3)} ${n(X + rx * 1.15)} ${n(cy + ry * 0.7)} ${n(X + rx * 0.7)} ${n(cy + ry)}" +
                    "H${n(X - rx * 0.7)}C${n(X - rx * 1.15)} ${n(cy + ry * 0.7)} ${n(X - rx * 0.62)} ${n(cy - ry * 0.3)} $x ${n(cy - ry)}z\" fill=\"$back\"/>"
            } else {
                "<ellipse cx=\"$x\" cy=\"${n(cy)}\" rx=\"${n(rx * 0.93)}\" ry=\"${n(ry * 0.93)}\" fill=\"$back\"/>"
            },
        )
        if (layer.has("weep")) for (i in 0 until 17) {
            val u = i / 8.0 - 1
            val length = layer.num("weep") * (if (i % 2 != 0) 0.82 else 1.0) * (1 - 0.12 * u * u)
            val p = spine(X + u * rx * 0.86, cy - ry * 0.2, 180 - u * 22, length, u * 22)
            for (q in p) reach(q.x, q.y)
            out.append("<path d=\"${ribbon(p, rx * 0.2)}\" fill=\"${layer.leaf.colours[i % layer.leaf.colours.size]}\"/>")
        }
        fun spot(i: Int, count: Int, reach: Double): Spot {
            val d = Math.sqrt((i + 0.5) / count) * reach
            val a = i * 2.39996
            val y = sin(a) * d
            val w = if (cone) 0.2 + 0.8 * pow((y + 1) / 2, 0.85) else 1.0
            return Spot(X + cos(a) * d * rx * w, cy + y * ry)
        }
        // From the edge to the middle, so the middle lies on top.
        val count = layer.count("count")
        for (i in count - 1 downTo 0) {
            val q = spot(i, count, 0.94)
            val outward = (StrictMath.atan2(q.x - X, -(q.y - cy - ry * 0.5)) * 180) / Math.PI
            out.append(place(leaf(i), q.x, q.y, outward * (1 + droop * 0.5) + (i % 3 - 1) * 16, layer.num("size")))
        }
        val blooms = layer.num("blooms", 6).toInt()
        if (bloom != null) for (i in 0 until blooms) {
            val q = spot(i, blooms, 0.86)
            out.append(place(bloom(), q.x, q.y, (q.x - X) * 0.25 + droop * (q.x - X) * 0.5, layer.num("bloom", 0.3)))
        }
    }

    private fun trunk(layer: Layer) {
        val height = layer.num("height")
        val w = layer.num("width") / 2
        val top = rim - height
        val lean = layer.num("lean", 0)
        val colour = layer.text("colour")
        val braid = layer.textOrNull("braid")
        if (braid != null) {
            for ((phase, c) in listOf(0.0 to colour, 2.1 to braid, 4.2 to colour)) {
                val d = (0..24).joinToString("") { j ->
                    "${if (j > 0) "L" else "M"}${n(X + sin(j * 0.62 + phase) * w * 0.8)} ${n(rim + 8 - (j / 24.0) * (height + 8))}"
                }
                out.append("<path d=\"$d\" fill=\"none\" stroke=\"$c\" stroke-width=\"${n(w)}\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/>")
            }
        } else if (layer.has("swell")) {
            val b = layer.num("swell")
            out.append(
                "<path d=\"M${raw(X - b)} ${raw(rim)}C${raw(X - b * 1.1)} ${raw(rim - b * 1.1)} ${raw(X - w)} ${raw(rim - b * 1.1)} ${raw(X - w * 0.7)} ${raw(top)}" +
                    "H${raw(X + w * 0.7)}C${raw(X + w)} ${raw(rim - b * 1.1)} ${raw(X + b * 1.1)} ${raw(rim - b * 1.1)} ${raw(X + b)} ${raw(rim)}z\" fill=\"$colour\"/>",
            )
        } else {
            val mid = raw(rim - height / 2)
            out.append(
                "<path d=\"M${raw(X - w)} ${raw(rim)}Q${n(X - w + lean)} $mid ${n(X - w * 0.7)} ${raw(top)}" +
                    "H${n(X + w * 0.7)}Q${n(X + w + lean)} $mid ${raw(X + w)} ${raw(rim)}z\" fill=\"$colour\"/>",
            )
        }
    }

    /** Strands that hang over the edge of the pot. The pot gets a stool. */
    private fun trail(layer: Layer) {
        val leaf = leaves(layer.leaf!!)
        val bloom = layer.flower?.let(::bloomOf)
        val count = layer.count("count")
        for (i in 0 until count) {
            val u = across(i, count)
            val s = outwards(u)
            // Beside the pot, so that its face can be seen.
            val reach = 58 + abs(u) * 40
            val len = layer.num("length") * (0.62 + 0.38 * abs(sin(i * 2.3 + 1)))
            val x0 = X + u * 26
            val lift = (30 + 22 * (1 - abs(u))) * (1 - droop * 0.75)
            val x1 = X + s * reach + u * 4
            // Up out of the pot, over the rim, straight down.
            val steps = max(8, Math.round((len + 60) / layer.num("gap")).toInt())
            val path = (0..steps).map { j ->
                val t = j.toDouble() / steps
                if (t < 0.3) {
                    val k = t / 0.3
                    Point(x0 + (x1 - x0) * pow(k, 1.2), rim + 4 - sin(Math.PI * k * 0.86) * lift, 0.0)
                } else {
                    val k = (t - 0.3) / 0.7
                    val y0 = rim + 4 - sin(Math.PI * 0.86) * lift
                    Point(x1 + sin(k * 4 + i) * 5 * k * (1 - droop * 0.8), y0 + len * k, 0.0)
                }
            }
            for (j in path.indices) {
                val a = path[max(0, j - 1)]
                val b = path[min(path.size - 1, j + 1)]
                path[j].a = (StrictMath.atan2(b.x - a.x, -(b.y - a.y)) * 180) / Math.PI
            }
            over.append(stroke(polyline(path), layer.text("stem"), 3, join = true))
            val sides = if (layer.flag("pairs")) intArrayOf(-1, 1) else null
            for (j in 1 until path.size) {
                val w = path[j]
                val size = layer.num("size") * (1.05 - 0.3 * (j.toDouble() / path.size))
                for (side in sides ?: intArrayOf(if (j % 2 != 0) 1 else -1)) {
                    over.append(place(leaf(i + j), w.x, w.y, w.a + side * (62 - droop * 34), size))
                }
            }
            if (bloom != null) for (j in intArrayOf(Math.round(steps * 0.5).toInt(), steps)) {
                val angle = if (layer.flower.shape == "ball") 180.0 else path[j].a
                over.append(place(bloom(), path[j].x, path[j].y, angle, layer.num("bloom", 0.3)))
            }
        }
    }

    /** A climber on a frame. */
    private fun climb(layer: Layer) {
        val leaf = leaves(layer.leaf!!)
        val bloom = layer.flower?.let(::bloomOf)
        val height = layer.num("height")
        val top = raw(rim - height)
        val base = raw(rim)
        out.append(
            "<path d=\"M110 ${base}L98 ${top}M190 ${base}L202 ${top}M150 ${base}V${raw(rim - height - 10)}" +
                "M105 ${n(rim - height * 0.35)}H195M101 ${n(rim - height * 0.7)}H199\" fill=\"none\" stroke=\"#B98A5E\" stroke-width=\"5\" stroke-linecap=\"round\"/>",
        )
        val spots = ArrayList<Point>()
        for (phase in doubleArrayOf(0.0, Math.PI)) {
            val steps = Math.round((height * 1.5) / layer.num("gap")).toInt()
            val p = (0..steps).map { j ->
                val t = j.toDouble() / steps
                Point(X + sin(phase + j * (7.2 / steps)) * (34 + 20 * t), rim - (height + 6) * t, 0.0)
            }
            out.append(stroke(polyline(p), layer.text("stem"), 4, join = true))
            for (j in 0 until steps) {
                val q = p[j + 1]
                val side = if (q.x + (if (j % 2 != 0) 9 else -9) > X) 1 else -1
                out.append(place(leaf(j), q.x, q.y, side * (52 + (j % 3) * 17 + droop * 62), layer.num("size") * (1.05 - 0.25 * (j.toDouble() / steps))))
                spots += q
            }
        }
        val blooms = layer.num("blooms", 6).toInt()
        if (bloom != null) for (i in 0 until blooms) {
            val q = spots[Math.floor(((i + 0.6) * spots.size) / blooms).toInt() % spots.size]
            val side = if (q.x > X) 1 else -1
            out.append(place(bloom(), q.x + side * 14, q.y, if (layer.flag("hang")) 180.0 else side * (18 + droop * 60), layer.num("bloom", 0.4)))
        }
    }

    /** Thick leaves around a centre: succulents. */
    private fun rosette(layer: Layer) {
        val leaf = leaves(layer.leaf!!)
        val rings = layer.count("rings")
        val size = layer.num("size")
        for (r in rings downTo 1) {
            val count = r * 2 + 3
            val reach = min(96, 30 + r * 22)
            for (i in 0 until count) {
                val u = across(i, count)
                val angle = u * reach + sign(u) * droop * 22
                out.append(place(leaf(r + i), X + u * r * 5, rim + 4 - (rings - r) * size * 13, angle, size * (0.55 + 0.45 * (r.toDouble() / rings))))
            }
        }
    }

    /** An arching stem with flowers along the end of it. */
    private fun spray(layer: Layer) {
        val flower = bloomOf(layer.flower!!)
        val count = layer.count("count")
        val bloom = layer.num("bloom")
        for (k in 0 until layer.num("stems", 1).toInt()) {
            val s = if (k % 2 != 0) -1 else 1
            val p = spine(X + s * 6, rim, s * 4.0, layer.num("height") * (if (k > 1) 0.8 else 1.0), s * (layer.num("reach") + droop * 60), 16)
            out.append(stroke(polyline(p), layer.text("stem"), 4))
            for (i in 0 until count) {
                val q = p[Math.round(16 - (i * 9.5) / count).toInt()]
                val side = if (i % 2 != 0) 1 else -1
                out.append(
                    place(
                        flower(), q.x + side * bloom * 22 * cos(rad(q.a)), q.y + side * bloom * 22 * sin(rad(q.a)) + 4,
                        s * 10 + droop * 40 * s, bloom * (0.72 + (0.28 * i) / count),
                    ),
                )
            }
        }
    }

    /** One big flower or fruit in the middle. */
    private fun centre(layer: Layer) {
        val y = rim - layer.num("y")
        layer.textOrNull("stem")?.let {
            out.append("<path d=\"M150 ${raw(rim)}V${raw(y)}\" stroke=\"$it\" stroke-width=\"7\" stroke-linecap=\"round\"/>")
        }
        out.append(place(bloomOf(layer.flower!!)(), X, y, droop * 26, layer.num("size")))
    }

    private fun cactusLayer(layer: Layer) {
        val kind = layer.text("kind")
        out.append(cactus(kind, layer.text("colour"), layer.text("dark"), layer.text("spine"), rim, droop))
        val high = when (kind) { "ball" -> 104; "star" -> 96; "column" -> 200; "candle" -> 190; else -> null }
        greens += if (high != null) {
            listOf(Spot(X - 8, rim - high), Spot(X - 22, rim - high * 0.5), Spot(X + 22, rim - high * 0.6))
        } else {
            listOf(Spot(X - 66, rim - 182), Spot(X - 40, rim - 116), Spot(X + 52, rim - 122))
        }
    }

    companion object {
        /** The middle. */
        const val X = 150.0

        /** Where the plant leaves the pot. */
        private const val RIM = 306.0

        /** How far a plant is lifted out of its pot. */
        private const val LIFT = 104

        private fun pow(a: Double, b: Double) = StrictMath.pow(a, b)
    }
}
