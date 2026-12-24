#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation

func hex(_ bytes: some Sequence<UInt8>) -> String { bytes.map { pad(Int($0), 2, radix: 16) }.joined() }

func sha256(_ data: Data) -> [UInt8] { Array(SHA256.hash(data: data)) }
func sha256Hex(_ data: Data) -> String { hex(sha256(data)) }
func sha1(_ data: Data) -> [UInt8] { Array(Insecure.SHA1.hash(data: data)) }

/// The size and the SHA-384 of a file, read piece by piece.
func sha384(of file: URL) throws -> (size: Int, hex: String) {
    let handle = try FileHandle(forReadingFrom: file)
    defer { try? handle.close() }
    var hash = SHA384()
    var size = 0
    while let piece = try handle.read(upToCount: 256 * 1024), !piece.isEmpty {
        hash.update(data: piece)
        size += piece.count
    }
    return (size, hex(hash.finalize()))
}

func mldsa65IsValid(signature: Data, for message: Data, key: Data) throws -> Bool {
    try MLDSA65.PublicKey(rawRepresentation: key).isValidSignature(signature, for: message)
}
