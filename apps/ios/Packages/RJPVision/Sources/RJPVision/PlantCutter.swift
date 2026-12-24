import Foundation
import RJPCore

/// Finds the plant in a photo, on the phone itself (shared/cutout/README.md). The models are only in memory while they work.
public actor PlantCutter {
    /// What the model remembers of a photo, so that every tap on it is quick.
    public struct Seen: Sendable {
        let embedding: Tensor
        let width: Int
        let height: Int
    }

    private struct Point { let x: Double, y: Double, label: Int }
    private struct Config: Decodable {
        let side: Int
        let prompts: [[[Double]]]
    }

    private let folder: URL
    private var config: Config?

    /// The folder with model.json, encoder.onnx and decoder.onnx.
    public init(folder: URL) { self.folder = folder }

    private func read() throws -> Config {
        if let config { return config }
        let read = try JSONDecoder().decode(Config.self, from: Data(contentsOf: folder.appending(path: "model.json")))
        config = read
        return read
    }

    /// The long side that a photo must have for `look`.
    public var side: Int { get throws { try read().side } }

    /// `photo` is scaled so that its long side is `side`.
    public func look(_ photo: Pixels) throws -> Seen {
        var rgb = [Float]()
        rgb.reserveCapacity(photo.width * photo.height * 3)
        for i in stride(from: 0, to: photo.bytes.count, by: 4) {
            for channel in 0..<3 { rgb.append(Float(photo.bytes[i + channel])) }
        }
        let out = try OnnxModel(folder.appending(path: "encoder.onnx"))
            .run(["input_image": Tensor(rgb, [photo.height, photo.width, 3])], outputs: ["image_embeddings"])
        return Seen(embedding: out[0], width: photo.width, height: photo.height)
    }

    /// The plant, or nil when the model does not find one.
    public func cut(_ seen: Seen) throws -> Data? {
        let prompts = try read().prompts.map { $0.map { Point(x: $0[0], y: $0[1], label: Int($0[2])) } }
        return try Cutout.best(masks(seen, prompts))
    }

    /// The cut-out after a tap on the photo, at fractions of its width and height; nil when there is nothing to add or take away.
    public func tap(_ seen: Seen, _ cutout: Data, x: Double, y: Double) throws -> Data? {
        let area = try Cutout.part(masks(seen, [[Point(x: x, y: y, label: 1)]]), x: x, y: y)
        return area.map { Cutout.tapped(cutout, $0, x: x, y: y) }
    }

    private func masks(_ seen: Seen, _ prompts: [[Point]]) throws -> [Mask] {
        let decoder = try OnnxModel(folder.appending(path: "decoder.onnx"))
        let side = try Double(read().side)
        let width = max(1, Int((Double(seen.width) * 256 / side).rounded()))
        let height = max(1, Int((Double(seen.height) * 256 / side).rounded()))
        return try prompts.flatMap { prompt in
            // The model wants an empty point when there is no box.
            let points = prompt.contains { $0.label == 2 } ? prompt : prompt + [Point(x: 0, y: 0, label: -1)]
            let out = try decoder.run(
                [
                    "image_embeddings": seen.embedding,
                    "point_coords": Tensor(points.flatMap { [Float($0.x * Double(seen.width)), Float($0.y * Double(seen.height))] }, [1, points.count, 2]),
                    "point_labels": Tensor(points.map { Float($0.label) }, [1, points.count]),
                    "mask_input": Tensor([Float](repeating: 0, count: 256 * 256), [1, 1, 256, 256]),
                    "has_mask_input": Tensor([0], [1]),
                ],
                outputs: ["iou_predictions", "low_res_masks"],
            )
            let (iou, all) = (out[0].values, out[1].values)
            return iou.indices.map { i in
                var logits = [Float]()
                logits.reserveCapacity(width * height)
                for y in 0..<height { logits += all[((i * 256 + y) * 256)..<((i * 256 + y) * 256 + width)] }
                return Mask(width: width, height: height, logits: logits, iou: iou[i])
            }
        }
    }
}
