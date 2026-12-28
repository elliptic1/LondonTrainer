import Shared
import SwiftUI

private extension View {
    func panel() -> some View {
        frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(Palette.panel, in: RoundedRectangle(cornerRadius: 12))
    }
}

struct LevelBar: View {
    let state: PlayerState

    var body: some View {
        let level = state.level
        let start = PlayerKt.xpForLevel(level: level)
        let next = PlayerKt.xpForLevel(level: level + 1)
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("Level \(level) · \(PlayerKt.rankName(level: level))").font(.headline)
                Spacer()
                Text("\(next - state.xp) XP to go").font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
            }
            ProgressView(value: Double(state.xp - start), total: Double(next - start)).tint(Palette.yellow)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Level \(level), \(PlayerKt.rankName(level: level)). \(next - state.xp) XP to level \(level + 1).")
    }
}

/// What a run earned: level-ups, quests and achievements.
struct RewardsCard: View {
    let news: [News]
    var earned: Int32 = 0
    let state: PlayerState
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shown = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if earned > 0 { Text("+\(earned) XP").font(.title3.bold()).foregroundStyle(Palette.yellow) }
            ForEach(news.indices, id: \.self) { index in
                let item = news[index]
                HStack(spacing: 10) {
                    Image(systemName: icon(item)).font(.title2).foregroundStyle(Palette.yellow)
                        .scaleEffect(shown || reduceMotion ? 1 : 0.3)
                        .frame(width: 32)
                        .accessibilityHidden(true)
                    VStack(alignment: .leading) {
                        Text(item.title).font(item.kind == .level ? .title3.bold() : .headline)
                        Text(item.detail).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                .accessibilityElement(children: .combine)
            }
            LevelBar(state: state)
        }
        .panel()
        .onAppear {
            withAnimation(reduceMotion ? nil : .spring(duration: 0.6, bounce: 0.5)) { shown = true }
        }
    }

    private func icon(_ item: News) -> String {
        switch item.kind {
        case .level: "star.circle.fill"
        case .achievement: "trophy.fill"
        default: "checkmark.seal.fill"
        }
    }
}

struct QuestRow: View {
    let title: String
    let value: Int64
    let target: Int32
    let xp: Int32
    let done: Bool

    var body: some View {
        let shown = done ? Int64(target) : min(value, Int64(target))
        VStack(alignment: .leading, spacing: 5) {
            HStack(alignment: .firstTextBaseline) {
                Image(systemName: done ? "checkmark.circle.fill" : "circle").foregroundStyle(done ? Palette.green : .secondary)
                Text(title).font(.subheadline)
                Spacer()
                Text(done ? "Done" : "\(shown)/\(target)").font(.subheadline).monospacedDigit().foregroundStyle(.secondary)
            }
            if !done { ProgressView(value: Double(shown), total: Double(target)) }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(title). \(done ? "Done" : "\(shown) of \(target)"). \(xp) XP.")
    }
}

struct DailyQuests: View {
    let state: PlayerState
    let today: Int64

    var body: some View {
        let quests = PlayerKt.dailyQuests(day: today)
        let bits = state.days[KotlinLong(value: today)]?.int32Value ?? 0
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Today’s quests").font(.headline)
                Spacer()
                Text("+\(Xp.shared.Daily) XP each").font(.subheadline).foregroundStyle(.secondary)
            }
            ForEach(quests.indices, id: \.self) { i in
                QuestRow(
                    title: quests[i].title, value: state.today(tally: quests[i].tally, day: today),
                    target: quests[i].target, xp: Xp.shared.Daily, done: bits & (1 << Int32(i)) != 0
                )
            }
        }
        .panel()
    }
}

struct QuestsScreen: View {
    let model: TrainerModel
    let course: Course
    @State private var signInHelp = false

    var body: some View {
        let _ = model.progressRevision
        let state = model.player.state
        let facts = PlayerKt.facts(rep: course.rep, memory: course.memory, today: model.today)
        let streak = state.streakOn(today: model.today)
        PageContent {
            VStack(alignment: .leading, spacing: 10) {
                LevelBar(state: state)
                Text("\(state.xp) XP · \(streak) day streak · best \(state.bestStreak)")
                    .font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
            }
            .panel()
            DailyQuests(state: state, today: model.today)
            SectionHeading(title: "Longer quests")
            VStack(alignment: .leading, spacing: 12) {
                ForEach(current(state), id: \.id) { quest in
                    QuestRow(
                        title: "\(quest.title) · \(quest.xp) XP", value: Int64(quest.progress(player: state, facts: facts)),
                        target: quest.target, xp: quest.xp, done: state.done.contains(quest.id)
                    )
                }
            }
            .panel()
            SectionHeading(title: "Achievements")
            VStack(alignment: .leading, spacing: 12) {
                ForEach(Achievement.entries, id: \.id) { achievement in
                    let earned = state.has(achievement: achievement)
                    HStack(spacing: 12) {
                        Image(systemName: earned ? "trophy.fill" : "trophy")
                            .foregroundStyle(earned ? Palette.yellow : .secondary).frame(width: 28)
                        VStack(alignment: .leading) {
                            Text(achievement.title).font(.headline).foregroundStyle(earned ? .primary : .secondary)
                            Text(achievement.detail).font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("\(achievement.title). \(achievement.detail) \(earned ? "Earned" : "Not earned yet").")
                }
            }
            .panel()
            GameCenterButton(gameCenter: model.gameCenter).buttonStyle(StudyButtonStyle(primary: false))
        }
    }

    /// Each ladder's next step, or its last one once they're all done.
    private func current(_ state: PlayerState) -> [Milestone] {
        var tracks: [String] = []
        var steps: [String: [Milestone]] = [:]
        for quest in Milestone.entries {
            if steps[quest.track] == nil { tracks.append(quest.track) }
            steps[quest.track, default: []].append(quest)
        }
        return tracks.compactMap { track in
            steps[track]?.first { !state.done.contains($0.id) } ?? steps[track]?.last
        }
    }
}

struct GameCenterButton: View {
    let gameCenter: GameCenter
    @State private var needsSettings = false

    var body: some View {
        Button(gameCenter.signedIn ? "Open Game Center" : "Sign in to Game Center", systemImage: "gamecontroller") {
            needsSettings = !gameCenter.open()
        }
        .alert("Game Center is off", isPresented: $needsSettings) {
            Button("OK") {}
        } message: {
            Text("To use it, sign in to Game Center in the Settings app. London Trainer works the same without it.")
        }
    }
}
