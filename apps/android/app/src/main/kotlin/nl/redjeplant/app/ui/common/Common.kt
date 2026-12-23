package nl.redjeplant.app.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.redjeplant.app.ui.theme.Rjp

/** Space between the text and the edge of the screen. */
val Gutter = 20.dp

/** The widest a column of text gets, on tablets. */
val Page = 640.dp

/** The one thing to do on a screen. */
@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick, modifier.heightIn(min = 60.dp), enabled = enabled, shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) { Text(text, style = MaterialTheme.typography.titleMedium) }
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

@Composable
fun BackButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick, Modifier.heightIn(min = 48.dp), shape = MaterialTheme.shapes.small, contentPadding = PaddingValues(end = 12.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = Rjp.colours.text),
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, Modifier.padding(end = 8.dp).size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A part of a page under its own heading. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(top = 36.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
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
