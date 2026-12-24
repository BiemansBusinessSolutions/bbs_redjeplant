package nl.redjeplant.app.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.IconAction
import nl.redjeplant.app.ui.common.IconLook
import nl.redjeplant.app.ui.common.ShelfRow
import nl.redjeplant.app.ui.common.Stage
import nl.redjeplant.app.ui.common.columnsFor
import nl.redjeplant.app.ui.common.hyphenated
import nl.redjeplant.app.ui.common.spokenAs
import nl.redjeplant.app.ui.draw.Plant
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.plantdb.SpeciesFilter
import nl.redjeplant.core.plantdb.SpeciesHit

/**
 * The plant guide. Type a name and the plant is drawn below it; under that stand all plants, on shelves.
 * It is also what My plants shows to someone without plants.
 * [again] is a press on the tab that is already open: first back to the top, and at the top a clean start.
 */
@Composable
fun SearchScreen(model: SearchViewModel, again: Flow<Unit>, onOpen: (String) -> Unit, photoButtons: @Composable () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    LaunchedEffect(model, again) {
        again.collectLatest { if (list.canScrollBackward) list.animateScrollToItem(0) else model.clear() }
    }
    SearchContent(state, model::onQuery, model::toggle, model::clearFilters, onOpen, photoButtons, list)
}

@Composable
fun SearchContent(
    state: SearchState,
    onQuery: (String) -> Unit,
    onFilter: (SpeciesFilter) -> Unit,
    onClearFilters: () -> Unit,
    onOpen: (String) -> Unit,
    photoButtons: @Composable () -> Unit,
    list: LazyListState = rememberLazyListState(),
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Rjp.colours.background)) {
        val columns = columnsFor(maxWidth)
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "ask") { Ask(state, onQuery, onOpen, photoButtons) }
            item(key = "filters") { Filters(state, onFilter, onClearFilters) }
            items(state.hits.chunked(columns), key = { it.first().id }) { row ->
                ShelfRow(row, columns) { hit, modifier -> OnShelf(hit, modifier) { onOpen(hit.id) } }
            }
        }
    }
}

@Composable
private fun Ask(state: SearchState, onQuery: (String) -> Unit, onOpen: (String) -> Unit, photoButtons: @Composable () -> Unit) {
    val title = stringResource(R.string.finder_title)
    Stage(Rjp.colours.background, Rjp.colours.floor, 96.dp) {
        Text(title, Modifier.padding(top = 24.dp, bottom = 20.dp).semantics { heading() }, style = MaterialTheme.typography.displayLarge)
        TextField(
            value = state.query,
            onValueChange = onQuery,
            placeholder = { Text(stringResource(R.string.finder_placeholder), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.search_clear)) }
                }
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            shape = MaterialTheme.shapes.large,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Rjp.colours.surface, unfocusedContainerColor = Rjp.colours.surface,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedPlaceholderColor = Rjp.colours.muted, unfocusedPlaceholderColor = Rjp.colours.muted,
            ),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { state.best?.let { onOpen(it.id) } }),
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).semantics { contentDescription = title },
        )
        if (state.query.isEmpty()) Box(Modifier.padding(top = 12.dp)) { photoButtons() }
        if (state.names.isNotEmpty()) {
            Column(Modifier.padding(top = 8.dp)) { for (hit in state.names) Name(hit) { onOpen(hit.id) } }
        }
        val best = state.best
        if (best != null) {
            Plant(
                best.scientificName,
                Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp, bottom = 14.dp).width(200.dp)
                    .clickable { onOpen(best.id) }.spokenAs(best.primaryName),
                grow = true,
            )
        } else if (state.query.isBlank()) {
            Row(Modifier.padding(top = 20.dp, bottom = 14.dp).heightIn(min = 200.dp)) {
                for (hit in state.trio) {
                    Column(Modifier.weight(1f).clickable { onOpen(hit.id) }.spokenAs(hit.primaryName), horizontalAlignment = Alignment.CenterHorizontally) {
                        // A little wider than its column, so that the leaves of the three touch.
                        BoxWithConstraints(contentAlignment = Alignment.Center) {
                            Plant(hit.scientificName, Modifier.requiredWidth(maxWidth * 1.24f), grow = true)
                        }
                        Text(hit.primaryName, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelSmall.hyphenated(), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun Name(hit: SpeciesHit, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 7.dp)) {
        Text(hit.primaryName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
        if (hit.matchedName != hit.primaryName) {
            Text(
                if (hit.matchedName == hit.scientificName) hit.scientificName else stringResource(R.string.search_also_known, hit.matchedName),
                style = MaterialTheme.typography.bodyMedium, color = Rjp.colours.muted,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(state: SearchState, onFilter: (SpeciesFilter) -> Unit, onClear: () -> Unit) {
    val answered = state.answered
    Column(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(top = 28.dp, bottom = 8.dp)) {
        Text(
            when {
                state.error -> stringResource(R.string.plantdb_error)
                answered == null -> stringResource(R.string.search_loading)
                state.hits.isEmpty() && state.filters.isNotEmpty() -> stringResource(R.string.search_none_filtered)
                state.hits.isEmpty() -> stringResource(R.string.search_none, answered.trim())
                answered.isBlank() && state.filters.isEmpty() -> stringResource(R.string.finder_browse)
                state.hits.size == 1 -> stringResource(R.string.search_count_one)
                else -> stringResource(R.string.search_count, state.hits.size.toString())
            },
            Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineMedium,
            color = Rjp.colours.text,
        )
        if (state.filters.isNotEmpty()) {
            // What the pressed icons mean.
            val names = SpeciesFilter.entries.filter { it in state.filters }.map { stringResource(Labels.of("filter", it.name)) }
            Text(names.joinToString(), Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Rjp.colours.muted)
        }
        BoxWithConstraints(Modifier.padding(top = 14.dp)) {
            val room = maxWidth / LocalDensity.current.fontScale
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (filter in SpeciesFilter.entries) {
                    FilterIcon(filter, filter in state.filters, word = filter == SpeciesFilter.easy && room >= 350.dp) { onFilter(filter) }
                }
                if (state.hits.isEmpty() && state.filters.isNotEmpty()) {
                    IconAction(R.drawable.action_close, stringResource(R.string.filter_clear), onClear, look = IconLook.Quiet)
                }
            }
        }
    }
}

@Composable
private fun FilterIcon(filter: SpeciesFilter, on: Boolean, word: Boolean, onToggle: () -> Unit) {
    val name = stringResource(Labels.of("filter", filter.name))
    val icon = when (filter) {
        SpeciesFilter.indoor -> R.drawable.action_indoor
        SpeciesFilter.outdoor -> R.drawable.action_outdoor
        SpeciesFilter.dry -> R.drawable.action_dry
        SpeciesFilter.petsafe -> R.drawable.action_petsafe
        SpeciesFilter.easy -> R.drawable.action_easy
    }
    Surface(
        Modifier.toggleable(on, role = Role.Checkbox) { onToggle() }.semantics { contentDescription = name },
        shape = MaterialTheme.shapes.medium,
        color = if (on) Rjp.colours.text else Color.Transparent,
        contentColor = if (on) Rjp.colours.background else Rjp.colours.text,
        border = BorderStroke(2.dp, Rjp.colours.text),
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).padding(start = if (word) 10.dp else 0.dp, end = if (word) 14.dp else 0.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), contentDescription = null, Modifier.size(26.dp))
            if (word) Text(name, Modifier.padding(start = 8.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun OnShelf(hit: SpeciesHit, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).spokenAs(hit.primaryName, hit.scientificName).padding(top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Plant(hit.scientificName, Modifier.fillMaxWidth(0.8f))
        HorizontalDivider(thickness = 6.dp, color = Rjp.colours.text)
        Column(Modifier.fillMaxHeight().padding(start = 8.dp, end = 8.dp, top = 9.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(hit.primaryName, style = MaterialTheme.typography.titleMedium.hyphenated(), color = Rjp.colours.text, textAlign = TextAlign.Center)
            Text(hit.scientificName, style = MaterialTheme.typography.bodySmall, color = Rjp.colours.muted, textAlign = TextAlign.Center)
        }
    }
}
