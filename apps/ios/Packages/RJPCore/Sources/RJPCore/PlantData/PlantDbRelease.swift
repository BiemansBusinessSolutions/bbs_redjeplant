import Foundation

/// The fields of a signed plant-DB manifest.json that the app relies on.
public struct PlantDbManifest: Hashable, Sendable {
    public var schemaVersion: String
    public var dataVersion: String
    public var speciesCount: Int
    public var size: Int
    public var sha384: String
}

public struct PlantDbVerificationError: Error, CustomStringConvertible { public let description: String }

/// Verifies a plant-DB release the same way data/pipeline/verify.sh does: first the ML-DSA-65 signature over the exact bytes
/// of manifest.json (FIPS 204, pure mode, empty context, as OpenSSL `pkeyutl -rawin` makes it), then the database's size and
/// SHA-384 against the manifest. Fails closed.
public struct PlantDbVerifier: Sendable {
    /// SubjectPublicKeyInfo up to the key itself: id-ml-dsa-65 (2.16.840.1.101.3.4.3.18) and a bit string of 1952 bytes.
    static let prefix: [UInt8] = [
        0x30, 0x82, 0x07, 0xb2, 0x30, 0x0b, 0x06, 0x09, 0x60, 0x86, 0x48, 0x01, 0x65, 0x03, 0x04, 0x03, 0x12, 0x03, 0x82, 0x07, 0xa1, 0x00,
    ]
    private let key: Data

    public init(publicKeyPem: String) throws {
        let base64 = publicKeyPem.split(whereSeparator: \.isNewline).filter { !$0.hasPrefix("-----") }.joined()
        guard let der = Data(base64Encoded: base64), der.count == Self.prefix.count + 1952, der.starts(with: Self.prefix) else {
            throw CoreError("not an ML-DSA-65 public key")
        }
        key = Data(der.dropFirst(Self.prefix.count))
    }

    /// Checks the signature and returns the parsed manifest.
    public func verifyManifest(_ json: Data, signature: Data) throws -> PlantDbManifest {
        guard try mldsa65IsValid(signature: signature, for: json, key: key) else {
            throw PlantDbVerificationError(description: "plant DB manifest signature is invalid")
        }
        let m = try JSON.parse(json)
        let file = try m.need("file", \.string)
        guard file == "plant.db" else { throw PlantDbVerificationError(description: "manifest names \(file), not plant.db") }
        return PlantDbManifest(
            schemaVersion: try m.need("schema_version") { $0.string ?? $0.int.map(String.init) }, dataVersion: try m.need("data_version", \.string),
            speciesCount: try m.need("species_count", \.int), size: try m.need("size", \.int), sha384: try m.need("sha384", \.string),
        )
    }

    /// Checks the database file against a verified manifest.
    public func verifyDatabase(_ manifest: PlantDbManifest, _ file: URL) throws {
        let found = try sha384(of: file)
        guard found.size == manifest.size else {
            throw PlantDbVerificationError(description: "plant DB size \(found.size) does not match the manifest (\(manifest.size))")
        }
        guard found.hex == manifest.sha384 else { throw PlantDbVerificationError(description: "plant DB SHA-384 does not match the manifest") }
    }
}
