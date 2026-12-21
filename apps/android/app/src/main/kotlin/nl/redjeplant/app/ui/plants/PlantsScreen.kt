package nl.redjeplant.app.ui.plants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.redjeplant.app.R

/** My plants. Slice 1 shows the empty state; adding and tracking plants is slice 2 (docs/PLAN.md, Phase 3B). */
@Composable
fun PlantsScreen(onFindPlant: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.plants_empty_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.plants_empty_body))
        Text(stringResource(R.string.plants_coming_soon), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onFindPlant) { Text(stringResource(R.string.plants_empty_action)) }
    }
}
