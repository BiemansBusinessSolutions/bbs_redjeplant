import SwiftUI

@main
struct RedJePlantApp: App {
    @State private var app = AppModel()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(app)
                .environment(app.drawings)
                .environment(app.ownPhotos)
                .environment(app.swings)
                .type(.body)
                .foregroundStyle(Rjp.text)
                .tint(Rjp.text)
                .onOpenURL { app.opened($0) }
        }
        .onChange(of: phase, initial: true) { _, now in
            if now == .active { app.opened() }
            if now == .background { app.left() }
        }
        .backgroundTask(.appRefresh(AppModel.dailyRound)) { await app.daily() }
    }
}

/// Where a screen can lead to. Every tab has a stack of its own.
enum Route: Hashable {
    case species(String)
    case photos(String)
    /// `ask`: opened for the question how it went after a check.
    case plant(String, ask: Bool = false)
    case look(String, sizeFirst: Bool)
    case check(species: String, plant: String? = nil, symptom: String? = nil)
    case identify
    case sync
}

enum AppTab: Hashable { case plants, guide, settings }

struct RootView: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        @Bindable var app = app
        TabView(selection: $app.tab) {
            Tab(t("nav_plants"), systemImage: "leaf.fill", value: AppTab.plants) { Stack(path: $app.plantsPath) { PlantsScreen() } }
            Tab(t("nav_search"), systemImage: "magnifyingglass", value: AppTab.guide) { Stack(path: $app.guidePath) { SearchScreen() } }
            Tab(t("nav_settings"), systemImage: "gearshape.fill", value: AppTab.settings) { Stack(path: $app.settingsPath) { SettingsScreen() } }
        }
    }
}

private struct Stack<Root: View>: View {
    @Binding var path: [Route]
    @ViewBuilder let root: Root

    var body: some View {
        NavigationStack(path: $path) {
            root.navigationDestination(for: Route.self) { route in
                switch route {
                case .species(let id): SpeciesScreen(id: id)
                case .photos(let id): PhotosScreen(id: id)
                case .plant(let id, let ask): PlantScreen(id: id, asked: ask)
                case .look(let id, let sizeFirst): LookScreen(id: id, sizeFirst: sizeFirst)
                case .check(let species, let plant, let symptom): CheckScreen(speciesId: species, plantId: plant, symptom: symptom)
                case .identify: IdentifyScreen()
                case .sync: SyncScreen()
                }
            }
        }
    }
}
