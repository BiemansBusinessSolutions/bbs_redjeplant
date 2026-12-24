import RJPCore
import SwiftUI

/// What was just done for a plant. Its drawing shows it once: for the next time there is a new one.
final class Done: Identifiable {
    let act: Act
    private(set) var shown = false

    /// Nil for a care event without anything to see.
    init?(_ careEvent: String) {
        guard let act = Act(rawValue: careEvent) else { return nil }
        self.act = act
    }

    /// Gives every frame its moment, and returns when it is over. True when it was seen to the end.
    func play(_ frame: (ActMoment) async -> Void) async -> Bool {
        if shown { return false }
        shown = true
        let start = ContinuousClock.now
        while !Task.isCancelled {
            let ms = (ContinuousClock.now - start) / .milliseconds(1)
            if ms >= act.milliseconds { return true }
            await frame(ActMoment(act, ms))
            try? await Task.sleep(for: .milliseconds(12))
        }
        return false
    }
}

/// Shapes in the units of a plant drawing, over a drawing that is this wide. They may stand far outside it.
struct SvgScene: View {
    let shapes: [SvgShape]
    let ink: CGColor
    let width: CGFloat
    /// Room around the drawing, in its units: a can comes from the right and a plant is lifted out at the top.
    private let room: CGFloat = 160

    var body: some View {
        let scale = width / 300
        Canvas { context, _ in
            context.scaleBy(x: scale, y: scale)
            context.translateBy(x: room, y: room)
            context.withCGContext { SvgRenderer.draw(shapes, in: $0, ink: ink) }
        }
        .frame(width: (300 + 2 * room) * scale, height: (400 + 2 * room) * scale)
        .offset(x: -room * scale, y: -room * scale)
        .allowsHitTesting(false)
    }
}

/// A photo of a plant, with what was just done for it in front of it.
private struct DoneOnPhoto: ViewModifier {
    let done: Done?
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var now: (moment: PhotoMoment, shapes: [SvgShape])?
    @State private var size = CGSize.zero

    func body(content: Content) -> some View {
        content
            .scaleEffect(x: 1, y: now?.moment.stretch ?? 1, anchor: .bottom)
            .rotationEffect(.degrees(now?.moment.turn ?? 0), anchor: .bottom)
            .offset(y: -(now?.moment.up ?? 0) / 400 * size.height)
            .onGeometryChange(for: CGSize.self) { $0.size } action: { size = $0 }
            .overlay(alignment: .topLeading) { if let now { SvgScene(shapes: now.shapes, ink: CGColor(gray: 0, alpha: 1), width: size.width) } }
            .task(id: done?.id) {
                now = nil
                guard let done, !still else { return }
                _ = await done.play { moment in
                    let photo = moment.onPhoto
                    now = (photo, (try? Svg.shapes(photo.scene)) ?? [])
                }
                // A new one has already begun when this one was stopped.
                if !Task.isCancelled { now = nil }
            }
    }
}

extension View {
    func doneOnPhoto(_ done: Done?) -> some View { modifier(DoneOnPhoto(done: done)) }
}
