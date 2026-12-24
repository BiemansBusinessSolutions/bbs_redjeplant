import Foundation

/// One pair of legs on springs: they swing along when somebody scrolls, like those of children on a swing. A port of
/// apps/web/src/lib/draw/swing.ts.
public struct Swing: Sendable {
    /// How fast they swing.
    private let pace: Double
    /// 1 or -1: which way they go first.
    private let side: Double
    /// How far the legs are apart and how far they both hang to one side, in degrees, and how fast that changes.
    private var (open, opening, aside, going) = (0.0, 0.0, 0.0, 0.0)

    private init(_ pace: Double, _ side: Double) { (self.pace, self.side) = (pace, side) }

    /// Not all in step.
    public static let pairs = [Swing(13, 1), Swing(15, -1), Swing(11.5, -1), Swing(14, 1)]

    /// `speed`: how fast the page goes up, in points per second. When it comes down the legs fly up.
    public mutating func step(_ speed: Double, _ seconds: Double) {
        let wide = speed < 0 ? min(80, -speed / 22) : min(34, speed / 50)
        let far = side * min(40, max(-40, speed / 45))
        let k = pace * pace
        let brake = 0.26 * pace
        var left = seconds
        while left > 0 {
            let dt = min(left, 1.0 / 120)
            opening += (k * (wide - open) - brake * opening) * dt
            open += opening * dt
            going += (k * (far - aside) - brake * going) * dt
            aside += going * dt
            left -= 1.0 / 120
        }
    }

    public var still: Bool { abs(open) + abs(aside) < 0.4 && abs(opening) + abs(going) < 4 }

    public var legs: Legs {
        let apart = min(112, max(-22, open))
        // The feet come after.
        let shins = min(65, max(-65, opening * 0.06))
        let both = min(45, max(-45, going * 0.06))
        let (left, right) = (Legs.rest.left, Legs.rest.right)
        return Legs(
            left: Leg(left.thigh + apart + aside, left.shin - shins - both), right: Leg(right.thigh - apart + aside, right.shin + shins - both),
        )
    }
}
