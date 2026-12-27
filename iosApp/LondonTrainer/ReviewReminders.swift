import Shared
import UserNotifications

@MainActor
enum ReviewReminders {
    struct Preference: Codable {
        var enabled: Bool
        var hour: Int
    }

    private static let key = "review-reminders"
    private static let prefix = "london-review-"
    private static var refreshTask: Task<Void, Never>?

    static var preferences: [String: Preference] {
        guard let data = UserDefaults.standard.data(forKey: key) else { return [:] }
        return (try? JSONDecoder().decode([String: Preference].self, from: data)) ?? [:]
    }

    static func save(id: String, enabled: Bool, hour: Int) {
        var updated = preferences
        updated[id] = Preference(enabled: enabled, hour: hour)
        if let data = try? JSONEncoder().encode(updated) {
            UserDefaults.standard.set(data, forKey: key)
        }
        refresh()
    }

    static func refresh() {
        let previous = refreshTask
        previous?.cancel()
        refreshTask = Task {
            await previous?.value
            guard !Task.isCancelled else { return }
            await schedule()
        }
    }

    // iOS delivers scheduled local notifications while the app is closed.
    // Rebuild the rolling schedule when practice changes or the app becomes active.
    private static func schedule() async {
        let center = UNUserNotificationCenter.current()
        let pending = await center.pendingNotificationRequests()
        guard !Task.isCancelled else { return }
        center.removePendingNotificationRequests(withIdentifiers: pending.map(\.identifier).filter { $0.hasPrefix(prefix) })

        let enabled = preferences.filter { $0.value.enabled }
        guard !enabled.isEmpty else { return }
        let status = await center.notificationSettings().authorizationStatus
        guard status == .authorized || status == .provisional || status == .ephemeral else { return }

        let registry = Openings(read: TrainerAssets.read)
        #if DEBUG
        let incomplete = true
        #else
        let incomplete = false
        #endif
        let openings = registry.offered(withIncomplete: incomplete)
        let tracked = openings.compactMap { opening -> (Opening, Preference, [Card], Int64)? in
            guard let preference = enabled[opening.id] else { return nil }
            let stored = TrainerStorage.values(MemoryKt.progressFile(openingId: opening.id))
            let cards = Array(MemoryKt.parseCards(saved: stored["cards"] as? String ?? "").values)
            guard !cards.isEmpty else { return nil }
            return (opening, preference, cards, stored["lastDay"] as? Int64 ?? .min)
        }
        let now = Date.now
        let calendar = Calendar.current
        var scheduled = 0
        let capacity = max(0, 64 - pending.filter { !$0.identifier.hasPrefix(prefix) }.count)
        for offset in 0..<30 {
            guard let date = calendar.date(byAdding: .day, value: offset, to: now) else { continue }
            let day = TrainerModel.epochDay(date)
            let groups = Dictionary(grouping: tracked, by: { $0.1.hour })
            for hour in groups.keys.sorted() {
                guard !Task.isCancelled, scheduled < capacity else { return }
                guard let time = calendar.date(bySettingHour: hour, minute: 0, second: 0, of: date), time > now else { continue }
                let due = (groups[hour] ?? []).compactMap { opening, _, cards, lastDay -> (Opening, Int)? in
                    let count = cards.count(where: { $0.due <= day })
                    return lastDay != day && count > 0 ? (opening, count) : nil
                }.sorted { $0.1 > $1.1 }
                guard let first = due.first else { continue }
                let names = due.map { KotlinPair(first: $0.0.short_ as NSString, second: KotlinInt(int: Int32($0.1))) }
                let content = UNMutableNotificationContent()
                content.title = "London Trainer"
                content.body = ProgressKt.reminderText(pending: names) ?? "You have positions ready to review."
                content.userInfo = ["opening": first.0.id]
                content.sound = .default
                let components = calendar.dateComponents([.year, .month, .day, .hour, .minute], from: time)
                let trigger = UNCalendarNotificationTrigger(dateMatching: components, repeats: false)
                let request = UNNotificationRequest(identifier: "\(prefix)\(day)-\(hour)", content: content, trigger: trigger)
                do {
                    try await center.add(request)
                    scheduled += 1
                } catch {
                    NSLog("Could not schedule London Trainer review: %@", error.localizedDescription)
                }
            }
        }
    }
}
