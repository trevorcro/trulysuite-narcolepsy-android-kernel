import ManagedSettings
import ManagedSettingsUI
import UIKit

/// Narcolepsy Helper's ShieldConfiguration extension (the user asked,
/// 2026-11-16): what an app covered by a waiting check looks like. Calm,
/// plain words (a medical condition): never alarming.
///
/// iOS draws it; the button cannot open Narcolepsy Helper (no shield may
/// open an app), so it asks NarcolepsyShieldAction for a notification that
/// does.
class NarcolepsyShieldConfiguration: ShieldConfigurationDataSource {
    override func configuration(shielding application: Application) -> ShieldConfiguration {
        cover
    }

    override func configuration(
        shielding application: Application, in category: ActivityCategory
    ) -> ShieldConfiguration {
        cover
    }

    override func configuration(shielding webDomain: WebDomain) -> ShieldConfiguration {
        cover
    }

    override func configuration(
        shielding webDomain: WebDomain, in category: ActivityCategory
    ) -> ShieldConfiguration {
        cover
    }

    // The Android check's colours: the dark cover, the mint dot.
    private static let night = UIColor(red: 0x10 / 255, green: 0x1A / 255, blue: 0x20 / 255, alpha: 0.95)
    private static let mint = UIColor(red: 0x02 / 255, green: 0xC3 / 255, blue: 0x9A / 255, alpha: 1)
    private static let soft = UIColor(red: 0xE6 / 255, green: 0xF4 / 255, blue: 0xEF / 255, alpha: 1)

    private var cover: ShieldConfiguration {
        ShieldConfiguration(
            backgroundBlurStyle: .systemThickMaterialDark,
            backgroundColor: Self.night,
            icon: UIImage(systemName: "moon.zzz.fill")?
                .withTintColor(Self.mint, renderingMode: .alwaysOriginal),
            title: ShieldConfiguration.Label(text: "Are you awake?", color: .white),
            subtitle: ShieldConfiguration.Label(
                text: "Open Truly Awake from your home screen and tap the "
                    + "moving dot 5 times. Your apps come back as soon as you do.",
                color: Self.soft),
            primaryButtonLabel: ShieldConfiguration.Label(
                text: "Send me a reminder", color: Self.night),
            primaryButtonBackgroundColor: Self.mint,
            secondaryButtonLabel: nil)
    }
}
