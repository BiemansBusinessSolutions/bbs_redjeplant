package nl.redjeplant.core

import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.draw.DrawnSymptom
import nl.redjeplant.core.draw.Pot
import nl.redjeplant.core.draw.Recipes
import nl.redjeplant.core.draw.drawPlant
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

    @Test
    fun chosenLooksAreTheSame() {
        val names = vectors.getValue("looksOn").jsonArray.map { it.jsonPrimitive.content }
        for (vector in vectors.getValue("looks").jsonArray.map { it.jsonObject }) {
            val json = vector.getValue("look").jsonObject
            fun text(name: String) = json.getValue(name).jsonPrimitive.contentOrNull
            val look = PlantLook(
                text("potColour"), text("potShape"), text("potDecoration"),
                text("potDiameterCm")?.toInt(), text("heightCm")?.toInt(), text("drawing"),
            )
            val sums = names.flatMap { name -> listOf(0.0, 0.4).map { checksum(drawPlant(recipes.of(name), it, recipes.pot(name, look)).svg()) } }
            assertEquals(json.toString(), vector.getValue("svg").jsonArray.map { it.jsonPrimitive.content }, sums)
        }
    }

    @Test
    fun symptomsAreTheSame() {
        val different = vectors.getValue("symptoms").jsonObject.entries.mapNotNull { (name, sum) ->
            val svg = DrawnSymptom.entries.joinToString("") { drawPlant(recipes.of(name).with(it), it.droop, Pot("#FF5A36", 0, growth = it.growth)).svg() }
            name.takeIf { checksum(svg) != sum.jsonPrimitive.content }
        }
        assertEquals(emptyList<String>(), different)
    }

    @Test
    fun borrowsTheDrawingOfARelative() {
        assertTrue("Monstera obliqua" !in recipes.drawn)
        val relative = recipes.drawn.first { it.startsWith("Monstera ") }
        assertEquals(drawPlant(recipes.of(relative)).svg(), drawPlant(recipes.of("Monstera obliqua")).svg())
    }
}
