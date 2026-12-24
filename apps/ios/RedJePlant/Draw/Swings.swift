import RJPCore
import SwiftUI

/// The legs of the plants on the screen, which swing along with its scrolling.
@Observable
final class Swings {
    private(set) var legs = [Legs](repeating: .rest, count: Swing.pairs.count)

    @ObservationIgnored private var pairs = Swing.pairs
    @ObservationIgnored private var count = 0
    /// How far the page went up since the last step, in points.
    @ObservationIgnored private var moved: CGFloat = 0
    @ObservationIgnored private var running: Task<Void, Never>?

    /// The pair of legs for one more drawing.
    func next() -> Int {
        count += 1
        return count % pairs.count
    }

    func scrolled(_ by: CGFloat) {
        // Another page, or a jump to a part of this one, is not scrolling.
        guard abs(by) < 800 else { return }
        moved += by
        if running == nil { running = Task { await run() } }
    }

    private func run() async {
        var last = ContinuousClock.now
        var speed = 0.0
        repeat {
            try? await Task.sleep(for: .milliseconds(16))
            let now = ContinuousClock.now
            let seconds = min(0.05, max(0.001, (now - last) / .seconds(1)))
            last = now
            speed += (Double(moved) / seconds - speed) * min(1, seconds * 24)
            moved = 0
            for i in pairs.indices { pairs[i].step(speed, seconds) }
            legs = pairs.map(\.legs)
        } while abs(speed) >= 2 || !pairs.allSatisfy { $0.still }
        legs = legs.map { _ in .rest }
        running = nil
    }
}

private struct Swinging: ViewModifier {
    @Environment(Swings.self) private var swings
    @Environment(\.accessibilityReduceMotion) private var still

    func body(content: Content) -> some View {
        content.onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y } action: { old, new in
            if !still { swings.scrolled(new - old) }
        }
    }
}

extension View {
    /// Lets the legs of the plants swing along when this scrolls.
    func swinging() -> some View { modifier(Swinging()) }
}

/// The legs of a plant that is at rest, over a drawing that is this wide.
struct SwingingLegs: View {
    let seat: Seat
    let width: CGFloat
    @Environment(Swings.self) private var swings
    @State private var pair: Int?

    var body: some View {
        let svg = seat.legs(pair.map { swings.legs[$0] } ?? .rest)
        SvgScene(shapes: (try? Svg.shapes(svg)) ?? [], ink: CGColor(gray: 0, alpha: 1), width: width)
            .onAppear { if pair == nil { pair = swings.next() } }
    }
}
