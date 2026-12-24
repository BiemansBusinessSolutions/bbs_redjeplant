package nl.redjeplant.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.draw.Act
import nl.redjeplant.core.draw.DrawnSymptom
import nl.redjeplant.core.draw.Moment
import nl.redjeplant.core.draw.Pot
import nl.redjeplant.core.draw.Recipes
import nl.redjeplant.core.draw.Swing
import nl.redjeplant.core.draw.drawPlant
import nl.redjeplant.core.draw.n
import nl.redjeplant.core.draw.onPhoto
import nl.redjeplant.core.draw.plantSpots
import nl.redjeplant.core.draw.with
import nl.redjeplant.core.userdb.PlantLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/** The Kotlin drawings are the web app's drawings, character for character (shared/conformance/drawings/). */
class DrawingConformanceTest {
    private val recipes = Recipes.parse(Shared.file("drawings/recipes.json").readText())
    private val vectors = Shared.json("conformance/drawings/drawings.json").jsonObject
    private val drawings = vectors.getValue("drawings").jsonObject

    private fun checksum(svg: String) =
        MessageDigest.getInstance("SHA-256").digest(svg.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    @Test
    fun everyDrawingIsTheSame() {
        assertTrue(drawings.size > 400)
        val droops = vectors.getValue("droops").jsonArray.map { it.jsonPrimitive.double }
        val different = drawings.entries.withIndex().flatMap { (i, entry) ->
            val expected = entry.value.jsonObject.getValue("svg").jsonArray.map { it.jsonPrimitive.content }
            droops.zip(expected).mapNotNull { (droop, sum) ->
                val svg = drawPlant(recipes.of(entry.key), droop, Pot("#FF5A36", i % 3)).svg()
                System.getProperty("rjp.dumpDrawings")?.let { java.io.File(it, "${entry.key}@$droop.svg").writeText(svg) }
                "${entry.key} at droop $droop".takeIf { checksum(svg) != sum }
            }
        }
        assertEquals(emptyList<String>(), different)
    }

    @Test
    fun spotsAreTheSame() {
        for ((name, vector) in drawings) {
            val expected = vector.jsonObject.getValue("spots").jsonArray.map { it.jsonPrimitive.int.toLong() }
            val s = plantSpots(recipes.of(name))
            assertEquals(name, expected, listOf(s.leafLeft, s.leafRight, s.lowLeft).flatMap { listOf(Math.round(it.x), Math.round(it.y)) })
        }
    }

    @Test
    fun potsAreTheSame() {
        for ((seed, pot) in vectors.getValue("pots").jsonObject) {
            val expected = Pot(pot.jsonObject.getValue("pot").jsonPrimitive.content, pot.jsonObject.getValue("potShape").jsonPrimitive.int)
            assertEquals(seed, expected, recipes.pot(seed))
        }
    }

    private fun look(json: JsonObject): PlantLook {
        fun text(name: String) = json.getValue(name).jsonPrimitive.contentOrNull
        return PlantLook(
            text("potColour"), text("potShape"), text("potDecoration"), text("potDecorationColour"),
            text("potDiameterCm")?.toInt(), text("heightCm")?.toInt(), text("drawing"),
        )
    }

    @Test
    fun chosenLooksAreTheSame() {
        val names = vectors.getValue("looksOn").jsonArray.map { it.jsonPrimitive.content }
        for (vector in vectors.getValue("looks").jsonArray.map { it.jsonObject }) {
            val json = vector.getValue("look").jsonObject
            val look = look(json)
            val sums = names.flatMap { name -> listOf(0.0, 0.4).map { checksum(drawPlant(recipes.of(name), it, recipes.pot(name, look)).svg()) } }
            assertEquals(json.toString(), vector.getValue("svg").jsonArray.map { it.jsonPrimitive.content }, sums)
        }
    }

    @Test
    fun symptomsAreTheSame() {
        val different = vectors.getValue("symptoms").jsonObject.entries.mapNotNull { (name, sum) ->
            val svg = DrawnSymptom.entries.joinToString("") { drawPlant(recipes.of(name).with(it), it.droop, Pot("#FF5A36", 0, growth = it.growth), sad = true).svg() }
            name.takeIf { checksum(svg) != sum.jsonPrimitive.content }
        }
        assertEquals(emptyList<String>(), different)
    }

    @Test
    fun whatAPlantDoesIsTheSame() {
        val names = vectors.getValue("looksOn").jsonArray.map { it.jsonPrimitive.content }
        val looks = vectors.getValue("looks").jsonArray.map { look(it.jsonObject.getValue("look").jsonObject) }
        val acts = vectors.getValue("acts").jsonObject
        assertEquals(Act.entries.map { it.name }.toSet(), acts.keys)
        for (act in Act.entries) {
            val vector = acts.getValue(act.name).jsonObject
            val moments = vector.getValue("ms").jsonArray.map { Moment(act, it.jsonPrimitive.double) }
            names.forEachIndexed { i, name ->
                val expected = vector.getValue("svg").jsonArray[i].jsonArray.map { it.jsonPrimitive.content }
                moments.zip(expected).forEach { (moment, sum) ->
                    val svg = drawPlant(recipes.of(name), 0.6, recipes.pot(name, looks[i * 3]), moment = moment).svg()
                    System.getProperty("rjp.dumpDrawings")?.let { java.io.File(it, "$name-${act.name}-${moment.ms.toInt()}.svg").writeText(svg) }
                    assertEquals("$name, $moment", sum, checksum(svg))
                }
            }
            val photo = moments.joinToString("") { moment -> moment.onPhoto().let { "${it.scene}|${n(it.up)}|${n(it.turn)}|${n(it.stretch * 100)}" } }
            assertEquals(act.name, vector.getValue("photo").jsonPrimitive.content, checksum(photo))
        }
    }

    @Test
    fun legsSwingTheSame() {
        val expected = vectors.getValue("swing").jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive.int.toLong() } }
        val pairs = Swing.pairs()
        val seen = (0 until 180).mapNotNull { i ->
            val speed = if (i < 20) 900.0 else if (i in 80 until 95) -3000.0 else 0.0
            pairs.forEach { it.step(speed, 1.0 / 60) }
            if (i % 6 != 5) null else
                pairs.flatMap { pair -> pair.legs.let { listOf(it.left.thigh, it.left.shin, it.right.thigh, it.right.shin) }.map { Math.round(it) } }
        }
        assertEquals(expected, seen)
        assertTrue(pairs.none { it.still })
        repeat(600) { pairs.forEach { it.step(0.0, 1.0 / 60) } }
        assertTrue(pairs.all { it.still })
    }

    @Test
    fun borrowsTheDrawingOfARelative() {
        assertTrue("Monstera obliqua" !in recipes.drawn)
        val relative = recipes.drawn.first { it.startsWith("Monstera ") }
        assertEquals(drawPlant(recipes.of(relative)).svg(), drawPlant(recipes.of("Monstera obliqua")).svg())
    }
}
