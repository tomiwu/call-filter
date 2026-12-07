package io.github.tomiwu.callfilter.app.dialer

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import io.github.tomiwu.callfilter.app.logStep

/**
 * Edge: an accessibility service that does nothing. It reads no screen and handles no event.
 * Android lets an enabled accessibility service capture the microphone during a call.
 * An ordinary app, even the default phone app, gets silence. Without this service
 * the app cannot hear what the caller says after the greeting.
 */
class CallAudioAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        logStep("accessibility", "service connected: call microphone capture is allowed")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit
}
