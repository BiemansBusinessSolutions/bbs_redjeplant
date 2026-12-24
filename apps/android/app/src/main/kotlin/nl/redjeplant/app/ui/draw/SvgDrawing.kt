package nl.redjeplant.app.ui.draw

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.PathParser
import androidx.core.graphics.withSave
import java.util.concurrent.ConcurrentHashMap

/**
 * Draws the SVG that core's plant drawings are made of. Only what those use: paths, ellipses, circles, rectangles,
 * groups and `use`, with transforms, clip paths and masks that cut holes. Not a general SVG renderer.
 */
internal class SvgDrawing private constructor(private val nodes: List<Node>, private val defs: Map<String, List<Node>>) {
    /** [ink] is the text colour, for the stool (`currentColor`). */
    fun draw(canvas: Canvas, ink: Int) {
        val painter = Painter(canvas, ink)
        for (node in nodes) painter.draw(node, null)
    }

    private class Node(
        val tag: String,
        val attributes: Map<String, String>,
        val children: List<Node>,
    ) {
        val path: Path? by lazy { outline() }
        val matrix: Matrix? by lazy { attributes["transform"]?.let(::matrixOf) }

        /** The outline with the holes of its mask cut out. Kept, because a plant that moves is drawn for every frame. */
        @Volatile var holed: Path? = null

        private fun num(name: String) = attributes[name]?.toFloat() ?: 0f

        private fun outline(): Path? = when (tag) {
            "path" -> PathParser.createPathFromPathData(attributes.getValue("d"))
            "ellipse" -> ellipse(num("rx"), num("ry"))
            "circle" -> ellipse(num("r"), num("r"))
            "rect" -> Path().apply {
                val rx = num("rx")
                addRoundRect(num("x"), num("y"), num("x") + num("width"), num("y") + num("height"), rx, rx, Path.Direction.CW)
            }
            else -> null
        }

        private fun ellipse(rx: Float, ry: Float) = Path().apply {
            addOval(num("cx") - rx, num("cy") - ry, num("cx") + rx, num("cy") + ry, Path.Direction.CW)
        }
    }

    private inner class Painter(private val canvas: Canvas, private val ink: Int) {
        /** Clip paths and masks stand next to the shapes that use them. */
        private val cuts = HashMap<String, Node>()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun draw(node: Node, inheritedFill: String?) {
            when (node.tag) {
                "clipPath", "mask" -> cuts[node.attributes.getValue("id")] = node
                "use" -> grouped(node, defs.getValue(node.attributes.getValue("href").removePrefix("#")), inheritedFill)
                "g" -> grouped(node, node.children, node.attributes["fill"] ?: inheritedFill)
                else -> shape(node, inheritedFill)
            }
        }

        private fun grouped(node: Node, children: List<Node>, fill: String?) = canvas.withSave {
            node.matrix?.let(::concat)
            node.attributes["clip-path"]?.let { clipPath(cut(it).children.first().path!!) }
            for (child in children) draw(child, fill)
        }

        private fun cut(reference: String) = cuts.getValue(reference.removePrefix("url(#").removeSuffix(")"))

        private fun shape(node: Node, inheritedFill: String?) {
            var path = node.path!!
            node.attributes["mask"]?.let { reference ->
                path = node.holed ?: Path(path).also { whole ->
                    // The first shape of a mask is all white; the others cut holes.
                    for (hole in cut(reference).children.drop(1)) {
                        val shape = Path(hole.path!!)
                        hole.matrix?.let(shape::transform)
                        whole.op(shape, Path.Op.DIFFERENCE)
                    }
                    node.holed = whole
                }
            }
            canvas.withSave {
                node.matrix?.let(::concat)
                val fill = node.attributes["fill"] ?: inheritedFill ?: "#000000"
                if (fill != "none") {
                    paint.style = Paint.Style.FILL
                    paint.color = colour(fill)
                    drawPath(path, paint)
                }
                node.attributes["stroke"]?.let { stroke ->
                    paint.style = Paint.Style.STROKE
                    paint.color = colour(stroke)
                    paint.strokeWidth = node.attributes["stroke-width"]?.toFloat() ?: 1f
                    paint.strokeCap = if (node.attributes["stroke-linecap"] == "round") Paint.Cap.ROUND else Paint.Cap.BUTT
                    paint.strokeJoin = if (node.attributes["stroke-linejoin"] == "round") Paint.Join.ROUND else Paint.Join.MITER
                    paint.pathEffect = node.attributes["stroke-dasharray"]?.let { DashPathEffect(numbers(it).toFloatArray(), 0f) }
                    drawPath(path, paint)
                    paint.pathEffect = null
                }
            }
        }

        private fun colour(value: String): Int = when {
            value == "currentColor" -> ink
            value.startsWith("#") && value.length == 4 -> Color.parseColor("#" + value.drop(1).map { "$it$it" }.joinToString(""))
            value.startsWith("#") -> Color.parseColor(value)
            value.startsWith("rgb(") -> numbers(value).let { (r, g, b, a) -> Color.argb((a * 255).toInt(), r.toInt(), g.toInt(), b.toInt()) }
            else -> error("unknown colour $value")
        }
    }

    companion object {
        // Leaves and flowers are the same text in every drawing of a species, whatever its droop: parse them once.
        private val parts = ConcurrentHashMap<String, List<Node>>()

        /** Of text without parts. */
        fun parse(svg: String) = SvgDrawing(Parser(svg).nodes(), emptyMap())

        fun parse(drawing: nl.redjeplant.core.draw.Drawing, withLegs: Boolean = true): SvgDrawing {
            if (parts.size > 1500) parts.clear()
            return SvgDrawing(
                Parser(drawing.body(withLegs)).nodes(),
                drawing.defs.mapValues { (_, svg) -> parts.getOrPut(svg) { Parser(svg).nodes() } },
            )
        }

        private val NUMBER = Regex("-?(?:\\d+\\.?\\d*|\\.\\d+)")
        private fun numbers(s: String) = NUMBER.findAll(s).map { it.value.toFloat() }.toList()

        private val TRANSFORM = Regex("(\\w+)\\(([^)]*)\\)")
        private fun matrixOf(transform: String) = Matrix().apply {
            for (step in TRANSFORM.findAll(transform)) {
                val v = numbers(step.groupValues[2])
                when (step.groupValues[1]) {
                    "translate" -> preTranslate(v[0], v.getOrElse(1) { 0f })
                    "scale" -> preScale(v[0], v.getOrElse(1) { v[0] })
                    "rotate" -> if (v.size == 3) preRotate(v[0], v[1], v[2]) else preRotate(v[0])
                    else -> error("unknown transform $transform")
                }
            }
        }
    }

    /** Reads the tags; the text has no entities, comments or character data. */
    private class Parser(private val svg: String) {
        private var i = 0

        fun nodes(): List<Node> {
            val out = ArrayList<Node>()
            while (i < svg.length && !svg.startsWith("</", i)) out += node()
            return out
        }

        private fun node(): Node {
            check(svg[i] == '<') { "expected a tag at $i in $svg" }
            var end = ++i
            while (svg[end].isLetter()) end++
            val tag = svg.substring(i, end)
            i = end
            val attributes = HashMap<String, String>()
            while (svg[i] == ' ') {
                val equals = svg.indexOf('=', i)
                val close = svg.indexOf('"', equals + 2)
                attributes[svg.substring(i + 1, equals)] = svg.substring(equals + 2, close)
                i = close + 1
            }
            if (svg[i] == '/') {
                i += 2
                return Node(tag, attributes, emptyList())
            }
            i++
            val children = nodes()
            i = svg.indexOf('>', i) + 1
            return Node(tag, attributes, children)
        }
    }
}
