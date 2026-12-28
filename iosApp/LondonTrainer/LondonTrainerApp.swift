import Shared
import SwiftUI
import UserNotifications

@main
struct LondonTrainerApp: App {
    @UIApplicationDelegateAdaptor(TrainerDelegate.self) private var delegate

    var body: some Scene {
        WindowGroup {
            TrainerRoot(delegate: delegate)
                .preferredColorScheme(.dark)
                .tint(Palette.green)
        }
    }
}

@MainActor
final class TrainerDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    var model: TrainerModel?
    var requestedOpening: String?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        TrainerAnalytics.configure()
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse
    ) async {
        guard let id = response.notification.request.content.userInfo["opening"] as? String else { return }
        if let model, let opening = model.openings.byId(id: id) {
            model.home()
            model.select(opening)
        } else {
            requestedOpening = id
        }
    }
}

struct TrainerRoot: View {
    let delegate: TrainerDelegate
    @State private var model: TrainerModel?
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Group {
            if let model { TrainerPages(model: model) }
            else { ProgressView() }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.felt.ignoresSafeArea())
        .task {
            guard model == nil else { return }
            let loaded = TrainerModel()
            delegate.model = loaded
            if let id = delegate.requestedOpening, let opening = loaded.openings.byId(id: id) {
                loaded.select(opening)
            }
            model = loaded
            ReviewReminders.refresh()
        }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in
            model?.today = TrainerModel.epochDay()
            ReviewReminders.refresh()
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { model?.cloud.sync() }
            if phase == .active {
                model?.today = TrainerModel.epochDay()
                model?.cloud.sync()
                ReviewReminders.refresh()
            }
        }
    }
}

struct TrainerPages: View {
    var model: TrainerModel

    var body: some View {
        NavigationStack(path: Binding(
            get: { model.page == .home ? [] : [model.page] },
            set: { if $0.isEmpty { model.home() } }
        )) {
            Group {
                if let course = model.course { HomeScreen(model: model, course: course) }
                else { ProgressView() }
            }
            .navigationTitle("London Trainer")
            .navigationDestination(for: Page.self) { page in
                Group {
                    if let course = model.course {
                        switch page {
                        case .guide: GuideScreen(course: course, theme: BoardTheme.all[model.board])
                        case .settings: SettingsScreen(model: model, course: course)
                        case .progress: ProgressScreen(model: model, course: course)
                        case .explore: ExplorerScreen(model: model, course: course).id(course.opening.id)
                        case .quests: QuestsScreen(model: model, course: course)
                        case .drill:
                            if let session = model.drill {
                                DrillScreen(model: model, session: session).id(ObjectIdentifier(session))
                            }
                        case .home: EmptyView()
                        }
                    } else { ProgressView() }
                }
                .navigationTitle(page.rawValue)
                .navigationBarTitleDisplayMode(.inline)
            }
        }
        .toolbarBackgroundVisibility(.visible, for: .navigationBar)
        .task(id: model.opening.id) { await model.loadCourse() }
    }
}
