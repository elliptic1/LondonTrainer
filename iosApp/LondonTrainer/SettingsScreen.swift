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
                Toggle("Teach new positions", isOn: $model.teach).disabled(model.hard)
                Text("Show a teaching arrow the first time you reach a position.")
                    .font(.subheadline).foregroundStyle(.secondary)
                Toggle("Hard mode", isOn: $model.hard)
                Text("No setup checklist, hints or teaching arrows. Explanations come after you move, and after three wrong tries the coach plays the move for you.")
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
            Section("iCloud and Game Center") {
                Toggle("Save progress in iCloud", isOn: Binding(get: { model.cloud.enabled }, set: model.cloud.setEnabled))
                Text(cloudText).font(.subheadline).foregroundStyle(.secondary)
                if model.cloud.status == .noSave || model.cloud.status == .otherSave {
                    Button(model.cloud.status == .noSave ? "Save this device’s progress to iCloud" : "Combine with this iCloud save") {
                        model.cloud.sync(force: true)
                    }
                }
                GameCenterButton(gameCenter: model.gameCenter)
                if model.gameCenter.signedIn && model.gameCenter.otherPlayer {
                    Text("This progress was shared with a different Game Center player, so nothing is being sent.")
                        .font(.subheadline).foregroundStyle(.secondary)
                    Button("Use this Game Center player", action: model.gameCenter.useThisPlayer)
                }
            }
            Section("About") {
                Text("London Trainer works offline, with no sign-in needed and no ads. Your progress is saved on this device. If you use iCloud, it’s also saved in your own iCloud account, where we can’t see it. If you sign in to Game Center, your achievements, best Blitz run and total XP are shared there.")
                    .font(.subheadline).foregroundStyle(.secondary)
                Text("The app sends anonymous usage statistics to Google Analytics for Firebase.")
                    .font(.subheadline).foregroundStyle(.secondary)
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
            Button(model.cloud.enabled ? "Reset this device" : "Reset", role: .destructive) { model.reset(eraseCloud: false) }
            if model.cloud.enabled {
                Button("Reset and delete iCloud save", role: .destructive) { model.reset(eraseCloud: true) }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This clears your learned positions, XP, quests, achievements, streak and best Blitz run on this device." +
                (model.cloud.enabled ? " Saving to iCloud will be turned off here. Turn it back on to combine with a save that’s still in iCloud. Your other devices keep their progress." : "") +
                " Anything already in Game Center stays there.")
        }
        .alert("Review reminder", isPresented: Binding(
            get: { reminderError != nil }, set: { if !$0 { reminderError = nil } }
        )) {
            Button("OK") { reminderError = nil }
        } message: {
            Text(reminderError ?? "")
        }
    }

    private var cloudText: String {
        switch model.cloud.status {
        case .off: "Progress stays on this device only."
        case .ready: "Keeps your progress in step across your devices when you’re signed in to iCloud. Practice always works offline."
        case .noSave: "There’s no London Trainer save in this iCloud account. Your progress is safe on this device."
        case .otherSave: "This iCloud account has a different save. Your progress is safe on this device and hasn’t been combined with it."
        case .unreadable: "The iCloud save was made by a newer version. Update London Trainer to sync. Your progress is safe on this device."
        case .full: "The iCloud save is too large to update. Your progress is safe on this device."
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
