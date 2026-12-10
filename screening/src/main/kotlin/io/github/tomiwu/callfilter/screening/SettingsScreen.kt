package io.github.tomiwu.callfilter.screening

import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.widget.SeekBar
import io.github.tomiwu.callfilter.app.audio.ImportResult
import io.github.tomiwu.callfilter.app.dialer.accessibilitySettingsIntent
import io.github.tomiwu.callfilter.core.StatusKind

// Pure helpers of the settings screen. The activity has no branch: these functions decide.

/** True when every switch is on. */
internal fun allOn(vararg switches: () -> Boolean): Boolean = switches.all { it() }

/** A typed secret replaces the saved one. An empty field keeps the saved one. */
internal fun mergedSecret(
    typed: String,
    saved: String,
): String = typed.trim().ifBlank { saved }

/** True for the result of an app-op check when the system allows the operation. */
internal fun appOpAllowed(mode: Int): Boolean = mode == AppOpsManager.MODE_ALLOWED

internal fun secretStatusRes(saved: Boolean): Int =
    if (saved) R.string.settings_secret_set else R.string.settings_secret_unset

/** The text of a greeting row or of a clip row: the summary of the stored file, or the text for no file. */
internal fun greetingRowText(
    stored: Boolean,
    noneText: String,
    summary: () -> String,
): String = if (stored) summary() else noneText

/** The listener of the "Answer after" slider. It reports each position, so no branch is needed. */
internal class AnswerDelayListener(
    private val onChange: (Int) -> Unit,
) : SeekBar.OnSeekBarChangeListener {
    override fun onProgressChanged(
        seekBar: SeekBar,
        progress: Int,
        fromUser: Boolean,
    ) = onChange(progress)

    override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

    override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
}

internal const val REQUEST_PICK_GREETING = 2

/** The result of the document picker, or null when the owner cancelled or the request was another one. */
internal fun <T : Any, U : Any> picked(
    requestCode: Int,
    resultCode: Int,
    data: T?,
    uriOf: (T) -> U?,
): U? = pickedFor(REQUEST_PICK_GREETING, requestCode, resultCode, data, uriOf)

internal fun <T : Any, U : Any> pickedFor(
    expectedCode: Int,
    requestCode: Int,
    resultCode: Int,
    data: T?,
    uriOf: (T) -> U?,
): U? = okPickData(isConfirmedPick(expectedCode, requestCode, resultCode), data)?.let(uriOf)

/** True when the result comes from the expected picker and the owner confirmed it. */
private fun isConfirmedPick(
    expectedCode: Int,
    requestCode: Int,
    resultCode: Int,
): Boolean = listOf(requestCode == expectedCode, resultCode == Activity.RESULT_OK).all { it }

/** The picked data when the pick was confirmed. Null otherwise. */
private fun <T : Any> okPickData(
    confirmed: Boolean,
    data: T?,
): T? = listOfNotNull(data.takeIf { confirmed }).firstOrNull()

/** The texts and the system screen of one status row. */
internal class StatusText(
    val labelRes: Int,
    val yesRes: Int,
    val noRes: Int,
    val action: (Context) -> Intent,
) {
    fun answerRes(ok: Boolean): Int = if (ok) yesRes else noRes
}

internal val STATUS_TEXTS: Map<StatusKind, StatusText> =
    mapOf(
        StatusKind.DefaultPhone to
            StatusText(
                R.string.settings_status_default_phone,
                R.string.settings_yes,
                R.string.settings_no,
                ::dialerRoleRequestIntent,
            ),
        StatusKind.RestrictedSettings to
            StatusText(
                R.string.settings_status_restricted,
                R.string.settings_allowed,
                R.string.settings_needed,
                ::appSettingsIntent,
            ),
        StatusKind.Accessibility to
            StatusText(
                R.string.settings_status_accessibility,
                R.string.settings_on,
                R.string.settings_off,
            ) { accessibilitySettingsIntent() },
        StatusKind.Microphone to
            StatusText(
                R.string.settings_status_microphone,
                R.string.settings_granted,
                R.string.settings_missing,
                ::appSettingsIntent,
            ),
    )

internal val IMPORT_MESSAGES: Map<ImportResult, Int> =
    mapOf(
        ImportResult.Imported to R.string.settings_import_done,
        ImportResult.Refused to R.string.settings_import_refused,
        ImportResult.Failed to R.string.settings_import_failed,
    )
