package nl.redjeplant.app.ui.photos

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.common.BackButton
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.Notice
import nl.redjeplant.app.ui.common.nameStyle
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.plantdb.SpeciesImage

/** The photos of one plant, best liked first. [load] gets the photo at a path of the site, or null. */
@Composable
fun PhotosScreen(model: PhotosViewModel, load: suspend (String) -> ImageBitmap?, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) {
        Box(Modifier.fillMaxSize().background(Rjp.colours.background)) {
            when (val s = state) {
                PhotosState.Loading -> Unit
                PhotosState.NotFound -> Notice(R.string.check_previous, R.string.species_not_found, onBack)
                is PhotosState.Loaded -> Photos(s, model, load, onBack)
            }
        }
    }
}

@Composable
private fun Photos(state: PhotosState.Loaded, model: PhotosViewModel, load: suspend (String) -> ImageBitmap?, onBack: () -> Unit) {
    val context = LocalContext.current
    val name = state.species.primaryName
    val alt = stringResource(R.string.photo_alt, name)
    var large by rememberSaveable { mutableStateOf<String?>(null) }
    val thumbs = @Composable { photo: SpeciesImage ->
        if (state.photos.size > 1) {
            Thumbs(model.mine(photo.id)) { vote ->
                model.vote(photo.id, vote) { Toast.makeText(context, R.string.plants_action_failed, Toast.LENGTH_SHORT).show() }
            }
        }
    }
    LazyVerticalStaggeredGrid(
        StaggeredGridCells.Adaptive(160.dp), Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalItemSpacing = 10.dp,
    ) {
        item(span = StaggeredGridItemSpan.FullLine) {
            Column {
                BackButton(name, onBack)
                Text(name, Modifier.padding(bottom = 10.dp).semantics { heading() }, style = nameStyle(name))
            }
        }
        items(state.photos, key = { it.id }) { photo ->
            Column {
                // The thumbnail of the reference photo is cut square.
                val path = if (photo.thumb.startsWith("/data/plant-images/")) photo.url else photo.thumb
                Photo(
                    path, load, alt,
                    Modifier.fillMaxWidth().aspectRatio(photo.width.toFloat() / photo.height).clip(MaterialTheme.shapes.small).background(Rjp.colours.stage)
                        .clickable(onClickLabel = stringResource(R.string.photo_enlarge)) { large = photo.id },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Credit(photo, photo.author ?: "iNaturalist", Rjp.colours.muted, Modifier.weight(1f))
                    CompositionLocalProvider(LocalContentColor provides Rjp.colours.muted) { thumbs(photo) }
                }
            }
        }
    }
    state.photos.find { it.id == large }?.let { photo ->
        Dialog(onDismissRequest = { large = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.94f)).systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
                        Icon(
                            painterResource(R.drawable.action_close), stringResource(R.string.photo_close),
                            Modifier.clickable(role = Role.Button) { large = null }.padding(12.dp).size(24.dp),
                        )
                    }
                    Photo(photo.url, load, alt, Modifier.weight(1f).fillMaxWidth(), ContentScale.Fit)
                    Row(Modifier.padding(start = Gutter, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val by = photo.author?.let { stringResource(R.string.photo_credit, it) } ?: stringResource(R.string.photo_credit_anonymous)
                        Credit(photo, by, Color.White, Modifier.weight(1f))
                        thumbs(photo)
                    }
                }
            }
        }
    }
}

/** Empty until it is there. */
@Composable
private fun Photo(path: String, load: suspend (String) -> ImageBitmap?, description: String, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    val image by produceState<ImageBitmap?>(null, path) { value = load(path) }
    image?.let { Image(it, description, modifier, contentScale = scale) } ?: Box(modifier.semantics { contentDescription = description })
}

/** Small and grey: they are there for who wants them. */
@Composable
private fun Thumbs(mine: Int, onVote: (Int) -> Unit) {
    for ((vote, icon, label) in listOf(Triple(1, R.drawable.action_like, R.string.gallery_like), Triple(-1, R.drawable.action_dislike, R.string.gallery_dislike))) {
        val chosen = mine == vote
        Box(
            Modifier.size(48.dp).toggleable(chosen, role = Role.Checkbox) { onVote(vote) }, contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(28.dp).then(if (chosen) Modifier.background(Rjp.colours.accent, MaterialTheme.shapes.small) else Modifier), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), stringResource(label), Modifier.size(17.dp), tint = if (chosen) Rjp.colours.onAccent else LocalContentColor.current)
            }
        }
    }
}

/** Who made the photo and its licence, which the licences ask for. */
@Composable
private fun Credit(photo: SpeciesImage, by: String, colour: Color, modifier: Modifier) {
    val underlined = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
    val text = remember(photo, by) {
        buildAnnotatedString {
            withLink(LinkAnnotation.Url(photo.sourceUrl, underlined)) { append(by) }
            append(" · ")
            val url = photo.licenceUrl
            if (url == null) append(photo.licenceName) else withLink(LinkAnnotation.Url(url, underlined)) { append(photo.licenceName) }
        }
    }
    Text(text, modifier, color = colour, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.sp))
}
