package io.github.tomiwu.callfilter.screening

import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import io.github.tomiwu.callfilter.app.audio.PumpWindow
import io.github.tomiwu.callfilter.core.CallControlPort
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Edge: remembers that the uplink is muted, so the pump log can tell a silent capture after the mute.
 * A release to the owner and the live uplink of the ask clip clear the memory. Every other call goes to [inner].
 */
internal class MuteWatchingControl(
    private val inner: CallControlPort,
    private val muted: AtomicBoolean,
) : CallControlPort by inner {
    override fun muteUplink() {
        inner.muteUplink()
        muted.set(true)
    }

    override fun unmuteUplink() {
        inner.unmuteUplink()
        muted.set(false)
    }

    override fun releaseToOwner() {
        inner.releaseToOwner()
        muted.set(false)
    }

    override fun handOverToOwner() {
        inner.handOverToOwner()
        muted.set(false)
    }
}

/**
 * The log line for a pump window of only zero samples while the uplink is muted. It means that the
 * Telecom mute silences the capture of the app on this device, so the classifier hears nothing.
 * The line has numbers only. No audio.
 */
internal fun captureSilentAfterMute(
    window: PumpWindow,
    uplinkMuted: Boolean,
): Option<String> =
    if (uplinkMuted && window.onlyZeros()) {
        Some("capture silent after mute: the Telecom mute may silence the app microphone. ${window.text()}")
    } else {
        None
    }

private fun PumpWindow.onlyZeros(): Boolean = reads > 0 && zeroReads == reads
