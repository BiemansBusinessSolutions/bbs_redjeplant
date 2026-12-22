package nl.redjeplant.app.ui.plant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.plants.thirstText
import nl.redjeplant.app.ui.plants.wateredText
import nl.redjeplant.core.userdb.CareEventRow
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.UserRepo
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun PlantScreen(model: PlantViewModel, onOpenSpecies: (String) -> Unit, onRemoved: () -> Unit, modifier: Modifier = Modifier) {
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
            val (text, undoable) = when (message) {
                is PlantMessage.Logged -> res.getString(R.string.plants_logged, res.getString(Labels.of("care_event", message.type))) to true
                is PlantMessage.Deleted -> res.getString(R.string.plants_event_deleted, res.getString(Labels.of("care_event", message.type))) to true
                PlantMessage.Saved -> res.getString(R.string.plants_saved) to false
                PlantMessage.Failed -> res.getString(R.string.plants_action_failed) to false
            }
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                text,
                actionLabel = if (undoable) res.getString(R.string.plants_undo) else null,
                duration = if (undoable) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) model.undo(message)
        }
    }

    // The snackbar sits below the page, not on top of it: over the page it covered "Remove plant" for ten seconds.
    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val s = state) {
                PlantState.Loading -> CircularProgressIndicator(Modifier.padding(24.dp))
                PlantState.NotFound -> Text(stringResource(R.string.plants_not_found), Modifier.padding(16.dp))
                PlantState.Error -> Text(stringResource(R.string.userdb_error), Modifier.padding(16.dp))
                is PlantState.Loaded -> PlantDetail(s, model, onOpenSpecies, onRemoved)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.CenterHorizontally))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlantDetail(state: PlantState.Loaded, model: PlantViewModel, onOpenSpecies: (String) -> Unit, onRemoved: () -> Unit) {
    val plant = state.plant
    val species = state.species
    var confirmRemove by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                plant.nickname ?: species?.primaryName ?: stringResource(R.string.plants_unknown_species),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            if (species != null) {
                Text(species.scientificName, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { onOpenSpecies(species.id) }) { Text(stringResource(R.string.plants_species_link)) }
            }
            thirstText(state.thirst)?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            Text(wateredText(plant.lastWateredAt, state.today))
        }

        Section(stringResource(R.string.plants_log_title)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (type in UserRepo.QUICK_EVENTS) {
                    FilledTonalButton(onClick = { model.log(type) }) { Text(stringResource(Labels.of("care_event", type))) }
                }
            }
        }

        Section(stringResource(R.string.advice_title)) { AdviceContent(state) }

        Section(stringResource(R.string.reminders_title)) { RemindersContent(state, model) }

        Section(stringResource(R.string.plants_history)) {
            if (state.events.isEmpty()) {
                Text(stringResource(R.string.plants_history_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                for (event in state.events) HistoryRow(event, onDelete = { model.deleteEvent(event) })
            }
        }

        Section(stringResource(R.string.plants_edit)) { EditForm(plant.id, plant.nickname, plant.location, model::save) }

        OutlinedButton(onClick = { confirmRemove = true }) { Text(stringResource(R.string.plants_remove)) }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            text = { Text(stringResource(R.string.plants_remove_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; model.remove(onRemoved) }) { Text(stringResource(R.string.plants_remove_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.plants_cancel)) } },
        )
    }
}

private val WHEN = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

@Composable
private fun HistoryRow(event: CareEventRow, onDelete: () -> Unit) {
    val label = stringResource(Labels.of("care_event", event.type))
    // The date and time as the user experienced them: the offset as written, not the device's zone.
    val whenText = WHEN.format(LocalTime.asWritten(event.occurredAt))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            Text(whenText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            event.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.plants_delete_event, label, whenText))
        }
    }
}

@Composable
private fun EditForm(plantId: String, nickname: String?, location: String?, onSave: (String, String) -> Unit) {
    var name by rememberSaveable(plantId) { mutableStateOf(nickname.orEmpty()) }
    var place by rememberSaveable(plantId) { mutableStateOf(location.orEmpty()) }
    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.plants_nickname)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(place, { place = it }, label = { Text(stringResource(R.string.plants_location)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    FilledTonalButton(onClick = { onSave(name, place) }) { Text(stringResource(R.string.plants_save)) }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}
