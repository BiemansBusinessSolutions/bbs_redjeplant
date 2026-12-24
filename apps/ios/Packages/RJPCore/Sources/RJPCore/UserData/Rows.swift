import Foundation

/// What someone chose for how their plant looks, its size and its place; nil is "not filled in".
public struct PlantLook: Hashable, Sendable {
    /// Its photo in a frame.
    public static let framed = "framed"
    /// The plant without its background.
    public static let cutout = "cutout"

    public var potColour: String?
    public var potShape: String?
    public var potDecoration: String?
    public var potDecorationColour: String?
    public var potDiameterCm: Int?
    public var heightCm: Int?
    /// Scientific name of the species whose drawing to use.
    public var drawing: String?
    /// The light where it stands: a `light` value of the plant DB.
    public var light: String?
    /// How My plants shows it: `framed` or `cutout`; nil is the drawing.
    public var shownAs: String?

    public init(
        potColour: String? = nil, potShape: String? = nil, potDecoration: String? = nil, potDecorationColour: String? = nil,
        potDiameterCm: Int? = nil, heightCm: Int? = nil,
        drawing: String? = nil, light: String? = nil, shownAs: String? = nil,
    ) {
        (self.potColour, self.potShape, self.potDecoration, self.potDecorationColour) = (potColour, potShape, potDecoration, potDecorationColour)
        self.potDiameterCm = potDiameterCm
        (self.heightCm, self.drawing, self.light, self.shownAs) = (heightCm, drawing, light, shownAs)
    }
}

/// A picture of someone's own plant, already made smaller, and which part of it is the plant (shared/cutout/README.md).
public struct Picture: Hashable, Sendable {
    public let jpeg: Data
    public let width: Int
    public let height: Int
    public var cutout: Data?
    public init(jpeg: Data, width: Int, height: Int, cutout: Data? = nil) { (self.jpeg, self.width, self.height, self.cutout) = (jpeg, width, height, cutout) }
}

public struct PlantRow: Identifiable, Hashable, Sendable {
    public var id: String
    public var speciesId: String?
    public var nickname: String?
    public var location: String?
    public var createdAt: String
    public var lastWateredAt: String?
    public var lastFertilisedAt: String?
    public var lastRepottedAt: String?
    public var look = PlantLook()
    /// The last time the soil was still wet when it wanted water.
    public var lastWetAt: String?
    /// The days between waterings the user chose; nil is what the app suggests.
    public var waterIntervalDays: Int?
    /// When the user last chose or kept a rhythm (UTC).
    public var rhythmSince: String?
    /// Its own photo, for `UserRepo.photo`.
    public var photoId: String?
}

public struct CareEventRow: Identifiable, Hashable, Sendable {
    public let id: String
    public let plantId: String
    public let type: String
    public let occurredAt: String
    public let note: String?
}

public enum ReminderKind: String, CaseIterable, Sendable {
    case water, fertilise, repot

    public var eventType: String {
        switch self {
        case .water: "watered"
        case .fertilise: "fertilised"
        case .repot: "repotted"
        }
    }

    /// The reminder that a care event moves.
    init?(event type: String) {
        guard let kind = type == "soil_wet" ? .water : Self.allCases.first(where: { $0.eventType == type }) else { return nil }
        self = kind
    }
}

public struct ReminderRow: Identifiable, Hashable, Sendable {
    public let id: String
    public let plantId: String
    public let kind: ReminderKind
    public let intervalDays: Int
    public let nextDueAt: LocalDate
}
