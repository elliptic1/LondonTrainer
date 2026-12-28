import Foundation
import Observation
import Shared

/// Keeps one save in the player's iCloud key-value store. iOS holds it on the device and uploads it when it can,
/// so nothing here waits for a network or needs an account. Merging and the account rules are in CloudSave.kt.
@Observable @MainActor
final class CloudSync {
    enum Status { case off, ready, noSave, otherSave, unreadable, full }

    private(set) var status = Status.ready
    private(set) var enabled: Bool

    private static let settings = "cloud"
    private static let key = "save"
    /// iCloud's limit is 1 MB in total. Knowing every London position takes about 400 KB.
    private static let limit = 1_000_000

    @ObservationIgnored private let store = NSUbiquitousKeyValueStore.default
    @ObservationIgnored private weak var model: TrainerModel?
    @ObservationIgnored private var pending: Task<Void, Never>?
    @ObservationIgnored private var busy = false

    /// Every save this device has been part of.
    private var ids: Set<String> {
        get { Set(TrainerStorage.values(Self.settings)["ids"] as? [String] ?? []) }
        set { TrainerStorage.update(Self.settings, ["ids": newValue.sorted()]) }
    }
    /// An account switch is waiting for the player to decide.
    private var paused: Bool {
        get { TrainerStorage.values(Self.settings)["paused"] as? Bool ?? false }
        set { TrainerStorage.update(Self.settings, ["paused": newValue]) }
    }
    /// Whether an iCloud account is known to have been behind those saves. iOS also keeps a save while signed out,
    /// and signing in for the first time after that isn't an account switch.
    private var hadAccount: Bool {
        get { TrainerStorage.values(Self.settings)["account"] as? Bool ?? false }
        set { if newValue != hadAccount { TrainerStorage.update(Self.settings, ["account": newValue]) } }
    }

    init() {
        enabled = TrainerStorage.values(Self.settings)["enabled"] as? Bool ?? true
        if !enabled { status = .off }
    }

    func start(_ model: TrainerModel) {
        self.model = model
        NotificationCenter.default.addObserver(
            forName: NSUbiquitousKeyValueStore.didChangeExternallyNotification, object: store, queue: .main
        ) { [weak self] note in
            let reason = note.userInfo?[NSUbiquitousKeyValueStoreChangeReasonKey] as? Int
            MainActor.assumeIsolated { self?.changed(reason) }
        }
        store.synchronize()
        sync()
    }

    private func changed(_ reason: Int?) {
        switch reason {
        case NSUbiquitousKeyValueStoreQuotaViolationChange: status = .full
        case NSUbiquitousKeyValueStoreAccountChange: sync(.accountchange)
        // The first download replaced anything written before it, so send this device's side again.
        case NSUbiquitousKeyValueStoreInitialSyncChange: sync(.serverchange)
        // Take it in without answering: two devices replying to each other would never stop.
        default: sync(.serverchange, upload: false)
        }
    }

    /// Something changed here: save soon, once things settle.
    func schedule() {
        guard enabled, !busy else { return }
        pending?.cancel()
        pending = Task { [weak self] in
            try? await Task.sleep(for: .seconds(3))
            if !Task.isCancelled { self?.sync() }
        }
    }

    func sync(_ reason: SyncReason = .routine, upload: Bool = true, force: Bool = false) {
        guard enabled, let model else { return }
        pending?.cancel()
        let text = store.string(forKey: Self.key)
        let cloud = text.flatMap { CloudSaveKt.decodeCloudSave(text: $0) }
        if text != nil, cloud == nil {
            status = .unreadable
            return
        }
        if reason == .serverchange { hadAccount = true }
        let mine = hadAccount ? ids : []
        guard force || CloudSaveKt.maySync(mine: mine, cloud: cloud?.ids, reason: reason, paused: paused) else {
            if reason == .accountchange { paused = true }
            status = cloud == nil ? .noSave : .otherSave
            return
        }
        // Nothing here and nothing there: the save may still be on its way down, so don't start another.
        if cloud == nil, !force, !model.hasProgress { return }

        let local = model.cloudSnapshot(ids: mine.isEmpty && cloud == nil ? [UUID().uuidString] : mine)
        let merged = cloud?.merge(other: local) ?? local
        busy = true
        model.absorb(merged)
        busy = false
        ids = merged.ids
        if FileManager.default.ubiquityIdentityToken != nil { hadAccount = true }
        paused = false
        status = .ready
        guard upload, cloud.map({ !$0.isEqual(merged) }) ?? true else { return }
        let encoded = merged.encode()
        guard encoded.utf8.count < Self.limit else {
            status = .full
            return
        }
        store.set(encoded, forKey: Self.key)
        store.synchronize()
    }

    func setEnabled(_ on: Bool) {
        pending?.cancel()
        enabled = on
        TrainerStorage.update(Self.settings, ["enabled": on])
        status = on ? .ready : .off
        if on { sync() }
    }

    /// Deletes the save from iCloud. Other devices keep their own progress, and won't put it back unasked.
    func erase() {
        store.removeObject(forKey: Self.key)
        store.synchronize()
        ids = []
        paused = false
    }
}
