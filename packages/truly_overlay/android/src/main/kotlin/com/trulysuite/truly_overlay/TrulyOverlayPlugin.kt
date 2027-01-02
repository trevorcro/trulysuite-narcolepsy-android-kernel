package com.trulysuite.truly_overlay

import io.flutter.embedding.engine.plugins.FlutterPlugin

/**
 * Nothing for Dart: the package is its Kotlin (OverlayWindows, TapWatch,
 * WakeGesture), used by other packages' Kotlin. Registered as a plugin only
 * so the app's build includes it.
 */
class TrulyOverlayPlugin : FlutterPlugin {
    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {}
    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {}
}
