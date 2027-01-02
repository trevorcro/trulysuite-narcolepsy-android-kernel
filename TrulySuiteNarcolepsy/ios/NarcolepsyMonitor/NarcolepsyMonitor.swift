import DeviceActivity
import Foundation

/// Narcolepsy Helper's DeviceActivityMonitor extension (the user asked,
/// 2026-11-16): iOS runs it, not the app, when Screen Time's count of the
/// chosen apps reaches the user's minutes. It covers every app (but the
/// ones never to cover) and posts "Are you awake?". The cover comes off only
/// in the app, once the moving dot is tapped 5 times in 30 seconds.
///
/// NarcolepsyShared.swift (packages/truly_narcolepsy/ios/Classes) is
/// compiled into this target by reference (IOS-SETUP.md).
class NarcolepsyMonitor: DeviceActivityMonitor {
    override func intervalDidStart(for activity: DeviceActivityName) {
        super.intervalDidStart(for: activity)
        guard activity == NarcolepsyShared.activity, NarcolepsyShared.watching,
              !NarcolepsyShared.covered
        else { return }
        // A new day's interval: Screen Time's count starts from nothing.
        NarcolepsyShared.countingSince = Date()
    }

    override func eventDidReachThreshold(
        _ event: DeviceActivityEvent.Name, activity: DeviceActivityName
    ) {
        super.eventDidReachThreshold(event, activity: activity)
        guard activity == NarcolepsyShared.activity, event == NarcolepsyShared.event,
              NarcolepsyShared.watching
        else { return }
        NarcolepsyShared.cover()
        NarcolepsyShared.countingSince = nil
        NarcolepsyShared.notifyCheck()
    }
}
