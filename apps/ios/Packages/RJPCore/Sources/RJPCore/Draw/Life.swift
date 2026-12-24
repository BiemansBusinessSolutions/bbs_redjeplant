import Foundation

// What makes a pot somebody: its face, the legs of the plant that sits in it, and what it does when it is looked after.
// A port of apps/web/src/lib/draw/life.ts that writes the same SVG text; keep the two in step (shared/drawings/README.md).

/// What happens to a plant while people watch, by the care event that was logged.
public enum Act: String, CaseIterable, Sendable {
    case watered, fertilised, repotted, pruned, pestTreated = "pest_treated"

    /// How long it takes.
    public var milliseconds: Double {
        switch self {
        case .watered, .fertilised: 4000
        case .repotted: 7200
        case .pruned: 5200
        case .pestTreated: 4600
        }
    }

    /// When it starts to be happy with it.
    var happy: Double {
        switch self {
        case .watered, .fertilised: 2100
        case .repotted: 5300
        case .pruned: 3500
        case .pestTreated: 2800
        }
    }

    /// How much larger the pot is after repotting.
    public static let newPot = 1.16
}

/// A moment of an act: `ms` milliseconds after it started.
public struct ActMoment: Hashable, Sendable {
    public let act: Act
    public let ms: Double
    public init(_ act: Act, _ ms: Double) { (self.act, self.ms) = (act, ms) }
}

/// `sad` is thirsty, `upset` does not want to be up in the air.
enum Mood { case smile, sad, upset, grin }

/// A leg from the hip: degrees of the thigh, and of the shin from there. Positive is to the left.
public struct Leg: Hashable, Sendable {
    public let thigh: Double
    public let shin: Double
    init(_ thigh: Double, _ shin: Double) { (self.thigh, self.shin) = (thigh, shin) }
}

public struct Legs: Hashable, Sendable {
    public let left: Leg
    public let right: Leg
    /// When nothing happens: a little apart.
    public static let rest = Legs(left: Leg(13, -9), right: Leg(-13, 9))
}

private let skin = "#3FB673"
private let foot = "#2B9A5E"

/// Where the legs come out of the pot.
public struct Seat: Hashable, Sendable {
    let y: Double
    let apart: Double
    let size: Double

    /// Both legs, sticking out of the pot at this seat; `out` is 0 when they are pulled in.
    public func legs(_ pose: Legs, out: Double = 1) -> String {
        func one(_ side: Double, _ leg: Leg) -> String {
            "<g transform=\"translate(\(n(150 + side * apart)) \(n(y)))scale(\(n3(size * min(1, 0.4 + out))) \(n3(size * out)))\">"
                + "<g class=\"thigh\" transform=\"rotate(\(n(leg.thigh)))\">\(line("M0 0V14", skin, "8"))"
                + "<g class=\"shin\" transform=\"translate(0 14)rotate(\(n(leg.shin)))\">\(line("M0 0V14", skin, "8"))"
                + "<ellipse cx=\"\(raw(side * 4))\" cy=\"17\" rx=\"9\" ry=\"6\" fill=\"\(foot)\"/></g></g></g>"
        }
        return out > 0 ? "<g class=\"legs\">\(one(-1, pose.left))\(one(1, pose.right))</g>" : ""
    }
}

struct Pose {
    var mood: Mood
    var legs: Legs
    /// Where the eyes look: -1 to 1.
    var lookX = 0.0
    var lookY = 0.0
    /// 1 when the legs stick out of the pot, 0 when they are pulled in.
    var out = 1.0
    /// How far the plant is out of its pot, and how it swings there.
    var lift = 0.0
    var swing = 0.0
    /// The leaves: how they lean, and how high they stand.
    var lean = 0.0
    var stretch = 1.0
    /// The old pot goes to 0, then the new one comes from 0.
    var pot = 1.0
    var renewed = false
    /// 0 is the place of the plant in the old pot, 1 in the new one.
    var settled = 0.0
}

/// From 0 to 1 between two times, slow at both ends.
private func between(_ ms: Double, _ from: Double, _ to: Double) -> Double {
    let t = min(1, max(0, (ms - from) / (to - from)))
    return t * t * (3 - 2 * t)
}

/// From 0 to 1 and back, with a while at 1.
private func during(_ ms: Double, _ from: Double, _ to: Double, _ edge: Double) -> Double {
    between(ms, from, from + edge) * (1 - between(ms, to - edge, to))
}

/// Swings to and fro: `per` times a second.
private func wave(_ ms: Double, _ per: Double) -> Double { sin((ms / 1000) * per * 2 * .pi) }

/// From 0 to 1, a little over it, and back to 1.
private func spring(_ ms: Double, _ from: Double, _ to: Double) -> Double {
    let t = min(1, max(0, (ms - from) / (to - from)))
    return t == 0 || t == 1 ? t : 1 - cos(t * 9.5) * ((1 - t) * (1 - t))
}

extension ActMoment {
    /// How much of its thirst a plant still has: water makes it stand up.
    var thirstLeft: Double { act == .watered ? 1 - between(ms, 1200, 2500) : 1 }

    var pose: Pose {
        let end = act.milliseconds
        let joy = during(ms, act.happy, end, 300)
        let kick = wave(ms, 2.6) * 34 * joy
        let (left, right) = (Legs.rest.left, Legs.rest.right)
        func legs(_ thigh: Double, _ shin: Double, _ both: Double) -> Legs {
            Legs(left: Leg(left.thigh + both + thigh, left.shin + shin), right: Leg(right.thigh - both + thigh, right.shin + shin))
        }
        let glad: Mood = ms >= act.happy && ms < end - 250 ? .grin : .smile
        let happyLegs = legs(kick, -kick * 0.7, 10 * joy)
        switch act {
        case .watered, .fertilised:
            // It sees the can coming.
            return Pose(
                mood: ms < 1500 ? .sad : glad, legs: happyLegs, lean: wave(ms, 2.6) * 2.4 * joy, stretch: 1 + 0.025 * abs(wave(ms, 2.6)) * joy,
            )
        case .pestTreated:
            let shake = during(ms, 350, 2500, 250)
            let shaking = wave(ms, 5)
            return Pose(
                mood: ms < 2500 ? .upset : glad, legs: legs(kick - shaking * 20 * shake, shaking * 16 * shake, 10 * joy),
                lean: shaking * 11 * shake + wave(ms, 2.6) * 2.4 * joy, stretch: 1 - 0.05 * abs(shaking) * shake,
            )
        case .pruned:
            let cut = between(ms, 900, 3000)
            let fluff = spring(ms, 3300, 4200)
            return Pose(
                mood: glad, legs: legs(kick + wave(ms, 0.9) * 9 * (1 - joy), -kick * 0.7, 10 * joy),
                lookX: ms >= 700 && ms < 3200 ? max(-1, min(1, 1 - ((ms - 800) / 2100) * 2)) : 0, lookY: -1 * during(ms, 500, 3500, 200),
                lean: wave(ms, 2.6) * 4.5 * joy, stretch: 1 - 0.1 * cut + 0.1 * fluff,
            )
        case .repotted:
            let up = between(ms, 500, 1300)
            let down = between(ms, 3500, 4100)
            let air = during(ms, 700, 4000, 350)
            let kicking = wave(ms, 3.4) * 46 * air
            let landing = during(ms, 4050, 4400, 140)
            // In the air every leg goes its own way.
            let inAir = Legs(
                left: Leg(12 + kicking, -14 - wave(ms + 90, 3.4) * 40 * air),
                right: Leg(-12 + wave(ms + 40, 3.4) * 46 * air, 14 - wave(ms + 130, 3.4) * 40 * air),
            )
            return Pose(
                mood: ms > 350 && ms < 4250 ? .upset : glad, legs: air > 0 ? inAir : happyLegs,
                // Afterwards it looks around: left, right, and then it likes it.
                lookX: -during(ms, 4450, 4900, 130) + during(ms, 4870, 5320, 130),
                out: ms < 2500 ? 1 - between(ms, 250, 500) : spring(ms, 4150, 4600),
                lift: up * (1 - down), swing: wave(ms, 0.9) * 7 * air, lean: wave(ms, 1.8) * 3 * air + wave(ms, 2.6) * 2.4 * joy,
                stretch: 1 - 0.07 * landing, pot: ms < 2350 ? 1 - between(ms, 1650, 2000) : spring(ms, 2350, 3000),
                renewed: ms >= 2350, settled: down,
            )
        }
    }
}

private func line(_ d: String, _ colour: String, _ width: String) -> String {
    "<path d=\"\(d)\" stroke=\"\(colour)\" stroke-width=\"\(width)\" stroke-linecap=\"round\" fill=\"none\"/>"
}

/// A face around its middle, on a pot of 112 wide.
func face(_ mood: Mood, _ ink: String, _ lookX: Double = 0, _ lookY: Double = 0) -> String {
    func eye(_ x: Double) -> String { "<circle cx=\"\(n(x + lookX * 8))\" cy=\"\(n(-4 + lookY * 6))\" r=\"4.6\" fill=\"\(ink)\"/>" }
    switch mood {
    case .smile: return eye(-17) + eye(17) + line("M\(n(-10 + lookX * 5)) 8q10 11 20 0", ink, "4.5")
    case .sad: return line("M-22 -4q5 5 10 0M12 -4q5 5 10 0", ink, "4") + line("M-9 17q9 -9 18 0", ink, "4.5")
    case .upset: return eye(-17) + eye(17) + line("M-25 -12L-13 -17M25 -12L13 -17", ink, "3.6") + line("M-12 20q12 -15 24 0", ink, "4.8")
    case .grin:
        return line("M-23 -3q6 -9 12 0M11 -3q6 -9 12 0", ink, "4.4")
            + "<path d=\"M-13 6H13Q12 21 0 21Q-12 21 -13 6z\" fill=\"\(ink)\" stroke=\"\(ink)\" stroke-width=\"3\" stroke-linejoin=\"round\"/>"
            + "<path d=\"M-6 17Q0 11 6 17Q0 21 -6 17z\" fill=\"#FF8A8A\"/>"
    }
}

/// The roots with the soil around them, from the middle of its top. It is as deep as 54.
let roots = "<path d=\"M-41 -6H41C43 24 26 54 0 55C-26 54 -43 24 -41 -6z\" fill=\"#7A4A30\"/>"
    + line("M-31 8q4 14 -2 24M30 4q-6 12 2 26M-14 40q8 2 10 12M17 38q-8 4 -6 12", "#A06A48", "3.4")

/// Where things are on the drawing, for what happens around it.
struct Place: Sendable {
    /// The top of the pot, and the middle of its face.
    let top: Double
    let face: Double
    /// Size of the pot; 1 is 112 wide.
    let size: Double
    /// Leaves to sit on, and places to cut from left to right.
    let leaves: [Spot]
    let ends: [Spot]

    /// On a photo nobody knows where the leaves and the pot are: this is where they usually are.
    static let onPhoto = Place(
        top: 270, face: 330, size: 1,
        leaves: (0..<16).map { k in
            let k = Double(k)
            return Spot(150 + cos(k * 2.4) * 22 * k.squareRoot(), 160 + sin(k * 2.4) * 24 * k.squareRoot())
        },
        ends: [Spot(78, 110), Spot(126, 62), Spot(176, 58), Spot(224, 104)],
    )
}

private let middle = 150.0

private func at(_ x: Double, _ y: Double, _ turn: Double, _ size: Double, _ inner: String) -> String {
    "<g transform=\"translate(\(n(x)) \(n(y)))rotate(\(n(turn)))scale(\(n3(size)))\">\(inner)</g>"
}

/// Little stars that fly from the face.
private func stars(_ ms: Double, _ from: Double, _ to: Double, _ place: Place) -> String {
    var out = ""
    var k = 0
    while from + Double(k) * 80 < to - 700 {
        defer { k += 1 }
        let i = Double(k)
        let t = (ms - from - i * 80) / 950
        guard t > 0, t < 1 else { continue }
        let a = rad(Double((k * 137) % 230) - 205)
        let far = 34 * place.size + 92 * (1 - (1 - t) * (1 - t))
        out += at(
            middle + cos(a) * far, place.face + sin(a) * far + 26 * t * t, i * 40 + t * 120, sin(.pi * t) * (k % 3 != 0 ? 0.75 : 1.1),
            "<path d=\"M0 -17L4.7 -5.6L17 -5L7.4 2.8L10.6 15L0 8.2L-10.6 15L-7.4 2.8L-17 -5L-4.7 -5.6z\" fill=\"#FFC933\" stroke=\"#F5A300\" stroke-width=\"3\" stroke-linejoin=\"round\"/>",
        )
    }
    return out
}

// The end of the spout is at (0, 0), so that the water starts there.
private let can = "<g transform=\"translate(104 4)\"><path d=\"M26 -20C62 -34 64 30 26 26\" fill=\"none\" stroke=\"#C93A1B\" stroke-width=\"9\" stroke-linecap=\"round\"/>"
    + "<path d=\"M-28 22L-84 -14\" stroke=\"#C93A1B\" stroke-width=\"12\"/>"
    + "<path d=\"M-100 -9L-84 -29L-76 -23L-92 -2z\" fill=\"#FF5A36\" stroke=\"#FF5A36\" stroke-width=\"4\" stroke-linejoin=\"round\"/>"
    + "<path d=\"M-32 -26H32L28 36Q27 42 21 42H-21Q-27 42 -28 36z\" fill=\"#FF5A36\"/>"
    + "<ellipse cx=\"0\" cy=\"-26\" rx=\"32\" ry=\"7\" fill=\"#7E1F0C\"/></g>"
private let bottle = "<g transform=\"translate(50 0)\"><path d=\"M-30 -13H-44Q-49 -13 -49 -8V8Q-49 13 -44 13H-30z\" fill=\"#17603B\"/>"
    + "<path d=\"M-32 -12Q-18 -13 -12 -27Q-10 -31 -5 -31H46Q54 -31 54 -23V23Q54 31 46 31H-5Q-10 31 -12 27Q-18 13 -32 12z\" fill=\"#F5A300\"/>"
    + "<rect x=\"2\" y=\"-31\" width=\"36\" height=\"62\" fill=\"#FFF3E0\"/><path d=\"M20 18C6 10 6 -8 20 -18C34 -8 34 10 20 18z\" fill=\"#1F8451\"/>"
    + "<path d=\"M20 16V-8\" stroke=\"#F5A300\" stroke-width=\"3\" stroke-linecap=\"round\"/></g>"

/// Something is poured into the pot from the right.
private func pour(_ ms: Double, food: Bool, _ place: Place) -> String {
    var out = ""
    let top = place.top
    let here = between(ms, 0, 600) * (1 - between(ms, 2900, 3500))
    let tilt = between(ms, 500, 950) * (1 - between(ms, 2500, 2850))
    let x = (food ? 212 : 205) + (1 - here) * 120
    let y = top - 74 - (1 - here) * 70
    let from = 900.0
    let gap = food ? 55 : 28
    // Drops one after the other, so close that water is a stream. Food falls in grains.
    var k = 0
    while from + Double(k * gap) < 2600 {
        defer { k += 1 }
        let t = (ms - from - Double(k * gap)) / 420
        guard t > 0, t < 1 else { continue }
        let px = x - 2 - 40 * t + (food ? Double((k * 7) % 11 - 5) : 0)
        let py = y + 4 + (top - y - 2) * (0.25 * t + 0.75 * t * t)
        out += food
            ? "<circle cx=\"\(n(px))\" cy=\"\(n(py))\" r=\"\(k % 2 != 0 ? "5.4" : "4.2")\" fill=\"\(k % 3 != 0 ? "#FFC933" : "#FF7A29")\"/>"
            : "<circle cx=\"\(n(px))\" cy=\"\(n(py))\" r=\"\(n(6 - 1.6 * t))\" fill=\"#4FA8F0\"/>"
    }
    if !food {
        for j in 0..<9 {
            let t = (ms - from - 420 - Double(j * 170)) / 380
            guard t > 0, t < 1 else { continue }
            let px = x - 42 + (j % 2 != 0 ? 1 : -1) * (6 + 22 * t)
            out += "<circle cx=\"\(n(px))\" cy=\"\(n(top - 2 - 60 * t * (1 - t) + 10 * t * t))\" r=\"\(n(3.6 * (1 - t * 0.6)))\" fill=\"#8CCBFA\"/>"
        }
    }
    if here > 0 { out += at(x, y, food ? tilt * -48 : 12 - tilt * 44, min(1, 0.3 + here), food ? bottle : can) }
    return out
}

/// Small spots on the leaves that are shaken off and fall away.
private func bugs(_ ms: Double, _ place: Place, lean: Double) -> String {
    let leaves = place.leaves
    if leaves.isEmpty { return "" }
    var out = ""
    for k in 0..<18 {
        let leaf = leaves[(k * 7) % leaves.count]
        let x = leaf.x + Double((k * 13) % 17) - 8
        let y = leaf.y + Double((k * 5) % 13) - 6
        let t = (ms - 650 - Double(k * 85)) / 1000
        let a = rad(lean)
        let side: Double = k % 2 != 0 ? 1 : -1
        let p = t <= 0
            ? Spot(middle + (x - middle) * cos(a) - (y - place.top) * sin(a), place.top + (x - middle) * sin(a) + (y - place.top) * cos(a))
            : Spot(x + side * Double(70 + (k * 31) % 60) * t, y - 150 * t + 420 * t * t)
        if p.y > 456 { continue }
        out += at(
            p.x, p.y, t <= 0 ? Double(k * 50) : Double(k * 50) + side * 500 * t, between(ms, 0, 300),
            "<path d=\"M-6 -4L6 4M-6 4L6 -4M0 -6V6\" stroke=\"#5A3420\" stroke-width=\"1.8\" stroke-linecap=\"round\"/><ellipse cx=\"0\" cy=\"0\" rx=\"4.6\" ry=\"3.8\" fill=\"#8A4B12\"/>",
        )
    }
    return out
}

private func blade(_ s: Int, open: Double) -> String {
    "<g transform=\"rotate(\(n(Double(s) * open)))\"><path d=\"M0 0L-52 \(-4 * s)Q-30 \(7 * s) 0 \(7 * s)z\" fill=\"#C9D3E0\"/>"
        + "<path d=\"M0 0L-52 \(-4 * s)L0 \(-3 * s)z\" fill=\"#8FA0B8\"/><path d=\"M0 0L22 \(-9 * s)\" stroke=\"#F0442E\" stroke-width=\"8\" stroke-linecap=\"round\"/>"
        + "<ellipse cx=\"38\" cy=\"\(-15 * s)\" rx=\"16\" ry=\"11\" fill=\"none\" stroke=\"#F0442E\" stroke-width=\"8\"/></g>"
}

/// Shoots that stick out are cut off one by one, from right to left.
private func haircut(_ ms: Double, _ place: Place) -> String {
    let shoots = Array(place.ends.reversed())
    let step = 520.0
    var out = ""
    for (k, end) in shoots.enumerated() {
        let odd = k % 2 != 0
        let cut = 1000 + Double(k) * step
        let t = max(0, (ms - cut) / 1000)
        let y = end.y + 24 * t * -1 + 430 * t * t
        if y > 456 { continue }
        let turn = (end.x - middle) * 0.35 + (odd ? -1 : 1) * 260 * t
        out += at(
            end.x + (odd ? -34 : 34) * t, y, turn, between(ms, 0, 450) * 1.15,
            "<path d=\"M0 6C-3 -8 3 -18 0 -32\" stroke=\"#78AB35\" stroke-width=\"4\" stroke-linecap=\"round\" fill=\"none\"/>"
                + "<path d=\"M0 -26C-15 -32 -15 -48 0 -58C15 -48 15 -32 0 -26z\" fill=\"#A9D45C\"/><path d=\"M0 -12C8 -22 20 -22 26 -18C20 -8 10 -6 0 -12z\" fill=\"#8FC043\"/>",
        )
        // Snippets fly from the scissors.
        let s = (ms - cut) / 700
        guard s > 0, s < 1 else { continue }
        for j in 0..<3 {
            out += at(end.x + Double(j - 1) * 46 * s, end.y - 50 * s + 190 * s * s, Double(j * 70) + 300 * s, 1 - s * 0.4, "<path d=\"M-6 0Q0 -6 6 0Q0 6 -6 0z\" fill=\"#8FC043\"/>")
        }
    }
    // The scissors go from one shoot to the next, and close there.
    let here = between(ms, 350, 850) * (1 - between(ms, 3000, 3500))
    if here <= 0 || shoots.isEmpty { return out }
    let path = max(0, min(Double(shoots.count) - 1, (ms - 1000) / step))
    let i = max(0, min(shoots.count - 2, Int(path.rounded(.down))))
    let a = shoots[i]
    let b = shoots.count > i + 1 ? shoots[i + 1] : shoots[0]
    let k = between(path - Double(i), 0.25, 1)
    let closing = abs(cos(path.truncatingRemainder(dividingBy: 1) * .pi))
    let beat = ms < 1000 ? 1 : ms > 1000 + Double(shoots.count - 1) * step + 200 ? 0.4 : closing < 0.5 ? 1 : 1 - closing
    let open = 6 + 24 * beat
    return out + at(
        a.x + (b.x - a.x) * k + 34 + (1 - here) * 130, a.y + (b.y - a.y) * k - 4 - (1 - here) * 60, 8, 0.95,
        "\(blade(1, open: open))\(blade(-1, open: open))<circle cx=\"0\" cy=\"0\" r=\"4\" fill=\"#5A6A80\"/>",
    )
}

/// What happens in front of a photo, and how the photo itself moves (in units of the drawing).
public struct PhotoMoment: Sendable {
    public let scene: String
    public let up: Double
    public let turn: Double
    public let stretch: Double
}

extension ActMoment {
    /// The same for a plant that is shown as a photo.
    public var onPhoto: PhotoMoment {
        let pose = pose
        return PhotoMoment(scene: around(.onPhoto), up: pose.lift * 44, turn: pose.swing + pose.lean * 0.6, stretch: pose.stretch)
    }

    /// What happens in front of the plant.
    func around(_ place: Place) -> String {
        let scene = switch act {
        case .watered: pour(ms, food: false, place)
        case .fertilised: pour(ms, food: true, place)
        case .pestTreated: bugs(ms, place, lean: pose.lean)
        case .pruned: haircut(ms, place)
        case .repotted: ""
        }
        return scene + (ms > act.happy ? stars(ms, act.happy, act.milliseconds, place) : "")
    }
}
