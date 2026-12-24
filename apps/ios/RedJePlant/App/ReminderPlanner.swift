import RJPCore
import UserNotifications

/// The daily notification with everything that is due, around nine in the morning. Made on the phone; nothing is sent
/// anywhere. An app can't look at the reminders at a set time by itself, so the coming notifications are planned ahead, and
/// planned again after every change.
final class ReminderPlanner {
    /// The system keeps at most 64 for an app. After this many days without opening the app they stop.
    private nonisolated static let days = 60
    private nonisolated static let hour = 9

    private let users: UserStore
    private let plants: PlantStore
    private let lang: Lang
    private var work: Task<Void, Never>?

    init(users: UserStore, plants: PlantStore, lang: Lang) { (self.users, self.plants, self.lang) = (users, plants, lang) }

    @discardableResult
    func plan() -> Task<Void, Never> {
        work?.cancel()
        let task = Task { [users, plants, lang] in
            // A few changes in a row are planned once.
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled else { return }
            try? await Self.replan(users, plants, lang)
        }
        work = task
        return task
    }

    static func allowed() async -> Bool {
        [.authorized, .provisional, .ephemeral].contains(await UNUserNotificationCenter.current().notificationSettings().authorizationStatus)
    }

    /// Asks for permission. The system asks only once; after that this only tells how it stands.
    static func ask() async -> Bool { (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false }

    @concurrent private nonisolated static func replan(_ users: UserStore, _ plants: PlantStore, _ lang: Lang) async throws {
        let center = UNUserNotificationCenter.current()
        let (reminders, rows) = try await users.read { (try $0.listReminders(), try $0.listPlants()) }
        let now = Date()
        let today = LocalDate(now, in: .current)
        let first = Calendar.current.component(.hour, from: now) < hour ? today : today.adding(days: 1)
        let ids = Set(rows.compactMap(\.speciesId))
        let species = reminders.isEmpty ? [:] : (try? await plants.use { db in
            try Dictionary(uniqueKeysWithValues: ids.compactMap { id in try db.species(id, lang).map { (id, $0.primaryName) } })
        }) ?? [:]
        let names = Dictionary(uniqueKeysWithValues: rows.map { ($0.id, $0.nickname ?? $0.speciesId.flatMap { species[$0] } ?? t("plants_unknown_species")) })

        let requests = Reminders.plan(reminders, from: first, count: days).map { day, due in
            let content = UNMutableNotificationContent()
            content.sound = .default
            let tasks = due.map { (task: label("reminders.task", $0.kind.rawValue), plant: names[$0.plantId] ?? t("plants_unknown_species")) }
            if tasks.count == 1 {
                (content.title, content.body) = (tasks[0].plant, tasks[0].task)
            } else {
                content.title = t("notify_body", "\(tasks.count)")
                content.body = tasks.prefix(5).map { "\($0.plant): \($0.task.inSentence)" }.joined(separator: "\n")
            }
            let at = DateComponents(year: day.year, month: day.month, day: day.day, hour: hour)
            return UNNotificationRequest(identifier: "due-\(day)", content: content, trigger: UNCalendarNotificationTrigger(dateMatching: at, repeats: false))
        }
        try Task.checkCancellation()
        center.removeAllPendingNotificationRequests()
        for request in requests {
            try Task.checkCancellation()
            try await center.add(request)
        }
        // What was due before may be done by now.
        center.removeAllDeliveredNotifications()
    }
}
