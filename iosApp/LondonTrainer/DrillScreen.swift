import Shared
import SwiftUI

struct DrillScreen: View {
    let model: TrainerModel
    let session: DrillModel

    var body: some View {
        let _ = session.revision
        let drill = session.drill!
        GeometryReader { geometry in
            let wide = geometry.size.width > geometry.size.height && geometry.size.width >= 600
            if wide {
                HStack(spacing: 18) {
                    boardArea(drill, limit: min(geometry.size.width * 0.53, max(100, geometry.size.height - 78)))
                    ScrollView { details(drill).padding(.vertical, 10) }
                }
                .padding(.horizontal, 14)
                .frame(maxWidth: 1000)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                VStack(spacing: 10) {
                    moves(drill)
                        .frame(maxWidth: 620)
                    // Once a run is over, what happened and what it earned need the room.
                    boardArea(drill, limit: min(geometry.size.width - 20, max(100, geometry.size.height - (drill.phase == .done ? 330 : 190)), 540))
                        .layoutPriority(1)
                    ScrollView {
                        details(drill, showMoves: false)
                            .frame(maxWidth: 620)
                            .frame(maxWidth: .infinity)
                    }
                }
                .padding(10)
                .frame(maxWidth: .infinity)
            }
        }
        .background(Palette.felt)
        .safeAreaInset(edge: .bottom) {
            if hasControls(drill) { controls(drill).padding(10).background(Palette.panel) }
        }
        .task(id: drill.phase) { await session.advance() }
    }

    private func boardArea(_ drill: Drill, limit: CGFloat) -> some View {
        VStack(spacing: 5) {
            player(drill.opening.opponent, name: drill.opening.opponent.label, status: drill.phase == .black ? "Thinking…" : "")
            BoardView(
                position: drill.shown, theme: BoardTheme.all[model.board],
                flipped: !drill.playsWhite, last: drill.shownLast,
                arrows: drill.arrows, mark: drill.reviewable && drill.stepFeedback() != nil ? nil : drill.mark,
                move: drill.moving ? { uci in session.update { _ = drill.tryMove(uci: uci) } } : nil
            )
            player(drill.opening.side, name: "You", status: drill.moving ? "Your move" : "")
        }
        .frame(width: max(1, limit))
    }

    private func player(_ side: Side, name: String, status: String) -> some View {
        HStack {
            PieceImages.image(side.boardFlipped ? "k" : "K")
                .resizable().scaledToFit().frame(width: 26, height: 26).accessibilityHidden(true)
            Text(name).font(.subheadline.bold())
            Spacer()
            Text(status).font(.caption).foregroundStyle(.secondary)
        }
        .padding(.horizontal, 5)
    }

    @ViewBuilder private func moves(_ drill: Drill) -> some View {
        if drill.session is SessionBlitz { BlitzBar(score: drill.score, best: max(drill.previousBest, drill.score), over: drill.phase == .done, deadline: session.deadline) }
        else { moveList(drill) }
    }

    private func moveList(_ drill: Drill) -> some View {
        let plies = drill.steps.map(\.ply)
        return HStack {
            if drill.hard { Text("Hard").font(.caption.bold()).foregroundStyle(Palette.yellow) }
            ScrollView(.horizontal) {
                Text(plies.isEmpty ? drill.session.title : ProgressKt.moveText(plies: plies, last: 12))
                    .font(.subheadline.monospaced())
            }
            if !(drill.session is SessionLine) {
                Text("\(drill.cleared)/\(drill.total)").monospacedDigit().foregroundStyle(.secondary)
            }
        }
    }

    private func details(_ drill: Drill, showMoves: Bool = true) -> some View {
        let feedback = summary(drill)
        return VStack(alignment: .leading, spacing: 12) {
            if showMoves { moves(drill) }
            if drill.session is SessionLine, !drill.hard {
                ScrollView(.horizontal) {
                    HStack(spacing: 5) {
                        ForEach(drill.opening.plan, id: \.uci) { move in
                            let long = OpeningKt.longCastle(m: move)
                            let longPlayed = long.map { drill.played.contains($0) } ?? false
                            let played = longPlayed || drill.played.contains(move.uci)
                            Label(longPlayed ? "O-O-O" : move.label, systemImage: played ? "checkmark" : "circle")
                                .font(.caption.bold())
                                .padding(6)
                                .background(played ? Palette.green.opacity(0.25) : Palette.panel, in: Capsule())
                        }
                    }
                }
            }
            if drill.phase == .done, !model.player.news.isEmpty { rewards(drill) }
            VStack(alignment: .leading, spacing: 6) {
                Text(feedback.title).font(.headline).foregroundStyle(Palette.color(feedback.tone))
                Text(feedback.text).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(Palette.panel, in: RoundedRectangle(cornerRadius: 10))
            if drill.phase == .done, model.player.news.isEmpty { rewards(drill) }
        }
    }

    private func rewards(_ drill: Drill) -> some View {
        RewardsCard(news: model.player.news, earned: drill.earned, state: model.player.state)
    }

    /// Blitz has no buttons until it's over, and neither does a Hard mode review until each answer.
    private func hasControls(_ drill: Drill) -> Bool {
        drill.phase == .done || drill.phase == .answered || drill.session is SessionLine ||
            !(drill.hard || drill.session is SessionBlitz)
    }

    private func controls(_ drill: Drill) -> some View {
        HStack {
            if drill.phase == .done {
                if drill.reviewable {
                    stepButton("Previous move", icon: "chevron.left", delta: -1, enabled: drill.cursor > 0)
                    stepButton("Next move", icon: "chevron.right", delta: 1, enabled: drill.cursor < Int32(drill.steps.count))
                }
                if drill.session is SessionBlitz {
                    Button("Done", action: model.home).buttonStyle(StudyButtonStyle(primary: false))
                    Button("Play again") { model.start(drill.session) }.buttonStyle(StudyButtonStyle())
                } else if drill.session is SessionBranch {
                    Button("Done", action: model.home).buttonStyle(StudyButtonStyle(primary: false))
                    Button("New drill", action: model.startBranchDrill).buttonStyle(StudyButtonStyle())
                } else if !model.due.isEmpty {
                    Button("Review \(model.due.count)", action: model.review).buttonStyle(StudyButtonStyle())
                } else if drill.session is SessionLine {
                    Button("Next line") { model.start(drill.session) }.buttonStyle(StudyButtonStyle())
                } else {
                    Button("Done", action: model.home).buttonStyle(StudyButtonStyle())
                }
            } else if drill.phase == .answered {
                Button(drill.cardsLeft > 0 ? "Next" : "Finish") {
                    session.update { drill.nextCard() }
                }
                .buttonStyle(StudyButtonStyle())
            } else {
                if drill.session is SessionLine {
                    Button("Restart", systemImage: "arrow.counterclockwise") { model.start(drill.session) }
                        .buttonStyle(.bordered)
                }
                if !drill.hard && !(drill.session is SessionBlitz) {
                    let canHint = drill.moving && drill.hints < 2 && !drill.teaching
                    Button(drill.hints == 0 ? "Hint" : "Show square", systemImage: "lightbulb") {
                        session.update { drill.hint() }
                    }
                    .buttonStyle(StudyButtonStyle())
                    .disabled(!canHint)
                    .opacity(canHint ? 1 : 0.45)
                }
            }
        }
        .frame(maxWidth: 760)
        .frame(maxWidth: .infinity)
    }

    private func stepButton(_ title: String, icon: String, delta: Int32, enabled: Bool) -> some View {
        Button(title, systemImage: icon) { session.update { session.drill.stepBy(delta: delta) } }
            .labelStyle(.iconOnly)
            .buttonStyle(.bordered)
            .disabled(!enabled)
    }

    private func summary(_ drill: Drill) -> Feedback {
        if let step = drill.stepFeedback() { return step }
        guard drill.phase == .done else { return drill.feedback }
        let feedback: Feedback
        if drill.session is SessionBlitz {
            let best = drill.score > drill.previousBest
            return Feedback(
                text: "You survived \(drill.score) \(drill.score == 1 ? "move" : "moves")\(best ? ", a new best!" : ". Your best is \(drill.previousBest).")\n\n\(drill.feedback.text)",
                tone: .bad, title: drill.feedback.title
            )
        }
        if drill.session is SessionBranch {
            let clean = drill.mistakes == 0 && !drill.assisted
            feedback = Feedback(
                text: clean && drill.learned == 0 ? "You answered all \(drill.cleared) of Black’s surprises from memory."
                    : "\(drill.cleared) positions where Black changes the plan. The ones that were new or needed help will come back.",
                tone: clean ? .good : .warn, title: "Branch Drill done"
            )
        } else if drill.session is SessionReview {
            let clean = drill.mistakes == 0 && !drill.assisted
            feedback = Feedback(
                text: clean ? "All \(drill.cleared) from memory. They’ll come back when they start to fade."
                    : "Some answers needed help or another try. Those positions will come back for more practice.",
                tone: clean ? .good : .warn, title: "Review done"
            )
        } else if drill.learned > 0 {
            feedback = Feedback(text: "Review these moves from memory to make them stick.", tone: .teach,
                                title: "\(drill.learned) new \(drill.learned == 1 ? "position" : "positions")")
        } else if drill.assisted || drill.mistakes > 0 {
            feedback = Feedback(text: "Review the moves that needed another try or a hint.", tone: .warn, title: "Line finished")
        } else {
            feedback = Feedback(text: "Every move from memory. \(drill.feedback.text)", tone: .good, title: "Clean line")
        }
        return feedback.withRecap(recap: drill.recap)
    }
}

/// The clock, the run so far and the best run.
private struct BlitzBar: View {
    let score: Int32
    let best: Int32
    let over: Bool
    let deadline: Date?

    var body: some View {
        let limit = Double(DrillKt.BlitzSeconds)
        VStack(spacing: 6) {
            HStack {
                Label("\(score)", systemImage: "bolt.fill").font(.title2.bold()).foregroundStyle(Palette.yellow)
                    .accessibilityLabel("Streak \(score)")
                Spacer()
                Text("Best \(best)").foregroundStyle(.secondary)
            }
            .monospacedDigit()
            TimelineView(.animation(paused: deadline == nil)) { context in
                let left = deadline.map { max(0, $0.timeIntervalSince(context.date)) } ?? (over ? 0 : limit)
                HStack {
                    ProgressView(value: min(left, limit), total: limit).tint(left < 3 ? Palette.bad : Palette.green)
                    Text("\(Int(left.rounded(.up)))s").font(.headline).monospacedDigit().frame(width: 32, alignment: .trailing)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(Int(left.rounded(.up))) seconds left")
            }
        }
    }
}
