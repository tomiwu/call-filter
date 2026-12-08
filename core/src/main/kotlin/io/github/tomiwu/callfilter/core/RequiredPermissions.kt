package io.github.tomiwu.callfilter.core

private const val FIRST_SDK_WITH_NOTIFICATION_PERMISSION = 33

/**
 * Runtime permissions the main screen asks for, by Android SDK level.
 * Notifications need a runtime permission from Android 13 (SDK 33).
 */
fun requiredPermissions(sdkInt: Int): List<String> =
    listOf("android.permission.READ_CONTACTS", "android.permission.RECORD_AUDIO") +
        if (sdkInt >= FIRST_SDK_WITH_NOTIFICATION_PERMISSION) {
            listOf("android.permission.POST_NOTIFICATIONS")
        } else {
            emptyList()
        }
