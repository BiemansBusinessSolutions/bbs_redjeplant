import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Who makes the app, for the settings: fetched from the site when that screen opens, with the last copy kept for when there
/// is no internet.
public struct LegalStore: Sendable {
    private let file: URL
    private let send: Site.Send

    public init(file: URL, send: @escaping Site.Send) { (self.file, self.send) = (file, send) }

    /// The kept copy first (if any), then the current details. Runs where the caller is, as `show` does.
    public nonisolated(nonsending) func details(_ show: (LegalDetails?) -> Void) async {
        show((try? Data(contentsOf: file)).flatMap(LegalDetails.init(body:)))
        guard let url = URL(string: Site.url + "/v1/legal") else { return }
        var request = URLRequest(url: url)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let answer = try? await send(request, 16 * 1024) else { return }
        if answer.status == 503 {
            // Not available: show nothing rather than an outdated copy.
            try? FileManager.default.removeItem(at: file)
            show(nil)
        } else if answer.status == 200, let details = LegalDetails(body: answer.body) {
            try? details.json.write(to: file, options: .atomic)
            show(details)
        }
    }
}
