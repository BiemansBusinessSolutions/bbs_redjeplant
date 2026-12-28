package nl.redjeplant.app.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.theme.Rjp

/** Space between the text and the edge of the screen. */
val Gutter = 20.dp

/** The widest a column of text gets, on tablets. */
val Page = 640.dp

/** The one thing to do on a screen. */
@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, @DrawableRes icon: Int? = null) {
    Button(
        onClick, modifier.heightIn(min = 60.dp), enabled = enabled, shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, Modifier.padding(end = 10.dp).size(24.dp))
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** [Quiet] has no border, [Main] is what most people come for, [Due] is what the plant needs today. */
enum class IconLook { Line, Quiet, Main, Due }

/**
 * A button that is an icon. TalkBack reads its [label], which also shows while a finger is held on it; [word] writes it
 * next to the icon. [wide] fills the width that [modifier] gives. When a button may be without words is in shared/icons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconAction(
    @DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    look: IconLook = IconLook.Line, word: Boolean = false, wide: Boolean = false, height: Dp = 52.dp, iconSize: Dp = 26.dp,
) {
    val (ground, ink) = when (look) {
        IconLook.Line, IconLook.Quiet -> Color.Transparent to Rjp.colours.text
        IconLook.Main -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary
        IconLook.Due -> Rjp.colours.accent to Rjp.colours.onAccent
    }
    // The tooltip does not pass on a weight in a row, so the box carries the modifier.
    Box(modifier) {
        TooltipBox(
            TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above), { PlainTooltip { Text(label) } }, rememberTooltipState(),
        ) {
            Surface(
                onClick, (if (wide) Modifier.fillMaxWidth() else Modifier).semantics { role = Role.Button; contentDescription = label },
                shape = MaterialTheme.shapes.medium, color = ground, contentColor = ink,
                border = if (look == IconLook.Line) BorderStroke(2.dp, Rjp.colours.text) else null,
            ) {
                Row(
                    Modifier.heightIn(min = height).widthIn(min = 52.dp).padding(start = if (word) 12.dp else 0.dp, end = if (word) 16.dp else 0.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(icon), contentDescription = null, Modifier.size(iconSize))
                    if (word) {
                        // The button has the name already.
                        Text(label, Modifier.padding(start = 8.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** A heading that opens and closes what is below it. */
@Composable
fun Disclosure(text: String, open: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    Row(
        modifier.clickable(role = Role.Button, onClick = onToggle).heightIn(min = 48.dp).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.action_more), contentDescription = null, Modifier.size(20.dp).rotate(if (open) 45f else 0f))
        Text(text)
    }
}

/** One of a few choices: filled when it is on. */
@Composable
fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Surface(
        Modifier.selectable(on, role = Role.RadioButton, onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (on) Rjp.colours.text else Color.Transparent,
        contentColor = if (on) Rjp.colours.background else Rjp.colours.text,
        border = BorderStroke(2.dp, Rjp.colours.text),
    ) { Text(label, Modifier.padding(horizontal = 14.dp, vertical = 14.dp), style = MaterialTheme.typography.labelLarge) }
}

/** Any other action. */
@Composable
fun LineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) {
    OutlinedButton(
        onClick, modifier.heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium, border = BorderStroke(2.dp, Rjp.colours.text),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Rjp.colours.text),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, Modifier.padding(end = 10.dp).size(24.dp))
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
    }
}

/** The top of a screen: a ground of colour up to and behind the status bar, with a darker floor for pots to stand on. */
@Composable
fun Stage(ground: Color, floor: Color, floorHeight: Dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier.fillMaxWidth().background(ground).drawBehind {
            val h = floorHeight.toPx()
            drawRect(floor, Offset(0f, size.height - h), Size(size.width, h))
        }.statusBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        CompositionLocalProvider(LocalContentColor provides Rjp.colours.text) {
            Column(Modifier.widthIn(max = Page).fillMaxWidth().padding(horizontal = Gutter), content = content)
        }
    }
}

/** [text] says where it goes. */
@Composable
fun BackButton(text: String, onClick: () -> Unit) {
    // The arrow itself is in line with the text below it.
    IconAction(R.drawable.action_back, text, onClick, Modifier.offset(x = (-13).dp), IconLook.Quiet)
}

/** A part of a page under its own heading. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(top = 36.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).padding(bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            action()
        }
        content()
    }
}

/** A fact with its name in front of it. */
@Composable
fun FactRow(label: String, value: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(label, Modifier.weight(0.42f), color = Rjp.colours.muted, style = LocalTextStyle.current.hyphenated())
            Text(value, Modifier.weight(0.58f))
        }
        HorizontalDivider()
    }
}

/** How many plants stand next to each other on a screen of this width. */
fun columnsFor(width: Dp): Int = (width / 170.dp).toInt().coerceIn(2, 6)

/**
 * One row of plants, all as high as the highest, so that the shelf runs on. [empty] fills the places after the last;
 * it gets their number.
 */
@Composable
fun <T> ShelfRow(items: List<T>, columns: Int, empty: @Composable RowScope.(Int) -> Unit = {}, cell: @Composable (T, Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max)) {
        for (item in items) cell(item, Modifier.weight(1f).fillMaxHeight())
        if (items.size < columns) Row(Modifier.weight((columns - items.size).toFloat()).fillMaxHeight()) { empty(columns - items.size) }
    }
}

/** For plant names in a narrow place: a long word gets a hyphen where it breaks. */
fun TextStyle.hyphenated(): TextStyle = copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Heading)

/** A long name must not push the plant itself off the screen. */
@Composable
fun nameStyle(name: String): TextStyle = with(MaterialTheme.typography) {
    when {
        name.length <= 12 -> displayLarge
        name.length <= 20 -> displayMedium
        else -> displaySmall
    }
}

/** Why there is nothing to show, with the way back. */
@Composable
fun Notice(@StringRes back: Int, @StringRes text: Int, onBack: () -> Unit) {
    Column(Modifier.statusBarsPadding().padding(horizontal = Gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BackButton(stringResource(back), onBack)
        Text(stringResource(text), color = Rjp.colours.text)
    }
}

@Composable
fun fieldColours() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Rjp.colours.surface, unfocusedContainerColor = Rjp.colours.surface, errorContainerColor = Rjp.colours.surface,
    focusedBorderColor = Rjp.colours.text, unfocusedBorderColor = Rjp.colours.muted,
)

/**
 * What a screen reader says for a drawing with its texts below it. Without this, such an item has no name while its texts
 * are still below the edge of the screen.
 */
fun Modifier.spokenAs(vararg texts: String?): Modifier = semantics { contentDescription = texts.filterNotNull().joinToString() }
