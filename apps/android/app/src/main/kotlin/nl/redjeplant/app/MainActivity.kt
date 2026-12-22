package nl.redjeplant.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import nl.redjeplant.app.reminders.ReminderWorker
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.plant.PlantScreen
import nl.redjeplant.app.ui.plant.PlantViewModel
import nl.redjeplant.app.ui.plants.PlantsScreen
import nl.redjeplant.app.ui.plants.PlantsViewModel
import nl.redjeplant.app.ui.search.SearchScreen
import nl.redjeplant.app.ui.search.SearchViewModel
import nl.redjeplant.app.ui.species.SpeciesScreen
import nl.redjeplant.app.ui.species.SpeciesViewModel
import nl.redjeplant.app.ui.theme.RedJePlantTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as RedJePlantApp
        setContent { RedJePlantTheme { AppNav(app) } }
    }
}

private object Routes {
    const val PLANTS = "plants"
    const val SEARCH = "search"
    const val SPECIES = "species/{id}"
    const val PLANT = "plant/{id}"
    fun species(id: String) = "species/$id"
    fun plant(id: String) = "plant/$id"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppNav(app: RedJePlantApp) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val lang = Labels.lang()
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (route) {
                            Routes.SEARCH -> stringResource(R.string.search_title)
                            Routes.SPECIES, Routes.PLANT -> ""
                            else -> stringResource(R.string.plants_title)
                        },
                    )
                },
                navigationIcon = {
                    if (route == Routes.SPECIES || route == Routes.PLANT) {
                        IconButton(onClick = { nav.popBackStack() }) {
                            val back = if (route == Routes.PLANT) R.string.plants_back else R.string.species_back
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(back))
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = route == Routes.PLANTS || route == Routes.PLANT,
                    onClick = { nav.goTo(Routes.PLANTS) },
                    icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_plants)) },
                )
                NavigationBarItem(
                    selected = route == Routes.SEARCH || route == Routes.SPECIES,
                    onClick = { nav.goTo(Routes.SEARCH) },
                    icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_search)) },
                )
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Routes.PLANTS, modifier = Modifier.padding(padding)) {
            composable(Routes.PLANTS) {
                val model: PlantsViewModel = viewModel(factory = viewModelFactory { initializer { PlantsViewModel(app.userDb, app.plantDb, app.careRules, lang) } })
                PlantsScreen(model, onFindPlant = { nav.goTo(Routes.SEARCH) }, onOpen = { nav.navigate(Routes.plant(it)) })
            }
            composable(Routes.SEARCH) {
                val model: SearchViewModel = viewModel(factory = viewModelFactory { initializer { SearchViewModel(app.plantDb, lang) } })
                SearchScreen(model, onOpen = { nav.navigate(Routes.species(it)) })
            }
            composable(Routes.SPECIES) { backStack ->
                val id = backStack.arguments?.getString("id").orEmpty()
                val model: SpeciesViewModel = viewModel(factory = viewModelFactory { initializer { SpeciesViewModel(app.plantDb, app.userDb, id, lang) } })
                SpeciesScreen(model, onAdded = { plantId ->
                    // Show the new plant under the My plants tab, with that tab's list below it.
                    nav.goTo(Routes.PLANTS)
                    nav.navigate(Routes.plant(plantId))
                })
            }
            composable(Routes.PLANT) { backStack ->
                val id = backStack.arguments?.getString("id").orEmpty()
                val model: PlantViewModel = viewModel(factory = viewModelFactory {
                    initializer {
                        PlantViewModel(app.userDb, app.plantDb, app.careRules, id, lang, onReminderSet = { ReminderWorker.start(app) })
                    }
                })
                PlantScreen(model, onOpenSpecies = { nav.navigate(Routes.species(it)) }, onRemoved = { nav.popBackStack() })
            }
        }
    }
}

/** Switches tabs, keeping each tab's state (such as the search query). */
private fun NavHostController.goTo(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
