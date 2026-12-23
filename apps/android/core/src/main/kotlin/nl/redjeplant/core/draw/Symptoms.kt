package nl.redjeplant.core.draw

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.floor

private const val YELLOW = "#EFCB3A"
private const val BROWN = "#9A5B2E"
private const val WOOD = "#8A5A3C"
private const val GREY = "#A9A49A"

/**
 * Symptoms that change the drawing; the names are those of the plant DB. The others (spots, pests, something else) have
 * no drawing of their own. [droop] is how far the plant hangs, [growth] its size next to a healthy one.
 */
enum class DrawnSymptom(val droop: Double = 0.0, val growth: Double = 1.0) {
    yellow_leaves, drooping(droop = 1.0), brown_leaves, dull_leaves, small_leaves(growth = 0.75), leaf_drop;

    companion object {
        fun of(symptom: String?): DrawnSymptom? = entries.find { it.name == symptom }
    }
}

/**
 * The recipe of a plant with this symptom, for the tiles of the plant check. A port of apps/web/src/lib/draw/symptoms.ts;
 * the vectors in shared/conformance/drawings/ keep the two identical.
 */
fun Recipe.with(symptom: DrawnSymptom): Recipe = Recipe(
    layers.filterNot { symptom == DrawnSymptom.leaf_drop && gone(it) }.map { layer ->
        val fields = layer.json.toMutableMap()
        change(fields, layer.grow, symptom)
        Layer(JsonObject(fields))
    },
)

/** A bare plant has no flowers left either. Its crown becomes branches from the pot, which replace the trunk. */
private fun Recipe.gone(layer: Layer): Boolean =
    layer.grow == "spray" || layer.grow == "centre" || (layer.grow == "trunk" && layers.any { it.grow == "crown" })

/** See-through patterns (rgb with an alpha) keep their colour: they take on that of the leaf below. */
private fun mix(a: String, b: String, t: Double): String {
    if (!a.startsWith("#")) return a
    fun channel(hex: String, i: Int) = hex.substring(i, i + 2).toInt(16)
    return listOf(1, 3, 5).joinToString("", "#") { i ->
        floor(channel(a, i) * (1 - t) + channel(b, i) * t + 0.5).toInt().toString(16).padStart(2, '0').uppercase()
    }
}

private fun JsonElement.text() = jsonPrimitive.content
private fun MutableMap<String, JsonElement>.number(name: String) = getValue(name).jsonPrimitive.double

/** Six leaves in a row, so that every other one can differ whatever the number of colours was. */
private fun MutableMap<String, JsonElement>.recolour(grow: String, change: (String, Int) -> String) {
    fun six(colours: JsonElement) = colours.jsonArray.let { all -> JsonArray(List(6) { i -> JsonPrimitive(change(all[i % all.size].text(), i)) }) }
    get("leaf")?.jsonArray?.let { leaf -> put("leaf", JsonArray(leaf.mapIndexed { i, part -> if (i == 1) six(part) else part })) }
    get("colours")?.let { put("colours", six(it)) }
    // A cactus has no leaves: the plant itself changes, always, and not every other one.
    if (grow == "cactus") put("colour", JsonPrimitive(change(getValue("colour").text(), 1)))
}

private fun MutableMap<String, JsonElement>.scale(vararg factors: Pair<String, Double>) {
    for ((name, factor) in factors) if (name in this) put(name, JsonPrimitive(number(name) * factor))
}

private fun change(layer: MutableMap<String, JsonElement>, grow: String, symptom: DrawnSymptom) {
    val part = if (grow == "cactus") 0.6 else 1.0
    val leaf = layer["leaf"]?.jsonArray
    when (symptom) {
        DrawnSymptom.yellow_leaves -> layer.recolour(grow) { c, i -> if (i % 2 == 1) mix(c, YELLOW, part) else c }
        DrawnSymptom.drooping -> Unit
        DrawnSymptom.brown_leaves -> when {
            leaf != null -> {
                // Leaves made of several parts have no edge to colour, so some are brown all over.
                layer.recolour(grow) { c, i -> if (i % 3 == 1) BROWN else c }
                layer["leaf"] = JsonArray(layer.getValue("leaf").jsonArray.take(2) + JsonPrimitive("edge") + JsonPrimitive(BROWN))
            }
            grow == "blades" -> layer["edge"] = JsonPrimitive(BROWN)
            else -> layer.recolour(grow) { c, i -> if (i % 2 == 1) mix(c, BROWN, part) else c }
        }
        DrawnSymptom.dull_leaves -> {
            fun dull(c: JsonElement) = JsonPrimitive(mix(c.text(), GREY, 0.62))
            layer.recolour(grow) { c, _ -> mix(c, GREY, 0.62) }
            layer["leaf"]?.jsonArray?.let { all -> layer["leaf"] = JsonArray(all.mapIndexed { i, p -> if (i == 3) dull(p) else p }) }
            layer["back"]?.let { layer["back"] = dull(it) }
        }
        DrawnSymptom.small_leaves -> when {
            grow == "trunk" || grow == "centre" -> Unit
            "colours" in layer -> layer.scale("length" to 0.6, "width" to 0.6)
            else -> layer.scale("size" to 0.5, "height" to 0.72)
        }
        DrawnSymptom.leaf_drop -> {
            when {
                grow == "crown" -> {
                    val height = 306 - layer.number("y") + layer.number("ry") * 0.8
                    val size = layer.getValue("size")
                    layer.keys.retainAll(setOf("leaf"))
                    layer += mapOf(
                        "grow" to JsonPrimitive("branches"), "count" to JsonPrimitive(6), "height" to JsonPrimitive(height), "spread" to JsonPrimitive(34),
                        "size" to size, "per" to JsonPrimitive(1), "stem" to JsonPrimitive(WOOD), "width" to JsonPrimitive(6),
                    )
                }
                grow == "climb" -> layer.scale("gap" to 3.0)
                grow == "rosette" -> layer["rings"] = JsonPrimitive(1)
                grow == "branches" -> layer["per"] = JsonPrimitive(1)
                leaf != null || "colours" in layer -> layer["count"] = JsonPrimitive(2)
            }
            layer.remove("flower")
        }
    }
}
