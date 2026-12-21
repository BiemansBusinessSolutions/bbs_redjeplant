package nl.redjeplant.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.core.plantdb.SpeciesHit

@Composable
fun SearchScreen(model: SearchViewModel, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = model::onQuery,
            label = { Text(stringResource(R.string.search_label)) },
            placeholder = { Text(stringResource(R.string.search_placeholder)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { model.onQuery("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.search_clear))
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        when {
            state.error -> Message(stringResource(R.string.plantdb_error))
            state.query.isBlank() -> Message(stringResource(R.string.search_hint))
            state.searched && state.hits.isEmpty() -> Message(stringResource(R.string.search_none, state.query.trim()))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(state.hits, key = { it.id }) { hit ->
                    HitRow(hit, onOpen)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun HitRow(hit: SpeciesHit, onOpen: (String) -> Unit) {
    val also = hit.matchedName.takeIf { it != hit.primaryName && it != hit.scientificName }
    ListItem(
        supportingContent = {
            Column {
                Text(hit.scientificName, fontStyle = FontStyle.Italic)
                if (also != null) Text(stringResource(R.string.search_also_known, also), style = MaterialTheme.typography.bodySmall)
            }
        },
        modifier = Modifier.clickable { onOpen(hit.id) },
    ) {
        Text(hit.primaryName)
    }
}

@Composable
private fun Message(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}
