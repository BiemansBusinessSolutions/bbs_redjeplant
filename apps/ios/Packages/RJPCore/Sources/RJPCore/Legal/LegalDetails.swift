import Foundation

/// The company's legal details as served by GET /v1/legal (server/site/src/Legal.php). The values are never in this repo or
/// in the app: they are fetched at runtime (charter §3.5). A port of apps/web/src/lib/legal/legal.ts, without the postal
/// address: that is on the site only, and the app links there.
public struct LegalDetails: Hashable, Sendable {
    public let name: String
    public let kvk: String?
    public let vat: String?
    public let email: String?

    init(name: String, kvk: String?, vat: String?, email: String?) { (self.name, self.kvk, self.vat, self.email) = (name, kvk, vat, email) }

    /// The details from a response body, or nil when it is not a valid, available one.
    public init?(body: Data) {
        guard let json = try? JSON.parse(body), json["available"] == .bool(true), let name = Self.text(json["name"]) else { return nil }
        for key in ["kvk", "vat", "email"] where json[key] != nil && Self.text(json[key]) == nil { return nil }
        self.init(name: name, kvk: Self.text(json["kvk"]), vat: Self.text(json["vat"]), email: Self.text(json["email"]))
    }

    /// The address only when it looks like a plain e-mail address, to link to it.
    public var mailto: URL? {
        guard let email, email.wholeMatch(of: /[^\s@<>()"?&]+@[^\s@<>()"?&]+\.[a-zA-Z]{2,}/) != nil else { return nil }
        return URL(string: "mailto:\(email)")
    }

    /// What to keep on the phone, in the form that `init(body:)` reads.
    public var json: Data {
        var fields: [String: JSON] = ["available": .bool(true), "name": .string(name)]
        for (key, value) in [("kvk", kvk), ("vat", vat), ("email", email)] { fields[key] = value.map(JSON.string) }
        return Data(JSON.object(fields).text.utf8)
    }

    private static func text(_ v: JSON?) -> String? {
        v?.string.flatMap { $0.count <= 400 && !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? $0 : nil }
    }
}
