import Foundation

private let middle = PlantDrawer.x

/// Cacti and living stones: they have a body instead of leaves, which gets thinner when it is thirsty.
struct Cactus {
    let colour: String
    let dark: String
    let thorn: String
    let rim: Double
    let droop: Double
    private var thin: Double { 1 - droop * 0.16 }
    private var base: String { raw(rim) }

    init(colour: String, dark: String, thorn: String, rim: Double, droop: Double) {
        (self.colour, self.dark, self.thorn, self.rim, self.droop) = (colour, dark, thorn, rim, droop)
    }

    func svg(_ kind: String) -> String {
        switch kind {
        case "ball": ball(middle, rim - 66, 80)
        case "column": column(middle - 34, 40, 130) + column(middle + 36, 36, 96) + column(middle, 58, 236)
        case "candle": candle()
        case "star": star()
        case "cluster": cluster()
        case "paddles": paddles()
        case "stones": stones()
        default: preconditionFailure("unknown cactus \(kind)")
        }
    }

    private func thorns(_ d: String, _ c: String? = nil) -> String {
        "<path d=\"\(d)\" stroke=\"\(c ?? thorn)\" stroke-width=\"2.6\" stroke-linecap=\"round\" fill=\"none\"/>"
    }

    private func column(_ x: Double, _ w: Double, _ h: Double) -> String {
        let hw = (w / 2) * thin
        var ribs = ""
        var spines = ""
        for u in [-0.5, 0, 0.5] {
            ribs += "M\(n(x + u * hw * 1.1)) \(base)V\(n(rim - h + 14 + abs(u) * 14))"
            for y in stride(from: 16, to: h - 16, by: 22) { spines += "M\(n(x + u * hw * 1.1 - 5)) \(n(rim - y - 4))l5 4l5-4" }
        }
        return "<path d=\"M\(n(x - hw)) \(base)V\(n(rim - h + hw))a\(n(hw)) \(n(hw)) 0 0 1 \(n(2 * hw)) 0V\(base)z\" fill=\"\(colour)\"/>"
            + "<path d=\"\(ribs)\" stroke=\"\(dark)\" stroke-width=\"5\" stroke-linecap=\"round\" fill=\"none\"/>\(thorns(spines))"
    }

    private func ball(_ cx: Double, _ cy: Double, _ r: Double) -> String {
        let rx = r * thin
        var ribs = ""
        var spines = ""
        for u in [-0.72, -0.38, 0, 0.38, 0.72] {
            ribs += "M\(n(cx)) \(n(cy - r))Q\(n(cx + u * rx * 1.9)) \(n(cy)) \(n(cx + u * rx * 0.6)) \(n(cy + r))"
            for v in [-0.6, -0.25, 0.1, 0.45] {
                let x = cx + u * rx * cos(v * 1.1) * 1.06
                let y = cy + v * r
                spines += "M\(n(x - 6)) \(n(y - 6))l6 6l6-6M\(n(x)) \(n(y - 8))v8"
            }
        }
        return "<ellipse cx=\"\(n(cx))\" cy=\"\(n(cy))\" rx=\"\(n(rx))\" ry=\"\(n(r))\" fill=\"\(colour)\"/>"
            + "<path d=\"\(ribs)\" stroke=\"\(dark)\" stroke-width=\"4\" fill=\"none\"/>\(thorns(spines))"
    }

    private func candle() -> String {
        let stems: [(dx: Double, w: Double, h: Double)] = [(-46, 26, 120), (46, 26, 142), (-24, 30, 206), (25, 28, 178), (0, 32, 258)]
        return stems.map { dx, w, h in
            let x = middle + dx
            let hw = (w / 2) * thin
            var bits = ""
            var sides = ""
            for y in stride(from: 20, to: h - 10, by: 26) {
                bits += "M\(n(x - 5)) \(raw(rim - y))l5-9l5 9"
                sides += "M\(n(x - hw)) \(raw(rim - y))l-6-3M\(n(x + hw)) \(raw(rim - y))l6-3"
            }
            var tops = ""
            for s in [-1.0, 1] {
                for y in [30.0, 70] {
                    tops += "<path d=\"M\(n(x + s * hw)) \(raw(rim - h + y - 14))q\(raw(s * 14))-14 \(raw(s * 11))-26q\(raw(-s * 14)) 6 \(raw(-s * 11)) 26\" fill=\"\(thorn)\"/>"
                }
            }
            let edge = raw(rim - h + 12)
            return "\(thorns(sides, "#7A3B2E"))\(tops)"
                + "<path d=\"M\(n(x - hw)) \(base)V\(edge)L\(raw(x)) \(raw(rim - h))L\(n(x + hw)) \(edge)V\(base)z\" fill=\"\(colour)\"/>"
                + "<path d=\"\(bits)\" stroke=\"\(dark)\" stroke-width=\"4\" fill=\"none\"/>"
        }.joined()
    }

    private func star() -> String {
        let r = 74.0
        let cy = rim - 58
        var d = ""
        var ribs = ""
        var dots = ""
        for i in 0..<5 {
            let a = rad(-90 + Double(i) * 72)
            let b = rad(-90 + Double(i) * 72 + 36)
            let next = a + rad(72)
            d += "\(i > 0 ? "L" : "M")\(n(middle + cos(a) * r * thin)) \(n(cy + sin(a) * r))"
            d += "Q\(n(middle + cos(b) * r * 0.62)) \(n(cy + sin(b) * r * 0.62)) \(n(middle + cos(next) * r * thin)) \(n(cy + sin(next) * r))"
            ribs += "M150 \(raw(cy))L\(n(middle + cos(a) * r * 0.9 * thin)) \(n(cy + sin(a) * r * 0.9))"
            for k in [0.32, 0.55, 0.78] {
                dots += "<circle cx=\"\(n(middle + cos(a + 0.28) * r * k * 0.84))\" cy=\"\(n(cy + sin(a + 0.28) * r * k * 0.84))\" r=\"2.6\" fill=\"\(thorn)\"/>"
            }
        }
        return "<path d=\"\(d)z\" fill=\"\(colour)\"/><path d=\"\(ribs)\" stroke=\"\(dark)\" stroke-width=\"4\" stroke-linecap=\"round\"/>"
            + "\(dots)<circle cx=\"150\" cy=\"\(raw(cy))\" r=\"13\" fill=\"#FFC933\"/>"
    }

    private func cluster() -> String {
        let stems: [(dx: Double, h: Double, w: Double)] = [(-44, 96, 34), (42, 104, 34), (-16, 150, 38), (22, 128, 36), (2, 82, 38)]
        return stems.map { dx, h, w in
            let x = middle + dx
            let hw = (w / 2) * thin
            var d = ""
            for y in stride(from: 8, to: h - 6, by: 13) {
                for u in [-0.55, 0, 0.55] { d += "M\(n(x + u * hw - 4)) \(n(rim - y - 3 - (u != 0 ? 0 : 6)))l4 4l4-4" }
            }
            return "<rect x=\"\(n(x - hw))\" y=\"\(raw(rim - h))\" width=\"\(n(2 * hw))\" height=\"\(raw(h))\" rx=\"\(n(hw))\""
                + " fill=\"\(colour)\" stroke=\"\(dark)\" stroke-width=\"2\"/>\(thorns(d))"
        }.joined()
    }

    private func paddles() -> String {
        let paddles: [(x: Double, y: Double, turn: Double, size: Double)] = [
            (middle, rim + 4, 0, 1.15), (middle - 22, rim - 92, -30, 0.92), (middle + 24, rim - 88, 34, 0.86),
            (middle + 2, rim - 110, 3, 0.98), (middle - 66, rim - 164, -20, 0.6), (middle + 14, rim - 200, 14, 0.62),
        ]
        var spots = ""
        for v in stride(from: 14, to: 96, by: 16) {
            for u in [-18, -6, 6, 18] { spots += "<circle cx=\"\(u + (v % 32 != 0 ? 4 : -2))\" cy=\"\(-v)\" r=\"2.8\"/>" }
        }
        return paddles.enumerated().map { i, p in
            let angle = p.turn + sign(p.turn) * droop * 34
            return "<g transform=\"translate(\(raw(p.x)) \(raw(p.y)))rotate(\(n(angle)))scale(\(raw(p.size)))\">"
                + "<path d=\"M0 0C-30-6-36-36-34-60C-32-90-14-102 0-104C14-102 32-90 34-60C36-36 30-6 0 0z\" fill=\"\(i % 2 != 0 ? dark : colour)\"/>"
                + "<g fill=\"\(thorn)\">\(spots)</g></g>"
        }.joined()
    }

    private func stones() -> String {
        let stones: [(dx: Double, k: Double, c: String)] = [(-34, 30, colour), (34, 32, dark), (0, 38, colour)]
        let ground = raw(rim + 2)
        return stones.enumerated().map { i, stone in
            let (dx, k, c) = stone
            let x = middle + dx
            let y = rim - k * 0.55
            let left = "C\(raw(x - k * 1.1)) \(n(y - k)) \(raw(x - k * 0.2)) \(n(y - k * 0.9)) \(raw(x)) \(n(y - k * 0.42))"
            let right = "C\(raw(x + k * 0.2)) \(n(y - k * 0.9)) \(raw(x + k * 1.1)) \(n(y - k)) \(raw(x + k)) \(ground)"
            let marks = "M\(raw(x - k * 0.7)) \(n(y - k * 0.36))l8 6l-3 8M\(raw(x + k * 0.36)) \(n(y - k * 0.42))l7 7l6-3"
            let bloom = i == 2 ? "<g transform=\"translate(\(raw(x)) \(n(y - k * 0.55)))scale(.44)\">\(flower("daisy", "#FFFFFF", "#FFC933", "#FFC933"))</g>" : ""
            return "<path d=\"M\(raw(x - k)) \(ground)\(left)\(right)z\" fill=\"\(c)\"/>"
                + "<path d=\"\(marks)\" stroke=\"\(thorn)\" stroke-width=\"3.4\" stroke-linecap=\"round\" fill=\"none\"/>\(bloom)"
        }.joined()
    }
}
