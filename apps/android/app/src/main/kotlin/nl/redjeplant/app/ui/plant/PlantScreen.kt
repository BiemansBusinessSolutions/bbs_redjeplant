package nl.redjeplant.app.ui.plant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.check.CheckButton
import nl.redjeplant.app.ui.check.foundText
import nl.redjeplant.app.ui.common.BackButton
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.LineButton
import nl.redjeplant.app.ui.common.MainButton
import nl.redjeplant.app.ui.common.Notice
import nl.redjeplant.app.ui.common.Page
import nl.redjeplant.app.ui.common.Section
import nl.redjeplant.app.ui.common.Stage
import nl.redjeplant.app.ui.common.fieldColours
import nl.redjeplant.app.ui.common.nameStyle
import nl.redjeplant.app.ui.draw.Done
import nl.redjeplant.app.ui.draw.MyPlant
import nl.redjeplant.app.ui.plants.thirstText
import nl.redjeplant.app.ui.plants.wateredText
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.care.Watering
import nl.redjeplant.core.check.Outcome
import nl.redjeplant.core.check.PastCheck
import nl.redjeplant.core.userdb.CareEventRow
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.UserRepo

@Composable
fun PlantScreen(
    model: PlantViewModel, onBack: () -> Unit, onOpenSpecies: (String) -> Unit, onLook: (sizeFirst: Boolean) -> Unit,
    onCheck: (speciesId: String, symptom: String?) -> Unit, onRemoved: () -> Unit,
    /** Opened for the question how it went after a check. */
    asked: Boolean = false,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var done by remember { mutableStateOf<Done?>(null) }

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
                is PlantMessage.CheckDeleted -> res.getString(R.string.plants_event_deleted, res.getString(R.string.check_open)) to true
                is PlantMessage.Noted -> res.getString(R.string.check_noted) to true
                PlantMessage.Saved -> res.getString(R.string.plants_saved) to false
                PlantMessage.Failed -> res.getString(R.string.plants_action_failed) to false
            }
            if (message == PlantMessage.Failed) done = null
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                text,
                actionLabel = if (undoable) res.getString(R.string.plants_undo) else null,
                duration = if (undoable) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                if (message is PlantMessage.Logged) done = null
                model.undo(message)
            }
        }
    }

    // The snackbar sits below the page, not on top of it: over the page it covered "Remove plant" for ten seconds.
    Column(Modifier.fillMaxSize().background(Rjp.colours.background)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val s = state) {
                PlantState.Loading -> Unit
                PlantState.NotFound -> Notice(R.string.plants_back, R.string.plants_not_found, onBack)
                PlantState.Error -> Notice(R.string.plants_back, R.string.userdb_error, onBack)
                is PlantState.Loaded -> CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) {
                    PlantContent(s, model, onBack, onOpenSpecies, onLook, onCheck, onRemoved, asked, done) { done = it }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.CenterHorizontally))
    }
}

/** What can be done on a plant's page. */
interface PlantActions {
    fun log(type: String)
    fun deleteEvent(event: CareEventRow)
    fun deleteCheck(check: PastCheck)
    fun setOutcome(check: PastCheck, outcome: Outcome)
    fun setReminder(kind: ReminderKind, intervalDays: Int)
    fun deleteReminder(kind: ReminderKind)
    /** [own] is the rhythm the user chose (null: what we suggest); a water reminder follows with [days]. */
    fun setRhythm(own: Int?, days: Int)
    fun keepRhythm()
    fun save(nickname: String, location: String)
    fun remove(onRemoved: () -> Unit)
}

@Composable
fun PlantContent(
    state: PlantState.Loaded,
    actions: PlantActions,
    onBack: () -> Unit,
    onOpenSpecies: (String) -> Unit,
    onLook: (sizeFirst: Boolean) -> Unit,
    onCheck: (speciesId: String, symptom: String?) -> Unit,
    onRemoved: () -> Unit,
    asked: Boolean = false,
    /** What the drawing shows: the plant gets water, food, a new pot. */
    done: Done? = null,
    onDone: (Done?) -> Unit = {},
) {
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val drawing = remember { BringIntoViewRequester() }
    val log = { type: String ->
        onDone(Done.of(type))
        actions.log(type)
    }
    // The buttons for other care are lower on the page than the drawing.
    LaunchedEffect(done) { if (done?.shown == false) drawing.bringIntoView() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Top(state, onBack, onOpenSpecies, { onLook(false) }, { onCheck(it, null) }, log, done, drawing)
        Column(Modifier.widthIn(max = Page).fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 40.dp)) {
            state.askAbout?.let { check -> HowNow(state, check, actions, asked) { state.species?.let { onCheck(it.id, check.symptom) } } }
            state.offer?.let { Offer(it, actions) }
            OtherCare(log)
            Section(stringResource(R.string.advice_title)) { AdviceContent(state) }
            WhyRhythm(state, actions) { onLook(true) }
            Section(stringResource(R.string.reminders_title)) { RemindersContent(state, actions) }
            Section(stringResource(R.string.plants_history)) {
                if (state.events.isEmpty() && state.checks.isEmpty()) {
                    Text(stringResource(R.string.plants_history_empty), color = Rjp.colours.muted)
                } else {
                    // The care log and the checks together, newest first.
                    for (item in (state.events + state.checks).sortedByDescending { OffsetDateTime.parse(if (it is PastCheck) it.occurredAt else (it as CareEventRow).occurredAt).toInstant() }) when (item) {
                        is CareEventRow -> HistoryRow(stringResource(Labels.of("care_event", item.type)), item.occurredAt, item.note) { actions.deleteEvent(item) }
                        is PastCheck -> HistoryRow(
                            state.checkTexts.of("symptom.${item.symptom}", state.check).orEmpty(), item.occurredAt,
                            foundText(item, state.checkTexts, state.check),
                        ) { actions.deleteCheck(item) }
                    }
                }
            }
            Section(stringResource(R.string.plants_edit)) { EditForm(state.plant.id, state.plant.nickname, state.plant.location, actions::save) }
            LineButton(stringResource(R.string.plants_remove), { confirmRemove = true }, Modifier.padding(top = 36.dp))
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            text = { Text(stringResource(R.string.plants_remove_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; actions.remove(onRemoved) }) { Text(stringResource(R.string.plants_remove_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.plants_cancel)) } },
        )
    }
}

/** The plant itself: its name, when it wants water, the button for that, and its drawing. */
@Composable
private fun Top(
    state: PlantState.Loaded, onBack: () -> Unit, onOpenSpecies: (String) -> Unit, onLook: () -> Unit, onCheck: (String) -> Unit, onLog: (String) -> Unit,
    done: Done?, drawing: BringIntoViewRequester,
) {
    val plant = state.plant
    val species = state.species
    val name = plant.nickname ?: species?.primaryName ?: stringResource(R.string.plants_unknown_species)
    Stage(Rjp.colours.stage, Rjp.colours.stageFloor, 110.dp) {
        BackButton(stringResource(R.string.plants_back), onBack)
        Text(name, Modifier.semantics { heading() }, style = nameStyle(name))
        if (species != null) {
            Row(Modifier.padding(top = 8.dp)) {
                Text(species.scientificName, fontStyle = FontStyle.Italic)
                plant.location?.let { Text(", $it") }
            }
            LinkButton(stringResource(R.string.plants_species_link)) { onOpenSpecies(species.id) }
        } else {
            plant.location?.let { Text(it, Modifier.padding(top = 8.dp)) }
        }
        thirstText(state.thirst)?.let { Text(it, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.headlineMedium) }
        Text(wateredText(plant.lastWateredAt, state.today), Modifier.padding(top = 2.dp, bottom = 16.dp))
        Watering.amount(species, plant.look.potDiameterCm)?.let {
            Text(stringResource(R.string.water_amount, it.toString()), Modifier.padding(bottom = 16.dp))
        }
        MainButton(stringResource(R.string.plants_water_now), { onLog("watered") }, Modifier.fillMaxWidth())
        if (state.thirst.now) {
            LineButton(stringResource(R.string.water_still_wet), { onLog("soil_wet") }, Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 60.dp))
        }
        if (species != null && state.check != null) CheckButton { onCheck(species.id) }
        LinkButton(stringResource(R.string.look_open), onLook)
        MyPlant(
            plant.id, species?.scientificName.orEmpty(), plant.look, plant.photoId,
            Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 18.dp).fillMaxWidth(0.66f).widthIn(max = 270.dp)
                .bringIntoViewRequester(drawing),
            droop = state.thirst.droop.toFloat(), done = done,
        )
    }
}

@Composable
internal fun LinkButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick, contentPadding = PaddingValues(end = 12.dp), shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.textButtonColors(contentColor = Rjp.colours.text),
    ) { Text(text, textDecoration = TextDecoration.Underline, style = MaterialTheme.typography.bodyLarge) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OtherCare(onLog: (String) -> Unit) {
    Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.plants_log_other), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Watering has its own, larger button: it is what people log most.
            for (type in UserRepo.QUICK_EVENTS - "watered") LineButton(stringResource(Labels.of("care_event", type)), { onLog(type) })
        }
    }
}

private val DAY = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)

/** Two weeks after a check: did it help? "Still the same" goes on with a new check. */
@Composable
private fun HowNow(state: PlantState.Loaded, check: PastCheck, actions: PlantActions, asked: Boolean, onAgain: () -> Unit) {
    val here = remember { BringIntoViewRequester() }
    if (asked) LaunchedEffect(here) { here.bringIntoView() }
    fun text(key: String) = state.checkTexts.of(key, state.check).orEmpty()
    Column(
        Modifier.padding(top = 24.dp).bringIntoViewRequester(here).fillMaxWidth().background(Rjp.colours.surface, MaterialTheme.shapes.medium).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text("again.${check.symptom}"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge.copy(hyphens = Hyphens.None))
        Text(stringResource(R.string.check_last_time, DAY.format(LocalTime.asWritten(check.occurredAt)), foundText(check, state.checkTexts, state.check)))
        MainButton(text("again.no"), { actions.setOutcome(check, Outcome.better) }, Modifier.fillMaxWidth())
        MainButton(text("again.yes"), { actions.setOutcome(check, Outcome.same); onAgain() }, Modifier.fillMaxWidth())
        LineButton(text("answer.unknown"), { actions.setOutcome(check, Outcome.unknown) }, Modifier.fillMaxWidth().heightIn(min = 60.dp))
    }
}

private val WHEN = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

@Composable
private fun HistoryRow(label: String, occurredAt: String, more: String?, onDelete: () -> Unit) {
    // The date and time as the user experienced them: the offset as written, not the device's zone.
    val whenText = WHEN.format(LocalTime.asWritten(occurredAt))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(whenText, style = MaterialTheme.typography.bodyMedium, color = Rjp.colours.muted)
            more?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.plants_delete_event, label, whenText), tint = Rjp.colours.muted)
        }
    }
    HorizontalDivider()
}

@Composable
private fun EditForm(plantId: String, nickname: String?, location: String?, onSave: (String, String) -> Unit) {
    var name by rememberSaveable(plantId) { mutableStateOf(nickname.orEmpty()) }
    var place by rememberSaveable(plantId) { mutableStateOf(location.orEmpty()) }
    Field(stringResource(R.string.plants_nickname), name) { name = it }
    Field(stringResource(R.string.plants_location), place) { place = it }
    MainButton(stringResource(R.string.plants_save), { onSave(name, place) })
}

/** A text field under its label. */
@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // The field itself carries the label for TalkBack.
        Text(label, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value, onChange, singleLine = true, shape = MaterialTheme.shapes.small, colors = fieldColours(),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}
