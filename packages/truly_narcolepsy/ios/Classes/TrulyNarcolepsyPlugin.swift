import FamilyControls
import Flutter
import SwiftUI
import UIKit
import UserNotifications

/// Narcolepsy Helper's iPhone side (the user asked, 2026-11-16), the same
/// channel as Android's TrulyNarcolepsyPlugin.kt so one NarcolepsyPage
/// works on both:
///
///   trulysuite/narcolepsy  `status` -> {watching, running, minutes,
///                          countingSince, screenTime, appsChosen,
///                          allowedChosen, covered, coveredAt,
///                          notifications, lastCheckAt, lastCheckOutcome}
///                          (times in wall-clock ms, 0 for none; Android's
///                          overlay/admin/checking are always false here);
///                          `setWatching` {on} -> the Screen Time count
///                          started or stopped (true when it is as asked;
///                          off also takes the cover away);
///                          `setMinutes` {minutes} -> kept, the count
///                          started again;
///                          `askScreenTime` -> Screen Time's own question
///                          (individual authorization), true when allowed;
///                          `chooseApps` {which: watched|allowed} -> the
///                          FamilyActivityPicker; how many are chosen after,
///                          or null when cancelled;
///                          `askNotifications` -> true when allowed;
///                          `checkDone` {outcome, real} -> the dot screen's
///                          outcome (Dart's NarcolepsyDotCheck): passed takes
///                          the cover away and starts the count again.
///
/// The work is NarcolepsyShared's (shared with the app's extensions).
public class TrulyNarcolepsyPlugin: NSObject, FlutterPlugin {
    public static func register(with registrar: FlutterPluginRegistrar) {
        let channel = FlutterMethodChannel(
            name: "trulysuite/narcolepsy", binaryMessenger: registrar.messenger())
        registrar.addMethodCallDelegate(TrulyNarcolepsyPlugin(), channel: channel)
    }

    public func handle(_ call: FlutterMethodCall, result: @escaping FlutterResult) {
        let args = call.arguments as? [String: Any] ?? [:]
        switch call.method {
        case "status":
            status(result)
        case "setWatching":
            result(setWatching(args["on"] as? Bool == true))
        case "setMinutes":
            let minutes = (args["minutes"] as? Int) ?? NarcolepsyShared.defaultMinutes
            NarcolepsyShared.minutes = minutes
            if NarcolepsyShared.watching && !NarcolepsyShared.covered {
                NarcolepsyShared.startCounting()
            }
            result(NarcolepsyShared.minutes)
        case "askScreenTime":
            askScreenTime(result)
        case "chooseApps":
            chooseApps(allowed: (args["which"] as? String) == "allowed", result)
        case "askNotifications":
            UNUserNotificationCenter.current().requestAuthorization(
                options: [.alert, .sound, .badge]
            ) { granted, _ in
                DispatchQueue.main.async { result(granted) }
            }
        case "checkDone":
            checkDone(outcome: args["outcome"] as? String ?? "unknown",
                      real: args["real"] as? Bool == true)
            result(true)
        default:
            result(FlutterMethodNotImplemented)
        }
    }

    // ----------------------------------------------------------- status

    private static func ms(_ d: Date?) -> Int64 {
        d.map { Int64($0.timeIntervalSince1970 * 1000) } ?? 0
    }

    private func status(_ result: @escaping FlutterResult) {
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let notifications: Bool
            switch settings.authorizationStatus {
            case .authorized, .provisional, .ephemeral: notifications = true
            default: notifications = false
            }
            DispatchQueue.main.async {
                let s = NarcolepsyShared.self
                result([
                    "watching": s.watching,
                    "running": s.watching && (s.counting || s.covered),
                    "minutes": s.minutes,
                    "countingSince": Self.ms(s.countingSince),
                    "screenTime": s.authorized,
                    "appsChosen": s.count(s.watched),
                    "allowedChosen": s.count(s.allowed),
                    "covered": s.covered,
                    "coveredAt": Self.ms(s.coveredAt),
                    "notifications": notifications,
                    "overlay": false,
                    "admin": false,
                    "checking": false,
                    "lastCheckAt": Self.ms(s.lastCheckAt),
                    "lastCheckOutcome": s.lastCheckOutcome.map { $0 as Any } ?? NSNull(),
                ] as [String: Any])
            }
        }
    }

    // ---------------------------------------------------------- actions

    private func setWatching(_ on: Bool) -> Bool {
        let s = NarcolepsyShared.self
        if !on {
            s.watching = false
            s.stopCounting()
            s.uncover()
            s.clearNotices()
            return true
        }
        guard s.authorized, s.count(s.watched) > 0 else { return false }
        s.watching = true
        if s.covered { return true }  // the count starts again once the dot is tapped
        let ok = s.startCounting()
        if !ok { s.watching = false }
        return ok
    }

    private func askScreenTime(_ result: @escaping FlutterResult) {
        Task { @MainActor in
            do {
                try await AuthorizationCenter.shared.requestAuthorization(for: .individual)
            } catch {
                NSLog("Narcolepsy Helper: Screen Time not allowed: \(error)")
            }
            result(NarcolepsyShared.authorized)
        }
    }

    private func checkDone(outcome: String, real: Bool) {
        let s = NarcolepsyShared.self
        if real { s.record(outcome == "passed" ? "passed" : "covered") }
        guard outcome == "passed" else { return }
        // Awake: the cover off, and the count from now (a test too, as on
        // Android, where a passed test starts the unlocked clock again).
        s.uncover()
        s.clearNotices()
        if s.watching { s.startCounting() }
    }

    // ------------------------------------------------------- the picker

    private func chooseApps(allowed: Bool, _ result: @escaping FlutterResult) {
        guard let host = Self.topController() else {
            result(nil)
            return
        }
        let s = NarcolepsyShared.self
        var answered = false
        let view = NarcolepsyPickerView(
            selection: allowed ? s.allowed : s.watched,
            title: allowed ? "Never cover" : "Apps to count",
            explain: allowed
                ? "These are never covered when a check is waiting. Choose "
                    + "Truly Awake here, so you can always open it to tap "
                    + "the dot. Phone or Maps too, if you like."
                : "Use of these counts towards a check. Tap \"All Apps & "
                    + "Categories\" to count everything."
        ) { [weak host] chosen in
            host?.dismiss(animated: true)
            guard !answered else { return }
            answered = true
            guard let chosen else {
                result(nil)
                return
            }
            if allowed {
                s.allowed = chosen
                if s.covered { s.cover() }  // the new list at once
            } else {
                s.watched = chosen
                if s.watching && !s.covered { s.startCounting() }
            }
            result(s.count(chosen))
        }
        let sheet = UIHostingController(rootView: view)
        // Only Done or Cancel close it, so the answer always comes back.
        sheet.isModalInPresentation = true
        host.present(sheet, animated: true)
    }

    private static func topController() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let windows = scenes.flatMap { $0.windows }
        var top = (windows.first { $0.isKeyWindow } ?? windows.first)?.rootViewController
        while let shown = top?.presentedViewController { top = shown }
        return top
    }
}

/// Screen Time's own picker (FamilyActivityPicker): the app never sees what
/// is chosen, only opaque tokens it hands back to Screen Time.
struct NarcolepsyPickerView: View {
    @State private var selection: FamilyActivitySelection
    let title: String
    let explain: String
    let done: (FamilyActivitySelection?) -> Void

    init(selection: FamilyActivitySelection, title: String, explain: String,
         done: @escaping (FamilyActivitySelection?) -> Void)
    {
        _selection = State(initialValue: selection)
        self.title = title
        self.explain = explain
        self.done = done
    }

    var body: some View {
        NavigationView {
            VStack(spacing: 0) {
                Text(explain)
                    .font(.subheadline)
                    .foregroundColor(.secondary)
                    .padding()
                FamilyActivityPicker(selection: $selection)
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { done(nil) }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { done(selection) }
                }
            }
        }
        .navigationViewStyle(.stack)
    }
}
