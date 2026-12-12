package io.github.tomiwu.callfilter.screening

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.tomiwu.callfilter.app.audio.CUSTOM_GREETING_FILE_NAME
import io.github.tomiwu.callfilter.app.audio.GreetingTestPlayer
import io.github.tomiwu.callfilter.app.audio.customGreetingFile
import io.github.tomiwu.callfilter.app.audio.greetingDurationMillis
import io.github.tomiwu.callfilter.app.audio.hasCustomGreeting
import io.github.tomiwu.callfilter.app.audio.importPicked
import io.github.tomiwu.callfilter.app.audio.importPickedClip
import io.github.tomiwu.callfilter.app.audio.removeGreeting
import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.settings.ScreeningSettings
import io.github.tomiwu.callfilter.app.settings.TelegramDeviceSettings
import io.github.tomiwu.callfilter.core.MAX_ANSWER_DELAY_SECONDS
import io.github.tomiwu.callfilter.core.MAX_RING_TIME_SECONDS
import io.github.tomiwu.callfilter.core.MIN_RING_TIME_SECONDS
import io.github.tomiwu.callfilter.core.clampRingTimeSeconds
import io.github.tomiwu.callfilter.core.greetingSummary
import io.github.tomiwu.callfilter.core.statusRows

/**
 * Edge: the settings of the call filter. Rows: the filter switch, the ring delay ("Answer after", 0 to 30 s),
 * the ring time of a passed call ("Ring for you", 10 to 40 s),
 * the greeting (import, play, remove), the three extra clips (the same buttons and a status for each),
 * the Telegram notice (off by default; the token and the chat id only in masked fields) and a status block.
 * It has no branch: the pure helpers in SettingsScreen.kt and `:core` decide.
 * It never logs the token or the chat id, and it never fills a secret back into a field.
 */
class ScreeningSettingsActivity : Activity() {
    private val settings by lazy { ScreeningSettings(this) }
    private val telegram by lazy { TelegramDeviceSettings(this) }
    private val player by lazy { GreetingTestPlayer(this) }
    private val clips by lazy { ClipRows(this, settings) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_screening_settings)
        find<Switch>(R.id.settings_filter_switch).setOnCheckedChangeListener { _, on -> settings.setFilterOn(on) }
        find<Switch>(R.id.settings_telegram_switch).setOnCheckedChangeListener { _, on -> telegram.setEnabled(on) }
        find<SeekBar>(R.id.settings_answer_delay).apply {
            max = MAX_ANSWER_DELAY_SECONDS
            setOnSeekBarChangeListener(
                AnswerDelayListener { seconds ->
                    settings.setAnswerDelaySeconds(seconds)
                    showAnswerDelay(seconds)
                },
            )
        }
        wireRingTime()
        onClick(R.id.settings_greeting_import) { startActivityForResult(greetingPickerIntent(), REQUEST_PICK_GREETING) }
        onClick(R.id.settings_greeting_play) { player.play().onLeft { toast(R.string.settings_play_failed) } }
        onClick(R.id.settings_greeting_remove) { removeAndRender() }
        eachClip { slot -> clips.wire(slot, ::render) }
        onClick(R.id.settings_telegram_save) { saveTelegramAndRender() }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroy() {
        player.stop()
        clips.stopAll()
        super.onDestroy()
    }

    @Deprecated("The framework callback is the one that works without an AndroidX dependency.")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        picked(requestCode, resultCode, data, Intent::getData).ifPresent { uri ->
            toast(IMPORT_MESSAGES.getValue(importPicked(this, uri)))
            render()
        }
        pickedClip(requestCode, resultCode, data, Intent::getData).ifPresent { (slot, uri) ->
            toast(CLIP_IMPORT_MESSAGES.getValue(importPickedClip(this, slot, uri)))
            render()
        }
    }

    /** The "Ring for you" slider: 10 to 40 seconds. */
    private fun wireRingTime() =
        find<SeekBar>(R.id.settings_ring_time).apply {
            max = MAX_RING_TIME_SECONDS
            min = MIN_RING_TIME_SECONDS
            setOnSeekBarChangeListener(
                AnswerDelayListener { seconds ->
                    settings.setRingTimeSeconds(seconds)
                    showRingTime(clampRingTimeSeconds(seconds))
                },
            )
        }

    private fun render() {
        find<Switch>(R.id.settings_filter_switch).isChecked = settings.filterOn()
        find<Switch>(R.id.settings_telegram_switch).isChecked = telegram.enabled()
        find<SeekBar>(R.id.settings_answer_delay).progress = settings.answerDelaySeconds()
        showAnswerDelay(settings.answerDelaySeconds())
        find<SeekBar>(R.id.settings_ring_time).progress = settings.ringTimeSeconds()
        showRingTime(settings.ringTimeSeconds())
        renderGreeting()
        eachClip(clips::render)
        find<TextView>(R.id.settings_telegram_token_status).text =
            getString(R.string.settings_telegram_token_status, getString(secretStatusRes(telegram.hasToken())))
        find<TextView>(R.id.settings_telegram_chat_status).text =
            getString(R.string.settings_telegram_chat_status, getString(secretStatusRes(telegram.hasChatId())))
        showStatus(this, find(R.id.settings_status_block), statusRows(setupInputs(this)))
    }

    private fun renderGreeting() {
        val stored = hasCustomGreeting(this)
        find<TextView>(R.id.settings_greeting_summary).text =
            greetingRowText(stored, getString(R.string.settings_greeting_none)) {
                greetingSummary(
                    settings.greetingName(),
                    CUSTOM_GREETING_FILE_NAME,
                    greetingDurationMillis(customGreetingFile(this)),
                )
            }
        find<View>(R.id.settings_greeting_play).isEnabled = stored
        find<View>(R.id.settings_greeting_remove).isEnabled = stored
    }

    private fun removeAndRender() {
        player.stop()
        removeGreeting(this, settings)
        render()
    }

    private fun saveTelegramAndRender() {
        saveTelegram(telegram, find(R.id.settings_telegram_token), find(R.id.settings_telegram_chat))
        render()
    }

    private fun toast(resId: Int) = Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
}

private fun Activity.showAnswerDelay(seconds: Int) {
    find<TextView>(R.id.settings_answer_delay_label).text = getString(R.string.settings_answer_delay_label, seconds)
}

private fun Activity.showRingTime(seconds: Int) {
    find<TextView>(R.id.settings_ring_time_label).text = getString(R.string.settings_ring_time_label, seconds)
}

private fun <V : View> Activity.find(id: Int): V = findViewById(id)

private fun Activity.onClick(
    id: Int,
    action: () -> Unit,
) = find<View>(id).setOnClickListener { action() }
