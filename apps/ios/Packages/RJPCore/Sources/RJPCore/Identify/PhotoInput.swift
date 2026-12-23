import Foundation

/// What the model expects of a photo: preprocess.json of its release (shared/identification/README.md).
public struct PhotoInput: Decodable, Sendable {
    /// The name of the model's input.
    public let input: String
    public let size: Int
    let mean: [Float]
    let std: [Float]
    public let logitScale: Float

    enum CodingKeys: String, CodingKey { case input, size, mean, std, logitScale = "logit_scale" }

    init(input: String, size: Int, mean: [Float], std: [Float], logitScale: Float) {
        (self.input, self.size, self.mean, self.std, self.logitScale) = (input, size, mean, std, logitScale)
    }

    public static func parse(_ json: Data) throws -> PhotoInput {
        let read = try JSONDecoder().decode(PhotoInput.self, from: json)
        try require(read.mean.count == 3 && read.std.count == 3 && read.size > 0, "bad preprocess.json")
        return read
    }

    private struct Weights {
        let first: Int
        let factors: [Float]
    }

    /// The model's input, channel by channel, for a photo of `width` by `height` pixels (red, green, blue and a fourth byte
    /// that is not used, row by row): the centre square, resized like Pillow's antialiased BICUBIC.
    public func tensor(_ pixels: [UInt8], width: Int, height: Int) -> [Float] {
        let side = min(width, height)
        let (left, top) = ((width - side) / 2, (height - side) / 2)
        let weights = Self.weights(from: side, to: size)
        var out = [Float](repeating: 0, count: 3 * size * size)
        var rows = [Float](repeating: 0, count: side * size)
        for channel in 0..<3 {
            // First every row to its new width, then every column to its new height.
            for y in 0..<side {
                let from = ((top + y) * width + left) * 4 + channel
                for x in 0..<size {
                    let w = weights[x]
                    var sum: Float = 0
                    for i in w.factors.indices { sum += w.factors[i] * Float(pixels[from + (w.first + i) * 4]) }
                    rows[y * size + x] = Self.byte(sum)
                }
            }
            for y in 0..<size {
                let w = weights[y]
                for x in 0..<size {
                    var sum: Float = 0
                    for i in w.factors.indices { sum += w.factors[i] * rows[(w.first + i) * size + x] }
                    out[(channel * size + y) * size + x] = (Self.byte(sum) / 255 - mean[channel]) / std[channel]
                }
            }
        }
        return out
    }

    /// Pillow rounds to whole colour values after each direction.
    private static func byte(_ v: Float) -> Float { min(255, max(0, (v + 0.5).rounded(.down))) }

    /// Which source pixels each target pixel is made of; the filter widens when the photo shrinks.
    private static func weights(from: Int, to: Int) -> [Weights] {
        let scale = Double(from) / Double(to)
        let stretch = max(scale, 1)
        let support = 2 * stretch
        return (0..<to).map { target in
            let centre = (Double(target) + 0.5) * scale
            let first = max(Int(centre - support + 0.5), 0)
            let last = min(Int(centre + support + 0.5), from)
            let raw = (first..<last).map { bicubic((Double($0) + 0.5 - centre) / stretch) }
            let total = raw.reduce(0, +)
            return Weights(first: first, factors: raw.map { Float($0 / total) })
        }
    }

    private static func bicubic(_ at: Double) -> Double {
        let x = abs(at)
        if x < 1 { return (1.5 * x - 2.5) * x * x + 1 }
        if x < 2 { return ((-0.5 * x + 2.5) * x - 4) * x + 2 }
        return 0
    }
}
