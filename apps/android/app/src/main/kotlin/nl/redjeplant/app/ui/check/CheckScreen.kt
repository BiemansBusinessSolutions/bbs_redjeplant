package nl.redjeplant.app.ui.check

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.common.BackButton
import nl.redjeplant.app.ui.common.FactRow
import nl.redjeplant.app.ui.common.Gutter
import nl.redjeplant.app.ui.common.LineButton
import nl.redjeplant.app.ui.common.MainButton
import nl.redjeplant.app.ui.common.Notice
import nl.redjeplant.app.ui.common.Page
import nl.redjeplant.app.ui.common.columnsFor
import nl.redjeplant.app.ui.common.hyphenated
import nl.redjeplant.app.ui.draw.Plant
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.check.Advised
import nl.redjeplant.core.check.CheckPlant
import nl.redjeplant.core.check.CheckTexts
import nl.redjeplant.core.check.Choice
import nl.redjeplant.core.check.PastCheck
import nl.redjeplant.core.check.ResultKind
import nl.redjeplant.core.check.Step
import nl.redjeplant.core.check.Taken
import nl.redjeplant.core.draw.DrawnSymptom
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.PlantLook
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The most questions anyone gets, the symptom included. */
private const val MAX_STEPS = 5

/** Opens the check from a plant's page. */
@Composable
fun CheckButton(onClick: () -> Unit) =
    LineButton(stringResource(R.string.check_open), onClick, Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 60.dp), R.drawable.ic_check)

@Composable
fun CheckScreen(model: CheckViewModel, onBack: () -> Unit, onAdded: (String) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val actions = object : CheckActions {
        override fun take(question: String, choice: Choice) = model.take(question, choice)
        override fun back() = model.back()
        override fun again() = model.again()
        override fun add() = model.add(onAdded)
    }
    Column(Modifier.fillMaxSize().background(Rjp.colours.background)) {
        when (val s = state) {
            CheckState.Loading -> Unit
            CheckState.NotFound -> Notice(R.string.check_previous, R.string.species_not_found, onBack)
            CheckState.Error -> Notice(R.string.check_previous, R.string.plantdb_error, onBack)
            is CheckState.Loaded -> CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) { CheckContent(s, actions, onBack) }
        }
    }
}

@Composable
fun CheckContent(state: CheckState.Loaded, actions: CheckActions, onBack: () -> Unit) {
    // Back goes to the previous question first.
    BackHandler(enabled = state.taken.isNotEmpty(), onBack = actions::back)
    val step = state.step
    val advised = state.advised
    val title = when (step) {
        null -> stringResource(R.string.check_what)
        is Step.Question -> state.text("question.${step.id}")
        is Step.Result -> state.text(if (advised?.result == ResultKind.one.name) "cause.${advised.causes.first()}.likely" else "result.${advised?.result ?: step.kind}.title")
    }.orEmpty()
    // Every step starts at the top.
    key(state.taken.size) {
        Column(
            // TalkBack reads out the title of every next step.
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).semantics { paneTitle = title },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.statusBarsPadding().widthIn(max = Page).fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 40.dp)) {
                if (step == null) BackButton(state.name, onBack) else BackButton(stringResource(R.string.check_previous), actions::back)
                if (step !is Step.Result) Progress(state.answered.size + 1)
                if (step != null) ThisPlant(state)
                Text(title, Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                when (step) {
                    null -> Symptoms(state, actions)
                    is Step.Question -> Answers(state, step, actions)
                    is Step.Result -> Advice(state, step, advised, actions, onBack)
                }
            }
        }
    }
}

@Composable
private fun Progress(step: Int) {
    val spoken = stringResource(R.string.check_progress, step.toString(), MAX_STEPS.toString())
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).clearAndSetSemantics { contentDescription = spoken }, Arrangement.spacedBy(6.dp)) {
        repeat(MAX_STEPS) {
            Box(Modifier.weight(1f).height(6.dp).background(if (it < step) Rjp.colours.text else Rjp.colours.floor, RoundedCornerShape(3.dp)))
        }
    }
}

/** The plant with the symptom that is asked about. */
@Composable
private fun ColumnScope.ThisPlant(state: CheckState.Loaded) {
    Drawing(state, DrawnSymptom.of(state.symptom), Modifier.align(Alignment.CenterHorizontally).padding(top = 14.dp).width(132.dp))
    Text(state.name, Modifier.fillMaxWidth().padding(top = 6.dp), color = Rjp.colours.muted, textAlign = TextAlign.Center)
}

@Composable
private fun Drawing(state: CheckState.Loaded, symptom: DrawnSymptom?, modifier: Modifier) = Plant(
    state.species.scientificName, modifier,
    seed = state.plant?.id ?: state.species.scientificName, look = state.plant?.look ?: PlantLook(), symptom = symptom,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Symptoms(state: CheckState.Loaded, actions: CheckActions) {
    val (drawn, others) = state.symptoms.partition { DrawnSymptom.of(it.id) != null }
    BoxWithConstraints(Modifier.padding(top = 18.dp)) {
        val columns = columnsFor(maxWidth).coerceAtMost(3)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in drawn.chunked(columns)) {
                // Tiles next to each other are as high as the highest.
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) {
                    for (choice in row) SymptomTile(state, choice, Modifier.weight(1f).fillMaxHeight()) { actions.take(Taken.SYMPTOM, choice) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
        for (choice in others) LineButton(state.answer(Taken.SYMPTOM, choice.id), { actions.take(Taken.SYMPTOM, choice) })
    }
}

@Composable
private fun SymptomTile(state: CheckState.Loaded, choice: Choice, modifier: Modifier, onClick: () -> Unit) = Surface(
    onClick, modifier.semantics { role = Role.Button },
    shape = MaterialTheme.shapes.medium, color = Rjp.colours.surface, contentColor = Rjp.colours.text,
) {
    Column(Modifier.padding(horizontal = 10.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Drawing(state, DrawnSymptom.of(choice.id), Modifier.size(108.dp, 144.dp))
        Text(state.answer(Taken.SYMPTOM, choice.id), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall.hyphenated())
    }
}

@Composable
private fun Answers(state: CheckState.Loaded, question: Step.Question, actions: CheckActions) {
    state.text("question.${question.id}.hint")?.let { Text(it, Modifier.padding(top = 10.dp)) }
    Column(Modifier.padding(top = 20.dp), Arrangement.spacedBy(10.dp)) {
        for (choice in question.answers) {
            val unknown = choice.id == "unknown"
            Surface(
                { actions.take(question.id, choice) }, Modifier.fillMaxWidth().semantics { role = Role.Button },
                shape = MaterialTheme.shapes.medium, color = if (unknown) Color.Transparent else Rjp.colours.surface,
                contentColor = Rjp.colours.text, border = if (unknown) BorderStroke(2.dp, Rjp.colours.muted) else null,
            ) {
                Box(Modifier.heightIn(min = 58.dp).padding(horizontal = 18.dp, vertical = 12.dp), Alignment.CenterStart) {
                    Text(
                        state.answer(question.id, choice.id),
                        style = MaterialTheme.typography.titleMedium.let { if (unknown) it.copy(fontWeight = FontWeight.Normal) else it },
                    )
                }
            }
        }
    }
}

@Composable
private fun Advice(state: CheckState.Loaded, result: Step.Result, advised: Advised?, actions: CheckActions, onBack: () -> Unit) {
    val causes = advised?.causes.orEmpty()
    val soilFirst = advised?.result == ResultKind.feel_soil_first.name
    if (advised?.result == ResultKind.one.name) {
        Cause(stringResource(R.string.check_do), state.text("cause.${causes.first()}.steps"))
    } else {
        Text(state.text("result.${advised?.result ?: result.kind}.text").orEmpty(), Modifier.padding(top = 10.dp))
        if (soilFirst && causes.isNotEmpty()) {
            Text(stringResource(R.string.check_also), Modifier.padding(top = 10.dp), fontWeight = FontWeight.Bold)
        }
        for (cause in causes) Cause(state.text("cause.$cause.name").orEmpty(), state.text("cause.$cause.steps"))
    }
    when {
        state.keepFailed -> Text(stringResource(R.string.plants_action_failed), Modifier.padding(top = 24.dp))
        state.plant != null && causes.isNotEmpty() && !soilFirst -> Text(stringResource(R.string.check_kept), Modifier.padding(top = 24.dp))
    }
    result.next?.let { next ->
        MainButton(state.text("result.normal.more").orEmpty(), { actions.take(Taken.MORE, Choice("other", next)) }, Modifier.fillMaxWidth().padding(top = 28.dp))
    }
    if (state.plant != null) {
        val back = stringResource(R.string.check_done)
        if (result.next == null) MainButton(back, onBack, Modifier.fillMaxWidth().padding(top = 28.dp)) else
            LineButton(back, onBack, Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 60.dp))
    } else {
        Surface(Modifier.fillMaxWidth().padding(top = 28.dp), MaterialTheme.shapes.large, Rjp.colours.surface, Rjp.colours.text) {
            Column(Modifier.padding(20.dp)) {
                Text(stringResource(R.string.check_own), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text(stringResource(if (advised != null) R.string.check_own_check else R.string.check_own_text), Modifier.padding(top = 6.dp, bottom = 14.dp))
                MainButton(stringResource(R.string.plants_add), actions::add, Modifier.fillMaxWidth())
                if (state.addFailed) Text(stringResource(R.string.plants_action_failed), Modifier.padding(top = 10.dp))
            }
        }
    }
    Earlier(state)
    val known = state.taken.filter { it.known }
    if (known.isNotEmpty()) {
        Text(stringResource(R.string.check_known), Modifier.padding(top = 28.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        for (given in known) FactRow(state.text("question.${given.question}").orEmpty(), state.answer(given.question, given.answer))
    }
    Given(state, actions)
}

private val DAY = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)

@Composable
private fun Earlier(state: CheckState.Loaded) {
    if (state.earlier.isEmpty()) return
    Text(stringResource(R.string.check_earlier), Modifier.padding(top = 28.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    for (past in state.earlier) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) {}) {
            Text(DAY.format(LocalTime.asWritten(past.occurredAt)), color = Rjp.colours.muted)
            Text(state.answer(Taken.SYMPTOM, past.symptom), style = MaterialTheme.typography.titleSmall)
            Text(foundText(past, state.texts, state.check))
        }
        HorizontalDivider()
    }
}

/** What an earlier check found, and how it went after it. */
@Composable
internal fun foundText(past: PastCheck, texts: CheckTexts, plant: CheckPlant?): String =
    texts.found(past, plant) + past.outcome?.let { ", " + stringResource(Labels.of("check.outcome", it.name)) }.orEmpty()

/** What to do, one numbered step per line. */
@Composable
private fun Cause(title: String, steps: String?) {
    Text(title, Modifier.padding(top = 24.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    steps.orEmpty().lines().forEachIndexed { i, line ->
        Row(Modifier.padding(top = 8.dp).semantics(mergeDescendants = true) {}) {
            Text("${i + 1}.", Modifier.widthIn(min = 26.dp).padding(end = 6.dp), fontWeight = FontWeight.ExtraBold)
            Text(line)
        }
    }
}

/** The answers that led to this advice, and the way to start again. */
@Composable
private fun Given(state: CheckState.Loaded, actions: CheckActions) {
    var open by rememberSaveable { mutableStateOf(false) }
    Link(stringResource(R.string.check_answers), Modifier.padding(top = 20.dp)) { open = !open }
    if (open) {
        for (given in state.answered) {
            FactRow(
                if (given.question == Taken.SYMPTOM) stringResource(R.string.check_what) else state.text("question.${given.question}").orEmpty(),
                state.answer(given.question, given.answer),
            )
        }
    }
    Link(stringResource(R.string.check_again), onClick = actions::again)
}

@Composable
private fun Link(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Text(
    text, modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(vertical = 12.dp),
    textDecoration = TextDecoration.Underline,
)
