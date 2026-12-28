import RJPCore
import SwiftUI

/// Space between the text and the edge of the screen.
let gutter: CGFloat = 20
/// The widest a column of text gets.
let pageWidth: CGFloat = 640

/// The one thing to do on a screen.
struct MainButtonStyle: ButtonStyle {
    var wide = false
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .type(.title).multilineTextAlignment(.center)
            .padding(.horizontal, 24).padding(.vertical, 12)
            .frame(maxWidth: wide ? .infinity : nil, minHeight: 60)
            .foregroundStyle(Rjp.onPrimary)
            .background(Rjp.primary, in: .rect(cornerRadius: Corner.medium))
            .opacity(enabled ? configuration.isPressed ? 0.8 : 1 : 0.4)
    }
}

/// Any other action.
struct LineButtonStyle: ButtonStyle {
    var wide = false
    var height: CGFloat = 48
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .type(.label).multilineTextAlignment(.center)
            .padding(.horizontal, 16).padding(.vertical, 8)
            .frame(maxWidth: wide ? .infinity : nil, minHeight: height)
            .overlay { RoundedRectangle(cornerRadius: Corner.medium).strokeBorder(Rjp.text, lineWidth: 2) }
            .contentShape(.rect(cornerRadius: Corner.medium))
            .opacity(enabled ? configuration.isPressed ? 0.6 : 1 : 0.4)
    }
}

/// An underlined text to press.
struct LinkButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .underline().multilineTextAlignment(.leading)
            .frame(minHeight: 48, alignment: .leading)
            .contentShape(.rect)
            .opacity(configuration.isPressed ? 0.6 : 1)
    }
}

/// A part of a picture or a row that can be pressed, without a look of its own.
struct PressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View { configuration.label.contentShape(.rect).opacity(configuration.isPressed ? 0.7 : 1) }
}

extension ButtonStyle where Self == MainButtonStyle {
    static var main: MainButtonStyle { MainButtonStyle() }
    static var mainWide: MainButtonStyle { MainButtonStyle(wide: true) }
}
extension ButtonStyle where Self == LineButtonStyle {
    static var line: LineButtonStyle { LineButtonStyle() }
    static var lineTall: LineButtonStyle { LineButtonStyle(height: 60) }
    static var lineWide: LineButtonStyle { LineButtonStyle(wide: true, height: 60) }
}
extension ButtonStyle where Self == LinkButtonStyle { static var link: LinkButtonStyle { LinkButtonStyle() } }
extension ButtonStyle where Self == PressStyle { static var press: PressStyle { PressStyle() } }

/// One of a few choices, or a filter: filled when it is on.
struct Chip: View {
    let text: String
    let on: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(text).type(.label).padding(14)
                .foregroundStyle(on ? Rjp.ground : Rjp.text)
                .background(on ? Rjp.text : .clear, in: .rect(cornerRadius: Corner.medium))
                .overlay { RoundedRectangle(cornerRadius: Corner.medium).strokeBorder(Rjp.text, lineWidth: 2) }
        }
        .buttonStyle(.press)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// A screen of one page that scrolls, on the ground of the app. The way back is the system's own button.
struct Page<Content: View>: View {
    /// What the way back to this page says to VoiceOver.
    let title: String
    @ViewBuilder let content: Content

    var body: some View {
        ScrollView { VStack(spacing: 0) { content }.frame(maxWidth: .infinity) }
            .scrollDismissesKeyboard(.interactively)
            .swinging()
            .pageGround(title)
    }
}

extension View {
    /// The ground of the app, with the bar at the top see-through and without a title: the page has its own heading.
    func pageGround(_ title: String) -> some View {
        frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Rjp.ground.ignoresSafeArea())
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .principal) { Color.clear.frame(width: 1, height: 1).accessibilityHidden(true) } }
    }

    /// A column of text in the middle of the page.
    func column() -> some View { frame(maxWidth: pageWidth, alignment: .leading).padding(.horizontal, gutter).frame(maxWidth: .infinity) }
}

/// The top of a page: a ground of colour up to and behind the status bar, with a darker floor for pots to stand on.
struct Stage<Content: View>: View {
    var ground = Rjp.stage
    var floor = Rjp.stageFloor
    var floorHeight: CGFloat = 0
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .column()
            // To the edges of the screen, also where the system keeps room at the side.
            .background(alignment: .bottom) { floor.frame(height: floorHeight).padding(.horizontal, -200) }
            // Further up than the page can be pulled down.
            .background { ground.padding(.top, -1200).padding(.horizontal, -200) }
    }
}

/// A part of a page under its own heading.
struct PageSection<Content: View, Action: View>: View {
    let title: String
    let content: Content
    /// Next to the heading.
    let action: Action

    init(_ title: String, @ViewBuilder content: () -> Content, @ViewBuilder action: () -> Action = { EmptyView() }) {
        (self.title, self.content, self.action) = (title, content(), action())
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(title).heading(.headline).padding(.bottom, 4).frame(maxWidth: .infinity, alignment: .leading)
                action
            }
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.top, 36)
    }
}

/// A fact with its name in front of it.
struct FactRow: View {
    let name: String
    let value: String
    init(_ name: String, _ value: String) { (self.name, self.value) = (name, value) }

    var body: some View {
        VStack(spacing: 0) {
            Columns(first: 0.42, spacing: 16) {
                Text(name.hyphenated).foregroundStyle(Rjp.muted).frame(maxWidth: .infinity, alignment: .leading)
                Text(value).frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.vertical, 10)
            Line()
        }
        .accessibilityElement(children: .combine)
    }
}

struct Line: View {
    var body: some View { Rjp.text.opacity(0.18).frame(height: 1).accessibilityHidden(true) }
}

/// Two views next to each other; the first gets this share of the width.
struct Columns: Layout {
    let first: CGFloat
    var spacing: CGFloat = 0
    var centred = false

    private func widths(_ total: CGFloat) -> [CGFloat] {
        let room = max(0, total - spacing)
        return [room * first, room * (1 - first)]
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions(by: CGSize(width: 320, height: 0)).width
        let heights = zip(subviews, widths(width)).map { $0.sizeThatFits(ProposedViewSize(width: $1, height: nil)).height }
        return CGSize(width: width, height: heights.max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        for (view, width) in zip(subviews, widths(bounds.width)) {
            let size = ProposedViewSize(width: width, height: nil)
            view.place(at: CGPoint(x: x, y: centred ? bounds.midY : bounds.minY), anchor: centred ? .leading : .topLeading, proposal: size)
            x += width + spacing
        }
    }
}

/// Views next to each other, and on the next line when they no longer fit.
struct Flow: Layout {
    var spacing: CGFloat = 8

    private func place(_ width: CGFloat, _ subviews: Subviews) -> (places: [CGRect], size: CGSize) {
        var places: [CGRect] = []
        var (x, y, line, widest) = (CGFloat(0), CGFloat(0), CGFloat(0), CGFloat(0))
        for view in subviews {
            let ideal = view.sizeThatFits(.unspecified)
            let size = ideal.width <= width ? ideal : view.sizeThatFits(ProposedViewSize(width: width, height: nil))
            if x > 0, x + size.width > width { (x, y, line) = (0, y + line + spacing, 0) }
            places.append(CGRect(x: x, y: y, width: min(size.width, width), height: size.height))
            x += size.width + spacing
            (line, widest) = (max(line, size.height), max(widest, x - spacing))
        }
        return (places, CGSize(width: min(widest, width), height: y + line))
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize { place(proposal.width ?? .infinity, subviews).size }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, place) in zip(subviews, place(bounds.width, subviews).places) {
            view.place(at: CGPoint(x: bounds.minX + place.minX, y: bounds.minY + place.minY), proposal: ProposedViewSize(place.size))
        }
    }
}

/// Plants on shelves. In each row all are as high as the highest, so that the shelf runs on; `empty` fills the places after
/// the last.
struct Shelves<Item: Identifiable, Cell: View, Empty: View>: View {
    let items: [Item]
    let columns: Int
    @ViewBuilder let cell: (Item) -> Cell
    @ViewBuilder let empty: () -> Empty

    private struct Row: Identifiable {
        let items: [Item]
        var id: Item.ID { items[0].id }
    }
    private var rows: [Row] { stride(from: 0, to: items.count, by: columns).map { Row(items: Array(items[$0..<min($0 + columns, items.count)])) } }

    var body: some View {
        LazyVStack(spacing: 0) {
            ForEach(rows) { row in
                HStack(alignment: .top, spacing: 0) {
                    ForEach(row.items) { cell($0).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top) }
                    ForEach(row.items.count..<columns, id: \.self) { _ in empty().frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top) }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

/// How many plants stand next to each other on a screen of this width.
func columnsFor(_ width: CGFloat) -> Int { min(6, max(2, Int(width / 170))) }

/// Why there is nothing to show.
struct Notice: View {
    let text: String
    init(_ text: String) { self.text = text }

    var body: some View { Page(title: "") { Text(text).column().padding(.top, 12) } }
}

/// A text field under its label.
struct Field: View {
    let name: String
    @Binding var text: String

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(name).type(.titleSmall).accessibilityHidden(true)
            TextField("", text: $text).fieldLook().accessibilityLabel(name)
        }
        .padding(.bottom, 8)
    }
}

extension View {
    func fieldLook(wrong: Bool = false) -> some View {
        padding(.horizontal, 14).frame(minHeight: 52)
            .background(Rjp.surface, in: .rect(cornerRadius: Corner.small))
            .overlay { RoundedRectangle(cornerRadius: Corner.small).strokeBorder(wrong ? Rjp.warning : Rjp.muted, lineWidth: wrong ? 2 : 1) }
    }

    /// A card on the ground.
    func card() -> some View { padding(20).frame(maxWidth: .infinity, alignment: .leading).background(Rjp.surface, in: .rect(cornerRadius: Corner.medium)) }
}

/// A short message at the bottom of the screen, with a way to undo what it is about.
struct Toast: Identifiable {
    let id = UUID()
    let text: String
    var undo: (() -> Void)?
}

private struct Toasting: ViewModifier {
    @Binding var toast: Toast?

    func body(content: Content) -> some View {
        content.safeAreaInset(edge: .bottom) {
            if let toast {
                HStack(spacing: 12) {
                    Text(toast.text).type(.bodyMedium).frame(maxWidth: .infinity, alignment: .leading)
                    if let undo = toast.undo {
                        Button(t("plants_undo")) {
                            undo()
                            self.toast = nil
                        }
                        .buttonStyle(.link).type(.label)
                    }
                }
                .padding(.horizontal, 18).padding(.vertical, 6).frame(minHeight: 56)
                .foregroundStyle(Rjp.ground)
                .background(Rjp.text, in: .rect(cornerRadius: Corner.medium))
                .padding(.horizontal, 12).padding(.bottom, 8)
                .transition(.move(edge: .bottom).combined(with: .opacity))
                .id(toast.id)
                .task {
                    AccessibilityNotification.Announcement(toast.text).post()
                    try? await Task.sleep(for: .seconds(toast.undo == nil ? 4 : 10))
                    if !Task.isCancelled { self.toast = nil }
                }
            }
        }
        .animation(.snappy, value: toast?.id)
    }
}

extension View {
    func toast(_ toast: Binding<Toast?>) -> some View { modifier(Toasting(toast: toast)) }
}

extension View {
    /// A text that changes by itself, such as "Even kijken…".
    func announced() -> some View { accessibilityAddTraits(.updatesFrequently) }
}
