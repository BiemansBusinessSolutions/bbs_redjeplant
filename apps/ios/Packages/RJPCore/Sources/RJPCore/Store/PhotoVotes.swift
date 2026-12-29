import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Likes and dislikes of the photos of a plant. The server only gets a random number that this phone makes for one photo,
/// so votes for different photos cannot be put together. What was voted here stays on the phone, for the buttons.
public actor PhotoVotes {
    private struct Mine: Codable {
        let voter: String
        let vote: Int
    }

    private let file: URL
    private let send: Site.Send
    private var kept: [String: Mine]?

    public init(file: URL, send: @escaping Site.Send) { (self.file, self.send) = (file, send) }

    private func mine() -> [String: Mine] {
        if let kept { return kept }
        let read = (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode([String: Mine].self, from: $0) } ?? [:]
        kept = read
        return read
    }

    /// 1 or -1 per photo that was voted on here, 0 when that was taken back.
    public func votes() -> [String: Int] { mine().mapValues(\.vote) }

    private func keep(_ photo: String, _ voter: String, _ vote: Int) {
        var all = mine()
        all[photo] = Mine(voter: voter, vote: vote)
        kept = all
        try? JSONEncoder().encode(all).write(to: file, options: .atomic)
    }

    /// Throws when the server did not take it; the vote is then as it was. Kept before it is sent: whoever leaves or presses
    /// again before the answer must still have the number, or the vote cannot be taken back.
    public func vote(_ photo: String, _ vote: Int) async throws {
        let before = mine()[photo]?.vote ?? 0
        let voter = mine()[photo]?.voter ?? (0..<16).map { _ in String(format: "%02x", UInt8.random(in: .min ... .max)) }.joined()
        guard let url = URL(string: "\(Site.url)/v1/gallery/votes/\(photo)") else { throw Site.Unreachable() }
        var request = URLRequest(url: url)
        request.httpMethod = "PUT"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = Data(JSON.object(["voter": .string(voter), "vote": .number(Double(vote))]).text.utf8)
        keep(photo, voter, vote)
        do {
            guard try await send(request, 1024).status == 200 else { throw Site.Unreachable() }
        } catch {
            keep(photo, voter, before)
            throw error
        }
    }

    /// The score per photo of a plant. Empty when the server cannot be reached: the photos then keep their own order.
    public func scores(_ species: String) async -> [String: Int] {
        guard let url = URL(string: "\(Site.url)/v1/gallery/scores/\(species)") else { return [:] }
        var request = URLRequest(url: url, timeoutInterval: 3)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let answer = try? await send(request, 64 * 1024), answer.status == 200 else { return [:] }
        return (try? JSON.parse(answer.body))?["scores"]?.object?.compactMapValues(\.int) ?? [:]
    }

    /// Best score first; photos with the same score keep their order.
    public static func order(_ photos: [SpeciesImage], by scores: [String: Int]) -> [SpeciesImage] {
        photos.enumerated().sorted { a, b in
            let (x, y) = (scores[a.element.id] ?? 0, scores[b.element.id] ?? 0)
            return x == y ? a.offset < b.offset : x > y
        }.map(\.element)
    }

    /// Puts each photo in the shortest column, so that the first photos stay at the top.
    public static func columns(_ photos: [SpeciesImage], _ count: Int) -> [[SpeciesImage]] {
        var columns = Array(repeating: (height: 0.0, photos: [SpeciesImage]()), count: count)
        for photo in photos {
            let shortest = columns.indices.min { columns[$0].height < columns[$1].height }!
            columns[shortest].photos.append(photo)
            columns[shortest].height += Double(photo.height) / Double(photo.width) + 0.2 // 0.2: the line below a photo
        }
        return columns.map(\.photos)
    }
}
