import Clibsodium
import Foundation

/// The keys of a garden, and what is encrypted with them (shared/sync/SPEC.md §2 and §3).
public struct GardenKeys: Sendable {
    /// For the garden as such, as in `take-over`. A device adds its own id: `token(of:)`.
    public let token: String
    private let recordKey: [UInt8]
    private let nameKey: [UInt8]
    private let photoKey: [UInt8]

    private static let format: UInt8 = 1
    private static let nonce = 24
    private static let tag = 16
    private static let block = 256

    /// Everything a device needs, from the code. Slow on purpose: Argon2id with 64 MiB.
    public static func root(of code: Data) throws -> Data {
        try start()
        var root = [UInt8](repeating: 0, count: 32)
        let salt = Array("redjeplant-sync1".utf8)
        let failed = code.withUnsafeBytes { bytes in
            crypto_pwhash(&root, 32, bytes.bindMemory(to: CChar.self).baseAddress!, UInt64(code.count), salt, 3, 64 * 1024 * 1024, crypto_pwhash_ALG_ARGON2ID13)
        }
        try require(failed == 0, "no memory for the key")
        return Data(root)
    }

    public init(root: Data) throws {
        try Self.start()
        try require(root.count == 32, "a root has 32 bytes")
        let root = [UInt8](root)
        func sub(_ id: UInt64, _ length: Int) -> [UInt8] {
            var key = [UInt8](repeating: 0, count: length)
            _ = "rjp_sync".withCString { crypto_kdf_derive_from_key(&key, length, id, $0, root) }
            return key
        }
        token = "rjp1.\(hex(sub(1, 16))).\(hex(sub(2, 32)))"
        (recordKey, nameKey, photoKey) = (sub(3, 32), sub(4, 32), sub(5, 32))
    }

    static func start() throws { try require(sodium_init() >= 0, "libsodium does not start") }

    /// For the Authorization header of a device.
    public func token(of device: String) -> String { "\(token).\(device)" }

    /// What the server calls a record.
    public func recordName(_ id: String) -> Data {
        var name = [UInt8](repeating: 0, count: 16)
        let id = Array(id.utf8)
        crypto_generichash(&name, 16, id, UInt64(id.count), nameKey, 32)
        return Data(name)
    }

    public func photoName(_ id: String) -> Data { recordName("photo:\(id)") }

    public func sealRecord(_ name: Data, version: Int, _ json: String, nonce: Data? = nil) -> Data {
        Self.seal(recordKey, Self.recordData(name, version), Self.padded(json), nonce)
    }

    public func openRecord(_ name: Data, version: Int, _ sealed: Data) throws -> String {
        try Self.text(Self.open(recordKey, Self.recordData(name, version), sealed))
    }

    /// What a device tells the others about itself.
    func sealDevice(_ id: String, _ json: String, nonce: Data? = nil) -> Data { Self.seal(recordKey, Self.deviceData(id), Self.padded(json), nonce) }
    func openDevice(_ id: String, _ sealed: Data) throws -> String { try Self.text(Self.open(recordKey, Self.deviceData(id), sealed)) }

    /// With spaces up to the next multiple of 256 bytes.
    private static func padded(_ json: String) -> [UInt8] {
        let text = Array(json.utf8)
        return text + [UInt8](repeating: 0x20, count: (block - text.count % block) % block)
    }

    private static func text(_ plain: [UInt8]) throws -> String {
        guard var text = String(validating: plain, as: UTF8.self) else { throw CoreError("not text") }
        while text.last == " " { text.removeLast() }
        return text
    }

    public func sealPhoto(_ name: Data, _ jpeg: Data, nonce: Data? = nil) -> Data { Self.seal(photoKey, Self.photoData(name), Array(jpeg), nonce) }
    public func openPhoto(_ name: Data, _ sealed: Data) throws -> Data { Data(try Self.open(photoKey, Self.photoData(name), sealed)) }

    private static func recordData(_ name: Data, _ version: Int) -> [UInt8] {
        Array("rjp-rec-v1".utf8) + name + (0..<4).reversed().map { UInt8(truncatingIfNeeded: version >> ($0 * 8)) }
    }
    private static func deviceData(_ id: String) -> [UInt8] { Array("rjp-dev-v1".utf8) + (bytes(hex: id) ?? Data()) }
    private static func photoData(_ name: Data) -> [UInt8] { Array("rjp-pic-v1".utf8) + name }

    static func seal(_ key: [UInt8], _ data: [UInt8], _ plain: [UInt8], _ given: Data?) -> Data {
        var nonce = given.map(Array.init) ?? [UInt8](repeating: 0, count: nonce)
        if given == nil { randombytes_buf(&nonce, nonce.count) }
        var sealed = [UInt8](repeating: 0, count: plain.count + tag)
        crypto_aead_xchacha20poly1305_ietf_encrypt(&sealed, nil, plain, UInt64(plain.count), data, UInt64(data.count), nil, nonce, key)
        return Data([format] + nonce + sealed)
    }

    static func open(_ key: [UInt8], _ data: [UInt8], _ sealed: Data) throws -> [UInt8] {
        let bytes = Array(sealed)
        guard bytes.count >= 1 + nonce + tag, bytes[0] == format else { throw CoreError("unknown format") }
        let (nonce, body) = (Array(bytes[1..<(1 + nonce)]), Array(bytes[(1 + nonce)...]))
        // One extra byte, so that an empty text has a place too.
        var plain = [UInt8](repeating: 0, count: body.count - tag + 1)
        guard crypto_aead_xchacha20poly1305_ietf_decrypt(&plain, nil, nil, body, UInt64(body.count), data, UInt64(data.count), nonce, key) == 0 else {
            throw CoreError("changed, or made with another code")
        }
        plain.removeLast()
        return plain
    }

    static func bytes(hex: String) -> Data? {
        let digits = Array(hex.utf8)
        guard digits.count.isMultiple(of: 2) else { return nil }
        var out = Data()
        for i in stride(from: 0, to: digits.count, by: 2) {
            guard let high = Character(UnicodeScalar(digits[i])).hexDigitValue, let low = Character(UnicodeScalar(digits[i + 1])).hexDigitValue else { return nil }
            out.append(UInt8(high << 4 | low))
        }
        return out
    }
}
