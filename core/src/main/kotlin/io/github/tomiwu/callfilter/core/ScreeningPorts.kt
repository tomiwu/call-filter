package io.github.tomiwu.callfilter.core

/** Edge ports for the unknown-caller path. Contacts never use them. */
data class ScreeningPorts(
    val control: CallControlPort,
    val timing: PostAnswerTimingPort,
    val greeting: GreetingPlayerPort,
    val microphone: MicrophoneReadyPort,
    val stt: SpeechToTextPort,
    val notifier: TelegramNotifierPort,
    val clock: ElapsedClockPort,
    val classifier: CallerClassifierPort,
    /** The "ask again" clip. A clip that is not ready follows the rule of [ClipSlot.AskAgain]. */
    val askAgain: GreetingPlayerPort,
    val timingLog: TimingLogPort,
    /** What happens to the call after a pass: the clip, then the ring for the owner (issue #66). */
    val passThrough: PassThroughPort,
)
