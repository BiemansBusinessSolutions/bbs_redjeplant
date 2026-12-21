package nl.redjeplant.app.ui.species

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.core.plantdb.CareProfile
import nl.redjeplant.core.plantdb.Species

@Composable
fun SpeciesScreen(model: SpeciesViewModel, onAdded: (String) -> Unit, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    when (val s = state) {
        SpeciesState.Loading -> CircularProgressIndicator(modifier.padding(24.dp))
        SpeciesState.NotFound -> Text(stringResource(R.string.species_not_found), modifier.padding(16.dp))
        SpeciesState.Error -> Text(stringResource(R.string.plantdb_error), modifier.padding(16.dp))
        is SpeciesState.Loaded -> SpeciesDetail(s.species, { model.addToMyPlants(onAdded) }, modifier)
    }
}

@Composable
private fun SpeciesDetail(species: Species, onAdd: () -> Unit, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(species.primaryName, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Text(species.scientificName, style = MaterialTheme.typography.titleMedium, fontStyle = FontStyle.Italic)
        species.family?.let { Text(stringResource(R.string.species_family, it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Button(onClick = onAdd) { Text(stringResource(R.string.plants_add)) }

        species.care?.let { care ->
            Section(stringResource(R.string.species_care)) { CareRows(care) }
            Section(stringResource(R.string.species_safety)) {
                Row(stringResource(R.string.species_pets), stringResource(Labels.of("toxicity", care.toxicityPets)))
                Row(stringResource(R.string.species_children), stringResource(Labels.of("toxicity", care.toxicityChildren)))
            }
            Section(stringResource(R.string.species_about)) {
                Text(stringResource(Labels.of("category", care.category)))
                Text(stringResource(Labels.of("hardiness", care.hardiness)))
                Text(stringResource(Labels.of("difficulty", care.difficulty)))
                Text(stringResource(Labels.of("confidence", care.confidence)), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        val otherNames = species.names.values.flatten().distinct().filter { it != species.primaryName && it != species.scientificName }
        if (otherNames.isNotEmpty()) {
            Section(stringResource(R.string.species_names)) { Text(otherNames.joinToString(", ")) }
        }

        Text(stringResource(R.string.species_disclosure), style = MaterialTheme.typography.bodySmall)

        if (species.sources.isNotEmpty()) {
            Section(stringResource(R.string.species_sources)) {
                for (src in species.sources.distinctBy { it.source to it.url }) {
                    Text("${src.source} (${src.licence})", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun CareRows(care: CareProfile) {
    Row(
        stringResource(R.string.species_water),
        stringResource(Labels.of("water_need", care.waterNeed)) + "\n" + stringResource(Labels.of("soil_moisture", care.soilMoisture)),
    )
    Row(stringResource(R.string.species_light), stringResource(Labels.of("light", care.light)))
    if (care.tempMinC != null && care.tempMaxC != null) {
        Row(stringResource(R.string.species_temperature), stringResource(R.string.species_temp_range, care.tempMinC.toString(), care.tempMaxC.toString()))
    }
    Row(stringResource(R.string.species_humidity), stringResource(Labels.of("humidity", care.humidity)))
    Row(stringResource(R.string.species_repot), stringResource(R.string.species_repot_every, care.repotIntervalMonths.toString()))
    Row(
        stringResource(R.string.species_feed),
        care.fertilizeWeeks?.let { stringResource(R.string.species_feed_every, it.toString()) } ?: stringResource(R.string.species_feed_none),
    )
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
private fun Row(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}
