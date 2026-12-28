import Clibsodium
import Foundation

/// Connecting with a QR code on the new device (shared/sync/SPEC.md §10): it shows a public key, and a device that syncs seals
/// the plant code for it. A port of apps/web/src/lib/sync/pair.ts.
public struct Pairing: Sendable {
    /// Goes in the QR code.
    public let publicKey: Data
    private let secret: [UInt8]

    static let link = PlantCode.link + "pair."
    private static let format: UInt8 = 1
    private static let label = Array("rjp-pair-v1".utf8)

    /// `secret` is only for tests.
    public init(secret: Data? = nil) throws {
        try GardenKeys.start()
        self.secret = secret.map(Array.init) ?? Self.random()
        publicKey = Data(Self.publicKey(of: self.secret))
    }

    public var link: String {
        Self.link + publicKey.base64EncodedString().replacing("+", with: "-").replacing("/", with: "_").replacing("=", with: "")
    }

    /// The key in a link, or nil when it is another one.
    public static func read(_ text: String) -> Data? {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard text.hasPrefix(link) else { return nil }
        let key = Data(base64Encoded: text.dropFirst(link.count).replacing("-", with: "+").replacing("_", with: "/") + "=")
        return key?.count == 32 ? key : nil
    }

    /// What the server calls it, in hex.
    static func id(_ publicKey: Data) -> String {
        let data = label + publicKey
        var id = [UInt8](repeating: 0, count: 16)
        crypto_generichash(&id, 16, data, UInt64(data.count), nil, 0)
        return hex(Data(id))
    }

    /// Two plants that both screens show.
    public static func names(_ publicKey: Data, _ code: PlantCode) -> [String] {
        let hash = sha256(publicKey).prefix(3).map(Int.init)
        return [code.names[hash[0] << 2 | hash[1] >> 6], code.names[(hash[1] & 63) << 4 | hash[2] >> 4]]
    }

    static func seal(_ code: Data, for publicKey: Data, secret: Data? = nil, nonce: Data? = nil) throws -> Data {
        try GardenKeys.start()
        let secret = secret.map(Array.init) ?? random()
        let once = Self.publicKey(of: secret)
        // `GardenKeys.seal` puts the format in front; here the key of the sender comes in between.
        let box = GardenKeys.seal(try key(secret, Array(publicKey), once, publicKey), label + (GardenKeys.bytes(hex: id(publicKey)) ?? Data()), Array(code), nonce)
        return Data([format] + once) + box.dropFirst()
    }

    func open(_ data: Data) throws -> Data {
        let bytes = Array(data)
        guard bytes.count == 1 + 32 + 24 + 14 + 16, bytes[0] == Self.format else { throw CoreError("unknown format") }
        let once = Array(bytes[1..<33])
        let key = try Self.key(secret, once, once, publicKey)
        return Data(try GardenKeys.open(key, Self.label + (GardenKeys.bytes(hex: Self.id(publicKey)) ?? Data()), Data([Self.format] + bytes[33...])))
    }

    private static func random() -> [UInt8] {
        var bytes = [UInt8](repeating: 0, count: 32)
        randombytes_buf(&bytes, 32)
        return bytes
    }

    private static func publicKey(of secret: [UInt8]) -> [UInt8] {
        var key = [UInt8](repeating: 0, count: 32)
        _ = crypto_scalarmult_base(&key, secret)
        return key
    }

    private static func key(_ secret: [UInt8], _ other: [UInt8], _ once: [UInt8], _ publicKey: Data) throws -> [UInt8] {
        var shared = [UInt8](repeating: 0, count: 32)
        // Refuses a shared secret of only zeros.
        guard other.count == 32, crypto_scalarmult(&shared, secret, other) == 0 else { throw CoreError("not a key") }
        let data = label + once + publicKey
        var key = [UInt8](repeating: 0, count: 32)
        crypto_generichash(&key, 32, data, UInt64(data.count), shared, 32)
        return key
    }
}
