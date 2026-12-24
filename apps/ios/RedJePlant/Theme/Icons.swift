import RJPCore
import SwiftUI

/// A line icon of shared/icons/actions.json, in the colour of the text. It grows with the letters, but not without end.
struct ActionIcon: View {
    let name: String
    var size: CGFloat = 26
    @ScaledMetric(relativeTo: .body) private var scale: CGFloat = 1

    init(_ name: String, size: CGFloat = 26) { (self.name, self.size) = (name, size) }

    private static let icons: [String: Path] = (Bundled.json("design/actions.json")["icons"]?.object ?? [:]).mapValues { lines in
        var all = Path()
        for line in lines.array ?? [] { if let d = line.string, let steps = try? Svg.path(d) { all.addPath(Path(SvgRenderer.path(steps))) } }
        return all
    }

    var body: some View {
        let side = size * min(scale, 1.5)
        Canvas { context, size in
            context.scaleBy(x: size.width / 24, y: size.height / 24)
            if let path = Self.icons[name] { context.stroke(path, with: .foreground, style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)) }
        }
        .frame(width: side, height: side)
        .accessibilityHidden(true)
    }
}

/// An icon with words next to it, for in a button.
struct ActionLabel: View {
    let icon: String
    let text: String

    init(_ text: String, _ icon: String) { (self.text, self.icon) = (text, icon) }

    var body: some View {
        HStack(spacing: 10) {
            ActionIcon(icon, size: 24)
            Text(text)
        }
    }
}

/// A button that is an icon. VoiceOver reads its name; `word` writes it next to the icon. When a button may be without words
/// is in shared/icons/README.md.
struct IconButton: View {
    /// `quiet` has no border, `main` is what most people come for, `due` is what the plant needs today.
    enum Look { case line, quiet, main, due }

    let icon: String
    let name: String
    var look = Look.line
    var word = false
    var wide = false
    var height: CGFloat = 52
    var size: CGFloat = 26
    let action: () -> Void
    @Environment(\.isEnabled) private var enabled

    init(_ icon: String, _ name: String, look: Look = .line, word: Bool = false, wide: Bool = false, height: CGFloat = 52, size: CGFloat = 26, action: @escaping () -> Void) {
        (self.icon, self.name, self.look, self.word, self.wide, self.height, self.size, self.action) = (icon, name, look, word, wide, height, size, action)
    }

    private var ground: Color {
        switch look {
        case .line, .quiet: .clear
        case .main: Rjp.primary
        case .due: Rjp.accent
        }
    }
    private var ink: Color {
        switch look {
        case .line, .quiet: Rjp.text
        case .main: Rjp.onPrimary
        case .due: Rjp.onAccent
        }
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                ActionIcon(icon, size: size)
                if word { Text(name).type(.label).lineLimit(1).fixedSize() }
            }
            .padding(.leading, word ? 12 : 8).padding(.trailing, word ? 16 : 8)
            .frame(minWidth: 52, maxWidth: wide ? .infinity : nil, minHeight: height)
            .foregroundStyle(ink)
            .background(ground, in: .rect(cornerRadius: Corner.medium))
            .overlay { if look == .line { RoundedRectangle(cornerRadius: Corner.medium).strokeBorder(Rjp.text, lineWidth: 2) } }
        }
        .buttonStyle(.press)
        .opacity(enabled ? 1 : 0.4)
        .accessibilityLabel(name)
        // With large letters, holding a finger on it shows its name.
        .accessibilityShowsLargeContentViewer { Text(name) }
    }
}

/// A heading that opens and closes what is below it.
struct Disclosure: View {
    let text: String
    @Binding var open: Bool

    init(_ text: String, open: Binding<Bool>) { (self.text, _open) = (text, open) }

    var body: some View {
        Button { open.toggle() } label: {
            HStack(spacing: 8) {
                ActionIcon("more", size: 20).rotationEffect(.degrees(open ? 45 : 0))
                Text(text).type(.label).multilineTextAlignment(.leading)
            }
            .frame(minHeight: 48, alignment: .leading)
        }
        .buttonStyle(.press)
        .animation(.snappy, value: open)
    }
}
