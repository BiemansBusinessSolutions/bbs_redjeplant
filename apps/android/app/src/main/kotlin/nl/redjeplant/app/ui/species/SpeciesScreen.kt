package nl.redjeplant.app.ui.species

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.FactIcons
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.common.BackButton
import nl.redjeplant.app.ui.common.FactRow
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.MainButton
import nl.redjeplant.app.ui.common.Notice
import nl.redjeplant.app.ui.common.Page
import nl.redjeplant.app.ui.common.Section
import nl.redjeplant.app.ui.common.Stage
import nl.redjeplant.app.ui.common.nameStyle
import nl.redjeplant.app.ui.draw.LocalPlantDrawings
import nl.redjeplant.app.ui.draw.Plant
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.care.Reminders
import nl.redjeplant.core.draw.PlantSpots
import nl.redjeplant.core.draw.Spot
import nl.redjeplant.core.draw.plantSpots
import nl.redjeplant.core.plantdb.CareProfile
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.userdb.ReminderKind

@Composable
fun SpeciesScreen(model: SpeciesViewModel, onBack: () -> Unit, onAdded: (String) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(Rjp.colours.background)) {
        when (val s = state) {
            SpeciesState.Loading -> Unit
            SpeciesState.NotFound -> Notice(R.string.species_back, R.string.species_not_found, onBack)
            SpeciesState.Error -> Notice(R.string.species_back, R.string.plantdb_error, onBack)
            is SpeciesState.Loaded -> CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) {
                SpeciesContent(s.species, onBack) { model.addToMyPlants(onAdded) }
            }
        }
    }
}

@Composable
fun SpeciesContent(species: Species, onBack: () -> Unit, onAdd: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Stage(Rjp.colours.stage, Rjp.colours.stageFloor, 128.dp) {
            BackButton(stringResource(R.string.species_back), onBack)
            Text(species.primaryName, Modifier.semantics { heading() }, style = nameStyle(species.primaryName))
            val category = species.care?.let { ", " + stringResource(Labels.of("category", it.category)).replaceFirstChar { c -> c.lowercase() } }.orEmpty()
            Text(species.scientificName + category, Modifier.padding(top = 8.dp))
            Diagram(species)
            MainButton(stringResource(R.string.plants_add), onAdd, Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 24.dp))
        }
        Column(Modifier.widthIn(max = Page).fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 40.dp)) {
            species.care?.let { Care(it) }
            About(species)
        }
    }
}

/** The drawing, with light, toxicity and water pointing at the part they are about. */
@Composable
private fun Diagram(species: Species) {
    val care = species.care
    val drawings = LocalPlantDrawings.current
    val spots by produceState<PlantSpots?>(null, species.scientificName) { value = plantSpots(drawings.recipes().of(species.scientificName)) }
    if (care == null) {
        Plant(species.scientificName, Modifier.padding(top = 18.dp).width(230.dp), grow = true)
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        val wide = minOf(maxWidth, 440.dp)
        // On a small phone or with large text the facts no longer fit next to the drawing; then they stand below it.
        val room = wide / LocalDensity.current.fontScale
        if (room < 300.dp) {
            Column {
                Plant(species.scientificName, Modifier.width(230.dp), grow = true)
                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { Light(care); Toxicity(care); Water(care) }
            }
            return@BoxWithConstraints
        }
        val drawn = wide * 0.62f
        val left = wide * 0.44f
        val unit = drawn / 300
        val ink = Rjp.colours.text
        // Where the lines start: a long fact pushes the next one down, and its line moves along.
        var starts by remember { mutableStateOf(listOf(0, 0, 0)) }
        Plant(
            species.scientificName,
            Modifier.offset(x = left).width(drawn).drawWithContent {
                drawContent()
                val s = spots ?: return@drawWithContent
                val scale = size.width / 300
                for ((start, spot) in starts.zip(listOf(s.leafLeft, s.lowLeft, s.potLeft))) {
                    val to = spot.at(scale)
                    drawLine(ink, Offset(LINE * scale, start.toFloat()), to, 2.dp.toPx())
                    drawCircle(ink, 4.dp.toPx(), to)
                }
            },
            grow = true,
        )
        val words = if (room < 345.dp) 17.sp else 19.sp
        // The middle of the first icon of each fact is level with its line.
        Layout({ Light(care, words); Toxicity(care, words); Water(care, words) }, Modifier.width(wide * 0.46f)) { facts, constraints ->
            val placed = facts.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
            var free = 0
            val tops = placed.zip(listOf(LIGHT, TOXIC, WATER)) { fact, y ->
                val top = maxOf((unit * y).roundToPx() - fact[IconMiddle], free)
                free = top + fact.height + 10.dp.roundToPx()
                top
            }
            starts = tops.zip(placed) { top, fact -> top + fact[IconMiddle] }
            layout(constraints.maxWidth, tops.last() + placed.last().height) {
                placed.zip(tops) { fact, top -> fact.placeRelative(0, top) }
            }
        }
    }
}

// Where the facts stand, if there is room, and where their lines start, next to the drawing, in its own units (300 by 400).
private const val LIGHT = 24f
private const val TOXIC = 118f
private const val WATER = 308f
private const val LINE = 22f

private fun Spot.at(scale: Float) = Offset(x.toFloat() * scale, y.toFloat() * scale)

@Composable
private fun Light(care: CareProfile, words: TextUnit = LARGE) = Fact { IconLine(stringResource(Labels.of("light", care.light)), words, FactIcons.of("light", care.light)) }

/** One word when pets and people have the same rating, otherwise a word for each. A screen reader gets full sentences. */
@Composable
private fun Toxicity(care: CareProfile, words: TextUnit = LARGE) {
    val pets = care.toxicityPets
    val people = care.toxicityChildren
    val spoken = stringResource(Labels.of("species.toxic_to_pets", pets)) + ". " + stringResource(Labels.of("species.toxic_to_children", people))
    Column(Modifier.clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (pets == people) {
            val word = if (pets == "unknown") R.string.toxicity_both_unknown else Labels.of("toxicity", pets)
            IconLine(stringResource(word), words, FactIcons.of("pets", pets), FactIcons.of("people", people))
        } else {
            IconLine(stringResource(Labels.of("toxicity", pets)), words, FactIcons.of("pets", pets))
            IconLine(stringResource(Labels.of("toxicity", people)), words, FactIcons.of("people", people))
        }
    }
}

@Composable
private fun Water(care: CareProfile, words: TextUnit = LARGE) = Fact {
    val days = (Reminders.suggestInterval(ReminderKind.water, care) ?: 7).toString()
    IconLine(stringResource(R.string.species_water_every, days), words, FactIcons.of("water", care.waterNeed))
    Text(stringResource(Labels.of("soil_moisture", care.soilMoisture)), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Fact(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.semantics(mergeDescendants = true) {}, content = content)

/** One or two icons and what they mean. */
@Composable
private fun IconLine(text: String, words: TextUnit, vararg icons: Int) {
    // The icons grow with the text.
    val size = with(LocalDensity.current) { 28.sp.toDp() }
    Row(
        Modifier.layout { measurable, constraints ->
            val row = measurable.measure(constraints)
            layout(row.width, row.height, mapOf(IconMiddle to row.height / 2)) { row.placeRelative(0, 0) }
        },
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        for (icon in icons) Image(painterResource(icon), contentDescription = null, Modifier.size(size))
        Text(text, Modifier.padding(start = 5.dp), style = MaterialTheme.typography.titleLarge.copy(fontSize = words, lineHeight = words * 1.05f, hyphens = Hyphens.None))
    }
}

/** The middle of the icons; of a fact with two lines, the upper one. */
private val IconMiddle = HorizontalAlignmentLine(::minOf)

private val LARGE = 21.sp

@Composable
private fun Care(care: CareProfile) {
    Section(stringResource(R.string.species_care)) {
        Column {
            if (care.tempMinC != null || care.tempMaxC != null) {
                FactRow(
                    stringResource(R.string.species_temperature),
                    stringResource(R.string.species_temp_range, care.tempMinC?.toString() ?: "?", care.tempMaxC?.toString() ?: "?"),
                )
            }
            FactRow(stringResource(R.string.species_hardiness), stringResource(Labels.of("hardiness", care.hardiness)))
            FactRow(stringResource(R.string.species_humidity), stringResource(Labels.of("humidity", care.humidity)))
            FactRow(
                stringResource(R.string.species_feed),
                care.fertilizeWeeks?.let { stringResource(R.string.species_feed_every, it.toString()) } ?: stringResource(R.string.species_feed_none),
            )
            FactRow(stringResource(R.string.species_repot), repotText(care.repotIntervalMonths))
        }
    }
}

@Composable
private fun repotText(months: Int): String = when {
    months >= 120 -> stringResource(R.string.species_repot_rarely)
    months == 12 -> stringResource(R.string.species_repot_every_year)
    months % 12 == 0 -> stringResource(R.string.species_repot_every_years, (months / 12).toString())
    else -> stringResource(R.string.species_repot_every, months.toString())
}

@Composable
private fun About(species: Species) {
    val own = Labels.lang().name
    val other = Lang.entries.first { it.name != own }.name
    val names = listOf(own, other, "la").flatMap { species.names[it].orEmpty() }.distinct() - species.primaryName - species.scientificName
    Section(stringResource(R.string.species_about)) {
        Column {
            if (names.isNotEmpty()) FactRow(stringResource(R.string.species_names), names.joinToString(", "))
            species.family?.let { FactRow(stringResource(R.string.species_family_label), it) }
        }
        species.care?.let { Text(stringResource(Labels.of("confidence", it.confidence)) + ".") }
        Sources(species)
    }
}

@Composable
private fun Sources(species: Species) {
    if (species.sources.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    val links = LocalUriHandler.current
    Text(
        stringResource(R.string.species_sources),
        Modifier.clickable { open = !open }.heightIn(min = 48.dp).padding(vertical = 12.dp),
        textDecoration = TextDecoration.Underline,
    )
    if (open) {
        for (source in species.sources.distinctBy { it.source to it.url }) {
            val url = source.url?.takeIf { it.startsWith("https://") }
            Text(
                "${source.source}, ${source.licence}, ${source.retrievedOn}",
                Modifier.then(if (url != null) Modifier.clickable { links.openUri(url) } else Modifier).padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                textDecoration = if (url != null) TextDecoration.Underline else null,
            )
        }
    }
}
