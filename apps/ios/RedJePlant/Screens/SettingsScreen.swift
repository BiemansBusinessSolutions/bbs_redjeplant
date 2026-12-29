import RJPCore
import SwiftUI

private let company = "https://redjeplant.nl/settings"
private let privacy = "https://redjeplant.nl/privacy.html"
private let source = "https://github.com/BiemansBusinessSolutions/bbs_redjeplant"

@Observable
final class SettingsModel {
    private(set) var legal: LegalDetails?
    /// The version of the plant data in use.
    private(set) var plantData: String?

    func load(_ app: AppModel) async {
        plantData = try? await app.plants.dataVersion
        await app.legal.details { legal = $0 }
    }
}

/// Sync, language and who makes the app.
struct SettingsScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(\.openURL) private var openURL
    @State private var model = SettingsModel()

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text(t("settings_title")).heading(.displaySmall)
                PageSection(t("sync_title")) {
                    let on = app.sync.status == .on
                    if let text = app.sync.attention.map(attentionText) { Text(text) } else if !on { Text(t("sync_settings_off")) }
                    Button(on ? t("sync_settings_manage") : t("sync_settings_open")) { app.open(.sync) }.buttonStyle(.line).accessibilityIdentifier("sync")
                }
                PageSection(t("settings_language")) {
                    // iOS keeps the language per app, in its own settings.
                    Button(t("settings_language_now")) { if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } }.buttonStyle(.line)
                }
                PageSection(t("settings_about")) { About(legal: model.legal, plantData: model.plantData) }
            }
            .column().padding(.top, 24).padding(.bottom, 40)
        }
        .toolbar(.hidden, for: .navigationBar)
        .pageGround(t("settings_title"))
        .task(id: app.visit) { await model.load(app) }
    }
}

/// Why the plants of this device are no longer kept up to date.
func attentionText(_ attention: SyncState.Attention) -> String {
    switch attention {
    case .removed: t("sync_notice_removed")
    case .gone: t("sync_notice_gone")
    case .lapsed: t("sync_notice_lapsed")
    case .full: t("sync_notice_full")
    }
}

private struct About: View {
    let legal: LegalDetails?
    let plantData: String?

    var body: some View {
        Text(t("settings_about_body"))
        Text(t("settings_about_why"))
        Text(t("settings_about_sync"))
        Text(t("settings_about_code"))
        if let legal {
            VStack(alignment: .leading, spacing: 0) {
                Text(t("legal_made_by")).type(.bodyMedium).foregroundStyle(Rjp.muted)
                Text(legal.name).type(.title)
                if let kvk = legal.kvk { Text("\(t("legal_kvk")) \(kvk)") }
                if let vat = legal.vat { Text("\(t("legal_vat")) \(vat)") }
                if let email = legal.email {
                    if let mailto = legal.mailto { WebLink(text: email, url: mailto) } else { Text(email) }
                }
            }
            .padding(.vertical, 8)
        }
        // It links to the site of the company, which has the postal address.
        WebLink(text: t("legal_details"), url: URL(string: company))
        WebLink(text: t("settings_privacy"), url: URL(string: privacy))
        WebLink(text: t("legal_source"), url: URL(string: source))
        Text(t("settings_version", Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""))
        if let plantData { Text(t("settings_plant_data", plantData)) }
        Text(t("legal_licence"))
        Software()
    }
}

struct WebLink: View {
    let text: String
    let url: URL?

    var body: some View {
        if let url { Link(destination: url) { Text(text).underline().multilineTextAlignment(.leading).frame(minHeight: 48, alignment: .leading) } }
    }
}

/// What the app is built with, and under which licence file in the bundle.
private let software = [
    ("MobileNetV4 (timm), MobileSAM", "apache-2.0.txt"),
    ("BioCLIP 2", "bioclip-2-MIT.txt"),
    ("ONNX Runtime", "onnx-runtime-MIT.txt"),
    ("Rethink Sans", "rethink-sans-OFL.txt"),
    ("libsodium", "libsodium-ISC.txt"),
]

private struct Software: View {
    @State private var open = false
    @State private var shown: Set<String> = []

    /// The release of the recognition model. It lists the maker and licence of every photo that the model learned from.
    private var modelRelease: URL? {
        Bundled.json("identify/model.json")["release"]?.string.flatMap { URL(string: "https://github.com/BiemansBusinessSolutions/bbs_redjeplant/releases/tag/\($0)") }
    }

    var body: some View {
        Disclosure(t("settings_software"), open: $open)
        if open {
            ForEach(software, id: \.1) { name, file in
                Button(name) { shown.formSymmetricDifference([file]) }.buttonStyle(.link)
                if shown.contains(file) { Text(String(decoding: Bundled.data("licences/\(file)"), as: UTF8.self)).type(.bodySmall) }
            }
            WebLink(text: t("settings_training_photos"), url: modelRelease)
        }
    }
}
