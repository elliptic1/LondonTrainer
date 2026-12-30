import Shared
import SwiftUI

struct PageContent<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) { content }
                .frame(maxWidth: 720, alignment: .leading)
                .padding(16)
                .frame(maxWidth: .infinity)
        }
        .background(Palette.felt)
    }
}

struct OpeningPicker: View {
    let model: TrainerModel

    var body: some View {
        Menu {
            ForEach(model.offered, id: \.id) { opening in
                Button {
                    model.select(opening)
                } label: {
                    if opening.id == model.opening.id {
                        Label("\(opening.name) · \(opening.side.label)", systemImage: "checkmark")
                    } else {
                        Text("\(opening.name) · \(opening.side.label)")
                    }
                }
            }
        } label: {
            HStack(spacing: 12) {
                PieceImages.image(model.opening.side.boardFlipped ? "k" : "K")
                    .resizable().scaledToFit().frame(width: 34, height: 34)
                VStack(alignment: .leading) {
                    Text(model.opening.name).font(.headline).foregroundStyle(.primary)
                    Text("Play as \(model.opening.side.label)").font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "chevron.up.chevron.down")
            }
            .padding(12)
            .background(Palette.panel, in: RoundedRectangle(cornerRadius: 12))
        }
        .accessibilityLabel("Opening: \(model.opening.name)")
    }
}

struct StudyRow: View {
    let title: String
    let detail: String
    var trailing: String?
    var progress: Double?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).font(.headline).foregroundStyle(.primary)
                    Text(detail).font(.subheadline).foregroundStyle(.secondary)
                    if let progress { ProgressView(value: min(progress, 1)).tint(Palette.green) }
                }
                Spacer()
                Text(trailing ?? "").foregroundStyle(.secondary)
                Image(systemName: "chevron.right").font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            .padding(12)
            .background(Palette.panel, in: RoundedRectangle(cornerRadius: 10))
        }
        .buttonStyle(.plain)
    }
}

struct HomeScreen: View {
    let model: TrainerModel
    let course: Course

    var body: some View {
        let memory = course.memory
        let opening = course.opening
        let _ = model.progressRevision
        let rep = course.rep
        let ready = memory.readiness(rep: rep)
        let progress = rep.overall(values: ready)
        let known = memory.movesKnown(rep: rep)
        let moves = rep.overall(values: known)
        let depth = rep.overall(values: rep.fullDepth)
        PageContent {
            OpeningPicker(model: model)
            HStack(spacing: 16) {
                ZStack {
                    Circle().stroke(.white.opacity(0.14), lineWidth: 6)
                    Circle().trim(from: 0, to: progress)
                        .stroke(Palette.green, style: StrokeStyle(lineWidth: 6, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                    Text(ExplorerKt.percentLabel(share: progress)).font(.headline)
                }
                .frame(width: 70, height: 70)
                VStack(alignment: .leading, spacing: 4) {
                    Text("\(opening.short_) readiness").font(.headline)
                    Text(opening.summary).font(.subheadline).foregroundStyle(.secondary)
                    // Readiness needs whole lines, so it barely moves at first. This grows with every move learned.
                    if moves > 0 {
                        ProgressView(value: min(moves / depth, 1)).tint(Palette.green)
                        Text("On average, you know the first \(moves.formatted(.number.precision(.fractionLength(1)))) of \(depth.formatted(.number.precision(.fractionLength(0)))) moves.")
                            .font(.subheadline)
                    }
                    Text("\(model.player.state.streakOn(today: model.today)) day streak")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
            }
            .padding(12).background(Palette.panel, in: RoundedRectangle(cornerRadius: 12))

            if !model.due.isEmpty {
                Button("Review \(model.due.count) \(model.due.count == 1 ? "position" : "positions")", action: model.review)
                    .buttonStyle(StudyButtonStyle())
            }
            Button(memory.cards.isEmpty ? "Play your first line" : "Play a line") {
                model.start(SessionLine(title: "Play a line", prefix: []))
            }
            .buttonStyle(StudyButtonStyle(primary: model.due.isEmpty))

            if !model.player.news.isEmpty {
                RewardsCard(news: model.player.news, state: model.player.state)
                Button("Nice", action: model.clearNews).buttonStyle(StudyButtonStyle(primary: false))
            }
            Button { model.page = .quests } label: {
                VStack(alignment: .leading, spacing: 12) {
                    LevelBar(state: model.player.state)
                        .padding(12).background(Palette.panel, in: RoundedRectangle(cornerRadius: 12))
                    DailyQuests(state: model.player.state, today: model.today)
                }
            }
            .buttonStyle(.plain)
            .accessibilityHint("Opens quests and achievements")

            SectionHeading(title: "Challenges")
            StudyRow(
                title: "Blitz Survival", detail: "\(DrillKt.BlitzSeconds) seconds a move. One mistake ends the run.",
                trailing: model.player.state.blitz > 0 ? "Best \(model.player.state.blitz)" : nil
            ) { model.start(SessionBlitz(title: "Blitz Survival")) }
            StudyRow(title: "Branch Drill", detail: "Straight to the moments when Black makes you change the plan", action: model.startBranchDrill)
            Toggle(isOn: Binding(get: { model.hard }, set: { model.hard = $0 })) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Hard mode").font(.headline)
                    Text("No checklist, hints or teaching arrows").font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .padding(12).background(Palette.panel, in: RoundedRectangle(cornerRadius: 10))

            if !rep.groups.isEmpty { SectionHeading(title: "Practice by variation") }
            ForEach(rep.groups, id: \.name) { group in
                let share = memory.groupMovesShare(rep: rep, prefix: group.prefix, moves: known)
                StudyRow(title: group.name, detail: group.blurb, trailing: "\(ExplorerKt.percentLabel(share: share)) of moves", progress: share) {
                    model.start(SessionLine(title: group.name, prefix: group.prefix))
                }
            }
            SectionHeading(title: "Learn")
            StudyRow(title: "Your progress", detail: "What’s sticking, what’s coming up, and your weak spots") { model.page = .progress }
            StudyRow(title: "Quests and achievements", detail: "Your level, longer quests and Game Center") { model.page = .quests }
            StudyRow(title: "Explore lines", detail: "Browse every line with explanations, then practice one") { model.page = .explore }
            StudyRow(title: "How the \(opening.short_) works", detail: "The setup and \(opening.opponent.label)’s usual tests") { model.page = .guide }
        }
        .toolbar {
            Button("Settings", systemImage: "gearshape") { model.page = .settings }
        }
    }
}

struct SectionHeading: View {
    let title: String

    var body: some View {
        Text(title).font(.headline).accessibilityAddTraits(.isHeader)
    }
}

struct StudyButtonStyle: ButtonStyle {
    var primary = true

    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.headline)
            .frame(maxWidth: .infinity, minHeight: 44)
            .padding(.horizontal, 8)
            .foregroundStyle(primary ? .black : .white)
            .background(primary ? Palette.green : Palette.panel, in: RoundedRectangle(cornerRadius: 9))
            .opacity(configuration.isPressed ? 0.72 : 1)
    }
}

struct ExplorerScreen: View {
    let model: TrainerModel
    let course: Course
    @State private var path: [String]?

    var body: some View {
        let _ = model.progressRevision
        let rep = course.rep
        let opening = course.opening
        let origin = ExplorerKt.exploreOrigin(rep: rep)
        let prefix = path ?? origin
        let id = rep.entry(prefix: prefix)
        let plies = ExplorerKt.explorePlies(rep: rep, prefix: prefix)
        let node = id >= 0 ? rep.nodes[Int(id)] : nil
        let ready = course.memory.readiness(rep: rep)
        let replies = ExplorerKt.branches(replies: rep.repliesAt(id: id))
        ScrollViewReader { proxy in
            PageContent {
                OpeningPicker(model: model).id("opening")
                Text(plies.isEmpty ? "Starting position" : ProgressKt.moveText(plies: plies, last: Int32(plies.count)))
                    .font(.subheadline).foregroundStyle(.secondary)
                BoardView(
                    position: rep.positionAt(id: id), theme: BoardTheme.all[model.board],
                    flipped: opening.side.boardFlipped, last: plies.last?.uci,
                    arrows: node.map { [Arrow(from: Int32(BoardView.square($0.uci, at: 0)), to: Int32(BoardView.square($0.uci, at: 2)), tone: .teach)] } ?? []
                )
                .frame(maxWidth: 400)
                .frame(maxWidth: .infinity)
                if let node {
                    let card = course.memory.cards[rep.keys[Int(id)]]
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text("You play \(ExplorerKt.playerMoveLabel(plies: plies, san: node.san))").font(.headline)
                            Spacer()
                            Text(status(card)).font(.subheadline).foregroundStyle(Palette.green)
                        }
                        Text(node.why).foregroundStyle(.secondary)
                    }
                    .padding(12).background(Palette.panel, in: RoundedRectangle(cornerRadius: 10))
                }
                SectionHeading(title: replies.isEmpty ? "End of the line" : "\(opening.opponent.label)’s \(node == nil ? "first moves" : "replies")")
                if replies.isEmpty {
                    Text("Practice this line to play it from the start.").foregroundStyle(.secondary)
                }
                ForEach(replies, id: \.reply.uci) { branch in
                    let chance = ready.get(index: branch.reply.next)
                    Button {
                        path = prefix + [branch.reply.uci]
                    } label: {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text(ExplorerKt.replyLabel(plies: plies, atNode: node != nil, reply: branch.reply)).bold()
                                Text("\(ExplorerKt.percentLabel(share: branch.share)) of replies")
                                Spacer()
                                Text("\(ExplorerKt.percentLabel(share: chance)) known")
                            }
                            ProgressView(value: chance)
                        }
                        .padding(10)
                    }
                    .buttonStyle(.plain)
                    Divider()
                }
            }
            .onChange(of: prefix) { _, _ in proxy.scrollTo("opening", anchor: .top) }
        }
        .safeAreaInset(edge: .bottom) {
            HStack {
                if prefix.count > origin.count {
                    Button("Back a move", systemImage: "chevron.left") { path = Array(prefix.dropLast()) }
                }
                Button("Practice this line") {
                    model.start(SessionLine(title: ExplorerKt.practiceTitle(rep: rep, prefix: prefix), prefix: prefix))
                }
                .buttonStyle(StudyButtonStyle())
            }
            .padding(12).background(Palette.panel)
        }
    }

    private func status(_ card: Card?) -> String {
        guard let card else { return "Not met yet" }
        if card.box == 0 { return "To prove" }
        if card.due <= model.today { return "Due for review" }
        return card.box >= 4 ? "Long-term" : "Growing"
    }
}

struct GuideScreen: View {
    let course: Course
    let theme: BoardTheme
    @State private var selected: Int?

    var body: some View {
        let opening = course.opening
        let guide = opening.guide
        let index = selected ?? opening.plan.count - 1
        let move = opening.plan[index]
        let count = index * 2 + (opening.side.boardFlipped ? 2 : 1)
        let moves = guide.line.isEmpty ? opening.plan.prefix(index + 1).map(\.uci) : Array(guide.line.prefix(count))
        let position = moves.reduce(Position.companion.start()) { $0.play(move: $1) }
        PageContent {
            SectionHeading(title: "How the \(opening.short_) works")
            Text(guide.setup)
            BoardView(position: position, theme: theme, flipped: opening.side.boardFlipped, last: move.uci)
                .frame(maxWidth: 400).frame(maxWidth: .infinity)
            ScrollView(.horizontal) {
                HStack {
                    ForEach(opening.plan.indices, id: \.self) { i in
                        Button(opening.plan[i].label) { selected = i }
                            .buttonStyle(.borderedProminent)
                            .tint(i == index ? Palette.green : Palette.panel)
                            .accessibilityAddTraits(i == index ? .isSelected : [])
                    }
                }
            }
            if let why = move.why ?? course.rep.nodes.first(where: { $0.uci == move.uci && $0.tag == "plan" })?.why {
                Text("\(move.label): \(why)")
            }
            if !guide.tests.isEmpty { SectionHeading(title: "\(opening.opponent.label)’s usual tests") }
            ForEach(guide.tests.indices, id: \.self) { i in
                let test = guide.tests[i]
                explanation("\(test.move) → \(test.answer)", test.why)
            }
            if !guide.traps.isEmpty { SectionHeading(title: "Traps") }
            ForEach(guide.traps.indices, id: \.self) { i in
                let trap = guide.traps[i]
                explanation(trap.title, ProgressKt.moveText(plies: trap.line, last: Int32(trap.line.count)) + "\n" + trap.why)
            }
            if !guide.ideas.isEmpty { SectionHeading(title: "What to do next") }
            ForEach(guide.ideas.indices, id: \.self) { i in
                let idea = guide.ideas[i]
                explanation(idea.title, idea.text)
            }
        }
    }

    private func explanation(_ title: String, _ detail: String) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(title).font(.headline)
            Text(detail).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12).background(Palette.panel, in: RoundedRectangle(cornerRadius: 10))
    }
}
