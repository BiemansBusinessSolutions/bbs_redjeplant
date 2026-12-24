import RJPCore
import SwiftUI
import UniformTypeIdentifiers

private let company = "https://redjeplant.nl/settings"
private let privacy = "https://redjeplant.nl/privacy.html"
/// Larger than any backup.
private nonisolated let maxBackup = 100 * 1024 * 1024

@Observable
final class SettingsModel {
    /// How the last backup action ended.
    enum Outcome: Equatable { case saved, restored(RestoreResult), notABackup, tooNew, failed }

    /// A file the user picked, waiting for a yes.
    struct Pending { let name: String, json: Data }

    private(set) var busy = false
    var outcome: Outcome?
    var pending: Pending?
    /// The backup that is waiting for the place the user gives it.
    private(set) var file: URL?
    var saving = false
    private(set) var legal: LegalDetails?
    /// The version of the plant data in use.
    private(set) var plantData: String?

    func load(_ app: AppModel) async {
        plantData = try? await app.plants.dataVersion
        await app.legal.details { legal = $0 }
    }

    /// Writes a backup to a temporary file and asks where to put it.
    func save(_ app: AppModel) {
        run { [self] in
            let folder = FileManager.default.temporaryDirectory.appending(path: "backup", directoryHint: .isDirectory)
            let file = folder.appending(path: "redjeplant-backup-\(app.today).json")
            try await app.users.read { repo in
                try? FileManager.default.removeItem(at: folder)
                try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
                try Data().write(to: file, options: .completeFileProtection)
                let out = try FileHandle(forWritingTo: file)
                defer { try? out.close() }
                try repo.exportBackup { try out.write(contentsOf: Data($0.utf8)) }
            }
            self.file = file
            saving = true
            return nil
        }
    }

    func saved(_ result: Result<URL, Error>) {
        if case .success = result { outcome = .saved } else { outcome = .failed }
        dropFile()
    }

    /// No copy of the user's data stays behind.
    func dropFile() {
        if let file { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
        file = nil
    }

    /// Reads the picked file; nothing changes until `restore`.
    func pick(_ result: Result<URL, Error>) {
        run { [self] in
            let url = try result.get()
            guard let json = try await Self.read(url) else { return .notABackup }
            pending = Pending(name: url.lastPathComponent, json: json)
            return nil
        }
    }

    /// Nil when the file is larger than any backup.
    @concurrent private nonisolated static func read(_ url: URL) async throws -> Data? {
        let open = url.startAccessingSecurityScopedResource()
        defer { if open { url.stopAccessingSecurityScopedResource() } }
        if let size = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize, size > maxBackup { return nil }
        let data = try Data(contentsOf: url)
        return data.count > maxBackup ? nil : data
    }

    func restore(_ json: Data, _ app: AppModel) {
        run {
            let (result, reminders) = try await app.users.write { (try $0.importBackup(json), try !$0.listReminders().isEmpty) }
            // Restored reminders are of no use without notifications; ask as if they had just been switched on.
            if reminders { _ = await ReminderPlanner.ask() }
            return .restored(result)
        }
    }

    private func run(_ action: @escaping () async throws -> Outcome?) {
        guard !busy else { return }
        (busy, outcome) = (true, nil)
        Task {
            defer { busy = false }
            do {
                outcome = try await action()
            } catch let error as BackupError {
                if case .tooNew = error { outcome = .tooNew } else { outcome = .notABackup }
            } catch {
                outcome = .failed
            }
        }
    }
}

/// Backup, language and who makes the app.
struct SettingsScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(\.openURL) private var openURL
    @State private var model = SettingsModel()
    @State private var picking = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text(t("settings_title")).heading(.displaySmall)
                PageSection(t("sync_title")) {
                    let on = app.sync.status == .on
                    if !on { Text(t("sync_settings_off")) } else if let text = app.sync.attention.map(attentionText) { Text(text) }
                    Button(on ? t("sync_settings_manage") : t("sync_settings_open")) { app.open(.sync) }.buttonStyle(.line).accessibilityIdentifier("sync")
                }
                backup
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

    private var backup: some View {
        PageSection(t("backup_title")) {
            Text(t(app.sync.status == .on ? "sync_backup" : "backup_body"))
            Flow(spacing: 10) {
                Button(t("backup_save")) { model.save(app) }.buttonStyle(.main)
                Button(t("backup_restore")) { picking = true }.buttonStyle(.lineTall)
            }
            .disabled(model.busy).padding(.top, 8)
            if let outcome = model.outcome { Text(words(outcome)).type(.title).announced() }
        }
        .fileMover(isPresented: $model.saving, file: model.file) { model.saved($0) } onCancellation: { model.dropFile() }
        // Many apps do not know the type of a .json file, so any file can be picked; the content is checked.
        .fileImporter(isPresented: $picking, allowedContentTypes: [.json, .data]) { model.pick($0) }
        .alert(
            model.pending.map { t("backup_confirm", $0.name) } ?? "", isPresented: Binding { model.pending != nil } set: { if !$0 { model.pending = nil } }, presenting: model.pending,
        ) { pending in
            Button(t("plants_cancel"), role: .cancel) {}
            Button(t("backup_confirm_yes")) { model.restore(pending.json, app) }
        }
    }

    private func words(_ outcome: SettingsModel.Outcome) -> String {
        switch outcome {
        case .saved: t("backup_saved")
        case .restored(let result): t("backup_restored", "\(result.inserted)", "\(result.updated)", "\(result.skipped)")
        case .notABackup: t("backup_not_a_backup")
        case .tooNew: t("backup_too_new")
        case .failed: t("plants_action_failed")
        }
    }
}

/// Why the plants of this device are no longer kept up to date.
func attentionText(_ attention: SyncState.Attention) -> String {
    switch attention {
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
        Button(t("settings_software")) { open.toggle() }.buttonStyle(.link)
        if open {
            ForEach(software, id: \.1) { name, file in
                Button(name) { shown.formSymmetricDifference([file]) }.buttonStyle(.link)
                if shown.contains(file) { Text(String(decoding: Bundled.data("licences/\(file)"), as: UTF8.self)).type(.bodySmall) }
            }
            WebLink(text: t("settings_training_photos"), url: modelRelease)
        }
    }
}
