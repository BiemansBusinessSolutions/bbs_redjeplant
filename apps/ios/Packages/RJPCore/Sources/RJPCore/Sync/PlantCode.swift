import Foundation

/// Why a text is not a code: too few or many names, a name that is not in the list, or a name or the order is wrong.
public enum CodeProblem: Error, Hashable {
    case count(Int)
    case unknown(String)
    case check
}

/// The plant code: twelve plant names that open a garden (shared/sync/SPEC.md §1). A code is 14 random bytes.
public struct PlantCode: Sendable {
    public static let length = 12
    static let bytes = 14
    private static let link = "https://redjeplant.nl/sync#"

    /// The 1024 names, in alphabetical order.
    public let names: [String]
    private let small: [String]

    /// `list` is shared/sync/plants.txt.
    public init(list: String) throws {
        names = list.split(separator: "\n").map(String.init)
        try require(names.count == 1024, "plants.txt has \(names.count) names")
        small = names.map { $0.lowercased() }
    }

    public static func random() -> Data {
        var random = SystemRandomNumberGenerator()
        return Data((0..<bytes).map { _ in UInt8.random(in: 0...255, using: &random) })
    }

    /// The twelve names of a code.
    public func names(of code: Data) -> [String] {
        precondition(code.count == Self.bytes, "a code has 14 bytes")
        let all = [UInt8](code) + [Self.check(code)]
        return (0..<Self.length).map { i in
            let n = (0..<10).reduce(0) { n, bit in
                let at = i * 10 + bit
                return n << 1 | Int(all[at / 8] >> (7 - at % 8) & 1)
            }
            return names[n]
        }
    }

    public func link(to code: Data) -> String { Self.link + names(of: code).joined(separator: "-").lowercased() }

    private static func check(_ code: Data) -> UInt8 { sha256(code)[0] }

    /// Without accents, in lower case.
    private static func plain(_ text: String) -> String {
        String(String.UnicodeScalarView(text.decomposedStringWithCanonicalMapping.unicodeScalars.filter { !$0.properties.generalCategory.isMark })).lowercased()
    }

    /// The names in the list that start with what somebody typed so far.
    public func suggest(_ typed: String) -> [String] {
        let start = Self.plain(typed.trimmingCharacters(in: .whitespacesAndNewlines))
        return start.isEmpty ? [] : names.indices.filter { small[$0].hasPrefix(start) }.map { names[$0] }
    }

    /// The plant that a word means: four letters are enough, and more letters have to fit.
    public func find(_ word: String) -> String? { index(word).map { names[$0] } }

    private func index(_ word: String) -> Int? {
        let word = Self.plain(word)
        return word.count < 4 ? nil : small.firstIndex { $0.hasPrefix(word) }
    }

    /// The words in what somebody typed or pasted: a list with numbers, one name per line, or the link.
    public static func words(_ text: String) -> [String] {
        let names = text.firstIndex(of: "#").map { text[text.index(after: $0)...] } ?? text[...]
        let bare = String.UnicodeScalarView(names.decomposedStringWithCanonicalMapping.unicodeScalars.filter { !$0.properties.generalCategory.isMark })
        return bare.split { !$0.properties.generalCategory.isLetter }.map { String(String.UnicodeScalarView($0)) }
    }

    public func read(_ text: String) throws(CodeProblem) -> Data {
        var numbers: [Int] = []
        for word in Self.words(text) {
            guard let number = index(word) else { throw .unknown(word) }
            numbers.append(number)
        }
        guard numbers.count == Self.length else { throw .count(numbers.count) }
        var all = [UInt8](repeating: 0, count: Self.bytes + 1)
        for (i, number) in numbers.enumerated() {
            for bit in 0..<10 where number >> (9 - bit) & 1 == 1 {
                let at = i * 10 + bit
                all[at / 8] |= 1 << (7 - at % 8)
            }
        }
        let code = Data(all.dropLast())
        guard Self.check(code) == all.last else { throw .check }
        return code
    }
}

private extension Unicode.GeneralCategory {
    var isMark: Bool { [.nonspacingMark, .spacingMark, .enclosingMark].contains(self) }
    var isLetter: Bool { [.uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter].contains(self) }
}
