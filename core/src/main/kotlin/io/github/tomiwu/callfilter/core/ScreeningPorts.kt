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
)
