package nl.redjeplant.core.cutout

import kotlin.experimental.and
import kotlin.experimental.inv
import kotlin.experimental.or

/** One mask of the model: positive on the plant, row by row. [iou] is how good the model thinks it is. */
class Mask(val width: Int, val height: Int, val logits: FloatArray, val iou: Float)

/** The box around what is visible, as fractions of the photo. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Which part of a photo is the plant: from the numbers of the model to 256 x 256 bits (shared/cutout/README.md). The site does
 * the same (lib/cutout/mask.ts); shared/conformance/cutout/ compares both.
 */
object Cutout {
    const val SIDE = 256
    const val BYTES = SIDE * SIDE / 8

    private class Area(val width: Int, val height: Int, val on: BooleanArray) {
        val share get() = on.count { it }.toDouble() / on.size
        fun inverse() = Area(width, height, BooleanArray(on.size) { !on[it] })
    }

    private class Found(val area: Area, val value: Double)

    fun isOn(cutout: ByteArray, x: Int, y: Int): Boolean = cutout[(y * SIDE + x) shr 3].toInt() and (0x80 shr (x and 7)) != 0

    /** The plant, of all masks of all prompts; null when there is none to be found. */
    fun best(masks: List<Mask>): ByteArray? = highest(masks) { mask, smoothed ->
        val area = filled(withoutSmall(Area(mask.width, mask.height, BooleanArray(smoothed.size) { smoothed[it] > 1 })) { 0.05 * it })
        Found(area, score(smoothed, area, mask.iou))
    }

    /** What belongs to the point (fractions of the photo), of the masks for that point. */
    fun part(masks: List<Mask>, x: Double, y: Double): ByteArray? = highest(masks) { mask, smoothed ->
        val (labels, _) = areas(Area(mask.width, mask.height, BooleanArray(smoothed.size) { smoothed[it] > 0.5 }))
        val label = labels[minOf(mask.height - 1, (y * mask.height).toInt()) * mask.width + minOf(mask.width - 1, (x * mask.width).toInt())]
        if (label == 0) return@highest null
        val area = filled(Area(mask.width, mask.height, BooleanArray(labels.size) { labels[it] == label }))
        Found(area, sure(smoothed, 1.5f) + 0.3 * mask.iou + 0.2 * minOf(1.0, 4 * area.share))
    }

    /** Adds the part that was tapped, or takes it away when that point was in the cut-out. */
    fun tapped(cutout: ByteArray, area: ByteArray, x: Double, y: Double): ByteArray {
        fun at(value: Double) = minOf(SIDE - 1, (value * SIDE).toInt())
        if (!isOn(cutout, at(x), at(y))) return ByteArray(BYTES) { cutout[it] or area[it] }
        fun on(px: Int, py: Int) = px in 0 until SIDE && py in 0 until SIDE && isOn(area, px, py)
        val left = cutout.copyOf()
        for (py in 0 until SIDE) for (px in 0 until SIDE) {
            if (on(px, py) || on(px - 1, py) || on(px + 1, py) || on(px, py - 1) || on(px, py + 1)) {
                val i = (py * SIDE + px) shr 3
                left[i] = left[i] and (0x80 shr (px and 7)).toByte().inv()
            }
        }
        return left
    }

    /** How visible each pixel is, 0 to 255, with a soft edge. */
    fun alpha(cutout: ByteArray): IntArray {
        val on = FloatArray(SIDE * SIDE) { if (isOn(cutout, it % SIDE, it / SIDE)) 1f else 0f }
        val soft = smooth(Mask(SIDE, SIDE, on, 0f))
        return IntArray(soft.size) { ((soft[it] - 0.35f) / 0.4f * 255).toInt().coerceIn(0, 255) }
    }

    fun box(cutout: ByteArray): Box {
        var (left, top) = SIDE to SIDE
        var (right, bottom) = 0 to 0
        for (y in 0 until SIDE) for (x in 0 until SIDE) if (isOn(cutout, x, y)) {
            left = minOf(left, x)
            top = minOf(top, y)
            right = maxOf(right, x + 1)
            bottom = maxOf(bottom, y + 1)
        }
        val side = SIDE.toFloat()
        return if (right == 0) Box(0f, 0f, 1f, 1f) else Box(left / side, top / side, right / side, bottom / side)
    }

    private fun highest(masks: List<Mask>, judge: (Mask, FloatArray) -> Found?): ByteArray? =
        masks.mapNotNull { judge(it, smooth(it)) }.maxByOrNull { it.value }?.let { stretched(it.area) }?.takeIf { bits -> bits.any { it != 0.toByte() } }

    private fun smooth(mask: Mask): FloatArray {
        fun blur(from: FloatArray, length: Int, step: Int, lines: Int, lineStep: Int): FloatArray {
            val to = FloatArray(from.size)
            for (line in 0 until lines) {
                fun at(i: Int) = from[line * lineStep + i.coerceIn(0, length - 1) * step]
                for (i in 0 until length) to[line * lineStep + i * step] = (at(i - 2) + 4 * at(i - 1) + 6 * at(i) + 4 * at(i + 1) + at(i + 2)) / 16
            }
            return to
        }
        return blur(blur(mask.logits, mask.width, 1, mask.height, mask.width), mask.height, mask.width, mask.width, 1)
    }

    /** Numbers the areas of pixels that touch by a side, from 1, with the size of each. */
    private fun areas(area: Area): Pair<IntArray, List<Int>> {
        val (width, height, on) = Triple(area.width, area.height, area.on)
        val labels = IntArray(on.size)
        val sizes = mutableListOf(0)
        val todo = IntArray(on.size)
        for (start in on.indices) {
            if (!on[start] || labels[start] != 0) continue
            val label = sizes.size
            var waiting = 0
            var size = 0
            fun visit(i: Int) {
                if (on[i] && labels[i] == 0) {
                    labels[i] = label
                    todo[waiting++] = i
                }
            }
            visit(start)
            while (waiting > 0) {
                val i = todo[--waiting]
                size++
                if (i % width > 0) visit(i - 1)
                if (i % width < width - 1) visit(i + 1)
                if (i >= width) visit(i - width)
                if (i < width * (height - 1)) visit(i + width)
            }
            sizes += size
        }
        return labels to sizes
    }

    private fun withoutSmall(area: Area, least: (largest: Int) -> Double): Area {
        val (labels, sizes) = areas(area)
        val min = least(sizes.max())
        return Area(area.width, area.height, BooleanArray(labels.size) { area.on[it] && sizes[labels[it]] >= min })
    }

    private fun filled(area: Area) = withoutSmall(area.inverse()) { 25.0 }.inverse()

    /** How little the area depends on where the border is drawn. */
    private fun sure(smoothed: FloatArray, margin: Float) = smoothed.count { it > margin }.toDouble() / maxOf(1, smoothed.count { it > -margin })

    private fun score(smoothed: FloatArray, area: Area, iou: Float): Double {
        val top = (0 until area.width).count { area.on[it] }.toDouble() / area.width
        val sides = (0 until area.height).sumOf { y -> listOf(y * area.width, (y + 1) * area.width - 1).count { area.on[it] } }.toDouble() / area.height
        val share = area.share
        return sure(smoothed, 2f) + 0.5 * iou - 0.2 * (top + sides) + 0.3 * minOf(share, 0.4) - if (share < 0.1 || share > 0.75) 0.6 else 0.0
    }

    private fun stretched(area: Area): ByteArray {
        val bits = ByteArray(BYTES)
        for (y in 0 until SIDE) for (x in 0 until SIDE) if (area.on[y * area.height / SIDE * area.width + x * area.width / SIDE]) {
            val i = (y * SIDE + x) shr 3
            bits[i] = bits[i] or (0x80 shr (x and 7)).toByte()
        }
        return bits
    }
}
