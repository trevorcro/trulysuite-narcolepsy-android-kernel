#
# truly_narcolepsy's iPhone side (the user asked, 2026-11-16): Screen Time
# (FamilyControls, DeviceActivity, ManagedSettings) instead of Android's
# foreground service, overlay and device-admin lock. iOS 16 or later
# (individual Screen Time authorization).
#
Pod::Spec.new do |s|
  s.name             = 'truly_narcolepsy'
  s.version          = '0.1.0'
  s.summary          = "Narcolepsy Helper's watch on an iPhone: Screen Time counts app use and covers the apps until the dot is tapped."
  s.description      = <<-DESC
TrulyNarcolepsyPlugin (the trulysuite/narcolepsy channel) and NarcolepsyShared,
the App Group settings and Screen Time calls also compiled into the app's
DeviceActivityMonitor, ShieldConfiguration and ShieldAction extensions.
                       DESC
  s.homepage         = 'https://trulysuite.com'
  s.license          = { :type => 'Proprietary' }
  s.author           = 'Truly Suite'
  s.source           = { :path => '.' }
  s.source_files     = 'Classes/**/*'
  s.dependency 'Flutter'
  s.platform         = :ios, '16.0'
  s.frameworks       = 'FamilyControls', 'DeviceActivity', 'ManagedSettings', 'SwiftUI', 'UserNotifications'
  s.pod_target_xcconfig = { 'DEFINES_MODULE' => 'YES' }
  s.swift_version    = '5.0'
end
