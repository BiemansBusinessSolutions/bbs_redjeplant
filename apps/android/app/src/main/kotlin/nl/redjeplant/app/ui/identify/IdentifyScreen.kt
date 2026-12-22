package nl.redjeplant.app.ui.identify

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.common.BackButton
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.LineButton
import nl.redjeplant.app.ui.common.MainButton
import nl.redjeplant.app.ui.common.Page
import nl.redjeplant.app.ui.common.Section
import nl.redjeplant.app.ui.common.Stage
import nl.redjeplant.app.ui.common.fieldColours
import nl.redjeplant.app.ui.common.hyphenated
import nl.redjeplant.app.ui.common.nameStyle
import nl.redjeplant.app.ui.theme.Rjp

/** The user's photo and the plants that look most like it. [photoButtons] are for another photo. */
@Composable
fun IdentifyScreen(
    model: IdentifyViewModel,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onSearch: () -> Unit,
    onAdded: (String) -> Unit,
    photoButtons: @Composable () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    IdentifyContent(state, onBack, onOpen, onSearch, onOwn = { model.addOwn(it, onAdded) }, photoButtons)
}

@Composable
fun IdentifyContent(
    state: IdentifyState,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onSearch: () -> Unit,
    onOwn: (String) -> Unit,
    photoButtons: @Composable () -> Unit,
) {
    val candidates = state.candidates
    val probable = candidates?.firstOrNull()?.takeIf { state.sure }
    CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) {
        Column(
            Modifier.fillMaxSize().background(Rjp.colours.background).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Stage(Rjp.colours.stage, Rjp.colours.stageFloor, 0.dp) {
                BackButton(stringResource(R.string.identify_back), onBack)
                Text(
                    stringResource(
                        when {
                            state.error -> R.string.identify_error
                            candidates == null -> R.string.identify_busy
                            probable != null -> R.string.identify_sure
                            else -> R.string.identify_unsure
                        },
                    ),
                    Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.headlineLarge,
                )
                Row(Modifier.padding(top = 16.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Photo(state.photo?.asImageBitmap(), stringResource(R.string.identify_photo), Modifier.weight(1f))
                    if (probable != null) Photo(thumbnail(probable), stringResource(R.string.photo_alt, probable.hit.primaryName), Modifier.weight(1f))
                    else Box(Modifier.weight(1f))
                }
                if (probable != null) {
                    Text(probable.hit.primaryName, style = nameStyle(probable.hit.primaryName))
                    Text(probable.hit.scientificName, Modifier.padding(top = 6.dp))
                    MainButton(stringResource(R.string.identify_open), { onOpen(probable.hit.id) }, Modifier.padding(top = 18.dp, bottom = 24.dp).fillMaxWidth())
                }
            }
            Column(Modifier.widthIn(max = Page).fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 40.dp)) {
                if (candidates != null) {
                    if (probable != null) {
                        Section(stringResource(R.string.identify_others)) { for (c in candidates.drop(1)) Option(c) { onOpen(c.hit.id) } }
                    } else {
                        Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (c in candidates) Option(c) { onOpen(c.hit.id) } }
                    }
                    NoneOfThese(onSearch, onOwn, photoButtons)
                    Credits(candidates)
                } else if (state.error) {
                    Box(Modifier.padding(top = 20.dp)) { photoButtons() }
                }
            }
        }
    }
}

@Composable
private fun Option(candidate: Candidate, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Rjp.colours.surface).clickable(onClick = onClick).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        // The name next to it says what this is.
        Photo(thumbnail(candidate), null, Modifier.size(96.dp))
        Column(Modifier.weight(1f)) {
            Text(candidate.hit.primaryName, style = MaterialTheme.typography.titleMedium.hyphenated())
            Text(candidate.hit.scientificName, style = MaterialTheme.typography.bodyMedium, color = Rjp.colours.muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.NoneOfThese(onSearch: () -> Unit, onOwn: (String) -> Unit, photoButtons: @Composable () -> Unit) {
    var naming by rememberSaveable { mutableStateOf(false) }
    Section(stringResource(R.string.identify_none)) {
        photoButtons()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LineButton(stringResource(R.string.identify_search), onSearch)
            LineButton(stringResource(R.string.identify_own), { naming = true })
        }
    }
    if (naming) {
        var name by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.plants_nickname)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, shape = MaterialTheme.shapes.medium, colors = fieldColours()) },
            confirmButton = {
                TextButton(onClick = { naming = false; onOwn(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.plants_save)) }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.plants_cancel)) } },
        )
    }
}

/** Who took the photos of the candidates, and under which licence. */
@Composable
private fun Credits(candidates: List<Candidate>) {
    val images = candidates.mapNotNull { c -> c.image?.let { c.hit to it } }
    if (images.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    val links = LocalUriHandler.current
    Text(
        stringResource(R.string.identify_credits),
        Modifier.padding(top = 20.dp).clickable { open = !open }.heightIn(min = 48.dp).padding(vertical = 12.dp),
        textDecoration = TextDecoration.Underline,
    )
    if (open) {
        for ((hit, image) in images) {
            Text(
                "${hit.primaryName}: ${image.attribution}, ${image.licence}",
                Modifier.clickable { links.openUri(image.sourceUrl) }.heightIn(min = 48.dp).padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium, textDecoration = TextDecoration.Underline,
            )
        }
    }
}

/** A square photo, or an empty square until it is there. */
@Composable
private fun Photo(image: ImageBitmap?, description: String?, modifier: Modifier) {
    val square = modifier.aspectRatio(1f).clip(MaterialTheme.shapes.medium).background(Rjp.colours.floor)
    if (image == null) Box(square) else Image(image, description, square, contentScale = ContentScale.Crop)
}

/** The small photo of a plant that comes with the app (assets/plant-photos/). */
@Composable
private fun thumbnail(candidate: Candidate): ImageBitmap? {
    val file = candidate.image?.thumb?.substringAfterLast('/')
    val assets = LocalContext.current.assets
    val image by produceState<ImageBitmap?>(null, file) {
        value = file?.let {
            withContext(Dispatchers.IO) {
                runCatching { assets.open("plant-photos/$it").use(BitmapFactory::decodeStream).asImageBitmap() }.getOrNull()
            }
        }
    }
    return image
}
