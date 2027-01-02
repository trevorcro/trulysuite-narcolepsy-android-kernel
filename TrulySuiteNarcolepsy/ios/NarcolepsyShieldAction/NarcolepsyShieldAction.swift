import ManagedSettings

/// Narcolepsy Helper's ShieldAction extension (the user asked, 2026-11-16):
/// the cover's "Send me a reminder" button. A shield may not open an app,
/// so it posts the "Are you awake?" notification (tapping it opens
/// Narcolepsy Helper, where the dot is) and closes the covered app.
///
/// NarcolepsyShared.swift (packages/truly_narcolepsy/ios/Classes) is
/// compiled into this target by reference (IOS-SETUP.md).
class NarcolepsyShieldAction: ShieldActionDelegate {
    override func handle(
        action: ShieldAction, for application: ApplicationToken,
        completionHandler: @escaping (ShieldActionResponse) -> Void
    ) {
        respond(action, completionHandler)
    }

    override func handle(
        action: ShieldAction, for webDomain: WebDomainToken,
        completionHandler: @escaping (ShieldActionResponse) -> Void
    ) {
        respond(action, completionHandler)
    }

    override func handle(
        action: ShieldAction, for category: ActivityCategoryToken,
        completionHandler: @escaping (ShieldActionResponse) -> Void
    ) {
        respond(action, completionHandler)
    }

    private func respond(
        _ action: ShieldAction, _ done: @escaping (ShieldActionResponse) -> Void
    ) {
        switch action {
        case .primaryButtonPressed:
            NarcolepsyShared.notifyCheck()
            done(.close)
        case .secondaryButtonPressed:
            done(.defer)
        @unknown default:
            done(.close)
        }
    }
}
