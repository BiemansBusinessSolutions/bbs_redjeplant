package nl.redjeplant.app.ui.plant

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import nl.redjeplant.app.R
import nl.redjeplant.app.reminders.ReminderNotifications
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.common.IconAction
import nl.redjeplant.app.ui.common.LineButton
import nl.redjeplant.app.ui.common.MainButton
import nl.redjeplant.app.ui.common.Section
import nl.redjeplant.app.ui.common.fieldColours
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.care.Reminders
import nl.redjeplant.core.care.RhythmOffer
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.ReminderRow
import nl.redjeplant.core.userdb.UserRepo

/** What needs doing now, then how to care for this species in general. */
@Composable
internal fun AdviceContent(state: PlantState.Loaded) {
    val care = state.species?.care
    val advice = state.advice
    if (care == null || advice == null) {
        Text(stringResource(R.string.advice_no_profile))
        return
    }
    val due = Reminders.due(state.reminders, state.today).map { it.kind }
    val tasks = ReminderKind.entries.filter { it in due || (it == ReminderKind.water && state.thirst.now) }
    // What a reminder asks for today belongs here too, or the page would say there is nothing to do.
    for (kind in tasks) Todo(stringResource(Labels.of("reminders.task", kind.name)))
    if (state.tooDark) Todo(stringResource(R.string.advice_too_dark))
    if (tasks.isEmpty() && !state.tooDark && advice.urgent.isEmpty()) Text(stringResource(R.string.advice_nothing_urgent))
    for (item in advice.urgent) Todo(stringResource(Labels.of(item.cause)), item.actions.map { stringResource(Labels.of(it)) })
    Text(stringResource(R.string.advice_how_to_care), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
    for (tip in advice.tips) {
        val label = Labels.of(tip.key)
        Text(tip.number?.let { stringResource(label, it.toString()) } ?: stringResource(label))
    }
    Text(
        "${stringResource(R.string.advice_general_note)} ${stringResource(Labels.of("confidence", care.confidence))}.",
        style = MaterialTheme.typography.bodySmall,
        color = Rjp.colours.muted,
    )
}

/** Something that needs doing now, and how. */
@Composable
private fun Todo(what: String, how: List<String> = emptyList()) {
    Column(
        Modifier.fillMaxWidth().background(Rjp.colours.surface, MaterialTheme.shapes.small).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = Rjp.colours.warning)
            Text(what, style = MaterialTheme.typography.titleMedium, color = Rjp.colours.warning)
        }
        for (step in how) Text(step)
    }
}

/** The care log says that another rhythm fits this plant better. */
@Composable
internal fun Offer(offer: RhythmOffer, actions: PlantActions) {
    val days = offer.days.toString()
    Column(
        Modifier.padding(top = 24.dp).fillMaxWidth().background(Rjp.colours.surface, MaterialTheme.shapes.medium).padding(20.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.rhythm_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(if (offer.longer) R.string.rhythm_longer else R.string.rhythm_shorter, days))
        MainButton(stringResource(R.string.rhythm_every, days), { actions.setRhythm(offer.days, offer.days) }, Modifier.fillMaxWidth())
        LineButton(stringResource(R.string.rhythm_keep), actions::keepRhythm, Modifier.fillMaxWidth().heightIn(min = 60.dp))
    }
}

/** Where the days between waterings come from. */
@Composable
internal fun WhyRhythm(state: PlantState.Loaded, actions: PlantActions, onFillIn: () -> Unit) {
    val suggested = state.suggested ?: return
    val interval = state.interval?.takeIf { it > 1 } ?: return
    val look = state.plant.look
    val own = interval != suggested.days
    val why = listOfNotNull(
        stringResource(R.string.rhythm_species, suggested.base.toString()),
        look.light?.takeIf { it != "bright_indirect" }?.let { stringResource(Labels.of("rhythm.light", it)) },
        suggested.large?.let { stringResource(if (it) R.string.rhythm_size_large else R.string.rhythm_size_small) },
        if (own) stringResource(R.string.rhythm_own, interval.toString()) else null,
    )
    Section(stringResource(R.string.rhythm_why, interval.toString())) {
        Text(why.joinToString(" "))
        if (own) {
            LineButton(stringResource(R.string.rhythm_back, suggested.days.toString()), { actions.setRhythm(null, suggested.days) })
        } else if (look.light == null || look.potDiameterCm == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.rhythm_fill_in), Modifier.weight(1f))
                IconAction(R.drawable.action_size, stringResource(R.string.look_tab_size), onFillIn)
            }
        }
    }
}

@Composable
internal fun RemindersContent(state: PlantState.Loaded, actions: PlantActions) {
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
                val days = if (kind == ReminderKind.water) state.interval else Reminders.suggestInterval(kind, state.species?.care)
                actions.setReminder(kind, days ?: 7)
                // Android asks at most twice; after that this does nothing and the button below leads to the settings.
                if (!notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else {
                actions.deleteReminder(kind)
            }
        }
        if (reminder != null) ReminderInterval(reminder, state.today) { actions.setReminder(kind, it) }
    }

    if (state.reminders.isNotEmpty() && !notifications) {
        Text(stringResource(R.string.notify_off), color = Rjp.colours.muted)
        LineButton(stringResource(R.string.notify_turn_on), {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }, icon = R.drawable.action_reminders)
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
    var text by rememberSaveable(reminder.id, reminder.intervalDays) { mutableStateOf(reminder.intervalDays.toString()) }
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
            colors = fieldColours(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(88.dp).semantics { contentDescription = label },
        )
        Text(stringResource(R.string.reminders_days))
    }
    Text(
        if (reminder.nextDueAt <= today) stringResource(R.string.reminders_due_now)
        else stringResource(R.string.reminders_next, DUE_DATE.format(reminder.nextDueAt)),
        color = Rjp.colours.muted,
    )
}
