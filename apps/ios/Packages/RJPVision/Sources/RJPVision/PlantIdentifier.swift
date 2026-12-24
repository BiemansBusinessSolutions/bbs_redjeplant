import Foundation
import RJPCore

/// Finds the plants that look most like a photo, on the phone itself (ADR 0017). The model and the plants' vectors come with
/// the app (scripts/fetch-id-model.sh). The model is only in memory while it works.
public actor PlantIdentifier {
    /// Large enough to resize well to what the model sees, and to show on the screen: the short side of the photo.
    public static let photoSide = 640

    private struct Parts {
        let model: URL
        let input: PhotoInput
        let matcher: PlantMatcher
    }

    private let folder: URL
    private var read: Parts?

    /// The folder with model.json, preprocess.json, species.json, text_vectors.npy and the model.
    public init(folder: URL) { self.folder = folder }

    private func parts() throws -> Parts {
        if let read { return read }
        func file(_ name: String) throws -> Data { try Data(contentsOf: folder.appending(path: name)) }
        let config = try file("model.json")
        let input = try PhotoInput.parse(file("preprocess.json"))
        guard let name = try JSON.parse(config).object?["model"]?.string else { throw CoreError("model.json names no model") }
        let parts = Parts(
            model: folder.appending(path: name), input: input,
            matcher: try PlantMatcher(config: config, species: file("species.json"), vectors: file("text_vectors.npy"), logitScale: input.logitScale),
        )
        read = parts
        return parts
    }

    /// The scientific names of the plants that the model knows.
    public var species: [String] { get throws { try parts().matcher.species } }

    public func identify(_ photo: Pixels) throws -> Matches {
        let parts = try parts()
        let size = parts.input.size
        let pixels = Tensor(parts.input.tensor(photo.bytes, width: photo.width, height: photo.height), [1, 3, size, size])
        try Task.checkCancellation()
        let embedding = try OnnxModel(parts.model).run([parts.input.input: pixels], outputs: ["embedding"])
        return try parts.matcher.match(embedding[0].values)
    }
}
