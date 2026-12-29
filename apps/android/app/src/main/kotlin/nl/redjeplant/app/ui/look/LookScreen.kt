package nl.redjeplant.app.ui.look

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.common.BackButton
import nl.redjeplant.app.ui.common.Chip
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.IconAction
import nl.redjeplant.app.ui.common.IconLook
import nl.redjeplant.app.ui.common.Notice
import nl.redjeplant.app.ui.common.Page
import nl.redjeplant.app.ui.common.Stage
import nl.redjeplant.app.ui.common.fieldColours
import nl.redjeplant.app.ui.common.hyphenated
import nl.redjeplant.app.ui.draw.CutoutPhoto
import nl.redjeplant.app.ui.draw.CutoutPlant
import nl.redjeplant.app.ui.draw.EmptyPot
import nl.redjeplant.app.ui.draw.Framed
import nl.redjeplant.app.ui.draw.MyPlant
import nl.redjeplant.app.ui.draw.Plant
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.draw.decorationColour
import nl.redjeplant.core.plantdb.SpeciesHit
import nl.redjeplant.core.userdb.PlantLook

private enum class Tab { Pot, Size, Photo, Drawing, Name }

private val Tab.icon
    get() = when (this) {
        Tab.Pot -> R.drawable.action_pot
        Tab.Size -> R.drawable.action_size
        Tab.Photo -> R.drawable.action_photo
        Tab.Drawing -> R.drawable.action_drawing
        Tab.Name -> R.drawable.action_name
    }

private val WIDTHS = listOf(null, 9, 12, 15, 17, 21, 25, 30)
private val LIGHTS = listOf(null, "full_sun", "bright_indirect", "partial_shade", "shade")
private val HEIGHTS = 5f..250f
private const val HEIGHT_STEP = 5
private const val HEIGHT_START = 40

/** The pot, the size, the photo and the drawing of a plant of your own. The plant stays in view and shows every choice. */
@Composable
fun LookScreen(model: LookViewModel, sizeFirst: Boolean, onBack: () -> Unit, photoButtons: @Composable () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(Rjp.colours.background)) {
        when (val s = state) {
            LookState.Loading -> Unit
            LookState.NotFound -> Notice(R.string.look_back, R.string.plants_not_found, onBack)
            LookState.Error -> Notice(R.string.look_back, R.string.userdb_error, onBack)
            is LookState.Loaded -> CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) {
                LookContent(
                    s, sizeFirst, model::change, model::onQuery, onBack,
                    nameTab = {
                        NameTab(s, model::rename)
                        SpeciesChoice(s, model::onSpeciesQuery, model::setSpecies)
                    },
                ) { PhotoTab(s, model, photoButtons) }
            }
        }
    }
}

@Composable
private fun LookContent(
    state: LookState.Loaded, sizeFirst: Boolean, onChange: (Boolean, (PlantLook) -> PlantLook) -> Unit, onQuery: (String) -> Unit, onBack: () -> Unit,
    nameTab: @Composable () -> Unit,
    photoTab: @Composable () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(if (sizeFirst) Tab.Size else Tab.Pot) }
    BoxWithConstraints {
        val plantWidth = minOf(maxWidth * 0.5f, maxHeight * 0.28f)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Stage(Rjp.colours.stage, Rjp.colours.stageFloor, 56.dp) {
                BackButton(stringResource(R.string.look_back), onBack)
                // The other tabs are about the drawing, so they show it, also when a photo stands on the shelf.
                MyPlant(
                    state.plant.id, state.species?.scientificName.orEmpty(), if (tab == Tab.Photo) state.look else state.look.copy(shownAs = null),
                    state.photoId, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp).width(plantWidth),
                )
            }
            Column(
                Modifier.widthIn(max = Page).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Gutter)
                    .padding(top = 16.dp, bottom = 40.dp),
            ) {
                Tabs(tab) { tab = it }
                if (state.failed) {
                    Text(stringResource(R.string.plants_action_failed), Modifier.padding(top = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
                }
                when (tab) {
                    Tab.Pot -> PotTab(state) { onChange(true, it) }
                    Tab.Size -> SizeTab(state.look, onChange)
                    Tab.Photo -> photoTab()
                    Tab.Drawing -> DrawingTab(state, onQuery) { onChange(true, it) }
                    Tab.Name -> nameTab()
                }
            }
        }
    }
}

@Composable
private fun Tabs(open: Tab, onOpen: (Tab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Rjp.colours.surface).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (tab in Tab.entries) {
            val on = tab == open
            val label = stringResource(Labels.of("look.tab", tab.name.lowercase()))
            Box(
                Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(if (on) Rjp.colours.text else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onOpen(tab) }.semantics { contentDescription = label }.heightIn(min = 48.dp).padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(tab.icon), contentDescription = null, Modifier.size(26.dp), tint = if (on) Rjp.colours.background else Rjp.colours.text)
            }
        }
    }
}

/** Choices of which one is on, under their heading. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(title: String, content: @Composable () -> Unit) {
    Text(title, Modifier.padding(top = 28.dp, bottom = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) { content() }
}

@Composable
private fun PotTab(state: LookState.Loaded, onChange: ((PlantLook) -> PlantLook) -> Unit) {
    val recipes = state.recipes
    // At its usual size: these pictures are about the colour, the shape and what stands on it.
    val pot = recipes.pot(state.plant.id, state.look.copy(potDiameterCm = null, heightCm = null))

    Choices(stringResource(R.string.look_colour)) {
        for ((name, colour) in recipes.potColours) Swatch(name, colour, pot.colour == colour) { onChange { it.copy(potColour = name) } }
    }
    Choices(stringResource(R.string.look_shape)) {
        recipes.potShapes.forEachIndexed { i, name ->
            PotChoice(pot.shape == i, stringResource(Labels.of("look.shape", name)), { onChange { it.copy(potShape = name) } }) {
                EmptyPot(pot.copy(shape = i, decoration = null), it)
            }
        }
    }
    Choices(stringResource(R.string.look_decoration)) {
        for (name in listOf(null) + recipes.potDecorations) {
            PotChoice(pot.decoration == name, stringResource(Labels.of("look.decoration", name ?: "none")), { onChange { it.copy(potDecoration = name) } }) {
                EmptyPot(pot.copy(decoration = name), it)
            }
        }
    }
    if (pot.decoration != null) Choices(stringResource(R.string.look_decoration_colour)) {
        val now = decorationColour(pot.colour, pot.decorationColour)
        // Not the colour of the pot itself: it would not show.
        for ((name, colour) in recipes.potColours) if (colour != pot.colour) Swatch(name, colour, now == colour) { onChange { it.copy(potDecorationColour = name) } }
    }
}

@Composable
private fun Swatch(name: String, colour: String, on: Boolean, onClick: () -> Unit) {
    val label = stringResource(Labels.of("look.colour", name))
    Box(
        Modifier.size(54.dp).clip(CircleShape).selectable(on, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .border(if (on) 3.dp else 0.dp, if (on) Rjp.colours.text else Color.Transparent, CircleShape).padding(if (on) 6.dp else 3.dp)
            .clip(CircleShape).background(Color(android.graphics.Color.parseColor(colour)))
            .border(2.dp, if (on) Color.Transparent else Rjp.colours.muted, CircleShape),
    )
}

@Composable
private fun PotChoice(on: Boolean, label: String, onClick: () -> Unit, picture: @Composable (Modifier) -> Unit) {
    Box(
        Modifier.size(78.dp, 70.dp).clip(MaterialTheme.shapes.medium).background(Rjp.colours.floor)
            .border(3.dp, if (on) Rjp.colours.text else Color.Transparent, MaterialTheme.shapes.medium)
            .selectable(on, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { picture(Modifier.width(60.dp)) }
}

@Composable
private fun SizeTab(look: PlantLook, onChange: (Boolean, (PlantLook) -> PlantLook) -> Unit) {
    val title = stringResource(R.string.look_height)
    val value = look.heightCm?.let { stringResource(R.string.look_cm, it.toString()) } ?: stringResource(R.string.look_not_set)
    // The slider itself says both to TalkBack.
    Row(Modifier.fillMaxWidth().padding(top = 28.dp).clearAndSetSemantics {}, verticalAlignment = Alignment.Bottom) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.titleLarge)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
    Slider(
        value = (look.heightCm ?: HEIGHT_START).toFloat().coerceIn(HEIGHTS),
        onValueChange = { cm -> onChange(false) { it.copy(heightCm = (cm / HEIGHT_STEP).roundToInt() * HEIGHT_STEP) } },
        onValueChangeFinished = { onChange(true) { it } },
        valueRange = HEIGHTS,
        colors = SliderDefaults.colors(thumbColor = Rjp.colours.text, activeTrackColor = Rjp.colours.text, inactiveTrackColor = Rjp.colours.floor),
        modifier = Modifier.semantics { contentDescription = title; stateDescription = value },
    )
    Text(stringResource(R.string.look_height_hint), color = Rjp.colours.muted)
    if (look.heightCm != null) {
        IconAction(R.drawable.action_reset, stringResource(R.string.look_clear_height), { onChange(true) { it.copy(heightCm = null) } }, Modifier.padding(top = 8.dp))
    }
    Choices(stringResource(R.string.look_width)) {
        for (cm in WIDTHS) {
            val label = cm?.let { stringResource(R.string.look_cm, it.toString()) } ?: stringResource(R.string.look_width_unknown)
            Chip(label, look.potDiameterCm == cm) { onChange(true) { it.copy(potDiameterCm = cm) } }
        }
    }
    Choices(stringResource(R.string.look_light)) {
        for (light in LIGHTS) {
            Chip(stringResource(Labels.of("look.light", light ?: "unknown")), look.light == light) { onChange(true) { it.copy(light = light) } }
        }
    }
}

@Composable
private fun PhotoTab(state: LookState.Loaded, model: LookViewModel, buttons: @Composable () -> Unit) {
    val photoId = state.photoId
    if (photoId != null) {
        val shownAs = state.look.shownAs
        val (framed, cutout) = (shownAs == PlantLook.FRAMED) to (shownAs == PlantLook.CUTOUT)
        Choices(stringResource(R.string.look_shown)) {
            Shown(stringResource(R.string.look_shown_cutout), cutout, model::showCutout) {
                if (state.picture?.cutout != null) CutoutPlant(photoId, it) else Box(it.aspectRatio(3f / 4f), Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_cut), contentDescription = null, Modifier.size(40.dp))
                }
            }
            Shown(stringResource(R.string.look_shown_framed), framed, { model.change { it.copy(shownAs = PlantLook.FRAMED) } }) { Framed(photoId, it) }
            Shown(stringResource(R.string.look_shown_drawing), !framed && !cutout, { model.change { it.copy(shownAs = null) } }) {
                Plant(state.species?.scientificName.orEmpty(), it, seed = state.plant.id, look = state.look)
            }
        }
        val status = if (state.cutting) R.string.look_cutting else if (state.notFound) R.string.look_cutout_none else null
        // Its own line, so that nothing jumps with every tap.
        Text(status?.let { stringResource(it) }.orEmpty(), Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
        val picture = state.picture
        if (cutout && picture?.cutout != null) {
            Text(stringResource(R.string.look_cutout_fix), Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.look_cutout_hint), Modifier.padding(top = 4.dp, bottom = 12.dp), color = Rjp.colours.muted)
            CutoutPhoto(
                picture, stringResource(R.string.look_cutout_photo), { x, y -> if (!state.cutting) model.tapPhoto(x, y) },
                Modifier.fillMaxWidth(),
            )
            if (state.before.isNotEmpty()) IconAction(R.drawable.action_undo, stringResource(R.string.look_cutout_undo), model::undoTap, Modifier.padding(top = 8.dp))
        }
    }
    Text(
        stringResource(if (photoId == null) R.string.look_photo else R.string.look_photo_other),
        Modifier.padding(top = 28.dp, bottom = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons()
        if (photoId != null) IconAction(R.drawable.action_remove, stringResource(R.string.look_photo_remove), model::removePhoto) else
            if (state.removed != null) IconAction(R.drawable.action_undo, stringResource(R.string.look_photo_undo), model::restorePhoto)
    }
    if (state.badPhoto) {
        Text(stringResource(R.string.identify_error), Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
private fun Shown(label: String, on: Boolean, onClick: () -> Unit, picture: @Composable (Modifier) -> Unit) {
    Column(
        Modifier.width(116.dp).clip(MaterialTheme.shapes.medium).selectable(on, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Rjp.colours.floor)
                .border(3.dp, if (on) Rjp.colours.text else Color.Transparent, MaterialTheme.shapes.medium).padding(12.dp),
        ) { picture(Modifier.fillMaxWidth()) }
        Text(label, Modifier.padding(vertical = 6.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge.hyphenated())
    }
}

/** Typed, so saved with a button. */
@Composable
private fun NameTab(state: LookState.Loaded, onSave: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(state.plant.nickname.orEmpty()) }
    var place by rememberSaveable { mutableStateOf(state.plant.location.orEmpty()) }
    val saved = state.renamed && name.trim() == state.plant.nickname.orEmpty() && place.trim() == state.plant.location.orEmpty()
    Column(Modifier.padding(top = 28.dp), Arrangement.spacedBy(16.dp)) {
        Field(stringResource(R.string.plants_nickname), name) { name = it }
        Field(stringResource(R.string.plants_location), place) { place = it }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(R.drawable.action_check, stringResource(R.string.plants_save), { onSave(name, place) }, look = IconLook.Main)
            if (saved) Text(stringResource(R.string.plants_saved), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

/** The wrong plant was chosen: another one, for the same care log. */
@Composable
private fun SpeciesChoice(state: LookState.Loaded, onQuery: (String) -> Unit, onChoose: (String?) -> Unit) {
    val title = stringResource(R.string.look_species)
    val unknown = stringResource(R.string.plants_unknown_species)
    Text(title, Modifier.padding(top = 44.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    Text(
        stringResource(R.string.look_species_now, state.species?.primaryName ?: unknown),
        Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
    Text(stringResource(R.string.look_species_keep), Modifier.padding(top = 4.dp, bottom = 10.dp), color = Rjp.colours.muted)
    // In one row, so that the plants below stay where they are when the button comes.
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            state.speciesQuery, onQuery, singleLine = true, shape = MaterialTheme.shapes.small, colors = fieldColours(),
            placeholder = { Text(stringResource(R.string.look_drawing_search)) },
            modifier = Modifier.weight(1f).semantics { contentDescription = title },
        )
        val was = state.was
        if (was != null && was.plant.speciesId != state.plant.speciesId) {
            IconAction(R.drawable.action_undo, stringResource(R.string.look_species_undo, was.species?.primaryName ?: unknown), { onChoose(was.plant.speciesId) })
        }
    }
    Results(state.speciesQuery, state.speciesHits, state.species?.scientificName) { onChoose(it.id) }
}

/** A text field under its label. */
@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // The field itself carries the label for TalkBack.
        Text(label, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value, onChange, singleLine = true, shape = MaterialTheme.shapes.small, colors = fieldColours(),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@Composable
private fun DrawingTab(state: LookState.Loaded, onQuery: (String) -> Unit, onChange: ((PlantLook) -> PlantLook) -> Unit) {
    val title = stringResource(R.string.look_drawing)
    Text(title, Modifier.padding(top = 28.dp, bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    OutlinedTextField(
        state.query, onQuery, singleLine = true, shape = MaterialTheme.shapes.small, colors = fieldColours(),
        placeholder = { Text(stringResource(R.string.look_drawing_search)) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
    )
    if (state.look.drawing != null) {
        IconAction(R.drawable.action_reset, stringResource(R.string.look_drawing_reset), { onChange { it.copy(drawing = null) } }, Modifier.padding(top = 10.dp))
    }
    Results(state.query, state.hits, state.look.drawing ?: state.species?.scientificName) { hit -> onChange { it.copy(drawing = hit.scientificName) } }
}

/** Plants to choose from, with the [chosen] one marked. */
@Composable
private fun Results(query: String, hits: List<SpeciesHit>, chosen: String?, onChoose: (SpeciesHit) -> Unit) {
    if (hits.isEmpty() && query.isNotBlank()) {
        Text(stringResource(R.string.search_none, query.trim()), Modifier.padding(top = 16.dp), color = Rjp.colours.muted)
    }
    Column(Modifier.padding(top = 12.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in hits.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (hit in row) {
                    val on = hit.scientificName == chosen
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                            .border(3.dp, if (on) Rjp.colours.text else Color.Transparent, MaterialTheme.shapes.medium)
                            .selectable(on, role = Role.RadioButton) { onChoose(hit) }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Plant(hit.scientificName, Modifier.fillMaxWidth())
                        Text(hit.primaryName, Modifier.padding(top = 8.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium.hyphenated())
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
