import DeviceActivity
import FamilyControls
import Foundation
import ManagedSettings
import UserNotifications

/// Narcolepsy Helper on an iPhone (the user asked, 2026-11-16), the part
/// every piece needs: the settings in the App Group's UserDefaults, the
/// Screen Time count (DeviceActivity), the cover over the apps
/// (ManagedSettings) and the "Are you awake?" notification.
///
/// ONE file (DESIGN DECISION #1): compiled into the plugin through its
/// podspec, and into the app's three extensions (NarcolepsyMonitor,
/// NarcolepsyShieldConfiguration, NarcolepsyShieldAction) by a file
/// reference to this same path in Xcode (TrulySuiteNarcolepsy/IOS-SETUP.md),
/// never copied. No Flutter in it, so the extensions can build it.
///
/// What an iPhone allows, and how it differs from Android:
/// - No app may know how long the phone has been unlocked. Screen Time
///   counts **use of the apps the user chose** (FamilyActivityPicker; "All
///   apps and categories" is one tap there) since the count started. The
///   count starts again when a check is passed, when the minutes change,
///   when the watch is turned on, and each day at the same time.
/// - No app may lock the phone. When the count reaches the minutes,
///   NarcolepsyMonitor covers every app (a Screen Time shield) except the
///   ones the user said never to cover, and posts a time-sensitive
///   notification. The cover stays until the dot is tapped 5 times in 30
///   seconds in Narcolepsy Helper itself.
@available(iOS 16.0, *)
enum NarcolepsyShared {
    static let appGroup = "group.com.trulysuite.narcolepsy"

    static let defaultMinutes = 15
    static let minMinutes = 1
    static let maxMinutes = 240

    /// The Screen Time count's names (one activity, one event).
    static let activity = DeviceActivityName("com.trulysuite.narcolepsy.watch")
    static let event = DeviceActivityEvent.Name("com.trulysuite.narcolepsy.minutes")

    /// Narcolepsy Helper's own settings store, so clearing it never touches
    /// anything else.
    static let storeName = ManagedSettingsStore.Name("com.trulysuite.narcolepsy")

    /// The notification's ids: the one now, and the reminder after.
    static let noticeNow = "com.trulysuite.narcolepsy.check"
    static let noticeLater = "com.trulysuite.narcolepsy.check.reminder"

    /// The reminder's wait, when the cover is still up.
    static let reminderSeconds: TimeInterval = 5 * 60

    private enum Key {
        static let watching = "watching"
        static let minutes = "minutes"
        static let watched = "watchedApps"
        static let allowed = "allowedApps"
        static let countingSince = "countingSince"
        static let coveredAt = "coveredAt"
        static let lastCheckAt = "lastCheckAt"
        static let lastCheckOutcome = "lastCheckOutcome"
    }

    static var defaults: UserDefaults {
        UserDefaults(suiteName: appGroup) ?? .standard
    }

    // ------------------------------------------------------------ settings

    /// The user has the watch on.
    static var watching: Bool {
        get { defaults.bool(forKey: Key.watching) }
        set { defaults.set(newValue, forKey: Key.watching) }
    }

    /// Minutes of app use before a check.
    static var minutes: Int {
        get {
            let m = defaults.integer(forKey: Key.minutes)
            return m <= 0 ? defaultMinutes : min(max(m, minMinutes), maxMinutes)
        }
        set { defaults.set(min(max(newValue, minMinutes), maxMinutes), forKey: Key.minutes) }
    }

    /// The apps, categories and websites whose use is counted.
    static var watched: FamilyActivitySelection {
        get { selection(Key.watched) }
        set { setSelection(newValue, Key.watched) }
    }

    /// The apps never covered (Narcolepsy Helper itself, and say Phone or
    /// Maps). Optional.
    static var allowed: FamilyActivitySelection {
        get { selection(Key.allowed) }
        set { setSelection(newValue, Key.allowed) }
    }

    static func count(_ s: FamilyActivitySelection) -> Int {
        s.applicationTokens.count + s.categoryTokens.count + s.webDomainTokens.count
    }

    /// When the count started; nil while nothing is counting.
    static var countingSince: Date? {
        get { date(Key.countingSince) }
        set { setDate(newValue, Key.countingSince) }
    }

    /// When the apps were covered; nil while they are not.
    static var coveredAt: Date? {
        get { date(Key.coveredAt) }
        set { setDate(newValue, Key.coveredAt) }
    }

    static var lastCheckAt: Date? { date(Key.lastCheckAt) }

    static var lastCheckOutcome: String? { defaults.string(forKey: Key.lastCheckOutcome) }

    /// A real check's outcome (the Dart side's NarcolepsyOutcome names).
    static func record(_ outcome: String) {
        setDate(Date(), Key.lastCheckAt)
        defaults.set(outcome, forKey: Key.lastCheckOutcome)
    }

    // ------------------------------------------------------- the count

    static var authorized: Bool {
        AuthorizationCenter.shared.authorizationStatus == .approved
    }

    /// Screen Time is counting now.
    static var counting: Bool {
        DeviceActivityCenter().activities.contains(activity)
    }

    /// The count started (again) from now. False when nothing is chosen to
    /// count, or Screen Time refused.
    ///
    /// The schedule runs from now until a minute before the same time
    /// tomorrow (crossing midnight), repeating, so the count is of use since
    /// now; Screen Time starts it again each day at this time.
    @discardableResult
    static func startCounting() -> Bool {
        let center = DeviceActivityCenter()
        center.stopMonitoring([activity])
        let chosen = watched
        guard count(chosen) > 0 else {
            countingSince = nil
            return false
        }
        let calendar = Calendar.current
        let now = Date()
        let start = calendar.dateComponents([.hour, .minute, .second], from: now)
        let end = calendar.dateComponents(
            [.hour, .minute, .second], from: now.addingTimeInterval(-60))
        let schedule = DeviceActivitySchedule(
            intervalStart: start, intervalEnd: end, repeats: true)
        let threshold = DateComponents(minute: minutes)
        let reached: DeviceActivityEvent
        if #available(iOS 17.4, *) {
            // Never the use from before now (iOS 17.4 lets it be said).
            reached = DeviceActivityEvent(
                applications: chosen.applicationTokens,
                categories: chosen.categoryTokens,
                webDomains: chosen.webDomainTokens,
                threshold: threshold,
                includesPastActivity: false)
        } else {
            reached = DeviceActivityEvent(
                applications: chosen.applicationTokens,
                categories: chosen.categoryTokens,
                webDomains: chosen.webDomainTokens,
                threshold: threshold)
        }
        do {
            try center.startMonitoring(activity, during: schedule, events: [event: reached])
            countingSince = now
            return true
        } catch {
            NSLog("Narcolepsy Helper: Screen Time would not start counting: \(error)")
            countingSince = nil
            return false
        }
    }

    static func stopCounting() {
        DeviceActivityCenter().stopMonitoring([activity])
        countingSince = nil
    }

    // ------------------------------------------------------- the cover

    /// Every app covered (but the ones never to cover), and every website.
    static func cover() {
        let store = ManagedSettingsStore(named: storeName)
        store.shield.applicationCategories = .all(except: allowed.applicationTokens)
        store.shield.webDomainCategories = .all(except: allowed.webDomainTokens)
        coveredAt = Date()
    }

    /// The cover taken off.
    static func uncover() {
        ManagedSettingsStore(named: storeName).clearAllSettings()
        coveredAt = nil
    }

    /// The cover is up.
    static var covered: Bool {
        coveredAt != nil
            || ManagedSettingsStore(named: storeName).shield.applicationCategories != nil
    }

    // -------------------------------------------------- the notification

    /// "Are you awake?" now (time-sensitive, so a Focus lets it through),
    /// and a reminder later if the cover is still up then. Tapping either
    /// opens Narcolepsy Helper, where the dot is.
    static func notifyCheck() {
        let center = UNUserNotificationCenter.current()
        center.add(request(noticeNow, after: nil,
                           body: "Open Truly Awake and tap the moving dot."))
        center.add(request(noticeLater, after: reminderSeconds,
                           body: "Your apps are still covered. Open Truly Awake "
                               + "and tap the moving dot when you are ready."))
    }

    /// The notifications taken away (the check was passed, or the watch
    /// turned off).
    static func clearNotices() {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: [noticeNow, noticeLater])
        center.removeDeliveredNotifications(withIdentifiers: [noticeNow, noticeLater])
    }

    private static func request(_ id: String, after: TimeInterval?, body: String)
        -> UNNotificationRequest
    {
        let content = UNMutableNotificationContent()
        content.title = "Are you awake?"
        content.body = body
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        let trigger = after.map {
            UNTimeIntervalNotificationTrigger(timeInterval: $0, repeats: false)
        }
        return UNNotificationRequest(identifier: id, content: content, trigger: trigger)
    }

    // ------------------------------------------------------------- store

    private static func selection(_ key: String) -> FamilyActivitySelection {
        guard let data = defaults.data(forKey: key),
              let s = try? PropertyListDecoder().decode(FamilyActivitySelection.self, from: data)
        else { return FamilyActivitySelection(includeEntireCategory: true) }
        return s
    }

    private static func setSelection(_ s: FamilyActivitySelection, _ key: String) {
        if let data = try? PropertyListEncoder().encode(s) {
            defaults.set(data, forKey: key)
        }
    }

    private static func date(_ key: String) -> Date? {
        let t = defaults.double(forKey: key)
        return t > 0 ? Date(timeIntervalSince1970: t) : nil
    }

    private static func setDate(_ d: Date?, _ key: String) {
        if let d {
            defaults.set(d.timeIntervalSince1970, forKey: key)
        } else {
            defaults.removeObject(forKey: key)
        }
    }
}
