package nl.redjeplant.core.draw

import kotlin.math.abs

// The parts a drawn plant is made of: leaves, flowers and fruits as flat SVG shapes. A port of
// apps/web/src/lib/draw/shapes.ts that writes the same SVG text; keep the two in step (shared/drawings/README.md).
// Every part has its attachment point at 0,0 and points up. Leaves are 100 units long, flowers about 100 across.

private val LEAF_PATHS = mapOf(
    "oval" to "M0 0C-34-14-36-80 0-100C36-80 34-14 0 0z",
    "ovate" to "M0 0C-50-8-38-64 0-100C38-64 50-8 0 0z",
    "lance" to "M0 0C-20-20-20-66 0-100C20-66 20-20 0 0z",
    "narrow" to "M0 0C-10-22-10-72 0-100C10-72 10-22 0 0z",
    "round" to "M0 0C-64 2-66-98 0-98C66-98 64 2 0 0z",
    "spoon" to "M0 0C-7-26-44-48-38-76C-32-106 32-106 38-76C44-48 7-26 0 0z",
    "heart" to "M0-10C-12 14-52 10-54-24C-54-62-18-84 0-104C18-84 54-62 54-24C52 10 12 14 0-10z",
    // Two rounded lobes at the tip: Hoya kerrii, clover.
    "heart2" to "M0 0C-20-22-52-44-50-74C-48-102-10-104 0-82C10-104 48-102 50-74C52-44 20-22 0 0z",
    "arrow" to "M0-18C-8 2-30 30-42 24C-50-14-24-70 0-110C24-70 50-14 42 24C30 30 8 2 0-18z",
    "fiddle" to "M0 0C-30-4-32-30-20-42C-52-58-48-104 0-104C48-104 52-58 20-42C32-30 30-4 0 0z",
    "holly" to "M0 0C-10-8-20-8-32-6C-26-18-24-24-24-30C-28-36-34-40-42-42C-30-50-26-56-24-62C-26-70-28-74-32-80C-20-80-10-84 0-102C10-84 20-80 32-80C28-74 26-70 24-62C26-56 30-50 42-42C34-40 28-36 24-30C24-24 26-18 32-6C20-8 10-8 0 0z",
    "paddle" to "M0 0C-30-6-34-36-32-60C-30-88-14-98 0-102C14-98 30-88 32-60C34-36 30-6 0 0z",
    "bead" to "M0 0C-46 0-46-70 0-70C46-70 46 0 0 0z",
    "fig" to "M0 0C-22 4-46-6-44-20C-42-30-24-28-20-32C-40-40-54-54-48-66C-42-76-24-62-17-56C-22-80-16-104 0-104C16-104 22-80 17-56C24-62 42-76 48-66C54-54 40-40 20-32C24-28 42-30 44-20C46-6 22 4 0 0z",
    "oak" to "M0 0C-16 0-24-10-18-20C-34-20-36-38-22-44C-38-48-36-68-20-70C-28-86-14-102 0-102C14-102 28-86 20-70C36-68 38-48 22-44C36-38 34-20 18-20C24-10 16 0 0 0z",
)

/** Leaves with a radial outline: [k] lobes around a centre, cut [cut] deep (0 to 1). */
private fun lobed(k: Int, cut: Double, spread: Double, pointed: Boolean): String {
    val cy = -46
    fun at(a: Double, r: Double) = "${n(sin(a) * r)} ${n(cy - cos(a) * r)}"
    val step = (2 * spread) / (k - 1)
    var d = "M0 0"
    for (i in 0 until k) {
        val a = -spread + i * step
        val r = 54 * (1 - 0.16 * abs(a / spread))
        val valley = r * (1 - cut)
        if (i == 0) d += "L${at(a - step * 0.35, valley)}"
        d += if (pointed) {
            "Q${at(a - step * 0.3, r * 0.82)} ${at(a, r * 1.08)}Q${at(a + step * 0.3, r * 0.82)} ${at(a + step / 2, valley)}"
        } else {
            "C${at(a - step * 0.42, r * 1.06)} ${at(a + step * 0.42, r * 1.06)} ${at(a + step / 2, valley)}"
        }
    }
    return "${d}z"
}

private fun at(x: Number, y: Number, r: Number, s: Number, inner: String) =
    "<g transform=\"translate(${n(x)} ${n(y)})rotate(${n(r)})scale(${n2(s)})\">$inner</g>"
private fun fill(d: String, c: String) = "<path d=\"$d\" fill=\"$c\"/>"
private fun line(d: String, c: String, w: Number) =
    "<path d=\"$d\" fill=\"none\" stroke=\"$c\" stroke-width=\"${raw(w)}\" stroke-linecap=\"round\"/>"
private fun dot(x: Number, y: Number, r: Number, c: String) = "<circle cx=\"${n(x)}\" cy=\"${n(y)}\" r=\"${n(r)}\" fill=\"$c\"/>"
private fun <T> List<T>.parts(make: (T) -> String) = joinToString("", transform = make)
private val SIDES = listOf(-1, 1)

/** A leaf. [c] is its colour, [l] the colour of its pattern. [id] names the clip path, unique in the drawing. */
internal fun leaf(shape: String, c: String, l: String, pattern: String, id: String): String = when (shape) {
    "maple" -> outline(lobed(5, 0.66, 2.1, true), c, l, pattern, id)
    "palmate" -> outline(lobed(9, 0.62, 2.3, true), c, l, pattern, id)
    "scallop" -> outline(lobed(9, 0.14, 2.55, false), c, l, pattern, id)
    "grape" -> outline(lobed(5, 0.34, 2.2, true), c, l, pattern, id)
    "monstera", "holes" -> {
        val split = shape == "monstera"
        val outline = if (split) "M0 0C-14 18-52 12-52-24C-52-60-22-86 0-102C22-86 52-60 52-24C52 12 14 18 0 0z" else LEAF_PATHS.getValue("ovate")
        val cut = SIDES.parts { s ->
            (0..3).toList().parts { i ->
                val y = -15 - i * 17
                if (split) {
                    "<path d=\"M${s * 60} ${y - 17}Q${s * 32} ${y - 8} ${s * 12} ${y + 2}Q${s * 30} ${y + 1} ${s * 60} ${y - 5}z\"/>"
                } else {
                    val x = n(s * (15 - i * 1.6))
                    "<ellipse cx=\"$x\" cy=\"${y - 2}\" rx=\"${n(9 - i * 1.6)}\" ry=\"4\" transform=\"rotate(${s * -34} $x ${y - 2})\"/>"
                }
            }
        }
        "<mask id=\"$id\"><path d=\"M-70 30V-120H70V30z\" fill=\"#fff\"/>$cut</mask>" +
            "<path d=\"$outline\" fill=\"$c\" mask=\"url(#$id)\"/>${line("M0 0V-88", l, 2.4)}"
    }
    "selloum" -> {
        val lobes = (0..5).toList().parts { i ->
            SIDES.parts { s -> at(0, -8 - i * 15, s * (112 - i * 17), 0.5 - i * 0.03, fill(LEAF_PATHS.getValue("oval"), c)) }
        }
        fill("M-9 0C-13-40-9-74 0-100C9-74 13-40 9 0z", c) + lobes + line("M0 0V-88", l, 2.4)
    }
    "fingers" -> listOf(-104, -66, -32, 0, 32, 66, 104).parts { a ->
        at(0, -30, a, if (a != 0) 0.6 else 0.68, fill(LEAF_PATHS.getValue("lance"), c) + line("M0-4V-80", l, 3))
    } + line("M0 0V-30", c, 5)
    "fan" -> listOf(-100, -78, -57, -38, -19, 0, 19, 38, 57, 78, 100).parts { a -> at(0, -14, a, 0.86, fill("M0 0L-9-66L0-100L9-66z", c)) } +
        line("M0-14V-86", l, 2)
    "parasol" -> listOf(-98, -74, -50, -25, 0, 25, 50, 74, 98).parts { a -> at(0, 0, a, 0.9, fill(LEAF_PATHS.getValue("narrow"), c)) }
    "clover" -> listOf(-118, 0, 118).parts { a ->
        at(0, -44, a, 0.55, fill("M0 0L-50-58Q-40-92 0-74Q40-92 50-58z", c) + line("M0-6V-66", l, 4))
    } + line("M0 0V-44", l, 3)
    "trio" -> listOf(-76, 0, 76).parts { a ->
        at(0, -34, a, if (a != 0) 0.56 else 0.66, fill(LEAF_PATHS.getValue("ovate"), c) + line("M0-4V-80", l, 3))
    } + line("M0 0V-34", c, 4)
    "pinnate" -> line("M0 0V-70", c, 3) + (0..2).toList().parts { i ->
        SIDES.parts { s -> at(0, -16 - i * 22, s * 62, 0.4 - i * 0.03, fill(LEAF_PATHS.getValue("ovate"), c)) }
    } + at(0, -66, 0, 0.42, fill(LEAF_PATHS.getValue("ovate"), c))
    "feather" -> {
        val barbs = (0..5).toList().parts { i ->
            val y = -18 - i * 14
            val w = 34 - abs(i - 1.5) * 6
            SIDES.parts { s ->
                "M0 ${y}L${n(s * w)} ${n(y - w * 0.62)}M${n(s * w * 0.5)} ${n(y - w * 0.31)}L${n(s * w * 0.55)} ${n(y - w * 0.78)}"
            }
        }
        line("M0 0V-98$barbs", c, 3.4)
    }
    "antler" -> fill(
        "M0 0C-14-20-16-36-30-54C-42-66-52-70-58-88C-44-82-34-78-28-70C-30-86-30-96-24-108C-16-94-14-80-6-64C-2-78 0-96 12-112" +
            "C16-94 12-80 12-66C22-78 32-84 46-86C38-72 26-60 20-48C12-34 12-16 0 0z",
        c,
    )
    else -> outline(LEAF_PATHS[shape] ?: error("unknown leaf $shape"), c, l, pattern, id)
}

private fun outline(d: String, c: String, l: String, pattern: String, id: String): String {
    val base = fill(d, c)
    fun clipped(inner: String) = "<clipPath id=\"$id\"><path d=\"$d\"/></clipPath>$base<g clip-path=\"url(#$id)\">$inner</g>"
    return when (pattern) {
        "plain" -> base
        "rib" -> base + line("M0-3V-84", l, 3)
        "veins" -> base + line("M0-3V-86M0-20L-20-36M0-20L20-36M0-42L-19-57M0-42L19-57M0-62L-13-73M0-62L13-73", l, 2.6)
        "edge" -> "${fill(d, l)}<path d=\"$d\" fill=\"$c\" transform=\"translate(0-10)scale(.74 .84)\"/>"
        "heart" -> "$base<path d=\"$d\" fill=\"$l\" transform=\"translate(0-14)scale(.56 .66)\"/>"
        "ring" -> "$base<path d=\"$d\" fill=\"none\" stroke=\"$l\" stroke-width=\"9\" transform=\"translate(0-14)scale(.62 .68)\"/>"
        "long" -> clipped(line("M-3-2C-15-24-14-64-4-88M3-2C15-24 14-64 4-88", l, 7))
        "stripes" -> clipped(
            line("M0 0V-100", l, 3) + (0..3).toList().parts { i ->
                val y = -i * 21
                line("M-3 ${y - 10}Q-22 ${y - 22}-46 ${y - 26}M3 ${y - 10}Q22 ${y - 22} 46 ${y - 26}", l, 7)
            },
        )
        "spots" -> clipped(
            listOf(
                Triple(-18, -20, 5.0), Triple(14, -26, 6.0), Triple(-6, -40, 4.5), Triple(22, -48, 5.0),
                Triple(-24, -50, 6.0), Triple(4, -62, 6.0), Triple(-14, -74, 4.5), Triple(14, -80, 4.0),
            ).parts { (x, y, r) -> dot(x, y, r, l) },
        )
        "splash" -> clipped(
            fill("M-4 0C-18-10-34-30-22-48C-10-60-4-40-2-24zM4-30C22-34 34-54 24-68C10-74 4-54 2-42zM-3-62C-16-66-18-82-8-92C0-88 0-74-3-62z", l),
        )
        else -> error("unknown pattern $pattern")
    }
}

private fun <T> List<T>.partsIndexed(make: (Int, T) -> String) = mapIndexed(make).joinToString("")
private fun ring(k: Int, d: String, c: String, r: Int = 0) =
    (0 until k).toList().parts { i -> "<path d=\"$d\" fill=\"$c\" transform=\"rotate(${n(r + i * 360.0 / k)})\"/>" }
private const val PETAL = "M0 0C-16-16-15-46 0-50C15-46 16-16 0 0z"
private const val FAT = "M0 0C-32-14-30-52 0-52C30-52 32-14 0 0z"
private const val POINT = "M0 0C-22-14-18-36 0-54C18-36 22-14 0 0z"

/** Dots spread evenly over an ellipse, like florets in a head. */
private fun florets(k: Int, rx: Int, ry: Int, r: Double, colours: List<String>, cy: Int = 0) = (0 until k).toList().parts { i ->
    val a = i * 2.4
    val d = kotlin.math.sqrt((i + 0.5) / k)
    dot(cos(a) * d * rx, cy + sin(a) * d * ry, r, colours[i % colours.size])
}

/** A flower or fruit. [a] is its main colour, [b] a second one, [c] the heart. */
internal fun flower(shape: String, a: String, b: String, c: String): String = when (shape) {
    "daisy" -> ring(13, "M0 0C-10-18-9-48 0-50C9-48 10-18 0 0z", a) + dot(0, 0, 16, b)
    "double" -> ring(14, PETAL, a) + "<g transform=\"scale(.72)\">${ring(11, PETAL, b, 14)}</g><g transform=\"scale(.42)\">${ring(8, PETAL, a, 6)}</g>" +
        dot(0, 0, 6, c)
    "five" -> ring(5, FAT, a) + dot(0, 0, 9, b)
    "four" -> ring(4, FAT, a) + dot(0, 0, 9, b)
    "fan5" -> listOf(-76, -38, 0, 38, 76).parts { r -> "<path d=\"$PETAL\" fill=\"$a\" transform=\"rotate($r)\"/>" } + dot(0, -4, 8, b)
    "star" -> ring(6, POINT, a) + dot(0, 0, 9, b)
    "lily" -> ring(3, POINT, b, 60) + ring(3, POINT, a) + line("M0 0L-12-24M0 0L12-24M0 0V-28", c, 2.5) + dot(-12, -25, 4, c) +
        dot(12, -25, 4, c) + dot(0, -29, 4, c)
    "tulip" -> fill("M0 0C-34-2-38-44-30-78L-13-58L0-84L13-58L30-78C38-44 34-2 0 0z", a) + fill("M0 0C-20-10-20-50 0-84C20-50 20-10 0 0z", b)
    "cup" -> fill("M0 0C-10-22-34-44-24-82C-8-74-4-60 0-52C4-60 8-74 24-82C34-44 10-22 0 0z", a) + fill("M0 0C-16-26-14-60 0-88C14-60 16-26 0 0z", b)
    "narcissus" -> ring(6, POINT, a) + dot(0, 0, 21, b) + dot(0, 0, 12, c)
    "trumpet" -> ring(5, "M0 0C-40-12-34-50 0-46C34-50 40-12 0 0z", a) + ring(5, "M0 0L-5-34L0-40L5-34z", b) + dot(0, 0, 11, c)
    "bell" -> fill("M0 0C-20-4-22-34-34-62C-20-56-12-66 0-60C12-66 20-56 34-62C22-34 20-4 0 0z", a) + dot(0, -62, 6, b)
    "fuchsia" -> fill("M-13-34C-22-52-18-72 0-74C18-72 22-52 13-34z", b) +
        fill("M-6 0H6L12-34C24-40 34-46 42-40C32-28 18-26 0-30C-18-26-32-28-42-40C-34-46-24-40-12-34z", a) +
        line("M0-70V-96M-6-70L-8-88M6-70L8-88", a, 2.5)
    "rose" -> dot(0, 0, 46, a) +
        ring(5, "M0 0C-40-10-34-52 0-52C34-52 40-10 0 0z", a) + "<g transform=\"scale(.68)\">${ring(5, FAT, b, 36)}</g><g transform=\"scale(.4)\">${ring(4, FAT, a)}</g>" +
        dot(0, 0, 7, c)
    "hibiscus" -> ring(5, "M0 0C-42-14-34-58 0-54C34-58 42-14 0 0z", a) + dot(0, 0, 15, b) + line("M0 0L22-34", c, 5) + dot(23, -36, 5, c) +
        dot(17, -30, 3.5, c)
    "pansy" -> dot(-20, -22, 25, b) + dot(20, -22, 25, b) + dot(-25, 6, 23, a) + dot(25, 6, 23, a) +
        fill("M0-4C-30 6-28 46 0 46C28 46 30 6 0-4z", a) +
        fill("M0 0C-24-6-34 4-30 12C-16 14-10 28 0 30C10 28 16 14 30 12C34 4 24-6 0 0z", "#3A1552") + dot(0, 0, 6, c)
    "moth" -> ring(3, "M0 0C-20-16-18-46 0-50C18-46 20-16 0 0z", b) +
        fill("M0 0C-20-34-56-30-52-4C-50 18-18 16 0 0zM0 0C20-34 56-30 52-4C50 18 18 16 0 0z", a) +
        fill("M0-6C-14 0-13 14-5 24H5C13 14 14 0 0-6z", c)
    "spray" -> ring(5, "M0 0C-10-14-9-32 0-36C9-32 10-14 0 0z", b) +
        fill("M0 0C-14 4-36 22-26 40C-14 48-4 40 0 34C4 40 14 48 26 40C36 22 14 4 0 0z", a) + dot(0, 0, 6, c)
    "slipper" -> fill("M0-6C-34-22-34-58 0-62C34-58 34-22 0-6z", b) +
        fill("M0-4C-26-14-52-2-60 12C-34 18-12 12 0-4zM0-4C26-14 52-2 60 12C34 18 12 12 0-4z", a) +
        fill("M-15-6C-30 18-22 46 0 46C22 46 30 18 15-6C8-12-8-12-15-6z", c)
    "flamingo" -> at(0, 0, 0, 0.92, fill(LEAF_PATHS.getValue("heart"), a)) + at(0, -10, 24, 1, fill("M-6 0C-8-20-6-46 0-52C6-46 8-20 6 0z", b))
    "spathe" -> fill("M0 0C-34-20-34-72 0-108C34-72 34-20 0 0z", a) + fill("M-7-14C-10-34-8-58 0-62C8-58 10-34 7-14z", b)
    "calla" -> fill("M0 0C-14-20-44-50-34-78C-18-96 16-92 34-112C44-70 16-30 0 0z", a) + fill("M-5-44C-6-64-2-84 3-88C8-82 6-60 5-44z", b)
    "crane" -> fill("M0 0C-6-12 10-18 72-22C48-2 20 6 0 0z", "#2C6B52") +
        listOf(-52, -28, -4).parts { r -> at(4, -10, r + 8, 0.8, fill("M0 0C-14-24-12-60 0-88C12-60 14-24 0 0z", a)) } +
        at(6, -10, 42, 0.62, fill("M0 0C-14-24-12-60 0-88C12-60 14-24 0 0z", b))
    "ball" -> dot(0, -30, 44, a) + florets(24, 40, 40, 8.5, listOf(b, c, b), -30)
    "umbel" -> fill("M0 0L-46-28C-44-58 44-58 46-28z", a) + florets(18, 42, 13, 7.5, listOf(b, c, b), -38)
    "spike" -> fill("M0 0C-17-12-17-92 0-128C17-92 17-12 0 0z", a) + (0..7).toList().parts { i ->
        val w = 12 - abs(i - 2) * 1.5
        dot(-w, -10 - i * 14, 6.4 - i * 0.45, b) + dot(w, -16 - i * 14, 6.4 - i * 0.45, c)
    }
    "bells" -> line("M0 0V-140", c, 5) + (0..5).toList().parts { i ->
        val s = 0.5 - i * 0.055
        val bell = fill("M0 0C-20-4-22-34-30-66H30C22-34 20-4 0 0z", a) + fill("M-30-66H30L22-58H-22z", b)
        at(0, -14 - i * 22, 128, s, bell) + at(0, -22 - i * 22, -128, s, bell)
    }
    "panicle" -> fill("M0 0C-48-8-42-40 0-122C42-40 48-8 0 0z", a) + (0..21).toList().parts { i ->
        val y = 1 - kotlin.math.sqrt((i + 0.5) / 22)
        dot(sin(i * 2.4) * 34 * (1 - y), -14 - y * 98, 7.5, if (i % 3 != 0) b else c)
    }
    "plume" -> fill("M0 0C-20-20-18-96 4-140C22-92 18-20 0 0z", a) +
        line("M0-14L-12-34M2-14L14-34M0-40L-12-62M2-40L15-62M1-68L-9-88M3-68L14-88M2-92L-4-108", b, 3.5)
    "fluff" -> ring(20, "M0 0L-3-46L0-50L3-46z", a) + dot(0, 0, 26, b)
    "bracts" -> ring(6, "M0 0C-24-14-22-44 0-64C22-44 24-14 0 0z", a) + "<g transform=\"scale(.66)\">${ring(5, "M0 0C-24-14-22-44 0-64C22-44 24-14 0 0z", b, 30)}</g>" +
        dot(-5, -3, 5, c) + dot(6, -2, 5, c) + dot(0, 6, 5, c)
    "passion" -> ring(10, PETAL, a) + ring(28, "M0-8L-1.5-34L1.5-34z", b) + dot(0, 0, 11, c) + line("M0 0V-18M0 0L16 9M0 0L-16 9", "#3A1552", 4)
    "cyclamen" -> fill("M-3 0C-20-20-46-40-34-70C-18-60-8-34 0-8zM3 0C20-20 46-40 34-70C18-60 8-34 0-8z", a) +
        fill("M0 0C-22-30-16-64 0-82C16-64 22-30 0 0z", b) + fill("M-11 2C-10-10 10-10 11 2z", c)
    "tube" -> fill("M-6 0C-14-26-14-60-20-78C-8-86 10-84 20-74C12-54 14-26 6 0z", a) + fill("M-7 4C-15-10-14-28-12-36H12C14-28 15-10 7 4z", b)
    "lantern" -> fill("M-5 0C-14-10-12-24-6-32C-10-46-12-56 0-62C12-56 10-46 6-32C12-24 14-10 5 0z", a) + dot(0, -58, 6, b)
    "torch" -> fill("M0 0C-22-10-22-96 0-120C22-96 22-10 0 0z", a) + fill("M0 0C-20-10-22-30-20-46Q0-56 20-46C22-30 20-10 0 0z", b) +
        line("M-14-24L-20-12M0-28V-14M14-24L20-12M-14-52L-20-40M0-56V-42M14-52L20-40M-10-80L-15-68M10-80L15-68", c, 3.5)
    "vase" -> listOf(-70, 70, -42, 42, -18, 18, 0).partsIndexed { i, r ->
        "<path d=\"M0 0C-15-22-13-58 0-84C13-58 15-22 0 0z\" fill=\"${if (i % 2 != 0) b else a}\" transform=\"rotate($r)\"/>"
    } + dot(0, -36, 7, c)
    "drops" -> line("M0 0V-104", a, 4) + (0..4).toList().parts { i ->
        val odd = i % 2 != 0
        dot(if (odd) 11 else -11, -18 - i * 18, 11 - i, if (odd) b else c)
    } + dot(0, -106, 6, b)
    "pea" -> fill("M0-6C-30-6-46-30-34-50C-22-60-6-54 0-44C6-54 22-60 34-50C46-30 30-6 0-6z", a) +
        fill("M0 0C-18-4-22-24-12-32C-4-36 4-36 12-32C22-24 18-4 0 0z", b)
    "heartdrop" -> fill("M0-88C-30-104-50-74-40-52C-32-34-12-24 0-14C12-24 32-34 40-52C50-74 30-104 0-88z", a) +
        fill("M0 6C-10-4-10-16 0-26C10-16 10-4 0 6z", b)
    "coin" -> listOf(-20 to -26, 20 to -34, 0 to -66).parts { (x, y) ->
        "<ellipse cx=\"$x\" cy=\"$y\" rx=\"19\" ry=\"23\" fill=\"$a\" stroke=\"$b\" stroke-width=\"4\"/>"
    }
    "carrot" -> listOf(-46, 0, 46).parts { x -> fill("M${x - 20} 0C${x - 26}-26 ${x + 26}-26 ${x + 20} 0z", if (x != 0) b else a) }
    "paddlepod" -> fill("M0 0C-13-10-15-70 0-96C15-70 13-10 0 0z", a) +
        listOf(-24, -42, -60, -76).partsIndexed { i, y -> dot(0, y, 6 - i * 0.5, b) }
    "cucumber" -> fill("M-12 0C-20-10-20-82-9-94C-4-99 4-99 9-94C20-82 20-10 12 0z", a) + line("M-7-14V-78M5-20V-84", b, 2.6)
    "cob" -> fill("M0 0C-24-8-24-84 0-100C24-84 24-8 0 0z", a) +
        listOf(-22, -38, -54, -70).parts { y -> listOf(-10, 0, 10).parts { x -> dot(x, y, 4, b) } } +
        fill("M0 6C-34-2-32-50-22-66C-18-40-10-20 0-12C10-20 18-40 22-66C32-50 34-2 0 6z", "#2FA866")
    "artichoke" -> (0..8).toList().parts { i -> "<path d=\"M0-46L-3-92L3-92z\" fill=\"$c\" transform=\"rotate(${raw((i * 40 - 160) / 5.0)} 0 -30)\"/>" } +
        fill("M0 0C-44-6-44-56-14-66H14C44-56 44-6 0 0z", a) +
        listOf(-20 to -8, 20 to -8, 0 to -4, -11 to -24, 11 to -24, 0 to -40).parts { (x, y) -> fill("M$x ${y}q-14-10 0-26q14 16 0 26z", b) }
    "berry" -> dot(0, -22, 24, a) + dot(-8, -30, 6, b)
    "berries" -> line("M0 0V-30M0-10L-20-28M0-10L20-28", c, 4) + dot(-22, -36, 17, a) + dot(22, -36, 17, a) + dot(0, -48, 17, a) +
        dot(-27, -41, 4, b) + dot(17, -41, 4, b) + dot(-5, -53, 4, b)
    "lemon" -> fill("M0 4C-10-2-34-8-34-36C-34-62-10-70 0-80C10-70 34-62 34-36C34-8 10-2 0 4z", a) + line("M-20-32C-20-46-14-52-8-56", b, 5)
    "tomato" -> dot(0, -38, 40, a) +
        line("M-24-44C-22-56-14-62-8-64", b, 5) + "<g transform=\"translate(0-2)scale(.5)\">${ring(5, "M0 0L-9-26L0-44L9-26z", c)}</g>"
    "pepper" -> fill("M0 0C-34-6-38-40-28-70C-22-100-4-96 0-90C4-96 22-100 28-70C38-40 34-6 0 0z", a) +
        line("M-17-28C-19-46-16-62-12-70", b, 5) + fill("M-14 2C-10-10 10-10 14 2L4 4V14H-4V4z", c)
    "strawberry" -> fill("M0 0C-44-4-36-54 0-88C36-54 44-4 0 0z", a) +
        listOf(-16 to -22, 0 to -30, 16 to -22, -9 to -46, 9 to -46, 0 to -64).parts { (x, y) -> dot(x, y, 3, b) } +
        ring(5, "M0 0C-8-6-6-22 0-28C6-22 8-6 0 0z", c, 36)
    "raspberry" -> florets(16, 22, 28, 9.5, listOf(a, b, a), -34) + ring(5, "M0 0C-6-6-5-16 0-22C5-16 6-6 0 0z", c, 36)
    "apple" -> fill("M0-6C-14 6-42 0-42-34C-42-66-14-74 0-64C14-74 42-66 42-34C42 0 14 6 0-6z", a) +
        line("M-26-32C-26-44-20-52-14-54", b, 5) + line("M0-6V8", c, 5)
    "grapes" -> listOf(
        -24 to -14, 0 to -12, 24 to -14, -12 to -34, 12 to -34, -24 to -30,
        24 to -30, 0 to -54, -14 to -56, 14 to -56, 0 to -76, -7 to -92,
    ).partsIndexed { i, (x, y) -> dot(x, y, 13, if (i % 3 != 0) a else b) }
    "pineapple" -> fill("M0 0C-34-2-36-78 0-84C36-78 34-2 0 0z", a) +
        line("M-27-20L18-74M-28-46L0-80M-12-4L29-54M6-2L30-30M27-20L-18-74M28-46L0-80M12-4L-29-54M-6-2L-30-30", b, 3) +
        listOf(-50, 50, -28, 28, 0).parts { r -> at(0, -78, r, 0.52, fill(LEAF_PATHS.getValue("narrow"), c)) }
    else -> error("unknown flower $shape")
}
