import GameKit
import Observation
import Shared
import UIKit

/// Copies achievements and scores to Game Center when the player is signed in. The app never reads progress back
/// from it and never needs it.
@Observable @MainActor
final class GameCenter {
    private(set) var signedIn = false
    /// A different Game Center player from the one this progress was reported for.
    private(set) var otherPlayer = false

    private static let settings = "gamecenter"
    @ObservationIgnored private var signIn: UIViewController?
    @ObservationIgnored private var sentAchievements: Set<String> = []
    @ObservationIgnored private var sentScores: [String: Int] = [:]
    @ObservationIgnored private var latest: PlayerState?

    func start() {
        GKLocalPlayer.local.authenticateHandler = { [weak self] controller, _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                // Kept for the button in Settings: practice shouldn't start with a sign-in sheet.
                self.signIn = controller
                self.signedIn = GKLocalPlayer.local.isAuthenticated
                self.sentAchievements = []
                self.sentScores = [:]
                guard self.signedIn else { return }
                let known = TrainerStorage.values(Self.settings)["player"] as? String
                self.otherPlayer = known != nil && known != GKLocalPlayer.local.gamePlayerID
                if let latest = self.latest { self.report(latest) }
            }
        }
    }

    /// Opens the dashboard, or Apple's sign-in sheet. False if Game Center has to be turned on in the Settings app.
    func open() -> Bool {
        if signedIn {
            GKAccessPoint.shared.trigger(state: .achievements) {}
            return true
        }
        guard let signIn, let root = UIApplication.shared.connectedScenes
            .compactMap({ ($0 as? UIWindowScene)?.keyWindow?.rootViewController }).first else { return false }
        (root.presentedViewController ?? root).present(signIn, animated: true)
        return true
    }

    /// The player says this Game Center account should get the progress on this device.
    func useThisPlayer() {
        otherPlayer = false
        TrainerStorage.update(Self.settings, ["player": GKLocalPlayer.local.gamePlayerID])
        if let latest { report(latest) }
    }

    func report(_ state: PlayerState) {
        latest = state
        guard signedIn, !otherPlayer else { return }
        let earned = Set(Achievement.entries.filter { state.has(achievement: $0) }.map(\.gameCenterId))
        let scores = [Leaderboards.shared.Blitz: Int(state.blitz), Leaderboards.shared.TotalXp: Int(state.xp)]
            .filter { $0.value > 0 && sentScores[$0.key] != $0.value }
        let fresh = earned.subtracting(sentAchievements)
        guard !fresh.isEmpty || !scores.isEmpty else { return }
        TrainerStorage.update(Self.settings, ["player": GKLocalPlayer.local.gamePlayerID])
        sentAchievements.formUnion(fresh)
        sentScores.merge(scores) { _, new in new }

        // GameKit keeps reports made offline and sends them later. Anything it refuses is tried again after the next run.
        Task {
            if !fresh.isEmpty {
                let reports = fresh.map { id in
                    let achievement = GKAchievement(identifier: id)
                    achievement.percentComplete = 100
                    achievement.showsCompletionBanner = false // the app shows its own at the end of a run
                    return achievement
                }
                do { try await GKAchievement.report(reports) } catch { sentAchievements.subtract(fresh) }
            }
            for (board, score) in scores {
                do {
                    try await GKLeaderboard.submitScore(score, context: 0, player: GKLocalPlayer.local, leaderboardIDs: [board])
                } catch { sentScores[board] = nil }
            }
        }
    }
}
