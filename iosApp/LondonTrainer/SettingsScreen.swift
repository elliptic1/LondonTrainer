import Shared
import SwiftUI
import UserNotifications

struct SettingsScreen: View {
    @Bindable var model: TrainerModel
    let course: Course
    @State private var confirming = false
    @State private var reminderOn = false
    @State private var reminderHour = 19
    @State private var reminderBlocked = false
    @State private var reminderError: String?
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase

    private var id: String { course.opening.id }

    var body: some View {
        Form {
            Section("Practice") {
                Toggle("Move sounds", isOn: $model.sound)
                Toggle("Teach new positions", isOn: $model.teach)
                Text("Show a teaching arrow the first time you reach a position.")
                    .font(.subheadline).foregroundStyle(.secondary)
                Picker("Board theme", selection: $model.board) {
                    ForEach(BoardTheme.all.indices, id: \.self) { index in
                        Text(BoardTheme.all[index].name).tag(index)
                    }
                }
            }
            Section("Review reminders") {
                Toggle("Daily review reminder", isOn: Binding(
                    get: { reminderOn },
                    set: { wanted in Task { await setReminder(wanted) } }
                ))
                Text("Get a reminder when \(course.opening.short_) positions are due and you haven’t practiced that day.")
                    .font(.subheadline).foregroundStyle(.secondary)
                if reminderOn {
                    Picker("Reminder time", selection: $reminderHour) {
                        ForEach([8, 12, 19, 21], id: \.self) { hour in
                            let date = Calendar.current.date(bySettingHour: hour, minute: 0, second: 0, of: .now) ?? .now
                            Text(date.formatted(date: .omitted, time: .shortened)).tag(hour)
                        }
                    }
                    .onChange(of: reminderHour) { _, hour in
                        ReviewReminders.save(id: id, enabled: true, hour: hour)
                    }
                }
                if reminderBlocked {
                    Button("Open notification settings") {
                        if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                    }
                }
            }
            Section {
                Link("Privacy policy", destination: URL(string: "https://elliptic1.github.io/LondonTrainer/privacy.html")!)
            }
            Section {
                Button("Reset \(course.opening.short_) progress", role: .destructive) { confirming = true }
            }
        }
        .scrollContentBackground(.hidden)
        .background(Palette.felt)
        .task(id: id) { await loadReminder() }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { Task { await loadReminder() } }
        }
        .alert("Reset your \(course.opening.short_) progress?", isPresented: $confirming) {
            Button("Reset", role: .destructive) { course.memory.reset() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This clears this opening’s learned positions, streak, and stats.")
        }
        .alert("Review reminder", isPresented: Binding(
            get: { reminderError != nil }, set: { if !$0 { reminderError = nil } }
        )) {
            Button("OK") { reminderError = nil }
        } message: {
            Text(reminderError ?? "")
        }
    }

    private func loadReminder() async {
        let saved = ReviewReminders.preferences[id]
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        reminderBlocked = settings.authorizationStatus == .denied
        reminderHour = saved?.hour ?? 19
        reminderOn = saved?.enabled == true && !reminderBlocked
    }

    private func setReminder(_ wanted: Bool) async {
        if wanted {
            do {
                reminderOn = try await UNUserNotificationCenter.current()
                    .requestAuthorization(options: [.alert, .sound, .badge])
                reminderBlocked = !reminderOn
            } catch {
                reminderError = error.localizedDescription
                return
            }
        } else {
            reminderOn = false
        }
        ReviewReminders.save(id: id, enabled: reminderOn, hour: reminderHour)
    }
}
