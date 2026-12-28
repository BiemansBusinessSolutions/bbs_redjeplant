import CoreImage.CIFilterBuiltins
import RJPCore
import SwiftUI

/// Sync: making or entering a plant code, paying, and everything after (shared/sync/SPEC.md). The same steps as on the site.
struct SyncScreen: View {
    @Environment(AppModel.self) private var app
    @State private var joining = false
    @State private var link = ""
    @State private var busy = false
    @State private var problem: String?
    @State private var asking: Question?
    @State private var shown = false
    /// The key of a new device of which the QR code was scanned.
    @State private var newDevice: Data?
    @State private var scanning = false

    enum Question: Hashable { case replace, stop, delete, remove(String) }

    private var sync: SyncState { app.sync }

    var body: some View {
        Page(title: t("sync_title")) {
            VStack(alignment: .leading, spacing: 14) {
                if let newDevice {
                    ShareCode(key: newDevice) { self.newDevice = nil }
                } else if joining && (sync.status == .off || sync.attention == .gone) {
                    JoinCode(text: link) { close() }.id(link)
                } else {
                    switch sync.status {
                    case .loading: EmptyView()
                    case .off: off
                    case .on: if sync.kept { on } else { newCode }
                    }
                }
            }
            .column().padding(.top, 8).padding(.bottom, 40)
        }
        .onChange(of: app.codeLink, initial: true) { _, new in
            // The code of a link is used once, and only after a tap in the next screen.
            guard let new else { return }
            app.codeLink = nil
            newDevice = Pairing.read(new)
            if newDevice == nil { (link, joining) = (new, true) }
        }
        // Somebody saw why sync stopped here.
        .onDisappear { Task { [sync = app.sync] in await sync.seen() } }
    }

    private func close() { (joining, link) = (false, "") }

    private func act(_ block: @escaping () async throws -> Void) {
        (busy, problem) = (true, nil)
        Task {
            defer { busy = false }
            do {
                try await block()
                (asking, shown) = (nil, false)
            } catch {
                problem = syncProblem(error)
            }
        }
    }

    @ViewBuilder private var off: some View {
        Text(t("sync_heading")).heading(.displaySmall)
        if sync.removed { Text(t("sync_removed")).card() }
        Text(t("sync_intro"))
        VStack(spacing: 8) {
            Button(busy ? t("sync_looking") : t("sync_start")) { act { try await sync.start() } }.buttonStyle(.mainWide).accessibilityIdentifier("make-code")
            Button(t("sync_have_code")) { joining = true }.buttonStyle(.lineWide).accessibilityIdentifier("have-code")
        }
        .disabled(busy).padding(.top, 6)
        alert
    }

    @ViewBuilder private var alert: some View { if let problem { Text(problem).type(.titleSmall).announced() } }

    /// The code that was just made. It has to be kept before anything else.
    @ViewBuilder private var newCode: some View {
        let state = sync.garden?.subscription.state
        Text(t(state == .active ? "sync_code_new_heading" : "sync_code_heading")).heading(.displaySmall)
        Text(t("sync_code_body"))
        if let code = sync.code { KeepCode(code: code) }
        Text(t("sync_secret"))
        VStack(spacing: 8) {
            Button(t("sync_kept")) { act { try await sync.keep() } }.buttonStyle(.mainWide).accessibilityIdentifier("kept")
            if state == Subscription.State.none { Button(t("sync_cancel")) { act { try await sync.delete() } }.buttonStyle(.lineWide) }
        }
        .disabled(busy)
        alert
    }

    private var words: String {
        if sync.running { return t("sync_running") }
        return switch sync.problem {
        case "offline": t("sync_offline")
        case "full": t("sync_full")
        case nil: sync.last.map { t("sync_updated", nowText($0)) } ?? t("sync_never")
        default: t("sync_failed")
        }
    }

    @ViewBuilder private var on: some View {
        let subscription = sync.garden?.subscription
        Text(t("sync_heading")).heading(.displaySmall)
        if !link.isEmpty {
            // The camera also finds this device's own code again.
            let same = sync.code.map { $0 == (try? app.plantCode.read(link)) } ?? false
            Text(t(same ? "sync_join_same" : "sync_join_busy_other")).card()
        }
        if sync.attention == .gone {
            VStack(alignment: .leading, spacing: 14) {
                Text(t("sync_gone"))
                Button(t("sync_gone_enter")) { joining = true }.buttonStyle(.main)
            }
            .card()
        } else {
            if subscription?.state == .active {
                Text(words).type(.title).announced()
                IconButton("refresh", t("sync_now")) { Task { await sync.sync() } }.disabled(sync.running)
            } else if subscription == nil {
                Text(words).type(.title).announced()
            }
            if let subscription, let ref = sync.garden?.billingRef {
                PageSection(t("sync_subscription")) {
                    Subscribe(subscription: subscription)
                    if subscription.state != .none { Text(t("sync_support", ref)).type(.bodySmall).foregroundStyle(Rjp.muted).textSelection(.enabled) }
                }
            }
            if !sync.devices.isEmpty { devices }
            if subscription?.state != Subscription.State.none { otherDevice }
            if subscription?.state == .active {
                PageSection(t("sync_replace_heading")) {
                    Text(t("sync_replace_body"))
                    if asking == .replace { confirm(t("sync_replace_confirm"), t("sync_replace")) { try await sync.replace() } } else {
                        Button(t("sync_replace")) { ask(.replace) }.buttonStyle(.line).disabled(busy)
                    }
                }
            }
        }
        PageSection(t("sync_stop_heading")) {
            switch asking {
            case .stop: confirm(t("sync_stop_confirm"), t("sync_stop_yes")) { try await sync.stop() }
            case .delete: confirm(t("sync_delete_confirm"), t("sync_delete_yes")) { try await sync.delete() }
            default:
                Flow {
                    Button(t("sync_stop")) { ask(.stop) }.buttonStyle(.line)
                    if sync.attention != .gone { Button(t("sync_delete")) { ask(.delete) }.buttonStyle(.line) }
                }
                .disabled(busy)
            }
        }
    }

    private func ask(_ question: Question) { (asking, problem) = (question, nil) }

    private var otherDevice: some View {
        PageSection(t("sync_device_heading")) {
            Text(t("sync_device_body"))
            if CodeScanner.works { Button(t("sync_scan"), systemImage: "qrcode.viewfinder") { scanning = true }.buttonStyle(.line) }
            Button(t(shown ? "sync_hide" : "sync_show")) { shown.toggle() }.buttonStyle(.main).accessibilityIdentifier("show-code")
            if shown, let code = sync.code {
                VStack(alignment: .leading, spacing: 14) {
                    QRCode(text: app.plantCode.link(to: code))
                    KeepCode(code: code)
                    Text(t("sync_secret"))
                }
                .padding(.top, 6)
            }
        }
        .fullScreenCover(isPresented: $scanning) {
            CodeScanner(wanted: { Pairing.read($0) != nil }) { read in
                scanning = false
                newDevice = read.flatMap(Pairing.read)
            }
        }
    }

    /// The devices that sync, and shutting one out.
    private var devices: some View {
        PageSection(t("sync_devices_heading")) {
            ForEach(sync.devices) { device in
                let name = device.name.isEmpty ? t("sync_devices_unknown") : device.name
                let own = device == sync.devices.first
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(name).type(.title)
                        if let seen = own ? t("sync_devices_this") : seen(device) { Text(seen).type(.bodySmall).foregroundStyle(Rjp.muted) }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .combine)
                    if !own && asking != .remove(device.id) {
                        Button(t("sync_devices_remove")) { ask(.remove(device.id)) }.buttonStyle(.line).disabled(busy)
                            .accessibilityLabel(t("sync_devices_remove_name", name))
                    }
                }
                .frame(minHeight: 52)
                if asking == .remove(device.id) {
                    confirm(t("sync_devices_confirm"), t("sync_devices_remove"), also: t("sync_devices_code")) { try await sync.remove(device.id) }
                }
            }
        }
    }

    private func seen(_ device: Device) -> String? {
        guard let day = device.seen else { return nil }
        return day >= app.today ? t("sync_devices_today") : t("sync_devices_seen", dayText("\(day)T00:00:00"))
    }

    private func confirm(_ question: String, _ yes: String, also: String? = nil, _ block: @escaping () async throws -> Void) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(question)
            if let also { Text(also) }
            alert
            Flow {
                Button(busy ? t("sync_looking") : yes) { act(block) }.buttonStyle(.main)
                Button(t("sync_cancel")) { (asking, problem) = (nil, nil) }.buttonStyle(.lineTall)
            }
            .disabled(busy)
        }
        .card()
    }
}

/// What to tell when something the user asked for did not work.
private func syncProblem(_ error: any Error) -> String {
    switch (error as? SyncError)?.code {
    case "offline": t("sync_error_offline")
    case "try_tomorrow": t("sync_error_try_tomorrow")
    case "subscription_renews": t("sync_delete_renews")
    case "subscription_required": t("sync_replace_needs")
    case "answered": t("sync_error_answered")
    default: t("sync_error_failed")
    }
}

/// The names of a plant code, each with a plant, on shelves. A name stays on one line: they are copied by hand.
private struct CodeShelf: View {
    let names: [String]
    /// Shows this many places; those without a name are empty.
    var places = PlantCode.length
    /// The two plants with which somebody compares two screens: no numbers.
    var pair = false
    /// With it, a tap on a plant takes it away.
    var remove: ((Int) -> Void)?

    private var columns: Int { pair ? 2 : 3 }

    var body: some View {
        VStack(spacing: 0) {
            ForEach(Array(stride(from: 0, to: places, by: columns)), id: \.self) { row in
                HStack(alignment: .top, spacing: 0) { ForEach(row..<min(row + columns, places), id: \.self) { place($0) } }.fixedSize(horizontal: false, vertical: true)
            }
        }
        .background(Rjp.shelf).clipShape(.rect(cornerRadius: Corner.large))
        .accessibilityElement(children: .contain).accessibilityLabel(t(pair ? "sync_pair_names" : "sync_code_label"))
    }

    @ViewBuilder private func place(_ i: Int) -> some View {
        let name = i < names.count ? names[i] : nil
        let shown = VStack(spacing: 0) {
            Rjp.stage.aspectRatio(1.02, contentMode: .fit)
                .overlay(alignment: .bottom) { Rjp.stageFloor.containerRelative(height: 0.14) }
                .overlay(alignment: .bottom) { if let name { Inset(share: 0.68) { Plant(species: name, seed: "\(name)\(i)", grow: true) }.id(name) } }
                .clipped()
            VStack(spacing: 0) {
                if !pair {
                    HStack(spacing: 4) {
                        Text("\(i + 1)").type(.labelSmall).opacity(0.75)
                        if name != nil, remove != nil { Image(systemName: "xmark").font(.caption2.weight(.bold)) }
                    }
                }
                // Smaller only where it would not fit, as with large letters.
                Text(name ?? " ").type(.bodyMedium).lineLimit(1).minimumScaleFactor(0.4)
            }
            .foregroundStyle(Rjp.onShelf).padding(.horizontal, 2).padding(.vertical, 7).frame(maxWidth: .infinity, minHeight: pair ? 44 : 56)
        }
        .frame(maxWidth: .infinity)
        if let name, let remove {
            Button { remove(i) } label: { shown }.buttonStyle(.press).accessibilityLabel("\(i + 1), \(t("sync_join_remove", name))")
        } else {
            shown.accessibilityElement(children: .ignore).accessibilityLabel(name.map { pair ? $0 : "\(i + 1), \($0)" } ?? "").accessibilityHidden(name == nil)
        }
    }
}

private extension View {
    /// This share of the height of its place, at the bottom.
    func containerRelative(height share: CGFloat) -> some View { GeometryReader { place in self.frame(height: place.size.height * share).frame(maxHeight: .infinity, alignment: .bottom) } }
}

/// The code of this device: its plants, and ways to keep it.
private struct KeepCode: View {
    let code: Data
    @Environment(AppModel.self) private var app
    @State private var copied = false

    var body: some View {
        let names = app.plantCode.names(of: code)
        CodeShelf(names: names)
        Flow {
            ShareLink(item: file(names), preview: SharePreview(t("sync_code_label"))) { ActionIcon("save") }
                .buttonStyle(.line).accessibilityLabel(t("sync_save_file")).accessibilityShowsLargeContentViewer { Text(t("sync_save_file")) }
            IconButton(copied ? "check" : "copy", t(copied ? "sync_copied" : "sync_copy")) {
                // Only on this phone, and gone after ten minutes.
                UIPasteboard.general.setItems([["public.utf8-plain-text": names.joined(separator: " ")]], options: [.localOnly: true, .expirationDate: Date.now.addingTimeInterval(600)])
                copied = true
            }
        }
    }

    private func file(_ names: [String]) -> CodeFile {
        CodeFile(name: t("sync_file_name"), text: t("sync_file_text", names.enumerated().map { "\($0 + 1). \($1)" }.joined(separator: "\n"), app.plantCode.link(to: code)))
    }
}

/// The code as a text file, made only when the user shares or saves it.
private nonisolated struct CodeFile: Transferable {
    let name: String
    let text: String

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .plainText) { Data($0.text.utf8) }.suggestedFileName { $0.name }
    }
}

/// Always dark on white: not every camera reads the reverse.
private struct QRCode: View {
    let text: String
    var label = t("sync_qr")

    private var image: CGImage? {
        let filter = CIFilter.qrCodeGenerator()
        (filter.message, filter.correctionLevel) = (Data(text.utf8), "M")
        guard let code = filter.outputImage else { return nil }
        return CIContext().createCGImage(code, from: code.extent.insetBy(dx: -2, dy: -2))
    }

    var body: some View {
        if let image {
            Image(decorative: image, scale: 1).interpolation(.none).resizable().scaledToFit().padding(12)
                .background(.white, in: .rect(cornerRadius: Corner.medium)).frame(maxWidth: 280)
                .accessibilityElement().accessibilityLabel(label).accessibilityAddTraits(.isImage)
        }
    }
}

/// On the new device: a QR code for a device that syncs, and the wait for its answer.
private struct PairCode: View {
    let found: (Data) -> Void
    @Environment(AppModel.self) private var app
    @Environment(\.scenePhase) private var phase
    @State private var pairing = try? Pairing()
    @State private var since = ContinuousClock.now
    @State private var over = false

    private struct Wait: Equatable { let key: Data?, active: Bool }

    var body: some View {
        Group {
            if over {
                Text(t("sync_pair_over"))
                Button(t("sync_pair_again")) { (pairing, since, over) = (try? Pairing(), .now, false) }.buttonStyle(.line)
            } else if let pairing {
                Text(t("sync_pair_body"))
                QRCode(text: pairing.link, label: t("sync_pair_qr"))
                Text(t("sync_pair_same"))
                CodeShelf(names: Pairing.names(pairing.publicKey, app.plantCode), places: 2, pair: true).frame(maxWidth: 280)
            }
        }
        .task(id: Wait(key: pairing?.publicKey, active: phase == .active)) { await wait() }
    }

    /// Asks for an answer as long as the code is on the screen.
    private func wait() async {
        guard phase == .active, !over, let pairing else { return }
        while !Task.isCancelled {
            let past = ContinuousClock.now - since
            if past > .seconds(15 * 60) { return over = true }
            try? await Task.sleep(for: .seconds(past < .seconds(120) ? 2 : 5))
            if Task.isCancelled { return }
            do {
                guard let code = try await app.sync.received(pairing) else { continue }
                if !Task.isCancelled { found(code) }
            } catch {
                over = true
            }
            return
        }
    }
}

/// On a device that syncs: giving the plant code to the new device of which the QR code was scanned.
private struct ShareCode: View {
    let key: Data
    let done: () -> Void
    @Environment(AppModel.self) private var app
    @State private var busy = false
    @State private var sent = false
    @State private var problem: String?

    var body: some View {
        let sync = app.sync
        Text(t("sync_share_heading")).heading(.displaySmall)
        if sync.status != .on || !sync.kept || sync.attention == .gone {
            Text(t("sync_share_off"))
            Button(t("sync_share_close"), action: done).buttonStyle(.line)
        } else if sent {
            Text(t("sync_share_done")).announced()
            Button(t("sync_share_close"), action: done).buttonStyle(.main)
        } else {
            Text(t("sync_share_body"))
            CodeShelf(names: Pairing.names(key, app.plantCode), places: 2, pair: true).frame(maxWidth: 280)
            Text(t("sync_share_check"))
            if let problem { Text(problem).type(.titleSmall).announced() }
            Flow {
                Button(busy ? t("sync_looking") : t("sync_share_yes")) { share() }.buttonStyle(.main)
                Button(t("sync_cancel"), action: done).buttonStyle(.lineTall)
            }
            .disabled(busy)
        }
    }

    private func share() {
        (busy, problem) = (true, nil)
        Task {
            defer { busy = false }
            do {
                try await app.sync.answer(key)
                sent = true
            } catch {
                problem = syncProblem(error)
            }
        }
    }
}

/// Connecting this device: with a QR code that another device scans, or with the plant code: name by name with suggestions,
/// pasted, scanned, or from a link. A device with plants needs a tap of its own, because the plants of both come together.
private struct JoinCode: View {
    /// What came with a link.
    let text: String
    let done: () -> Void

    @Environment(AppModel.self) private var app
    @State private var names: [String] = []
    /// Where the next name goes: at the end, or where one was taken away.
    @State private var gap: Int?
    @State private var typed = ""
    @State private var problem: String?
    @State private var found: Data?
    @State private var busy = false
    @State private var scanning = false
    @FocusState private var typing: Bool

    private var place: Int { gap ?? names.count }
    private var full: Bool { names.count == PlantCode.length }

    var body: some View {
        Text(t("sync_join_title")).heading(.displaySmall)
        if !full {
            if text.isEmpty {
                PairCode { received($0) }
                if CodeScanner.works { Button(t("sync_scan"), systemImage: "qrcode.viewfinder") { scanning = true }.buttonStyle(.line) }
                Text(t("sync_join_heading")).heading(.headlineMedium).padding(.top, 22)
            }
            Text(t("sync_join_body"))
            VStack(alignment: .leading, spacing: 8) {
                Text(t("sync_join_field", "\(place + 1)")).type(.titleSmall).accessibilityHidden(true)
                TextField("", text: $typed).focused($typing).autocorrectionDisabled().textInputAutocapitalization(.words).submitLabel(.next)
                    .fieldLook().accessibilityLabel(t("sync_join_field", "\(place + 1)")).accessibilityIdentifier("plant-name")
                    .onChange(of: typed) { changed() }
                    .onSubmit {
                        take(PlantCode.words(typed))
                        typing = !full
                    }
                if !typed.isBlank {
                    Flow { ForEach(app.plantCode.suggest(typed).prefix(4), id: \.self) { name in Button(name) { take([name]) }.buttonStyle(.line) } }
                }
            }
        }
        if let problem { Text(problem).type(.titleSmall).announced() }
        if busy { Text(t("sync_looking")).announced() }
        if found != nil { Text(t("sync_join_confirm")) }
        Flow {
            if let found { Button(t("sync_join_yes")) { join(found) }.buttonStyle(.main) }
            if full && !busy && found == nil {
                Button(t("pay_try_again")) { look() }.buttonStyle(.main)
                Button(t("sync_join_clear")) { clear() }.buttonStyle(.lineTall)
            }
            Button(t("sync_cancel"), action: done).buttonStyle(.lineTall)
        }
        .disabled(busy)
        CodeShelf(names: names, remove: busy ? nil : { remove($0) })
            .onAppear { if !text.isEmpty && names.isEmpty { take(PlantCode.words(text)) } }
            .fullScreenCover(isPresented: $scanning) {
                CodeScanner(wanted: { (try? app.plantCode.read($0)) != nil }) { read in
                    scanning = false
                    if let code = read.flatMap({ try? app.plantCode.read($0) }) { received(code) }
                }
            }
    }

    private func take(_ words: [String]) {
        problem = nil
        for word in words where !full {
            let suggested = app.plantCode.suggest(typed)
            guard let name = app.plantCode.find(word) ?? (words.count == 1 && suggested.count == 1 ? suggested.first : nil) else {
                (problem, typed) = (t("sync_join_unknown", word), word)
                return
            }
            names.insert(name, at: place)
            gap = nil
        }
        typed = ""
        if full { look() }
    }

    private func changed() {
        guard !typed.isEmpty else { return }
        // A pasted code, or a space after a name.
        let words = PlantCode.words(typed)
        if words.count > 1 || (words.count == 1 && " ,-\n".contains(typed.last!) && app.plantCode.find(words[0]) != nil) { take(words) } else if problem != nil, words.first.map({ !(problem?.contains($0) ?? false) }) ?? true { problem = nil }
    }

    private func remove(_ i: Int) {
        names.remove(at: i)
        (gap, found, problem, typing) = (i, nil, nil, true)
    }

    private func clear() { (names, gap, found, problem, typed) = ([], nil, nil, nil, "") }

    /// From the other device. A device without plants has nothing to ask.
    private func received(_ code: Data) {
        (names, gap, found, typed) = (app.plantCode.names(of: code), nil, nil, "")
        look(joining: true)
    }

    private func look(joining: Bool = false) {
        guard let code = try? app.plantCode.read(names.joined(separator: " ")) else {
            problem = t("sync_join_check")
            return
        }
        (typing, busy, problem) = (false, true, nil)
        Task {
            defer { busy = false }
            do {
                _ = try await app.sync.find(code)
                if joining, try await app.users.read({ try $0.listPlants().isEmpty }) {
                    try await app.sync.join(code)
                    return done()
                }
                found = code
            } catch {
                problem = (error as? SyncError)?.code == "unknown_garden" ? t("sync_join_none") : syncProblem(error)
            }
        }
    }

    private func join(_ code: Data) {
        (busy, problem) = (true, nil)
        Task {
            defer { busy = false }
            do {
                try await app.sync.join(code)
                done()
            } catch {
                problem = syncProblem(error)
            }
        }
    }
}
