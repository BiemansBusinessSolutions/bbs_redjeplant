package nl.redjeplant.app.ui.plants

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import nl.redjeplant.app.R
import nl.redjeplant.app.sync.SyncState
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.IconAction
import nl.redjeplant.app.ui.common.IconLook
import nl.redjeplant.app.ui.common.ShelfRow
import nl.redjeplant.app.ui.common.columnsFor
import nl.redjeplant.app.ui.common.hyphenated
import nl.redjeplant.app.ui.common.spokenAs
import nl.redjeplant.app.ui.draw.Done
import nl.redjeplant.app.ui.draw.MyPlant
import nl.redjeplant.app.ui.sync.SyncNotice
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.care.Thirst
import nl.redjeplant.core.userdb.LocalTime

/**
 * Your plants on a dark shelf, thirstiest first. [start] is what someone without plants sees.
 * [again] is a press on the tab that is already open: back to the top.
 */
@Composable
fun PlantsScreen(model: PlantsViewModel, again: Flow<Unit>, onFindPlant: () -> Unit, onOpen: (String) -> Unit, onAsk: (String) -> Unit,
    sync: StateFlow<SyncState>, onSync: () -> Unit, start: @Composable () -> Unit,
) {
    val syncState by sync.collectAsStateWithLifecycle()
    val state by model.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val list = rememberLazyListState()
    /** What each drawing shows, by the plant's id: it gets water, food, a new pot. */
    val done = remember { mutableStateMapOf<String, Done>() }

    LaunchedEffect(again) { again.collectLatest { list.animateScrollToItem(0) } }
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
                    val event = Labels.inSentence(res.getString(Labels.of("care_event", message.type)))
                    val result = snackbar.showSnackbar(
                        res.getString(R.string.plants_logged_for, name, event),
                        actionLabel = res.getString(R.string.plants_undo),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        done -= message.plantId
                        model.undo(message)
                    }
                }
                is PlantsMessage.Failed -> {
                    message.plantId?.let(done::remove)
                    snackbar.showSnackbar(res.getString(R.string.plants_action_failed))
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Rjp.colours.background)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val s = state) {
                PlantsState.Loading -> CircularProgressIndicator(Modifier.statusBarsPadding().padding(24.dp))
                PlantsState.Error -> Text(stringResource(R.string.userdb_error), Modifier.statusBarsPadding().padding(Gutter), color = Rjp.colours.text)
                is PlantsState.Loaded ->
                    if (s.plants.isEmpty()) start() else PlantsContent(s, onFindPlant, onOpen, onAsk, onLog = { id, name, type ->
                        Done.of(type)?.let { done[id] = it } ?: done.remove(id)
                        model.log(id, name, type)
                    }, list, done) {
                        syncState.attention?.let { SyncNotice(it, onSync) }
                    }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.CenterHorizontally))
    }
}

/** [onLog] gets the plant's id, its name and the care event. */
@Composable
fun PlantsContent(
    state: PlantsState.Loaded,
    onFindPlant: () -> Unit,
    onOpen: (String) -> Unit,
    onAsk: (String) -> Unit,
    onLog: (String, String?, String) -> Unit,
    list: LazyListState = rememberLazyListState(),
    done: Map<String, Done> = emptyMap(),
    notice: @Composable () -> Unit = {},
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = columnsFor(maxWidth)
        LazyColumn(Modifier.fillMaxSize(), list) {
            item(key = "title") {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Gutter).padding(top = 20.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.plants_title), Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.displaySmall, color = Rjp.colours.text,
                    )
                    IconAction(R.drawable.action_add, stringResource(R.string.plants_add_another), onFindPlant)
                }
            }
            item(key = "notice") { notice() }
            if (state.due.isNotEmpty() || state.toAsk.isNotEmpty()) item(key = "today") { Today(state, onOpen, onAsk, onLog) }
            items(state.plants.chunked(columns), key = { it.first().plant.id }) { row ->
                ShelfRow(row, columns, empty = { EmptyShelf(it) }) { card, modifier ->
                    key(card.plant.id) {
                        OnShelf(card, state.today, done[card.plant.id], modifier, { onOpen(card.plant.id) }) { onLog(card.plant.id, card.name, "watered") }
                    }
                }
            }
        }
    }
}

/** What is due besides water: the plants show that themselves. */
@Composable
private fun Today(state: PlantsState.Loaded, onOpen: (String) -> Unit, onAsk: (String) -> Unit, onLog: (String, String?, String) -> Unit) {
    Column(
        Modifier.padding(horizontal = Gutter).padding(bottom = 12.dp).fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(Rjp.colours.surface).padding(start = 20.dp, end = 14.dp, top = 18.dp, bottom = 8.dp),
    ) {
        Text(
            stringResource(R.string.reminders_today), Modifier.padding(bottom = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall, color = Rjp.colours.text,
        )
        for (item in state.due) {
            val reminder = item.reminder
            val task = stringResource(Labels.of("reminders.task", reminder.kind.name))
            val name = item.name ?: stringResource(R.string.plants_unknown_species)
            val doneFor = stringResource(R.string.reminders_done_for, task, name)
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { onOpen(reminder.plantId) }.padding(vertical = 4.dp)) {
                    Text(task, style = MaterialTheme.typography.titleMedium, color = Rjp.colours.text)
                    Text(
                        if (reminder.nextDueAt < state.today) "$name, ${stringResource(R.string.reminders_overdue)}" else name,
                        color = Rjp.colours.text, style = LocalTextStyle.current.hyphenated(),
                    )
                }
                IconAction(R.drawable.action_check, doneFor, { onLog(reminder.plantId, item.name, reminder.kind.eventType) }, look = IconLook.Main)
            }
        }
        for (card in state.toAsk) {
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().clickable { onAsk(card.plant.id) }.heightIn(min = 48.dp).padding(vertical = 12.dp)) {
                Text(stringResource(R.string.check_follow_up), style = MaterialTheme.typography.titleMedium, color = Rjp.colours.text)
                Text(card.name ?: stringResource(R.string.plants_unknown_species), color = Rjp.colours.text, style = LocalTextStyle.current.hyphenated())
            }
        }
    }
}

// The space above a drawing, and its share of the width of its place.
private val ABOVE = 18.dp
private const val WIDTH = 0.86f

@Composable
private fun OnShelf(card: PlantCard, today: LocalDate, done: Done?, modifier: Modifier, onOpen: () -> Unit, onWatered: () -> Unit) {
    val name = card.name ?: stringResource(R.string.plants_unknown_species)
    val thirst = thirstText(card.thirst) ?: wateredText(card.plant.lastWateredAt, today)
    // A thirsty plant already says so in its thirst.
    val attention = if (card.attention && card.thirst.droop == 0.0) stringResource(R.string.advice_needs_attention) else null
    // The watering can comes in front of the neighbours.
    Column(modifier.zIndex(if (done != null) 1f else 0f).clickable(onClick = onOpen).spokenAs(name, thirst, attention), horizontalAlignment = Alignment.CenterHorizontally) {
        // The pot stands in front of the edge of the shelf.
        MyPlant(
            card.plant.id, card.scientificName.orEmpty(), card.plant.look, card.plant.photoId,
            Modifier.padding(top = ABOVE).fillMaxWidth(WIDTH).offset(y = 14.dp).zIndex(1f), droop = card.thirst.droop.toFloat(), done = done,
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).background(Rjp.colours.shelf).padding(start = 8.dp, end = 8.dp, top = 26.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                name, style = MaterialTheme.typography.titleLarge, color = Rjp.colours.onShelf, textAlign = TextAlign.Center,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Text(
                thirst, Modifier.padding(top = 4.dp),
                color = Rjp.colours.onShelf, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            )
            if (attention != null) {
                Text(attention, color = Rjp.colours.accent, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.weight(1f).heightIn(min = 12.dp))
            WaterButton(card, name, today, onWatered)
        }
    }
}

@Composable
private fun WaterButton(card: PlantCard, name: String, today: LocalDate, onWatered: () -> Unit) {
    // A second watering on the same day can be logged on the plant's own page.
    val done = card.plant.lastWateredAt?.let { LocalTime.dateOf(it) >= today } ?: false
    val due = card.thirst.droop > 0
    val label = if (done) stringResource(R.string.plants_watered_today_short) else stringResource(R.string.plants_water_now_for, name)
    Button(
        onWatered,
        Modifier.padding(top = 12.dp).heightIn(min = 50.dp).widthIn(min = 76.dp).semantics { contentDescription = label },
        enabled = !done,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (due) Rjp.colours.accent else Color.Transparent,
            contentColor = if (due) Rjp.colours.onAccent else Rjp.colours.onShelf,
            disabledContainerColor = Color.Transparent, disabledContentColor = Rjp.colours.onShelf,
        ),
        border = if (due || done) null else BorderStroke(2.dp, Rjp.colours.onShelf.copy(alpha = 0.55f)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Icon(painterResource(if (done) R.drawable.action_check else R.drawable.action_water), contentDescription = null, Modifier.size(if (done) 26.dp else 32.dp))
    }
}

/** The shelf runs on past the last plant, at the same height. */
@Composable
private fun EmptyShelf(places: Int) {
    Row {
        repeat(places) {
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.padding(top = ABOVE).fillMaxWidth(WIDTH).aspectRatio(3f / 4f))
                Spacer(Modifier.fillMaxWidth().weight(1f).background(Rjp.colours.shelf))
            }
        }
    }
}

/** "Water in 3 days", "Water today" or "Is thirsty"; null when there is no rhythm to go by. */
@Composable
fun thirstText(thirst: Thirst): String? {
    val days = thirst.days ?: return null
    return when {
        days > 1 -> stringResource(if (thirst.wet) R.string.thirst_feel_in_days else R.string.thirst_in_days, days.toString())
        days == 1 -> stringResource(if (thirst.wet) R.string.thirst_feel_tomorrow else R.string.thirst_tomorrow)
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
