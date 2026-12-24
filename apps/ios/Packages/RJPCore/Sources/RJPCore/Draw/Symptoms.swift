import Foundation

private let yellow = "#EFCB3A"
private let brown = "#9A5B2E"
private let wood = "#8A5A3C"
private let grey = "#A9A49A"

/// Symptoms that change the drawing; the names are those of the plant DB. The others (spots, pests, something else) have no
/// drawing of their own.
public enum DrawnSymptom: String, CaseIterable, Sendable {
    case yellowLeaves = "yellow_leaves"
    case drooping
    case brownLeaves = "brown_leaves"
    case dullLeaves = "dull_leaves"
    case smallLeaves = "small_leaves"
    case leafDrop = "leaf_drop"

    /// How far the plant hangs.
    public var droop: Double { self == .drooping ? 1 : 0 }
    /// Its size next to a healthy one.
    public var growth: Double { self == .smallLeaves ? 0.75 : 1 }
}

extension Recipe {
    /// The recipe of a plant with this symptom, for the tiles of the plant check. A port of apps/web/src/lib/draw/symptoms.ts;
    /// the vectors in shared/conformance/drawings/ keep the two identical.
    public func with(_ symptom: DrawnSymptom) -> Recipe {
        Recipe(layers.filter { symptom != .leafDrop || !isGone($0) }.map { layer in
            var changed = layer
            changed.change(symptom)
            return changed
        })
    }

    /// A bare plant has no flowers left either. Its crown becomes branches from the pot, which replace the trunk.
    private func isGone(_ layer: Layer) -> Bool {
        layer.grow == "spray" || layer.grow == "centre" || (layer.grow == "trunk" && layers.contains { $0.grow == "crown" })
    }
}

/// See-through patterns (rgb with an alpha) keep their colour: they take on that of the leaf below.
private func mix(_ a: String, _ b: String, _ t: Double) -> String {
    guard a.hasPrefix("#") else { return a }
    return "#" + zip(channels(a), channels(b)).map { from, to in
        pad(Int((from * (1 - t) + to * t + 0.5).rounded(.down)), 2, radix: 16).uppercased()
    }.joined()
}

/// Red, green and blue of "#RRGGBB".
func channels(_ hex: String) -> [Double] {
    let value = Int(hex.dropFirst(), radix: 16) ?? 0
    return [value >> 16, value >> 8 & 0xff, value & 0xff].map(Double.init)
}

extension Layer {
    fileprivate mutating func change(_ symptom: DrawnSymptom) {
        var changed = fields
        changed.change(grow, leaf != nil, symptom)
        self = Layer(changed)
    }
}

extension [String: JSON] {
    private func number(_ name: String) -> Double { self[name]?.double ?? 0 }

    /// Six leaves in a row, so that every other one can differ whatever the number of colours was.
    private mutating func recolour(_ grow: String, _ change: (String, Int) -> String) {
        func six(_ colours: JSON) -> JSON {
            guard let all = colours.strings, !all.isEmpty else { return colours }
            return .array((0..<6).map { .string(change(all[$0 % all.count], $0)) })
        }
        if var leaf = self["leaf"]?.array {
            leaf[1] = six(leaf[1])
            self["leaf"] = .array(leaf)
        }
        if let colours = self["colours"] { self["colours"] = six(colours) }
        // A cactus has no leaves: the plant itself changes, always, and not every other one.
        if grow == "cactus", let colour = self["colour"]?.string { self["colour"] = .string(change(colour, 1)) }
    }

    private mutating func scale(_ factors: [String: Double]) {
        for (name, factor) in factors where self[name] != nil { self[name] = .number(number(name) * factor) }
    }

    fileprivate mutating func change(_ grow: String, _ hasLeaf: Bool, _ symptom: DrawnSymptom) {
        let part = grow == "cactus" ? 0.6 : 1
        switch symptom {
        case .yellowLeaves: recolour(grow) { c, i in i % 2 == 1 ? mix(c, yellow, part) : c }
        case .drooping: break
        case .brownLeaves:
            if hasLeaf {
                // Leaves made of several parts have no edge to colour, so some are brown all over.
                recolour(grow) { c, i in i % 3 == 1 ? brown : c }
                self["leaf"] = .array((self["leaf"]?.array ?? []).prefix(2) + [.string("edge"), .string(brown)])
            } else if grow == "blades" {
                self["edge"] = .string(brown)
            } else {
                recolour(grow) { c, i in i % 2 == 1 ? mix(c, brown, part) : c }
            }
        case .dullLeaves:
            func dull(_ c: JSON) -> JSON { c.string.map { .string(mix($0, grey, 0.62)) } ?? c }
            recolour(grow) { c, _ in mix(c, grey, 0.62) }
            if var leaf = self["leaf"]?.array, leaf.count > 3 {
                leaf[3] = dull(leaf[3])
                self["leaf"] = .array(leaf)
            }
            if let back = self["back"] { self["back"] = dull(back) }
        case .smallLeaves:
            if grow == "trunk" || grow == "centre" { break }
            scale(self["colours"] != nil ? ["length": 0.6, "width": 0.6] : ["size": 0.5, "height": 0.72])
        case .leafDrop:
            switch grow {
            case "crown":
                self = [
                    "leaf": self["leaf"] ?? .null, "grow": .string("branches"), "count": .number(6),
                    "height": .number(306 - number("y") + number("ry") * 0.8), "spread": .number(34),
                    "size": self["size"] ?? .null, "per": .number(1), "stem": .string(wood), "width": .number(6),
                ]
            case "climb": scale(["gap": 3])
            case "rosette": self["rings"] = .number(1)
            case "branches": self["per"] = .number(1)
            default: if hasLeaf || self["colours"] != nil { self["count"] = .number(2) }
            }
            self["flower"] = nil
        }
    }
}
