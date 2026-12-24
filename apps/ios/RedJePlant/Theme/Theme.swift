import RJPCore
import SwiftUI

/// The colour roles of docs/design/drawn-plants.md; the values come from shared/design-tokens.
enum Rjp {
    static let primary = colour("primary")
    static let onPrimary = colour("on-primary")
    /// The ground of most screens, and the darker `floor` that pots stand on.
    static let ground = colour("background")
    static let floor = colour("floor")
    static let surface = colour("surface")
    static let text = colour("text")
    static let muted = colour("text-muted")
    /// Toxic, or needs attention.
    static let warning = colour("warning")
    /// What is due today.
    static let accent = colour("accent")
    static let onAccent = colour("on-accent")
    /// The ground of one plant's page.
    static let stage = colour("stage")
    static let stageFloor = colour("stage-floor")
    /// The shelf in My plants.
    static let shelf = colour("shelf")
    static let onShelf = colour("on-shelf")

    private static let tokens = Bundled.json("design/tokens.json")["color"]

    private static func colour(_ role: String) -> Color {
        func value(_ theme: String) -> UIColor {
            guard let text = tokens?[theme]?[role]?["$value"]?.string, case .rgb(let r, let g, let b, let a)? = try? Svg.colour(text) else { fatalError("no colour \(role)") }
            return UIColor(red: r, green: g, blue: b, alpha: a)
        }
        let (light, dark) = (value("light"), value("dark"))
        return Color(uiColor: UIColor { @Sendable traits in traits.userInterfaceStyle == .dark ? dark : light })
    }
}

/// The type of the app: Rethink Sans, with sizes that follow the text size of the phone.
struct TypeStyle {
    enum Weight: String { case regular = "Regular", semibold = "SemiBold", bold = "Bold", extrabold = "ExtraBold" }

    let size: CGFloat
    let line: CGFloat
    var weight = Weight.regular
    var spacing: CGFloat = 0

    static let displayLarge = heading(54, 52, -0.05)
    static let displayMedium = heading(46, 45, -0.045)
    static let displaySmall = heading(38, 38, -0.045)
    static let headlineLarge = heading(34, 35, -0.04)
    static let headline = heading(29, 31, -0.04)
    static let headlineSmall = heading(26, 28, -0.035)
    static let titleLarge = heading(21, 24, -0.02)
    static let title = TypeStyle(size: 18, line: 22, weight: .bold)
    static let titleSmall = TypeStyle(size: 17, line: 22, weight: .bold)
    static let body = TypeStyle(size: 17, line: 25)
    static let bodyMedium = TypeStyle(size: 16, line: 22)
    static let bodySmall = TypeStyle(size: 15, line: 21)
    static let label = TypeStyle(size: 17, line: 22, weight: .semibold)
    static let labelSmall = TypeStyle(size: 14, line: 18, weight: .semibold)

    private static func heading(_ size: CGFloat, _ line: CGFloat, _ spacing: CGFloat) -> TypeStyle {
        TypeStyle(size: size, line: line, weight: .extrabold, spacing: spacing)
    }

    /// A long name must not push the plant itself off the screen.
    static func name(_ name: String) -> TypeStyle { name.count <= 12 ? displayLarge : name.count <= 20 ? displayMedium : displaySmall }
}

private struct Typed: ViewModifier {
    let style: TypeStyle
    @ScaledMetric(relativeTo: .body) private var scale: CGFloat = 1

    func body(content: Content) -> some View {
        // Headings are large already.
        let factor = style.size > 24 ? min(scale, 1.5) : scale
        content
            .font(.custom("RethinkSans-\(style.weight.rawValue)", fixedSize: style.size * factor))
            .tracking(style.size * factor * style.spacing)
            .lineHeight(.exact(points: style.line * factor))
    }
}

extension View {
    func type(_ style: TypeStyle) -> some View { modifier(Typed(style: style)) }

    /// A heading, also for VoiceOver.
    func heading(_ style: TypeStyle) -> some View { type(style).fixedSize(horizontal: false, vertical: true).accessibilityAddTraits(.isHeader) }
}

enum Corner {
    static let small: CGFloat = 10
    static let medium: CGFloat = 16
    static let large: CGFloat = 22
}
