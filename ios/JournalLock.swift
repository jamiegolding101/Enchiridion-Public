import SwiftUI
import LocalAuthentication
import UIKit

// Place a separate opaque window above sheets so a lock never destroys an unfinished edit.
@MainActor final class JournalLock: ObservableObject {
    private static let preference = "requireJournalUnlock"
    @Published private(set) var enabled = UserDefaults.standard.bool(forKey: preference)
    @Published private(set) var locked = UserDefaults.standard.bool(forKey: preference)
    @Published private(set) var checking = false
    @Published var notice: String?
    private var request: LAContext?
    private var covers: [String: UIWindow] = [:]
    private var observers: [NSObjectProtocol] = []

    init() {
        let events: [Notification.Name] = [UIScene.willDeactivateNotification,
            UIScene.didEnterBackgroundNotification, UIScene.didActivateNotification,
            UIScene.didDisconnectNotification]
        for event in events {
            observers.append(NotificationCenter.default.addObserver(forName: event, object: nil, queue: .main) { [weak self] note in
                MainActor.assumeIsolated {
                    guard let scene = note.object as? UIWindowScene else { return }
                    self?.changed(scene, event)
                }
            })
        }
    }

    private func changed(_ scene: UIWindowScene, _ event: Notification.Name) {
        let id = scene.session.persistentIdentifier
        if event == UIScene.didDisconnectNotification {
            covers.removeValue(forKey: id)?.isHidden = true
            return
        }
        if event == UIScene.didEnterBackgroundNotification {
            if enabled { lockNow() }
            else { request?.invalidate(); request = nil; checking = false }
        } else if event == UIScene.willDeactivateNotification {
            showCover(scene, interactive: false)
        } else if event == UIScene.didActivateNotification {
            refresh()
        }
    }

    private func showCover(_ scene: UIWindowScene, interactive: Bool) {
        let id = scene.session.persistentIdentifier
        let cover = covers[id] ?? UIWindow(windowScene: scene)
        cover.windowLevel = UIWindow.Level(rawValue: UIWindow.Level.normal.rawValue + 1)
        cover.backgroundColor = .systemBackground
        if interactive {
            cover.rootViewController = UIHostingController(rootView: UnlockJournal(lock: self))
        } else {
            let blank = UIViewController()
            blank.view.backgroundColor = .systemBackground
            cover.rootViewController = blank
        }
        covers[id] = cover
        cover.isHidden = false
        if interactive { cover.makeKey() }
    }

    func refresh() {
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            let id = scene.session.persistentIdentifier
            if scene.activationState != .foregroundActive {
                showCover(scene, interactive: false)
            } else if locked {
                showCover(scene, interactive: true)
            } else if let cover = covers.removeValue(forKey: id) {
                cover.isHidden = true
                cover.rootViewController = nil
                scene.windows.first { !$0.isHidden && $0.windowLevel == .normal }?.makeKey()
            }
        }
    }

    func lockNow() {
        guard enabled else { return }
        request?.invalidate()
        request = nil
        checking = false
        locked = true
        notice = nil
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        refresh()
    }

    // Both enabling and disabling require the phone owner's authentication.
    func authenticate(changeSetting: Bool) {
        guard !checking, (changeSetting ? !locked : locked) else { return }
        let context = LAContext()
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) else {
            notice = "Device authentication is unavailable. Check your device passcode in Settings."
            return
        }
        let reason = changeSetting ? "Change Enchiridion app lock" : "Unlock your journal"
        checking = true
        request = context
        notice = nil
        context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason) { [weak self] success, _ in
            DispatchQueue.main.async {
                guard let self, self.request === context else { return }
                self.request = nil
                self.checking = false
                guard success else {
                    self.notice = "Authentication cancelled or unsuccessful. Try again."
                    return
                }
                if changeSetting {
                    self.enabled.toggle()
                    UserDefaults.standard.set(self.enabled, forKey: Self.preference)
                }
                self.locked = false
                self.refresh()
            }
        }
    }
}

private struct UnlockJournal: View {
    @ObservedObject var lock: JournalLock

    var body: some View {
        VStack(spacing: 20) {
            Image(systemName: "lock.fill").font(.largeTitle)
            Text("Journal locked").font(.title2.bold())
            if let message = lock.notice { Text(message).multilineTextAlignment(.center) }
            Button("Unlock journal") { lock.authenticate(changeSetting: false) }
                .buttonStyle(.borderedProminent).disabled(lock.checking)
        }
        .padding().frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(uiColor: .systemBackground).ignoresSafeArea())
    }
}

struct JournalLockSettings: View {
    @ObservedObject var lock: JournalLock
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(lock.enabled ? "App lock is on" : "App lock is off")
                    Text("Require device authentication when you open Enchiridion and after it goes into the background. Anyone who can unlock this device may be able to open your journal.")
                    Button(lock.enabled ? "Turn off app lock" : "Turn on app lock") {
                        lock.authenticate(changeSetting: true)
                    }.disabled(lock.checking)
                    if let message = lock.notice { Text(message) }
                } footer: {
                    Text("Keep your device passcode available. App lock does not create a backup or protect copies you have shared.")
                }
            }
            .navigationTitle("App lock")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
    }
}
