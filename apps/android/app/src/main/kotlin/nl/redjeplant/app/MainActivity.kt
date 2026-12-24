package nl.redjeplant.app

import android.content.Intent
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import nl.redjeplant.app.billing.PlayShop
import nl.redjeplant.app.billing.SubscribeBlock
import nl.redjeplant.app.billing.SubscribeViewModel
import nl.redjeplant.app.reminders.ReminderWorker
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.app.ui.check.CheckScreen
import nl.redjeplant.app.ui.check.CheckViewModel
import nl.redjeplant.app.ui.draw.LocalOwnPhotos
import nl.redjeplant.app.ui.draw.LocalPlantDrawings
import nl.redjeplant.app.ui.draw.SwingingLegs
import nl.redjeplant.app.ui.identify.IdentifyScreen
import nl.redjeplant.app.ui.identify.IdentifyViewModel
import nl.redjeplant.app.ui.identify.PhotoButtons
import nl.redjeplant.app.ui.look.LookScreen
import nl.redjeplant.app.ui.look.LookViewModel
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
import nl.redjeplant.app.ui.sync.SyncScreen
import nl.redjeplant.app.ui.sync.SyncViewModel
import nl.redjeplant.app.ui.theme.RedJePlantTheme
import nl.redjeplant.app.ui.theme.Rjp

class MainActivity : ComponentActivity() {
    /** The plant code in the link that opened the app, until the sync screen has it. */
    private val link = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as RedJePlantApp
        // A new start has no use for a photo that was left behind when Android closed the app.
        if (savedInstanceState == null) {
            listOf(app.photo, app.ownPhoto).forEach { it.delete() }
            openLink(intent)
        }
        setContent {
            RedJePlantTheme {
                CompositionLocalProvider(LocalPlantDrawings provides app.drawings, LocalOwnPhotos provides app.ownPhotos) { SwingingLegs { AppNav(app, link) } }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as RedJePlantApp
        app.plantDbUpdater.checkDaily()
        app.opened()
    }

    override fun onStop() {
        super.onStop()
        (application as RedJePlantApp).left()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    private fun openLink(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) link.value = intent.data?.fragment.orEmpty()
    }
}

private object Routes {
    const val PLANTS = "plants"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val IDENTIFY = "identify"
    const val SYNC = "sync"
    const val SPECIES = "species/{id}"
    const val PLANT = "plant/{id}?ask={ask}"
    const val LOOK = "plant/{id}/look?size={size}"
    const val CHECK = "check/{species}?plant={plant}&symptom={symptom}"
    fun species(id: String) = "species/$id"
    fun check(species: String, plant: String? = null, symptom: String? = null) =
        "check/$species" + plant?.let { "?plant=$it" }.orEmpty() + symptom?.let { "&symptom=$it" }.orEmpty()
    /** [ask]: opened for the question how it went after a check. */
    fun plant(id: String, ask: Boolean = false) = "plant/$id" + if (ask) "?ask=true" else ""
    fun look(id: String, sizeFirst: Boolean) = "plant/$id/look?size=$sizeFirst"
}

@Composable
private fun AppNav(app: RedJePlantApp, link: MutableStateFlow<String?>) {
    val nav = rememberNavController()
    val linked by link.collectAsStateWithLifecycle()
    val entry by nav.currentBackStackEntryAsState()
    // Reads the entry so that the menu follows every move.
    val tab = entry.let { nav.tab() }
    val again = remember { MutableSharedFlow<String>(extraBufferCapacity = 1) }
    val onTab: (String) -> Unit = { route ->
        when {
            route != tab -> nav.goTo(route)
            nav.currentDestination?.route == route -> again.tryEmit(route)
            else -> nav.popBackStack(route, inclusive = false)
        }
    }
    val lang = Labels.lang()
    val photoButtons = @Composable { PhotoButtons(app.photo, onPhoto = { nav.navigate(Routes.IDENTIFY) }) }
    // Show a new plant under the My plants tab, with that tab's list below it.
    val onAdded = { plantId: String ->
        nav.goTo(Routes.PLANTS)
        nav.navigate(Routes.plant(plantId))
    }
    LaunchedEffect(linked) {
        if (linked == null) return@LaunchedEffect
        nav.goTo(Routes.SETTINGS)
        nav.navigate(Routes.SYNC) { launchSingleTop = true }
    }
    // The screens draw their own ground up to and behind the status bar; only the menu takes space here.
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = Rjp.colours.background,
        bottomBar = {
            NavigationBar(containerColor = Rjp.colours.surface) {
                NavigationBarItem(
                    selected = tab == Routes.PLANTS,
                    onClick = { onTab(Routes.PLANTS) },
                    icon = { Icon(painterResource(R.drawable.ic_notification), contentDescription = null) },
                    label = { MenuLabel(R.string.nav_plants) },
                )
                NavigationBarItem(
                    selected = tab == Routes.SEARCH,
                    onClick = { onTab(Routes.SEARCH) },
                    icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    label = { MenuLabel(R.string.nav_search) },
                )
                NavigationBarItem(
                    selected = tab == Routes.SETTINGS,
                    onClick = { onTab(Routes.SETTINGS) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { MenuLabel(R.string.nav_settings) },
                )
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Routes.PLANTS, modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            composable(Routes.PLANTS) {
                val model: PlantsViewModel = viewModel(factory = viewModelFactory { initializer { PlantsViewModel(app.userDb, app.plantDb, app.careRules, lang) } })
                PlantsScreen(model, again.of(Routes.PLANTS), onFindPlant = { nav.goTo(Routes.SEARCH) }, onOpen = { nav.navigate(Routes.plant(it)) }, onAsk = { nav.navigate(Routes.plant(it, ask = true)) },
                    sync = app.sync.state, onSync = { nav.navigate(Routes.SYNC) }) {
                    // Without plants, My plants opens with the question what yours is called.
                    val search: SearchViewModel = viewModel(factory = viewModelFactory { initializer { SearchViewModel(app.plantDb, app.drawings, lang) } })
                    SearchScreen(search, again.of(Routes.PLANTS), onOpen = { nav.navigate(Routes.species(it)) }, photoButtons)
                }
            }
            composable(Routes.SEARCH) {
                val model: SearchViewModel = viewModel(factory = viewModelFactory { initializer { SearchViewModel(app.plantDb, app.drawings, lang) } })
                SearchScreen(model, again.of(Routes.SEARCH), onOpen = { nav.navigate(Routes.species(it)) }, photoButtons)
            }
            composable(Routes.IDENTIFY) {
                val model: IdentifyViewModel = viewModel(factory = viewModelFactory {
                    initializer { IdentifyViewModel(app.photo, app.identifier, app.plantDb, app.userDb, lang) }
                })
                IdentifyScreen(
                    model, onBack = { nav.popBackStack() }, onOpen = { nav.navigate(Routes.species(it)) },
                    onSearch = { nav.popBackStack() }, onAdded,
                ) { PhotoButtons(app.photo, onPhoto = model::look) }
            }
            composable(Routes.SETTINGS) {
                val model: SettingsViewModel = viewModel(factory = viewModelFactory {
                    initializer { SettingsViewModel(app.userDb, app.contentResolver, app.legal, app.plantDb, app.sync, onReminders = { ReminderWorker.start(app) }) }
                })
                SettingsScreen(model, again.of(Routes.SETTINGS), onSync = { nav.navigate(Routes.SYNC) })
            }
            composable(Routes.SYNC) {
                val model: SyncViewModel = viewModel(factory = viewModelFactory { initializer { SyncViewModel(app.sync, app.plantCode) } })
                LaunchedEffect(linked) {
                    linked?.let(model::openLink)
                    link.value = null
                }
                SyncScreen(model, onBack = { nav.popBackStack() }) {
                    val pay: SubscribeViewModel = viewModel(factory = viewModelFactory { initializer { SubscribeViewModel(PlayShop(app), app.purchases, onPaid = app.sync::refresh) } })
                    SubscribeBlock(pay)
                }
            }
            composable(Routes.SPECIES) { backStack ->
                val id = backStack.arguments?.getString("id").orEmpty()
                val model: SpeciesViewModel = viewModel(factory = viewModelFactory { initializer { SpeciesViewModel(app.plantDb, app.userDb, id, lang) } })
                // "Back" says where it goes.
                val back = if (nav.previousBackStackEntry?.destination?.route == Routes.IDENTIFY) R.string.identify_photo else R.string.species_back
                SpeciesScreen(model, onBack = { nav.popBackStack() }, onAdded, onCheck = { nav.navigate(Routes.check(id)) }, back)
            }
            composable(Routes.PLANT, listOf(navArgument("ask") { nullable = true })) { backStack ->
                val id = backStack.arguments?.getString("id").orEmpty()
                val model: PlantViewModel = viewModel(factory = viewModelFactory {
                    initializer {
                        PlantViewModel(app.userDb, app.plantDb, app.careRules, app.checkTexts, id, lang, onReminderSet = { ReminderWorker.start(app) })
                    }
                })
                PlantScreen(model, onBack = { nav.popBackStack() }, onOpenSpecies = { nav.navigate(Routes.species(it)) },
                    onLook = { sizeFirst -> nav.navigate(Routes.look(id, sizeFirst)) },
                    onCheck = { species, symptom -> nav.navigate(Routes.check(species, id, symptom)) }, onRemoved = { nav.popBackStack() },
                    asked = backStack.arguments?.getString("ask") == "true")
            }
            composable(Routes.CHECK, listOf(navArgument("plant") { nullable = true }, navArgument("symptom") { nullable = true })) { backStack ->
                val species = backStack.arguments?.getString("species").orEmpty()
                val plant = backStack.arguments?.getString("plant")
                val symptom = backStack.arguments?.getString("symptom")
                val model: CheckViewModel = viewModel(factory = viewModelFactory {
                    initializer { CheckViewModel(app.plantDb, app.userDb, app.checkTexts, species, plant, symptom, lang) }
                })
                CheckScreen(model, onBack = { nav.popBackStack() }, onAdded)
            }
            composable(Routes.LOOK) { backStack ->
                val id = backStack.arguments?.getString("id").orEmpty()
                val model: LookViewModel = viewModel(factory = viewModelFactory {
                    initializer { LookViewModel(app.userDb, app.plantDb, app.drawings, app.ownPhoto, app.ownPhotos, app.cutter, id, lang) }
                })
                LookScreen(model, sizeFirst = backStack.arguments?.getString("size") == "true", onBack = { nav.popBackStack() }) {
                    PhotoButtons(app.ownPhoto, onPhoto = model::onPhoto)
                }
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

/** The tab that the current screen was opened from. My plants is always at the bottom of the stack. */
private fun NavHostController.tab(): String =
    listOf(Routes.SEARCH, Routes.SETTINGS).find { runCatching { getBackStackEntry(it) }.isSuccess } ?: Routes.PLANTS

/** Presses on the tab whose main page is already open. */
@Composable
private fun Flow<String>.of(tab: String): Flow<Unit> = remember(this, tab) { filter { it == tab }.map {} }

/** Switches tabs, keeping each tab's state (such as the search query). */
private fun NavHostController.goTo(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
