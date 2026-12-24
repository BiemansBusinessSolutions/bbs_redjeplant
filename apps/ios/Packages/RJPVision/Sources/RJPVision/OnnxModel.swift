import COnnxRuntime
import Foundation
import RJPCore

/// Numbers with their shape, in or out of a model.
struct Tensor: Sendable {
    let values: [Float]
    let shape: [Int]
    init(_ values: [Float], _ shape: [Int]) { (self.values, self.shape) = (values, shape) }
}

/// A model, in memory for as long as this object lives.
final class OnnxModel {
    private let model: OpaquePointer

    init(_ file: URL) throws {
        var opened: OpaquePointer?
        try Self.check(rjp_model_open(file.path, &opened))
        guard let opened else { throw CoreError("no model") }
        model = opened
    }

    deinit { rjp_model_close(model) }

    func run(_ inputs: [String: Tensor], outputs names: [String]) throws -> [Tensor] {
        // The names and the numbers stay in memory until the model is done with them.
        var held: [UnsafeMutableRawPointer] = []
        defer { held.forEach { $0.deallocate() } }
        func tensor(_ name: String, _ tensor: Tensor?) -> rjp_tensor {
            let text = name.utf8CString
            let chars = UnsafeMutableBufferPointer<CChar>.allocate(capacity: text.count)
            _ = chars.initialize(from: text)
            held.append(UnsafeMutableRawPointer(chars.baseAddress!))
            var out = rjp_tensor()
            out.name = UnsafePointer(chars.baseAddress!)
            guard let tensor else { return out }
            let values = UnsafeMutableBufferPointer<Float>.allocate(capacity: max(1, tensor.values.count))
            _ = values.initialize(from: tensor.values)
            held.append(UnsafeMutableRawPointer(values.baseAddress!))
            out.values = values.baseAddress
            out.count = tensor.values.count
            out.rank = tensor.shape.count
            withUnsafeMutableBytes(of: &out.shape) { bytes in
                let shape = bytes.bindMemory(to: Int64.self)
                for (i, size) in tensor.shape.enumerated() { shape[i] = Int64(size) }
            }
            return out
        }
        let ins = inputs.map { tensor($0.key, $0.value) }
        var outs = names.map { tensor($0, nil) }
        try Self.check(rjp_model_run(model, ins, ins.count, &outs, outs.count))
        return outs.map { out in
            defer { rjp_free(out.values) }
            let shape = withUnsafeBytes(of: out.shape) { $0.bindMemory(to: Int64.self).prefix(out.rank).map(Int.init) }
            return Tensor(Array(UnsafeBufferPointer(start: out.values, count: out.count)), shape)
        }
    }

    private static func check(_ error: UnsafeMutablePointer<CChar>?) throws {
        guard let error else { return }
        defer { rjp_free(error) }
        throw CoreError("model: \(String(cString: error))")
    }
}
