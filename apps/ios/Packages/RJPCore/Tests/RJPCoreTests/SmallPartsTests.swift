import Foundation
import Testing
@testable import RJPCore

struct IdsConformanceTests {
    @Test func uuidV5Vectors() throws {
        let v = try Shared.json("conformance/ids/uuidv5.json")
        #expect(v.text("namespace") == Uuids.plantNamespace)
        #expect(!v.list("cases").isEmpty)
        for c in v.list("cases") { #expect(try Uuids.v5(namespace: Uuids.plantNamespace, name: c.need("name", \.string)) == c.text("uuid")) }
    }

    @Test func uuidV7FormatVectors() throws {
        let v = try Shared.json("conformance/ids/uuidv7-format.json")
        #expect(!v.list("valid").isEmpty && !v.list("invalid").isEmpty)
        for s in v.list("valid").compactMap(\.string) { #expect(Uuids.isV7(s), "\(s)") }
        for s in v.list("invalid").compactMap(\.string) { #expect(!Uuids.isV7(s), "\(s)") }
    }

    @Test func generatedV7IsValidAndTimeOrdered() {
        let a = Uuids.v7(1_797_328_380_000)
        #expect(Uuids.isV7(a) && a < Uuids.v7(1_797_328_380_001))
        // 1797328380000 ms = 0x01a2791ea060: the first 48 bits, big-endian.
        #expect(a.hasPrefix("01a2791e-a060-7"))
    }
}

struct DatesTests {
    @Test func countsDaysAsTheCalendarDoes() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .gmt
        // From 1586: before that Foundation switches to the calendar of Julius Caesar.
        for epochDay in stride(from: -140_000, through: 200_000, by: 377) {
            let parts = calendar.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(epochDay) * 86_400))
            let date = LocalDate(epochDay: epochDay)
            #expect([date.year, date.month, date.day] == [parts.year, parts.month, parts.day])
            #expect(date.epochDay == epochDay)
        }
        #expect(LocalDate("2026-02-29") == nil && LocalDate("2028-02-29") != nil && LocalDate("2026-19-01") == nil && LocalDate("2026-1-01") == nil)
    }

    @Test func localTimestamps() throws {
        let zone = try #require(TimeZone(identifier: "Europe/Amsterdam"))
        func date(_ s: String) throws -> Date { try #require(ISO8601DateFormatter().date(from: s)) }
        #expect(LocalTime.local(try date("2026-01-29T23:30:00Z").addingTimeInterval(0.123), zone) == "2026-01-30T00:30:00+01:00")
        #expect(LocalTime.local(try date("2026-07-01T21:30:00Z"), zone) == "2026-07-01T23:30:00+02:00")
        #expect(LocalTime.utc(try date("2026-12-15T10:33:00Z")) == "2026-12-15T10:33:00.000Z")
        #expect(try LocalTime.date(of: "2026-01-30T00:30:00+01:00").description == "2026-01-30")
    }
}

/// Mirrors apps/web/test/legal.test.ts. Placeholder values only: real company details never go in this repo (charter §3.5).
struct LegalDetailsTests {
    private let ok = #""available":true,"name":"Voorbeeld B.V.","kvk":"00000000","address":["Voorbeeldstraat 1"],"email":"info@example.invalid""#
    private func parse(_ body: String) -> LegalDetails? { LegalDetails(body: Data(body.utf8)) }

    @Test func acceptsAValidResponse() throws {
        let details = LegalDetails(name: "Voorbeeld B.V.", kvk: "00000000", vat: nil, email: "info@example.invalid")
        #expect(parse("{\(ok)}") == details)
        #expect(parse(#"{\#(ok),"extra":"x"}"#) == details)
        #expect(LegalDetails(body: details.json) == details)
        #expect(!String(decoding: details.json, as: UTF8.self).contains("Voorbeeldstraat"))
        #expect(details.mailto?.absoluteString == "mailto:info@example.invalid")
    }

    @Test func refusesUnavailableOrMalformedResponses() {
        for body in [
            #"{"available":false}"#, #"{"available":"true","name":"x"}"#, #"{"available":true}"#, #"{"available":true,"name":""}"#, "null", "<html>", "",
        ] { #expect(parse(body) == nil, "\(body)") }
    }

    @Test func linksPlainAddressesOnly() {
        for email in ["javascript:alert(1)", "a b@example.invalid", "a@example.invalid?bcc=b@example.invalid"] {
            #expect(LegalDetails(name: "x", kvk: nil, vat: nil, email: email).mailto == nil, "\(email)")
        }
    }
}

/// shared/conformance/cutout: the site must cut out exactly the same.
struct CutoutConformanceTests {
    private let vectors: JSON
    private let width: Int
    private let height: Int
    private let masks: [Mask]

    init() throws {
        vectors = try Shared.json("conformance/cutout/cutout.json")
        let (width, height) = (try vectors.need("width", \.int), try vectors.need("height", \.int))
        (self.width, self.height) = (width, height)
        masks = try vectors.list("masks").map { mask in
            Mask(width: width, height: height, logits: mask.list("tenths").compactMap(\.int).map { Float($0) / 10 }, iou: Float(try mask.need("iou", \.double)))
        }
    }

    private func bits(_ json: JSON, _ name: String) -> Data? { json.text(name).flatMap { Data(base64Encoded: $0) } }

    @Test func choosesAndCleansTheSameArea() throws {
        #expect(!masks.isEmpty)
        #expect(Cutout.best(masks) == bits(vectors, "cutout"))
    }

    @Test func aTapAddsOrTakesAwayThePartAtThatPoint() throws {
        let before = try #require(bits(vectors, "cutout"))
        #expect(!vectors.list("taps").isEmpty)
        for tap in vectors.list("taps") {
            let (x, y) = (try tap.need("x", \.double), try tap.need("y", \.double))
            let part = Cutout.part(masks, x: x, y: y) ?? Data(count: Cutout.bytes)
            #expect(part == bits(tap, "part"), "part at \(x), \(y)")
            #expect(Cutout.tapped(before, part, x: x, y: y) == bits(tap, "cutout"), "after \(x), \(y)")
        }
    }

    @Test func findsNothingInAMaskWithoutAPlant() {
        let none = [Mask(width: width, height: height, logits: Array(repeating: -5, count: width * height), iou: 0.9)]
        #expect(Cutout.best(none) == nil)
        #expect(Cutout.part(none, x: 0.5, y: 0.5) == nil)
    }

    @Test func showsWhatIsInTheCutoutAndWhereThatIs() {
        let half = Data(count: Cutout.bytes / 2) + Data(repeating: 0xff, count: Cutout.bytes / 2)
        #expect(Cutout.box(half) == CutoutBox(left: 0, top: 0.5, right: 1, bottom: 1))
        let alpha = Cutout.alpha(half)
        #expect(alpha.first == 0 && alpha.last == 255)
    }
}

struct IdentifyTests {
    /// The pattern that Pillow 12 resized for the expected values below.
    private func pattern(_ width: Int, _ height: Int) -> [UInt8] {
        (0..<width * height).flatMap { i -> [UInt8] in
            let (y, x) = (i / width, i % width)
            return [UInt8((x * 53 + y * 17) % 256), UInt8((x * x * 7 + y * 31) % 256), UInt8(((x / 4 + y / 4) % 2) * 255), 255]
        }
    }

    @Test func resizesTheCentreSquareLikePillow() {
        let spots = [(0, 0, 0), (0, 0, 1), (3, 5, 0), (3, 5, 1), (3, 5, 2), (7, 7, 0), (7, 7, 2), (4, 2, 1)]
        let expected = [8: [110, 143, 133, 135, 126, 107, 180, 126], 40: [222, 106, 176, 212, 131, 55, 255, 48]]
        for (size, values) in expected {
            // Without a mean and with 1/255 as deviation, the model's input is the colour value itself.
            let input = PhotoInput(input: "pixels", size: size, mean: [0, 0, 0], std: [1 / 255, 1 / 255, 1 / 255], logitScale: 100)
            let tensor = input.tensor(pattern(37, 29), width: 37, height: 29)
            #expect(tensor.count == 3 * size * size)
            for ((y, x, channel), value) in zip(spots, values) { #expect(abs(tensor[(channel * size + y) * size + x] - Float(value)) <= 1.01) }
        }
    }

    @Test func isOnlySureOfAClearAndCloseMatch() throws {
        let matcher = try PlantMatcher(species: ["a", "b", "c"], vectors: [1, 0, 0, 1, -1, 0], logitScale: 100, sureProbability: 0.9, sureSimilarity: 0.76)
        let clear = try matcher.match([0.8, 0.6], count: 2)
        #expect(clear.best.map(\.scientificName) == ["a", "b"] && clear.sure)
        #expect(try !matcher.match([Float(0.501).squareRoot(), Float(0.499).squareRoot()]).sure, "too close together")
        #expect(try !matcher.match([0.7, 0.1]).sure, "clear, but not similar")
        #expect(throws: CoreError.self) { try matcher.match([.nan, 0]) }
        #expect(throws: CoreError.self) { try matcher.match([1]) }
    }

    @Test(.enabled(if: Shared.mustHaveReleases || (Shared.idModel != nil && Shared.plantDb != nil))) func readsTheShippedModelsPlants() throws {
        let dir = try #require(Shared.idModel)
        func file(_ name: String) throws -> Data { try Data(contentsOf: dir.appendingPathComponent(name)) }
        let input = try PhotoInput.parse(file("preprocess.json"))
        let vectors = try file("text_vectors.npy")
        let matcher = try PlantMatcher(config: Shared.data("identification/model.json"), species: file("species.json"), vectors: vectors, logitScale: input.logitScale)
        // Every plant's vector has length 1, so it is most similar to itself.
        let numbers = try PlantMatcher.halfFloats(vectors)
        let dim = numbers.count / matcher.species.count
        for row in [0, 100, matcher.species.count - 1] {
            let best = try matcher.match(Array(numbers[row * dim..<(row + 1) * dim])).best[0]
            #expect(best.scientificName == matcher.species[row] && abs(best.similarity - 1) < 0.002)
        }
        // A plant that the model names must have a page in the app.
        let db = try PlantDb(file: #require(Shared.plantDb).appendingPathComponent("plant.db"))
        #expect(try db.named(matcher.species, .nl).map(\.hit.scientificName) == matcher.species)
    }
}
