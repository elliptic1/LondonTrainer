import FirebaseAnalytics
import FirebaseCore
import Shared

struct TrainerAnalytics {
    static func configure() {
        FirebaseApp.configure()
        Analytics.setConsent([
            .analyticsStorage: .granted, .adStorage: .denied,
            .adUserData: .denied, .adPersonalization: .denied
        ])
    }

    var opening: String {
        didSet { Analytics.setUserProperty(opening, forName: "opening") }
    }

    init(opening: String) {
        self.opening = opening
        Analytics.setUserProperty(opening, forName: "opening")
    }

    private func log(_ event: String, _ parameters: [String: Any] = [:]) {
        var values = parameters.mapValues { value -> Any in
            if let string = value as? String { return String(string.prefix(100)) }
            if type(of: value) == Bool.self, let flag = value as? Bool { return flag ? 1 : 0 }
            return value
        }
        values["opening"] = opening
        Analytics.logEvent(event, parameters: values)
    }

    func screen(_ name: String) {
        log(AnalyticsEventScreenView, [AnalyticsParameterScreenName: name, AnalyticsParameterScreenClass: name])
    }

    mutating func openingSelected(_ id: String) {
        opening = id
        log("opening_select")
    }

    func lessonStart(_ session: any Session, hard: Bool) {
        let mode = switch session {
        case is SessionReview: "review"
        case is SessionBranch: "branch"
        case is SessionBlitz: "blitz"
        default: "line"
        }
        log("lesson_start", ["line": session.title, "mode": mode, "hard": hard])
    }

    func rewards(_ news: [News], level: Int32) {
        for item in news {
            switch item.kind {
            case .level: log("level_up", ["level": level])
            case .achievement: log("achievement_unlock", ["achievement": item.id])
            default: log("quest_complete", ["quest": item.id])
            }
        }
    }

    func quizAnswer(correct: Bool, hinted: Bool = false) {
        log("quiz_answer", ["correct": correct, "hinted": hinted])
    }

    func finished(_ drill: Drill) {
        if drill.session is SessionBlitz {
            log("blitz_end", [
                "score": drill.score, "reason": drill.blitzEnd == .timeout ? "timeout" : "wrong_move",
                "new_best": drill.score > drill.previousBest
            ])
        } else if !(drill.session is SessionLine) {
            log("drill_complete", [
                "score": max(0, drill.total - drill.mistakes), "positions": drill.total,
                "mistakes": drill.mistakes, "clean": drill.mistakes == 0 && !drill.assisted
            ])
        } else {
            log("lesson_complete", [
                "line": drill.session.title, "mistakes": drill.mistakes, "learned": drill.learned,
                "clean": drill.mistakes == 0 && drill.learned == 0 && !drill.assisted
            ])
        }
    }
}
