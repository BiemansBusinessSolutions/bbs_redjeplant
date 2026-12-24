package nl.redjeplant.core.draw

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.userdb.PlantLook
import kotlin.math.sqrt

/** One way of growing, with its settings by name as in apps/web/src/lib/draw/plant.ts (`Layer`). */
class Layer internal constructor(internal val json: JsonObject) {
    val grow: String = text("grow")
    internal val leaf: Leaf? = json["leaf"]?.jsonArray?.let(::Leaf)
    internal val flower: Flower? = json["flower"]?.jsonArray?.let(::Flower)
    private val numbers = HashMap<String, Double>()

    internal fun text(name: String): String = textOrNull(name) ?: error("$name is missing in $json")
    internal fun textOrNull(name: String): String? = json[name]?.jsonPrimitive?.content
    internal fun texts(name: String): List<String> = json.getValue(name).jsonArray.map { it.jsonPrimitive.content }
    internal fun flag(name: String): Boolean = json[name]?.jsonPrimitive?.boolean ?: false
    internal fun has(name: String): Boolean = name in json
    internal fun num(name: String): Double = numbers.getOrPut(name) { json[name]?.jsonPrimitive?.double ?: error("$name is missing in $json") }
    internal fun num(name: String, default: Number): Double = if (has(name)) num(name) else default.toDouble()
    internal fun count(name: String): Int = num(name).toInt()
}

/** Shape, colours (alternated between leaves), pattern and the colour of the pattern. */
internal class Leaf(json: JsonArray) {
    val shape: String = json[0].jsonPrimitive.content
    val colours: List<String> = json[1].jsonArray.map { it.jsonPrimitive.content }
    val patternColour: String? = json.getOrNull(3)?.jsonPrimitive?.content
    val pattern: String = json.getOrNull(2)?.jsonPrimitive?.content ?: if (patternColour != null) "veins" else "rib"
}

/** Shape, main colour, second colour, heart. */
internal class Flower(json: JsonArray) {
    val shape: String = json[0].jsonPrimitive.content
    val a: String = json[1].jsonPrimitive.content
    val b: String = json[2].jsonPrimitive.content
    val c: String = json[3].jsonPrimitive.content
}

/** How one plant is drawn: layers of growth, from back to front. */
class Recipe internal constructor(val layers: List<Layer>) {
    /** Worked out from the upright plant, so that a plant does not shrink or grow while it perks up. */
    internal val scale: Double by lazy { PlantDrawer(this, 0.0).fit() }

    companion object {
        /** Nothing in the pot, for a picture of the pot alone. */
        val NOTHING = Recipe(emptyList())
    }
}

/**
 * A pot: its colour, one of the shapes in [Recipes.potShapes] and what stands on it, in the colour that was chosen for that
 * (see [decorationColour]). [scale] is its size and [growth] that of the plant in it; 1 is the usual size.
 */
data class Pot(
    val colour: String,
    val shape: Int,
    val decoration: String? = null,
    val decorationColour: String? = null,
    val scale: Double = 1.0,
    val growth: Double = 1.0,
)

/** How each plant is drawn (shared/drawings/recipes.json). */
class Recipes private constructor(
    private val recipes: Map<String, JsonArray>,
    private val genera: Map<String, String>,
    private val plain: JsonArray,
    private val pots: List<String>,
    /** Every colour a pot and what stands on it can have, by the name in the user DB. */
    val potColours: Map<String, String>,
    /** Names in the user DB, in the order of [Pot.shape]. */
    val potShapes: List<String>,
    val potDecorations: List<String>,
    /** The species the guide opens with, by scientific name; the rest follows by name. */
    val frontRow: List<String>,
    /** Three plants for the start screen; another trio every day. */
    val trios: List<List<String>>,
) {
    private val known = HashMap<String, Recipe>()

    /** Every scientific name with its own drawing. */
    val drawn: Set<String> get() = recipes.keys

    /** The recipe for a species; a relative's when it has none of its own, or else a plain leafy plant. */
    @Synchronized
    fun of(scientificName: String): Recipe = known.getOrPut(scientificName) {
        val json = recipes[scientificName] ?: genera[scientificName.substringBefore(' ')]?.let(recipes::getValue) ?: plain
        Recipe(json.map { Layer(it.jsonObject) })
    }

    /** The same plant always stands in the same pot. The seed is the id of the plant, or the species' name in the guide. */
    fun pot(seed: String): Pot {
        var h = 7u
        var i = 0
        while (i < seed.length) {
            // The web hashes the first UTF-16 unit of each code point.
            h = h * 31u + seed[i].code.toUInt()
            i += Character.charCount(seed.codePointAt(i))
        }
        return Pot(pots[(h % pots.size.toUInt()).toInt()], ((h shr 5) % 3u).toInt())
    }

    /** How to draw a pot and its plant: what was chosen, and for the rest what [pot] picks for this seed. */
    fun pot(seed: String, look: PlantLook): Pot {
        val own = pot(seed)
        // Centimetres to sizes on the drawing. The steps are smaller than in real life, so that a plant of 20 cm can
        // still be seen next to one of 150 cm. Without a pot width, the pot follows the plant half way.
        val growth = look.heightCm?.let { sqrt(it / 150.0).coerceIn(0.25, 1.0) } ?: 1.0
        return Pot(
            colour = potColours[look.potColour] ?: own.colour,
            shape = potShapes.indexOf(look.potShape).takeIf { it >= 0 } ?: own.shape,
            decoration = look.potDecoration?.takeIf { it in potDecorations },
            decorationColour = potColours[look.potDecorationColour],
            scale = look.potDiameterCm?.let { sqrt(it / 17.0).coerceIn(0.6, 1.4) } ?: ((1 + growth) / 2),
            growth = growth,
        )
    }

    companion object {
        private fun texts(json: JsonElement) = json.jsonArray.map { it.jsonPrimitive.content }

        fun parse(json: String): Recipes {
            val root = Json.parseToJsonElement(json).jsonObject
            return Recipes(
                recipes = root.getValue("recipes").jsonObject.mapValues { it.value.jsonArray },
                genera = root.getValue("genera").jsonObject.mapValues { it.value.jsonPrimitive.content },
                plain = root.getValue("plain").jsonArray,
                pots = texts(root.getValue("pots")),
                potColours = root.getValue("potColours").jsonObject.mapValues { it.value.jsonPrimitive.content },
                potShapes = texts(root.getValue("potShapes")),
                potDecorations = texts(root.getValue("potDecorations")),
                frontRow = texts(root.getValue("frontRow")),
                trios = root.getValue("trios").jsonArray.map(::texts),
            )
        }
    }
}
