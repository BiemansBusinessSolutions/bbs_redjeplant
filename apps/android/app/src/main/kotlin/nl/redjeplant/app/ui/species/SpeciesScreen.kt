package nl.redjeplant.app.ui.species

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.FactIcons
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.common.BackButton
import nl.redjeplant.app.ui.common.Disclosure
import nl.redjeplant.app.ui.common.FactRow
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.IconAction
import nl.redjeplant.app.ui.common.MainButton
import nl.redjeplant.app.ui.common.Notice
import nl.redjeplant.app.ui.common.Page
import nl.redjeplant.app.ui.common.Section
import nl.redjeplant.app.ui.common.Stage
import nl.redjeplant.app.ui.common.nameStyle
import nl.redjeplant.app.ui.draw.Plant
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.care.Reminders
import nl.redjeplant.core.plantdb.AboutSection
import nl.redjeplant.core.plantdb.CareProfile
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.userdb.ReminderKind

@Composable
fun SpeciesScreen(model: SpeciesViewModel, onBack: () -> Unit, onAdded: (String) -> Unit, onCheck: () -> Unit, onPhotos: () -> Unit, @StringRes back: Int = R.string.species_back) {
    val state by model.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(Rjp.colours.background)) {
        when (val s = state) {
            SpeciesState.Loading -> Unit
            SpeciesState.NotFound -> Notice(back, R.string.species_not_found, onBack)
            SpeciesState.Error -> Notice(back, R.string.plantdb_error, onBack)
            is SpeciesState.Loaded -> CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) {
                SpeciesContent(s.species, onBack, back, onCheck.takeIf { s.canCheck }, onPhotos) { model.addToMyPlants(onAdded) }
            }
        }
    }
}

@Composable
fun SpeciesContent(species: Species, onBack: () -> Unit, @StringRes back: Int, onCheck: (() -> Unit)?, onPhotos: () -> Unit, onAdd: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Stage(Rjp.colours.stage, Rjp.colours.stageFloor, 128.dp) {
            BackButton(stringResource(back), onBack)
            Text(species.primaryName, Modifier.semantics { heading() }, style = nameStyle(species.primaryName))
            val category = species.care?.let { ", " + Labels.inSentence(stringResource(Labels.of("category", it.category))) }.orEmpty()
            Text(species.scientificName + category, Modifier.padding(top = 8.dp))
            PlantAndFacts(species)
            BoxWithConstraints(Modifier.padding(top = 20.dp)) {
                val room = maxWidth / LocalDensity.current.fontScale
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    MainButton(stringResource(R.string.plants_add), onAdd, Modifier.weight(1f), icon = R.drawable.action_add)
                    if (species.images.isNotEmpty()) IconAction(R.drawable.action_gallery, stringResource(R.string.gallery_open), onPhotos, height = 60.dp)
                    if (onCheck != null) IconAction(R.drawable.action_rescue, stringResource(R.string.check_open), onCheck, word = room >= 372.dp, height = 60.dp)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        Column(Modifier.widthIn(max = Page).fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 40.dp)) {
            species.care?.let { Care(it) }
            About(species)
        }
    }
}

/** The drawing on the left, with light, toxicity and water next to it. */
@Composable
private fun PlantAndFacts(species: Species) {
    val care = species.care
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        // On a small phone or with large text the facts no longer fit next to the drawing; then they stand below it.
        val room = maxWidth / LocalDensity.current.fontScale
        val size = if (room < 345.dp) FactSize.Small else if (room < 560.dp) FactSize.Normal else FactSize.Large
        if (care == null || room < 300.dp) {
            Column {
                Plant(species.scientificName, Modifier.width(230.dp), grow = true)
                if (care != null) Column(Modifier.padding(top = 16.dp)) { Facts(care, FactSize.Normal) }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Plant(species.scientificName, Modifier.weight(1.06f), grow = true)
                Column(Modifier.weight(1f)) { Facts(care, size) }
            }
        }
    }
}

/** The measures of the facts, the same as on the site. */
private enum class FactSize(val words: TextUnit, val icon: TextUnit, val gap: TextUnit, val between: Dp) {
    Small(17.sp, 28.sp, 8.sp, 20.dp),
    Normal(19.sp, 28.sp, 8.sp, 20.dp),
    Large(24.sp, 38.sp, 11.sp, 30.dp),
}

@Composable
private fun Facts(care: CareProfile, size: FactSize) = Column(verticalArrangement = Arrangement.spacedBy(size.between)) {
    Fact { IconLine(stringResource(Labels.of("light", care.light)), size, FactIcons.of("light", care.light)) }
    Toxicity(care, size)
    Fact {
        val days = (Reminders.suggestInterval(ReminderKind.water, care) ?: 7).toString()
        IconLine(stringResource(R.string.species_water_every, days), size, FactIcons.of("water", care.waterNeed))
        // Below the words, not below the icon.
        val indent = with(LocalDensity.current) { size.icon.toDp() + size.gap.toDp() }
        Text(stringResource(Labels.of("soil_moisture", care.soilMoisture)), Modifier.padding(start = indent, top = 4.dp), style = MaterialTheme.typography.bodySmall)
    }
}

/** One word when pets and people have the same rating, otherwise a word for each. A screen reader gets full sentences. */
@Composable
private fun Toxicity(care: CareProfile, size: FactSize) {
    val pets = care.toxicityPets
    val people = care.toxicityChildren
    val spoken = stringResource(Labels.of("species.toxic_to_pets", pets)) + ". " + stringResource(Labels.of("species.toxic_to_children", people))
    Column(Modifier.clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (pets == people) {
            val word = if (pets == "unknown") R.string.toxicity_both_unknown else Labels.of("toxicity", pets)
            IconLine(stringResource(word), size, FactIcons.of("pets", pets), FactIcons.of("people", people))
        } else {
            IconLine(stringResource(Labels.of("toxicity", pets)), size, FactIcons.of("pets", pets))
            IconLine(stringResource(Labels.of("toxicity", people)), size, FactIcons.of("people", people))
        }
    }
}

@Composable
private fun Fact(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.semantics(mergeDescendants = true) {}, content = content)

/** One or two icons and what they mean. The icons grow with the text. */
@Composable
private fun IconLine(text: String, size: FactSize, vararg icons: Int) {
    val (icon, gap) = with(LocalDensity.current) { size.icon.toDp() to size.gap.toDp() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (id in icons) Image(painterResource(id), contentDescription = null, Modifier.size(icon))
        }
        Text(
            text, Modifier.padding(start = gap),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = size.words, lineHeight = size.words * 1.05f, hyphens = Hyphens.None),
        )
    }
}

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
    val other = if (own == Lang.en.name) Lang.nl.name else Lang.en.name
    val names = listOf(own, other, "la").flatMap { species.names[it].orEmpty() }.distinct() - species.primaryName - species.scientificName
    Section(stringResource(R.string.species_about)) {
        if (names.isNotEmpty()) Named(stringResource(R.string.species_names), names.joinToString(", "))
        species.family?.let { Named(stringResource(R.string.species_family_label), it) }
        for ((section, text) in species.about) {
            val title = when (section) {
                AboutSection.About -> null
                AboutSection.Looks -> R.string.species_about_looks
                AboutSection.Origin -> R.string.species_about_origin
                AboutSection.Wild -> R.string.species_about_wild
                AboutSection.Name -> R.string.species_about_name
            }
            if (title != null) Text(stringResource(title), Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(text)
        }
        Sources(species)
        val links = LocalUriHandler.current
        Text(
            stringResource(R.string.species_report),
            Modifier.clickable { links.openUri(REPORT + Uri.encode(species.scientificName)) }.heightIn(min = 48.dp).wrapContentHeight(),
            textDecoration = TextDecoration.Underline,
        )
    }
}

/** A value with its name above it. */
@Composable
private fun Named(label: String, value: String) = Column(Modifier.padding(bottom = 4.dp).semantics(mergeDescendants = true) {}) {
    Text(label, color = Rjp.colours.muted, style = MaterialTheme.typography.bodyMedium)
    Text(value)
}

private const val REPORT = "https://github.com/BiemansBusinessSolutions/bbs_redjeplant/issues/new?template=plant_data_correction.yml&scientific_name="

@Composable
private fun Sources(species: Species) {
    if (species.sources.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    val links = LocalUriHandler.current
    Disclosure(stringResource(R.string.species_sources), open) { open = !open }
    if (open) {
        for (source in species.sources.distinctBy { it.source to it.url }) {
            val url = source.url?.takeIf { it.startsWith("https://") }
            // The licences ask to say that the reference photo was made smaller.
            val resized = if (source.field == "image") ", " + stringResource(R.string.species_source_resized) else ""
            Text(
                "${source.source}, ${source.licence}, ${source.retrievedOn}$resized",
                Modifier.then(if (url != null) Modifier.clickable { links.openUri(url) } else Modifier).padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                textDecoration = if (url != null) TextDecoration.Underline else null,
            )
        }
    }
}
