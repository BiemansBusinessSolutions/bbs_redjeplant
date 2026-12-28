package nl.redjeplant.app.ui.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.draw.Plant
import nl.redjeplant.app.ui.theme.Rjp

private const val COLUMNS = 3

/**
 * The names of a plant code, each with a plant, on shelves. [places] without a name are empty. A name stays on one line: they
 * are copied by hand. [pair]: the two plants with which somebody compares two screens, without numbers.
 */
@Composable
fun CodeShelf(
    names: List<String>, modifier: Modifier = Modifier, places: Int = names.size, onRemove: ((Int) -> Unit)? = null,
    label: String = stringResource(R.string.sync_code_label), pair: Boolean = false,
) {
    val columns = if (pair) 2 else COLUMNS
    val floor = Rjp.colours.stageFloor
    SelectionContainer(modifier) {
        Column(Modifier.clip(MaterialTheme.shapes.large).background(Rjp.colours.shelf).semantics { contentDescription = label }) {
            for (row in (0 until places).chunked(columns)) {
                Row(
                    Modifier.fillMaxWidth().aspectRatio(columns * 1.02f).background(Rjp.colours.stage)
                        .drawBehind { drawRect(floor, Offset(0f, size.height * 0.86f)) },
                    verticalAlignment = Alignment.Bottom,
                ) {
                    for (i in row) Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                        names.getOrNull(i)?.let { name -> key(name) { Plant(name, Modifier.fillMaxWidth(0.72f), seed = "$name$i", grow = true) } }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    for (i in row) Name(if (pair) null else i, names.getOrNull(i), Modifier.weight(1f), onRemove)
                }
            }
        }
    }
}

@Composable
private fun Name(index: Int?, name: String?, modifier: Modifier, onRemove: ((Int) -> Unit)?) {
    val remove = name?.let { stringResource(R.string.sync_join_remove, it) }
    Column(
        modifier.heightIn(min = 56.dp)
            .then(if (index != null && onRemove != null && remove != null) Modifier.clickable(onClickLabel = remove) { onRemove(index) } else Modifier)
            .padding(horizontal = 2.dp, vertical = 7.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        if (index != null) DisableSelection {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}", color = Rjp.colours.onShelf.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall)
                if (name != null && onRemove != null) Icon(Icons.Filled.Close, contentDescription = null, Modifier.padding(start = 4.dp).size(14.dp), Rjp.colours.onShelf)
            }
        }
        if (name != null) {
            val style = MaterialTheme.typography.bodyMedium
            // Smaller only where it would not fit, as with large letters.
            Text(name, color = Rjp.colours.onShelf, maxLines = 1, softWrap = false, style = style, autoSize = TextAutoSize.StepBased(10.sp, style.fontSize))
        }
    }
}
