package nl.redjeplant.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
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
import nl.redjeplant.app.ui.draw.LocalPlantDrawings
import nl.redjeplant.app.ui.plant.PlantScreen
import nl.redjeplant.app.ui.plant.PlantViewModel
import nl.redjeplant.app.ui.plants.PlantsScreen
import nl.redjeplant.app.ui.plants.PlantsViewModel
import nl.redjeplant.app.ui.search.SearchScreen
import nl.redjeplant.app.ui.search.SearchViewModel
import nl.redjeplant.app.ui.settings.SettingsScreen
import nl.redjeplant.app.ui.settings.SettingsViewModel
import nl.redjeplant.app.ui.species.SpeciesScreen
import nl.redjeplant.app.ui.species.SpeciesViewModel
import nl.redjeplant.app.ui.theme.RedJePlantTheme
import nl.redjeplant.app.ui.theme.Rjp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as RedJePlantApp
        setContent {
            RedJePlantTheme {
                CompositionLocalProvider(LocalPlantDrawings provides app.drawings) { AppNav(app) }
            }
        }
    }
}

private object Routes {
    const val PLANTS = "plants"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val SPECIES = "species/{id}"
    const val PLANT = "plant/{id}"
    fun species(id: String) = "species/$id"
    fun plant(id: String) = "plant/$id"
}

@Composable
private fun AppNav(app: RedJePlantApp) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val lang = Labels.lang()
    // The screens draw their own ground up to and behind the status bar; only the menu takes space here.
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = Rjp.colours.background,
        bottomBar = {
            NavigationBar(containerColor = Rjp.colours.surface) {
                NavigationBarItem(
                    selected = route == Routes.PLANTS || route == Routes.PLANT,
                    onClick = { nav.goTo(Routes.PLANTS) },
                    icon = { Icon(painterResource(R.drawable.ic_notification), contentDescription = null) },
                    label = { MenuLabel(R.string.nav_plants) },
                )
                NavigationBarItem(
                    selected = route == Routes.SEARCH || route == Routes.SPECIES,
                    onClick = { nav.goTo(Routes.SEARCH) },
                    icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    label = { MenuLabel(R.string.nav_search) },
                )
                NavigationBarItem(
                    selected = route == Routes.SETTINGS,
                    onClick = { nav.goTo(Routes.SETTINGS) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { MenuLabel(R.string.nav_settings) },
                )
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Routes.PLANTS, modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            composable(Routes.PLANTS) {
                val model: PlantsViewModel = viewModel(factory = viewModelFactory { initializer { PlantsViewModel(app.userDb, app.plantDb, app.careRules, lang) } })
                PlantsScreen(model, onFindPlant = { nav.goTo(Routes.SEARCH) }, onOpen = { nav.navigate(Routes.plant(it)) }) {
                    // Without plants, My plants opens with the question what yours is called.
                    val search: SearchViewModel = viewModel(factory = viewModelFactory { initializer { SearchViewModel(app.plantDb, app.drawings, lang) } })
                    SearchScreen(search, onOpen = { nav.navigate(Routes.species(it)) })
                }
            }
            composable(Routes.SEARCH) {
                val model: SearchViewModel = viewModel(factory = viewModelFactory { initializer { SearchViewModel(app.plantDb, app.drawings, lang) } })
                SearchScreen(model, onOpen = { nav.navigate(Routes.species(it)) })
            }
            composable(Routes.SETTINGS) {
                val model: SettingsViewModel = viewModel(factory = viewModelFactory {
                    initializer { SettingsViewModel(app.userDb, app.contentResolver, app.legal, onReminders = { ReminderWorker.start(app) }) }
                })
                SettingsScreen(model)
            }
            composable(Routes.SPECIES) { backStack ->
                val id = backStack.arguments?.getString("id").orEmpty()
                val model: SpeciesViewModel = viewModel(factory = viewModelFactory { initializer { SpeciesViewModel(app.plantDb, app.userDb, id, lang) } })
                SpeciesScreen(model, onBack = { nav.popBackStack() }, onAdded = { plantId ->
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
                PlantScreen(model, onBack = { nav.popBackStack() }, onOpenSpecies = { nav.navigate(Routes.species(it)) }, onRemoved = { nav.popBackStack() })
            }
        }
    }
}

/** The menu has a fixed place, so its text grows less than the rest: beyond this it would break inside words. */
@Composable
private fun MenuLabel(@StringRes text: Int) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, 1.3f))) {
        Text(stringResource(text), textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** Switches tabs, keeping each tab's state (such as the search query). */
private fun NavHostController.goTo(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
