package nl.redjeplant.app.ui.plant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.common.Chip
import nl.redjeplant.app.ui.common.IconAction
import nl.redjeplant.app.ui.common.IconLook
import nl.redjeplant.app.ui.common.LineButton

// Made again each time: a formatter keeps the language it was made in, and the user can change that while the app is open.
private val DATE get() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val TIME get() = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

/** Care that was not logged when it was given. Stands with the care log, because it is not for every day. */
@Composable
internal fun PastCare(types: List<String>, onLog: (type: String, moment: Instant) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    IconAction(R.drawable.action_more, stringResource(R.string.past_title), { open = true }, look = IconLook.Quiet)
    if (open) PastCareDialog(types, { open = false }) { type, moment -> open = false; onLog(type, moment) }
}

@Composable
private fun PastCareDialog(types: List<String>, onClose: () -> Unit, onSave: (String, Instant) -> Unit) {
    var type by rememberSaveable { mutableStateOf(types.first()) }
    // Yesterday: for today there are the buttons below the plant.
    var at by rememberSaveable { mutableStateOf(LocalDateTime.now().minusDays(1).truncatedTo(ChronoUnit.MINUTES)) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    val moment = at.atZone(ZoneId.systemDefault()).toInstant()
    val past = moment <= Instant.now()

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.past_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.past_what), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    for (one in types) Chip(stringResource(Labels.of("care_event", one)), type == one) { type = one }
                }
                Text(stringResource(R.string.past_when), Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LineButton(DATE.format(at), { pickingDate = true })
                    LineButton(TIME.format(at), { pickingTime = true })
                }
                if (!past) {
                    Text(
                        stringResource(R.string.past_not_yet), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = { TextButton({ onSave(type, moment) }, enabled = past) { Text(stringResource(R.string.plants_save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.sync_cancel)) } },
    )
    if (pickingDate) PickDate(at.toLocalDate(), { pickingDate = false }) { at = it.atTime(at.toLocalTime()); pickingDate = false }
    if (pickingTime) PickTime(at.toLocalTime(), { pickingTime = false }) { at = at.toLocalDate().atTime(it); pickingTime = false }
}

/** The picker counts in UTC days, whatever the zone of the phone. */
private fun LocalDate.millis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun dateOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
private object UpToToday : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = dateOf(utcTimeMillis) <= LocalDate.now()
    override fun isSelectableYear(year: Int) = year <= LocalDate.now().year
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickDate(date: LocalDate, onClose: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(date.millis(), yearRange = 2000..LocalDate.now().year, selectableDates = UpToToday)
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton({ state.selectedDateMillis?.let { onPick(dateOf(it)) } }, enabled = state.selectedDateMillis != null) { Text(stringResource(R.string.past_choose)) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.sync_cancel)) } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickTime(time: LocalTime, onClose: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute)
    AlertDialog(
        onDismissRequest = onClose,
        text = { TimePicker(state, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton({ onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.past_choose)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.sync_cancel)) } },
    )
}
