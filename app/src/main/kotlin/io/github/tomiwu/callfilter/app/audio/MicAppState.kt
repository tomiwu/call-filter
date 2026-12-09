package io.github.tomiwu.callfilter.app.audio

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.view.accessibility.AccessibilityManager

/**
 * Edge: the app and screen state that Android uses to decide whether it silences a capture
 * (process importance, screen on, lock screen, accessibility). Numbers and flags only, for the log.
 */
fun captureStateText(context: Context): String =
    "importance=${ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance} " +
        "interactive=${context.getSystemService(PowerManager::class.java)?.isInteractive} " +
        "locked=${context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked} " +
        "a11y=${context.getSystemService(AccessibilityManager::class.java)?.isEnabled}"
