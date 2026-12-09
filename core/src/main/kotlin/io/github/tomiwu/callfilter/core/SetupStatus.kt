package io.github.tomiwu.callfilter.core

private const val FIRST_SDK_WITH_RESTRICTED_SETTINGS = 33

/** The four checks of the status block in the settings of the call filter. */
enum class StatusKind { DefaultPhone, RestrictedSettings, Accessibility, Microphone }

/** What the edge read from the device. [restrictedAppOpAllowed] is the system answer for restricted settings. */
data class SetupInputs(
    val defaultPhoneApp: Boolean,
    val restrictedAppOpAllowed: Boolean,
    val accessibilityOn: Boolean,
    val microphoneGranted: Boolean,
    val sdkInt: Int,
)

/** One row of the status block. [ok] is the good answer: yes, allowed, on, granted. */
data class StatusRow(
    val kind: StatusKind,
    val ok: Boolean,
)

/**
 * Restricted settings only exist from Android 13 (SDK 33), for an app that the user installed from a file.
 * They are allowed when the system says so. A running accessibility service proves that they are allowed.
 */
fun restrictedSettingsAllowed(
    sdkInt: Int,
    appOpAllowed: Boolean,
    accessibilityOn: Boolean,
): Boolean = listOf(sdkInt < FIRST_SDK_WITH_RESTRICTED_SETTINGS, appOpAllowed, accessibilityOn).any { it }

fun statusRows(inputs: SetupInputs): List<StatusRow> =
    listOf(
        StatusRow(StatusKind.DefaultPhone, inputs.defaultPhoneApp),
        StatusRow(
            StatusKind.RestrictedSettings,
            restrictedSettingsAllowed(inputs.sdkInt, inputs.restrictedAppOpAllowed, inputs.accessibilityOn),
        ),
        StatusRow(StatusKind.Accessibility, inputs.accessibilityOn),
        StatusRow(StatusKind.Microphone, inputs.microphoneGranted),
    )
