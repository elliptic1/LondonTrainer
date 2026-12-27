import Charts
import Shared
import SwiftUI

struct ProgressScreen: View {
    let model: TrainerModel
    let course: Course

    var body: some View {
        let _ = model.progressRevision
        let rep = course.rep
        let memory = course.memory
        let stats = ProgressKt.stats(rep: rep, cards: memory.cards, today: model.today)
        let weak = ProgressKt.weakSpots(rep: rep, cards: memory.cards, limit: 12)
        PageContent {
            OpeningPicker(model: model)
            HStack(alignment: .top, spacing: 8) {
                tile(stats.seen, "Positions met")
                tile(stats.growing + stats.mastered, "From memory")
                tile(stats.mastered, "Long-term")
            }
            if memory.lines > 0 {
                Text("\(memory.cleanLines) of \(memory.lines) lines played without a hint or mistake.")
                    .foregroundStyle(.secondary)
            }
            SectionHeading(title: "How well you know them")
            if stats.seen == 0 {
                Text("Play your first line to start building a picture.").foregroundStyle(.secondary)
            } else {
                stage("To prove", "Shown once. Next, find it on your own.", stats.toProve, .cyan)
                stage("Growing", "Played from memory. Reviews are spreading out.", stats.growing, Palette.yellow)
                stage("Long-term", "Next review two weeks or more away.", stats.mastered, Palette.green)
            }
            SectionHeading(title: "Reviews coming up")
            forecast(stats)
            SectionHeading(title: "Weak spots")
            if weak.isEmpty {
                Text("Positions you get wrong show up here until they stick.").foregroundStyle(.secondary)
            } else {
                Button("Drill my weak spots (\(weak.count))") {
                    model.start(SessionReview(queue: weak, title: "Weak spots"))
                }
                .buttonStyle(StudyButtonStyle())
                ForEach(weak, id: \.intValue) { id in
                    let plies = rep.path(id: Int32(id.intValue))
                    let lapses = memory.cards[rep.keys[Int(id.intValue)]]?.lapses ?? 0
                    StudyRow(
                        title: plies.isEmpty ? "Starting position" : ProgressKt.moveText(plies: plies, last: 4),
                        detail: "Missed \(lapses)×"
                    ) {
                        model.start(SessionReview(queue: [id], title: "Weak spots"))
                    }
                }
            }
        }
    }

    private func tile(_ count: Int32, _ label: String) -> some View {
        VStack {
            Text("\(count)").font(.title2.bold()).monospacedDigit()
            Text(label).font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        .padding(.vertical, 12).frame(maxWidth: .infinity)
        .background(Palette.panel, in: RoundedRectangle(cornerRadius: 10))
    }

    private func stage(_ title: String, _ detail: String, _ count: Int32, _ color: Color) -> some View {
        HStack {
            Circle().fill(color).frame(width: 10, height: 10)
            VStack(alignment: .leading) {
                Text(title).font(.headline)
                Text(detail).font(.subheadline).foregroundStyle(.secondary)
            }
            Spacer()
            Text("\(count)").monospacedDigit()
        }
    }

    private func forecast(_ stats: Stats) -> some View {
        let weekdays = (0..<7).map { offset in
            let date = Calendar.current.date(byAdding: .day, value: offset, to: .now) ?? .now
            return offset == 0 ? "Today" : date.formatted(.dateTime.weekday(.abbreviated))
        }
        let counts = (0..<7).map { Int(stats.week.get(index: Int32($0))) }
        return Chart(weekdays.indices, id: \.self) { index in
            BarMark(x: .value("Day", weekdays[index]), y: .value("Due", counts[index]))
                .foregroundStyle(index == 0 ? Palette.green : Color.cyan)
        }
        .chartXScale(domain: weekdays)
        .chartYScale(domain: 0...max(1, counts.max() ?? 1))
        .chartYAxis { AxisMarks(values: .automatic(desiredCount: 4, roundLowerBound: false, roundUpperBound: false)) }
        .frame(height: 150)
        .accessibilityLabel("Reviews due by day")
    }
}
