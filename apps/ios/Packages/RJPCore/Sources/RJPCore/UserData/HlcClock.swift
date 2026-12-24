import Foundation

/// The hybrid logical clock behind each record's `hlc` (shared/ids/SPEC.md):
/// `<unix_ms 13 digits>-<counter 4 hex>-<device id>`, strictly increasing per device, also across restarts.
/// A port of apps/web/src/lib/userdb/ids.ts.
struct HlcClock {
    private let deviceId: String
    private let now: () -> Int
    private var ms = 0
    private var counter = -1

    init(deviceId: String, last: String? = nil, now: @escaping () -> Int) {
        (self.deviceId, self.now) = (deviceId, now)
        if let last { observe(last) }
    }

    /// Moves the clock up to `hlc` (e.g. after an import), so the next tick sorts above it.
    mutating func observe(_ hlc: String) {
        let parts = hlc.split(separator: "-", omittingEmptySubsequences: false)
        let m = parts.first.flatMap { Int($0) } ?? 0
        let c = parts.count > 1 ? Int(parts[1], radix: 16) ?? 0 : 0
        if (m, c) > (ms, counter) { (ms, counter) = (m, c) }
    }

    mutating func tick() -> String {
        let t = now()
        if t > ms { (ms, counter) = (t, 0) } else if counter >= 0xffff { (ms, counter) = (ms + 1, 0) } else { counter += 1 }
        return "\(pad(ms, 13))-\(pad(counter, 4, radix: 16))-\(deviceId)"
    }
}
