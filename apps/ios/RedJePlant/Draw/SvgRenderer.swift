import CoreGraphics
import RJPCore
import SwiftUI

/// Paints what `Svg` reads.
nonisolated enum SvgRenderer {
    static func path(_ steps: [PathStep]) -> CGPath {
        let path = CGMutablePath()
        for step in steps {
            switch step {
            case .move(let x, let y): path.move(to: CGPoint(x: x, y: y))
            case .line(let x, let y): path.addLine(to: CGPoint(x: x, y: y))
            case .curve(let ax, let ay, let bx, let by, let x, let y):
                path.addCurve(to: CGPoint(x: x, y: y), control1: CGPoint(x: ax, y: ay), control2: CGPoint(x: bx, y: by))
            case .close: path.closeSubpath()
            }
        }
        return path
    }

    static func transform(_ m: RJPCore.Matrix) -> CGAffineTransform { CGAffineTransform(a: m.a, b: m.b, c: m.c, d: m.d, tx: m.tx, ty: m.ty) }

    private static func outline(_ outline: SvgOutline) -> CGPath {
        var matrix = transform(outline.matrix)
        let path = path(outline.path)
        return path.copy(using: &matrix) ?? path
    }

    static func colour(_ colour: SvgColour, ink: CGColor) -> CGColor {
        switch colour {
        case .ink: ink
        case .rgb(let r, let g, let b, let alpha): CGColor(srgbRed: r, green: g, blue: b, alpha: alpha)
        }
    }

    /// Paints with y going down. `ink` is the colour of the text around the drawing.
    static func draw(_ shapes: [SvgShape], in context: CGContext, ink: CGColor) {
        let everywhere = CGRect(x: -2000, y: -2000, width: 5000, height: 5000)
        for shape in shapes {
            context.saveGState()
            for clip in shape.clips {
                context.addPath(outline(clip))
                context.clip()
            }
            for hole in shape.holes {
                context.addRect(everywhere)
                context.addPath(outline(hole))
                context.clip(using: .evenOdd)
            }
            context.concatenate(transform(shape.matrix))
            let path = path(shape.path)
            if let fill = shape.fill {
                context.setFillColor(colour(fill, ink: ink))
                context.addPath(path)
                context.fillPath()
            }
            if let stroke = shape.stroke {
                context.setStrokeColor(colour(stroke.colour, ink: ink))
                context.setLineWidth(stroke.width)
                context.setLineCap(stroke.round ? .round : .butt)
                context.setLineJoin(stroke.round ? .round : .miter)
                context.setLineDash(phase: 0, lengths: stroke.dash.map { CGFloat($0) })
                context.addPath(path)
                context.strokePath()
            }
            context.restoreGState()
        }
    }

    /// An empty picture of this many pixels, with y going down.
    static func canvas(width: Int, height: Int) -> CGContext? {
        guard width > 0, height > 0, let space = CGColorSpace(name: CGColorSpace.sRGB), let context = CGContext(
            data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue,
        ) else { return nil }
        context.translateBy(x: 0, y: CGFloat(height))
        context.scaleBy(x: 1, y: -1)
        return context
    }
}

/// The icons of shared/icons/facts.json for values of the plant DB. A word always stands next to them.
struct FactIcon: View {
    let fact: String
    let value: String

    private struct Part { let path: Path; let colour: Color }
    private static let icons: [String: [Part]] = {
        let json = Bundled.json("design/facts.json")
        let colours = json["colors"]?.object ?? [:]
        return (json["icons"]?.object ?? [:]).mapValues { parts in
            (parts.array ?? []).compactMap { part in
                guard let d = part["d"]?.string, let steps = try? Svg.path(d), let name = part["fill"]?.string, let text = colours[name]?.string,
                      let colour = try? Svg.colour(text) else { return nil }
                return Part(path: Path(SvgRenderer.path(steps)), colour: Color(cgColor: SvgRenderer.colour(colour, ink: CGColor(gray: 0, alpha: 1))))
            }
        }
    }()

    var body: some View {
        Canvas { context, size in
            context.scaleBy(x: size.width / 32, y: size.height / 32)
            for part in Self.icons["\(fact).\(value)"] ?? [] { context.fill(part.path, with: .color(part.colour)) }
        }
        .aspectRatio(1, contentMode: .fit)
        .accessibilityHidden(true)
    }
}
