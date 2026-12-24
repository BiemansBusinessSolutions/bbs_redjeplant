import Foundation
import Synchronization

/// One step of an outline; every curve is a cubic one.
public enum PathStep: Hashable, Sendable {
    case move(Double, Double)
    case line(Double, Double)
    case curve(Double, Double, Double, Double, Double, Double)
    case close
}

/// x' = a x + c y + tx, y' = b x + d y + ty: the fields of CoreGraphics' CGAffineTransform.
public struct Matrix: Hashable, Sendable {
    public var a = 1.0, b = 0.0, c = 0.0, d = 1.0, tx = 0.0, ty = 0.0
    public static let identity = Matrix()

    /// First `self`, then `outer`.
    func inside(_ outer: Matrix) -> Matrix {
        Matrix(
            a: a * outer.a + b * outer.c, b: a * outer.b + b * outer.d, c: c * outer.a + d * outer.c, d: c * outer.b + d * outer.d,
            tx: tx * outer.a + ty * outer.c + outer.tx, ty: tx * outer.b + ty * outer.d + outer.ty,
        )
    }
}

public enum SvgColour: Hashable, Sendable {
    /// The colour of the text around the drawing.
    case ink
    /// Each from 0 to 1.
    case rgb(Double, Double, Double, alpha: Double)
}

public struct SvgStroke: Hashable, Sendable {
    public let colour: SvgColour
    public let width: Double
    public let round: Bool
    public let dash: [Double]
}

/// A part of the drawing that others are cut by, with where it stands.
public struct SvgOutline: Hashable, Sendable {
    public let path: [PathStep]
    public let matrix: Matrix
}

/// One shape to paint, on top of the ones before it.
public struct SvgShape: Hashable, Sendable {
    public let path: [PathStep]
    public let matrix: Matrix
    public let fill: SvgColour?
    public let stroke: SvgStroke?
    /// It only shows inside all of these,
    public let clips: [SvgOutline]
    /// and outside each of these.
    public let holes: [SvgOutline]
}

/// Reads the SVG that the plant drawings and the icons are made of. Only what those use: paths, ellipses, circles,
/// rectangles, groups and `use`, with transforms, clip paths and masks that cut holes. Not a general SVG reader.
public enum Svg {
    /// The shapes of a drawing, from the back to the front.
    public static func shapes(_ drawing: Drawing) throws -> [SvgShape] {
        var painter = Painter(defs: try Dictionary(uniqueKeysWithValues: drawing.defs.map { ($0.id, try part($0.svg)) }))
        for node in try Parser(drawing.body).all() { try painter.draw(node, fill: nil, matrix: .identity, clips: []) }
        return painter.shapes
    }

    /// The shapes of a text without parts.
    public static func shapes(_ svg: String) throws -> [SvgShape] {
        var painter = Painter(defs: [:])
        for node in try Parser(svg).all() { try painter.draw(node, fill: nil, matrix: .identity, clips: []) }
        return painter.shapes
    }

    // Leaves and flowers are the same text in every drawing of a species, whatever its droop: read them once.
    private static let parts = Mutex<[String: [Node]]>([:])

    private static func part(_ svg: String) throws -> [Node] {
        if let known = parts.withLock({ $0[svg] }) { return known }
        let nodes = try Parser(svg).all()
        parts.withLock {
            if $0.count > 1500 { $0.removeAll() }
            $0[svg] = nodes
        }
        return nodes
    }

    private struct Node: Sendable {
        let tag: String
        let attributes: [String: String]
        let children: [Node]
        let path: [PathStep]?
        let matrix: Matrix

        init(tag: String, attributes: [String: String], children: [Node]) throws {
            (self.tag, self.attributes, self.children) = (tag, attributes, children)
            matrix = try attributes["transform"].map(Svg.matrix) ?? .identity
            func number(_ name: String) -> Double { attributes[name].flatMap(Double.init) ?? 0 }
            switch tag {
            case "path": path = try Svg.path(attributes["d"] ?? "")
            case "ellipse": path = Svg.ellipse(number("cx"), number("cy"), number("rx"), number("ry"))
            case "circle": path = Svg.ellipse(number("cx"), number("cy"), number("r"), number("r"))
            case "rect": path = Svg.rect(number("x"), number("y"), number("width"), number("height"), number("rx"))
            case "g", "use", "clipPath", "mask": path = nil
            default: throw CoreError("svg: <\(tag)>")
            }
        }
    }

    private struct Painter {
        let defs: [String: [Node]]
        /// Clip paths and masks stand next to the shapes that use them.
        var cuts: [String: Node] = [:]
        var shapes: [SvgShape] = []

        init(defs: [String: [Node]]) { self.defs = defs }

        mutating func draw(_ node: Node, fill: String?, matrix: Matrix, clips: [SvgOutline]) throws {
            let here = node.matrix.inside(matrix)
            switch node.tag {
            case "clipPath", "mask":
                cuts[node.attributes["id"] ?? ""] = node
            case "g", "use":
                var clips = clips
                if let clip = node.attributes["clip-path"] {
                    guard let first = try cut(clip).children.first, let path = first.path else { throw CoreError("svg: empty clip path") }
                    clips.append(SvgOutline(path: path, matrix: first.matrix.inside(here)))
                }
                let children = node.tag == "g" ? node.children : defs[String(node.attributes["href"]?.dropFirst() ?? "")]
                guard let children else { throw CoreError("svg: nothing to use") }
                for child in children { try draw(child, fill: node.tag == "g" ? node.attributes["fill"] ?? fill : fill, matrix: here, clips: clips) }
            default:
                guard let path = node.path else { throw CoreError("svg: <\(node.tag)>") }
                // The first shape of a mask is all white; the others cut holes.
                let holes = try node.attributes["mask"].map { try cut($0).children.dropFirst().map { SvgOutline(path: $0.path ?? [], matrix: $0.matrix.inside(here)) } }
                let paint = node.attributes["fill"] ?? fill ?? "#000000"
                shapes.append(SvgShape(
                    path: path, matrix: here, fill: paint == "none" ? nil : try colour(paint),
                    stroke: try node.attributes["stroke"].flatMap { $0 == "none" ? nil : $0 }.map {
                        SvgStroke(
                            colour: try colour($0), width: node.attributes["stroke-width"].flatMap(Double.init) ?? 1,
                            round: node.attributes["stroke-linecap"] == "round", dash: numbers(node.attributes["stroke-dasharray"] ?? ""),
                        )
                    },
                    clips: clips, holes: holes ?? [],
                ))
            }
        }

        private func cut(_ reference: String) throws -> Node {
            guard let node = cuts[String(reference.dropFirst("url(#".count).dropLast())] else { throw CoreError("svg: no \(reference)") }
            return node
        }
    }

    /// `#abc`, `#aabbcc`, `rgb(1 2 3 / 0.5)` or `currentColor`.
    public static func colour(_ text: String) throws -> SvgColour {
        if text == "currentColor" { return .ink }
        if text.hasPrefix("#") {
            let digits = text.dropFirst()
            let hex = digits.count == 3 ? digits.map { "\($0)\($0)" }.joined() : String(digits)
            if hex.count == 6, let value = Int(hex, radix: 16) {
                return .rgb(Double(value >> 16) / 255, Double(value >> 8 & 255) / 255, Double(value & 255) / 255, alpha: 1)
            }
        }
        let parts = numbers(text)
        guard text.hasPrefix("rgb"), parts.count >= 3 else { throw CoreError("svg: colour \(text)") }
        return .rgb(parts[0] / 255, parts[1] / 255, parts[2] / 255, alpha: parts.count > 3 ? parts[3] : 1)
    }

    private static func matrix(_ text: String) throws -> Matrix {
        var out = Matrix.identity
        // The last step works on the shape first.
        for step in text.split(separator: ")") {
            let parts = step.split(separator: "(")
            guard parts.count == 2 else { throw CoreError("svg: transform \(text)") }
            let v = numbers(String(parts[1]))
            let next: Matrix
            switch (parts[0].trimmingCharacters(in: .whitespaces), v.count) {
            case ("translate", 1...2): next = Matrix(tx: v[0], ty: v.count > 1 ? v[1] : 0)
            case ("scale", 1...2): next = Matrix(a: v[0], d: v.count > 1 ? v[1] : v[0])
            case ("rotate", 1): next = turn(v[0])
            case ("rotate", 3): next = Matrix(tx: -v[1], ty: -v[2]).inside(turn(v[0])).inside(Matrix(tx: v[1], ty: v[2]))
            default: throw CoreError("svg: transform \(text)")
            }
            out = next.inside(out)
        }
        return out
    }

    private static func turn(_ degrees: Double) -> Matrix {
        let r = degrees * .pi / 180
        return Matrix(a: cos(r), b: sin(r), c: -sin(r), d: cos(r))
    }

    /// The numbers in a text, whatever stands between them.
    static func numbers(_ text: String) -> [Double] {
        var scanner = NumberScanner(text)
        var out: [Double] = []
        while let value = scanner.next() { out.append(value) }
        return out
    }

    private static func ellipse(_ cx: Double, _ cy: Double, _ rx: Double, _ ry: Double) -> [PathStep] {
        let k = 0.5522847498307936
        return [
            .move(cx + rx, cy),
            .curve(cx + rx, cy + k * ry, cx + k * rx, cy + ry, cx, cy + ry), .curve(cx - k * rx, cy + ry, cx - rx, cy + k * ry, cx - rx, cy),
            .curve(cx - rx, cy - k * ry, cx - k * rx, cy - ry, cx, cy - ry), .curve(cx + k * rx, cy - ry, cx + rx, cy - k * ry, cx + rx, cy), .close,
        ]
    }

    private static func rect(_ x: Double, _ y: Double, _ width: Double, _ height: Double, _ radius: Double) -> [PathStep] {
        let (right, bottom) = (x + width, y + height)
        let r = min(radius, width / 2, height / 2)
        guard r > 0 else { return [.move(x, y), .line(right, y), .line(right, bottom), .line(x, bottom), .close] }
        let k = r * (1 - 0.5522847498307936)
        return [
            .move(x + r, y), .line(right - r, y), .curve(right - k, y, right, y + k, right, y + r), .line(right, bottom - r),
            .curve(right, bottom - k, right - k, bottom, right - r, bottom), .line(x + r, bottom), .curve(x + k, bottom, x, bottom - k, x, bottom - r),
            .line(x, y + r), .curve(x, y + k, x + k, y, x + r, y), .close,
        ]
    }

    /// Reads the `d` of a path.
    public static func path(_ d: String) throws -> [PathStep] {
        var scanner = NumberScanner(d)
        var out: [PathStep] = []
        var (x, y, startX, startY) = (0.0, 0.0, 0.0, 0.0)
        /// The last control point, for S and T.
        var (cx, cy) = (0.0, 0.0)
        var command: UInt8 = 0
        var before: UInt8 = 0
        func upper(_ c: UInt8) -> UInt8 { c & 0xDF }

        while true {
            if let next = scanner.command() { command = next } else if scanner.done { break } else if upper(command) == UInt8(ascii: "Z") || command == 0 {
                throw CoreError("svg: path \(d.prefix(60))")
            } else if upper(command) == UInt8(ascii: "M") {
                // More points after a move are lines.
                command = command == UInt8(ascii: "M") ? UInt8(ascii: "L") : UInt8(ascii: "l")
            }
            let relative = command >= UInt8(ascii: "a")
            func values(_ count: Int) throws -> [Double] {
                try (0..<count).map { _ in
                    guard let value = scanner.next() else { throw CoreError("svg: path \(d.prefix(60))") }
                    return value
                }
            }
            let (ox, oy) = relative ? (x, y) : (0, 0)
            switch upper(command) {
            case UInt8(ascii: "M"):
                let v = try values(2)
                (x, y) = (ox + v[0], oy + v[1])
                (startX, startY) = (x, y)
                out.append(.move(x, y))
            case UInt8(ascii: "L"):
                let v = try values(2)
                (x, y) = (ox + v[0], oy + v[1])
                out.append(.line(x, y))
            case UInt8(ascii: "H"):
                x = ox + (try values(1))[0]
                out.append(.line(x, y))
            case UInt8(ascii: "V"):
                y = oy + (try values(1))[0]
                out.append(.line(x, y))
            case UInt8(ascii: "C"), UInt8(ascii: "S"):
                let smooth = upper(command) == UInt8(ascii: "S")
                var v = try values(smooth ? 4 : 6)
                for i in v.indices { v[i] += i % 2 == 0 ? ox : oy }
                if smooth {
                    let follows = [UInt8(ascii: "C"), UInt8(ascii: "S")].contains(upper(before))
                    v = [follows ? 2 * x - cx : x, follows ? 2 * y - cy : y] + v
                }
                out.append(.curve(v[0], v[1], v[2], v[3], v[4], v[5]))
                (cx, cy, x, y) = (v[2], v[3], v[4], v[5])
            case UInt8(ascii: "Q"), UInt8(ascii: "T"):
                let smooth = upper(command) == UInt8(ascii: "T")
                var v = try values(smooth ? 2 : 4)
                for i in v.indices { v[i] += i % 2 == 0 ? ox : oy }
                if smooth {
                    let follows = [UInt8(ascii: "Q"), UInt8(ascii: "T")].contains(upper(before))
                    v = [follows ? 2 * x - cx : x, follows ? 2 * y - cy : y] + v
                }
                (cx, cy) = (v[0], v[1])
                out.append(.curve(x + (cx - x) * 2 / 3, y + (cy - y) * 2 / 3, v[2] + (cx - v[2]) * 2 / 3, v[3] + (cy - v[3]) * 2 / 3, v[2], v[3]))
                (x, y) = (v[2], v[3])
            case UInt8(ascii: "A"):
                let v = try values(3)
                guard let large = scanner.flag(), let sweep = scanner.flag() else { throw CoreError("svg: arc \(d.prefix(60))") }
                let end = try values(2)
                let (ex, ey) = (ox + end[0], oy + end[1])
                out += arc(from: (x, y), radii: (v[0], v[1]), turned: v[2], large: large, sweep: sweep, to: (ex, ey))
                (x, y) = (ex, ey)
            case UInt8(ascii: "Z"):
                out.append(.close)
                (x, y) = (startX, startY)
            default:
                throw CoreError("svg: path command \(command)")
            }
            before = command
        }
        return out
    }

    /// An arc as curves of at most a quarter turn (SVG 2, appendix B.2.4).
    private static func arc(from: (Double, Double), radii: (Double, Double), turned: Double, large: Bool, sweep: Bool, to: (Double, Double)) -> [PathStep] {
        var (rx, ry) = (abs(radii.0), abs(radii.1))
        if from == to { return [] }
        if rx == 0 || ry == 0 { return [.line(to.0, to.1)] }
        let phi = turned * .pi / 180
        let (cosP, sinP) = (cos(phi), sin(phi))
        let (dx, dy) = ((from.0 - to.0) / 2, (from.1 - to.1) / 2)
        let (x1, y1) = (cosP * dx + sinP * dy, -sinP * dx + cosP * dy)
        let size = x1 * x1 / (rx * rx) + y1 * y1 / (ry * ry)
        if size > 1 { (rx, ry) = (rx * size.squareRoot(), ry * size.squareRoot()) }
        let below = rx * rx * y1 * y1 + ry * ry * x1 * x1
        let factor = max(0, (rx * rx * ry * ry - below) / below).squareRoot() * (large == sweep ? -1 : 1)
        let (cx1, cy1) = (factor * rx * y1 / ry, -factor * ry * x1 / rx)
        let (cx, cy) = (cosP * cx1 - sinP * cy1 + (from.0 + to.0) / 2, sinP * cx1 + cosP * cy1 + (from.1 + to.1) / 2)
        let start = atan2((y1 - cy1) / ry, (x1 - cx1) / rx)
        var sweepBy = atan2((-y1 - cy1) / ry, (-x1 - cx1) / rx) - start
        if sweep && sweepBy < 0 { sweepBy += 2 * .pi } else if !sweep && sweepBy > 0 { sweepBy -= 2 * .pi }
        let count = max(1, Int((abs(sweepBy) / (.pi / 2) - 1e-9).rounded(.up)))
        let step = sweepBy / Double(count)
        let k = 4.0 / 3 * tan(step / 4)
        func point(_ px: Double, _ py: Double) -> (Double, Double) { (cx + cosP * rx * px - sinP * ry * py, cy + sinP * rx * px + cosP * ry * py) }
        return (0..<count).map { i in
            let (a, b) = (start + Double(i) * step, start + Double(i + 1) * step)
            let c1 = point(cos(a) - k * sin(a), sin(a) + k * cos(a))
            let c2 = point(cos(b) + k * sin(b), sin(b) - k * cos(b))
            let end = i == count - 1 ? to : point(cos(b), sin(b))
            return .curve(c1.0, c1.1, c2.0, c2.1, end.0, end.1)
        }
    }

    /// Reads the tags; the text has no entities, comments or character data.
    private struct Parser {
        private let bytes: [UInt8]
        private var i = 0

        init(_ svg: String) { bytes = Array(svg.utf8) }

        func all() throws -> [Node] {
            var parser = self
            let nodes = try parser.nodes()
            guard parser.i == bytes.count else { throw CoreError("svg: something after the end") }
            return nodes
        }

        private mutating func nodes() throws -> [Node] {
            var out: [Node] = []
            while i < bytes.count, !(bytes[i] == UInt8(ascii: "<") && i + 1 < bytes.count && bytes[i + 1] == UInt8(ascii: "/")) { out.append(try node()) }
            return out
        }

        private mutating func until(_ stop: UInt8, from: Int) throws -> Int {
            guard let end = bytes[from...].firstIndex(of: stop) else { throw CoreError("svg: a tag without an end") }
            return end
        }

        private mutating func node() throws -> Node {
            guard bytes[i] == UInt8(ascii: "<") else { throw CoreError("svg: no tag at \(i)") }
            i += 1
            let start = i
            while i < bytes.count, bytes[i] | 0x20 >= UInt8(ascii: "a"), bytes[i] | 0x20 <= UInt8(ascii: "z") { i += 1 }
            let tag = String(decoding: bytes[start..<i], as: UTF8.self)
            var attributes: [String: String] = [:]
            while i < bytes.count, bytes[i] == UInt8(ascii: " ") {
                if i + 1 < bytes.count, bytes[i + 1] == UInt8(ascii: "/") { i += 1; break }
                let equals = try until(UInt8(ascii: "="), from: i)
                guard equals + 2 < bytes.count else { throw CoreError("svg: an attribute without a value") }
                let close = try until(UInt8(ascii: "\""), from: equals + 2)
                attributes[String(decoding: bytes[(i + 1)..<equals], as: UTF8.self)] = String(decoding: bytes[(equals + 2)..<close], as: UTF8.self)
                i = close + 1
            }
            guard i < bytes.count else { throw CoreError("svg: a tag without an end") }
            if bytes[i] == UInt8(ascii: "/") {
                i += 2
                return try Node(tag: tag, attributes: attributes, children: [])
            }
            i += 1
            let children = try nodes()
            i = try until(UInt8(ascii: ">"), from: i) + 1
            return try Node(tag: tag, attributes: attributes, children: children)
        }
    }
}

/// Reads numbers the way SVG writes them: `1-2.5.3` is 1, -2.5 and 0.3.
private struct NumberScanner {
    private let bytes: [UInt8]
    private var i = 0

    init(_ text: String) { bytes = Array(text.utf8) }

    private mutating func skip() { while i < bytes.count, bytes[i] == 0x20 || bytes[i] == UInt8(ascii: ",") || bytes[i] == 0x0A { i += 1 } }

    var done: Bool {
        var copy = self
        copy.skip()
        return copy.i >= bytes.count
    }

    mutating func command() -> UInt8? {
        skip()
        guard i < bytes.count, (65...90).contains(bytes[i]) || (97...122).contains(bytes[i]) else { return nil }
        defer { i += 1 }
        return bytes[i]
    }

    /// The flags of an arc are one digit, and may stand against the next number.
    mutating func flag() -> Bool? {
        skip()
        guard i < bytes.count, bytes[i] == UInt8(ascii: "0") || bytes[i] == UInt8(ascii: "1") else { return nil }
        defer { i += 1 }
        return bytes[i] == UInt8(ascii: "1")
    }

    /// The next number; whatever is in front of it is skipped.
    mutating func next() -> Double? {
        func digit(_ at: Int) -> Bool { at < bytes.count && (48...57).contains(bytes[at]) }
        while i < bytes.count, !digit(i), !(bytes[i] == UInt8(ascii: ".") && digit(i + 1)),
              !(bytes[i] == UInt8(ascii: "-") && (digit(i + 1) || (i + 1 < bytes.count && bytes[i + 1] == UInt8(ascii: "."))))  { i += 1 }
        guard i < bytes.count else { return nil }
        let start = i
        if bytes[i] == UInt8(ascii: "-") { i += 1 }
        while digit(i) { i += 1 }
        if i < bytes.count, bytes[i] == UInt8(ascii: ".") {
            i += 1
            while digit(i) { i += 1 }
        }
        if i < bytes.count, bytes[i] | 0x20 == UInt8(ascii: "e"), digit(i + 1) || (i + 1 < bytes.count && bytes[i + 1] == UInt8(ascii: "-") && digit(i + 2)) {
            i += 2
            while digit(i) { i += 1 }
        }
        return Double(String(decoding: bytes[start..<i], as: UTF8.self))
    }
}
