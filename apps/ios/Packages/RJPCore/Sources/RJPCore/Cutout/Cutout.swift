import Foundation

/// One mask of the model: positive on the plant, row by row. `iou` is how good the model thinks it is.
public struct Mask: Sendable {
    let width: Int
    let height: Int
    let logits: [Float]
    let iou: Float
    public init(width: Int, height: Int, logits: [Float], iou: Float) { (self.width, self.height, self.logits, self.iou) = (width, height, logits, iou) }
}

/// The box around what is visible, as fractions of the photo.
public struct CutoutBox: Hashable, Sendable {
    public let left: Double
    public let top: Double
    public let right: Double
    public let bottom: Double
}

/// Which part of a photo is the plant: from the numbers of the model to 256 x 256 bits (shared/cutout/README.md). The site does
/// the same (lib/cutout/mask.ts); shared/conformance/cutout/ compares both.
public enum Cutout {
    public static let side = 256
    public static let bytes = side * side / 8

    private struct Area {
        let width: Int
        let height: Int
        let on: [Bool]
        var share: Double { Double(on.count { $0 }) / Double(on.count) }
        var inverse: Area { Area(width: width, height: height, on: on.map { !$0 }) }
    }

    private static func isOn(_ bits: [UInt8], _ x: Int, _ y: Int) -> Bool { bits[(y * side + x) >> 3] & (0x80 >> UInt8(x & 7)) != 0 }

    /// The plant, of all masks of all prompts; nil when there is none to be found.
    public static func best(_ masks: [Mask]) -> Data? {
        highest(masks) { mask, smoothed in
            let area = filled(withoutSmall(Area(width: mask.width, height: mask.height, on: smoothed.map { $0 > 1 })) { 0.05 * Double($0) })
            return (area, score(smoothed, area, mask.iou))
        }
    }

    /// What belongs to the point (fractions of the photo), of the masks for that point.
    public static func part(_ masks: [Mask], x: Double, y: Double) -> Data? {
        highest(masks) { mask, smoothed in
            let labels = areas(Area(width: mask.width, height: mask.height, on: smoothed.map { $0 > 0.5 })).labels
            let label = labels[min(mask.height - 1, Int(y * Double(mask.height))) * mask.width + min(mask.width - 1, Int(x * Double(mask.width)))]
            if label == 0 { return nil }
            let area = filled(Area(width: mask.width, height: mask.height, on: labels.map { $0 == label }))
            return (area, sure(smoothed, 1.5) + 0.3 * Double(mask.iou) + 0.2 * min(1, 4 * area.share))
        }
    }

    /// Adds the part that was tapped, or takes it away when that point was in the cut-out.
    public static func tapped(_ cutout: Data, _ area: Data, x: Double, y: Double) -> Data {
        let (was, part) = ([UInt8](cutout), [UInt8](area))
        func at(_ value: Double) -> Int { min(side - 1, Int(value * Double(side))) }
        if !isOn(was, at(x), at(y)) { return Data(zip(was, part).map { $0 | $1 }) }
        func on(_ px: Int, _ py: Int) -> Bool { px >= 0 && px < side && py >= 0 && py < side && isOn(part, px, py) }
        var left = was
        for py in 0..<side {
            for px in 0..<side where on(px, py) || on(px - 1, py) || on(px + 1, py) || on(px, py - 1) || on(px, py + 1) {
                left[(py * side + px) >> 3] &= ~(0x80 >> UInt8(px & 7))
            }
        }
        return Data(left)
    }

    /// How visible each pixel is, 0 to 255, with a soft edge.
    public static func alpha(_ cutout: Data) -> [UInt8] {
        let bits = [UInt8](cutout)
        let on = (0..<side * side).map { isOn(bits, $0 % side, $0 / side) ? Float(1) : 0 }
        return smooth(on, side, side).map { UInt8(min(255, max(0, ($0 - 0.35) / 0.4 * 255))) }
    }

    public static func box(_ cutout: Data) -> CutoutBox {
        let bits = [UInt8](cutout)
        var (left, top, right, bottom) = (side, side, 0, 0)
        for y in 0..<side {
            for x in 0..<side where isOn(bits, x, y) {
                (left, top, right, bottom) = (min(left, x), min(top, y), max(right, x + 1), max(bottom, y + 1))
            }
        }
        if right == 0 { return CutoutBox(left: 0, top: 0, right: 1, bottom: 1) }
        let s = Double(side)
        return CutoutBox(left: Double(left) / s, top: Double(top) / s, right: Double(right) / s, bottom: Double(bottom) / s)
    }

    private static func highest(_ masks: [Mask], _ judge: (Mask, [Float]) -> (area: Area, value: Double)?) -> Data? {
        var best: (area: Area, value: Double)?
        for mask in masks {
            if let found = judge(mask, smooth(mask.logits, mask.width, mask.height)), best == nil || found.value > best!.value { best = found }
        }
        guard let best else { return nil }
        let bits = stretched(best.area)
        return bits.contains { $0 != 0 } ? Data(bits) : nil
    }

    private static func smooth(_ from: [Float], _ width: Int, _ height: Int) -> [Float] {
        func blur(_ from: [Float], _ length: Int, _ step: Int, _ lines: Int, _ lineStep: Int) -> [Float] {
            var to = [Float](repeating: 0, count: from.count)
            for line in 0..<lines {
                func at(_ i: Int) -> Float { from[line * lineStep + min(length - 1, max(0, i)) * step] }
                for i in 0..<length {
                    let near: Float = at(i - 2) + 4 * at(i - 1) + 6 * at(i)
                    to[line * lineStep + i * step] = (near + 4 * at(i + 1) + at(i + 2)) / 16
                }
            }
            return to
        }
        return blur(blur(from, width, 1, height, width), height, width, width, 1)
    }

    /// Numbers the areas of pixels that touch by a side, from 1, with the size of each.
    private static func areas(_ area: Area) -> (labels: [Int], sizes: [Int]) {
        let (width, height, on) = (area.width, area.height, area.on)
        var labels = [Int](repeating: 0, count: on.count)
        var sizes = [0]
        var todo: [Int] = []
        for start in on.indices where on[start] && labels[start] == 0 {
            let label = sizes.count
            var size = 0
            func visit(_ i: Int) {
                if on[i], labels[i] == 0 {
                    labels[i] = label
                    todo.append(i)
                }
            }
            visit(start)
            while let i = todo.popLast() {
                size += 1
                if i % width > 0 { visit(i - 1) }
                if i % width < width - 1 { visit(i + 1) }
                if i >= width { visit(i - width) }
                if i < width * (height - 1) { visit(i + width) }
            }
            sizes.append(size)
        }
        return (labels, sizes)
    }

    private static func withoutSmall(_ area: Area, _ least: (_ largest: Int) -> Double) -> Area {
        let (labels, sizes) = areas(area)
        let min = least(sizes.max()!)
        return Area(width: area.width, height: area.height, on: labels.indices.map { area.on[$0] && Double(sizes[labels[$0]]) >= min })
    }

    private static func filled(_ area: Area) -> Area { withoutSmall(area.inverse) { _ in 25 }.inverse }

    /// How little the area depends on where the border is drawn.
    private static func sure(_ smoothed: [Float], _ margin: Float) -> Double {
        Double(smoothed.count { $0 > margin }) / Double(max(1, smoothed.count { $0 > -margin }))
    }

    private static func score(_ smoothed: [Float], _ area: Area, _ iou: Float) -> Double {
        let top = Double((0..<area.width).count { area.on[$0] }) / Double(area.width)
        let onSides = (0..<area.height).map { y in [y * area.width, (y + 1) * area.width - 1].count { area.on[$0] } }.reduce(0, +)
        let edges = top + Double(onSides) / Double(area.height)
        let share = area.share
        let size = 0.3 * min(share, 0.4) - (share < 0.1 || share > 0.75 ? 0.6 : 0)
        return sure(smoothed, 2) + 0.5 * Double(iou) - 0.2 * edges + size
    }

    private static func stretched(_ area: Area) -> [UInt8] {
        var bits = [UInt8](repeating: 0, count: bytes)
        for y in 0..<side {
            for x in 0..<side where area.on[y * area.height / side * area.width + x * area.width / side] { bits[(y * side + x) >> 3] |= 0x80 >> UInt8(x & 7) }
        }
        return bits
    }
}
