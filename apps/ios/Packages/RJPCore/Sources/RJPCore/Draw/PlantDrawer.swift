import Foundation

/// A place on the drawing, in its own units (300 by 400).
public struct Spot: Hashable, Sendable {
    public var x: Double
    public var y: Double
    init(_ x: Double, _ y: Double) { (self.x, self.y) = (x, y) }
}

/// Places on the drawing for the facts to point at.
public struct PlantSpots: Hashable, Sendable {
    public let leafLeft: Spot
    public let leafRight: Spot
    public let lowLeft: Spot
    public let potLeft: Spot
    public let potRight: Spot
}

/// A drawn plant of 300 by 400 as flat SVG. `defs` are the leaves and flowers by id, the same text for every droop. The legs
/// stand apart, so that they can swing while the rest stands still: `seat` is where they are, or nil when they are not in a
/// pot now.
public struct Drawing: Sendable {
    public let defs: [(id: String, svg: String)]
    let plant: String
    let legs: String
    let front: String
    public let seat: Seat?

    /// The same text as the web app's drawPlant: the inside of an `<svg viewBox="0 0 300 400">`.
    public var svg: String { "<defs>\(defs.map { "<g id=\"\($0.id)\">\($0.svg)</g>" }.joined())</defs>\(body)" }

    /// The drawing without its `defs`.
    public var body: String { plant + legs + front }

    public var withoutLegs: Drawing { Drawing(defs: defs, plant: plant, legs: "", front: front, seat: seat) }
}

extension Recipe {
    /// `droop` is 0 for a well watered plant and 1 for one that hangs over the edge of its pot. Its face is sad then, and also
    /// when something else is wrong with it (`sad`). `moment` is what happens to it now.
    public func draw(droop: Double = 0, pot: Pot = Pot("#FF5A36", 0), sad: Bool = false, moment: ActMoment? = nil) -> Drawing {
        PlantDrawer(layers, droop: droop * (moment?.thirstLeft ?? 1)).draw(pot, scale: scale, sad: sad, moment: moment)
    }

    public var spots: PlantSpots { PlantDrawer(layers, droop: 0).spots() }
}

/// From 0 for black to 255 for white.
private func brightness(_ colour: String) -> Double {
    let c = channels(colour)
    return Double(299 * c[0] + 587 * c[1] + 114 * c[2]) / 1000
}

/// The colour of what stands on this pot. Without a choice, or when it would not show, another one than the face has.
public func decorationColour(_ pot: String, _ chosen: String? = nil) -> String {
    if let chosen, chosen != pot { return chosen }
    let light = brightness(pot)
    return light < 128 ? "#FFC933" : light < 190 ? "#F3E3C8" : "#FF5A36"
}

/// -1, 0 or 1.
func sign(_ v: Double) -> Double { v > 0 ? 1 : v < 0 ? -1 : 0 }

/// Draws a whole plant: a pot, and one or more layers of growth in it. A port of apps/web/src/lib/draw/plant.ts that writes the
/// same SVG text; keep the two in step (shared/drawings/README.md).
final class PlantDrawer {
    /// The middle.
    static let x = 150.0
    private var x: Double { Self.x }

    private struct Point {
        let x: Double
        let y: Double
        var a: Double
    }

    private var defs: [(id: String, svg: String)] = []
    private var part = 0
    private let droop: Double
    private let hanging: Bool
    private let empty: Bool
    /// Where the plant leaves the pot.
    private let rim: Double
    private var out = ""
    private var over = ""

    /// How far the drawing reaches: sideways from the middle, and up from the bottom.
    private var side = 0.0
    private var top = 400.0

    /// Where leaves are, for the lines that point at them.
    private var greens: [Spot] = []

    init(_ layers: [Layer], droop: Double) {
        self.droop = droop
        empty = layers.isEmpty
        hanging = layers.contains { $0.grow == "trail" }
        rim = hanging ? 306 - 118 : 306
        for layer in layers {
            switch layer.grow {
            case "stalks": stalks(layer)
            case "branches": branches(layer)
            case "blades": blades(layer)
            case "fronds": fronds(layer)
            case "crown": crown(layer)
            case "trunk": trunk(layer)
            case "trail": trail(layer)
            case "climb": climb(layer)
            case "rosette": rosette(layer)
            case "spray": spray(layer)
            case "centre": centre(layer)
            case "cactus": cactus(layer)
            default: preconditionFailure("unknown way of growing \(layer.grow)")
            }
        }
    }

    func fit() -> Double { min(1, min(146 / side, (rim - 6) / max(1, rim - top))) }

    /// A pot of one size, and where the plant is in it.
    private struct PotShape {
        let markup: String
        let y: Double
        let middle: Double
        let unit: Double
        let size: Double
    }

    private var usual: Double { hanging ? 72 : 90 }

    private func shape(_ pot: Pot, _ potScale: Double, _ scale: Double) -> PotShape {
        let w = (hanging ? 92 : 112) * potScale
        let h = usual * potScale
        let y = rim + usual - h
        let c = pot.colour
        let body: String
        switch pot.shape {
        case 1: body = "<path d=\"M\(n(x - w / 2)) \(n(y))h\(n(w))v\(n(h * 0.45))a\(n(w / 2)) \(n(h * 0.55)) 0 0 1 \(n(-w)) 0z\" fill=\"\(c)\"/>"
        case 2: body = "<rect x=\"\(n(x - w / 2))\" y=\"\(n(y))\" width=\"\(n(w))\" height=\"\(n(h))\" rx=\"7\" fill=\"\(c)\"/>"
        case 3:
            body = "<path d=\"M\(n(x - w * 0.42)) \(n(y))h\(n(w * 0.84))c\(n(w * 0.22)) \(n(h * 0.35)) \(n(w * 0.12)) \(n(h * 0.8)) \(n(-w * 0.14)) \(n(h))"
                + "h\(n(-w * 0.56))c\(n(-w * 0.26)) \(n(-h * 0.2)) \(n(-w * 0.36)) \(n(-h * 0.65)) \(n(-w * 0.14)) \(n(-h))z\" fill=\"\(c)\"/>"
        default: body = "<path d=\"M\(n(x - w / 2)) \(n(y + 6 * potScale))h\(n(w))l\(n(-w * 0.13)) \(n(h - 6 * potScale))h\(n(-w * 0.74))z\" fill=\"\(c)\"/>"
        }
        let edge = pot.shape != 0 ? "" :
            "<rect x=\"\(n(x - w * 0.55))\" y=\"\(n(y - 2 * potScale))\" width=\"\(n(w * 1.1))\" height=\"\(n(19 * potScale))\" rx=\"4\" fill=\"\(c)\"/>"
        let middle = y + h * (pot.shape == 0 ? 0.6 : pot.shape == 1 ? 0.42 : 0.52)
        let picture = pot.decoration.map {
            "<clipPath id=\"ppot\">\(body)</clipPath><g clip-path=\"url(#ppot)\"><g transform=\"translate(150 \(n(middle)))scale(\(n3(w / 112)))\">"
                + "\(decoration($0, decorationColour(c, pot.decorationColour)))</g></g>"
        } ?? ""
        // A larger pot starts higher, which leaves less room above it.
        return PotShape(markup: body + edge + picture, y: y, middle: middle, unit: w / 112, size: scale * min(pot.growth, (y - 6) / (rim - 6)))
    }

    func draw(_ pot: Pot, scale: Double, sad: Bool, moment: ActMoment?) -> Drawing {
        let ink = brightness(pot.colour) < 128 ? "#FFF3E0" : "#2A1240"
        let bottom = rim + usual
        let now = moment?.pose
        let lift = now?.lift ?? 0
        let first = shape(pot, pot.scale, scale)
        let second = now.map { $0.renewed || $0.settled != 0 } == true ? shape(pot, pot.scale * Act.newPot, scale) : first
        func mix(_ a: Double, _ b: Double) -> Double { a + (b - a) * (now?.settled ?? 0) }
        let y = mix(first.y, second.y)
        let unit = mix(first.unit, second.unit)
        let size = mix(first.size, second.size)
        // In the air the plant swings around its roots, face and all.
        let turned = lift != 0 ? "<g transform=\"translate(0 \(n(-(lift * 104))))rotate(\(n(now?.swing ?? 0)) 150 \(n(y)))\">" : ""
        func inAir(_ inner: String) -> String { !turned.isEmpty && !inner.isEmpty ? "\(turned)\(inner)</g>" : inner }
        var pose = "scale(\(n3(size)))"
        if let now, now.lean != 0 || now.stretch != 1 { pose = "rotate(\(n(now.lean)))scale(\(n3(size * (2 - now.stretch))) \(n3(size * now.stretch)))" }
        func sized(_ inner: String) -> String {
            inner.isEmpty ? "" : inAir("<g class=\"growth\"><g transform=\"translate(150 \(n(y)))\(pose)translate(-150 \(raw(-rim)))\">\(inner)</g></g>")
        }
        let thePot = now?.renewed == true ? second : first
        let shown = now?.pot ?? 1
        let potPath = shown == 1 ? thePot.markup : shown > 0
            ? "<g transform=\"translate(150 \(n(bottom)))scale(\(n3(shown)))translate(-150 \(n(-bottom)))\">\(thePot.markup)</g>" : ""
        var soil = ""
        if let now, lift != 0 {
            soil = inAir("\(Seat(y: y + 48 * unit, apart: 17 * unit, size: unit).legs(now.legs))<g transform=\"translate(150 \(n(y)))scale(\(n3(unit)))\">\(roots)</g>")
        }
        let seat = empty || lift != 0 ? nil : Seat(y: y + usual * 0.79 * (unit / (hanging ? 92.0 / 112 : 1)), apart: 29 * unit, size: unit)
        // On the roots the face sits a little higher than on the pot.
        let low = mix(first.middle, second.middle)
        let faceY = low + (y + 22 * unit - low) * lift
        let mood = now?.mood ?? (sad || droop > 0.2 ? .sad : .smile)
        let look = inAir(
            "<g class=\"face\" transform=\"translate(150 \(n(faceY)))scale(\(n3(unit)))\">\(face(mood, lift > 0.5 ? "#FFF3E0" : ink, now?.lookX ?? 0, now?.lookY ?? 0))</g>",
        )
        var stool = ""
        if hanging {
            let (seat, legs) = (raw(rim + usual + 4), raw(rim + usual + 6))
            stool = "<path d=\"M\(raw(x - 48)) \(seat)H\(raw(x + 48))M\(raw(x - 34)) \(legs)L\(raw(x - 46)) 396M\(raw(x + 34)) \(legs)L\(raw(x + 46)) 396\""
                + " stroke=\"currentColor\" stroke-width=\"8\" stroke-linecap=\"round\" fill=\"none\"/>"
        }
        let scene = moment?.around(place(top: y, face: faceY, unit: unit, size: size)) ?? ""
        return Drawing(
            defs: defs, plant: "\(stool)\(sized(out))\(soil)\(potPath)\(sized(over))", legs: seat?.legs(now?.legs ?? .rest, out: now?.out ?? 1) ?? "",
            front: look + scene, seat: seat,
        )
    }

    /// Where things are for what happens around the plant.
    private func place(top: Double, face: Double, unit: Double, size: Double) -> Place {
        let all = greens.isEmpty ? [Spot(x - 26, rim - 58), Spot(x + 26, rim - 40)] : greens
        let leaves = all.map { Spot(x + ($0.x - x) * size, top + ($0.y - rim) * size) }
        // The outermost leaves in four directions, away from each other.
        var ends: [Spot] = []
        for angle in [-52.0, 52, -16, 16] {
            func far(_ p: Spot) -> Double { (p.x - x) * sin(rad(angle)) - (p.y - top) * cos(rad(angle)) }
            let free = leaves.filter { q in ends.allSatisfy { abs($0.x - q.x) > 24 } }
            if let one = free.first { ends.append(free.dropFirst().reduce(one) { far($1) > far($0) ? $1 : $0 }) }
        }
        return Place(top: top, face: face, size: unit, leaves: leaves, ends: ends.sorted { $0.x < $1.x })
    }

    /// What stands on a pot of 112 wide, around its face.
    private func decoration(_ kind: String, _ colour: String) -> String {
        switch kind {
        case "heart": return strewn("M0 20C-26 2 -20 -16 -9 -16C-3 -16 0 -11 0 -8C0 -11 3 -16 9 -16C20 -16 26 2 0 20z", colour)
        case "star":
            return strewn(
                "M0 -21L5.3 -7.3L20 -6.5L8.6 2.8L12.3 17L0 9L-12.3 17L-8.6 2.8L-20 -6.5L-5.3 -7.3z", colour,
                " stroke=\"\(colour)\" stroke-width=\"3\" stroke-linejoin=\"round\"",
            )
        case "dots":
            return [(-44, -26), (-22, -26), (0, -26), (22, -26), (44, -26), (-38, -9), (38, -9), (-38, 11), (38, 11), (-11, 31), (11, 31)]
                .map { "<circle cx=\"\($0.0)\" cy=\"\($0.1)\" r=\"5\" fill=\"\(colour)\"/>" }.joined()
        case "stripes": return "<path d=\"M-64 -24H64M-64 31H64\" stroke=\"\(colour)\" stroke-width=\"7\" stroke-linecap=\"round\" fill=\"none\"/>"
        case "zigzag":
            let (high, low) = (String(repeating: "l12 -12l12 12", count: 6), String(repeating: "l12 -10l12 10", count: 6))
            return "<path d=\"M-72 -18\(high)M-72 36\(low)\" stroke=\"\(colour)\" stroke-width=\"5\" stroke-linejoin=\"round\" fill=\"none\"/>"
        default: preconditionFailure("unknown decoration \(kind)")
        }
    }

    /// Large ones beside the face, small ones above it.
    private func strewn(_ d: String, _ colour: String, _ extra: String = "") -> String {
        [(-37, -4, -14, "0.56"), (37, -4, 14, "0.56"), (-20, -26, 8, "0.42"), (20, -26, -8, "0.42"), (0, -29, 0, "0.32")].map { x, y, turn, size in
            "<path d=\"\(d)\" transform=\"translate(\(x) \(y))rotate(\(turn))scale(\(size))\" fill=\"\(colour)\"\(extra)/>"
        }.joined()
    }

    /// A leaf high on the left, one on the right, one low on the left; and the pot.
    func spots() -> PlantSpots {
        let scale = fit()
        let all = greens.isEmpty ? [Spot(x - 26, rim - 58), Spot(x + 26, rim - 40)] : greens
        let seen = all.map { Spot(x + ($0.x - x) * scale, rim + ($0.y - rim) * scale) }
        func best(_ score: (Spot) -> Double) -> Spot { seen.dropFirst().reduce(seen[0]) { score($1) > score($0) ? $1 : $0 } }
        let pot: Double = hanging ? 36 : 44
        return PlantSpots(
            leafLeft: best { -$0.x * 0.7 - $0.y - ($0.x > x ? 60 : 0) },
            leafRight: best { $0.x * 0.7 - $0.y - ($0.x < x ? 60 : 0) },
            lowLeft: best { -abs($0.x - (x - 45)) - abs($0.y - (rim - 70)) },
            potLeft: Spot(x - pot, rim + 34),
            potRight: Spot(x + pot, rim + 34),
        )
    }

    // MARK: Parts

    private func define(_ name: String, _ make: (String) -> String) -> String {
        let id = "p\(name)"
        if !defs.contains(where: { $0.id == id }) { defs.append((id, make("\(id)c"))) }
        return id
    }

    private func leaves(_ l: Leaf) -> (Int) -> String {
        let k = part
        part += 1
        return { [unowned self] i in
            let c = i % l.colours.count
            return define("l\(k)-\(c)") { leaf(l.shape, l.colours[c], l.patternColour ?? "rgb(255 255 255/.3)", l.pattern, $0) }
        }
    }

    private func leaves(of layer: Layer) -> (Int) -> String {
        guard let leaf = layer.leaf else { preconditionFailure("\(layer.grow) without a leaf") }
        return leaves(leaf)
    }

    private func bloom(_ f: Flower) -> () -> String {
        let k = part
        part += 1
        return { [unowned self] in define("f\(k)") { _ in flower(f.shape, f.a, f.b, f.c) } }
    }

    private func bloom(of layer: Layer) -> () -> String {
        guard let flower = layer.flower else { preconditionFailure("\(layer.grow) without a flower") }
        return bloom(flower)
    }

    private func reach(_ x: Double, _ y: Double) {
        side = max(side, abs(x - self.x))
        top = min(top, y)
    }

    private func place(_ id: String, _ x: Double, _ y: Double, _ r: Double, _ s: Double) -> String {
        let (dx, dy) = (sin(rad(r)), cos(rad(r)))
        reach(x + dx * 92 * s, y - dy * 92 * s)
        greens.append(Spot(x + dx * 45 * s, y - dy * 45 * s))
        return "<use href=\"#\(id)\" transform=\"translate(\(n(x)) \(n(y)))rotate(\(n(r)))scale(\(n2(s)))\"/>"
    }

    /// A bent line: starts at an angle from upright and keeps bending outwards.
    private func spine(_ x0: Double, _ y0: Double, _ angle: Double, _ length: Double, _ bend: Double, _ steps: Int = 10) -> [Point] {
        var (x, y) = (x0, y0)
        var points = [Point(x: x, y: y, a: angle)]
        for i in 0..<steps {
            let a = angle + bend * pow(Double(i + 1) / Double(steps), 1.4)
            x += (sin(rad(a)) * length) / Double(steps)
            y -= (cos(rad(a)) * length) / Double(steps)
            points.append(Point(x: x, y: y, a: a))
        }
        return points
    }

    private func polyline(_ points: [Point]) -> String {
        points.enumerated().map { "\($0 > 0 ? "L" : "M")\(n($1.x)) \(n($1.y))" }.joined()
    }

    /// A leaf-shaped ribbon around a spine.
    private func ribbon(_ points: [Point], _ width: Double, _ blunt: Bool = false, _ scale: Double = 1) -> String {
        func side(_ s: Double) -> [String] {
            points.enumerated().map { i, p in
                let t = Double(i) / Double(points.count - 1)
                let form = blunt ? min(1, (0.55 + t) * min(1, (1 - t) * 4 + 0.35)) : (0.55 + 1.6 * t) * (1 - pow(t, 2.2))
                let w = (width / 2) * scale * form
                return "\(n(p.x + s * cos(rad(p.a)) * w)) \(n(p.y + s * sin(rad(p.a)) * w))"
            }
        }
        return "M\(side(-1).joined(separator: "L"))L\(side(1).reversed().joined(separator: "L"))z"
    }

    private func stroke(_ d: String, _ colour: String, _ width: Double, join: Bool = false) -> String {
        "<path d=\"\(d)\" fill=\"none\" stroke=\"\(colour)\" stroke-width=\"\(raw(width))\" stroke-linecap=\"round\"\(join ? " stroke-linejoin=\"round\"" : "")/>"
    }

    /// -1 to 1 for the i-th of `count`.
    private func across(_ i: Int, _ count: Int, alone: Double = 0) -> Double { count == 1 ? alone : (2 * Double(i)) / Double(count - 1) - 1 }

    /// The order from the edges to the middle, so that the middle lies on top.
    private func fromTheEdges(_ count: Int, alone: Double = 0) -> [(u: Double, i: Int)] {
        sorted((0..<count).map { (across($0, count, alone: alone), $0) }) { -abs($0.u) }
    }

    /// Sorted by `key`; equal ones keep their order.
    private func sorted(_ all: [(u: Double, i: Int)], _ key: ((u: Double, i: Int)) -> Double) -> [(u: Double, i: Int)] {
        all.enumerated().sorted { (key($0.element), $0.offset) < (key($1.element), $1.offset) }.map(\.element)
    }

    private func outwards(_ u: Double, middle: Double = 1) -> Double { u == 0 ? middle : sign(u) }

    // MARK: Ways of growing

    /// Leaves that each stand on their own stalk, straight from the pot.
    private func stalks(_ layer: Layer) {
        let leaf = layer.leaf.map(leaves)
        let bloom = layer.flower.map(bloom)
        let count = layer.count("count")
        let size = layer.num("size")
        var order = fromTheEdges(count, alone: 0.06)
        if bloom == nil, count >= 7 { order = sorted(order) { $0.i % 3 == 1 ? 1 : 0 } }
        let lengths = bloom != nil ? [1, 0.88] : count < 7 ? [1, 0.76] : [1, 0.56, 0.8]
        for (u, i) in order {
            let s = outwards(u)
            let len = layer.num("height") * (1 - 0.4 * pow(abs(u), 1.4)) * lengths[i % lengths.count]
            let p = spine(x + u * (layer.has("y") ? 3 : 16), layer.num("y", rim), u * layer.num("spread"), len, s * (16 + droop * 105), 8)
            let tip = p[p.count - 1]
            out += stroke(polyline(p), layer.text("stem"), layer.num("width", 4))
            if let leaf { out += place(leaf(i), tip.x, tip.y, tip.a + s * (6 + droop * 24), size) }
            if let bloom { out += place(bloom(), tip.x, tip.y, tip.a, size) }
        }
    }

    /// Branches with leaves along them, and a flower or fruit at the end.
    private func branches(_ layer: Layer) {
        let leaf = leaves(of: layer)
        let bloom = layer.flower.map(bloom)
        let count = layer.count("count")
        let per = layer.count("per")
        let size = layer.num("size")
        let from = layer.num("from", 0.22)
        var tops = ""
        for i in 0..<count {
            let u = across(i, count)
            let s = outwards(u, middle: i % 2 != 0 ? 1 : -1)
            let len = layer.num("height") * (1 - 0.3 * pow(abs(u), 1.6)) * (i % 2 != 0 ? 0.8 : 1)
            let p = spine(x + u * 24, rim, u * layer.num("spread"), len, s * (8 + droop * 100), 12)
            out += stroke(polyline(p), layer.text("stem"), layer.num("width", 4), join: true)
            for j in 0..<per {
                let t = from + ((1 - from) * Double(j)) / Double(per)
                let q = p[min(p.count - 1, rounded(t * Double(p.count - 1)))]
                let side: Double = j % 2 != 0 ? 1 : -1
                out += place(leaf(i + j), q.x, q.y, q.a + side * (58 - 20 * t) + s * droop * 40, size * (1.05 - 0.3 * t))
            }
            let tip = p[p.count - 1]
            if let bloom { tops += place(bloom(), tip.x, tip.y, tip.a, layer.num("bloom", 0.5)) } else { out += place(leaf(i), tip.x, tip.y, tip.a, size * 0.85) }
        }
        out += tops
    }

    /// Long leaves from the base or from the top of a trunk: swords, grass, straps.
    private func blades(_ layer: Layer) {
        let count = layer.count("count")
        let width = layer.num("width")
        let arch = layer.num("arch")
        let blunt = layer.flag("blunt")
        let colours = layer.texts("colours")
        let edge = layer.textOrNil("edge")
        for (u, i) in fromTheEdges(count) {
            let len = layer.num("length") * (1 - 0.3 * pow(abs(u), 1.5)) * (i % 2 != 0 ? 0.84 : 1)
            let bend = arch * (0.4 + 0.6 * abs(u)) + droop * (arch > 30 ? 60 : 44)
            let p = spine(
                x + u * (layer.has("y") ? 3 : min(34, width * Double(count) * 0.16)), layer.num("y", rim), u * layer.num("spread"), len, outwards(u) * bend, 12,
            )
            for q in p { reach(q.x, q.y) }
            let green = p[rounded(Double(p.count) * 0.6)]
            greens.append(Spot(green.x, green.y))
            let c = colours[i % colours.count]
            if let teeth = layer.textOrNil("teeth") {
                out += "<path d=\"\(ribbon(p, width + 7, blunt))\" fill=\"none\" stroke=\"\(teeth)\" stroke-width=\"3\" stroke-dasharray=\"3 8\"/>"
            }
            out += "<path d=\"\(ribbon(p, width, blunt))\" fill=\"\(edge ?? c)\"/>"
            if edge != nil { out += "<path d=\"\(ribbon(p, width, blunt, 0.68))\" fill=\"\(c)\"/>" }
            if let middle = layer.textOrNil("middle") { out += "<path d=\"\(ribbon(p, width, blunt, 0.34))\" fill=\"\(middle)\"/>" }
            if let colour = layer.textOrNil("bands") { out += bands(p, len, width, edge != nil ? 0.66 : 0.92, blunt, colour) }
        }
    }

    private func bands(_ p: [Point], _ len: Double, _ width: Double, _ inner: Double, _ blunt: Bool, _ colour: String) -> String {
        let dense = spine(p[0].x, p[0].y, p[0].a, len, p[p.count - 1].a - p[0].a, rounded(len / 15))
        var d = ""
        for j in dense.indices.dropFirst().dropLast() {
            let q = dense[j]
            let t = Double(j) / Double(dense.count - 1)
            let w = (width / 2) * inner * (blunt ? 0.95 : (0.55 + 1.6 * t) * (1 - pow(t, 2.2))) - 1.5
            if w < 2 { continue }
            let cx = cos(rad(q.a))
            let sy = sin(rad(q.a))
            let lift: Double = j % 2 != 0 ? 5 : -4
            d += "M\(n(q.x - cx * w)) \(n(q.y - sy * w))Q\(n(q.x - cx * w * 0.4)) \(n(q.y - sy * w * 0.4 - lift)) \(n(q.x)) \(n(q.y))T\(n(q.x + cx * w)) \(n(q.y + sy * w))"
        }
        return "<path d=\"\(d)\" fill=\"none\" stroke=\"\(colour)\" stroke-width=\"4.5\"/>"
    }

    /// Feathered leaves: palms and ferns.
    private func fronds(_ layer: Layer) {
        let pairs = layer.count("pairs")
        let colours = layer.texts("colours")
        let w = layer.num("wide", 6)
        for (u, i) in fromTheEdges(layer.count("count")) {
            let s = outwards(u)
            let len = layer.num("length") * (1 - 0.22 * abs(u)) * (i % 2 != 0 ? 0.86 : 1)
            let bend = s * (layer.num("arch") * (0.35 + 0.65 * abs(u)) + droop * 62)
            let p = spine(x + u * (layer.has("y") ? 2 : 18), layer.num("y", rim), u * layer.num("spread"), len, bend, pairs + 3)
            for q in p { reach(q.x, q.y) }
            let green = p[rounded(Double(p.count) * 0.6)]
            greens.append(Spot(green.x, green.y))
            let c = colours[i % colours.count]
            var d = ""
            for j in 3..<p.count {
                let t = Double(j - 3) / Double(pairs)
                let l = layer.num("leaflet") * (layer.flag("taper") ? sin(.pi * (0.22 + 0.74 * t)) : 1 - 0.42 * t)
                let q = p[j]
                for side in [-1.0, 1] {
                    let a = q.a + side * (72 - 34 * t) + s * droop * 30
                    let dx = sin(rad(a)) * l
                    let dy = -cos(rad(a)) * l
                    let nx = cos(rad(a)) * w
                    let ny = sin(rad(a)) * w
                    d += "M\(n(q.x)) \(n(q.y))q\(n(dx * 0.4 - nx)) \(n(dy * 0.4 - ny)) \(n(dx)) \(n(dy))q\(n(-dx * 0.6 + nx)) \(n(-dy * 0.6 + ny)) \(n(-dx)) \(n(-dy))"
                }
            }
            out += stroke(polyline(p), c, 3.5) + "<path d=\"\(d)\" fill=\"\(c)\"/>"
        }
    }

    /// A crown full of leaves, on a trunk or straight on the pot.
    private func crown(_ layer: Layer) {
        let leaf = leaves(of: layer)
        let bloom = layer.flower.map(bloom)
        let rx = layer.num("rx")
        let fullRy = layer.num("ry")
        let ry = fullRy * (1 - droop * 0.12)
        let cy = layer.num("y") + droop * fullRy * 0.2
        let cone = layer.textOrNil("shape") == "cone"
        let back = layer.text("back")
        if cone {
            let (tip, high, low, base) = (n(cy - ry), n(cy - ry * 0.3), n(cy + ry * 0.7), n(cy + ry))
            out += "<path d=\"M150 \(tip)C\(n(x + rx * 0.62)) \(high) \(n(x + rx * 1.15)) \(low) \(n(x + rx * 0.7)) \(base)"
                + "H\(n(x - rx * 0.7))C\(n(x - rx * 1.15)) \(low) \(n(x - rx * 0.62)) \(high) 150 \(tip)z\" fill=\"\(back)\"/>"
        } else {
            out += "<ellipse cx=\"150\" cy=\"\(n(cy))\" rx=\"\(n(rx * 0.93))\" ry=\"\(n(ry * 0.93))\" fill=\"\(back)\"/>"
        }
        if layer.has("weep"), let colours = layer.leaf?.colours {
            for i in 0..<17 {
                let u = Double(i) / 8 - 1
                let length = layer.num("weep") * (i % 2 != 0 ? 0.82 : 1) * (1 - 0.12 * u * u)
                let p = spine(x + u * rx * 0.86, cy - ry * 0.2, 180 - u * 22, length, u * 22)
                for q in p { reach(q.x, q.y) }
                out += "<path d=\"\(ribbon(p, rx * 0.2))\" fill=\"\(colours[i % colours.count])\"/>"
            }
        }
        func spot(_ i: Int, _ count: Int, _ reach: Double) -> Spot {
            let d = ((Double(i) + 0.5) / Double(count)).squareRoot() * reach
            let a = Double(i) * 2.39996
            let y = sin(a) * d
            let w = cone ? 0.2 + 0.8 * pow((y + 1) / 2, 0.85) : 1
            return Spot(x + cos(a) * d * rx * w, cy + y * ry)
        }
        // From the edge to the middle, so the middle lies on top.
        let count = layer.count("count")
        for i in (0..<count).reversed() {
            let q = spot(i, count, 0.94)
            let outward = (atan2(q.x - x, -(q.y - cy - ry * 0.5)) * 180) / .pi
            out += place(leaf(i), q.x, q.y, outward * (1 + droop * 0.5) + Double(i % 3 - 1) * 16, layer.num("size"))
        }
        guard let bloom else { return }
        let blooms = Int(layer.num("blooms", 6))
        for i in 0..<blooms {
            let q = spot(i, blooms, 0.86)
            out += place(bloom(), q.x, q.y, (q.x - x) * 0.25 + droop * (q.x - x) * 0.5, layer.num("bloom", 0.3))
        }
    }

    private func trunk(_ layer: Layer) {
        let height = layer.num("height")
        let w = layer.num("width") / 2
        let top = rim - height
        let lean = layer.num("lean", 0)
        let colour = layer.text("colour")
        if let braid = layer.textOrNil("braid") {
            for (phase, c) in [(0, colour), (2.1, braid), (4.2, colour)] {
                let d = (0...24).map { j in
                    let j = Double(j)
                    return "\(j > 0 ? "L" : "M")\(n(x + sin(j * 0.62 + phase) * w * 0.8)) \(n(rim + 8 - (j / 24) * (height + 8)))"
                }.joined()
                out += "<path d=\"\(d)\" fill=\"none\" stroke=\"\(c)\" stroke-width=\"\(n(w))\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/>"
            }
        } else if layer.has("swell") {
            let b = layer.num("swell")
            let belly = raw(rim - b * 1.1)
            out += "<path d=\"M\(raw(x - b)) \(raw(rim))C\(raw(x - b * 1.1)) \(belly) \(raw(x - w)) \(belly) \(raw(x - w * 0.7)) \(raw(top))"
                + "H\(raw(x + w * 0.7))C\(raw(x + w)) \(belly) \(raw(x + b * 1.1)) \(belly) \(raw(x + b)) \(raw(rim))z\" fill=\"\(colour)\"/>"
        } else {
            let mid = raw(rim - height / 2)
            out += "<path d=\"M\(raw(x - w)) \(raw(rim))Q\(n(x - w + lean)) \(mid) \(n(x - w * 0.7)) \(raw(top))"
                + "H\(n(x + w * 0.7))Q\(n(x + w + lean)) \(mid) \(raw(x + w)) \(raw(rim))z\" fill=\"\(colour)\"/>"
        }
    }

    /// Strands that hang over the edge of the pot. The pot gets a stool.
    private func trail(_ layer: Layer) {
        let leaf = leaves(of: layer)
        let bloom = layer.flower.map(bloom)
        let count = layer.count("count")
        for i in 0..<count {
            let u = across(i, count)
            let s = outwards(u)
            // Beside the pot, so that its face can be seen.
            let reach = 58 + abs(u) * 40
            let len = layer.num("length") * (0.62 + 0.38 * abs(sin(Double(i) * 2.3 + 1)))
            let x0 = x + u * 26
            let lift = (30 + 22 * (1 - abs(u))) * (1 - droop * 0.75)
            let x1 = x + s * reach + u * 4
            // Up out of the pot, over the rim, straight down.
            let steps = max(8, rounded((len + 60) / layer.num("gap")))
            var path = (0...steps).map { j in
                let t = Double(j) / Double(steps)
                if t < 0.3 {
                    let k = t / 0.3
                    return Point(x: x0 + (x1 - x0) * pow(k, 1.2), y: rim + 4 - sin(.pi * k * 0.86) * lift, a: 0)
                }
                let k = (t - 0.3) / 0.7
                let y0 = rim + 4 - sin(.pi * 0.86) * lift
                return Point(x: x1 + sin(k * 4 + Double(i)) * 5 * k * (1 - droop * 0.8), y: y0 + len * k, a: 0)
            }
            for j in path.indices {
                let a = path[max(0, j - 1)]
                let b = path[min(path.count - 1, j + 1)]
                path[j].a = (atan2(b.x - a.x, -(b.y - a.y)) * 180) / .pi
            }
            over += stroke(polyline(path), layer.text("stem"), 3, join: true)
            for j in 1..<path.count {
                let w = path[j]
                let size = layer.num("size") * (1.05 - 0.3 * (Double(j) / Double(path.count)))
                for side in layer.flag("pairs") ? [-1.0, 1] : [j % 2 != 0 ? 1 : -1] {
                    over += place(leaf(i + j), w.x, w.y, w.a + side * (62 - droop * 34), size)
                }
            }
            guard let bloom else { continue }
            for j in [rounded(Double(steps) * 0.5), steps] {
                over += place(bloom(), path[j].x, path[j].y, layer.flower?.shape == "ball" ? 180 : path[j].a, layer.num("bloom", 0.3))
            }
        }
    }

    /// A climber on a frame.
    private func climb(_ layer: Layer) {
        let leaf = leaves(of: layer)
        let bloom = layer.flower.map(bloom)
        let height = layer.num("height")
        let top = raw(rim - height)
        let base = raw(rim)
        out += "<path d=\"M110 \(base)L98 \(top)M190 \(base)L202 \(top)M150 \(base)V\(raw(rim - height - 10))"
            + "M105 \(n(rim - height * 0.35))H195M101 \(n(rim - height * 0.7))H199\" fill=\"none\" stroke=\"#B98A5E\" stroke-width=\"5\" stroke-linecap=\"round\"/>"
        var spots: [Point] = []
        for phase in [0, Double.pi] {
            let steps = rounded((height * 1.5) / layer.num("gap"))
            let p = (0...steps).map { j in
                let t = Double(j) / Double(steps)
                return Point(x: x + sin(phase + Double(j) * (7.2 / Double(steps))) * (34 + 20 * t), y: rim - (height + 6) * t, a: 0)
            }
            out += stroke(polyline(p), layer.text("stem"), 4, join: true)
            for j in 0..<steps {
                let q = p[j + 1]
                let side: Double = q.x + (j % 2 != 0 ? 9 : -9) > x ? 1 : -1
                out += place(leaf(j), q.x, q.y, side * (52 + Double(j % 3) * 17 + droop * 62), layer.num("size") * (1.05 - 0.25 * (Double(j) / Double(steps))))
                spots.append(q)
            }
        }
        guard let bloom else { return }
        let blooms = Int(layer.num("blooms", 6))
        for i in 0..<blooms {
            let q = spots[Int(((Double(i) + 0.6) * Double(spots.count)) / Double(blooms)) % spots.count]
            let side: Double = q.x > x ? 1 : -1
            out += place(bloom(), q.x + side * 14, q.y, layer.flag("hang") ? 180 : side * (18 + droop * 60), layer.num("bloom", 0.4))
        }
    }

    /// Thick leaves around a centre: succulents.
    private func rosette(_ layer: Layer) {
        let leaf = leaves(of: layer)
        let rings = layer.count("rings")
        let size = layer.num("size")
        for r in (0..<rings).map({ rings - $0 }) {
            let count = r * 2 + 3
            let reach = min(96, 30 + Double(r) * 22)
            for i in 0..<count {
                let u = across(i, count)
                let angle = u * reach + sign(u) * droop * 22
                let y = rim + 4 - Double(rings - r) * size * 13
                out += place(leaf(r + i), x + u * Double(r) * 5, y, angle, size * (0.55 + 0.45 * (Double(r) / Double(rings))))
            }
        }
    }

    /// An arching stem with flowers along the end of it.
    private func spray(_ layer: Layer) {
        let flower = bloom(of: layer)
        let count = layer.count("count")
        let bloom = layer.num("bloom")
        for k in 0..<Int(layer.num("stems", 1)) {
            let s: Double = k % 2 != 0 ? -1 : 1
            let p = spine(x + s * 6, rim, s * 4, layer.num("height") * (k > 1 ? 0.8 : 1), s * (layer.num("reach") + droop * 60), 16)
            out += stroke(polyline(p), layer.text("stem"), 4)
            for i in 0..<count {
                let q = p[rounded(16 - (Double(i) * 9.5) / Double(count))]
                let side: Double = i % 2 != 0 ? 1 : -1
                out += place(
                    flower(), q.x + side * bloom * 22 * cos(rad(q.a)), q.y + side * bloom * 22 * sin(rad(q.a)) + 4,
                    s * 10 + droop * 40 * s, bloom * (0.72 + (0.28 * Double(i)) / Double(count)),
                )
            }
        }
    }

    /// One big flower or fruit in the middle.
    private func centre(_ layer: Layer) {
        let y = rim - layer.num("y")
        if let stem = layer.textOrNil("stem") {
            out += "<path d=\"M150 \(raw(rim))V\(raw(y))\" stroke=\"\(stem)\" stroke-width=\"7\" stroke-linecap=\"round\"/>"
        }
        out += place(bloom(of: layer)(), x, y, droop * 26, layer.num("size"))
    }

    private func cactus(_ layer: Layer) {
        let kind = layer.text("kind")
        out += Cactus(colour: layer.text("colour"), dark: layer.text("dark"), thorn: layer.text("spine"), rim: rim, droop: droop).svg(kind)
        let heights: [String: Double] = ["ball": 104, "star": 96, "column": 200, "candle": 190]
        if let high = heights[kind] {
            greens += [Spot(x - 8, rim - high), Spot(x - 22, rim - high * 0.5), Spot(x + 22, rim - high * 0.6)]
        } else {
            greens += [Spot(x - 66, rim - 182), Spot(x - 40, rim - 116), Spot(x + 52, rim - 122)]
        }
    }
}
