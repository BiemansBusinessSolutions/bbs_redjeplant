import Foundation

public struct Match: Hashable, Sendable {
    public let scientificName: String
    public let similarity: Float
    public let probability: Float
}

/// The most similar plants, best first. `sure`: the first may be presented as the probable one.
public struct Matches: Sendable {
    public let best: [Match]
    public let sure: Bool
}

/// Compares a photo's embedding with every plant (shared/identification/README.md).
public struct PlantMatcher: Sendable {
    public let species: [String]
    private let vectors: [Float]
    private let logitScale: Float
    private let sureProbability: Float
    private let sureSimilarity: Float
    private let dim: Int

    init(species: [String], vectors: [Float], logitScale: Float, sureProbability: Float, sureSimilarity: Float) throws {
        dim = species.isEmpty ? 0 : vectors.count / species.count
        try require(dim > 0 && dim * species.count == vectors.count, "\(vectors.count) numbers for \(species.count) plants")
        (self.species, self.vectors, self.logitScale) = (species, vectors, logitScale)
        (self.sureProbability, self.sureSimilarity) = (sureProbability, sureSimilarity)
    }

    /// `config` is shared/identification/model.json; `species` and `vectors` are files of the model's release.
    public init(config: Data, species: Data, vectors: Data, logitScale: Float) throws {
        let sure = try JSON.parse(config).need("sure") { $0 }
        try self.init(
            species: JSONDecoder().decode([String].self, from: species), vectors: Self.halfFloats(vectors), logitScale: logitScale,
            sureProbability: Float(sure.need("probability", \.double)), sureSimilarity: Float(sure.need("similarity", \.double)),
        )
    }

    public func match(_ embedding: [Float], count: Int = 5) throws -> Matches {
        try require(embedding.count == dim, "embedding of \(embedding.count), expected \(dim)")
        let similarity = species.indices.map { row in
            var sum: Float = 0
            for i in 0..<dim { sum += vectors[row * dim + i] * embedding[i] }
            return sum
        }
        try require(similarity.allSatisfy(\.isFinite), "the model gave no usable answer")
        let top = similarity.max()!
        let weight = similarity.map { exp(Double(($0 - top) * logitScale)) }
        let total = weight.reduce(0, +)
        let best = similarity.indices.sorted { similarity[$0] > similarity[$1] }.prefix(count)
            .map { Match(scientificName: species[$0], similarity: similarity[$0], probability: Float(weight[$0] / total)) }
        return Matches(best: best, sure: best[0].probability >= sureProbability && best[0].similarity >= sureSimilarity)
    }

    /// The numbers of a NumPy .npy file (version 1) of little-endian half floats, row by row.
    static func halfFloats(_ npy: Data) throws -> [Float] {
        let bytes = [UInt8](npy)
        try require(bytes.count > 10 && Array(bytes[1..<6]) == Array("NUMPY".utf8) && bytes[6] == 1, "not a .npy file (version 1)")
        let data = 10 + Int(bytes[8]) + Int(bytes[9]) << 8
        try require(data <= bytes.count, "a .npy file that was cut off")
        let header = String(decoding: bytes[10..<data], as: UTF8.self)
        try require(header.contains("'<f2'") && header.contains("'fortran_order': False"), "unexpected .npy layout: \(header)")
        return stride(from: data, to: bytes.count - 1, by: 2).map { half(UInt16(bytes[$0]) | UInt16(bytes[$0 + 1]) << 8) }
    }

    /// By hand, because Swift has no Float16 on a Mac with an Intel processor.
    private static func half(_ bits: UInt16) -> Float {
        let sign: Float = bits & 0x8000 != 0 ? -1 : 1
        let exponent = Int(bits >> 10) & 0x1f
        let fraction = Float(bits & 0x3ff)
        switch exponent {
        case 0: return sign * Float(sign: .plus, exponent: -24, significand: 1) * fraction
        case 31: return fraction == 0 ? sign * .infinity : .nan
        default: return sign * Float(sign: .plus, exponent: exponent - 25, significand: 1) * (1024 + fraction)
        }
    }
}
