package nl.redjeplant.app.ui.plant

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import nl.redjeplant.app.R
import nl.redjeplant.app.reminders.ReminderNotifications
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.core.care.Reminders
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.ReminderRow
import nl.redjeplant.core.userdb.UserRepo
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** What needs doing now, then how to care for this species in general. */
@Composable
internal fun AdviceContent(state: PlantState.Loaded) {
    val care = state.species?.care
    val advice = state.advice
    if (care == null || advice == null) {
        Text(stringResource(R.string.advice_no_profile))
        return
    }
    val due = Reminders.due(state.reminders, state.today)
    // What a reminder asks for today belongs here too, or the page would say there is nothing to do.
    for (r in due) Text(stringResource(Labels.of("reminders.task", r.kind.name)), style = MaterialTheme.typography.titleSmall)
    if (due.isEmpty() && advice.urgent.isEmpty()) Text(stringResource(R.string.advice_nothing_urgent))
    for (item in advice.urgent) {
        Text(stringResource(Labels.of(item.cause)), style = MaterialTheme.typography.titleSmall)
        for (action in item.actions) Text(stringResource(Labels.of(action)))
    }
    Text(stringResource(R.string.advice_how_to_care), style = MaterialTheme.typography.titleSmall)
    for (tip in advice.tips) {
        val label = Labels.of(tip.key)
        Text(tip.number?.let { stringResource(label, it.toString()) } ?: stringResource(label))
    }
    Text(
        "${stringResource(R.string.advice_general_note)} ${stringResource(Labels.of("confidence", care.confidence))}.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun RemindersContent(state: PlantState.Loaded, model: PlantViewModel) {
    val context = LocalContext.current
    var notifications by remember { mutableStateOf(ReminderNotifications.enabled(context)) }
    // The user can change this in Android's settings and come back.
    LifecycleResumeEffect(Unit) {
        notifications = ReminderNotifications.enabled(context)
        onPauseOrDispose {}
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifications = ReminderNotifications.enabled(context)
    }

    for (kind in ReminderKind.entries) {
        val reminder = state.reminders.find { it.kind == kind }
        ReminderToggle(kind, reminder != null) { on ->
            if (on) {
                model.setReminder(kind, Reminders.suggestInterval(kind, state.species?.care) ?: 7)
                // Android asks at most twice; after that this does nothing and the button below leads to the settings.
                if (!notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else {
                model.deleteReminder(kind)
            }
        }
        if (reminder != null) ReminderInterval(reminder, state.today) { model.setReminder(kind, it) }
    }

    if (state.reminders.isNotEmpty() && !notifications) {
        Text(stringResource(R.string.notify_off), color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }) { Text(stringResource(R.string.notify_turn_on)) }
    }
}

@Composable
private fun ReminderToggle(kind: ReminderKind, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Labels.of("reminders.kind", kind.name)), Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null)
    }
}

private val DUE_DATE = DateTimeFormatter.ofPattern("d MMMM")

@Composable
private fun ReminderInterval(reminder: ReminderRow, today: LocalDate, onChange: (Int) -> Unit) {
    var text by rememberSaveable(reminder.id) { mutableStateOf(reminder.intervalDays.toString()) }
    val days = text.toIntOrNull()?.takeIf { it in 1..UserRepo.MAX_INTERVAL_DAYS }
    val label = "${stringResource(Labels.of("reminders.kind", reminder.kind.name))}: ${stringResource(R.string.reminders_every)}"
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.reminders_every))
        OutlinedTextField(
            value = text,
            onValueChange = { new ->
                text = new.filter(Char::isDigit).take(4)
                text.toIntOrNull()?.takeIf { it in 1..UserRepo.MAX_INTERVAL_DAYS && it != reminder.intervalDays }?.let(onChange)
            },
            isError = days == null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(88.dp).semantics { contentDescription = label },
        )
        Text(stringResource(R.string.reminders_days))
    }
    Text(
        if (reminder.nextDueAt <= today) stringResource(R.string.reminders_due_now)
        else stringResource(R.string.reminders_next, DUE_DATE.format(reminder.nextDueAt)),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
