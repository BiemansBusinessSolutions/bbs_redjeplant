package nl.redjeplant.app.ui.plants

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.core.care.Thirst
import nl.redjeplant.core.userdb.LocalTime
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun PlantsScreen(model: PlantsViewModel, onFindPlant: () -> Unit, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    LifecycleResumeEffect(model) {
        model.refresh()
        onPauseOrDispose {}
    }
    LaunchedEffect(model) {
        model.messages.collect { message ->
            val res = context.resources
            when (message) {
                is PlantsMessage.Logged -> {
                    val name = message.name ?: res.getString(R.string.plants_unknown_species)
                    val event = res.getString(Labels.of("care_event", message.type)).replaceFirstChar { it.lowercase() }
                    val result = snackbar.showSnackbar(
                        res.getString(R.string.plants_logged_for, name, event),
                        actionLabel = res.getString(R.string.plants_undo),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) model.undo(message)
                }
                PlantsMessage.Failed -> snackbar.showSnackbar(res.getString(R.string.plants_action_failed))
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val s = state) {
                PlantsState.Loading -> CircularProgressIndicator(Modifier.padding(24.dp))
                PlantsState.Error -> Text(stringResource(R.string.userdb_error), Modifier.padding(16.dp))
                is PlantsState.Loaded -> if (s.plants.isEmpty()) Empty(onFindPlant) else PlantList(s, model, onOpen)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun PlantList(state: PlantsState.Loaded, model: PlantsViewModel, onOpen: (String) -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.due.isNotEmpty()) {
            item(key = "today") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.reminders_today),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    for (item in state.due) {
                        DueRow(item, state.today, onOpen) { model.log(item.reminder.plantId, item.name, item.reminder.kind.eventType) }
                    }
                }
            }
        }
        items(state.plants, key = { it.plant.id }) { card ->
            PlantCardView(card, state.today, onOpen) { model.log(card.plant.id, card.name, "watered") }
        }
    }
}

@Composable
private fun DueRow(item: DueItem, today: LocalDate, onOpen: (String) -> Unit, onDone: () -> Unit) {
    val task = stringResource(Labels.of("reminders.task", item.reminder.kind.name))
    val name = item.name ?: stringResource(R.string.plants_unknown_species)
    val doneFor = stringResource(R.string.reminders_done_for, task, name)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable { onOpen(item.reminder.plantId) }.padding(vertical = 4.dp)) {
            Text(task, style = MaterialTheme.typography.titleMedium)
            Text(if (item.reminder.nextDueAt < today) "$name, ${stringResource(R.string.reminders_overdue)}" else name)
        }
        FilledTonalButton(onClick = onDone, modifier = Modifier.semantics { contentDescription = doneFor }) {
            Text(stringResource(R.string.reminders_done))
        }
    }
}

@Composable
private fun PlantCardView(card: PlantCard, today: LocalDate, onOpen: (String) -> Unit, onWatered: () -> Unit) {
    val name = card.name ?: stringResource(R.string.plants_unknown_species)
    val wateredToday = card.plant.lastWateredAt?.let { LocalTime.dateOf(it) >= today } ?: false
    val wateredFor = stringResource(R.string.plants_water_now_for, name)
    Card(Modifier.fillMaxWidth().clickable { onOpen(card.plant.id) }) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                card.scientificName?.let { Text(it, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(thirstText(card.thirst) ?: wateredText(card.plant.lastWateredAt, today), style = MaterialTheme.typography.bodyMedium)
                // A thirsty plant already says so in the line above.
                if (card.attention && card.thirst.droop == 0.0) {
                    Text(stringResource(R.string.advice_needs_attention), color = MaterialTheme.colorScheme.error)
                }
            }
            // A second watering on the same day can be logged on the plant's own page.
            FilledTonalButton(
                onClick = onWatered,
                enabled = !wateredToday,
                modifier = Modifier.semantics { contentDescription = wateredFor },
            ) { Text(stringResource(R.string.plants_water_now)) }
        }
    }
}

/** "Water in 3 days", "Water today" or "Is thirsty"; null when there is no rhythm to go by. */
@Composable
fun thirstText(thirst: Thirst): String? {
    val days = thirst.days ?: return null
    return when {
        days > 1 -> stringResource(R.string.thirst_in_days, days.toString())
        days == 1 -> stringResource(R.string.thirst_tomorrow)
        days == 0 -> stringResource(R.string.thirst_today)
        else -> stringResource(R.string.thirst_late)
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
private fun Empty(onFindPlant: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.plants_empty_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.plants_empty_body))
        Button(onClick = onFindPlant) { Text(stringResource(R.string.plants_empty_action)) }
    }
}
