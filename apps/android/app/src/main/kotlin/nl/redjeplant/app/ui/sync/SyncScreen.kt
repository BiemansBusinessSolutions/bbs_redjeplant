package nl.redjeplant.app.ui.sync

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.redjeplant.app.R
import nl.redjeplant.app.billing.ManageSubscription
import nl.redjeplant.app.data.PlantPhoto
import nl.redjeplant.app.sync.SyncAttention
import nl.redjeplant.app.sync.SyncOffer
import nl.redjeplant.app.sync.SyncState
import nl.redjeplant.app.sync.SyncStatus
import nl.redjeplant.app.ui.common.BackButton
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.IconAction
import nl.redjeplant.app.ui.common.LineButton
import nl.redjeplant.app.ui.common.MainButton
import nl.redjeplant.app.ui.common.Page
import nl.redjeplant.app.ui.common.Section
import nl.redjeplant.app.ui.common.fieldColours
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.sync.Device
import nl.redjeplant.core.sync.PlantCode
import nl.redjeplant.core.sync.Subscription
import nl.redjeplant.core.sync.SyncException

/** Sync: making or entering a plant code, paying, and everything after (shared/sync/SPEC.md). [pay] is the way to pay, and [photo] is for a QR code. */
@Composable
fun SyncScreen(model: SyncViewModel, photo: PlantPhoto, onBack: () -> Unit, pay: @Composable () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val sync by model.syncState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.look()
        onPauseOrDispose {}
    }
    BackHandler(state.join != null || state.newDevice != null) { if (state.newDevice != null) model.closeNew() else model.leave() }
    SyncContent(state, sync, model, photo, onBack, pay)
}

@Composable
internal fun SyncContent(state: SyncScreenState, sync: SyncState, model: SyncViewModel, photo: PlantPhoto, onBack: () -> Unit, pay: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) {
        Column(
            Modifier.fillMaxSize().background(Rjp.colours.background).verticalScroll(rememberScrollState()).statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = Page).fillMaxWidth().padding(horizontal = Gutter).padding(top = 8.dp, bottom = 40.dp)) {
                BackButton(stringResource(R.string.settings_title), if (state.newDevice != null) model::closeNew else if (state.join != null) model::leave else onBack)
                val sub = sync.garden?.subscription
                when {
                    sync.status == SyncStatus.LOADING -> CircularProgressIndicator(Modifier.padding(24.dp))
                    state.newDevice != null -> Share(state, sync, state.newDevice, model)
                    state.join != null && model.canJoin(sync) -> Join(state, state.join, model, photo)
                    sync.status == SyncStatus.OFF -> Off(state, sync.removed, model)
                    !sync.kept -> NewCode(state, sub, model)
                    else -> On(state, sync, model, photo, pay)
                }
            }
        }
    }
}

@Composable
private fun Title(text: String) =
    Text(text, Modifier.padding(top = 8.dp, bottom = 16.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall)

@Composable
private fun Stack(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier, Arrangement.spacedBy(14.dp), content = content)

@Composable
private fun Buttons(content: @Composable () -> Unit) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
) { content() }

@Composable
private fun Problem(problem: SyncProblem?) {
    if (problem == null) return
    val text = if (problem.word == null) stringResource(problem.text) else stringResource(problem.text, problem.word)
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = Rjp.colours.warning, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun Off(state: SyncScreenState, removed: Boolean, model: SyncViewModel) {
    Title(stringResource(R.string.sync_heading))
    Stack {
        if (removed) Card { Text(stringResource(R.string.sync_removed)) }
        Text(stringResource(R.string.sync_intro))
        if (state.offer == SyncOffer.JOIN) Text(stringResource(R.string.pay_not_for_sale))
        if (state.offer == SyncOffer.NONE) {
            Text(stringResource(R.string.sync_error_offline))
            LineButton(stringResource(R.string.pay_try_again), model::look)
        }
        Buttons {
            if (state.offer == SyncOffer.ALL) {
                MainButton(stringResource(if (state.busy) R.string.sync_looking else R.string.sync_start), model::start, enabled = !state.busy)
            }
            LineButton(stringResource(R.string.sync_have_code), model::enter)
        }
        Problem(state.problem)
    }
}

/** A code that the user has not kept yet. */
@Composable
private fun NewCode(state: SyncScreenState, sub: Subscription?, model: SyncViewModel) {
    Title(stringResource(if (sub?.state == Subscription.State.ACTIVE) R.string.sync_code_new_heading else R.string.sync_code_heading))
    Stack {
        Text(stringResource(R.string.sync_code_body))
        KeepCode(state, model)
        Text(stringResource(R.string.sync_secret))
        Buttons {
            MainButton(stringResource(R.string.sync_kept), model::keep, enabled = !state.busy)
            if (sub?.state == Subscription.State.NONE) LineButton(stringResource(R.string.sync_cancel), model::drop)
        }
        Problem(state.problem)
    }
}

/** The own code, and ways to keep it. */
@Composable
private fun KeepCode(state: SyncScreenState, model: SyncViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copied by remember(state.names) { mutableStateOf(false) }
    val list = state.names.mapIndexed { i, name -> "${i + 1}. $name" }.joinToString("\n")
    val text = stringResource(R.string.sync_file_text, list, state.link.orEmpty())
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()).use { it.write(text.toByteArray()) } }
            } catch (_: IOException) {
                model.failed()
            }
        }
    }
    val fileName = stringResource(R.string.sync_file_name)
    CodeShelf(state.names)
    Buttons {
        IconAction(R.drawable.action_save, stringResource(R.string.sync_save_file), { create.launch(fileName) })
        IconAction(if (copied) R.drawable.action_check else R.drawable.action_copy, stringResource(if (copied) R.string.sync_copied else R.string.sync_copy), {
            copy(context, state.names.joinToString(" "))
            copied = true
        })
    }
}

/** Android does not show the text of it on the screen. */
private fun copy(context: Context, code: String) {
    val clip = ClipData.newPlainText("", code)
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

@Composable
private fun Join(state: SyncScreenState, join: JoinState, model: SyncViewModel, photo: PlantPhoto) {
    Title(stringResource(R.string.sync_join_title))
    Stack {
        if (!join.complete) {
            if (join.pair != null) {
                Pair(join.pair, join.pairOver, model)
                ScanCode(photo, model::scannedCode)
                Text(stringResource(R.string.sync_join_heading), Modifier.padding(top = 22.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            }
            Text(stringResource(R.string.sync_join_body))
            OutlinedTextField(
                join.typed, model::type, Modifier.fillMaxWidth(), singleLine = true, shape = MaterialTheme.shapes.medium, colors = fieldColours(),
                label = { Text(stringResource(R.string.sync_join_field, (join.place + 1).toString())) },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions { model.submit() },
            )
            if (join.typed.isNotBlank() && join.suggestions.isNotEmpty()) Buttons {
                for (name in join.suggestions) LineButton(name, { model.pick(name) })
            }
        }
        Problem(state.problem)
        if (state.busy) Text(stringResource(R.string.sync_looking), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (join.found != null) {
            Text(stringResource(R.string.sync_join_confirm), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Buttons {
            if (join.found != null) MainButton(stringResource(R.string.sync_join_yes), model::join, enabled = !state.busy)
            if (join.complete && !state.busy && join.found == null) {
                MainButton(stringResource(R.string.pay_try_again), model::find)
                LineButton(stringResource(R.string.sync_join_clear), model::clear)
            }
            if (!state.busy) LineButton(stringResource(R.string.sync_cancel), model::leave)
        }
        CodeShelf(join.names, places = PlantCode.LENGTH, onRemove = if (state.busy) null else model::remove)
    }
}

/** On the new phone: a QR code for a device that syncs, and the two plants that it shows after scanning. */
@Composable
private fun ColumnScope.Pair(pair: PairCode, over: Boolean, model: SyncViewModel) {
    LifecycleResumeEffect(pair) {
        model.watchPair()
        onPauseOrDispose { model.hidePair() }
    }
    if (over) {
        Text(stringResource(R.string.sync_pair_over))
        LineButton(stringResource(R.string.sync_pair_again), model::pairAgain)
        return
    }
    Text(stringResource(R.string.sync_pair_body))
    QrCode(pair.link, stringResource(R.string.sync_pair_qr))
    Text(stringResource(R.string.sync_pair_same))
    TwoPlants(pair.names)
}

@Composable
private fun TwoPlants(names: List<String>) =
    CodeShelf(names, Modifier.widthIn(max = 280.dp), label = stringResource(R.string.sync_pair_names), pair = true)

/** On a phone that syncs: giving the plant code to the new device of which the QR code was scanned. */
@Composable
private fun Share(state: SyncScreenState, sync: SyncState, new: NewDevice, model: SyncViewModel) {
    Title(stringResource(R.string.sync_share_heading))
    Stack {
        if (sync.status != SyncStatus.ON || !sync.kept || sync.attention == SyncAttention.GONE) {
            Text(stringResource(R.string.sync_share_off))
            LineButton(stringResource(R.string.sync_share_close), model::closeNew)
        } else if (new.done) {
            Text(stringResource(R.string.sync_share_done), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            MainButton(stringResource(R.string.sync_share_close), model::closeNew)
        } else {
            Text(stringResource(R.string.sync_share_body))
            TwoPlants(new.names)
            Text(stringResource(R.string.sync_share_check))
            Problem(state.problem)
            Buttons {
                MainButton(stringResource(if (state.busy) R.string.sync_looking else R.string.sync_share_yes), model::answer, enabled = !state.busy)
                if (!state.busy) LineButton(stringResource(R.string.sync_cancel), model::closeNew)
            }
        }
    }
}

/** The devices that sync, and shutting one out. */
@Composable
private fun Devices(state: SyncScreenState, devices: List<Device>, model: SyncViewModel) = Stack {
    val today = LocalDate.now()
    devices.forEachIndexed { i, device -> key(device.id) {
        val name = device.name.ifEmpty { stringResource(R.string.sync_devices_unknown) }
        val asking = state.asking == SyncQuestion.REMOVE && state.removing == device.id
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                val seen = when {
                    i == 0 -> stringResource(R.string.sync_devices_this)
                    device.seen == null -> null
                    device.seen!! >= today -> stringResource(R.string.sync_devices_today)
                    else -> stringResource(R.string.sync_devices_seen, format(device.seen!!, "d MMMM yyyy"))
                }
                if (seen != null) Text(seen, color = Rjp.colours.muted, style = MaterialTheme.typography.bodySmall)
            }
            val remove = stringResource(R.string.sync_devices_remove_name, name)
            if (i > 0 && !asking) {
                LineButton(stringResource(R.string.sync_devices_remove), { model.ask(SyncQuestion.REMOVE, device.id) }, Modifier.semantics { contentDescription = remove })
            }
        }
        if (asking) Confirm(state, R.string.sync_devices_confirm, R.string.sync_devices_remove, model, also = R.string.sync_devices_code)
    } }
}

@Composable
private fun On(state: SyncScreenState, sync: SyncState, model: SyncViewModel, photo: PlantPhoto, pay: @Composable () -> Unit) {
    val sub = sync.garden?.subscription
    val gone = sync.attention == SyncAttention.GONE
    Title(stringResource(R.string.sync_heading))
    Stack {
        if (state.join != null) {
            // The camera also finds this device's own code again.
            val same = state.join.names == state.names
            Card { Text(stringResource(if (same) R.string.sync_join_same else R.string.sync_join_busy_other)) }
        }
        if (gone) {
            Card {
                Text(stringResource(R.string.sync_gone), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                MainButton(stringResource(R.string.sync_gone_enter), model::enter)
            }
        } else if (sub == null || sub.state == Subscription.State.ACTIVE) {
            Text(statusText(sync), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
            if (!sync.running) IconAction(R.drawable.action_refresh, stringResource(R.string.sync_now), model::now)
        }
    }
    if (!gone && sub != null) {
        Section(stringResource(R.string.sync_subscription)) { Paying(sub, sync.garden.billingRef, pay) }
        if (sync.devices.isNotEmpty()) Section(stringResource(R.string.sync_devices_heading)) { Devices(state, sync.devices, model) }
        if (sub.state != Subscription.State.NONE) Section(stringResource(R.string.sync_device_heading)) {
            Text(stringResource(R.string.sync_device_body))
            ScanCode(photo, model::scannedNew)
            if (state.asking == null) Problem(state.problem)
            LineButton(stringResource(if (state.shown) R.string.sync_hide else R.string.sync_show), model::show, Modifier.padding(top = 6.dp))
            if (state.shown) Stack(Modifier.padding(top = 8.dp)) {
                state.link?.let { QrCode(it, stringResource(R.string.sync_qr)) }
                KeepCode(state, model)
                Text(stringResource(R.string.sync_secret))
            }
        }
        if (sub.state == Subscription.State.ACTIVE) Section(stringResource(R.string.sync_replace_heading)) {
            Text(stringResource(R.string.sync_replace_body))
            if (state.asking == SyncQuestion.REPLACE) {
                Confirm(state, R.string.sync_replace_confirm, R.string.sync_replace, model)
            } else {
                LineButton(stringResource(R.string.sync_replace), { model.ask(SyncQuestion.REPLACE) }, Modifier.padding(top = 6.dp))
            }
        }
    }
    Section(stringResource(R.string.sync_stop_heading)) {
        when (state.asking) {
            SyncQuestion.STOP -> Confirm(state, R.string.sync_stop_confirm, R.string.sync_stop_yes, model)
            SyncQuestion.DELETE -> Confirm(state, R.string.sync_delete_confirm, R.string.sync_delete_yes, model)
            else -> Buttons {
                LineButton(stringResource(R.string.sync_stop), { model.ask(SyncQuestion.STOP) })
                if (!gone) LineButton(stringResource(R.string.sync_delete), { model.ask(SyncQuestion.DELETE) })
            }
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Rjp.colours.surface).padding(16.dp),
    Arrangement.spacedBy(12.dp), content = content,
)

@Composable
private fun Confirm(state: SyncScreenState, @StringRes text: Int, @StringRes yes: Int, model: SyncViewModel, @StringRes also: Int? = null) = Card {
    Text(stringResource(text))
    also?.let { Text(stringResource(it)) }
    Problem(state.problem)
    Buttons {
        MainButton(stringResource(if (state.busy) R.string.sync_looking else yes), model::confirm, enabled = !state.busy)
        if (!state.busy) LineButton(stringResource(R.string.sync_cancel), { model.ask(null) })
    }
}

/** What there is to say about the subscription. Each is managed where it was started. */
@Composable
private fun Paying(sub: Subscription, ref: String, pay: @Composable () -> Unit) = Stack {
    val until = dateText(sub.until)
    when {
        sub.state == Subscription.State.NONE -> pay()
        sub.state == Subscription.State.LAPSED -> {
            Text(stringResource(R.string.pay_lapsed, until, dateText(sub.keptUntil)))
            pay()
        }
        sub.provider == "gift" -> Text(stringResource(R.string.pay_gift, until))
        else -> {
            Text(if (sub.renews) stringResource(R.string.pay_running_plain) else stringResource(R.string.pay_ending, until))
            when (sub.provider) {
                "google" -> {
                    Text(stringResource(R.string.pay_google))
                    ManageSubscription()
                }
                "apple" -> Text(stringResource(R.string.pay_apple))
                "stripe" -> Text(stringResource(R.string.pay_stripe))
            }
        }
    }
    Text(stringResource(R.string.sync_support, ref), color = Rjp.colours.muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun statusText(sync: SyncState): String = when {
    sync.running -> stringResource(R.string.sync_running)
    sync.problem == SyncException.OFFLINE -> stringResource(R.string.sync_offline)
    sync.problem == SyncException.FULL -> stringResource(R.string.sync_full)
    sync.problem != null -> stringResource(R.string.sync_failed)
    sync.last != null -> stringResource(R.string.sync_updated, format(sync.last, "d MMMM HH:mm"))
    else -> stringResource(R.string.sync_never)
}

@Composable
private fun dateText(iso: String?): String =
    iso?.let { runCatching { Instant.parse(it) }.getOrNull() }?.let { format(it, "d MMMM yyyy") }.orEmpty()

@Composable
private fun format(moment: TemporalAccessor, pattern: String): String =
    DateTimeFormatter.ofPattern(pattern, LocalConfiguration.current.locales[0]).withZone(ZoneId.systemDefault()).format(moment)

@StringRes
fun noticeOf(attention: SyncAttention): Int = when (attention) {
    SyncAttention.REMOVED -> R.string.sync_notice_removed
    SyncAttention.GONE -> R.string.sync_notice_gone
    SyncAttention.LAPSED -> R.string.sync_notice_lapsed
    SyncAttention.FULL -> R.string.sync_notice_full
}

/** Above My plants, when sync needs the user. */
@Composable
fun SyncNotice(attention: SyncAttention, onOpen: () -> Unit) = Column(
    Modifier.padding(horizontal = Gutter).padding(bottom = 12.dp).fillMaxWidth().clip(MaterialTheme.shapes.large)
        .background(Rjp.colours.surface).padding(horizontal = 20.dp, vertical = 16.dp),
    Arrangement.spacedBy(10.dp),
) {
    Text(stringResource(noticeOf(attention)), color = Rjp.colours.text)
    LineButton(stringResource(R.string.sync_notice_link), onOpen)
}
