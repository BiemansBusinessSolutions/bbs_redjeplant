package nl.redjeplant.app.ui.plants

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.core.userdb.LocalTime
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun PlantsScreen(model: PlantsViewModel, onFindPlant: () -> Unit, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    when (val s = state) {
        PlantsState.Loading -> CircularProgressIndicator(modifier.padding(24.dp))
        PlantsState.Error -> Text(stringResource(R.string.userdb_error), modifier.padding(16.dp))
        is PlantsState.Loaded ->
            if (s.plants.isEmpty()) {
                Empty(onFindPlant, modifier)
            } else {
                val today = LocalDate.now()
                LazyColumn(
                    modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(s.plants, key = { it.plant.id }) { card -> PlantCardView(card, today, onOpen) }
                }
            }
    }
}

@Composable
private fun PlantCardView(card: PlantCard, today: LocalDate, onOpen: (String) -> Unit) {
    Card(Modifier.fillMaxWidth().clickable { onOpen(card.plant.id) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(card.name ?: stringResource(R.string.plants_unknown_species), style = MaterialTheme.typography.titleMedium)
            card.scientificName?.let { Text(it, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(wateredText(card.plant.lastWateredAt, today), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Days are counted on the local date as written, like the care engine. */
@Composable
fun wateredText(lastWateredAt: String?, today: LocalDate): String {
    if (lastWateredAt == null) return stringResource(R.string.plants_never_watered)
    val days = ChronoUnit.DAYS.between(LocalTime.dateOf(lastWateredAt), today)
    return when {
        days <= 0 -> stringResource(R.string.plants_watered_today)
        days == 1L -> stringResource(R.string.plants_watered_yesterday)
        else -> stringResource(R.string.plants_watered_days_ago, days.toString())
    }
}

@Composable
private fun Empty(onFindPlant: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.plants_empty_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.plants_empty_body))
        Button(onClick = onFindPlant) { Text(stringResource(R.string.plants_empty_action)) }
    }
}
