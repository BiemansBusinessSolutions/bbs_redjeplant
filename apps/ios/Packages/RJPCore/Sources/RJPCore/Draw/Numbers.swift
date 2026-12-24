import Foundation

// Numbers as the TypeScript renderer prints them.

func rad(_ degrees: Double) -> Double { degrees * .pi / 180 }

/// Rounds to a whole number as JavaScript and Kotlin do: halves go up, also below zero.
func rounded(_ v: Double) -> Int {
    let below = v.rounded(.down)
    return Int(v - below >= 0.5 ? below + 1 : below)
}

/// At most one decimal: keeps the markup short.
func n(_ v: Double) -> String { decimals(v, 10, 1) }
func n2(_ v: Double) -> String { decimals(v, 100, 2) }
func n3(_ v: Double) -> String { decimals(v, 1000, 3) }

private func decimals(_ v: Double, _ factor: Int, _ places: Int) -> String {
    let all = rounded(v * Double(factor))
    let sign = all < 0 ? "-" : ""
    let whole = abs(all) / factor
    var rest = abs(all) % factor
    if rest == 0 { return "\(sign)\(whole)" }
    var digits = places
    while rest % 10 == 0 { (rest, digits) = (rest / 10, digits - 1) }
    return "\(sign)\(whole).\(pad(rest, digits))"
}

/// A number as it is, without ".0".
func raw(_ v: Double) -> String { Int(exactly: v).map(String.init) ?? "\(v)" }
