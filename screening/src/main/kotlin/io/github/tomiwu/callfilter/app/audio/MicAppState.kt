package io.github.tomiwu.callfilter.app.audio

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.view.accessibility.AccessibilityManager
import io.github.tomiwu.callfilter.app.foldNullable

/**
 * Edge: the app and screen state that Android uses to decide whether it silences a capture
 * (process importance, screen on, lock screen, accessibility). Numbers and flags only, for the log.
 */
fun captureStateText(context: Context): String =
    "importance=${ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance} " +
        "interactive=${readState(context.getSystemService(PowerManager::class.java), PowerManager::isInteractive)} " +
        "locked=${readState(
            context.getSystemService(KeyguardManager::class.java),
            KeyguardManager::isKeyguardLocked,
        )} " +
        "a11y=${readState(context.getSystemService(AccessibilityManager::class.java), AccessibilityManager::isEnabled)}"

/** The flag that [read] takes from [service], or null when the platform has no such service. */
internal fun <S : Any> readState(
    service: S?,
    read: (S) -> Boolean,
): Boolean? = service.foldNullable({ null }, read)
