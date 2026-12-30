import AVFoundation
import Observation
import Shared
import SwiftUI
import UserNotifications

enum Page: String, Hashable {
    case home = "Home", guide = "Guide", settings = "Settings"
    case progress = "Progress", explore = "Explore", drill = "Drill", quests = "Quests"
}

enum TrainerAssets {
    static func read(_ path: String) -> String {
        guard let root = Bundle.main.resourceURL,
              let json = try? String(contentsOf: root.appending(path: path), encoding: .utf8) else {
            preconditionFailure("Missing bundled opening resource: \(path)")
        }
        return json
    }
}

enum TrainerStorage {
    static let settings = "trainer"

    static func values(_ key: String) -> [String: Any] {
        UserDefaults.standard.dictionary(forKey: key) ?? [:]
    }

    static func update(_ key: String, _ changes: [String: Any]) {
        UserDefaults.standard.set(values(key).merging(changes) { _, new in new }, forKey: key)
    }

    static func player(seed: Memory, onChange: @escaping () -> Void) -> Player {
        let key = "player"
        let stored = values(key)
        let device = stored["device"] as? String ?? UUID().uuidString
        let saved = stored["state"] as? String
        let state = saved.flatMap { CloudSaveKt.decodePlayer(text: $0) }
        if let saved, state == nil { update(key, ["unreadable": saved]) } // never throw progress away
        let save = { (state: PlayerState, device: String) in
            update(key, ["state": CloudSaveKt.encodePlayer(state: state), "device": device])
        }
        let first = state ?? PlayerKt.seedPlayer(memory: seed, device: device)
        // Saved right away: seeding again under a new device id would count old practice twice in a cloud save.
        if state == nil { save(first, device) }
        return Player(state: first, device: device) { state, device in
            save(state, device)
            onChange()
        }
    }

    static func memory(_ id: String, onChange: @escaping () -> Void) -> Memory {
        let key = MemoryKt.progressFile(openingId: id)
        let stored = values(key)
        return Memory(
            cards: MemoryKt.parseCards(saved: stored["cards"] as? String ?? ""),
            streak: stored["streak"] as? Int32 ?? 0,
            lastDay: stored["lastDay"] as? Int64 ?? .min,
            lines: stored["lines"] as? Int32 ?? 0,
            cleanLines: stored["cleanLines"] as? Int32 ?? 0
        ) { memory in
            update(key, [
                "cards": memory.serialize(), "streak": memory.streak,
                "lastDay": memory.lastDay, "lines": memory.lines, "cleanLines": memory.cleanLines
            ])
            onChange()
        }
    }
}

@Observable @MainActor
final class TrainerModel {
    let openings = Openings(read: TrainerAssets.read)
    let offered: [Opening]
    var opening: Opening
    var course: Course?
    var page: Page = .home {
        didSet { if page != oldValue { analytics.screen(page.rawValue) } }
    }
    var drill: DrillModel?
    private(set) var progressRevision = 0
    var today = TrainerModel.epochDay()
    var sound: Bool { didSet { save("sound", sound) } }
    var teach: Bool { didSet { save("teach", teach) } }
    var board: Int { didSet { save("board", board) } }
    var hard: Bool { didSet { save("hard", hard) } }
    let cloud = CloudSync()
    let gameCenter = GameCenter()
    private(set) var player: Player!

    private var courses: [String: Course] = [:]
    @ObservationIgnored private var memories: [String: Memory] = [:]
    @ObservationIgnored private var applyingCloud = false
    private var analytics: TrainerAnalytics
    private let audio = MoveAudio()

    init() {
        let settings = TrainerStorage.values(TrainerStorage.settings)
        #if DEBUG
        let withIncomplete = true
        #else
        let withIncomplete = false
        #endif
        let choices = openings.offered(withIncomplete: withIncomplete)
        let selected = openings.choose(saved: settings["opening"] as? String, offered: choices)
        offered = choices
        opening = selected
        analytics = TrainerAnalytics(opening: selected.id)
        sound = settings["sound"] as? Bool ?? true
        teach = settings["teach"] as? Bool ?? true
        board = min(max(0, settings["board"] as? Int ?? 0), BoardTheme.all.count - 1)
        hard = settings["hard"] as? Bool ?? false
        player = TrainerStorage.player(seed: memory(OpeningKt.LondonId)) { [weak self] in self?.progressChanged() }
        analytics.screen(Page.home.rawValue)
        cloud.start(self)
        gameCenter.start()
    }

    static func epochDay(_ date: Date = .now) -> Int64 {
        let local = TimeZone.current.secondsFromGMT(for: date)
        return Int64(floor((date.timeIntervalSince1970 + Double(local)) / 86_400))
    }

    private func save(_ key: String, _ value: Any) {
        guard !applyingCloud else { return }
        TrainerStorage.update(TrainerStorage.settings, [key: value, "settingsAt": Int64(Date.now.timeIntervalSince1970)])
        cloud.schedule()
    }

    private func progressChanged() {
        progressRevision += 1
        cloud.schedule()
    }

    private func memory(_ id: String) -> Memory {
        if let cached = memories[id] { return cached }
        let memory = TrainerStorage.memory(id) { [weak self] in
            self?.progressChanged()
            ReviewReminders.refresh()
        }
        memories[id] = memory
        return memory
    }

    func loadCourse() async {
        let selected = opening
        if let cached = courses[selected.id] {
            course = cached
            return
        }
        let registry = openings
        let tree = await Task.detached(priority: .userInitiated) { registry.tree(opening: selected) }.value
        guard !Task.isCancelled, opening.id == selected.id else { return }
        let loaded = Course(opening: selected, rep: tree, memory: memory(selected.id))
        courses[selected.id] = loaded
        course = loaded
        catchUp()
    }

    /// Finishes quests and achievements that progress from an earlier version, or another device, already covers.
    private func catchUp() {
        guard let course, drill == nil else { return }
        let quiet = player.news.isEmpty
        _ = player.check(facts: PlayerKt.facts(rep: course.rep, memory: course.memory, today: today), today: today)
        if quiet { player.clearNews() }
        gameCenter.report(player.state)
    }

    var hasProgress: Bool {
        player.state.xp > 0 || offered.contains { !memory($0.id).cards.isEmpty }
    }

    func cloudSnapshot(ids: Set<String>) -> CloudSave {
        let saved = TrainerStorage.values(TrainerStorage.settings)
        let openings = offered.map { ($0.id, memory($0.id).snapshot()) }.filter { !$0.1.cards.isEmpty }
        return CloudSave(
            ids: ids, player: player.state, openings: Dictionary(uniqueKeysWithValues: openings),
            settings: SavedSettings(at: saved["settingsAt"] as? Int64 ?? 0, values: [
                "sound": "\(sound)", "teach": "\(teach)", "hard": "\(hard)", "board": "\(board)", "opening": opening.id
            ])
        )
    }

    /// Takes in a merged save. It already includes everything on this device, so nothing here can be lost.
    func absorb(_ save: CloudSave) {
        for choice in offered {
            if let other = save.openings[choice.id] { memory(choice.id).absorb(other: other) }
        }
        player.absorb(other: save.player, today: today)
        let mine = TrainerStorage.values(TrainerStorage.settings)["settingsAt"] as? Int64 ?? 0
        if save.settings.at > mine {
            let values = save.settings.values
            applyingCloud = true
            if let value = values["sound"].flatMap(Bool.init) { sound = value }
            if let value = values["teach"].flatMap(Bool.init) { teach = value }
            if let value = values["hard"].flatMap(Bool.init) { hard = value }
            if let value = values["board"].flatMap(Int.init), BoardTheme.all.indices.contains(value) { board = value }
            applyingCloud = false
            // The opening isn't switched under the player; it's used from the next launch.
            let next = offered.contains { $0.id == values["opening"] } ? values["opening"]! : opening.id
            TrainerStorage.update(TrainerStorage.settings, [
                "sound": sound, "teach": teach, "hard": hard, "board": board, "opening": next, "settingsAt": save.settings.at
            ])
        }
        catchUp()
    }

    /// Clears this device. Syncing stops, because it would bring everything straight back.
    func reset(eraseCloud: Bool) {
        if eraseCloud { cloud.erase() }
        if cloud.enabled { cloud.setEnabled(false) }
        course?.memory.reset()
        player.reset(newDevice: UUID().uuidString)
    }

    func startBranchDrill() {
        guard let course else { return }
        start(SessionBranch(queue: IosBridgeKt.iosBranchQueue(course: course, today: today), title: "Branch Drill"))
    }

    func clearNews() {
        player.clearNews()
        progressRevision += 1
    }

    func select(_ choice: Opening) {
        guard choice.id != opening.id, offered.contains(where: { $0.id == choice.id }) else { return }
        opening = choice
        course = courses[choice.id]
        save("opening", choice.id)
        analytics.openingSelected(choice.id)
    }

    var due: [KotlinInt] {
        _ = progressRevision
        guard let course else { return [] }
        return course.memory.dueIds(rep: course.rep, today: today)
    }

    func review() {
        guard !due.isEmpty else { return }
        start(SessionReview(queue: Array(due.prefix(12)), title: "Review"))
    }

    func start(_ session: any Session) {
        guard let course else { return }
        if drill?.drill.phase == .done { clearNews() }
        analytics.lessonStart(session, hard: hard)
        let model = DrillModel()
        model.drill = IosBridgeKt.iosDrill(course: course, session: session, teach: teach, today: today, hard: hard, player: player) {
            [weak self, weak model] fx in
            guard let self, let model, self.drill === model, let drill = model.drill else { return }
            model.revision += 1
            if self.sound { self.audio.play(fx) }
            switch fx {
            case .right:
                if model.taught == drill.learned, !(drill.session is SessionBlitz) {
                    self.analytics.quizAnswer(correct: true, hinted: drill.hints > 0)
                }
                model.taught = drill.learned
                UINotificationFeedbackGenerator().notificationOccurred(.success)
            case .wrong:
                if !(drill.session is SessionBlitz) { self.analytics.quizAnswer(correct: false) }
                UINotificationFeedbackGenerator().notificationOccurred(.error)
            case .done:
                self.analytics.finished(drill)
                self.analytics.rewards(self.player.news, level: self.player.state.level)
                self.gameCenter.report(self.player.state)
            default: break
            }
        }
        drill = model
        page = .drill
    }

    func home() {
        if drill?.drill.phase == .done { clearNews() }
        page = .home
        drill = nil
    }
}

@Observable @MainActor
final class DrillModel {
    var drill: Drill!
    var revision = 0
    var taught: Int32 = 0
    /// When the current Blitz Survival move runs out.
    private(set) var deadline: Date?

    func update(_ action: () -> Void) {
        action()
        revision += 1
    }

    func advance() async {
        deadline = nil
        switch drill.phase {
        case .yours where drill.timed:
            // Wall-clock time, so leaving the app doesn't stop the clock.
            let end = Date.now.addingTimeInterval(Double(DrillKt.BlitzSeconds))
            deadline = end
            while Date.now < end {
                do { try await Task.sleep(for: .seconds(max(0.01, end.timeIntervalSinceNow))) } catch { return }
            }
            guard !Task.isCancelled else { return }
            drill.timeout()
            deadline = nil
        case .black:
            // A cancelled sleep (the view re-attaching on appear) must not leave Black "thinking" forever.
            try? await Task.sleep(for: .milliseconds(450))
            guard drill.phase == .black else { return }
            drill.blackMoves()
        case .punish:
            // Shared owns both the temporary refutation and the restoration of the original board.
            try? await drill.playPunishment()
        default:
            return
        }
        revision += 1
    }
}

@MainActor
private final class MoveAudio {
    private var players: [String: AVAudioPlayer] = [:]

    init() {
        try? AVAudioSession.sharedInstance().setCategory(.ambient)
    }

    func play(_ effect: Fx) {
        let name = "fx_\(effect.name.lowercased())"
        if players[name] == nil, let url = Bundle.main.url(forResource: name, withExtension: "wav") {
            players[name] = try? AVAudioPlayer(contentsOf: url)
        }
        players[name]?.currentTime = 0
        players[name]?.play()
    }
}
