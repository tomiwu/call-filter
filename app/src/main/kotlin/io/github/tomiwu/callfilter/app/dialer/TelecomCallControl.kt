package io.github.tomiwu.callfilter.app.dialer

import android.telecom.Call
import android.telecom.VideoProfile
import io.github.tomiwu.callfilter.core.CallControlPort

class TelecomCallControl(
    private val call: Call,
) : CallControlPort {
    override fun answerAudioOnly() {
        call.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    override fun hangUp() {
        call.disconnect()
    }
}
